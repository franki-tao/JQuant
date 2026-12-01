package jquant.termstructures;

import jquant.CashFlow;
import jquant.Compounding;
import jquant.ExchangeRate;
import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.CashFlows;
import jquant.cashflows.FixedRateLeg;
import jquant.cashflows.FloatingRateCouponPricer;
import jquant.cashflows.IborCoupon;
import jquant.cashflows.IborCouponPricer;
import jquant.cashflows.IborLeg;
import jquant.cashflows.RateAveraging;
import jquant.cashflows.SimpleCashFlow;
import jquant.cashflows.StubIborCoupon;
import jquant.cashflows.StubIndexSelection;
import jquant.currencies.ExchangeRateManager;
import jquant.experimental.fx.DiscountingMtMCrossCurrencyBasisSwapEngine;
import jquant.experimental.fx.FxResetCoupon;
import jquant.experimental.fx.MtMCrossCurrencyBasisSwap;
import jquant.experimental.termstructures.ConstNotionalCrossCurrencyBasisSwapRateHelper;
import jquant.experimental.termstructures.ConstNotionalCrossCurrencySwapRateHelper;
import jquant.experimental.termstructures.MtMCrossCurrencyBasisSwapRateHelper;
import jquant.indexes.Bkbm2M;
import jquant.indexes.Bkbm3M;
import jquant.indexes.Currencies;
import jquant.indexes.Eonia;
import jquant.indexes.Euribor3M;
import jquant.indexes.IborIndex;
import jquant.indexes.IndexManager;
import jquant.indexes.OvernightIndex;
import jquant.indexes.Sofr;
import jquant.indexes.USDLibor;
import jquant.instruments.Swap;
import jquant.patterns.Observer;
import jquant.pricingengines.DiscountingMultiLegSwapEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.yield.BootstrapTraits;
import jquant.termstructures.yield.FlatForward;
import jquant.termstructures.yield.PiecewiseYieldCurve;
import jquant.termstructures.yield.RateHelper;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.MakeSchedule;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import jquant.time.calendars.JointCalendar;
import jquant.time.calendars.NewZealand;
import jquant.time.calendars.Target;
import jquant.time.calendars.UnitedStates;
import jquant.time.calendars.WeekendsOnly;
import jquant.time.daycounters.Actual360;
import jquant.time.daycounters.Actual365Fixed;
import jquant.time.daycounters.Thirty360;
import jquant.math.interpolations.impl.LogLinear;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Port of the first official cases from QuantLib
 * {@code test-suite/crosscurrencyratehelpers.cpp}.
 *
 * <p>Cases: indexed-coupon overrides and the four constant-notional basis-swap
 * NPV-to-par combinations. The remaining official cases, including the
 * mark-to-market suite, are not part of this batch.
 */
public class CrossCurrencyRateHelpersTest {

    private SavedSettings savedSettings;
    private Set<Observer> evaluationDateObserversAtStart;

    @BeforeEach
    void saveSettingsAndObservers() {
        savedSettings = new SavedSettings();
        evaluationDateObserversAtStart = snapshotEvaluationDateObservers();
    }

    @AfterEach
    void restoreSettingsAndObservers() {
        Set<Observer> added = snapshotEvaluationDateObservers();
        added.removeAll(evaluationDateObserversAtStart);
        for (Observer observer : added) {
            try {
                observer.unregisterWithAll();
            } catch (RuntimeException ignored) {
                // Teardown must not hide the test result.
            }
        }
        // Official TopLevelFixture clears index histories before
        // SavedSettings restores the evaluation date and other settings.
        IndexManager.Instance.clearHistories();
        savedSettings.restore();
    }

    @SuppressWarnings("unchecked")
    private static Set<Observer> snapshotEvaluationDateObservers() {
        Object observable = Settings.instance.evaluationDate();
        Class<?> c = observable.getClass();
        while (c != null) {
            try {
                Field f = c.getDeclaredField("observers");
                f.setAccessible(true);
                Object v = f.get(observable);
                if (v instanceof Set)
                    return new HashSet<>((Set<Observer>) v);
            } catch (NoSuchFieldException ignored) {
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
            c = c.getSuperclass();
        }
        return new HashSet<>();
    }

    /** Official {@code IborCouponSettingsRestorer} (scope-based in C++). */
    private static boolean initialUsingAtParCoupons() {
        return IborCoupon.Settings.instance().usingAtParCoupons();
    }

    private static void restoreIborCouponSettings(boolean initiallyUsingAtParCoupons) {
        if (initiallyUsingAtParCoupons)
            IborCoupon.Settings.instance().createAtParCoupons();
        else
            IborCoupon.Settings.instance().createIndexedCoupons();
    }

    private static IborCoupon firstIborCoupon(List<CashFlow> leg) {
        for (CashFlow cashflow : leg) {
            if (cashflow instanceof IborCoupon coupon)
                return coupon;
            if (cashflow instanceof FxResetCoupon fxResetCoupon
                    && fxResetCoupon.underlying() instanceof IborCoupon coupon)
                return coupon;
        }
        return null;
    }

    private static void checkIndexedCouponMode(List<List<CashFlow>> legs,
                                               boolean expectedIndexed) {
        int checkedLegs = 0;
        for (List<CashFlow> leg : legs) {
            IborCoupon coupon = firstIborCoupon(leg);
            if (coupon != null) {
                ++checkedLegs;
                FloatingRateCouponPricer pricer = coupon.pricer();
                assertNotNull(pricer);
                assertTrue(pricer instanceof IborCouponPricer);
                assertEquals(expectedIndexed,
                        ((IborCouponPricer) pricer).useIndexedCoupon());
            }
        }
        assertTrue(checkedLegs > 0);
    }

    /** Official {@code XccyTestDatum}. */
    private record XccyTestDatum(int n, TimeUnit units, double basis) {
    }

    /** Official {@code CommonVars}. */
    private static class CommonVars {
        final double basisPoint;
        final double fxSpot;

        final int instrumentSettlementDays;
        final int curveSettlementDays;
        final Date today;
        final Date instrumentSettlementDt;
        final Date curveSettlementDt;
        final Calendar calendar;
        final BusinessDayConvention businessConvention;
        final DayCounter dayCount;
        final boolean endOfMonth;

        final IborIndex baseCcyIdx;
        final IborIndex quoteCcyIdx;
        final IborIndex quoteOvernightIndex;
        final IborIndex baseOvernightIndex;

        final RelinkableHandle<YieldTermStructure> baseCcyIdxHandle =
                new RelinkableHandle<>();
        final RelinkableHandle<YieldTermStructure> quoteCcyIdxHandle =
                new RelinkableHandle<>();

        final List<XccyTestDatum> basisData = new ArrayList<>();

        CommonVars() {
            curveSettlementDays = 0;
            instrumentSettlementDays = 2;
            businessConvention = BusinessDayConvention.FOLLOWING;
            calendar = new Target();
            dayCount = new Actual365Fixed();
            endOfMonth = false;

            basisPoint = 1.0e-4;
            fxSpot = 1.25;

            baseCcyIdx = new Euribor3M(baseCcyIdxHandle);
            quoteCcyIdx = new USDLibor(new Period(3, TimeUnit.MONTHS),
                    quoteCcyIdxHandle);
            baseOvernightIndex = new Eonia(baseCcyIdxHandle);
            quoteOvernightIndex = new Sofr(quoteCcyIdxHandle);

            // Data source:
            // N. Moreni, A. Pallavicini (2015)
            // FX Modelling in Collateralized Markets: foreign measures, basis
            // curves and pricing formulae, section 4.2.1, Table 2.
            basisData.add(new XccyTestDatum(1, TimeUnit.YEARS, -14.5));
            basisData.add(new XccyTestDatum(18, TimeUnit.MONTHS, -18.5));
            basisData.add(new XccyTestDatum(2, TimeUnit.YEARS, -20.5));
            basisData.add(new XccyTestDatum(3, TimeUnit.YEARS, -23.75));
            basisData.add(new XccyTestDatum(4, TimeUnit.YEARS, -25.5));
            basisData.add(new XccyTestDatum(5, TimeUnit.YEARS, -26.5));
            basisData.add(new XccyTestDatum(7, TimeUnit.YEARS, -26.75));
            basisData.add(new XccyTestDatum(10, TimeUnit.YEARS, -26.25));
            basisData.add(new XccyTestDatum(15, TimeUnit.YEARS, -24.75));
            basisData.add(new XccyTestDatum(20, TimeUnit.YEARS, -23.25));
            basisData.add(new XccyTestDatum(30, TimeUnit.YEARS, -20.50));

            today = calendar.adjust(new Date(6, Month.SEPTEMBER, 2013));
            Settings.instance.evaluationDate().equal(today);

            instrumentSettlementDt = calendar.advance(
                    today, instrumentSettlementDays, TimeUnit.DAYS);
            curveSettlementDt = calendar.advance(
                    today, curveSettlementDays, TimeUnit.DAYS);

            baseCcyIdxHandle.linkTo(
                    new FlatForward(curveSettlementDt, 0.007, dayCount), true);
            quoteCcyIdxHandle.linkTo(
                    new FlatForward(curveSettlementDt, 0.015, dayCount), true);
        }

        RateHelper constantNotionalXccyRateHelper(
                XccyTestDatum q,
                Handle<YieldTermStructure> collateralHandle,
                boolean isFxBaseCurrencyCollateralCurrency,
                boolean isBasisOnFxBaseCurrencyLeg) {
            Handle<Quote> quoteHandle = new Handle<>(
                    new SimpleQuote(q.basis() * basisPoint), true);
            Period tenor = new Period(q.n(), q.units());
            return new ConstNotionalCrossCurrencyBasisSwapRateHelper(
                    quoteHandle, tenor, instrumentSettlementDays, calendar,
                    businessConvention, endOfMonth, baseCcyIdx, quoteCcyIdx,
                    collateralHandle, isFxBaseCurrencyCollateralCurrency,
                    isBasisOnFxBaseCurrencyLeg);
        }

        List<RateHelper> buildConstantNotionalXccyRateHelpers(
                List<XccyTestDatum> xccyData,
                Handle<YieldTermStructure> collateralHandle,
                boolean isFxBaseCurrencyCollateralCurrency,
                boolean isBasisOnFxBaseCurrencyLeg) {
            List<RateHelper> instruments = new ArrayList<>();
            for (XccyTestDatum i : xccyData) {
                instruments.add(constantNotionalXccyRateHelper(i,
                        collateralHandle, isFxBaseCurrencyCollateralCurrency,
                        isBasisOnFxBaseCurrencyLeg));
            }
            return instruments;
        }

        RateHelper resettingXccyRateHelper(
                XccyTestDatum q,
                Handle<YieldTermStructure> collateralHandle,
                boolean isFxBaseCurrencyCollateralCurrency,
                boolean isBasisOnFxBaseCurrencyLeg,
                boolean isFxBaseCurrencyLegResettable,
                Optional<Frequency> paymentFrequency,
                int paymentLag,
                boolean useOvernightIndex,
                Optional<Frequency> quoteCcyPaymentFrequency) {
            Handle<Quote> quoteHandle = new Handle<>(
                    new SimpleQuote(q.basis() * basisPoint), true);
            Period tenor = new Period(q.n(), q.units());
            IborIndex baseIndex;
            IborIndex quoteIndex;
            if (useOvernightIndex) {
                baseIndex = baseOvernightIndex;
                quoteIndex = quoteOvernightIndex;
            } else {
                baseIndex = baseCcyIdx;
                quoteIndex = quoteCcyIdx;
            }

            return new MtMCrossCurrencyBasisSwapRateHelper(
                    quoteHandle, tenor, instrumentSettlementDays, calendar,
                    businessConvention, endOfMonth, baseIndex, quoteIndex,
                    collateralHandle, isFxBaseCurrencyCollateralCurrency,
                    isBasisOnFxBaseCurrencyLeg, isFxBaseCurrencyLegResettable,
                    paymentFrequency, paymentLag, quoteCcyPaymentFrequency,
                    0, new Calendar() {
                    }, Optional.empty(), new StubIndexSelection(),
                    new StubIndexSelection());
        }

        List<RateHelper> buildResettingXccyRateHelpers(
                List<XccyTestDatum> xccyData,
                Handle<YieldTermStructure> collateralHandle,
                boolean isFxBaseCurrencyCollateralCurrency,
                boolean isBasisOnFxBaseCurrencyLeg,
                boolean isFxBaseCurrencyLegResettable,
                Optional<Frequency> paymentFrequency,
                int paymentLag,
                boolean useOvernightQuoteIndex,
                Optional<Frequency> quoteCcyPaymentFrequency) {
            List<RateHelper> instruments = new ArrayList<>();
            for (XccyTestDatum i : xccyData) {
                instruments.add(resettingXccyRateHelper(i, collateralHandle,
                        isFxBaseCurrencyCollateralCurrency,
                        isBasisOnFxBaseCurrencyLeg,
                        isFxBaseCurrencyLegResettable, paymentFrequency,
                        paymentLag, useOvernightQuoteIndex,
                        quoteCcyPaymentFrequency));
            }
            return instruments;
        }

        Schedule legSchedule(Period tenor, IborIndex idx) {
            return new MakeSchedule()
                    .from(instrumentSettlementDt)
                    .to(instrumentSettlementDt.add(tenor))
                    .withTenor(idx.tenor())
                    .withCalendar(calendar)
                    .withConvention(businessConvention)
                    .endOfMonth(endOfMonth)
                    .backwards()
                    .toSchedule();
        }

        List<CashFlow> constantNotionalLeg(Schedule schedule,
                                           IborIndex idx,
                                           double notional,
                                           double basis) {
            List<CashFlow> leg = new IborLeg(schedule, idx)
                    .withNotionals(notional)
                    .withSpreads(basis)
                    .leg();

            Date initialPaymentDate = CashFlows.startDate(leg);
            leg.add(new SimpleCashFlow(-notional, initialPaymentDate));

            Date lastPaymentDate = CashFlows.maturityDate(leg);
            leg.add(new SimpleCashFlow(notional, lastPaymentDate));
            return leg;
        }

        List<Swap> buildXccyBasisSwap(XccyTestDatum q,
                                      double fxSpot,
                                      boolean isBasisOnFxBaseCurrencyLeg) {
            double baseCcyLegNotional = 1.0;
            double quoteCcyLegNotional = baseCcyLegNotional * fxSpot;

            double baseCcyLegBasis = isBasisOnFxBaseCurrencyLeg
                    ? q.basis() * basisPoint : 0.0;
            double quoteCcyLegBasis = isBasisOnFxBaseCurrencyLeg
                    ? 0.0 : q.basis() * basisPoint;

            List<Swap> legs = new ArrayList<>();
            boolean payer = true;

            List<CashFlow> baseCcyLeg = constantNotionalLeg(
                    legSchedule(new Period(q.n(), q.units()), baseCcyIdx),
                    baseCcyIdx, baseCcyLegNotional, baseCcyLegBasis);
            List<List<CashFlow>> baseCcyLegs = new ArrayList<>();
            baseCcyLegs.add(baseCcyLeg);
            legs.add(new Swap(baseCcyLegs, new boolean[]{!payer}));

            List<CashFlow> quoteCcyLeg = constantNotionalLeg(
                    legSchedule(new Period(q.n(), q.units()), quoteCcyIdx),
                    quoteCcyIdx, quoteCcyLegNotional, quoteCcyLegBasis);
            List<List<CashFlow>> quoteCcyLegs = new ArrayList<>();
            quoteCcyLegs.add(quoteCcyLeg);
            legs.add(new Swap(quoteCcyLegs, new boolean[]{payer}));
            return legs;
        }
    }

    private static void checkCrossCurrencyHelperCouponModes(
            Optional<Boolean> useIndexedCoupons, boolean expectedIndexed) {
        CommonVars vars = new CommonVars();
        Handle<YieldTermStructure> collateralCurve = vars.quoteCcyIdxHandle;
        Handle<Quote> quote = new Handle<>(
                new SimpleQuote(-20.0 * vars.basisPoint), true);

        ConstNotionalCrossCurrencyBasisSwapRateHelper constantHelper =
                new ConstNotionalCrossCurrencyBasisSwapRateHelper(
                        quote, new Period(2, TimeUnit.YEARS),
                        vars.instrumentSettlementDays, vars.calendar,
                        vars.businessConvention, vars.endOfMonth,
                        vars.baseCcyIdx, vars.quoteCcyIdx, collateralCurve,
                        false, true, Optional.of(Frequency.SEMIANNUAL), 0,
                        Optional.of(Frequency.SEMIANNUAL), useIndexedCoupons);
        checkIndexedCouponMode(constantHelper.swap().legs(), expectedIndexed);

        MtMCrossCurrencyBasisSwapRateHelper mtmHelper =
                new MtMCrossCurrencyBasisSwapRateHelper(
                        quote, new Period(2, TimeUnit.YEARS),
                        vars.instrumentSettlementDays, vars.calendar,
                        vars.businessConvention, vars.endOfMonth,
                        vars.baseCcyIdx, vars.quoteCcyIdx, collateralCurve,
                        false, true, false,
                        Optional.of(Frequency.SEMIANNUAL), 0,
                        Optional.of(Frequency.SEMIANNUAL), 0,
                        new Calendar() {
                        }, useIndexedCoupons, new StubIndexSelection(),
                        new StubIndexSelection());
        checkIndexedCouponMode(mtmHelper.swap().legs(), expectedIndexed);

        ConstNotionalCrossCurrencySwapRateHelper fixedVsFloatingHelper =
                new ConstNotionalCrossCurrencySwapRateHelper(
                        new Handle<>(new SimpleQuote(0.01), true),
                        new Period(2, TimeUnit.YEARS),
                        vars.instrumentSettlementDays, vars.calendar,
                        vars.businessConvention, vars.endOfMonth,
                        Frequency.ANNUAL,
                        new Thirty360(Thirty360.Convention.BondBasis),
                        vars.quoteCcyIdx, collateralCurve, false, 0,
                        useIndexedCoupons, Optional.empty(),
                        new StubIndexSelection());
        checkIndexedCouponMode(fixedVsFloatingHelper.swap().legs(),
                expectedIndexed);
    }

    @Test
    public void testIndexedCouponOverrides() {
        System.out.println("Testing indexed-coupon overrides for cross-currency "
                + "rate helpers...");

        boolean initiallyUsingAtParCoupons = initialUsingAtParCoupons();
        try {
            IborCoupon.Settings.instance().createAtParCoupons();
            checkCrossCurrencyHelperCouponModes(Optional.of(true), true);

            IborCoupon.Settings.instance().createIndexedCoupons();
            checkCrossCurrencyHelperCouponModes(Optional.of(false), false);

            IborCoupon.Settings.instance().createAtParCoupons();
            checkCrossCurrencyHelperCouponModes(Optional.empty(), false);

            IborCoupon.Settings.instance().createIndexedCoupons();
            checkCrossCurrencyHelperCouponModes(Optional.empty(), true);
        } finally {
            restoreIborCouponSettings(initiallyUsingAtParCoupons);
        }
    }

    @Test
    public void testConstNotionalBasisSwapsWithCollateralInQuoteAndBasisInBaseCcy() {
        System.out.println("Testing constant notional basis swaps with collateral "
                + "in quote ccy and basis in base ccy...");

        testConstantNotionalCrossCurrencySwapsNPV(false, true);
    }

    @Test
    public void testConstNotionalBasisSwapsWithCollateralInBaseAndBasisInQuoteCcy() {
        System.out.println("Testing constant notional basis swaps with collateral "
                + "in base ccy and basis in quote ccy...");

        testConstantNotionalCrossCurrencySwapsNPV(true, false);
    }

    @Test
    public void testConstNotionalBasisSwapsWithCollateralAndBasisInBaseCcy() {
        System.out.println("Testing constant notional basis swaps with collateral "
                + "and basis in base ccy...");

        testConstantNotionalCrossCurrencySwapsNPV(true, true);
    }

    @Test
    public void testConstNotionalBasisSwapsWithCollateralAndBasisInQuoteCcy() {
        System.out.println("Testing constant notional basis swaps with collateral "
                + "and basis in quote ccy...");

        testConstantNotionalCrossCurrencySwapsNPV(false, false);
    }

    private static void testConstantNotionalCrossCurrencySwapsNPV(
            boolean isFxBaseCurrencyCollateralCurrency,
            boolean isBasisOnFxBaseCurrencyLeg) {

        CommonVars vars = new CommonVars();

        Handle<YieldTermStructure> collateralHandle =
                isFxBaseCurrencyCollateralCurrency
                        ? vars.baseCcyIdxHandle : vars.quoteCcyIdxHandle;

        DiscountingMultiLegSwapEngine collateralCcyLegEngine =
                new DiscountingMultiLegSwapEngine(collateralHandle);

        List<RateHelper> instruments =
                vars.buildConstantNotionalXccyRateHelpers(vars.basisData,
                        collateralHandle, isFxBaseCurrencyCollateralCurrency,
                        isBasisOnFxBaseCurrencyLeg);
        PiecewiseYieldCurve foreignCcyCurve = new PiecewiseYieldCurve(
                vars.curveSettlementDt, instruments, vars.dayCount,
                BootstrapTraits.Discount, new LogLinear());
        foreignCcyCurve.enableExtrapolation();
        Handle<YieldTermStructure> foreignCcyHandle =
                new Handle<>(foreignCcyCurve, true);
        DiscountingMultiLegSwapEngine foreignCcyLegEngine =
                new DiscountingMultiLegSwapEngine(foreignCcyHandle);

        double tolerance = 1.0e-12;

        StringBuilder errors = new StringBuilder();
        for (XccyTestDatum quote : vars.basisData) {
            List<Swap> xccySwapProxy = vars.buildXccyBasisSwap(
                    quote, vars.fxSpot, isBasisOnFxBaseCurrencyLeg);

            if (isFxBaseCurrencyCollateralCurrency) {
                xccySwapProxy.get(0).setPricingEngine(collateralCcyLegEngine);
                xccySwapProxy.get(1).setPricingEngine(foreignCcyLegEngine);
            } else {
                xccySwapProxy.get(0).setPricingEngine(foreignCcyLegEngine);
                xccySwapProxy.get(1).setPricingEngine(collateralCcyLegEngine);
            }

            Period p = new Period(quote.n(), quote.units());

            double baseCcyLegNpv = vars.fxSpot * xccySwapProxy.get(0).NPV();
            double quoteCcyLegNpv = xccySwapProxy.get(1).NPV();
            double npv = baseCcyLegNpv + quoteCcyLegNpv;

            if (Math.abs(npv) > tolerance) {
                errors.append("unable to price the cross currency basis swap to par\n")
                        .append("    calculated NPV:    ")
                        .append(String.format("%.5g", npv)).append('\n')
                        .append("    expected:    ").append(0.0).append('\n')
                        .append("    implied basis:    ").append(quote.basis())
                        .append('\n')
                        .append("    tenor:    ").append(periodLabel(p))
                        .append('\n');
            }
        }
        if (errors.length() > 0)
            fail(errors.toString());
    }

    // ------------------------------------------------------------------
    // Resetting (mark-to-market) basis swaps
    // ------------------------------------------------------------------

    private static void testResettingCrossCurrencySwaps(
            boolean isFxBaseCurrencyCollateralCurrency,
            boolean isBasisOnFxBaseCurrencyLeg,
            boolean isFxBaseCurrencyLegResettable) {
        testResettingCrossCurrencySwaps(isFxBaseCurrencyCollateralCurrency,
                isBasisOnFxBaseCurrencyLeg, isFxBaseCurrencyLegResettable,
                Optional.empty(), 0, false, Optional.empty());
    }

    private static void testResettingCrossCurrencySwaps(
            boolean isFxBaseCurrencyCollateralCurrency,
            boolean isBasisOnFxBaseCurrencyLeg,
            boolean isFxBaseCurrencyLegResettable,
            Optional<Frequency> paymentFrequency,
            int paymentLag,
            boolean useOvernightIndex) {
        testResettingCrossCurrencySwaps(isFxBaseCurrencyCollateralCurrency,
                isBasisOnFxBaseCurrencyLeg, isFxBaseCurrencyLegResettable,
                paymentFrequency, paymentLag, useOvernightIndex,
                Optional.empty());
    }

    private static void testResettingCrossCurrencySwaps(
            boolean isFxBaseCurrencyCollateralCurrency,
            boolean isBasisOnFxBaseCurrencyLeg,
            boolean isFxBaseCurrencyLegResettable,
            Optional<Frequency> paymentFrequency,
            int paymentLag,
            boolean useOvernightIndex,
            Optional<Frequency> quoteCcyPaymentFrequency) {

        CommonVars vars = new CommonVars();

        Handle<YieldTermStructure> collateralHandle =
                isFxBaseCurrencyCollateralCurrency
                        ? vars.baseCcyIdxHandle : vars.quoteCcyIdxHandle;

        List<RateHelper> resettingInstruments =
                vars.buildResettingXccyRateHelpers(
                        vars.basisData, collateralHandle,
                        isFxBaseCurrencyCollateralCurrency,
                        isBasisOnFxBaseCurrencyLeg,
                        isFxBaseCurrencyLegResettable, paymentFrequency,
                        paymentLag, useOvernightIndex,
                        quoteCcyPaymentFrequency);

        List<RateHelper> constNotionalInstruments =
                vars.buildConstantNotionalXccyRateHelpers(
                        vars.basisData, collateralHandle,
                        isFxBaseCurrencyCollateralCurrency,
                        isBasisOnFxBaseCurrencyLeg);

        PiecewiseYieldCurve resettingCurve = new PiecewiseYieldCurve(
                vars.curveSettlementDt, resettingInstruments, vars.dayCount,
                BootstrapTraits.Discount, new LogLinear());
        resettingCurve.enableExtrapolation();

        PiecewiseYieldCurve constNotionalCurve = new PiecewiseYieldCurve(
                vars.curveSettlementDt, constNotionalInstruments,
                vars.dayCount, BootstrapTraits.Discount, new LogLinear());
        constNotionalCurve.enableExtrapolation();

        double tolerance = 1.0e-4 * 5;
        int numberOfInstruments = vars.basisData.size();

        StringBuilder errors = new StringBuilder();
        for (int i = 0; i < numberOfInstruments; ++i) {
            Date maturity = resettingInstruments.get(i).maturityDate();
            double resettingZero = resettingCurve.zeroRate(
                    maturity, vars.dayCount, Compounding.Continuous,
                    Frequency.ANNUAL).rate();
            double constNotionalZero = constNotionalCurve.zeroRate(
                    maturity, vars.dayCount, Compounding.Continuous,
                    Frequency.ANNUAL).rate();

            // The difference between resetting and constant notional curves
            // is not expected to be substantial. With the current setup it
            // should amount to only a few basis points - hence the tolerance
            // level was set at 5 bps.
            if (Math.abs(resettingZero - constNotionalZero) > tolerance) {
                errors.append("too large difference between resetting and ")
                        .append("constant notional curve \n")
                        .append("    zero from resetting curve:    ")
                        .append(String.format("%.5g", resettingZero)).append('\n')
                        .append("    zero from const notional curve:    ")
                        .append(String.format("%.5g", constNotionalZero))
                        .append('\n')
                        .append("    maturity:    ").append(maturity)
                        .append('\n');
            }
        }
        if (errors.length() > 0)
            fail(errors.toString());
    }

    @Test
    public void testResettingBasisSwapsWithCollateralInQuoteAndBasisInBaseCcy() {
        System.out.println("Testing resetting basis swaps with collateral in "
                + "quote ccy and basis in base ccy...");

        testResettingCrossCurrencySwaps(false, true, false);
    }

    @Test
    public void testResettingBasisSwapsWithCollateralInBaseAndBasisInQuoteCcy() {
        System.out.println("Testing resetting basis swaps with collateral in "
                + "base ccy and basis in quote ccy...");

        testResettingCrossCurrencySwaps(true, false, true);
    }

    @Test
    public void testResettingBasisSwapsWithCollateralAndBasisInBaseCcy() {
        System.out.println("Testing resetting basis swaps with collateral and "
                + "basis in base ccy...");

        testResettingCrossCurrencySwaps(true, true, true);
    }

    @Test
    public void testResettingBasisSwapsWithCollateralAndBasisInQuoteCcy() {
        System.out.println("Testing resetting basis swaps with collateral and "
                + "basis in quote ccy...");

        testResettingCrossCurrencySwaps(false, false, false);
    }

    @Test
    public void testResettingBasisSwapsWithArbitraryFreq() {
        // Official message for this case reuses the first-case wording.
        System.out.println("Testing resetting basis swaps with collateral in "
                + "quote ccy and basis in base ccy...");

        testResettingCrossCurrencySwaps(false, true, false,
                Optional.of(Frequency.WEEKLY), 0, false);
    }

    @Test
    public void testResettingBasisSwapsWithAsymmetricFrequencies() {
        System.out.println("Testing resetting basis swaps with different "
                + "payment frequencies per leg...");

        testResettingCrossCurrencySwaps(false, true, false,
                Optional.of(Frequency.SEMIANNUAL), 0, false,
                Optional.of(Frequency.QUARTERLY));
    }

    @Test
    public void testResettingBasisSwapsTreatNoFrequencyAsUnset() {
        System.out.println("Testing that an explicit NoFrequency reproduces "
                + "the default payment frequency...");

        CommonVars vars = new CommonVars();

        boolean isFxBaseCurrencyCollateralCurrency = false;
        boolean isBasisOnFxBaseCurrencyLeg = true;
        boolean isFxBaseCurrencyLegResettable = false;

        Handle<YieldTermStructure> collateralHandle = vars.quoteCcyIdxHandle;

        // Default (unset) payment frequencies: the schedule is derived from
        // the index tenor on both legs.
        List<RateHelper> defaultInstruments =
                vars.buildResettingXccyRateHelpers(vars.basisData,
                        collateralHandle, isFxBaseCurrencyCollateralCurrency,
                        isBasisOnFxBaseCurrencyLeg,
                        isFxBaseCurrencyLegResettable, Optional.empty(), 0,
                        false, Optional.empty());

        // An explicit NoFrequency on both legs must behave identically.
        List<RateHelper> noFrequencyInstruments =
                vars.buildResettingXccyRateHelpers(vars.basisData,
                        collateralHandle, isFxBaseCurrencyCollateralCurrency,
                        isBasisOnFxBaseCurrencyLeg,
                        isFxBaseCurrencyLegResettable,
                        Optional.of(Frequency.NO_FREQUENCY), 0, false,
                        Optional.of(Frequency.NO_FREQUENCY));

        PiecewiseYieldCurve defaultCurve = new PiecewiseYieldCurve(
                vars.curveSettlementDt, defaultInstruments, vars.dayCount,
                BootstrapTraits.Discount, new LogLinear());
        defaultCurve.enableExtrapolation();

        PiecewiseYieldCurve noFrequencyCurve = new PiecewiseYieldCurve(
                vars.curveSettlementDt, noFrequencyInstruments, vars.dayCount,
                BootstrapTraits.Discount, new LogLinear());
        noFrequencyCurve.enableExtrapolation();

        double tolerance = 1.0e-12;
        StringBuilder errors = new StringBuilder();
        for (int i = 0; i < vars.basisData.size(); ++i) {
            Date maturity = defaultInstruments.get(i).maturityDate();
            double defaultZero = defaultCurve.zeroRate(
                    maturity, vars.dayCount, Compounding.Continuous,
                    Frequency.ANNUAL).rate();
            double noFrequencyZero = noFrequencyCurve.zeroRate(
                    maturity, vars.dayCount, Compounding.Continuous,
                    Frequency.ANNUAL).rate();

            if (Math.abs(defaultZero - noFrequencyZero) > tolerance) {
                errors.append("explicit NoFrequency does not match the ")
                        .append("default payment frequency\n")
                        .append("    zero with default frequency:    ")
                        .append(String.format("%.16g", defaultZero))
                        .append('\n')
                        .append("    zero with explicit NoFrequency:    ")
                        .append(String.format("%.16g", noFrequencyZero))
                        .append('\n')
                        .append("    maturity:    ").append(maturity)
                        .append('\n');
            }
        }
        if (errors.length() > 0)
            fail(errors.toString());
    }

    @Test
    public void testResettingBasisSwapsQuoteFrequencyDefaultsToBase() {
        System.out.println("Testing that an unset quote-currency payment "
                + "frequency defaults to the base frequency...");

        CommonVars vars = new CommonVars();

        boolean isFxBaseCurrencyCollateralCurrency = false;
        boolean isBasisOnFxBaseCurrencyLeg = true;
        boolean isFxBaseCurrencyLegResettable = false;

        Handle<YieldTermStructure> collateralHandle = vars.quoteCcyIdxHandle;

        Optional<Frequency> baseFrequency = Optional.of(Frequency.SEMIANNUAL);

        // Quote-currency frequency left unset: it must fall back to the base
        // frequency.
        List<RateHelper> fallbackInstruments =
                vars.buildResettingXccyRateHelpers(vars.basisData,
                        collateralHandle, isFxBaseCurrencyCollateralCurrency,
                        isBasisOnFxBaseCurrencyLeg,
                        isFxBaseCurrencyLegResettable, baseFrequency, 0,
                        false, Optional.empty());

        // Quote-currency frequency set explicitly to the base frequency:
        // same result.
        List<RateHelper> explicitInstruments =
                vars.buildResettingXccyRateHelpers(vars.basisData,
                        collateralHandle, isFxBaseCurrencyCollateralCurrency,
                        isBasisOnFxBaseCurrencyLeg,
                        isFxBaseCurrencyLegResettable, baseFrequency, 0,
                        false, baseFrequency);

        PiecewiseYieldCurve fallbackCurve = new PiecewiseYieldCurve(
                vars.curveSettlementDt, fallbackInstruments, vars.dayCount,
                BootstrapTraits.Discount, new LogLinear());
        fallbackCurve.enableExtrapolation();

        PiecewiseYieldCurve explicitCurve = new PiecewiseYieldCurve(
                vars.curveSettlementDt, explicitInstruments, vars.dayCount,
                BootstrapTraits.Discount, new LogLinear());
        explicitCurve.enableExtrapolation();

        double tolerance = 1.0e-12;
        StringBuilder errors = new StringBuilder();
        for (int i = 0; i < vars.basisData.size(); ++i) {
            Date maturity = fallbackInstruments.get(i).maturityDate();
            double fallbackZero = fallbackCurve.zeroRate(
                    maturity, vars.dayCount, Compounding.Continuous,
                    Frequency.ANNUAL).rate();
            double explicitZero = explicitCurve.zeroRate(
                    maturity, vars.dayCount, Compounding.Continuous,
                    Frequency.ANNUAL).rate();

            if (Math.abs(fallbackZero - explicitZero) > tolerance) {
                errors.append("unset quote-currency frequency does not ")
                        .append("default to the base frequency\n")
                        .append("    zero with quote frequency unset:    ")
                        .append(String.format("%.16g", fallbackZero))
                        .append('\n')
                        .append("    zero with quote frequency = base:    ")
                        .append(String.format("%.16g", explicitZero))
                        .append('\n')
                        .append("    maturity:    ").append(maturity)
                        .append('\n');
            }
        }
        if (errors.length() > 0)
            fail(errors.toString());
    }

    @Test
    public void testResettingBasisSwapsWithPaymentLag() {
        // Official message for this case reuses the first-case wording.
        System.out.println("Testing resetting basis swaps with collateral in "
                + "quote ccy and basis in base ccy...");

        testResettingCrossCurrencySwaps(false, true, false, Optional.empty(),
                2, false);
    }

    @Test
    public void testResettingBasisSwapsWithOvernightIndex() {
        // Official message for this case reuses the first-case wording.
        System.out.println("Testing resetting basis swaps with collateral in "
                + "quote ccy and basis in base ccy...");

        testResettingCrossCurrencySwaps(false, true, false,
                Optional.of(Frequency.QUARTERLY), 0, true);
    }

    @Test
    public void testResettingBasisSwapsWithOvernightIndexException() {
        // Official message for this case reuses the first-case wording.
        System.out.println("Testing resetting basis swaps with collateral in "
                + "quote ccy and basis in base ccy...");

        assertThrows(IllegalArgumentException.class, () ->
                testResettingCrossCurrencySwaps(false, true, false,
                        Optional.empty(), 0, true));
    }

    @Test
    public void testExceptionWhenInstrumentTenorShorterThanIndexFrequency() {
        System.out.println("Testing exception when instrument tenor is "
                + "shorter than index frequency...");

        CommonVars vars = new CommonVars();

        List<XccyTestDatum> data = new ArrayList<>();
        data.add(new XccyTestDatum(1, TimeUnit.MONTHS, 10.0));
        Handle<YieldTermStructure> collateralHandle = new Handle<>(null, false);

        assertThrows(IllegalArgumentException.class, () ->
                vars.buildConstantNotionalXccyRateHelpers(data,
                        collateralHandle, true, true));
    }

    /** Official {@code io::short_period}. */
    private static String periodLabel(Period p) {
        String unit;
        switch (p.units()) {
            case DAYS:
                unit = "D";
                break;
            case WEEKS:
                unit = "W";
                break;
            case MONTHS:
                unit = "M";
                break;
            case YEARS:
                unit = "Y";
                break;
            default:
                unit = p.units().toString();
                break;
        }
        return p.length() + unit;
    }

    // ------------------------------------------------------------------
    // Batch C: MtM holiday/collateral equivalence and fixed-vs-floating
    // helper cases.
    // ------------------------------------------------------------------

    @Test
    public void testMtMHelperMatchesStandaloneWithAsymmetricFxHolidays() {
        System.out.println("Testing helper/instrument equivalence across "
                + "asymmetric FX holidays...");

        try {
            Date today = new Date(3, Month.JULY, 2024);
            Settings.instance.evaluationDate().equal(today);

            Calendar legCalendar = new Target();
            Calendar fxCalendar = new JointCalendar(
                    new Target(),
                    new UnitedStates(UnitedStates.Market.Settlement),
                    JointCalendar.Rule.JoinHolidays);
            int settlementDays = 3;
            int fxResetFixingDays = 2;
            int paymentLag = 2;
            Date start = legCalendar.advance(today, settlementDays,
                    TimeUnit.DAYS);
            Date expectedFxFixingDate = fxCalendar.advance(
                    start, -fxResetFixingDays, TimeUnit.DAYS);

            assertEquals(new Date(8, Month.JULY, 2024).serialNumber(),
                    start.serialNumber());
            assertEquals(today.serialNumber(),
                    expectedFxFixingDate.serialNumber());
            // July 4th is a TARGET business day but a US holiday. This proves
            // that the separate FX calendar, rather than the leg calendar,
            // drives the reset.
            assertEquals(new Date(4, Month.JULY, 2024).serialNumber(),
                    legCalendar.advance(start, -fxResetFixingDays,
                            TimeUnit.DAYS).serialNumber());

            Handle<YieldTermStructure> eurForecast = new Handle<>(
                    new FlatForward(today, 0.015, new Actual365Fixed()), true);
            Handle<YieldTermStructure> usdCurve = new Handle<>(
                    new FlatForward(today, 0.030, new Actual365Fixed()), true);
            IborIndex eurIndex = new Euribor3M(eurForecast);
            IborIndex usdIndex = new USDLibor(
                    new Period(3, TimeUnit.MONTHS), usdCurve);

            double observedFx = 1.25;
            ExchangeRateManager.instance().add(
                    new ExchangeRate(Currencies.eur(), Currencies.usd(),
                            observedFx),
                    expectedFxFixingDate, expectedFxFixingDate);

            double basis = 10.0e-4;
            MtMCrossCurrencyBasisSwapRateHelper helper =
                    new MtMCrossCurrencyBasisSwapRateHelper(
                            new Handle<>(new SimpleQuote(basis), true),
                            new Period(1, TimeUnit.YEARS), settlementDays,
                            legCalendar, BusinessDayConvention.FOLLOWING,
                            false, eurIndex, usdIndex, usdCurve,
                            /*isFxBaseCurrencyCollateralCurrency=*/false,
                            /*isBasisOnFxBaseCurrencyLeg=*/false,
                            /*isFxBaseCurrencyLegResettable=*/false,
                            Optional.of(Frequency.QUARTERLY), paymentLag,
                            Optional.of(Frequency.SEMIANNUAL),
                            fxResetFixingDays, fxCalendar, Optional.empty(),
                            new StubIndexSelection(), new StubIndexSelection());

            List<RateHelper> helpers = new ArrayList<>();
            helpers.add(helper);
            PiecewiseYieldCurve eurDiscount = new PiecewiseYieldCurve(
                    today, helpers, new Actual365Fixed(),
                    BootstrapTraits.Discount, new LogLinear());
            eurDiscount.enableExtrapolation();
            eurDiscount.discount(helper.maturityDate());
            Handle<YieldTermStructure> eurDiscountHandle = new Handle<>(
                    eurDiscount, true);

            MtMCrossCurrencyBasisSwap helperSwap = helper.swap();
            MtMCrossCurrencyBasisSwap standalone =
                    new MtMCrossCurrencyBasisSwap(
                            MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency,
                            1.0, Currencies.eur(), helperSwap.fxBaseSchedule(),
                            eurIndex, 0.0, 1.0,
                            1.0, Currencies.usd(),
                            helperSwap.fxQuoteSchedule(), usdIndex, 0.0, 1.0,
                            /*isFxBaseCurrencyLegResettable=*/false,
                            fxResetFixingDays, fxCalendar,
                            paymentLag, paymentLag,
                            BusinessDayConvention.FOLLOWING,
                            BusinessDayConvention.FOLLOWING,
                            false, null, false, 0, RateAveraging.Compound,
                            false, null, false, 0, RateAveraging.Compound,
                            false, Optional.empty(),
                            new StubIndexSelection(),
                            new StubIndexSelection());
            standalone.setPricingEngine(
                    new DiscountingMtMCrossCurrencyBasisSwapEngine(
                            Currencies.usd(), usdCurve,
                            Currencies.eur(), eurDiscountHandle,
                            new Handle<>(new SimpleQuote(1.0), true),
                            Optional.of(true), null, null, null));

            List<CashFlow> helperResettingLeg = helperSwap.resettingLeg();
            List<CashFlow> standaloneResettingLeg =
                    standalone.resettingLeg();
            assertEquals(standaloneResettingLeg.size(),
                    helperResettingLeg.size());

            FxResetCoupon firstHelperCoupon = null;
            for (int i = 0; i < helperResettingLeg.size(); ++i) {
                assertEquals(
                        standaloneResettingLeg.get(i).date().serialNumber(),
                        helperResettingLeg.get(i).date().serialNumber());
                FxResetCoupon helperCoupon =
                        helperResettingLeg.get(i) instanceof FxResetCoupon
                                ? (FxResetCoupon) helperResettingLeg.get(i)
                                : null;
                FxResetCoupon standaloneCoupon =
                        standaloneResettingLeg.get(i) instanceof FxResetCoupon
                                ? (FxResetCoupon) standaloneResettingLeg.get(i)
                                : null;
                assertEquals(helperCoupon != null,
                        standaloneCoupon != null);
                if (helperCoupon != null) {
                    if (firstHelperCoupon == null)
                        firstHelperCoupon = helperCoupon;
                    assertEquals(
                            standaloneCoupon.fxResetDate().serialNumber(),
                            helperCoupon.fxResetDate().serialNumber());
                    assertEquals(
                            standaloneCoupon.fxResetValueDate().serialNumber(),
                            helperCoupon.fxResetValueDate().serialNumber());
                }
            }

            assertNotNull(firstHelperCoupon);
            assertEquals(expectedFxFixingDate.serialNumber(),
                    firstHelperCoupon.fxResetDate().serialNumber());
            assertEquals(start.serialNumber(),
                    firstHelperCoupon.fxResetValueDate().serialNumber());
            assertTrue(Math.abs(helperSwap.NPV() - standalone.NPV())
                    <= 1.0e-12);
            assertTrue(Math.abs(helperSwap.fairFxQuoteSpread()
                    - standalone.fairFxQuoteSpread()) <= 1.0e-12);
            assertTrue(Math.abs(helperSwap.fairFxQuoteSpread() - basis)
                    <= 1.0e-10);

            // Under the previous zero-day convention the first reset is still
            // in the future and is projected instead of using today's
            // observed fixing.
            MtMCrossCurrencyBasisSwap zeroLagReset =
                    new MtMCrossCurrencyBasisSwap(
                            MtMCrossCurrencyBasisSwap.Type.PayFxBaseCurrency,
                            1.0, Currencies.eur(), helperSwap.fxBaseSchedule(),
                            eurIndex, 0.0, 1.0,
                            1.0, Currencies.usd(),
                            helperSwap.fxQuoteSchedule(), usdIndex, 0.0, 1.0,
                            /*isFxBaseCurrencyLegResettable=*/false,
                            /*fxResetFixingDays=*/0, new Calendar() {
                            },
                            paymentLag, paymentLag,
                            BusinessDayConvention.FOLLOWING,
                            BusinessDayConvention.FOLLOWING,
                            false, null, false, 0, RateAveraging.Compound,
                            false, null, false, 0, RateAveraging.Compound,
                            false, Optional.empty(),
                            new StubIndexSelection(),
                            new StubIndexSelection());
            zeroLagReset.setPricingEngine(
                    new DiscountingMtMCrossCurrencyBasisSwapEngine(
                            Currencies.usd(), usdCurve,
                            Currencies.eur(), eurDiscountHandle,
                            new Handle<>(new SimpleQuote(1.0), true),
                            Optional.of(true), null, null, null));

            FxResetCoupon firstZeroLagCoupon = null;
            for (CashFlow cashflow : zeroLagReset.resettingLeg()) {
                if (cashflow instanceof FxResetCoupon) {
                    firstZeroLagCoupon = (FxResetCoupon) cashflow;
                    break;
                }
            }
            assertNotNull(firstZeroLagCoupon);
            assertEquals(start.serialNumber(),
                    firstZeroLagCoupon.fxResetDate().serialNumber());
            double zeroLagFairSpreadDifference = Math.abs(
                    zeroLagReset.fairFxQuoteSpread()
                            - standalone.fairFxQuoteSpread());
            assertTrue(zeroLagFairSpreadDifference > 1.0e-8,
                    "zero-lag fair-spread difference was "
                            + zeroLagFairSpreadDifference);
        } finally {
            // Never leave the observed EUR/USD rate in the process-wide
            // ExchangeRateManager; clear() re-seeds the known rates.
            ExchangeRateManager.instance().clear();
        }
    }

    @Test
    public void testConstNotionalCrossCurrencySwapRateHelperRelinking() {
        System.out.println("Testing ConstNotionalCrossCurrencySwapRateHelper "
                + "reaction to relinked curves...");

        Date today = new Date(15, Month.JANUARY, 2026);
        Settings.instance.evaluationDate().equal(today);

        RelinkableHandle<YieldTermStructure> usdCollat =
                new RelinkableHandle<>();
        usdCollat.linkTo(new FlatForward(today, 0.02, new Actual365Fixed()),
                true);
        Handle<YieldTermStructure> eurFwd = new Handle<>(
                new FlatForward(today, 0.017, new Actual365Fixed()), true);

        IborIndex euribor3m = new Euribor3M(eurFwd);
        Handle<Quote> q = new Handle<>(new SimpleQuote(0.018), true);

        ConstNotionalCrossCurrencySwapRateHelper h =
                new ConstNotionalCrossCurrencySwapRateHelper(
                        q, new Period(5, TimeUnit.YEARS), 2, new Target(),
                        BusinessDayConvention.FOLLOWING, true,
                        Frequency.ANNUAL,
                        new Thirty360(Thirty360.Convention.BondBasis),
                        euribor3m, usdCollat, true);

        RelinkableHandle<YieldTermStructure> bootstrapCurve =
                new RelinkableHandle<>();
        bootstrapCurve.linkTo(new FlatForward(today, 0.02, new Actual360()),
                true);
        h.setTermStructure(bootstrapCurve.currentLink());

        double oldQuote = h.impliedQuote();

        usdCollat.linkTo(new FlatForward(today, 0.03, new Actual365Fixed()),
                true); // 3%
        double newQuote = h.impliedQuote();

        assertTrue(oldQuote != newQuote);
    }

    @Test
    public void testConstNotionalHelperFloatingLegConvention() {
        System.out.println("Testing the floating-leg convention of "
                + "fixed-vs-floating helpers...");

        Date today = new Date(29, Month.JULY, 2026);
        Settings.instance.evaluationDate().equal(today);

        Calendar calendar = new WeekendsOnly();
        Handle<YieldTermStructure> collateralCurve = new Handle<>(
                new FlatForward(today, 0.04, new Actual360()), true);
        // An overnight index reports Following regardless of the market it
        // models, so the helper convention has to drive both legs.
        OvernightIndex overnightIndex = new OvernightIndex(
                "ON", 2, Currencies.usd(), calendar, new Actual360(),
                collateralCurve);
        assertEquals(BusinessDayConvention.FOLLOWING,
                overnightIndex.businessDayConvention());

        // The helper convention alone, as passed by an ordinary caller, must
        // reach the floating leg: 31st July 2027 is a Saturday, so
        // ModifiedFollowing rolls back to the 30th instead of forward into
        // August.
        ConstNotionalCrossCurrencySwapRateHelper helper =
                new ConstNotionalCrossCurrencySwapRateHelper(
                        new Handle<>(new SimpleQuote(0.0), true),
                        new Period(1, TimeUnit.YEARS), 2, calendar,
                        BusinessDayConvention.MODIFIED_FOLLOWING, false,
                        Frequency.SEMIANNUAL, new Actual365Fixed(),
                        overnightIndex, collateralCurve, false, 0,
                        Optional.empty(), Optional.of(Frequency.SEMIANNUAL),
                        new StubIndexSelection());

        Date expectedMaturity = new Date(30, Month.JULY, 2027);
        assertEquals(expectedMaturity.serialNumber(),
                helper.maturityDate().serialNumber());
        assertEquals(expectedMaturity.serialNumber(),
                helper.swap().fixedSchedule().endDate().serialNumber());
        assertEquals(expectedMaturity.serialNumber(),
                helper.swap().floatSchedule().endDate().serialNumber());
        assertEquals(BusinessDayConvention.MODIFIED_FOLLOWING,
                helper.swap().fixedPaymentBdc());
        assertEquals(BusinessDayConvention.MODIFIED_FOLLOWING,
                helper.swap().floatPaymentBdc());
    }

    @Test
    public void testConstNotionalHelperIgnoresIndexFixingCalendar() {
        System.out.println("Testing that fixed-vs-floating helpers roll both "
                + "legs on the helper calendar...");

        Date today = new Date(1, Month.JULY, 2026);
        Settings.instance.evaluationDate().equal(today);

        Calendar calendar = new WeekendsOnly();
        Handle<YieldTermStructure> collateralCurve = new Handle<>(
                new FlatForward(today, 0.04, new Actual360()), true);

        // Same index in every respect but the fixing calendar. A fixing
        // calendar governs where the rate fixes, not where the accrual
        // schedule rolls, so neither the schedules nor the pillar may depend
        // on it: 3rd July 2027 is a Saturday and the 5th is the observed US
        // Independence Day, so leaking the index calendar into the schedule
        // would push the floating leg to the 6th.
        OvernightIndex weekendIndex = new OvernightIndex(
                "ON weekend", 2, Currencies.usd(), calendar, new Actual360(),
                collateralCurve);
        OvernightIndex usIndex = new OvernightIndex(
                "ON US", 2, Currencies.usd(),
                new UnitedStates(UnitedStates.Market.GovernmentBond),
                new Actual360(), collateralCurve);
        assertTrue(usIndex.fixingCalendar().isHoliday(
                new Date(5, Month.JULY, 2027)));

        Calendar helperCalendar = calendar;
        java.util.function.Function<IborIndex,
                ConstNotionalCrossCurrencySwapRateHelper> makeHelper =
                index -> new ConstNotionalCrossCurrencySwapRateHelper(
                        new Handle<>(new SimpleQuote(0.0), true),
                        new Period(1, TimeUnit.YEARS), 2, helperCalendar,
                        BusinessDayConvention.MODIFIED_FOLLOWING, false,
                        Frequency.SEMIANNUAL, new Actual365Fixed(), index,
                        collateralCurve, false, 0, Optional.empty(),
                        Optional.of(Frequency.SEMIANNUAL),
                        new StubIndexSelection());
        ConstNotionalCrossCurrencySwapRateHelper weekendHelper =
                makeHelper.apply(weekendIndex);
        ConstNotionalCrossCurrencySwapRateHelper usHelper =
                makeHelper.apply(usIndex);

        Date expectedMaturity = new Date(5, Month.JULY, 2027);
        assertEquals(expectedMaturity.serialNumber(),
                weekendHelper.swap().floatSchedule().endDate()
                        .serialNumber());
        assertEquals(expectedMaturity.serialNumber(),
                usHelper.swap().floatSchedule().endDate().serialNumber());
        assertEquals(expectedMaturity.serialNumber(),
                usHelper.swap().fixedSchedule().endDate().serialNumber());
        assertEquals(weekendHelper.maturityDate().serialNumber(),
                usHelper.maturityDate().serialNumber());
        // The index keeps its own calendar for its fixings.
        assertTrue(!TimeUtils.equals(usIndex.fixingCalendar(),
                weekendIndex.fixingCalendar()));
    }

    @Test
    public void testConstNotionalHelperFloatingPaymentFrequency() {
        System.out.println("Testing the floating-leg payment frequency of "
                + "fixed-vs-floating helpers...");

        Date today = new Date(15, Month.JULY, 2026);
        Settings.instance.evaluationDate().equal(today);

        Calendar calendar = new Target();
        Handle<YieldTermStructure> collateralCurve = new Handle<>(
                new FlatForward(today, 0.04, new Actual360()), true);
        OvernightIndex overnightIndex = new OvernightIndex(
                "ON", 0, Currencies.eur(), calendar, new Actual360(),
                collateralCurve);
        IborIndex euribor3m = new Euribor3M(collateralCurve);

        java.util.function.BiFunction<IborIndex, Optional<Frequency>,
                ConstNotionalCrossCurrencySwapRateHelper> makeHelper =
                (index, floatFrequency) ->
                        new ConstNotionalCrossCurrencySwapRateHelper(
                                new Handle<>(new SimpleQuote(0.01), true),
                                new Period(1, TimeUnit.YEARS), 2, calendar,
                                BusinessDayConvention.FOLLOWING, false,
                                Frequency.ANNUAL, new Actual365Fixed(), index,
                                collateralCurve, false, 0, Optional.empty(),
                                floatFrequency, new StubIndexSelection());

        // An overnight index has a one-day tenor, which is not a payment
        // frequency; asking it for one would silently produce a
        // daily-paying leg.
        assertThrows(IllegalArgumentException.class,
                () -> makeHelper.apply(overnightIndex, Optional.empty()));

        // Given a frequency, the overnight leg pays on that schedule.
        ConstNotionalCrossCurrencySwapRateHelper overnightHelper =
                makeHelper.apply(overnightIndex,
                        Optional.of(Frequency.SEMIANNUAL));
        assertEquals(3, overnightHelper.swap().floatSchedule().size());
        assertEquals(2, overnightHelper.swap().fixedSchedule().size());

        // An ibor index still falls back to its own tenor.
        ConstNotionalCrossCurrencySwapRateHelper iborHelper =
                makeHelper.apply(euribor3m, Optional.empty());
        assertEquals(5, iborHelper.swap().floatSchedule().size());

        // An explicit frequency overrides the ibor tenor.
        ConstNotionalCrossCurrencySwapRateHelper iborSemiannualHelper =
                makeHelper.apply(euribor3m,
                        Optional.of(Frequency.SEMIANNUAL));
        assertEquals(3, iborSemiannualHelper.swap().floatSchedule().size());

        // NoFrequency is a synonym for an unset value, as in the basis
        // helpers.
        ConstNotionalCrossCurrencySwapRateHelper iborNoFrequencyHelper =
                makeHelper.apply(euribor3m,
                        Optional.of(Frequency.NO_FREQUENCY));
        assertEquals(5, iborNoFrequencyHelper.swap().floatSchedule().size());
    }

    @Test
    public void testPaymentLagDoesNotDelayNotionalExchanges() {
        System.out.println("Testing that payment lag applies to coupons but "
                + "not notional exchanges...");

        Date today = new Date(15, Month.JULY, 2026);
        Settings.instance.evaluationDate().equal(today);

        Calendar cal = new Target();
        Handle<YieldTermStructure> collateralCurve = new Handle<>(
                new FlatForward(today, 0.02, new Actual365Fixed()), true);
        Handle<YieldTermStructure> forwardingCurve = new Handle<>(
                new FlatForward(today, 0.017, new Actual365Fixed()), true);
        IborIndex euribor3m = new Euribor3M(forwardingCurve);

        ConstNotionalCrossCurrencySwapRateHelper helper =
                new ConstNotionalCrossCurrencySwapRateHelper(
                        new Handle<>(new SimpleQuote(0.02), true),
                        new Period(3, TimeUnit.MONTHS), 2, cal,
                        BusinessDayConvention.FOLLOWING, false,
                        Frequency.QUARTERLY, new Actual360(), euribor3m,
                        collateralCurve, false, 2, Optional.empty(),
                        Optional.empty(), new StubIndexSelection());

        Date effectiveDate = new Date(17, Month.JULY, 2026);
        Date maturityDate = new Date(19, Month.OCTOBER, 2026);
        Date couponPaymentDate = new Date(21, Month.OCTOBER, 2026);

        for (List<CashFlow> leg : helper.swap().legs()) {
            assertEquals(3, leg.size());
            assertEquals(effectiveDate.serialNumber(),
                    leg.get(0).date().serialNumber());
            assertEquals(maturityDate.serialNumber(),
                    leg.get(1).date().serialNumber());
            assertEquals(couponPaymentDate.serialNumber(),
                    leg.get(2).date().serialNumber());
        }

        assertEquals(effectiveDate.serialNumber(),
                helper.earliestDate().serialNumber());
        assertEquals(maturityDate.serialNumber(),
                helper.maturityDate().serialNumber());
        assertEquals(couponPaymentDate.serialNumber(),
                helper.latestDate().serialNumber());
    }

    @Test
    public void testBasisHelpersWithPaymentLagMatchUnderlyingSwaps() {
        System.out.println("Testing payment-lagged basis helpers against "
                + "their underlying swaps...");

        CommonVars vars = new CommonVars();
        Handle<YieldTermStructure> collateralCurve = vars.quoteCcyIdxHandle;
        YieldTermStructure bootstrappedCurve =
                vars.baseCcyIdxHandle.currentLink();
        Handle<Quote> quote = new Handle<>(
                new SimpleQuote(-20.0 * vars.basisPoint), true);

        ConstNotionalCrossCurrencyBasisSwapRateHelper constantHelper =
                new ConstNotionalCrossCurrencyBasisSwapRateHelper(
                        quote, new Period(5, TimeUnit.YEARS),
                        vars.instrumentSettlementDays, vars.calendar,
                        vars.businessConvention, vars.endOfMonth,
                        vars.baseCcyIdx, vars.quoteCcyIdx, collateralCurve,
                        false, true, Optional.empty(), 2, Optional.empty(),
                        Optional.empty());
        constantHelper.setTermStructure(bootstrappedCurve);

        assertTrue(Math.abs(constantHelper.impliedQuote()
                - constantHelper.swap().fairPaySpread()) <= 1.0e-12);

        MtMCrossCurrencyBasisSwapRateHelper resettingHelper =
                new MtMCrossCurrencyBasisSwapRateHelper(
                        quote, new Period(5, TimeUnit.YEARS),
                        vars.instrumentSettlementDays, vars.calendar,
                        vars.businessConvention, vars.endOfMonth,
                        vars.baseCcyIdx, vars.quoteCcyIdx, collateralCurve,
                        false, true, false, Optional.empty(), 2,
                        Optional.empty(), 0, new Calendar() {
                        }, Optional.empty(), new StubIndexSelection(),
                        new StubIndexSelection());
        resettingHelper.setTermStructure(bootstrappedCurve);

        assertTrue(Math.abs(resettingHelper.impliedQuote()
                - resettingHelper.swap().fairFxBaseSpread()) <= 1.0e-12);
    }

    // ------------------------------------------------------------------
    // Batch D: collateral-side fixed-vs-floating helpers and interpolated
    // stub-index cases.
    // ------------------------------------------------------------------

    @Test
    public void testConstNotionalHelperCollateralOnFixedLeg() {
        System.out.println("Testing const-notional CCS helper with collateral "
                + "on fixed leg...");

        Date today = new Date(20, Month.MARCH, 2030);
        Settings.instance.evaluationDate().equal(today);

        Handle<YieldTermStructure> usdCollat = new Handle<>(
                new FlatForward(today, 0.02, new Actual365Fixed()), true);
        Handle<YieldTermStructure> eurFwd = new Handle<>(
                new FlatForward(today, 0.017, new Actual365Fixed()), true);

        IborIndex euribor3m = new Euribor3M(eurFwd);

        int fixingDays = 5;
        Calendar cal = new Target();
        BusinessDayConvention bdc = BusinessDayConvention.FOLLOWING;
        boolean endOfMonth = true;
        Frequency fixedFreq = Frequency.ANNUAL;
        DayCounter fixedDC = new Thirty360(Thirty360.Convention.BondBasis);

        Period[] tenors = {
                new Period(5, TimeUnit.YEARS),
                new Period(7, TimeUnit.YEARS),
                new Period(10, TimeUnit.YEARS),
                new Period(15, TimeUnit.YEARS),
                new Period(20, TimeUnit.YEARS)};
        double[] quotes = {0.018, 0.019, 0.022, 0.024, 0.028};

        List<RateHelper> helpers = new ArrayList<>();
        for (int i = 0; i < quotes.length; ++i) {
            helpers.add(new ConstNotionalCrossCurrencySwapRateHelper(
                    new Handle<>(new SimpleQuote(quotes[i]), true),
                    tenors[i], fixingDays, cal, bdc, endOfMonth,
                    fixedFreq, fixedDC, euribor3m, usdCollat, true));
        }

        PiecewiseYieldCurve curve = new PiecewiseYieldCurve(
                today, helpers, new Actual365Fixed(),
                BootstrapTraits.Discount, new LogLinear());
        curve.enableExtrapolation();
        Handle<YieldTermStructure> curveHandle = new Handle<>(curve, true);

        DiscountingMultiLegSwapEngine fixedEngine =
                new DiscountingMultiLegSwapEngine(usdCollat);
        DiscountingMultiLegSwapEngine floatEngine =
                new DiscountingMultiLegSwapEngine(curveHandle);

        for (int i = 0; i < quotes.length; ++i) {
            Period tenor = tenors[i];
            double q = quotes[i];

            Date settlement = cal.advance(today, fixingDays, TimeUnit.DAYS);
            Date maturity = cal.advance(settlement, tenor, bdc, endOfMonth);

            Schedule fixedSched = new Schedule(settlement, maturity,
                    new Period(fixedFreq), cal, bdc, bdc,
                    DateGenerationRule.FORWARD, endOfMonth,
                    new Date(), new Date());

            // The helper rolls both legs on its own calendar and convention;
            // the index only supplies its fixing calendar for fixings.
            Schedule floatSched = new Schedule(settlement, maturity,
                    euribor3m.tenor(), cal, bdc, bdc,
                    DateGenerationRule.FORWARD, false,
                    new Date(), new Date());

            List<CashFlow> fixedLeg = new FixedRateLeg(fixedSched)
                    .withNotionals(1.0)
                    .withCouponRates(q, fixedDC)
                    .leg();

            List<CashFlow> floatLeg = new IborLeg(floatSched, euribor3m)
                    .withNotionals(1.0)
                    .withSpreads(0.0)
                    .leg();

            Date initialPaymentDate = CashFlows.startDate(fixedLeg);
            fixedLeg.add(0, new SimpleCashFlow(-1.0, initialPaymentDate));
            floatLeg.add(0, new SimpleCashFlow(-1.0, initialPaymentDate));

            Date finalPaymentDate = CashFlows.maturityDate(fixedLeg);
            fixedLeg.add(new SimpleCashFlow(1.0, finalPaymentDate));
            floatLeg.add(new SimpleCashFlow(1.0, finalPaymentDate));

            List<List<CashFlow>> fixedLegs = new ArrayList<>();
            fixedLegs.add(fixedLeg);
            List<List<CashFlow>> floatLegs = new ArrayList<>();
            floatLegs.add(floatLeg);
            Swap fixedProxy = new Swap(fixedLegs, new boolean[]{true});
            Swap floatProxy = new Swap(floatLegs, new boolean[]{false});

            fixedProxy.setPricingEngine(fixedEngine);
            floatProxy.setPricingEngine(floatEngine);

            double npv = fixedProxy.NPV() + floatProxy.NPV();
            double tolerance = 1.0e-10;

            assertTrue(Math.abs(npv) <= tolerance);
        }
    }

    @Test
    public void testConstNotionalHelperCollateralOnFloatingLeg() {
        System.out.println("Testing const-notional CCS helper with collateral "
                + "on floating leg...");

        Date today = new Date(20, Month.MARCH, 2030);
        Settings.instance.evaluationDate().equal(today);

        Handle<YieldTermStructure> usdCollat = new Handle<>(
                new FlatForward(today, 0.02, new Actual365Fixed()), true);
        Handle<YieldTermStructure> eurFwd = new Handle<>(
                new FlatForward(today, 0.017, new Actual365Fixed()), true);

        IborIndex euribor3m = new Euribor3M(eurFwd);

        int fixingDays = 5;
        Calendar cal = new Target();
        BusinessDayConvention bdc = BusinessDayConvention.FOLLOWING;
        boolean endOfMonth = true;
        Frequency fixedFreq = Frequency.ANNUAL;
        DayCounter fixedDC = new Thirty360(Thirty360.Convention.BondBasis);
        int paymentLag = 5;

        Period[] tenors = {
                new Period(5, TimeUnit.YEARS),
                new Period(7, TimeUnit.YEARS),
                new Period(10, TimeUnit.YEARS),
                new Period(15, TimeUnit.YEARS),
                new Period(20, TimeUnit.YEARS)};
        double[] quotes = {0.018, 0.019, 0.022, 0.024, 0.028};

        List<RateHelper> helpers = new ArrayList<>();
        for (int i = 0; i < quotes.length; ++i) {
            helpers.add(new ConstNotionalCrossCurrencySwapRateHelper(
                    new Handle<>(new SimpleQuote(quotes[i]), true),
                    tenors[i], fixingDays, cal, bdc, endOfMonth,
                    fixedFreq, fixedDC, euribor3m, usdCollat, false,
                    paymentLag, Optional.empty(), Optional.empty(),
                    new StubIndexSelection()));
        }

        PiecewiseYieldCurve curve = new PiecewiseYieldCurve(
                today, helpers, new Actual365Fixed(),
                BootstrapTraits.Discount, new LogLinear());
        curve.enableExtrapolation();
        Handle<YieldTermStructure> curveHandle = new Handle<>(curve, true);

        DiscountingMultiLegSwapEngine fixedEngine =
                new DiscountingMultiLegSwapEngine(curveHandle);
        DiscountingMultiLegSwapEngine floatEngine =
                new DiscountingMultiLegSwapEngine(usdCollat);

        for (int i = 0; i < quotes.length; ++i) {
            Period tenor = tenors[i];
            double q = quotes[i];

            Date settlement = cal.advance(today, fixingDays, TimeUnit.DAYS);
            Date maturity = cal.advance(settlement, tenor, bdc, endOfMonth);

            Schedule fixedSched = new Schedule(settlement, maturity,
                    new Period(fixedFreq), cal, bdc, bdc,
                    DateGenerationRule.FORWARD, endOfMonth,
                    new Date(), new Date());

            // The helper rolls both legs on its own calendar and convention;
            // the index only supplies its fixing calendar for fixings.
            Schedule floatSched = new Schedule(settlement, maturity,
                    euribor3m.tenor(), cal, bdc, bdc,
                    DateGenerationRule.FORWARD, false,
                    new Date(), new Date());

            List<CashFlow> fixedLeg = new FixedRateLeg(fixedSched)
                    .withNotionals(1.0)
                    .withCouponRates(q, fixedDC)
                    .withPaymentLag(paymentLag)
                    .withPaymentAdjustment(bdc)
                    .withPaymentCalendar(cal)
                    .leg();

            List<CashFlow> floatLeg = new IborLeg(floatSched, euribor3m)
                    .withNotionals(1.0)
                    .withSpreads(0.0)
                    .withPaymentLag(paymentLag)
                    .withPaymentAdjustment(bdc)
                    .withPaymentCalendar(cal)
                    .leg();

            Date initialPaymentDate = CashFlows.startDate(fixedLeg);
            fixedLeg.add(0, new SimpleCashFlow(-1.0, initialPaymentDate));
            floatLeg.add(0, new SimpleCashFlow(-1.0, initialPaymentDate));

            Date finalPaymentDate = CashFlows.maturityDate(fixedLeg);
            fixedLeg.add(new SimpleCashFlow(1.0, finalPaymentDate));
            floatLeg.add(new SimpleCashFlow(1.0, finalPaymentDate));

            List<List<CashFlow>> fixedLegs = new ArrayList<>();
            fixedLegs.add(fixedLeg);
            List<List<CashFlow>> floatLegs = new ArrayList<>();
            floatLegs.add(floatLeg);
            Swap fixedProxy = new Swap(fixedLegs, new boolean[]{true});
            Swap floatProxy = new Swap(floatLegs, new boolean[]{false});

            fixedProxy.setPricingEngine(fixedEngine);
            floatProxy.setPricingEngine(floatEngine);

            double npv = fixedProxy.NPV() + floatProxy.NPV();
            double tolerance = 1.0e-10;

            assertTrue(Math.abs(npv) <= tolerance);
        }
    }

    /** Official D3/D5 MtM stub helper construction. */
    private static MtMCrossCurrencyBasisSwapRateHelper stubMtMHelper(
            double basis, Period tenor, Calendar calendar,
            IborIndex baseCurrencyIndex, IborIndex quoteCurrencyIndex,
            Handle<YieldTermStructure> collateralCurve,
            boolean isFxBaseCurrencyCollateralCurrency,
            boolean isBasisOnFxBaseCurrencyLeg,
            boolean isFxBaseCurrencyLegResettable,
            StubIndexSelection baseStubIndexSelection,
            StubIndexSelection quoteStubIndexSelection) {
        return new MtMCrossCurrencyBasisSwapRateHelper(
                new Handle<>(new SimpleQuote(basis), true), tenor, 2, calendar,
                BusinessDayConvention.MODIFIED_FOLLOWING, false,
                baseCurrencyIndex, quoteCurrencyIndex, collateralCurve,
                isFxBaseCurrencyCollateralCurrency,
                isBasisOnFxBaseCurrencyLeg, isFxBaseCurrencyLegResettable,
                Optional.of(Frequency.QUARTERLY), 0,
                Optional.of(Frequency.QUARTERLY), 0, new Calendar() {
                }, Optional.of(true), baseStubIndexSelection,
                quoteStubIndexSelection);
    }

    /** Official D4/D5 constant-notional basis stub helper construction. */
    private static ConstNotionalCrossCurrencyBasisSwapRateHelper
            stubConstNotionalBasisHelper(
                    double basis, Period tenor, Calendar calendar,
                    IborIndex baseCurrencyIndex, IborIndex quoteCurrencyIndex,
                    Handle<YieldTermStructure> collateralCurve,
                    boolean isFxBaseCurrencyCollateralCurrency,
                    boolean isBasisOnFxBaseCurrencyLeg,
                    StubIndexSelection baseStubIndexSelection,
                    StubIndexSelection quoteStubIndexSelection) {
        return new ConstNotionalCrossCurrencyBasisSwapRateHelper(
                new Handle<>(new SimpleQuote(basis), true), tenor, 2, calendar,
                BusinessDayConvention.MODIFIED_FOLLOWING, false,
                baseCurrencyIndex, quoteCurrencyIndex, collateralCurve,
                isFxBaseCurrencyCollateralCurrency,
                isBasisOnFxBaseCurrencyLeg,
                Optional.of(Frequency.QUARTERLY), 0,
                Optional.of(Frequency.QUARTERLY), Optional.of(true), false,
                baseStubIndexSelection, quoteStubIndexSelection);
    }

    /** Official D5 {@code bootstrapAndCheck} lambda. */
    private static void bootstrapAndCheckStub(List<RateHelper> instruments,
                                              Date today,
                                              DayCounter dayCount) {
        PiecewiseYieldCurve curve = new PiecewiseYieldCurve(
                today, instruments, dayCount,
                BootstrapTraits.Discount, new LogLinear());
        curve.enableExtrapolation();
        curve.discount(1.0);
        for (RateHelper instrument : instruments) {
            assertTrue(Math.abs(instrument.impliedQuote()
                    - instrument.quote().currentLink().value()) <= 1.0e-10);
        }
    }

    @Test
    public void testResettingBasisSwapsWithInterpolatedStubIndex() {
        System.out.println("Testing MtM cross-currency bootstrap with an "
                + "interpolated stub-index coupon...");

        Date today = new Date(27, Month.MAY, 2026);
        Settings.instance.evaluationDate().equal(today);

        Calendar calendar = new NewZealand();
        DayCounter dayCount = new Actual365Fixed();

        // Distinct projection curves so the interpolated stub fixing differs
        // measurably from the leg index's own fixing.
        RelinkableHandle<YieldTermStructure> shortProjection =
                new RelinkableHandle<>();
        RelinkableHandle<YieldTermStructure> baseProjection =
                new RelinkableHandle<>();
        RelinkableHandle<YieldTermStructure> usdProjection =
                new RelinkableHandle<>();
        shortProjection.linkTo(new FlatForward(today, 0.02, dayCount), true);
        baseProjection.linkTo(new FlatForward(today, 0.04, dayCount), true);
        usdProjection.linkTo(new FlatForward(today, 0.015, new Actual360()),
                true);

        IborIndex bkbm2m = new Bkbm2M(shortProjection);
        IborIndex bkbm3m = new Bkbm3M(baseProjection);
        IborIndex sofr = new Sofr(usdProjection);

        StubIndexSelection stubIndexSelection = new StubIndexSelection(
                StubIndexSelection.Convention.Interpolated,
                List.of(bkbm2m, bkbm3m));

        Handle<YieldTermStructure> collateralHandle = usdProjection;

        for (boolean isFxBaseCurrencyLegResettable : new boolean[]{false, true}) {
            // The 9M swap's spot start (29 May 2026) plus 9M lands on
            // 28 Feb 2027, so the backward quarterly schedule leaves a
            // broken first period.
            MtMCrossCurrencyBasisSwapRateHelper stubHelper = stubMtMHelper(
                    -7e-4, new Period(9, TimeUnit.MONTHS), calendar,
                    bkbm3m, sofr, collateralHandle,
                    false,  // collateral in quote currency
                    true,   // basis on the base-currency leg
                    isFxBaseCurrencyLegResettable, stubIndexSelection,
                    new StubIndexSelection());

            IborCoupon firstCoupon = firstIborCoupon(
                    stubHelper.swap().legs().get(0));
            assertTrue(firstCoupon instanceof StubIborCoupon);
            StubIborCoupon stubCoupon = (StubIborCoupon) firstCoupon;

            Date fixingDate = stubCoupon.fixingDate();
            Date valueDate = stubCoupon.accrualStartDate();
            Date target = stubCoupon.accrualEndDate();
            Date shortMaturity = bkbm2m.maturityDate(valueDate);
            Date longMaturity = bkbm3m.maturityDate(valueDate);
            assertTrue(shortMaturity.serialNumber() < target.serialNumber()
                    && target.serialNumber() < longMaturity.serialNumber());

            double shortRate = bkbm2m.fixing(fixingDate, false);
            double longRate = bkbm3m.fixing(fixingDate, false);
            double weight = (double) (target.serialNumber()
                    - shortMaturity.serialNumber())
                    / (longMaturity.serialNumber()
                    - shortMaturity.serialNumber());
            double expected = shortRate + (longRate - shortRate) * weight;
            assertTrue(Math.abs(stubCoupon.indexFixing() - expected)
                    <= 1.0e-14);
            assertTrue(Math.abs(stubCoupon.indexFixing()
                    - bkbm3m.fixing(fixingDate, false)) > 1.0e-4);

            // Regular periods are untouched: only the broken 9M front period
            // gets a stub coupon, so the 6M and 1Y helpers price identically
            // either way.
            List<RateHelper> instruments = new ArrayList<>();
            instruments.add(stubMtMHelper(-5e-4,
                    new Period(6, TimeUnit.MONTHS), calendar, bkbm3m, sofr,
                    collateralHandle, false, true,
                    isFxBaseCurrencyLegResettable, stubIndexSelection,
                    new StubIndexSelection()));
            instruments.add(stubHelper);
            instruments.add(stubMtMHelper(-9e-4,
                    new Period(1, TimeUnit.YEARS), calendar, bkbm3m, sofr,
                    collateralHandle, false, true,
                    isFxBaseCurrencyLegResettable, stubIndexSelection,
                    new StubIndexSelection()));

            PiecewiseYieldCurve stubCurve = new PiecewiseYieldCurve(
                    today, instruments, dayCount,
                    BootstrapTraits.Discount, new LogLinear());
            stubCurve.enableExtrapolation();
            stubCurve.discount(1.0);

            for (RateHelper instrument : instruments) {
                assertTrue(Math.abs(instrument.impliedQuote()
                        - instrument.quote().currentLink().value())
                        <= 1.0e-10);
            }

            // The same market priced with the default current-index
            // convention must bootstrap to a measurably different curve at the
            // broken pillar.
            List<RateHelper> plainInstruments = new ArrayList<>();
            plainInstruments.add(stubMtMHelper(-5e-4,
                    new Period(6, TimeUnit.MONTHS), calendar, bkbm3m, sofr,
                    collateralHandle, false, true,
                    isFxBaseCurrencyLegResettable, new StubIndexSelection(),
                    new StubIndexSelection()));
            plainInstruments.add(stubMtMHelper(-7e-4,
                    new Period(9, TimeUnit.MONTHS), calendar, bkbm3m, sofr,
                    collateralHandle, false, true,
                    isFxBaseCurrencyLegResettable, new StubIndexSelection(),
                    new StubIndexSelection()));
            plainInstruments.add(stubMtMHelper(-9e-4,
                    new Period(1, TimeUnit.YEARS), calendar, bkbm3m, sofr,
                    collateralHandle, false, true,
                    isFxBaseCurrencyLegResettable, new StubIndexSelection(),
                    new StubIndexSelection()));

            PiecewiseYieldCurve plainCurve = new PiecewiseYieldCurve(
                    today, plainInstruments, dayCount,
                    BootstrapTraits.Discount, new LogLinear());
            plainCurve.enableExtrapolation();

            Date brokenPillar = stubHelper.maturityDate();
            assertTrue(Math.abs(stubCurve.discount(brokenPillar)
                    - plainCurve.discount(brokenPillar)) > 1.0e-6);
        }
    }

    @Test
    public void testConstNotionalBasisSwapsWithInterpolatedStubIndex() {
        System.out.println("Testing const-notional cross-currency bootstrap "
                + "with an interpolated stub-index coupon...");

        Date today = new Date(27, Month.MAY, 2026);
        Settings.instance.evaluationDate().equal(today);

        Calendar calendar = new NewZealand();
        DayCounter dayCount = new Actual365Fixed();

        RelinkableHandle<YieldTermStructure> shortProjection =
                new RelinkableHandle<>();
        RelinkableHandle<YieldTermStructure> baseProjection =
                new RelinkableHandle<>();
        RelinkableHandle<YieldTermStructure> usdProjection =
                new RelinkableHandle<>();
        shortProjection.linkTo(new FlatForward(today, 0.02, dayCount), true);
        baseProjection.linkTo(new FlatForward(today, 0.04, dayCount), true);
        usdProjection.linkTo(new FlatForward(today, 0.015, new Actual360()),
                true);

        IborIndex bkbm2m = new Bkbm2M(shortProjection);
        IborIndex bkbm3m = new Bkbm3M(baseProjection);
        IborIndex sofr = new Sofr(usdProjection);

        StubIndexSelection stubIndexSelection = new StubIndexSelection(
                StubIndexSelection.Convention.Interpolated,
                List.of(bkbm2m, bkbm3m));

        Handle<YieldTermStructure> collateralHandle = usdProjection;

        // As in the MtM test, the 9M helper's backward quarterly schedule
        // leaves a broken first period.
        ConstNotionalCrossCurrencyBasisSwapRateHelper stubHelper =
                stubConstNotionalBasisHelper(
                        -7e-4, new Period(9, TimeUnit.MONTHS), calendar,
                        bkbm3m, sofr, collateralHandle,
                        false,  // collateral in quote currency
                        true,   // basis on the base-currency leg
                        stubIndexSelection, new StubIndexSelection());

        IborCoupon firstCoupon = firstIborCoupon(
                stubHelper.swap().legs().get(0));
        assertTrue(firstCoupon instanceof StubIborCoupon);
        StubIborCoupon stubCoupon = (StubIborCoupon) firstCoupon;

        Date fixingDate = stubCoupon.fixingDate();
        Date valueDate = stubCoupon.accrualStartDate();
        Date target = stubCoupon.accrualEndDate();
        Date shortMaturity = bkbm2m.maturityDate(valueDate);
        Date longMaturity = bkbm3m.maturityDate(valueDate);
        assertTrue(shortMaturity.serialNumber() < target.serialNumber()
                && target.serialNumber() < longMaturity.serialNumber());

        double shortRate = bkbm2m.fixing(fixingDate, false);
        double longRate = bkbm3m.fixing(fixingDate, false);
        double weight = (double) (target.serialNumber()
                - shortMaturity.serialNumber())
                / (longMaturity.serialNumber()
                - shortMaturity.serialNumber());
        double expected = shortRate + (longRate - shortRate) * weight;
        assertTrue(Math.abs(stubCoupon.indexFixing() - expected) <= 1.0e-14);

        List<RateHelper> instruments = new ArrayList<>();
        instruments.add(stubConstNotionalBasisHelper(
                -5e-4, new Period(6, TimeUnit.MONTHS), calendar, bkbm3m,
                sofr, collateralHandle, false, true, stubIndexSelection,
                new StubIndexSelection()));
        instruments.add(stubHelper);
        instruments.add(stubConstNotionalBasisHelper(
                -9e-4, new Period(1, TimeUnit.YEARS), calendar, bkbm3m,
                sofr, collateralHandle, false, true, stubIndexSelection,
                new StubIndexSelection()));

        PiecewiseYieldCurve stubCurve = new PiecewiseYieldCurve(
                today, instruments, dayCount,
                BootstrapTraits.Discount, new LogLinear());
        stubCurve.enableExtrapolation();
        stubCurve.discount(1.0);

        for (RateHelper instrument : instruments) {
            assertTrue(Math.abs(instrument.impliedQuote()
                    - instrument.quote().currentLink().value()) <= 1.0e-10);
        }

        List<RateHelper> plainInstruments = new ArrayList<>();
        plainInstruments.add(stubConstNotionalBasisHelper(
                -5e-4, new Period(6, TimeUnit.MONTHS), calendar, bkbm3m,
                sofr, collateralHandle, false, true,
                new StubIndexSelection(), new StubIndexSelection()));
        plainInstruments.add(stubConstNotionalBasisHelper(
                -7e-4, new Period(9, TimeUnit.MONTHS), calendar, bkbm3m,
                sofr, collateralHandle, false, true,
                new StubIndexSelection(), new StubIndexSelection()));
        plainInstruments.add(stubConstNotionalBasisHelper(
                -9e-4, new Period(1, TimeUnit.YEARS), calendar, bkbm3m,
                sofr, collateralHandle, false, true,
                new StubIndexSelection(), new StubIndexSelection()));

        PiecewiseYieldCurve plainCurve = new PiecewiseYieldCurve(
                today, plainInstruments, dayCount,
                BootstrapTraits.Discount, new LogLinear());
        plainCurve.enableExtrapolation();

        Date brokenPillar = stubHelper.maturityDate();
        assertTrue(Math.abs(stubCurve.discount(brokenPillar)
                - plainCurve.discount(brokenPillar)) > 1.0e-6);
    }

    @Test
    public void testBasisSwapsWithQuoteLegStubIndex() {
        System.out.println("Testing cross-currency bootstrap with an "
                + "interpolated stub on the quote leg...");

        Date today = new Date(27, Month.MAY, 2026);
        Settings.instance.evaluationDate().equal(today);

        Calendar calendar = new NewZealand();
        DayCounter dayCount = new Actual365Fixed();

        RelinkableHandle<YieldTermStructure> shortProjection =
                new RelinkableHandle<>();
        RelinkableHandle<YieldTermStructure> quoteProjection =
                new RelinkableHandle<>();
        RelinkableHandle<YieldTermStructure> usdProjection =
                new RelinkableHandle<>();
        shortProjection.linkTo(new FlatForward(today, 0.02, dayCount), true);
        quoteProjection.linkTo(new FlatForward(today, 0.04, dayCount), true);
        usdProjection.linkTo(new FlatForward(today, 0.015, new Actual360()),
                true);

        IborIndex bkbm2m = new Bkbm2M(shortProjection);
        IborIndex bkbm3m = new Bkbm3M(quoteProjection);
        IborIndex sofr = new Sofr(usdProjection);

        StubIndexSelection quoteConfig = new StubIndexSelection(
                StubIndexSelection.Convention.Interpolated,
                List.of(bkbm2m, bkbm3m));

        // collateral in the base currency (USD), so the bootstrapped curve
        // discounts the quote-currency (NZD) leg
        Handle<YieldTermStructure> collateralHandle = usdProjection;

        // MtM helper, both resettable-leg choices
        for (boolean isFxBaseCurrencyLegResettable : new boolean[]{false, true}) {
            MtMCrossCurrencyBasisSwapRateHelper stubHelper = stubMtMHelper(
                    -7e-4, new Period(9, TimeUnit.MONTHS), calendar,
                    sofr, bkbm3m, collateralHandle,
                    true,   // collateral in base currency
                    true,   // basis on the base-currency leg
                    isFxBaseCurrencyLegResettable, new StubIndexSelection(),
                    quoteConfig);
            checkStubCoupon(stubHelper.swap().legs().get(1), bkbm2m,
                    bkbm3m);

            List<RateHelper> instruments = new ArrayList<>();
            instruments.add(stubMtMHelper(-5e-4,
                    new Period(6, TimeUnit.MONTHS), calendar, sofr, bkbm3m,
                    collateralHandle, true, true,
                    isFxBaseCurrencyLegResettable, new StubIndexSelection(),
                    quoteConfig));
            instruments.add(stubHelper);
            instruments.add(stubMtMHelper(-9e-4,
                    new Period(1, TimeUnit.YEARS), calendar, sofr, bkbm3m,
                    collateralHandle, true, true,
                    isFxBaseCurrencyLegResettable, new StubIndexSelection(),
                    quoteConfig));

            bootstrapAndCheckStub(instruments, today, dayCount);
        }

        // Const-notional helper
        ConstNotionalCrossCurrencyBasisSwapRateHelper cnStubHelper =
                stubConstNotionalBasisHelper(
                        -7e-4, new Period(9, TimeUnit.MONTHS), calendar,
                        sofr, bkbm3m, collateralHandle,
                        true,   // collateral in base currency
                        true,   // basis on the base-currency leg
                        new StubIndexSelection(), quoteConfig);
        checkStubCoupon(cnStubHelper.swap().legs().get(1), bkbm2m,
                bkbm3m);

        List<RateHelper> cnInstruments = new ArrayList<>();
        cnInstruments.add(stubConstNotionalBasisHelper(
                -5e-4, new Period(6, TimeUnit.MONTHS), calendar, sofr,
                bkbm3m, collateralHandle, true, true,
                new StubIndexSelection(), quoteConfig));
        cnInstruments.add(cnStubHelper);
        cnInstruments.add(stubConstNotionalBasisHelper(
                -9e-4, new Period(1, TimeUnit.YEARS), calendar, sofr,
                bkbm3m, collateralHandle, true, true,
                new StubIndexSelection(), quoteConfig));

        bootstrapAndCheckStub(cnInstruments, today, dayCount);
    }

    /** Official D5 {@code checkStubCoupon} lambda. */
    private static void checkStubCoupon(List<CashFlow> quoteLeg,
                                        IborIndex bkbm2m,
                                        IborIndex bkbm3m) {
        IborCoupon firstCoupon = firstIborCoupon(quoteLeg);
        assertTrue(firstCoupon instanceof StubIborCoupon);
        StubIborCoupon stubCoupon = (StubIborCoupon) firstCoupon;
        Date fixingDate = stubCoupon.fixingDate();
        Date valueDate = stubCoupon.accrualStartDate();
        Date target = stubCoupon.accrualEndDate();
        Date shortMaturity = bkbm2m.maturityDate(valueDate);
        Date longMaturity = bkbm3m.maturityDate(valueDate);
        assertTrue(shortMaturity.serialNumber() < target.serialNumber()
                && target.serialNumber() < longMaturity.serialNumber());
        double weight = (double) (target.serialNumber()
                - shortMaturity.serialNumber())
                / (longMaturity.serialNumber()
                - shortMaturity.serialNumber());
        double expected = bkbm2m.fixing(fixingDate, false)
                + (bkbm3m.fixing(fixingDate, false)
                - bkbm2m.fixing(fixingDate, false)) * weight;
        assertTrue(Math.abs(stubCoupon.indexFixing() - expected) <= 1.0e-14);
    }

    @Test
    public void testFixedVsFloatingSwapsWithFloatLegStubIndex() {
        System.out.println("Testing fixed-vs-floating cross-currency "
                + "bootstrap with an interpolated float-leg stub...");

        Date today = new Date(27, Month.MAY, 2026);
        Settings.instance.evaluationDate().equal(today);

        Calendar calendar = new NewZealand();
        DayCounter dayCount = new Actual365Fixed();

        RelinkableHandle<YieldTermStructure> shortProjection =
                new RelinkableHandle<>();
        RelinkableHandle<YieldTermStructure> floatProjection =
                new RelinkableHandle<>();
        RelinkableHandle<YieldTermStructure> usdCollateral =
                new RelinkableHandle<>();
        shortProjection.linkTo(new FlatForward(today, 0.02, dayCount), true);
        floatProjection.linkTo(new FlatForward(today, 0.04, dayCount), true);
        usdCollateral.linkTo(new FlatForward(today, 0.015, new Actual360()),
                true);

        IborIndex bkbm2m = new Bkbm2M(shortProjection);
        IborIndex bkbm3m = new Bkbm3M(floatProjection);

        StubIndexSelection floatConfig = new StubIndexSelection(
                StubIndexSelection.Convention.Interpolated,
                List.of(bkbm2m, bkbm3m));

        Handle<YieldTermStructure> collateralHandle = usdCollateral;

        java.util.function.BiFunction<Double, Period,
                ConstNotionalCrossCurrencySwapRateHelper> makeHelper =
                (fixedRate, tenor) ->
                        new ConstNotionalCrossCurrencySwapRateHelper(
                                new Handle<>(new SimpleQuote(fixedRate), true),
                                tenor, 2, calendar,
                                BusinessDayConvention.MODIFIED_FOLLOWING,
                                false, Frequency.QUARTERLY,
                                new Actual365Fixed(), bkbm3m, collateralHandle,
                                true,  // collateral on the fixed leg; the
                                       // float-leg discount curve is
                                       // bootstrapped
                                0, Optional.of(true), Optional.empty(),
                                floatConfig);

        // as in the basis-swap tests, the 9M helper's backward quarterly
        // schedule leaves a broken first period on the floating leg
        ConstNotionalCrossCurrencySwapRateHelper stubHelper =
                makeHelper.apply(0.032, new Period(9, TimeUnit.MONTHS));

        // the helper's swap pays fixed, so the floating leg is leg(1)
        IborCoupon firstCoupon = firstIborCoupon(stubHelper.swap().leg(1));
        assertTrue(firstCoupon instanceof StubIborCoupon);
        StubIborCoupon stubCoupon = (StubIborCoupon) firstCoupon;

        Date fixingDate = stubCoupon.fixingDate();
        Date valueDate = stubCoupon.accrualStartDate();
        Date target = stubCoupon.accrualEndDate();
        Date shortMaturity = bkbm2m.maturityDate(valueDate);
        Date longMaturity = bkbm3m.maturityDate(valueDate);
        assertTrue(shortMaturity.serialNumber() < target.serialNumber()
                && target.serialNumber() < longMaturity.serialNumber());
        double weight = (double) (target.serialNumber()
                - shortMaturity.serialNumber())
                / (longMaturity.serialNumber()
                - shortMaturity.serialNumber());
        double expected = bkbm2m.fixing(fixingDate, false)
                + (bkbm3m.fixing(fixingDate, false)
                - bkbm2m.fixing(fixingDate, false)) * weight;
        assertTrue(Math.abs(stubCoupon.indexFixing() - expected) <= 1.0e-14);

        List<RateHelper> instruments = new ArrayList<>();
        instruments.add(makeHelper.apply(0.030,
                new Period(6, TimeUnit.MONTHS)));
        instruments.add(stubHelper);
        instruments.add(makeHelper.apply(0.034,
                new Period(1, TimeUnit.YEARS)));

        PiecewiseYieldCurve curve = new PiecewiseYieldCurve(
                today, instruments, dayCount,
                BootstrapTraits.Discount, new LogLinear());
        curve.enableExtrapolation();
        curve.discount(1.0);

        for (RateHelper instrument : instruments) {
            assertTrue(Math.abs(instrument.impliedQuote()
                    - instrument.quote().currentLink().value()) <= 1.0e-10);
        }
    }

}
