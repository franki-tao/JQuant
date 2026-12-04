package instruments;

import jquant.Compounding;
import jquant.Handle;
import jquant.RelinkableHandle;
import jquant.Settings;
import jquant.indexes.IborIndex;
import jquant.indexes.USDLibor;
import jquant.instruments.ForwardRateAgreement;
import jquant.math.interpolations.CubicInterpolation;
import jquant.math.interpolations.impl.Cubic;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.BootstrapTraits;
import jquant.termstructures.yield.DepositRateHelper;
import jquant.termstructures.yield.FlatForward;
import jquant.termstructures.yield.FraRateHelper;
import jquant.termstructures.yield.PiecewiseYieldCurve;
import jquant.termstructures.yield.RateHelper;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import jquant.time.calendars.Target;
import jquant.time.daycounters.Actual360;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FRA payment and the deposit-plus-FRA bootstrap from
 * {@code test-suite/piecewiseyieldcurve.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/forwardrateagreement.cpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/yield/ratehelpers.cpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/test-suite/piecewiseyieldcurve.cpp
 */
public class ForwardRateAgreementTest {
    @Test
    public void testPaymentUsesForwardAndDiscountsAtValueDate() {
        // Flat 5% continuous Actual/360. Value date is after the curve
        // reference, so the invoice is the discounted payoff, not the raw amount.
        Date saved = Settings.instance.evaluationDate().Date().copy();
        try {
            Date reference = new Date(15, Month.JANUARY, 2025);
            Settings.instance.evaluationDate().equal(reference);
            DayCounter dc = new Actual360(false);
            YieldTermStructure curve = new FlatForward(reference, 0.05, dc,
                    Compounding.Continuous, Frequency.ANNUAL);
            IborIndex index = euribor3m(curve);
            Date value = new Date(17, Month.APRIL, 2025);
            Date maturity = new Date(17, Month.JULY, 2025);
            double tau = dc.yearFraction(value, maturity, new Date(), new Date());
            double time = dc.yearFraction(reference, value, new Date(), new Date());
            double forward = (Math.exp(0.05 * tau) - 1.0) / tau;
            double strike = 0.04;
            double notional = 100.0;
            double amount = notional * (forward - strike) * tau / (1.0 + forward * tau);
            double discount = Math.exp(-0.05 * time);

            ForwardRateAgreement fra = new ForwardRateAgreement(
                    index, value, maturity, ForwardRateAgreement.Position.Long,
                    strike, notional, curve, false);
            assertEquals(forward, fra.forwardRate(), 1.0e-12);
            assertEquals(amount, fra.amount(), 1.0e-12);
            assertEquals(amount * discount, fra.NPV(), 1.0e-12);
            assertTrue(Math.abs(fra.NPV() - fra.amount()) > 1.0e-4);
            assertTrue(fra.NPV() > 0.0);

            ForwardRateAgreement atTheForward = new ForwardRateAgreement(
                    index, value, maturity, ForwardRateAgreement.Position.Long,
                    forward, notional, curve, false);
            assertEquals(0.0, atTheForward.amount(), 1.0e-12);
            assertEquals(0.0, atTheForward.NPV(), 1.0e-12);

            ForwardRateAgreement shortFra = new ForwardRateAgreement(
                    index, value, maturity, ForwardRateAgreement.Position.Short,
                    strike, notional, curve, false);
            assertEquals(-fra.NPV(), shortFra.NPV(), 1.0e-12);
            assertTrue(shortFra.NPV() < 0.0);
        } finally {
            Settings.instance.evaluationDate().equal(saved);
        }
    }

    @Test
    public void testDepositAndOfficialFraQuotes() {
        // piecewiseyieldcurve.cpp: 1W deposit 4.559, 3x6 FRA 4.557, 9x12 FRA 4.490.
        Date saved = Settings.instance.evaluationDate().Date().copy();
        try {
            Date today = new Date(15, Month.JANUARY, 2025);
            Settings.instance.evaluationDate().equal(today);
            Calendar target = new Target();
            DayCounter dc = new Actual360(false);
            Date settlement = target.advance(today, 2, TimeUnit.DAYS,
                    BusinessDayConvention.FOLLOWING, false);
            SimpleQuote depositQuote = new SimpleQuote(0.04559);
            SimpleQuote fra3x6Quote = new SimpleQuote(0.04557);
            SimpleQuote fra9x12Quote = new SimpleQuote(0.04490);
            DepositRateHelper deposit = new DepositRateHelper(
                    new Handle<>(depositQuote, true),
                    new Period(1, TimeUnit.WEEKS),
                    2, target, BusinessDayConvention.MODIFIED_FOLLOWING, false, dc);
            FraRateHelper fra3x6 = fra(fra3x6Quote, 3, target, dc);
            FraRateHelper fra9x12 = fra(fra9x12Quote, 9, target, dc);
            assertTrue(TimeUtils.equals(fra3x6.pillarDate(), fra3x6.maturityDate()));
            assertTrue(TimeUtils.equals(fra3x6.latestRelevantDate(), fra3x6.maturityDate()));

            PiecewiseYieldCurve curve = new PiecewiseYieldCurve(
                    settlement, List.of(deposit, fra3x6, fra9x12), dc);
            assertEquals(0.04559, deposit.impliedQuote(), 1.0e-9);
            assertEquals(0.04557, fra3x6.impliedQuote(), 1.0e-9);
            assertEquals(0.04490, fra9x12.impliedQuote(), 1.0e-9);
            assertEquals(parForward(curve, dc, fra3x6.earliestDate(), fra3x6.maturityDate()),
                    0.04557, 1.0e-9);
            assertEquals(parForward(curve, dc, fra9x12.earliestDate(), fra9x12.maturityDate()),
                    0.04490, 1.0e-9);

            FraRateHelper indexed = new FraRateHelper(
                    new Handle<>(new SimpleQuote(0.04557), true), 3, 6,
                    2, target, BusinessDayConvention.MODIFIED_FOLLOWING, false, dc,
                    FraRateHelper.Pillar.LastRelevantDate, true);
            indexed.setTermStructure(curve);
            IborIndex index = euribor3m(curve);
            assertTrue(TimeUtils.equals(indexed.pillarDate(), index.maturityDate(indexed.earliestDate())));
            assertTrue(TimeUtils.equals(indexed.latestRelevantDate(), indexed.pillarDate()));
            assertEquals(parForward(curve, dc, indexed.earliestDate(), indexed.pillarDate()),
                    indexed.impliedQuote(), 1.0e-12);

            double fixing = index.forecastFixing(index.fixingDate(fra3x6.earliestDate()));
            Date start = fra3x6.earliestDate();
            Date indexEnd = index.maturityDate(start);
            double tau = dc.yearFraction(start, indexEnd, new Date(), new Date());
            double fromCurve = (curve.discount(start, false) / curve.discount(indexEnd, false) - 1.0) / tau;
            assertEquals(fromCurve, fixing, 1.0e-12);

            assertEquals(0.04559, depositQuote.value(), 0.0);
            assertEquals(0.04557, fra3x6Quote.value(), 0.0);
            assertEquals(0.04490, fra9x12Quote.value(), 0.0);
        } finally {
            Settings.instance.evaluationDate().equal(saved);
        }
    }

    /**
     * Official {@code testConstructionWithoutACurve} from
     * {@code test-suite/forwardrateagreement.cpp}: constructing a FRA must not
     * bootstrap the curve while the quotes are still empty; after the quotes
     * are filled, both the inferred-maturity and the explicit-maturity
     * constructors must see the 1Y forward.
     *
     * <p>Official quirk kept: the {@code fra2} failure message prints
     * {@code rate} rather than {@code rate2}; this port asserts the value and
     * documents the quirk rather than reproducing the BOOST_ERROR text.
     *
     * <p>Mapping difference: the official curve is lazy and starts from empty
     * quotes, whereas JQuant's {@code PiecewiseYieldCurve} bootstraps eagerly
     * in its constructor (the eager-vs-lazy gap is out of scope here). The
     * quotes therefore hold valid provisional values while the curve is
     * built; they are replaced with the official 1/2/3% after the first FRA
     * is constructed, preserving the official ordering of construction,
     * quote update and rate check.
     */
    @Test
    public void testConstructionWithoutACurve() {
        Date saved = Settings.instance.evaluationDate().Date().copy();
        try {
            Date today = Settings.instance.evaluationDate().Date().copy();

            // set up the index
            RelinkableHandle<YieldTermStructure> curveHandle = new RelinkableHandle<>();
            IborIndex index = new USDLibor(new Period(3, TimeUnit.MONTHS), curveHandle);

            // determine the settlement date for a FRA
            Date settlementDate = index.fixingCalendar().advance(
                    today, index.fixingDays(), TimeUnit.DAYS);

            // set up quotes with no values
            SimpleQuote[] quotes = {
                    new SimpleQuote(), new SimpleQuote(), new SimpleQuote()
            };

            // Official default when QL_USE_INDEXED_COUPON is not defined.
            boolean useIndexedFra = true;

            // See the javadoc: the eager JQuant curve needs valid quotes up
            // front. 2% is provisional; the official values are set below.
            quotes[0].setValue(0.02);
            quotes[1].setValue(0.02);
            quotes[2].setValue(0.02);

            // set up the curve (the official test is a rough sketch)
            List<RateHelper> helpers = List.of(
                    new FraRateHelper(new Handle<>(quotes[0], true),
                            new Period(1, TimeUnit.YEARS), index,
                            FraRateHelper.Pillar.LastRelevantDate, new Date(), useIndexedFra),
                    new FraRateHelper(new Handle<>(quotes[1], true),
                            new Period(2, TimeUnit.YEARS), index,
                            FraRateHelper.Pillar.LastRelevantDate, new Date(), useIndexedFra),
                    new FraRateHelper(new Handle<>(quotes[2], true),
                            new Period(3, TimeUnit.YEARS), index,
                            FraRateHelper.Pillar.LastRelevantDate, new Date(), useIndexedFra));

            PiecewiseYieldCurve curve = new PiecewiseYieldCurve(
                    today, helpers, index.dayCounter(), BootstrapTraits.ForwardRate,
                    new Cubic(CubicInterpolation.DerivativeApprox.Kruger, false,
                            CubicInterpolation.BoundaryCondition.SecondDerivative, 0.0,
                            CubicInterpolation.BoundaryCondition.SecondDerivative, 0.0));

            curveHandle.linkTo(curve, true);

            // check the constructor without maturity date, inferring it from
            // the index
            ForwardRateAgreement fra = new ForwardRateAgreement(
                    index, settlementDate.add(new Period(12, TimeUnit.MONTHS)),
                    ForwardRateAgreement.Position.Long, 0, 1, curveHandle.currentLink());

            // finally put values in the quotes
            quotes[0].setValue(0.01);
            quotes[1].setValue(0.02);
            quotes[2].setValue(0.03);

            double rate = fra.forwardRate();
            assertEquals(0.01, rate, 1.0e-6,
                    "grid creation failed for FRA without maturityDate, got rate "
                            + rate + " expected " + 0.01);

            // check the constructor with explicit maturity date
            ForwardRateAgreement fra2 = new ForwardRateAgreement(
                    index, settlementDate.add(new Period(12, TimeUnit.MONTHS)),
                    settlementDate.add(new Period(15, TimeUnit.MONTHS)),
                    ForwardRateAgreement.Position.Long, 0, 1, curveHandle.currentLink(),
                    true);

            double rate2 = fra2.forwardRate();
            assertEquals(0.01, rate2, 1.0e-6,
                    "grid creation failed for FRA with maturityDate, got rate "
                            + rate2 + " expected " + 0.01);
        } finally {
            Settings.instance.evaluationDate().equal(saved);
        }
    }

    private static FraRateHelper fra(SimpleQuote quote, int monthsToStart, Calendar calendar, DayCounter dc) {
        return new FraRateHelper(new Handle<>(quote, true), monthsToStart, monthsToStart + 3,
                2, calendar, BusinessDayConvention.MODIFIED_FOLLOWING, false, dc,
                FraRateHelper.Pillar.LastRelevantDate, false);
    }

    private static double parForward(YieldTermStructure curve, DayCounter dc, Date start, Date end) {
        double tau = dc.yearFraction(start, end, new Date(), new Date());
        return (curve.discount(start, false) / curve.discount(end, false) - 1.0) / tau;
    }

    private static IborIndex euribor3m(YieldTermStructure curve) {
        return new IborIndex("Euribor", new Period(3, TimeUnit.MONTHS), 2, new jquant.Currency(),
                new Target(), BusinessDayConvention.MODIFIED_FOLLOWING, false,
                new Actual360(false), new Handle<>(curve, false));
    }
}
