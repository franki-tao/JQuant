package jquant.pricingengines.credit;

import jquant.Handle;
import jquant.Protection;
import jquant.Settings;
import jquant.cashflows.FixedRateCoupon;
import jquant.instruments.CreditDefaultSwap;
import jquant.termstructures.DefaultProbabilityTermStructure;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.TimeUtils;

import java.util.Optional;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Mid-point engine for credit default swaps.
 *
 * <p>Port of {@code ql/pricingengines/credit/midpointcdsengine.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/pricingengines/credit/midpointcdsengine.hpp
 */
public class MidPointCdsEngine extends CreditDefaultSwap.engine {
    private final Handle<DefaultProbabilityTermStructure> probability_;
    private final double recoveryRate_;
    private final Handle<YieldTermStructure> discountCurve_;
    private final Boolean includeSettlementDateFlows_;

    public MidPointCdsEngine(Handle<DefaultProbabilityTermStructure> probability,
                             double recoveryRate,
                             Handle<YieldTermStructure> discountCurve) {
        this(probability, recoveryRate, discountCurve, null);
    }

    public MidPointCdsEngine(Handle<DefaultProbabilityTermStructure> probability,
                             double recoveryRate,
                             Handle<YieldTermStructure> discountCurve,
                             Boolean includeSettlementDateFlows) {
        probability_ = probability;
        recoveryRate_ = recoveryRate;
        discountCurve_ = discountCurve;
        includeSettlementDateFlows_ = includeSettlementDateFlows;
        registerWithHandle(probability_.get());
        registerWithHandle(discountCurve_.get());
    }

    @Override
    public void calculate() {
        QL_REQUIRE(!discountCurve_.empty(),
                "no discount term structure set");
        QL_REQUIRE(!probability_.empty(),
                "no probability term structure set");

        Date today = Settings.instance.evaluationDate().Date();
        Date settlementDate = discountCurve_.currentLink().referenceDate();
        Optional<Boolean> include = Optional.ofNullable(includeSettlementDateFlows_);

        // Upfront amount.
        double upfPVO1 = 0.0;
        results_.upfrontNPV = 0.0;
        if (!arguments_.upfrontPayment.hasOccurred(settlementDate, include)) {
            upfPVO1 = discountCurve_.currentLink()
                    .discount(arguments_.upfrontPayment.date());
            results_.upfrontNPV = upfPVO1 * arguments_.upfrontPayment.amount();
        }

        // Accrual rebate.
        results_.accrualRebateNPV = 0.0;
        if (arguments_.accrualRebate != null
                && !arguments_.accrualRebate.hasOccurred(settlementDate, include)) {
            results_.accrualRebateNPV = discountCurve_.currentLink()
                    .discount(arguments_.accrualRebate.date())
                    * arguments_.accrualRebate.amount();
        }

        results_.couponLegNPV = 0.0;
        results_.defaultLegNPV = 0.0;
        for (int i = 0; i < arguments_.leg.size(); ++i) {
            if (arguments_.leg.get(i).hasOccurred(settlementDate, include))
                continue;

            FixedRateCoupon coupon = (FixedRateCoupon) arguments_.leg.get(i);

            // In order to avoid a few switches, we calculate the NPV
            // of both legs as a positive quantity. We'll give them
            // the right sign at the end.

            Date paymentDate = coupon.date();
            Date startDate = coupon.accrualStartDate();
            Date endDate = coupon.accrualEndDate();
            // this is the only point where it might not coincide
            if (i == 0)
                startDate = arguments_.protectionStart;
            Date effectiveStartDate =
                    (TimeUtils.leq(startDate, today) && TimeUtils.leq(today, endDate))
                            ? today : startDate;
            Date defaultDate = // mid-point
                    effectiveStartDate.add((endDate.serialNumber()
                            - effectiveStartDate.serialNumber()) / 2);

            double S = probability_.currentLink().survivalProbability(paymentDate);
            double P = probability_.currentLink().defaultProbability(
                    effectiveStartDate, endDate);

            // on one side, we add the fixed rate payments in case of
            // survival...
            results_.couponLegNPV +=
                    S * coupon.amount() *
                            discountCurve_.currentLink().discount(paymentDate);
            // ...possibly including accrual in case of default.
            if (arguments_.settlesAccrual) {
                if (arguments_.paysAtDefaultTime) {
                    results_.couponLegNPV +=
                            P * coupon.accruedAmount(defaultDate) *
                                    discountCurve_.currentLink().discount(defaultDate);
                } else {
                    // pays at the end
                    results_.couponLegNPV +=
                            P * coupon.amount() *
                                    discountCurve_.currentLink().discount(paymentDate);
                }
            }

            // on the other side, we add the payment in case of default.
            double claim = arguments_.claim.amount(defaultDate,
                    arguments_.notional, recoveryRate_);
            if (arguments_.paysAtDefaultTime) {
                results_.defaultLegNPV +=
                        P * claim * discountCurve_.currentLink().discount(defaultDate);
            } else {
                results_.defaultLegNPV +=
                        P * claim * discountCurve_.currentLink().discount(paymentDate);
            }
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

        results_.value =
                results_.defaultLegNPV + results_.couponLegNPV +
                        results_.upfrontNPV + results_.accrualRebateNPV;
        results_.errorEstimate = Double.NaN;

        if (results_.couponLegNPV != 0.0) {
            results_.fairSpread =
                    -results_.defaultLegNPV * arguments_.spread /
                            (results_.couponLegNPV + results_.accrualRebateNPV);
        } else {
            results_.fairSpread = Double.NaN;
        }

        if (upfPVO1 > 0.0) {
            results_.fairUpfront =
                    -upfrontSign * (results_.defaultLegNPV + results_.couponLegNPV
                            + results_.accrualRebateNPV)
                            / (upfPVO1 * arguments_.notional);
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
