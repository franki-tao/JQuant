package jquant.pricingengines.credit;

import jquant.Handle;
import jquant.Protection;
import jquant.Settings;
import jquant.cashflows.FixedRateCoupon;
import jquant.instruments.CreditDefaultSwap;
import jquant.termstructures.DefaultProbabilityTermStructure;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.Period;
import jquant.time.TimeUtils;

import java.util.Optional;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Integral engine for credit default swaps.
 *
 * <p>Port of {@code ql/pricingengines/credit/integralcdsengine.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/pricingengines/credit/integralcdsengine.hpp
 */
public class IntegralCdsEngine extends CreditDefaultSwap.engine {
    private final Period integrationStep_;
    private final Handle<DefaultProbabilityTermStructure> probability_;
    private final double recoveryRate_;
    private final Handle<YieldTermStructure> discountCurve_;
    private final Boolean includeSettlementDateFlows_;

    public IntegralCdsEngine(Period integrationStep,
                             Handle<DefaultProbabilityTermStructure> probability,
                             double recoveryRate,
                             Handle<YieldTermStructure> discountCurve) {
        this(integrationStep, probability, recoveryRate, discountCurve, null);
    }

    public IntegralCdsEngine(Period integrationStep,
                             Handle<DefaultProbabilityTermStructure> probability,
                             double recoveryRate,
                             Handle<YieldTermStructure> discountCurve,
                             Boolean includeSettlementDateFlows) {
        integrationStep_ = integrationStep;
        probability_ = probability;
        recoveryRate_ = recoveryRate;
        discountCurve_ = discountCurve;
        includeSettlementDateFlows_ = includeSettlementDateFlows;
        registerWithHandle(probability_.get());
        registerWithHandle(discountCurve_.get());
    }

    @Override
    public void calculate() {
        QL_REQUIRE(!TimeUtils.equals(integrationStep_, new Period()),
                "null period set");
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
            Date startDate = (i == 0 ? arguments_.protectionStart
                    : coupon.accrualStartDate());
            Date endDate = coupon.accrualEndDate();
            Date effectiveStartDate =
                    (TimeUtils.leq(startDate, today) && TimeUtils.leq(today, endDate))
                            ? today : startDate;
            double couponAmount = coupon.amount();

            double S = probability_.currentLink().survivalProbability(paymentDate);

            // On one side, we add the fixed rate payments in case of
            // survival.
            results_.couponLegNPV +=
                    S * couponAmount * discountCurve_.currentLink().discount(paymentDate);

            // On the other side, we add the payment (and possibly the
            // accrual) in case of default.

            Period step = integrationStep_;
            Date d0 = effectiveStartDate;
            Date d1 = TimeUtils.min(d0.add(step), endDate);
            double P0 = probability_.currentLink().defaultProbability(d0);
            double endDiscount = discountCurve_.currentLink().discount(paymentDate);
            do {
                double B = arguments_.paysAtDefaultTime
                        ? discountCurve_.currentLink().discount(d1)
                        : endDiscount;

                double P1 = probability_.currentLink().defaultProbability(d1);
                double dP = P1 - P0;

                // accrual...
                if (arguments_.settlesAccrual) {
                    if (arguments_.paysAtDefaultTime)
                        results_.couponLegNPV +=
                                coupon.accruedAmount(d1) * B * dP;
                    else
                        results_.couponLegNPV +=
                                couponAmount * B * dP;
                }

                // ...and claim.
                double claim = arguments_.claim.amount(d1,
                        arguments_.notional, recoveryRate_);
                results_.defaultLegNPV += claim * B * dP;

                // setup for next time around the loop
                P0 = P1;
                d0 = d1;
                d1 = TimeUtils.min(d0.add(step), endDate);
            } while (TimeUtils.less(d0, endDate));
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
