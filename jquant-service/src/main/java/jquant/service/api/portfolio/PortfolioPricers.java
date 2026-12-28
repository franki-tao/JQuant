package jquant.service.api.portfolio;

import jquant.Handle;
import jquant.Option;
import jquant.Quote;
import jquant.indexes.Currencies;
import jquant.instruments.FxForward;
import jquant.instruments.MakeOIS;
import jquant.instruments.Swap;
import jquant.portfolio.PortfolioRiskEngine.Position;
import jquant.pricingengines.DiscountingBondEngine;
import jquant.pricingengines.forward.DiscountingFxForwardEngine;
import jquant.quotes.SimpleQuote;
import jquant.service.api.bond.BondPricingService;
import jquant.service.api.curve.OisCurveFactory;
import jquant.service.api.fxforward.FxForwardPricingService;
import jquant.service.api.fxoption.FxOptionPricingService;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Period;

import java.time.LocalDate;

import static jquant.service.common.QuantTypeMapper.*;

/** Fixed contract terms are reused in every state, including contractual FX strikes. */
final class PortfolioPricers {
    private PortfolioPricers() {}

    static Position<PortfolioMarket> position(PortfolioRequest.Trade trade, LocalDate asOf) {
        var terms = trade.terms();
        String currency = terms instanceof PortfolioRequest.Ois o ? o.currency().name()
                : terms instanceof PortfolioRequest.Bond b ? b.currency().name() : "USD";
        return new Position<>(trade.id(), trade.book(), currency, trade.quantity(), market -> {
            if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("pricing interrupted");
            if (terms instanceof PortfolioRequest.Ois o) {
                dates(asOf, o.startDate(), o.maturityDate());
                require(Double.isFinite(o.fixedRate()), "invalid fixed rate");
                var curve = new Handle<>(discount(market, currency, o.maturityDate()), true);
                var index = OisCurveFactory.indexOnCurve(currency.equals("USD") ? "SOFR" : "ESTR", curve);
                var swap = new MakeOIS(new Period(), index)
                        .withEffectiveDate(toQuantDate(o.startDate()))
                        .withTerminationDate(toQuantDate(o.maturityDate()))
                        .withType(Swap.Type.Payer)
                        .withNominal(positive(o.notional()))
                        .withFixedRate(o.fixedRate())
                        .withTelescopicValueDates(true)
                        .withDiscountingTermStructure(curve)
                        .makeSwap();
                return swap.NPV();
            }
            if (terms instanceof PortfolioRequest.Bond b) {
                dates(asOf, b.issueDate(), b.maturityDate());
                require(b.settlementDays() >= 0 && b.settlementDays() <= 10, "invalid bond settlementDays");
                require(b.couponRate() >= 0 && Double.isFinite(b.couponRate()), "invalid coupon rate");
                String calendar = b.calendar() == null && currency.equals("EUR") ? "TARGET" : b.calendar();
                var bond = BondPricingService.fixedRateBond(toQuantDate(b.issueDate()), toQuantDate(b.maturityDate()),
                        toFrequency(b.frequency()), toCalendar(calendar), toDayCounter(b.dayCounter()),
                        toBusinessDayConvention(b.businessDayConvention()), b.settlementDays(),
                        positive(b.faceAmount()), b.couponRate(), 100);
                bond.setPricingEngine(new DiscountingBondEngine(
                        new Handle<>(discount(market, currency, b.maturityDate()), true)));
                return bond.NPV();
            }
            if (terms instanceof PortfolioRequest.Forward f) {
                dates(asOf, asOf, f.valueDate());
                var calendar = FxForwardPricingService.jointCalendar();
                require(calendar.isBusinessDay(toQuantDate(f.valueDate())), "invalid FX value date");
                var contract = new FxForward(positive(f.eurNotional()), Currencies.eur(), Currencies.usd(),
                        positive(f.contractedForward()), toQuantDate(f.valueDate()), false,
                        OisCurveFactory.DEFAULT_SETTLEMENT_DAYS, calendar);
                contract.setPricingEngine(new DiscountingFxForwardEngine(
                        new Handle<>(discount(market, "EUR", f.valueDate()), true),
                        new Handle<>(discount(market, "USD", f.valueDate()), true),
                        new Handle<Quote>(new SimpleQuote(market.fx()), true)));
                return contract.npvTargetCurrency();
            }
            if (terms instanceof PortfolioRequest.FxOption opt) {
                dates(asOf, asOf, opt.expiryDate());
                return positive(opt.eurNotional()) * FxOptionPricingService.europeanOption(
                        toQuantDate(asOf), toQuantDate(opt.expiryDate()),
                        discount(market, "USD", opt.expiryDate()), discount(market, "EUR", opt.expiryDate()),
                        market.fx(), market.vol(), positive(opt.strike()),
                        opt.optionType() == PortfolioRequest.OptionType.CALL ? Option.Type.Call : Option.Type.Put).NPV();
            }
            throw new IllegalArgumentException("unsupported terms");
        });
    }

    private static YieldTermStructure discount(PortfolioMarket market, String currency, LocalDate date) {
        var curve = market.curve(currency);
        require(!date.isAfter(toLocalDate(curve.maxDate())), "maturity beyond " + currency + " curve");
        return curve;
    }

    private static void dates(LocalDate asOf, LocalDate start, LocalDate end) {
        require(start.getYear() >= 1901 && end.getYear() < 2200 && start.isBefore(end) && asOf.isBefore(end),
                "expected valid dates and unexpired trade");
    }

    private static double positive(double x) {
        require(Double.isFinite(x) && x > 0, "notional and strike must be positive and finite");
        return x;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
}
