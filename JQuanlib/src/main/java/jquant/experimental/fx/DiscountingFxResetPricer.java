package jquant.experimental.fx;

import jquant.Currency;
import jquant.Handle;
import jquant.Money;
import jquant.Quote;
import jquant.Settings;
import jquant.currencies.ExchangeRateManager;
import jquant.ExchangeRate;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.TimeUtils;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * FX-reset pricer based on spot FX and two discount curves.
 *
 * <p>The returned FX rate is expressed in units of resettable-leg currency per
 * unit of constant-leg currency. Historical observations are obtained from
 * {@link ExchangeRateManager} on the reset fixing date; future observations
 * are projected to the reset value date.
 *
 * <p>Port of QuantLib {@code ql/experimental/fx/fxresetcashflows.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/fx/fxresetcashflows.cpp
 */
public class DiscountingFxResetPricer extends FxResetPricer {
    private final Currency constantLegCurrency_;
    private final Currency resettableLegCurrency_;
    private final Handle<YieldTermStructure> constantLegCurve_;
    private final Handle<YieldTermStructure> resettableLegCurve_;
    private final Handle<Quote> spotFx_;
    private final boolean spotIsResettablePerConstant_;
    private final Date spotFxSettleDate_;

    public DiscountingFxResetPricer(Currency constantLegCurrency,
                                    Currency resettableLegCurrency,
                                    Handle<YieldTermStructure> constantLegCurve,
                                    Handle<YieldTermStructure> resettableLegCurve,
                                    Handle<Quote> spotFx,
                                    boolean spotIsResettablePerConstant,
                                    Date spotFxSettleDate) {
        constantLegCurrency_ = constantLegCurrency;
        resettableLegCurrency_ = resettableLegCurrency;
        constantLegCurve_ = constantLegCurve;
        resettableLegCurve_ = resettableLegCurve;
        spotFx_ = spotFx;
        spotIsResettablePerConstant_ = spotIsResettablePerConstant;
        spotFxSettleDate_ = spotFxSettleDate == null
                ? new Date() : spotFxSettleDate.copy();

        QL_REQUIRE(constantLegCurve_ != null && !constantLegCurve_.empty()
                        && resettableLegCurve_ != null && !resettableLegCurve_.empty(),
                "Discounting term structure handle is empty.");
        QL_REQUIRE(spotFx_ != null && !spotFx_.empty(), "FX spot quote handle is empty.");
        registerWith(constantLegCurve_.get());
        registerWith(resettableLegCurve_.get());
        registerWith(spotFx_.get());
    }

    @Override
    public double fxRate(final FxReset reset) {
        Date referenceDate = resettableLegCurve_.currentLink().referenceDate();
        Date today = Settings.instance.evaluationDate().Date();

        if (TimeUtils.less(reset.fixingDate(), today)
                || (TimeUtils.equals(reset.fixingDate(), today)
                && Settings.instance.enforcesTodaysHistoricFixings())) {
            return historicalRate(reset.fixingDate());
        }

        if (TimeUtils.equals(reset.fixingDate(), today)) {
            try {
                return historicalRate(reset.fixingDate());
            } catch (RuntimeException e) {
                // A today's fixing may not have been published yet; forecast it.
            }
        }

        double spot = spotFx_.currentLink().value();
        if (!spotIsResettablePerConstant_) {
            QL_REQUIRE(spot != 0.0, "FX spot quote cannot be zero");
            spot = 1.0 / spot;
        }

        Date settleDate = spotFxSettleDate_.serialNumber() == 0
                ? referenceDate : spotFxSettleDate_;
        double constantSettleDiscount =
                constantLegCurve_.currentLink().discount(settleDate);
        QL_REQUIRE(constantSettleDiscount != 0.0,
                "Discount factor for currency " + currencyLabel(constantLegCurrency_)
                        + " at " + settleDate + " cannot be zero");
        double referenceDateFx =
                spot * resettableLegCurve_.currentLink().discount(settleDate)
                        / constantSettleDiscount;

        double resettableResetDiscount =
                resettableLegCurve_.currentLink().discount(reset.valueDate());
        QL_REQUIRE(resettableResetDiscount != 0.0,
                "Discount factor for currency " + currencyLabel(resettableLegCurrency_)
                        + " at " + reset.valueDate() + " cannot be zero");
        return referenceDateFx * constantLegCurve_.currentLink().discount(reset.valueDate())
                / resettableResetDiscount;
    }

    private double historicalRate(final Date fixingDate) {
        ExchangeRate exchangeRate = ExchangeRateManager.instance().lookup(
                constantLegCurrency_, resettableLegCurrency_, fixingDate);
        double fx = exchangeRate.exchange(new Money(1.0, constantLegCurrency_)).value();
        QL_REQUIRE(fx > 0.0,
                "FX fixing from " + currencyLabel(constantLegCurrency_) + " to "
                        + currencyLabel(resettableLegCurrency_) + " on " + fixingDate
                        + " must be positive");
        return fx;
    }

    public Currency constantLegCurrency() {
        return constantLegCurrency_;
    }

    public Currency resettableLegCurrency() {
        return resettableLegCurrency_;
    }

    private static String currencyLabel(Currency currency) {
        return currency == null || currency.empty() ? "" : currency.name();
    }
}
