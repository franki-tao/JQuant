package jquant.pricingengines.forward;

import jquant.Handle;
import jquant.Quote;
import jquant.instruments.FxForward;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.TimeUtils;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Discounting engine for FX Forward.
 *
 * <p>Port of QuantLib
 * {@code ql/pricingengines/forward/discountingfxforwardengine.{hpp,cpp}}.
 * Each leg is discounted on its own currency curve; the fair forward rate is
 * {@code spot * dfSource / dfTarget}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/pricingengines/forward/discountingfxforwardengine.hpp
 */
public class DiscountingFxForwardEngine extends FxForward.engine {
    private final Handle<YieldTermStructure> sourceCurrencyDiscountCurve_;
    private final Handle<YieldTermStructure> targetCurrencyDiscountCurve_;
    private final Handle<Quote> spotFx_;

    public DiscountingFxForwardEngine(
            Handle<YieldTermStructure> sourceCurrencyDiscountCurve,
            Handle<YieldTermStructure> targetCurrencyDiscountCurve,
            Handle<Quote> spotFx) {
        sourceCurrencyDiscountCurve_ = sourceCurrencyDiscountCurve;
        targetCurrencyDiscountCurve_ = targetCurrencyDiscountCurve;
        spotFx_ = spotFx;
        registerObservable(sourceCurrencyDiscountCurve_.get());
        registerObservable(targetCurrencyDiscountCurve_.get());
        registerObservable(spotFx_.get());
    }

    public Handle<YieldTermStructure> sourceCurrencyDiscountCurve() {
        return sourceCurrencyDiscountCurve_;
    }

    public Handle<YieldTermStructure> targetCurrencyDiscountCurve() {
        return targetCurrencyDiscountCurve_;
    }

    public Handle<Quote> spotFx() {
        return spotFx_;
    }

    @Override
    public void calculate() {
        QL_REQUIRE(!sourceCurrencyDiscountCurve_.empty(),
                "source currency discount curve handle is empty");
        QL_REQUIRE(!targetCurrencyDiscountCurve_.empty(),
                "target currency discount curve handle is empty");
        QL_REQUIRE(!spotFx_.empty(), "spot FX quote handle is empty");

        results_.value = 0.0;
        results_.errorEstimate = Double.NaN;

        final Date maturityDate = arguments_.maturityDate;
        final Date settlementDate = arguments_.settlementDate;

        // Validate that curve reference dates are on or before settlement date
        final Date sourceRefDate =
                sourceCurrencyDiscountCurve_.currentLink().referenceDate();
        final Date targetRefDate =
                targetCurrencyDiscountCurve_.currentLink().referenceDate();
        QL_REQUIRE(TimeUtils.leq(sourceRefDate, settlementDate),
                "source currency discount curve reference date (" + sourceRefDate
                        + ") must be on or before settlement date ("
                        + settlementDate + ")");
        QL_REQUIRE(TimeUtils.leq(targetRefDate, settlementDate),
                "target currency discount curve reference date (" + targetRefDate
                        + ") must be on or before settlement date ("
                        + settlementDate + ")");

        // Get the spot FX rate (targetCurrency/sourceCurrency)
        final double spotFxRate = spotFx_.currentLink().value();
        QL_REQUIRE(spotFxRate > 0.0, "spot FX rate must be positive");

        // Get discount factors from settlement to maturity
        final double dfSource =
                sourceCurrencyDiscountCurve_.currentLink().discount(maturityDate)
                        / sourceCurrencyDiscountCurve_.currentLink().discount(settlementDate);
        final double dfTarget =
                targetCurrencyDiscountCurve_.currentLink().discount(maturityDate)
                        / targetCurrencyDiscountCurve_.currentLink().discount(settlementDate);
        final double dfSourceSettlement =
                sourceCurrencyDiscountCurve_.currentLink().discount(settlementDate);
        final double dfTargetSettlement =
                targetCurrencyDiscountCurve_.currentLink().discount(settlementDate);

        // Calculate fair forward rate: F = S * dfSource / dfTarget
        // This is the forward rate targetCurrency/sourceCurrency
        results_.fairForwardRate = spotFxRate * dfSource / dfTarget;

        // Calculate settlement-date present values of each leg
        // PV of source currency leg (in source currency)
        final double pvSource = arguments_.sourceNominal * dfSource;

        // PV of target currency leg (in target currency)
        final double pvTarget = arguments_.targetNominal * dfTarget;

        // Convert target currency PV to source currency using spot FX rate
        final double pvTargetInSourceCurrency = pvTarget / spotFxRate;

        // Calculate NPV based on direction of trade
        final double npvAtSettlementInSourceCurrency =
                arguments_.paySourceCurrency
                        ? (-pvSource + pvTargetInSourceCurrency)
                        : (pvSource - pvTargetInSourceCurrency);

        final double npvInSourceCurrency =
                npvAtSettlementInSourceCurrency * dfSourceSettlement;
        final double npvInTargetCurrency =
                npvAtSettlementInSourceCurrency * spotFxRate * dfTargetSettlement;

        // Store results - NPV is as of the curve reference date
        results_.value = npvInSourceCurrency;
        results_.npvSourceCurrency = npvInSourceCurrency;
        results_.npvTargetCurrency = npvInTargetCurrency;

        // Store additional results for inspection
        results_.additionalResults.put("spotFx", spotFxRate);
        results_.additionalResults.put("sourceCurrencyDiscountFactor", dfSource);
        results_.additionalResults.put("targetCurrencyDiscountFactor", dfTarget);
        results_.additionalResults.put("sourceCurrencySettlementDiscountFactor",
                dfSourceSettlement);
        results_.additionalResults.put("targetCurrencySettlementDiscountFactor",
                dfTargetSettlement);
        results_.additionalResults.put("sourceCurrencyPV", pvSource);
        results_.additionalResults.put("targetCurrencyPV", pvTarget);
    }
}
