package jquant.pricingengines.credit;

import jquant.CashFlow;
import jquant.Handle;
import jquant.Protection;
import jquant.Settings;
import jquant.cashflows.FixedRateCoupon;
import jquant.instruments.CreditDefaultSwap;
import jquant.instruments.FaceValueClaim;
import jquant.termstructures.DefaultProbabilityTermStructure;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.credit.FlatHazardRate;
import jquant.termstructures.credit.InterpolatedHazardRateCurve;
import jquant.termstructures.yield.DiscountCurve;
import jquant.termstructures.yield.FlatForward;
import jquant.termstructures.yield.ForwardCurve;
import jquant.termstructures.yield.PiecewiseYieldCurve;
import jquant.time.Date;
import jquant.time.TimeUtils;
import jquant.time.daycounters.Actual360;
import jquant.time.daycounters.Actual365Fixed;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * ISDA engine for credit default swaps.
 *
 * <p>Port of {@code ql/pricingengines/credit/isdacdsengine.hpp/.cpp}.
 *
 * <p>References:
 * [1] The Pricing and Risk Management of Credit Default Swaps, with a Focus
 *     on the ISDA Model, OpenGamma Quantitative Research, 15-Oct-2013.
 * [2] ISDA CDS Standard Model Proposed Numerical Fix, Markit, 15-Nov-2012.
 * [3] Markit Interest Rate Curve XML Specifications, v1.16, 15-Oct-2013.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/pricingengines/credit/isdacdsengine.hpp
 */
public class IsdaCdsEngine extends CreditDefaultSwap.engine {
    public enum NumericalFix {
        /** as in [1] footnote 26 (i.e. 10^-50 is added to denominators f_i+h_i) */
        None,
        /** as in [2]: for f_i+h_i &lt; 10^-4 a Taylor expansion avoids zero denominators */
        Taylor
    }

    public enum AccrualBias {
        /** as in [1] formula (50), second (error) term is included */
        HalfDayBias,
        /** as in [1], but second term in formula (50) is not included */
        NoBias
    }

    public enum ForwardsInCouponPeriod {
        /** as in [1], formula (52), second (error) term is included */
        Flat,
        /** as in [1], but second term in formula (52) is not included */
        Piecewise
    }

    private final Handle<DefaultProbabilityTermStructure> probability_;
    private final double recoveryRate_;
    private final Handle<YieldTermStructure> discountCurve_;
    private final Boolean includeSettlementDateFlows_;
    private final NumericalFix numericalFix_;
    private final AccrualBias accrualBias_;
    private final ForwardsInCouponPeriod forwardsInCouponPeriod_;

    public IsdaCdsEngine(Handle<DefaultProbabilityTermStructure> probability,
                         double recoveryRate,
                         Handle<YieldTermStructure> discountCurve) {
        this(probability, recoveryRate, discountCurve, null,
                NumericalFix.Taylor, AccrualBias.HalfDayBias,
                ForwardsInCouponPeriod.Piecewise);
    }

    public IsdaCdsEngine(Handle<DefaultProbabilityTermStructure> probability,
                         double recoveryRate,
                         Handle<YieldTermStructure> discountCurve,
                         Boolean includeSettlementDateFlows) {
        this(probability, recoveryRate, discountCurve, includeSettlementDateFlows,
                NumericalFix.Taylor, AccrualBias.HalfDayBias,
                ForwardsInCouponPeriod.Piecewise);
    }

    public IsdaCdsEngine(Handle<DefaultProbabilityTermStructure> probability,
                         double recoveryRate,
                         Handle<YieldTermStructure> discountCurve,
                         Boolean includeSettlementDateFlows,
                         NumericalFix numericalFix,
                         AccrualBias accrualBias,
                         ForwardsInCouponPeriod forwardsInCouponPeriod) {
        probability_ = probability;
        recoveryRate_ = recoveryRate;
        discountCurve_ = discountCurve;
        includeSettlementDateFlows_ = includeSettlementDateFlows;
        numericalFix_ = numericalFix;
        accrualBias_ = accrualBias;
        forwardsInCouponPeriod_ = forwardsInCouponPeriod;
        registerWithHandle(probability_.get());
        registerWithHandle(discountCurve_.get());
    }

    public Handle<YieldTermStructure> isdaRateCurve() {
        return discountCurve_;
    }

    public Handle<DefaultProbabilityTermStructure> isdaCreditCurve() {
        return probability_;
    }

    @Override
    public void calculate() {
        QL_REQUIRE(numericalFix_ == NumericalFix.None
                        || numericalFix_ == NumericalFix.Taylor,
                "numerical fix must be None or Taylor");
        QL_REQUIRE(accrualBias_ == AccrualBias.HalfDayBias
                        || accrualBias_ == AccrualBias.NoBias,
                "accrual bias must be HalfDayBias or NoBias");
        QL_REQUIRE(forwardsInCouponPeriod_ == ForwardsInCouponPeriod.Flat
                        || forwardsInCouponPeriod_ == ForwardsInCouponPeriod.Piecewise,
                "forwards in coupon period must be Flat or Piecewise");

        // it would be possible to handle the cases which are excluded below,
        // but the ISDA engine is not explicitly specified to handle them,
        // so we just forbid them too

        Actual365Fixed dc = new Actual365Fixed();
        Actual360 dc1 = new Actual360();
        Actual360 dc2 = new Actual360(true);

        Date evalDate = Settings.instance.evaluationDate().Date();

        // check if given curves are ISDA compatible
        // (the interpolation is checked below)

        QL_REQUIRE(!discountCurve_.empty(), "no discount term structure set");
        QL_REQUIRE(!probability_.empty(), "no probability term structure set");
        QL_REQUIRE(TimeUtils.equals(discountCurve_.currentLink().dayCounter(), dc),
                "yield term structure day counter ("
                        + discountCurve_.currentLink().dayCounter()
                        + ") should be Act/365(Fixed)");
        QL_REQUIRE(TimeUtils.equals(probability_.currentLink().dayCounter(), dc),
                "probability term structure day counter ("
                        + probability_.currentLink().dayCounter() + ") should be "
                        + "Act/365(Fixed)");
        QL_REQUIRE(TimeUtils.equals(discountCurve_.currentLink().referenceDate(), evalDate),
                "yield term structure reference date ("
                        + discountCurve_.currentLink().referenceDate()
                        + " should be evaluation date (" + evalDate + ")");
        QL_REQUIRE(TimeUtils.equals(probability_.currentLink().referenceDate(), evalDate),
                "probability term structure reference date ("
                        + probability_.currentLink().referenceDate()
                        + " should be evaluation date (" + evalDate + ")");
        QL_REQUIRE(arguments_.settlesAccrual,
                "ISDA engine not compatible with non accrual paying CDS");
        QL_REQUIRE(arguments_.paysAtDefaultTime,
                "ISDA engine not compatible with end period payment");
        QL_REQUIRE(arguments_.claim instanceof FaceValueClaim,
                "ISDA engine not compatible with non face value claim");

        Date maturity = arguments_.maturity;
        Date effectiveProtectionStart =
                TimeUtils.max(arguments_.protectionStart, evalDate.add(1));

        // collect nodes from both curves and sort them
        List<Date> yDates = new ArrayList<>();
        List<Date> cDates = new ArrayList<>();

        // the calls to dates() below might not trigger bootstrap (because
        // they will call the InterpolatedCurve methods, not the ones from
        // PiecewiseYieldCurve or PiecewiseDefaultCurve) so we force it here
        discountCurve_.currentLink().discount(0.0);
        probability_.currentLink().defaultProbability(0.0);

        YieldTermStructure yieldCurve = discountCurve_.currentLink();
        if (yieldCurve instanceof PiecewiseYieldCurve)
            yDates = ((PiecewiseYieldCurve) yieldCurve).dates();
        else if (yieldCurve instanceof DiscountCurve)
            yDates = ((DiscountCurve) yieldCurve).dates();
        else if (yieldCurve instanceof ForwardCurve)
            yDates = ((ForwardCurve) yieldCurve).dates();
        else if (yieldCurve instanceof FlatForward) {
            // no dates to extract
        } else {
            QL_FAIL("Yield curve must be flat forward interpolated");
        }

        DefaultProbabilityTermStructure creditCurve = probability_.currentLink();
        if (creditCurve instanceof InterpolatedHazardRateCurve)
            cDates = ((InterpolatedHazardRateCurve) creditCurve).dates();
        else if (creditCurve instanceof FlatHazardRate) {
            // no dates to extract
        } else {
            QL_FAIL("Credit curve must be flat forward interpolated");
        }

        TreeSet<Integer> serials = new TreeSet<>();
        for (Date d : yDates)
            serials.add(d.serialNumber());
        for (Date d : cDates)
            serials.add(d.serialNumber());
        List<Date> nodes = new ArrayList<>(serials.size());
        for (int serial : serials)
            nodes.add(new Date(serial));

        if (nodes.isEmpty())
            nodes.add(maturity);
        final double nFix = numericalFix_ == NumericalFix.None ? 1E-50 : 0.0;

        // protection leg pricing (npv is always negative at this stage)
        double protectionNpv = 0.0;

        Date d0 = effectiveProtectionStart.substract(1);
        double P0 = discountCurve_.currentLink().discount(d0);
        double Q0 = probability_.currentLink().survivalProbability(d0);
        int first = 0;
        while (first < nodes.size()
                && !TimeUtils.greater(nodes.get(first), effectiveProtectionStart))
            ++first;

        for (int idx = first; idx < nodes.size(); ++idx) {
            Date d1;
            boolean lastNode = false;
            if (TimeUtils.greater(nodes.get(idx), maturity)) {
                d1 = maturity;
                lastNode = true;
            } else {
                d1 = nodes.get(idx);
            }
            double P1 = discountCurve_.currentLink().discount(d1);
            double Q1 = probability_.currentLink().survivalProbability(d1);

            double fhat = Math.log(P0) - Math.log(P1);
            double hhat = Math.log(Q0) - Math.log(Q1);
            double fhphh = fhat + hhat;

            if (fhphh < 1E-4 && numericalFix_ == NumericalFix.Taylor) {
                double fhphhq = fhphh * fhphh;
                protectionNpv +=
                        P0 * Q0 * hhat * (1.0 - 0.5 * fhphh + 1.0 / 6.0 * fhphhq -
                                1.0 / 24.0 * fhphhq * fhphh +
                                1.0 / 120 * fhphhq * fhphhq);
            } else {
                protectionNpv += hhat / (fhphh + nFix) * (P0 * Q0 - P1 * Q1);
            }
            d0 = d1;
            P0 = P1;
            Q0 = Q1;
            if (lastNode)
                break;
        }
        protectionNpv *= arguments_.claim.amount(new Date(),
                arguments_.notional, recoveryRate_);

        results_.defaultLegNPV = protectionNpv;

        // premium leg pricing (npv is always positive at this stage)

        double premiumNpv = 0.0;
        double defaultAccrualNpv = 0.0;
        Optional<Boolean> include = Optional.ofNullable(includeSettlementDateFlows_);
        for (CashFlow flow : arguments_.leg) {
            FixedRateCoupon coupon = (FixedRateCoupon) flow;

            QL_REQUIRE(TimeUtils.equals(coupon.dayCounter(), dc)
                            || TimeUtils.equals(coupon.dayCounter(), dc1)
                            || TimeUtils.equals(coupon.dayCounter(), dc2),
                    "ISDA engine requires a coupon day counter Act/365Fixed "
                            + "or Act/360 (" + coupon.dayCounter() + ")");

            // premium coupons
            if (!flow.hasOccurred(effectiveProtectionStart, include)) {
                premiumNpv +=
                        coupon.amount() *
                                discountCurve_.currentLink().discount(coupon.date()) *
                                probability_.currentLink()
                                        .survivalProbability(coupon.date().substract(1));
            }

            // default accruals

            if (!CashFlow.hasOccurred(coupon.accrualEndDate(),
                    effectiveProtectionStart, Optional.of(false))) {
                Date start = TimeUtils.max(coupon.accrualStartDate(),
                        effectiveProtectionStart).substract(1);
                Date end = coupon.date().substract(1);
                double tstart =
                        discountCurve_.currentLink()
                                .timeFromReference(coupon.accrualStartDate().substract(1))
                                - (accrualBias_ == AccrualBias.HalfDayBias
                                ? 1.0 / 730.0 : 0.0);
                List<Date> localNodes = new ArrayList<>();
                localNodes.add(start);
                // add intermediary nodes, if any
                if (forwardsInCouponPeriod_ == ForwardsInCouponPeriod.Piecewise) {
                    for (Date node : nodes) {
                        if (TimeUtils.greater(node, start)
                                && TimeUtils.less(node, end))
                            localNodes.add(node);
                    }
                }
                localNodes.add(end);

                double defaultAccrThisNode = 0.0;
                int nodeIndex = 0;
                double t0 = discountCurve_.currentLink()
                        .timeFromReference(localNodes.get(nodeIndex));
                double lP0 = discountCurve_.currentLink()
                        .discount(localNodes.get(nodeIndex));
                double lQ0 = probability_.currentLink()
                        .survivalProbability(localNodes.get(nodeIndex));

                for (++nodeIndex; nodeIndex < localNodes.size(); ++nodeIndex) {
                    double t1 = discountCurve_.currentLink()
                            .timeFromReference(localNodes.get(nodeIndex));
                    double lP1 = discountCurve_.currentLink()
                            .discount(localNodes.get(nodeIndex));
                    double lQ1 = probability_.currentLink()
                            .survivalProbability(localNodes.get(nodeIndex));
                    double fhat = Math.log(lP0) - Math.log(lP1);
                    double hhat = Math.log(lQ0) - Math.log(lQ1);
                    double fhphh = fhat + hhat;
                    if (fhphh < 1E-4 && numericalFix_ == NumericalFix.Taylor) {
                        // see above, terms up to (f+h)^3 seem more than enough,
                        // what exactly is implemented in the standard isda C
                        // code ?
                        double fhphhq = fhphh * fhphh;
                        defaultAccrThisNode +=
                                hhat * lP0 * lQ0 *
                                        ((t0 - tstart) *
                                                (1.0 - 0.5 * fhphh + 1.0 / 6.0 * fhphhq -
                                                        1.0 / 24.0 * fhphhq * fhphh) +
                                                (t1 - t0) *
                                                        (0.5 - 1.0 / 3.0 * fhphh
                                                                + 1.0 / 8.0 * fhphhq -
                                                                1.0 / 30.0 * fhphhq * fhphh));
                    } else {
                        defaultAccrThisNode +=
                                (hhat / (fhphh + nFix)) *
                                        ((t1 - t0) * ((lP0 * lQ0 - lP1 * lQ1)
                                                / (fhphh + nFix) - lP1 * lQ1) +
                                                (t0 - tstart) * (lP0 * lQ0 - lP1 * lQ1));
                    }

                    t0 = t1;
                    lP0 = lP1;
                    lQ0 = lQ1;
                }
                defaultAccrualNpv += defaultAccrThisNode * arguments_.notional *
                        coupon.rate() * 365.0 / 360.0;
            }
        }

        results_.couponLegNPV = premiumNpv + defaultAccrualNpv;

        // upfront flow npv

        double upfPVO1 = 0.0;
        results_.upfrontNPV = 0.0;
        if (!arguments_.upfrontPayment.hasOccurred(evalDate, include)) {
            upfPVO1 = discountCurve_.currentLink()
                    .discount(arguments_.upfrontPayment.date());
            if (arguments_.upfrontPayment.amount() != 0.0) {
                results_.upfrontNPV = upfPVO1 * arguments_.upfrontPayment.amount();
            }
        }

        results_.accrualRebateNPV = 0.0;
        if (arguments_.accrualRebate != null
                && arguments_.accrualRebate.amount() != 0.0
                && !arguments_.accrualRebate.hasOccurred(evalDate, include)) {
            results_.accrualRebateNPV =
                    discountCurve_.currentLink()
                            .discount(arguments_.accrualRebate.date())
                            * arguments_.accrualRebate.amount();
        }

        double upfrontSign = 1.0;
        switch (arguments_.side) {
            case Seller:
                results_.defaultLegNPV *= -1.0;
                results_.accrualRebateNPV *= -1.0;
                break;
            case Buyer:
                results_.couponLegNPV *= -1.0;
                results_.upfrontNPV *= -1.0;
                upfrontSign = -1.0;
                break;
            default:
                QL_FAIL("unknown protection side");
        }

        results_.value = results_.defaultLegNPV + results_.couponLegNPV +
                results_.upfrontNPV + results_.accrualRebateNPV;

        results_.errorEstimate = Double.NaN;

        if (results_.couponLegNPV != 0.0) {
            results_.fairSpread =
                    -results_.defaultLegNPV * arguments_.spread /
                            (results_.couponLegNPV + results_.accrualRebateNPV);
        } else {
            results_.fairSpread = Double.NaN;
        }

        double upfrontSensitivity = upfPVO1 * arguments_.notional;
        if (upfrontSensitivity != 0.0) {
            results_.fairUpfront =
                    -upfrontSign * (results_.defaultLegNPV + results_.couponLegNPV +
                            results_.accrualRebateNPV) /
                            upfrontSensitivity;
        } else {
            results_.fairUpfront = Double.NaN;
        }

        final double basisPoint = 1.0e-4;

        if (arguments_.spread != 0.0) {
            results_.couponLegBPS =
                    results_.couponLegNPV * basisPoint / arguments_.spread;
        } else {
            results_.couponLegBPS = Double.NaN;
        }

        if (arguments_.upfront != null && arguments_.upfront != 0.0) {
            results_.upfrontBPS =
                    results_.upfrontNPV * basisPoint / arguments_.upfront;
        } else {
            results_.upfrontBPS = Double.NaN;
        }
    }
}
