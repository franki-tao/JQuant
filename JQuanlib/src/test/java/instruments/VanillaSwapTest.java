package instruments;

import jquant.CashFlow;
import jquant.Compounding;
import jquant.Handle;
import jquant.RelinkableHandle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.BlackIborCouponPricer;
import jquant.cashflows.CashflowUtil;
import jquant.cashflows.FixedRateLeg;
import jquant.cashflows.IborCoupon;
import jquant.cashflows.IborLeg;
import jquant.indexes.Bbsw;
import jquant.indexes.Currencies;
import jquant.indexes.Euribor;
import jquant.indexes.Euribor6M;
import jquant.indexes.GBPLibor;
import jquant.indexes.IborIndex;
import jquant.instruments.MakeVanillaSwap;
import jquant.instruments.Swap;
import jquant.instruments.VanillaSwap;
import jquant.patterns.Observable;
import jquant.patterns.Observer;
import jquant.pricingengines.DiscountingMultiLegSwapEngine;
import jquant.pricingengines.DiscountingSwapEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.volatility.optionlet.ConstantOptionletVolatility;
import jquant.termstructures.volatility.optionlet.OptionletVolatilityStructure;
import jquant.termstructures.yield.DepositRateHelper;
import jquant.termstructures.yield.FlatForward;
import jquant.termstructures.yield.PiecewiseYieldCurve;
import jquant.termstructures.yield.RateHelper;
import jquant.termstructures.yield.SwapRateHelper;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import jquant.time.calendars.JointCalendar;
import jquant.time.calendars.NullCalendar;
import jquant.time.calendars.Taiwan;
import jquant.time.calendars.Target;
import jquant.time.calendars.UnitedStates;
import jquant.time.daycounters.Actual360;
import jquant.time.daycounters.Actual365Fixed;
import jquant.time.daycounters.SimpleDayCounter;
import jquant.time.daycounters.Thirty360;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Official tests for the vanilla swap, ported from
 * {@code test-suite/swap.cpp}, plus the pre-existing combined cached-value /
 * fair-rate check and the swap leg of
 * {@code piecewiseyieldcurve.cpp}'s log-linear consistency case.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/test-suite/swap.cpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/test-suite/piecewiseyieldcurve.cpp
 */
public class VanillaSwapTest {
    /**
     * As QuantLib's {@code QuantLibGlobalFixture}, run each test on the
     * known-good date 16 September 2015 unless the test overrides it.
     */
    private SavedSettings globalFixture_;

    @BeforeEach
    public void setUp() {
        globalFixture_ = new SavedSettings();
        Settings.instance.evaluationDate().equal(new Date(16, Month.SEPTEMBER, 2015));
    }

    @AfterEach
    public void tearDown() {
        globalFixture_.restore();
    }

    @Test
    public void testCachedValueAndFairRate() {
        // 17 Jun 2002, flat 5% continuous Actual/365 from settlement, payer
        // 10y fixed 6% annual 30/360 vs 6m Euribor plus 1bp. The official
        // cached NPV is -5.872863313209 with at-par coupons within 1e-11 and
        // -5.872342992212 with indexed coupons.
        boolean usingAtParCoupons = IborCoupon.Settings.instance().usingAtParCoupons();
        double cachedNPV = usingAtParCoupons ? -5.872863313209 : -5.872342992212;
        Date saved = Settings.instance.evaluationDate().Date().copy();
        try {
            Date today = new Date(17, Month.JUNE, 2002);
            Settings.instance.evaluationDate().equal(today);
            Calendar target = new Target();
            Date settlement = target.advance(today, 2, TimeUnit.DAYS,
                    BusinessDayConvention.FOLLOWING, false);
            YieldTermStructure curve = new FlatForward(settlement, 0.05, new Actual365Fixed(),
                    Compounding.Continuous, Frequency.ANNUAL);
            IborIndex euribor6m = euribor(curve);
            VanillaSwap payer = makeSwap(VanillaSwap.Type.Payer, settlement, 10, 0.06, 0.001,
                    euribor6m, curve);
            VanillaSwap receiver = makeSwap(VanillaSwap.Type.Receiver, settlement, 10, 0.06, 0.001,
                    euribor6m, curve);
            assertEquals(cachedNPV, payer.NPV(), 1.0e-11);
            assertEquals(-cachedNPV, receiver.NPV(), 1.0e-11);
            assertTrue(Math.abs(payer.fairRate() - 0.06) > 1.0e-4);
            assertEquals(payer.fairRate(), receiver.fairRate(), 1.0e-12);

            double[] lengths = {1, 5, 10};
            double[] spreads = {0.0, 0.001, -0.001};
            for (double length : lengths) {
                for (double spread : spreads) {
                    VanillaSwap probe = makeSwap(VanillaSwap.Type.Payer, settlement, (int) length,
                            0.0, spread, euribor6m, curve);
                    double fair = probe.fairRate();
                    VanillaSwap repriced = makeSwap(VanillaSwap.Type.Payer, settlement, (int) length,
                            fair, spread, euribor6m, curve);
                    assertEquals(0.0, repriced.NPV(), 1.0e-10);
                }
            }
        } finally {
            Settings.instance.evaluationDate().equal(saved);
        }
    }

    @Test
    public void testSwapHelpersOnLogLinearCurve() {
        Date saved = Settings.instance.evaluationDate().Date().copy();
        try {
            Date today = new Date(15, Month.JANUARY, 2025);
            Settings.instance.evaluationDate().equal(today);
            Calendar target = new Target();
            Date settlement = target.advance(today, 2, TimeUnit.DAYS,
                    BusinessDayConvention.FOLLOWING, false);
            DayCounter depositDayCount = new Actual360(false);
            SimpleQuote depositQuote = new SimpleQuote(0.04496);
            RateHelper deposit = new DepositRateHelper(
                    new Handle<>(depositQuote, true),
                    new Period(6, TimeUnit.MONTHS),
                    2, target, BusinessDayConvention.MODIFIED_FOLLOWING, false, depositDayCount);

            // piecewiseyieldcurve.cpp swapData, percent.
            double[][] swaps = {{1, 4.54}, {2, 4.63}, {5, 4.99}};
            List<RateHelper> helpers = new ArrayList<>();
            helpers.add(deposit);
            List<SimpleQuote> quotes = new ArrayList<>();
            List<SwapRateHelper> swapHelpers = new ArrayList<>();
            IborIndex index = euribor(new FlatForward(settlement, 0.05, depositDayCount,
                    Compounding.Continuous, Frequency.ANNUAL));
            for (double[] row : swaps) {
                SimpleQuote quote = new SimpleQuote(row[1] / 100.0);
                quotes.add(quote);
                SwapRateHelper helper = new SwapRateHelper(
                        new Handle<>(quote, true),
                        new Period((int) row[0], TimeUnit.YEARS),
                        target, Frequency.ANNUAL, BusinessDayConvention.UNADJUSTED,
                        new Thirty360(Thirty360.Convention.BondBasis), index);
                swapHelpers.add(helper);
                helpers.add(helper);
            }

            PiecewiseYieldCurve curve = new PiecewiseYieldCurve(settlement, helpers, depositDayCount);
            assertEquals(1, curve.bootstrapIterations());
            assertEquals(0.04496, deposit.impliedQuote(), 1.0e-9);
            double maxError = 0.0;
            for (int i = 0; i < swapHelpers.size(); i++) {
                double error = Math.abs(swapHelpers.get(i).impliedQuote() - quotes.get(i).value());
                maxError = Math.max(maxError, error);
                assertEquals(swaps[i][1] / 100.0, swapHelpers.get(i).impliedQuote(), 1.0e-9);
                assertEquals(swaps[i][1] / 100.0, quotes.get(i).value(), 0.0);
            }
            assertTrue(maxError <= 1.0e-9);
            assertEquals(0.04496, depositQuote.value(), 0.0);

            // 2 Jan 2025: the 1-year maturity is 6 Jan 2026. With indexed
            // coupons the last 6-month coupon's estimation period ends at
            // the index maturity (7 Jan 2026), so the maturity pillar is
            // before the date the forward uses; the next node then changes
            // the earlier fair rate and the bootstrap has to pass again.
            // This scenario needs indexed coupons: at-par coupons end the
            // estimation period at the accrual end, on the pillar, so the
            // global setting is switched and restored around it.
            boolean savedAtPar = IborCoupon.Settings.instance().usingAtParCoupons();
            try {
                IborCoupon.Settings.instance().createIndexedCoupons();
                Date rolled = new Date(2, Month.JANUARY, 2025);
                Settings.instance.evaluationDate().equal(rolled);
                Date rolledSettlement = target.advance(rolled, 2, TimeUnit.DAYS,
                        BusinessDayConvention.FOLLOWING, false);
                SimpleQuote rolledDepositQuote = new SimpleQuote(0.04496);
                RateHelper rolledDeposit = new DepositRateHelper(
                        new Handle<>(rolledDepositQuote, true),
                        new Period(6, TimeUnit.MONTHS),
                        2, target, BusinessDayConvention.MODIFIED_FOLLOWING, false, depositDayCount);
                IborIndex rolledIndex = euribor(new FlatForward(rolledSettlement, 0.05, depositDayCount,
                        Compounding.Continuous, Frequency.ANNUAL));
                List<RateHelper> maturityPillars = new ArrayList<>();
                maturityPillars.add(rolledDeposit);
                List<SimpleQuote> rolledQuotes = new ArrayList<>();
                for (double[] row : swaps) {
                    SimpleQuote quote = new SimpleQuote(row[1] / 100.0);
                    rolledQuotes.add(quote);
                    maturityPillars.add(new SwapRateHelper(
                            new Handle<>(quote, true),
                            new Period((int) row[0], TimeUnit.YEARS),
                            target, Frequency.ANNUAL, BusinessDayConvention.UNADJUSTED,
                            new Thirty360(Thirty360.Convention.BondBasis), rolledIndex,
                            SwapRateHelper.Pillar.MaturityDate));
                }
                assertTrue(TimeUtils.less(maturityPillars.get(1).pillarDate(),
                        maturityPillars.get(1).latestRelevantDate()));
                PiecewiseYieldCurve retried = new PiecewiseYieldCurve(
                        rolledSettlement, maturityPillars, depositDayCount);
                assertTrue(retried.bootstrapIterations() >= 2);
                for (int i = 0; i < rolledQuotes.size(); i++) {
                    assertEquals(rolledQuotes.get(i).value(),
                            maturityPillars.get(i + 1).impliedQuote(), 1.0e-9);
                    assertEquals(swaps[i][1] / 100.0, rolledQuotes.get(i).value(), 0.0);
                }
            } finally {
                if (savedAtPar)
                    IborCoupon.Settings.instance().createAtParCoupons();
                else
                    IborCoupon.Settings.instance().createIndexedCoupons();
            }
        } finally {
            Settings.instance.evaluationDate().equal(saved);
        }
    }

    // ------------------------------------------------------------------
    // Official swap.cpp cases
    // ------------------------------------------------------------------

    private static final class CommonVars {
        Date today, settlement;
        VanillaSwap.Type type = VanillaSwap.Type.Payer;
        double nominal = 100.0;
        Calendar calendar;
        BusinessDayConvention fixedConvention = BusinessDayConvention.UNADJUSTED;
        BusinessDayConvention floatingConvention = BusinessDayConvention.MODIFIED_FOLLOWING;
        Frequency fixedFrequency = Frequency.ANNUAL;
        Frequency floatingFrequency = Frequency.SEMIANNUAL;
        DayCounter fixedDayCount = new Thirty360(Thirty360.Convention.BondBasis);
        IborIndex index;
        int settlementDays = 2;
        final RelinkableHandle<YieldTermStructure> termStructure = new RelinkableHandle<>();

        CommonVars() {
            index = new Euribor(new Period(floatingFrequency), termStructure);
            calendar = index.fixingCalendar();
            today = calendar.adjust(Settings.instance.evaluationDate().Date(),
                    BusinessDayConvention.FOLLOWING);
            settlement = calendar.advance(today, settlementDays, TimeUnit.DAYS);
            termStructure.linkTo(flatRate(settlement, 0.05, new Actual365Fixed()), true);
        }

        VanillaSwap makeSwap(int length, double fixedRate, double floatingSpread) {
            return makeSwap(length, fixedRate, floatingSpread, DateGenerationRule.FORWARD);
        }

        VanillaSwap makeSwap(int length, double fixedRate, double floatingSpread,
                             DateGenerationRule rule) {
            Date maturity = calendar.advance(settlement, length, TimeUnit.YEARS,
                    floatingConvention);
            Schedule fixedSchedule = new Schedule(settlement, maturity,
                    new Period(fixedFrequency), calendar, fixedConvention, fixedConvention,
                    rule, false, new Date(), new Date());
            Schedule floatSchedule = new Schedule(settlement, maturity,
                    new Period(floatingFrequency), calendar, floatingConvention,
                    floatingConvention, rule, false, new Date(), new Date());
            VanillaSwap swap = new VanillaSwap(type, nominal, fixedSchedule, fixedRate,
                    fixedDayCount, floatSchedule, index, floatingSpread, index.dayCounter());
            swap.setPricingEngine(new DiscountingSwapEngine(termStructure));
            return swap;
        }
    }

    @Test
    public void testFairRate() {
        CommonVars vars = new CommonVars();

        int[] lengths = {1, 2, 5, 10, 20};
        double[] spreads = {-0.001, -0.01, 0.0, 0.01, 0.001};

        for (int length : lengths) {
            for (double spread : spreads) {
                VanillaSwap swap = vars.makeSwap(length, 0.0, spread);
                swap = vars.makeSwap(length, swap.fairRate(), spread);
                assertTrue(Math.abs(swap.NPV()) <= 1.0e-10,
                        "recalculating with implied rate: length " + length
                                + " years, spread " + spread + ", value " + swap.NPV());
            }
        }
    }

    @Test
    public void testFairSpread() {
        CommonVars vars = new CommonVars();

        int[] lengths = {1, 2, 5, 10, 20};
        double[] rates = {0.04, 0.05, 0.06, 0.07};

        for (int length : lengths) {
            for (double rate : rates) {
                VanillaSwap swap = vars.makeSwap(length, rate, 0.0);
                swap = vars.makeSwap(length, rate, swap.fairSpread());
                assertTrue(Math.abs(swap.NPV()) <= 1.0e-10,
                        "recalculating with implied spread: length " + length
                                + " years, rate " + rate + ", value " + swap.NPV());
            }
        }
    }

    @Test
    public void testRateDependency() {
        CommonVars vars = new CommonVars();

        int[] lengths = {1, 2, 5, 10, 20};
        double[] spreads = {-0.001, -0.01, 0.0, 0.01, 0.001};
        double[] rates = {0.03, 0.04, 0.05, 0.06, 0.07};

        for (int length : lengths) {
            for (double spread : spreads) {
                double[] swapValues = new double[rates.length];
                for (int i = 0; i < rates.length; i++) {
                    VanillaSwap swap = vars.makeSwap(length, rates[i], spread);
                    swapValues[i] = swap.NPV();
                }
                for (int i = 0; i + 1 < swapValues.length; i++) {
                    assertTrue(swapValues[i] >= swapValues[i + 1],
                            "NPV is increasing with the fixed rate in a swap: length "
                                    + length + " years, value " + swapValues[i]
                                    + " paying fixed rate " + rates[i] + ", value "
                                    + swapValues[i + 1] + " paying fixed rate " + rates[i + 1]);
                }
            }
        }
    }

    @Test
    public void testSpreadDependency() {
        CommonVars vars = new CommonVars();

        int[] lengths = {1, 2, 5, 10, 20};
        double[] rates = {0.04, 0.05, 0.06, 0.07};
        double[] spreads = {-0.01, -0.002, -0.001, 0.0, 0.001, 0.002, 0.01};

        for (int length : lengths) {
            for (double rate : rates) {
                double[] swapValues = new double[spreads.length];
                for (int i = 0; i < spreads.length; i++) {
                    VanillaSwap swap = vars.makeSwap(length, rate, spreads[i]);
                    swapValues[i] = swap.NPV();
                }
                for (int i = 0; i + 1 < swapValues.length; i++) {
                    assertTrue(swapValues[i] <= swapValues[i + 1],
                            "NPV is decreasing with the floating spread in a swap: length "
                                    + length + " years, value " + swapValues[i]
                                    + " receiving spread " + spreads[i] + ", value "
                                    + swapValues[i + 1] + " receiving spread " + spreads[i + 1]);
                }
            }
        }
    }

    @Test
    public void testInArrears() {
        CommonVars vars = new CommonVars();

        /* See Hull, 4th ed., page 550
           Note: the calculation in the book is wrong (work out the
           adjustment and you'll get 0.05 + 0.000115 T1)
        */
        Date maturity = vars.today.add(new Period(5, TimeUnit.YEARS));
        Calendar calendar = new NullCalendar();
        Schedule schedule = new Schedule(vars.today, maturity,
                new Period(Frequency.ANNUAL), calendar,
                BusinessDayConvention.FOLLOWING, BusinessDayConvention.FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());
        DayCounter dayCounter = new SimpleDayCounter();
        List<Double> nominals = List.of(100000000.0);
        IborIndex index = new IborIndex("dummy", new Period(1, TimeUnit.YEARS), 0,
                Currencies.eur(), calendar, BusinessDayConvention.FOLLOWING, false,
                dayCounter, vars.termStructure);
        double oneYear = 0.05;
        double r = Math.log(1.0 + oneYear);
        vars.termStructure.linkTo(flatRate(vars.today, r, dayCounter), true);

        List<Double> coupons = List.of(oneYear);
        List<CashFlow> fixedLeg = new FixedRateLeg(schedule)
                .withNotionals(nominals)
                .withCouponRates(coupons, dayCounter)
                .leg();

        List<Double> gearings = new ArrayList<>();
        List<Double> spreads = new ArrayList<>();
        int fixingDays = 0;

        double capletVolatility = 0.22;
        Handle<OptionletVolatilityStructure> vol = new Handle<>(
                new ConstantOptionletVolatility(vars.today, new NullCalendar(),
                        BusinessDayConvention.FOLLOWING,
                        new Handle<>(new SimpleQuote(capletVolatility), true), dayCounter), false);
        BlackIborCouponPricer pricer = new BlackIborCouponPricer(vol);

        List<CashFlow> floatingLeg = new IborLeg(schedule, index)
                .withNotionals(nominals)
                .withPaymentDayCounter(dayCounter)
                .withFixingDays(fixingDays)
                .withGearings(gearings)
                .withSpreads(spreads)
                .inArrears(true)
                .leg();
        CashflowUtil.setCouponPricer(floatingLeg, pricer);

        Swap swap = new Swap(floatingLeg, fixedLeg);
        swap.setPricingEngine(new DiscountingMultiLegSwapEngine(vars.termStructure));

        double storedValue = -144813.0;
        double tolerance = 1.0;
        assertTrue(Math.abs(swap.NPV() - storedValue) <= tolerance,
                "Wrong NPV calculation: expected " + storedValue
                        + ", calculated " + swap.NPV());
    }

    @Test
    public void testCachedValue() {
        SavedSettings backup = new SavedSettings();
        try {
            boolean usingAtParCoupons = IborCoupon.Settings.instance().usingAtParCoupons();

            CommonVars vars = new CommonVars();

            vars.today = new Date(17, Month.JUNE, 2002);
            Settings.instance.evaluationDate().equal(vars.today);
            vars.settlement = vars.calendar.advance(vars.today, vars.settlementDays,
                    TimeUnit.DAYS);
            vars.termStructure.linkTo(flatRate(vars.settlement, 0.05,
                    new Actual365Fixed()), true);

            VanillaSwap swap = vars.makeSwap(10, 0.06, 0.001);

            assertEquals(2, swap.numberOfLegs(), "failed to return correct number of legs");

            double cachedNPV = usingAtParCoupons ? -5.872863313209 : -5.872342992212;
            assertEquals(cachedNPV, swap.NPV(), 1.0e-11,
                    "failed to reproduce cached swap value");
        } finally {
            backup.restore();
        }
    }

    @Test
    public void testThirdWednesdayAdjustment() {
        CommonVars vars = new CommonVars();

        VanillaSwap swap = vars.makeSwap(1, 0.0, -0.001,
                DateGenerationRule.THIRD_WEDNESDAY_INCLUSIVE);

        assertTrue(TimeUtils.equals(swap.floatingSchedule().startDate(),
                new Date(16, Month.SEPTEMBER, 2015)), "Wrong Start Date "
                + swap.floatingSchedule().startDate());
        assertTrue(TimeUtils.equals(swap.floatingSchedule().endDate(),
                new Date(21, Month.SEPTEMBER, 2016)), "Wrong End Date "
                + swap.floatingSchedule().endDate());
    }

    private static final class Flag implements Observer {
        private boolean up_ = false;
        private final Set<Observable> observables_ = new HashSet<>();

        public void registerWith(Observable observable) {
            observable.registerObserver(this);
            observables_.add(observable);
        }

        public void unregisterWith(Observable observable) {
            observable.unregisterObserver(this);
            observables_.remove(observable);
        }

        public void unregisterWithAll() {
            for (Observable observable : observables_)
                observable.unregisterObserver(this);
            observables_.clear();
        }

        public void update() {
            up_ = true;
        }

        public void lower() {
            up_ = false;
        }

        public boolean isUp() {
            return up_;
        }
    }

    @Test
    public void testNotifications() {
        SavedSettings backup = new SavedSettings();
        try {
            CommonVars vars = new CommonVars();

            Date spot = vars.calendar.advance(vars.today, 2, TimeUnit.DAYS);
            double nominal = 100000.0;

            Schedule schedule = new jquant.time.MakeSchedule()
                    .from(spot)
                    .to(vars.calendar.advance(spot, 2, TimeUnit.YEARS))
                    .withCalendar(vars.calendar)
                    .withFrequency(Frequency.SEMIANNUAL)
                    .backwards()
                    .toSchedule();

            RelinkableHandle<YieldTermStructure> forecastHandle = new RelinkableHandle<>();
            forecastHandle.linkTo(flatRate(0.02, new Actual365Fixed()), true);

            RelinkableHandle<YieldTermStructure> discountHandle = new RelinkableHandle<>();
            discountHandle.linkTo(flatRate(0.02, new Actual365Fixed()), true);

            IborIndex index = new Euribor6M(forecastHandle);

            VanillaSwap swap = new VanillaSwap(VanillaSwap.Type.Payer, nominal,
                    schedule, 0.03, new Actual365Fixed(), schedule, index, 0.0,
                    new Actual365Fixed());
            swap.setPricingEngine(new DiscountingSwapEngine(discountHandle));
            swap.NPV();

            Flag flag = new Flag();
            flag.registerWith(swap);
            flag.lower();

            forecastHandle.linkTo(flatRate(0.03, new Actual365Fixed()), true);

            assertTrue(flag.isUp(), "swap was not notified of curve change");
        } finally {
            backup.restore();
        }
    }

    @Test
    public void testFixedTenorInferenceWithTerminationDate() {
        SavedSettings backup = new SavedSettings();
        try {
            Date today = new Date(15, Month.JANUARY, 2026);
            Settings.instance.evaluationDate().equal(today);

            RelinkableHandle<YieldTermStructure> yts = new RelinkableHandle<>();
            yts.linkTo(flatRate(0.03, new Actual365Fixed()), true);

            IborIndex gbpIndex = new GBPLibor(new Period(6, TimeUnit.MONTHS), yts);
            IborIndex audIndex = new Bbsw(new Period(6, TimeUnit.MONTHS), yts);

            Date startDate = new Date(19, Month.JANUARY, 2026);

            // GBP 10Y: should infer Semiannual (6M) fixed tenor
            Date endDate10Y = startDate.add(new Period(10, TimeUnit.YEARS));
            VanillaSwap gbp10Y = new MakeVanillaSwap(new Period(10, TimeUnit.YEARS), gbpIndex)
                    .withFixedRate(0.03)
                    .withEffectiveDate(startDate)
                    .withTerminationDate(endDate10Y)
                    .makeSwap();
            assertEquals(20, gbp10Y.fixedSchedule().size() - 1,
                    "GBP 10Y swap via withTerminationDate: expected 20 fixed periods");

            // GBP 6M: should infer Annual (1Y) fixed tenor
            Date endDate6M = startDate.add(new Period(6, TimeUnit.MONTHS));
            VanillaSwap gbp6M = new MakeVanillaSwap(new Period(6, TimeUnit.MONTHS), gbpIndex)
                    .withFixedRate(0.03)
                    .withEffectiveDate(startDate)
                    .withTerminationDate(endDate6M)
                    .makeSwap();
            assertEquals(1, gbp6M.fixedSchedule().size() - 1,
                    "GBP 6M swap via withTerminationDate: expected 1 fixed period");

            // AUD 5Y: should infer Semiannual (6M) fixed tenor
            Date endDate5Y = startDate.add(new Period(5, TimeUnit.YEARS));
            VanillaSwap aud5Y = new MakeVanillaSwap(new Period(5, TimeUnit.YEARS), audIndex)
                    .withFixedRate(0.03)
                    .withEffectiveDate(startDate)
                    .withTerminationDate(endDate5Y)
                    .makeSwap();
            assertEquals(10, aud5Y.fixedSchedule().size() - 1,
                    "AUD 5Y swap via withTerminationDate: expected 10 fixed periods");

            // AUD 2Y: should infer Quarterly (3M) fixed tenor
            Date endDate2Y = startDate.add(new Period(2, TimeUnit.YEARS));
            VanillaSwap aud2Y = new MakeVanillaSwap(new Period(2, TimeUnit.YEARS), audIndex)
                    .withFixedRate(0.03)
                    .withEffectiveDate(startDate)
                    .withTerminationDate(endDate2Y)
                    .makeSwap();
            assertEquals(8, aud2Y.fixedSchedule().size() - 1,
                    "AUD 2Y swap via withTerminationDate: expected 8 fixed periods");

            // AUD 4Y (boundary): should infer Semiannual (6M) fixed tenor
            Date endDate4Y = startDate.add(new Period(4, TimeUnit.YEARS));
            VanillaSwap aud4Y = new MakeVanillaSwap(new Period(4, TimeUnit.YEARS), audIndex)
                    .withFixedRate(0.03)
                    .withEffectiveDate(startDate)
                    .withTerminationDate(endDate4Y)
                    .makeSwap();
            assertEquals(8, aud4Y.fixedSchedule().size() - 1,
                    "AUD 4Y swap via withTerminationDate: expected 8 fixed periods");

            // AUD 3Y: should infer Quarterly (3M) fixed tenor
            Date endDate3Y = startDate.add(new Period(3, TimeUnit.YEARS));
            VanillaSwap aud3Y = new MakeVanillaSwap(new Period(3, TimeUnit.YEARS), audIndex)
                    .withFixedRate(0.03)
                    .withEffectiveDate(startDate)
                    .withTerminationDate(endDate3Y)
                    .makeSwap();
            assertEquals(12, aud3Y.fixedSchedule().size() - 1,
                    "AUD 3Y swap via withTerminationDate: expected 12 fixed periods");

            // GBP 10Y without withEffectiveDate (settlement-derived start date)
            Date endDateSettlement = today.add(new Period(10, TimeUnit.YEARS));
            VanillaSwap gbpNoEffDate = new MakeVanillaSwap(new Period(10, TimeUnit.YEARS), gbpIndex)
                    .withFixedRate(0.03)
                    .withTerminationDate(endDateSettlement)
                    .makeSwap();
            assertEquals(20, gbpNoEffDate.fixedSchedule().size() - 1,
                    "GBP 10Y without withEffectiveDate: expected 20 fixed periods");

            // withTerminationDate clears the constructor tenor, so the
            // date-based inference should use the 10Y span, not the 6M arg
            VanillaSwap gbpMismatch = new MakeVanillaSwap(new Period(6, TimeUnit.MONTHS), gbpIndex)
                    .withFixedRate(0.03)
                    .withEffectiveDate(startDate)
                    .withTerminationDate(endDate10Y)
                    .makeSwap();
            assertEquals(20, gbpMismatch.fixedSchedule().size() - 1,
                    "GBP 10Y dates with 6M constructor tenor: expected 20 fixed periods");

            // Explicit withFixedLegTenor should always take precedence
            VanillaSwap gbpOverride = new MakeVanillaSwap(new Period(10, TimeUnit.YEARS), gbpIndex)
                    .withFixedRate(0.03)
                    .withEffectiveDate(startDate)
                    .withTerminationDate(endDate10Y)
                    .withFixedLegTenor(new Period(3, TimeUnit.MONTHS))
                    .makeSwap();
            assertEquals(40, gbpOverride.fixedSchedule().size() - 1,
                    "GBP 10Y with explicit 3M fixed tenor: expected 40 fixed periods");
        } finally {
            backup.restore();
        }
    }

    @Test
    public void testSettlementDaysEffectiveDateConflict() {
        SavedSettings backup = new SavedSettings();
        try {
            Date today = new Date(15, Month.JANUARY, 2026);
            Settings.instance.evaluationDate().equal(today);

            RelinkableHandle<YieldTermStructure> yts = new RelinkableHandle<>();
            yts.linkTo(flatRate(0.03, new Actual365Fixed()), true);

            IborIndex index = new Euribor6M(yts);
            Date effectiveDate = new Date(19, Month.JANUARY, 2026);

            // settlementDays first, then effectiveDate
            IllegalArgumentException e1 = assertThrows(IllegalArgumentException.class,
                    () -> new MakeVanillaSwap(new Period(5, TimeUnit.YEARS), index)
                            .withFixedRate(0.03)
                            .withSettlementDays(2)
                            .withEffectiveDate(effectiveDate)
                            .makeSwap());
            assertTrue(e1.getMessage().contains("cannot set both"));

            // effectiveDate first, then settlementDays
            IllegalArgumentException e2 = assertThrows(IllegalArgumentException.class,
                    () -> new MakeVanillaSwap(new Period(5, TimeUnit.YEARS), index)
                            .withFixedRate(0.03)
                            .withEffectiveDate(effectiveDate)
                            .withSettlementDays(2)
                            .makeSwap());
            assertTrue(e2.getMessage().contains("cannot set both"));

            // withSettlementDays alone works
            VanillaSwap swap1 = new MakeVanillaSwap(new Period(5, TimeUnit.YEARS), index)
                    .withFixedRate(0.03)
                    .withSettlementDays(2)
                    .makeSwap();
            assertTrue(TimeUtils.neq(swap1.startDate(), new Date()));

            // withEffectiveDate alone works
            VanillaSwap swap2 = new MakeVanillaSwap(new Period(5, TimeUnit.YEARS), index)
                    .withFixedRate(0.03)
                    .withEffectiveDate(effectiveDate)
                    .makeSwap();
            assertTrue(TimeUtils.equals(swap2.startDate(), effectiveDate));

            // neither set (constructor defaults) works
            VanillaSwap swap3 = new MakeVanillaSwap(new Period(5, TimeUnit.YEARS), index)
                    .withFixedRate(0.03)
                    .makeSwap();
            assertTrue(TimeUtils.neq(swap3.startDate(), new Date()));
        } finally {
            backup.restore();
        }
    }

    @Test
    public void testSpotDateUsesFixingCalendar() {
        SavedSettings backup = new SavedSettings();
        try {
            RelinkableHandle<YieldTermStructure> yts = new RelinkableHandle<>();
            yts.linkTo(flatRate(0.03, new Actual365Fixed()), true);

            Calendar fixingCalendar = new Taiwan();
            Calendar paymentCalendar = new JointCalendar(new Taiwan(),
                    new UnitedStates(UnitedStates.Market.FederalReserve));

            int fixingDays = 2;
            IborIndex index = new IborIndex("Taibor3M", new Period(3, TimeUnit.MONTHS),
                    fixingDays, Currencies.twd(), fixingCalendar,
                    BusinessDayConvention.MODIFIED_FOLLOWING, true,
                    new Actual365Fixed(), yts);

            // 19 January 2026 is the third Monday of January (Martin Luther
            // King's birthday): a US Federal Reserve holiday but a Taiwan
            // business day, so the fixing calendar and the joint payment
            // calendar diverge here.
            Date today = new Date(19, Month.JANUARY, 2026);
            Settings.instance.evaluationDate().equal(today);

            // The correct spot date is defined entirely by the index, i.e. the
            // eval date adjusted and advanced on the fixing calendar.
            Date refDate = fixingCalendar.adjust(today);
            Date expectedStart = index.valueDate(refDate);

            VanillaSwap swap = new MakeVanillaSwap(new Period(1, TimeUnit.YEARS), index)
                    .withFixedRate(0.03)
                    .withFixedLegTenor(new Period(1, TimeUnit.YEARS))
                    .withFixedLegDayCount(new Actual365Fixed())
                    .withFloatingLegCalendar(paymentCalendar)
                    .withFixedLegCalendar(paymentCalendar)
                    .makeSwap();

            assertTrue(TimeUtils.equals(swap.startDate(), expectedStart),
                    "MakeVanillaSwap spot date should be derived on the index "
                            + "fixing calendar: expected " + expectedStart
                            + ", obtained " + swap.startDate());

            // Sanity check: the buggy path pre-adjusted on the joint calendar,
            // which would have rolled 19 January forward to 20 January before
            // the 2-day fixing advance, landing one business day late.
            Date buggyRef = paymentCalendar.adjust(today);
            Date buggyStart = index.valueDate(buggyRef);
            assertFalse(TimeUtils.equals(buggyStart, expectedStart));
        } finally {
            backup.restore();
        }
    }

    @Test
    public void testSpotDateFromNonBusinessEvaluationDate() {
        SavedSettings backup = new SavedSettings();
        try {
            // Saturday
            Date today = new Date(20, Month.JUNE, 2026);
            Settings.instance.evaluationDate().equal(today);

            IborIndex index = new Euribor6M();
            Calendar calendar = index.fixingCalendar();

            // settlement days are counted from the actual trade date,
            // not from the next business day
            Date expectedStart = calendar.advance(today, 2, TimeUnit.DAYS);

            VanillaSwap swap = new MakeVanillaSwap(new Period(5, TimeUnit.YEARS), index)
                    .withFixedRate(0.03)
                    .withSettlementDays(2)
                    .makeSwap();

            assertTrue(TimeUtils.equals(swap.startDate(), expectedStart),
                    "swap start date not calculated from the actual evaluation "
                            + "date: expected " + expectedStart + ", obtained "
                            + swap.startDate());
        } finally {
            backup.restore();
        }
    }

    @Test
    public void testSettlementCalendar() {
        SavedSettings backup = new SavedSettings();
        try {
            // 3 July 2026 is a TARGET business day, but a US holiday
            // (Independence Day observed), so the settlement calendar and the
            // index fixing calendar diverge between here and the spot date.
            Date today = new Date(2, Month.JULY, 2026);
            Settings.instance.evaluationDate().equal(today);

            IborIndex index = new Euribor6M();
            Calendar settlementCalendar = new JointCalendar(new Target(),
                    new UnitedStates(UnitedStates.Market.Settlement));

            Date expectedStart = settlementCalendar.advance(today, 2, TimeUnit.DAYS);

            VanillaSwap swap = new MakeVanillaSwap(new Period(5, TimeUnit.YEARS), index)
                    .withFixedRate(0.03)
                    .withSettlementDays(2)
                    .withSettlementCalendar(settlementCalendar)
                    .makeSwap();

            assertTrue(TimeUtils.equals(swap.startDate(), expectedStart),
                    "swap start date not calculated on the settlement calendar: "
                            + "expected " + expectedStart + ", obtained "
                            + swap.startDate());

            // sanity check: the two calendars must actually diverge here
            assertFalse(TimeUtils.equals(expectedStart,
                    index.fixingCalendar().advance(today, 2, TimeUnit.DAYS)));
        } finally {
            backup.restore();
        }
    }

    @Test
    public void testZeroBpsFairRateAndSpread() {
        CommonVars vars = new CommonVars();
        vars.nominal = 0.0;
        VanillaSwap swap = vars.makeSwap(10, 0.0, 0.0);

        assertFalse(swap.isExpired());
        assertEquals(0.0, swap.legBPS(0), 0.0);
        assertEquals(0.0, swap.legBPS(1), 0.0);

        IllegalArgumentException fairRateException = assertThrows(
                IllegalArgumentException.class, swap::fairRate);
        assertTrue(fairRateException.getMessage().contains("result not available"));
        IllegalArgumentException fairSpreadException = assertThrows(
                IllegalArgumentException.class, swap::fairSpread);
        assertTrue(fairSpreadException.getMessage().contains("result not available"));
    }

    @Test
    public void testExpiredSwapFairRateAndSpread() {
        SavedSettings backup = new SavedSettings();
        try {
            CommonVars vars = new CommonVars();
            VanillaSwap swap = vars.makeSwap(10, 0.0, 0.0);

            Settings.instance.evaluationDate().equal(
                    vars.settlement.add(new Period(20, TimeUnit.YEARS)));

            assertTrue(swap.isExpired());
            IllegalArgumentException fairRateException = assertThrows(
                    IllegalArgumentException.class, swap::fairRate);
            assertTrue(fairRateException.getMessage().contains("result not available"));
            IllegalArgumentException fairSpreadException = assertThrows(
                    IllegalArgumentException.class, swap::fairSpread);
            assertTrue(fairSpreadException.getMessage().contains("result not available"));
        } finally {
            backup.restore();
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static YieldTermStructure flatRate(Date today, double forward, DayCounter dc) {
        return new FlatForward(today, forward, dc,
                Compounding.Continuous, Frequency.ANNUAL);
    }

    private static YieldTermStructure flatRate(double forward, DayCounter dc) {
        return new FlatForward(0, new NullCalendar(), forward, dc,
                Compounding.Continuous, Frequency.ANNUAL);
    }

    private static IborIndex euribor(YieldTermStructure curve) {
        return new IborIndex("Euribor", new Period(6, TimeUnit.MONTHS), 2, new jquant.Currency(),
                new Target(), BusinessDayConvention.MODIFIED_FOLLOWING, false,
                new Actual360(false), new Handle<>(curve, false));
    }

    private static VanillaSwap makeSwap(VanillaSwap.Type type, Date settlement, int length,
                                        double fixedRate, double spread, IborIndex index,
                                        YieldTermStructure curve) {
        Calendar calendar = index.fixingCalendar();
        Date maturity = calendar.advance(settlement, length, TimeUnit.YEARS,
                BusinessDayConvention.MODIFIED_FOLLOWING, false);
        Schedule fixed = new Schedule(settlement, maturity, new Period(Frequency.ANNUAL), calendar,
                BusinessDayConvention.UNADJUSTED, BusinessDayConvention.UNADJUSTED,
                DateGenerationRule.FORWARD, false, new Date(), new Date());
        Schedule floating = new Schedule(settlement, maturity, new Period(Frequency.SEMIANNUAL), calendar,
                BusinessDayConvention.MODIFIED_FOLLOWING, BusinessDayConvention.MODIFIED_FOLLOWING,
                DateGenerationRule.FORWARD, false, new Date(), new Date());
        VanillaSwap swap = new VanillaSwap(type, 100.0, fixed, fixedRate,
                new Thirty360(Thirty360.Convention.BondBasis), floating, index, spread,
                index.dayCounter());
        swap.setPricingEngine(new DiscountingSwapEngine(curve));
        return swap;
    }
}
