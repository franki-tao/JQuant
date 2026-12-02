package jquant.cashflows;

import jquant.Option;
import jquant.math.distributions.CumulativeNormalDistribution;
import jquant.math.distributions.NormalDistribution;
import jquant.termstructures.SmileSection;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.pricingengines.BlackFormula.blackFormula;

/**
 * BGM-style pricer for range-accrual coupons.
 *
 * <p>Port of official {@code RangeAccrualPricerByBgm} in
 * {@code ql/cashflows/rangeaccrual.{hpp,cpp}}. All formulas, thresholds and
 * error messages are transcribed unchanged.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/rangeaccrual.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/rangeaccrual.cpp
 */
public class RangeAccrualPricerByBgm extends RangeAccrualPricer {

    private final double correlation_;   // correlation between L(S) and L(T)
    private final boolean withSmile_;
    private final boolean byCallSpread_;

    private final SmileSection smilesOnExpiry_;
    private final SmileSection smilesOnPayment_;
    private final double eps_ = 1.0e-8;

    public RangeAccrualPricerByBgm(double correlation,
                                   SmileSection smilesOnExpiry,
                                   SmileSection smilesOnPayment,
                                   boolean withSmile,
                                   boolean byCallSpread) {
        correlation_ = correlation;
        withSmile_ = withSmile;
        byCallSpread_ = byCallSpread;
        smilesOnExpiry_ = smilesOnExpiry;
        smilesOnPayment_ = smilesOnPayment;
    }

    @Override
    public double swapletPrice() {
        double result = 0.0;
        final double deflator = discount_ * initialValues_[0];
        for (int i = 0; i < observationsNo_; ++i) {
            double digitalFloater = digitalRangePrice(lowerTrigger_,
                    upperTrigger_, initialValues_[i + 1], observationTimes_.get(i),
                    deflator);
            result += digitalFloater;
        }
        return gearing_ * (result * accrualFactor_ / observationsNo_)
                + spreadLegValue_;
    }

    private List<Double> driftsOverPeriod(double U,
                                          double lambdaS,
                                          double lambdaT,
                                          double correlation) {
        List<Double> result = new ArrayList<>(2);

        final double p = (U - startTime_) / accrualFactor_;
        final double q = (endTime_ - U) / accrualFactor_;
        final double L0T = initialValues_[initialValues_.length - 1];

        final double driftBeforeFixing =
                p * accrualFactor_ * L0T / (1.0 + L0T * accrualFactor_)
                        * (p * lambdaT * lambdaT
                        + q * lambdaS * lambdaT * correlation)
                        + q * lambdaS * lambdaS
                        + p * lambdaS * lambdaT * correlation
                        - 0.5 * lambda(U, lambdaS, lambdaT)
                        * lambda(U, lambdaS, lambdaT);
        final double driftAfterFixing =
                (p * accrualFactor_ * L0T / (1.0 + L0T * accrualFactor_) - 0.5)
                        * lambdaT * lambdaT;

        result.add(driftBeforeFixing);
        result.add(driftAfterFixing);

        return result;
    }

    private List<Double> lambdasOverPeriod(double U,
                                           double lambdaS,
                                           double lambdaT) {
        List<Double> result = new ArrayList<>(2);

        final double p = (U - startTime_) / accrualFactor_;
        final double q = (endTime_ - U) / accrualFactor_;

        final double lambdaBeforeFixing = q * lambdaS + p * lambdaT;
        final double lambdaAfterFixing = lambdaT;

        result.add(lambdaBeforeFixing);
        result.add(lambdaAfterFixing);

        return result;
    }

    private double drift(double U,
                         double lambdaS,
                         double lambdaT,
                         double correlation) {
        double result;

        final double p = (U - startTime_) / accrualFactor_;
        final double q = (endTime_ - U) / accrualFactor_;
        final double L0T = initialValues_[initialValues_.length - 1];

        final double driftBeforeFixing =
                p * accrualFactor_ * L0T / (1.0 + L0T * accrualFactor_)
                        * (p * lambdaT * lambdaT
                        + q * lambdaS * lambdaT * correlation)
                        + q * lambdaS * lambdaS
                        + p * lambdaS * lambdaT * correlation;
        final double driftAfterFixing =
                (p * accrualFactor_ * L0T / (1.0 + L0T * accrualFactor_) - 0.5)
                        * lambdaT * lambdaT;

        if (startTime_ > 0.0)
            result = driftBeforeFixing;
        else
            result = driftAfterFixing;

        return result;
    }

    private double lambda(double U, double lambdaS, double lambdaT) {
        double result;

        final double p = (U - startTime_) / accrualFactor_;
        final double q = (endTime_ - U) / accrualFactor_;

        if (startTime_ > 0.0)
            result = q * lambdaS + p * lambdaT;
        else
            result = lambdaT;

        return result;
    }

    private double derDriftDerLambdaS(double U,
                                      double lambdaS,
                                      double lambdaT,
                                      double correlation) {
        double result;

        final double p = (U - startTime_) / accrualFactor_;
        final double q = (endTime_ - U) / accrualFactor_;
        final double L0T = initialValues_[initialValues_.length - 1];

        final double driftBeforeFixing =
                p * accrualFactor_ * L0T / (1.0 + L0T * accrualFactor_)
                        * (q * lambdaT * correlation)
                        + 2.0 * q * lambdaS + p * lambdaT * correlation;
        final double driftAfterFixing = 0.0;

        if (startTime_ > 0.0)
            result = driftBeforeFixing;
        else
            result = driftAfterFixing;

        return result;
    }

    private double derLambdaDerLambdaS(double U) {
        if (startTime_ > 0.0) {
            double q = (endTime_ - U) / accrualFactor_;
            return q;
        } else
            return 0.0;
    }

    private double derDriftDerLambdaT(double U,
                                      double lambdaS,
                                      double lambdaT,
                                      double correlation) {
        double result;

        final double p = (U - startTime_) / accrualFactor_;
        final double q = (endTime_ - U) / accrualFactor_;
        final double L0T = initialValues_[initialValues_.length - 1];

        final double driftBeforeFixing =
                p * accrualFactor_ * L0T / (1.0 + L0T * accrualFactor_)
                        * (2.0 * p * lambdaT + q * lambdaS * correlation)
                        + p * lambdaS * correlation;
        final double driftAfterFixing =
                (p * accrualFactor_ * L0T / (1.0 + L0T * accrualFactor_) - 0.5)
                        * 2.0 * lambdaT;

        if (startTime_ > 0.0)
            result = driftBeforeFixing;
        else
            result = driftAfterFixing;

        return result;
    }

    private double derLambdaDerLambdaT(double U) {
        if (startTime_ > 0.0) {
            double p = (U - startTime_) / accrualFactor_;
            return p;
        } else
            return 0.0;
    }

    private double digitalRangePrice(double lowerTrigger,
                                     double upperTrigger,
                                     double initialValue,
                                     double expiry,
                                     double deflator) {
        final double lowerPrice =
                digitalPrice(lowerTrigger, initialValue, expiry, deflator);
        final double upperPrice =
                digitalPrice(upperTrigger, initialValue, expiry, deflator);
        final double result = lowerPrice - upperPrice;
        QL_REQUIRE(result >= 0.0,
                "RangeAccrualPricerByBgm::digitalRangePrice:\n digitalPrice("
                        + upperTrigger + "): " + upperPrice
                        + " >  digitalPrice(" + lowerTrigger + "): "
                        + lowerPrice);
        return result;
    }

    private double digitalPrice(double strike,
                                double initialValue,
                                double expiry,
                                double deflator) {
        double result = deflator;
        if (strike > eps_ / 2.0) {
            if (withSmile_)
                result = digitalPriceWithSmile(strike, initialValue, expiry,
                        deflator);
            else
                result = digitalPriceWithoutSmile(strike, initialValue, expiry,
                        deflator);
        }
        return result;
    }

    private double digitalPriceWithoutSmile(double strike,
                                            double initialValue,
                                            double expiry,
                                            double deflator) {
        double lambdaS = smilesOnExpiry_.volatility(strike);
        double lambdaT = smilesOnPayment_.volatility(strike);

        List<Double> lambdaU = lambdasOverPeriod(expiry, lambdaS, lambdaT);
        final double variance =
                startTime_ * lambdaU.get(0) * lambdaU.get(0)
                        + (expiry - startTime_) * lambdaU.get(1) * lambdaU.get(1);

        double lambdaSATM = smilesOnExpiry_.volatility(initialValue);
        double lambdaTATM = smilesOnPayment_.volatility(initialValue);
        // drift of Lognormal process (of Libor) "a_U()" in the paper
        List<Double> muU = driftsOverPeriod(expiry, lambdaSATM, lambdaTATM,
                correlation_);
        final double adjustment =
                (startTime_ * muU.get(0) + (expiry - startTime_) * muU.get(1));

        double d2 = (Math.log(initialValue / strike) + adjustment
                - 0.5 * variance) / Math.sqrt(variance);

        CumulativeNormalDistribution phi = new CumulativeNormalDistribution();
        final double result = deflator * phi.value(d2);

        QL_REQUIRE(result > 0.0,
                "RangeAccrualPricerByBgm::digitalPriceWithoutSmile: result< 0. Result:"
                        + result);
        QL_REQUIRE(result / deflator <= 1.0,
                "RangeAccrualPricerByBgm::digitalPriceWithoutSmile: result/deflator > 1. Ratio: "
                        + (result / deflator) + " result: " + result
                        + " deflator: " + deflator);

        return result;
    }

    private double digitalPriceWithSmile(double strike,
                                         double initialValue,
                                         double expiry,
                                         double deflator) {
        double result;
        if (byCallSpread_) {
            // Previous strike
            final double previousStrike = strike - eps_ / 2.0;
            double lambdaS = smilesOnExpiry_.volatility(previousStrike);
            double lambdaT = smilesOnPayment_.volatility(previousStrike);

            // drift of Lognormal process (of Libor) "a_U()" in the paper
            List<Double> lambdaU =
                    lambdasOverPeriod(expiry, lambdaS, lambdaT);
            final double previousVariance =
                    Math.max(startTime_, 0.0) * lambdaU.get(0) * lambdaU.get(0)
                            + Math.min(expiry - startTime_, expiry)
                            * lambdaU.get(1) * lambdaU.get(1);

            double lambdaSATM = smilesOnExpiry_.volatility(initialValue);
            double lambdaTATM = smilesOnPayment_.volatility(initialValue);
            List<Double> muU = driftsOverPeriod(expiry, lambdaSATM, lambdaTATM,
                    correlation_);
            final double previousAdjustment = Math.exp(
                    Math.max(startTime_, 0.0) * muU.get(0)
                            + Math.min(expiry - startTime_, expiry)
                            * muU.get(1));
            final double previousForward = initialValue * previousAdjustment;

            // Next strike
            final double nextStrike = strike + eps_ / 2.0;
            lambdaS = smilesOnExpiry_.volatility(nextStrike);
            lambdaT = smilesOnPayment_.volatility(nextStrike);

            lambdaU = lambdasOverPeriod(expiry, lambdaS, lambdaT);
            final double nextVariance =
                    Math.max(startTime_, 0.0) * lambdaU.get(0) * lambdaU.get(0)
                            + Math.min(expiry - startTime_, expiry)
                            * lambdaU.get(1) * lambdaU.get(1);
            // drift of Lognormal process (of Libor) "a_U()" in the paper
            muU = driftsOverPeriod(expiry, lambdaSATM, lambdaTATM,
                    correlation_);
            final double nextAdjustment = Math.exp(
                    Math.max(startTime_, 0.0) * muU.get(0)
                            + Math.min(expiry - startTime_, expiry)
                            * muU.get(1));
            final double nextForward = initialValue * nextAdjustment;

            result = callSpreadPrice(previousForward, nextForward,
                    previousStrike, nextStrike, deflator, previousVariance,
                    nextVariance);
        } else {
            result = digitalPriceWithoutSmile(strike, initialValue, expiry,
                    deflator)
                    + smileCorrection(strike, initialValue, expiry, deflator);
        }

        QL_REQUIRE(result > -Math.sqrt(eps_),
                "RangeAccrualPricerByBgm::digitalPriceWithSmile: result< 0 Result:"
                        + result);
        QL_REQUIRE(result / deflator <= 1.0 + Math.pow(eps_, 0.2),
                "RangeAccrualPricerByBgm::digitalPriceWithSmile: result/deflator > 1. Ratio: "
                        + (result / deflator) + " result: " + result
                        + " deflator: " + deflator);

        return result;
    }

    private double smileCorrection(double strike,
                                   double forward,
                                   double expiry,
                                   double deflator) {
        final double previousStrike = strike - eps_ / 2.0;
        final double nextStrike = strike + eps_ / 2.0;

        final double derSmileS =
                (smilesOnExpiry_.volatility(nextStrike)
                        - smilesOnExpiry_.volatility(previousStrike)) / eps_;
        final double derSmileT =
                (smilesOnPayment_.volatility(nextStrike)
                        - smilesOnPayment_.volatility(previousStrike)) / eps_;

        double lambdaS = smilesOnExpiry_.volatility(strike);
        double lambdaT = smilesOnPayment_.volatility(strike);

        double derLambdaDerK = derLambdaDerLambdaS(expiry) * derSmileS
                + derLambdaDerLambdaT(expiry) * derSmileT;

        double lambdaSATM = smilesOnExpiry_.volatility(forward);
        double lambdaTATM = smilesOnPayment_.volatility(forward);
        List<Double> lambdasOverPeriodU =
                lambdasOverPeriod(expiry, lambdaS, lambdaT);
        // drift of Lognormal process (of Libor) "a_U()" in the paper
        List<Double> muU = driftsOverPeriod(expiry, lambdaSATM, lambdaTATM,
                correlation_);

        final double variance =
                Math.max(startTime_, 0.0)
                        * lambdasOverPeriodU.get(0)
                        * lambdasOverPeriodU.get(0)
                        + Math.min(expiry - startTime_, expiry)
                        * lambdasOverPeriodU.get(1)
                        * lambdasOverPeriodU.get(1);

        final double forwardAdjustment = Math.exp(
                Math.max(startTime_, 0.0) * muU.get(0)
                        + Math.min(expiry - startTime_, expiry) * muU.get(1));
        final double forwardAdjusted = forward * forwardAdjustment;

        final double d1 = (Math.log(forwardAdjusted / strike)
                + 0.5 * variance) / Math.sqrt(variance);

        final double sqrtOfTimeToExpiry =
                (Math.max(startTime_, 0.0) * lambdasOverPeriodU.get(0)
                        + Math.min(expiry - startTime_, expiry)
                        * lambdasOverPeriodU.get(1))
                        * (1.0 / Math.sqrt(variance));

        CumulativeNormalDistribution phi = new CumulativeNormalDistribution();
        NormalDistribution psi = new NormalDistribution();
        double result = -forwardAdjusted * psi.value(d1) * sqrtOfTimeToExpiry
                * derLambdaDerK;

        result *= deflator;

        QL_REQUIRE(Math.abs(result / deflator) <= 1.0 + Math.pow(eps_, 0.2),
                "RangeAccrualPricerByBgm::smileCorrection: abs(result/deflator) > 1. Ratio: "
                        + (result / deflator) + " result: " + result
                        + " deflator: " + deflator);

        return result;
    }

    private double callSpreadPrice(double previousForward,
                                   double nextForward,
                                   double previousStrike,
                                   double nextStrike,
                                   double deflator,
                                   double previousVariance,
                                   double nextVariance) {
        final double nextCall = blackFormula(Option.Type.Call, nextStrike,
                nextForward, Math.sqrt(nextVariance), deflator, 0.0);
        final double previousCall = blackFormula(Option.Type.Call,
                previousStrike, previousForward, Math.sqrt(previousVariance),
                deflator, 0.0);

        QL_REQUIRE(nextCall < previousCall,
                "RangeAccrualPricerByBgm::callSpreadPrice: nextCall > previousCall"
                        + "\n nextCall: strike :" + nextStrike
                        + "; variance: " + nextVariance
                        + " adjusted initial value " + nextForward
                        + "\n previousCall: strike :" + previousStrike
                        + "; variance: " + previousVariance
                        + " adjusted initial value " + previousForward);

        final double result =
                (previousCall - nextCall) / (nextStrike - previousStrike);

        return result;
    }
}
