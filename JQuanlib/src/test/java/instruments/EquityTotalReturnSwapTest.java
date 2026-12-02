package instruments;

import jquant.CashFlow;
import jquant.Handle;
import jquant.PricingEngine;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.EquityCashFlow;
import jquant.indexes.Currencies;
import jquant.indexes.EquityIndex;
import jquant.indexes.IborIndex;
import jquant.indexes.IndexManager;
import jquant.indexes.OvernightIndex;
import jquant.indexes.Sofr;
import jquant.indexes.USDLibor;
import jquant.instruments.EquityTotalReturnSwap;
import jquant.instruments.Swap;
import jquant.pricingengines.DiscountingMultiLegSwapEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.FlatForward;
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
import jquant.time.calendars.NullCalendar;
import jquant.time.calendars.UnitedStates;
import jquant.time.daycounters.Actual365Fixed;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Official BOOST ports of {@code test-suite/equitytotalreturnswap.cpp}:
 * <ul>
 *   <li>{@link #testPeriodicEquityCashFlows()};</li>
 *   <li>{@link #testEquityPaymentFrequenciesAndDates()};</li>
 *   <li>{@link #testPeriodicValuation()};</li>
 *   <li>{@link #testFairMargin()};</li>
 *   <li>{@link #testErrorWhenNegativeNominal()};</li>
 *   <li>{@link #testErrorWhenNoPaymentCalendar()};</li>
 *   <li>{@link #testEquityLegNPV()};</li>
 *   <li>{@link #testTRSNPV()}.</li>
 * </ul>
 *
 * <p>Official dates, fixings, notionals, tolerances and error messages are
 * transcribed unchanged. All {@code QL_CHECK_SMALL(..., 1.0e-8)} and the
 * {@code fabs} margins in this file are absolute.
 */
public class EquityTotalReturnSwapTest {

    private SavedSettings savedSettings;

    @BeforeEach
    void saveSettings() {
        savedSettings = new SavedSettings();
    }

    @AfterEach
    void restoreSettings() {
        IndexManager.Instance.clearHistories();
        savedSettings.restore();
    }

    /** Official {@code QL_CHECK_SMALL}: absolute tolerance. */
    private static void checkSmall(double value, double tolerance,
                                   String message) {
        assertTrue(Math.abs(value) <= tolerance, message
                + "\n    actual value:    " + value
                + "\n    tolerance:    " + tolerance);
    }

    private static void checkEqualDate(Date actual, Date expected,
                                       String message) {
        assertTrue(TimeUtils.equals(actual, expected), message
                + "\n    actual date:    " + actual
                + "\n    expected date:    " + expected);
    }

    private static YieldTermStructure flatRate(double rate,
                                               DayCounter dayCounter) {
        return new FlatForward(0, new NullCalendar(), rate, dayCounter);
    }

    private static class CommonVars {

        Date today;
        Calendar calendar;
        DayCounter dayCount;

        EquityIndex equityIndex;
        IborIndex usdLibor;
        OvernightIndex sofr;
        final RelinkableHandle<YieldTermStructure> interestHandle =
                new RelinkableHandle<>();
        final RelinkableHandle<YieldTermStructure> dividendHandle =
                new RelinkableHandle<>();
        Quote spot;
        final RelinkableHandle<Quote> spotHandle =
                new RelinkableHandle<>();
        PricingEngine discountEngine;

        CommonVars() {
            calendar = new UnitedStates(UnitedStates.Market.GovernmentBond);
            dayCount = new Actual365Fixed();

            today = calendar.adjust(new Date(27, Month.JANUARY, 2023));
            Settings.instance.evaluationDate().equal(today);

            equityIndex = new EquityIndex("eqIndex", calendar,
                    Currencies.usd(), interestHandle, dividendHandle,
                    spotHandle);
            equityIndex.addFixing(new Date(5, Month.JANUARY, 2023), 9010.0,
                    false);
            equityIndex.addFixing(today, 8690.0, false);

            sofr = new Sofr(interestHandle);
            sofr.addFixing(new Date(3, Month.JANUARY, 2023), 0.03, false);
            sofr.addFixing(new Date(4, Month.JANUARY, 2023), 0.031, false);
            sofr.addFixing(new Date(5, Month.JANUARY, 2023), 0.031, false);
            sofr.addFixing(new Date(6, Month.JANUARY, 2023), 0.031, false);
            sofr.addFixing(new Date(9, Month.JANUARY, 2023), 0.032, false);
            sofr.addFixing(new Date(10, Month.JANUARY, 2023), 0.033, false);
            sofr.addFixing(new Date(11, Month.JANUARY, 2023), 0.033, false);
            sofr.addFixing(new Date(12, Month.JANUARY, 2023), 0.033, false);
            sofr.addFixing(new Date(13, Month.JANUARY, 2023), 0.033, false);
            sofr.addFixing(new Date(17, Month.JANUARY, 2023), 0.033, false);
            sofr.addFixing(new Date(18, Month.JANUARY, 2023), 0.034, false);
            sofr.addFixing(new Date(19, Month.JANUARY, 2023), 0.034, false);
            sofr.addFixing(new Date(20, Month.JANUARY, 2023), 0.034, false);
            sofr.addFixing(new Date(23, Month.JANUARY, 2023), 0.034, false);
            sofr.addFixing(new Date(24, Month.JANUARY, 2023), 0.034, false);
            sofr.addFixing(new Date(25, Month.JANUARY, 2023), 0.034, false);
            sofr.addFixing(new Date(26, Month.JANUARY, 2023), 0.034, false);

            usdLibor = new USDLibor(new Period(3, TimeUnit.MONTHS),
                    interestHandle);
            usdLibor.addFixing(new Date(3, Month.JANUARY, 2023), 0.035, false);

            interestHandle.linkTo(flatRate(0.0375, dayCount), true);
            dividendHandle.linkTo(flatRate(0.005, dayCount), true);

            discountEngine = new DiscountingMultiLegSwapEngine(
                    interestHandle);

            spot = new SimpleQuote(8700.0);
            spotHandle.linkTo(spot, true);
        }

        EquityTotalReturnSwap createTRSWithFrequency(
                Swap.Type type, Schedule schedule, boolean useOvernightIndex,
                Frequency frequency, double margin) {
            return createTRSWithFrequency(type, schedule, useOvernightIndex,
                    frequency, margin, 0);
        }

        EquityTotalReturnSwap createTRSWithFrequency(
                Swap.Type type, Schedule schedule, boolean useOvernightIndex,
                Frequency frequency, double margin, int paymentDelay) {
            return createTRSWithFrequency(type, schedule, useOvernightIndex,
                    frequency, margin, paymentDelay, new Calendar() { });
        }

        EquityTotalReturnSwap createTRSWithFrequency(
                Swap.Type type, Schedule schedule, boolean useOvernightIndex,
                Frequency frequency) {
            return createTRSWithFrequency(type, schedule, useOvernightIndex,
                    frequency, 0.0, 0, new Calendar() { });
        }

        EquityTotalReturnSwap createTRSWithFrequency(
                Swap.Type type, Schedule schedule, boolean useOvernightIndex,
                Frequency frequency, double margin, int paymentDelay,
                Calendar paymentCalendar) {
            if (paymentCalendar.empty())
                paymentCalendar = schedule.calendar();
            EquityTotalReturnSwap swap;
            if (useOvernightIndex) {
                swap = new EquityTotalReturnSwap(type, 100000.0, schedule,
                        equityIndex, sofr, dayCount, margin, 1.0,
                        paymentCalendar, BusinessDayConvention.FOLLOWING,
                        paymentDelay, frequency);
            } else {
                swap = new EquityTotalReturnSwap(type, 100000.0, schedule,
                        equityIndex, usdLibor, dayCount, margin, 1.0,
                        paymentCalendar, BusinessDayConvention.FOLLOWING,
                        paymentDelay, frequency);
            }
            swap.setPricingEngine(discountEngine);
            return swap;
        }

        EquityTotalReturnSwap createTRS(Swap.Type type, Schedule schedule,
                                        boolean useOvernightIndex) {
            return createTRS(type, schedule, useOvernightIndex, 0.0, 1.0e7,
                    1.0, 0);
        }

        EquityTotalReturnSwap createTRS(Swap.Type type, Schedule schedule,
                                        boolean useOvernightIndex,
                                        double margin) {
            return createTRS(type, schedule, useOvernightIndex, margin, 1.0e7,
                    1.0, 0);
        }

        EquityTotalReturnSwap createTRS(Swap.Type type, Schedule schedule,
                                        boolean useOvernightIndex,
                                        double margin, double nominal) {
            return createTRS(type, schedule, useOvernightIndex, margin, nominal,
                    1.0, 0);
        }

        EquityTotalReturnSwap createTRS(Swap.Type type, Schedule schedule,
                                        boolean useOvernightIndex,
                                        double margin, double nominal,
                                        double gearing) {
            return createTRS(type, schedule, useOvernightIndex, margin, nominal,
                    gearing, 0);
        }

        EquityTotalReturnSwap createTRS(Swap.Type type, Schedule schedule,
                                        boolean useOvernightIndex,
                                        double margin, double nominal,
                                        double gearing, int paymentDelay) {
            EquityTotalReturnSwap swap;
            if (useOvernightIndex) {
                swap = new EquityTotalReturnSwap(type, nominal, schedule,
                        equityIndex, sofr, dayCount, margin, gearing,
                        schedule.calendar(), BusinessDayConvention.FOLLOWING,
                        paymentDelay);
            } else {
                swap = new EquityTotalReturnSwap(type, nominal, schedule,
                        equityIndex, usdLibor, dayCount, margin, gearing,
                        schedule.calendar(), BusinessDayConvention.FOLLOWING,
                        paymentDelay);
            }
            swap.setPricingEngine(discountEngine);
            return swap;
        }

        EquityTotalReturnSwap createTRS(Swap.Type type, Date start, Date end,
                                        boolean useOvernightIndex) {
            return createTRS(type, start, end, useOvernightIndex, 0.0, 1.0e7,
                    1.0, 0);
        }

        EquityTotalReturnSwap createTRS(Swap.Type type, Date start, Date end,
                                        boolean useOvernightIndex,
                                        double margin) {
            return createTRS(type, start, end, useOvernightIndex, margin, 1.0e7,
                    1.0, 0);
        }

        EquityTotalReturnSwap createTRS(Swap.Type type, Date start, Date end,
                                        boolean useOvernightIndex,
                                        double margin, double nominal) {
            return createTRS(type, start, end, useOvernightIndex, margin,
                    nominal, 1.0, 0);
        }

        EquityTotalReturnSwap createTRS(Swap.Type type, Date start, Date end,
                                        boolean useOvernightIndex,
                                        double margin, double nominal,
                                        double gearing) {
            return createTRS(type, start, end, useOvernightIndex, margin,
                    nominal, gearing, 0);
        }

        EquityTotalReturnSwap createTRS(Swap.Type type, Date start, Date end,
                                        boolean useOvernightIndex,
                                        double margin, double nominal,
                                        double gearing, int paymentDelay) {
            Schedule schedule = new MakeSchedule().from(start).to(end)
                    .withTenor(new Period(3, TimeUnit.MONTHS))
                    .withCalendar(calendar)
                    .withConvention(BusinessDayConvention.FOLLOWING)
                    .backwards().toSchedule();
            return createTRS(type, schedule, useOvernightIndex, margin, nominal,
                    gearing, paymentDelay);
        }
    }

    private static void checkFairMarginCalculation(Swap.Type type, Date start,
                                                   Date end,
                                                   boolean useOvernightIndex,
                                                   double margin,
                                                   double gearing,
                                                   int paymentDelay) {
        CommonVars vars = new CommonVars();

        final double tolerance = 1.0e-8;
        final double nominal = 1.0e7;

        EquityTotalReturnSwap trs = vars.createTRS(type, start, end,
                useOvernightIndex, margin, nominal, gearing, paymentDelay);
        double fairMargin = trs.fairMargin();
        EquityTotalReturnSwap parTrs = vars.createTRS(type, start, end,
                useOvernightIndex, fairMargin, nominal, gearing, paymentDelay);

        if (Math.abs(parTrs.NPV()) > tolerance)
            fail("unable to imply a fair margin\n"
                    + "    actual NPV:    " + parTrs.NPV() + "\n"
                    + "    expected NPV:    0.0 \n"
                    + "    fair margin:    " + fairMargin + "\n"
                    + "    IR index name:    "
                    + trs.interestRateIndex().name() + "\n");
    }

    private static void checkFairMarginCalculation(Swap.Type type, Date start,
                                                   Date end,
                                                   boolean useOvernightIndex) {
        checkFairMarginCalculation(type, start, end, useOvernightIndex, 0.0,
                1.0, 0);
    }

    private static void checkFairMarginCalculation(Swap.Type type, Date start,
                                                   Date end,
                                                   boolean useOvernightIndex,
                                                   double margin) {
        checkFairMarginCalculation(type, start, end, useOvernightIndex, margin,
                1.0, 0);
    }

    private static void checkFairMarginCalculation(Swap.Type type, Date start,
                                                   Date end,
                                                   boolean useOvernightIndex,
                                                   double margin,
                                                   double gearing) {
        checkFairMarginCalculation(type, start, end, useOvernightIndex, margin,
                gearing, 0);
    }

    private static double legNPV(List<CashFlow> leg,
                                 Handle<YieldTermStructure> ts) {
        double npv = 0.0;
        for (CashFlow cashFlow : leg) {
            npv += cashFlow.amount() * ts.currentLink().discount(cashFlow.date());
        }
        return npv;
    }

    private static void checkNPVCalculation(Swap.Type type, Date start,
                                            Date end,
                                            boolean useOvernightIndex,
                                            double margin, double gearing,
                                            int paymentDelay) {
        CommonVars vars = new CommonVars();

        final double tolerance = 1.0e-2;
        final double nominal = 1.0e7;

        EquityTotalReturnSwap trs = vars.createTRS(type, start, end,
                useOvernightIndex, margin, nominal, gearing, paymentDelay);

        double npv = trs.NPV();

        double scaling = type == Swap.Type.Receiver ? 1.0 : -1.0;
        double equityLegNPV = trs.equityLegNPV();
        double replicatedEquityLegNPV = scaling
                * legNPV(trs.equityLeg(), vars.interestHandle);

        if (Math.abs(equityLegNPV - replicatedEquityLegNPV) > tolerance)
            fail("incorrect NPV of the equity leg\n"
                    + "    actual NPV:    " + equityLegNPV + "\n"
                    + "    expected NPV:    " + replicatedEquityLegNPV
                    + "\n");

        double interestLegNPV = trs.interestRateLegNPV();
        double replicatedInterestLegNPV = -scaling
                * legNPV(trs.interestRateLeg(), vars.interestHandle);

        if (Math.abs(interestLegNPV - replicatedInterestLegNPV) > tolerance)
            fail("incorrect NPV of the interest leg\n"
                    + "    actual NPV:    " + interestLegNPV + "\n"
                    + "    expected NPV:    " + replicatedInterestLegNPV
                    + "\n");

        if (Math.abs(npv - (equityLegNPV + interestLegNPV)) > tolerance)
            fail("summing legs NPV does not replicate the instrument NPV\n"
                    + "    actual NPV:    " + npv + "\n"
                    + "    NPV from summing legs:    "
                    + (equityLegNPV + interestLegNPV) + "\n");
    }

    private static void checkNPVCalculation(Swap.Type type, Date start,
                                            Date end,
                                            boolean useOvernightIndex) {
        checkNPVCalculation(type, start, end, useOvernightIndex, 0.0, 1.0, 0);
    }

    private static void checkNPVCalculation(Swap.Type type, Date start,
                                            Date end,
                                            boolean useOvernightIndex,
                                            double margin) {
        checkNPVCalculation(type, start, end, useOvernightIndex, margin, 1.0, 0);
    }

    private static void checkNPVCalculation(Swap.Type type, Date start,
                                            Date end,
                                            boolean useOvernightIndex,
                                            double margin, double gearing) {
        checkNPVCalculation(type, start, end, useOvernightIndex, margin, gearing,
                0);
    }

    @Test
    public void testPeriodicEquityCashFlows() {
        System.out.println("Testing periodic equity cash flows...");
        CommonVars vars = new CommonVars();
        final List<Date> dates = List.of(
                new Date(5, Month.JANUARY, 2023),
                new Date(5, Month.APRIL, 2023),
                new Date(5, Month.JULY, 2023),
                new Date(5, Month.OCTOBER, 2023),
                new Date(5, Month.JANUARY, 2024));
        final Schedule schedule = new Schedule(dates, vars.calendar,
                BusinessDayConvention.UNADJUSTED,
                BusinessDayConvention.UNADJUSTED,
                new Period(3, TimeUnit.MONTHS), DateGenerationRule.FORWARD,
                false, new ArrayList<>());
        // Put every equity fixing in the past so amounts depend only on the
        // supplied levels.
        Settings.instance.evaluationDate()
                .equal(new Date(8, Month.JANUARY, 2024));

        // Historical levels exercise positive, negative and zero returns.
        // Every payment resets the base level, while the notional remains
        // fixed at 100,000.
        final double[] levels = {100.0, 110.0, 99.0, 118.8, 118.8};
        final double[] quarterlyAmounts = {10000.0, -10000.0, 20000.0, 0.0};
        // Semiannual returns use 99/100 and 118.8/99, rather than adding
        // quarterly returns.
        final double[] semiannualAmounts = {-1000.0, 20000.0};
        for (int i = 0; i < dates.size(); ++i)
            vars.equityIndex.addFixing(dates.get(i), levels[i], true);

        for (boolean overnight : new boolean[]{false, true}) {
            for (Frequency frequency : new Frequency[]{
                    Frequency.QUARTERLY, Frequency.SEMIANNUAL}) {
                EquityTotalReturnSwap swap = vars.createTRSWithFrequency(
                        Swap.Type.Receiver, schedule, overnight, frequency);
                final double[] amounts = frequency == Frequency.QUARTERLY
                        ? quarterlyAmounts : semiannualAmounts;
                // A semiannual equity period spans two dates of the quarterly
                // funding grid.
                final int stride = frequency == Frequency.QUARTERLY ? 1 : 2;
                assertEquals(frequency, swap.equityPaymentFrequency());
                assertEquals(amounts.length, swap.equityLeg().size());
                assertEquals(4, swap.interestRateLeg().size());
                for (int i = 0; i < amounts.length; ++i) {
                    assertTrue(swap.equityLeg().get(i)
                            instanceof EquityCashFlow);
                    EquityCashFlow flow =
                            (EquityCashFlow) swap.equityLeg().get(i);
                    checkEqualDate(flow.baseDate(), dates.get(stride * i),
                            "wrong equity base date");
                    checkEqualDate(flow.fixingDate(),
                            dates.get(stride * (i + 1)),
                            "wrong equity fixing date");
                    checkEqualDate(flow.date(), dates.get(stride * (i + 1)),
                            "wrong equity payment date");
                    assertEquals(100000.0, flow.notional(), 0.0);
                    // Growth-only settlement excludes repayment of the equity
                    // notional. With no payment lag and business-day
                    // endpoints, fixing and payment coincide.
                    assertTrue(flow.growthOnly());
                    // Absolute amount tolerance allows for rounding in
                    // index-level ratios.
                    checkSmall(flow.amount() - amounts[i], 1.0e-8,
                            "wrong equity cash flow amount for period " + i);
                }
            }
        }
    }

    @Test
    public void testEquityPaymentFrequenciesAndDates() {
        System.out.println(
                "Testing equity payment frequencies and dates...");
        CommonVars vars = new CommonVars();
        final Schedule schedule = new MakeSchedule()
                .from(new Date(31, Month.JANUARY, 2023))
                .to(new Date(31, Month.JANUARY, 2024))
                .withTenor(new Period(3, TimeUnit.MONTHS))
                .withCalendar(vars.calendar)
                .withConvention(BusinessDayConvention.FOLLOWING)
                .backwards().toSchedule();
        // These dates include a two-business-day payment lag after adjusted
        // period ends.
        final List<Date> fundingPaymentDates = List.of(
                new Date(3, Month.MAY, 2023),
                new Date(2, Month.AUGUST, 2023),
                new Date(2, Month.NOVEMBER, 2023),
                new Date(2, Month.FEBRUARY, 2024));
        final List<Date> semiannualDates = List.of(
                new Date(31, Month.JANUARY, 2023),
                new Date(31, Month.JULY, 2023),
                new Date(31, Month.JANUARY, 2024));
        for (boolean overnight : new boolean[]{false, true}) {
            // Omitting the final constructor argument must retain
            // maturity-only settlement.
            EquityTotalReturnSwap legacy = vars.createTRS(Swap.Type.Receiver,
                    schedule, overnight, 0.001, 100000.0, 1.0, 2);
            EquityTotalReturnSwap maturity = vars.createTRSWithFrequency(
                    Swap.Type.Receiver, schedule, overnight, Frequency.ONCE,
                    0.001, 2);
            assertEquals(Frequency.ONCE, legacy.equityPaymentFrequency());
            assertEquals(Frequency.ONCE, maturity.equityPaymentFrequency());
            assertEquals(1, legacy.equityLeg().size());
            assertEquals(1, maturity.equityLeg().size());
            checkEqualDate(maturity.equityLeg().get(0).date(),
                    fundingPaymentDates.get(3),
                    "wrong maturity equity payment date");
            checkSmall(legacy.NPV() - maturity.NPV(), 1.0e-8,
                    "legacy and maturity-only swaps differ");
            checkSmall(legacy.equityLeg().get(0).amount()
                            - maturity.equityLeg().get(0).amount(), 1.0e-8,
                    "legacy and maturity-only equity amounts differ");

            for (Frequency frequency : new Frequency[]{
                    Frequency.QUARTERLY, Frequency.SEMIANNUAL,
                    Frequency.MONTHLY}) {
                EquityTotalReturnSwap periodic = vars.createTRSWithFrequency(
                        Swap.Type.Receiver, schedule, overnight, frequency,
                        0.001, 2);
                // This regular one-year term gives 4, 2 or 12 equity payments
                // respectively.
                assertEquals(frequency.getValue(),
                        periodic.equityLeg().size());
                assertEquals(fundingPaymentDates.size(),
                        periodic.interestRateLeg().size());
                // The frequency affects only equity settlements. Funding dates
                // and amounts must agree with the original quarterly funding
                // leg for every frequency.
                for (int i = 0; i < fundingPaymentDates.size(); ++i) {
                    checkEqualDate(periodic.interestRateLeg().get(i).date(),
                            fundingPaymentDates.get(i),
                            "wrong funding payment date");
                    checkSmall(periodic.interestRateLeg().get(i).amount()
                                    - legacy.interestRateLeg().get(i).amount(),
                            1.0e-8, "wrong funding leg amount");
                    if (frequency == Frequency.QUARTERLY)
                        checkEqualDate(periodic.equityLeg().get(i).date(),
                                fundingPaymentDates.get(i),
                                "wrong quarterly equity payment date");
                }
                // Semiannual fixing boundaries skip the intervening funding
                // settlements. Their delayed payments coincide with the
                // second and fourth funding payments.
                if (frequency == Frequency.SEMIANNUAL) {
                    for (int i = 0; i < 2; ++i) {
                        EquityCashFlow flow = (EquityCashFlow)
                                periodic.equityLeg().get(i);
                        checkEqualDate(flow.baseDate(),
                                semiannualDates.get(i),
                                "wrong semiannual base date");
                        checkEqualDate(flow.fixingDate(),
                                semiannualDates.get(i + 1),
                                "wrong semiannual fixing date");
                        checkEqualDate(flow.date(),
                                fundingPaymentDates.get(2 * i + 1),
                                "wrong semiannual payment date");
                    }
                }
            }

            // Even a semiannual frequency gives one payment when the swap is
            // shorter than six months. This explicit-date schedule also tests
            // missing metadata.
            final Schedule singlePeriod = new Schedule(
                    List.of(schedule.date(0), schedule.date(1)),
                    vars.calendar, BusinessDayConvention.FOLLOWING);
            EquityTotalReturnSwap single = vars.createTRSWithFrequency(
                    Swap.Type.Receiver, singlePeriod, overnight,
                    Frequency.SEMIANNUAL, 0.001, 2);
            EquityTotalReturnSwap bullet = vars.createTRSWithFrequency(
                    Swap.Type.Receiver, singlePeriod, overnight, Frequency.ONCE,
                    0.001, 2);
            assertEquals(1, single.equityLeg().size());
            checkEqualDate(single.equityLeg().get(0).date(),
                    bullet.equityLeg().get(0).date(),
                    "single-period payment dates differ");
            checkSmall(single.NPV() - bullet.NPV(), 1.0e-8,
                    "single-period swap NPVs differ");

            // Unspecified frequencies must fail rather than silently select
            // maturity settlement.
            for (Frequency frequency : new Frequency[]{
                    Frequency.NO_FREQUENCY, Frequency.OTHER_FREQUENCY}) {
                assertThrows(IllegalArgumentException.class,
                        () -> vars.createTRSWithFrequency(Swap.Type.Receiver,
                                schedule, overnight, frequency));
            }
        }
    }

    @Test
    public void testPeriodicValuation() {
        System.out.println("Testing periodic valuation...");
        CommonVars vars = new CommonVars();
        final Schedule schedule = new MakeSchedule()
                .from(new Date(31, Month.JANUARY, 2023))
                .to(new Date(31, Month.JANUARY, 2024))
                .withTenor(new Period(3, TimeUnit.MONTHS))
                .withCalendar(vars.calendar)
                .withConvention(BusinessDayConvention.FOLLOWING)
                .backwards().toSchedule();

        // All equity period boundaries follow the evaluation date, so levels
        // are forecast. List expected equity dates independently of the
        // instrument's schedule builder. The monthly dates include weekend and
        // New Year holiday adjustments.
        final List<Date> quarterlyDates = List.of(
                new Date(31, Month.JANUARY, 2023),
                new Date(1, Month.MAY, 2023),
                new Date(31, Month.JULY, 2023),
                new Date(31, Month.OCTOBER, 2023),
                new Date(31, Month.JANUARY, 2024));
        final List<Date> semiannualDates = List.of(
                new Date(31, Month.JANUARY, 2023),
                new Date(31, Month.JULY, 2023),
                new Date(31, Month.JANUARY, 2024));
        final List<Date> monthlyDates = List.of(
                new Date(31, Month.JANUARY, 2023),
                new Date(28, Month.FEBRUARY, 2023),
                new Date(31, Month.MARCH, 2023),
                new Date(1, Month.MAY, 2023),
                new Date(31, Month.MAY, 2023),
                new Date(30, Month.JUNE, 2023),
                new Date(31, Month.JULY, 2023),
                new Date(31, Month.AUGUST, 2023),
                new Date(2, Month.OCTOBER, 2023),
                new Date(31, Month.OCTOBER, 2023),
                new Date(30, Month.NOVEMBER, 2023),
                new Date(2, Month.JANUARY, 2024),
                new Date(31, Month.JANUARY, 2024));

        for (boolean overnight : new boolean[]{false, true}) {
            for (Swap.Type type : new Swap.Type[]{
                    Swap.Type.Receiver, Swap.Type.Payer}) {
                for (Frequency frequency : new Frequency[]{
                        Frequency.QUARTERLY, Frequency.SEMIANNUAL,
                        Frequency.MONTHLY}) {
                    final List<Date> dates =
                            frequency == Frequency.QUARTERLY ? quarterlyDates
                                    : frequency == Frequency.SEMIANNUAL
                                    ? semiannualDates : monthlyDates;
                    EquityTotalReturnSwap swap = vars.createTRSWithFrequency(
                            type, schedule, overnight, frequency, 0.001, 2);
                    assertEquals(dates.size() - 1,
                            swap.equityLeg().size());
                    // Sum returns over equity periods even when funding has a
                    // different frequency.
                    double expectedEquityNPV = 0.0;
                    for (int i = 1; i < dates.size(); ++i) {
                        // Flat continuously compounded carry is r - q. Value
                        // each return analytically rather than reusing
                        // EquityCashFlow.amount().
                        final double dt = vars.dayCount.yearFraction(
                                dates.get(i - 1), dates.get(i));
                        // The lag changes discounting time, but not the return
                        // measurement period.
                        final Date payment = vars.calendar.advance(
                                dates.get(i), 2, TimeUnit.DAYS,
                                BusinessDayConvention.FOLLOWING);
                        checkEqualDate(swap.equityLeg().get(i - 1).date(),
                                payment, "wrong periodic equity payment date");
                        expectedEquityNPV += 100000.0
                                * (Math.exp((0.0375 - 0.005) * dt) - 1.0)
                                * vars.interestHandle.currentLink()
                                .discount(payment);
                    }
                    // Receiver/payer refers to equity; the funding leg carries
                    // the opposite sign.
                    final double sign = type == Swap.Type.Receiver ? 1.0 : -1.0;
                    // Currency-valued comparisons allow 1e-8 absolute
                    // rounding error.
                    checkSmall(swap.equityLegNPV() - sign * expectedEquityNPV,
                            1.0e-8, "incorrect periodic equity leg NPV");

                    // Check funding-leg signs, total NPV and the margin that
                    // reprices the swap to par for both payer and receiver
                    // equity positions.
                    checkSmall(swap.interestRateLegNPV()
                                    + sign * legNPV(swap.interestRateLeg(),
                                    vars.interestHandle),
                            1.0e-8, "incorrect periodic funding leg NPV");
                    checkSmall(swap.NPV() - swap.equityLegNPV()
                                    - swap.interestRateLegNPV(),
                            1.0e-8, "periodic leg NPVs do not sum to swap NPV");
                    // Rebuild with the same equity frequency when checking the
                    // solved margin.
                    EquityTotalReturnSwap par = vars.createTRSWithFrequency(
                            type, schedule, overnight, frequency,
                            swap.fairMargin(), 2);
                    checkSmall(par.NPV(), 1.0e-8,
                            "periodic swap is not repriced to par");
                }
            }
        }
    }

    @Test
    public void testFairMargin() {
        System.out.println("Testing fair margin...");

        // Check TRS vs Libor-type index
        checkFairMarginCalculation(Swap.Type.Receiver,
                new Date(5, Month.JANUARY, 2023),
                new Date(5, Month.APRIL, 2023), false);
        checkFairMarginCalculation(Swap.Type.Payer,
                new Date(5, Month.JANUARY, 2023),
                new Date(5, Month.APRIL, 2023), false, 0.01);
        checkFairMarginCalculation(Swap.Type.Payer,
                new Date(5, Month.JANUARY, 2023),
                new Date(5, Month.APRIL, 2023), false, 0.0, 0.0);
        checkFairMarginCalculation(Swap.Type.Receiver,
                new Date(31, Month.JANUARY, 2023),
                new Date(30, Month.APRIL, 2023), false, -0.005, 1.0, 2);

        // Check TRS vs overnight index
        checkFairMarginCalculation(Swap.Type.Receiver,
                new Date(5, Month.JANUARY, 2023),
                new Date(5, Month.APRIL, 2023), true);
        checkFairMarginCalculation(Swap.Type.Payer,
                new Date(5, Month.JANUARY, 2023),
                new Date(5, Month.APRIL, 2023), true, 0.01);
        checkFairMarginCalculation(Swap.Type.Receiver,
                new Date(31, Month.JANUARY, 2023),
                new Date(30, Month.APRIL, 2023), true, -0.005, 1.0, 2);
    }

    @Test
    public void testErrorWhenNegativeNominal() {
        System.out.println("Testing error when negative nominal...");

        CommonVars vars = new CommonVars();

        IllegalArgumentException e = assertThrows(
                IllegalArgumentException.class,
                () -> vars.createTRS(Swap.Type.Receiver,
                        new Date(5, Month.JANUARY, 2023),
                        new Date(5, Month.APRIL, 2023), false, 0.0, -1.e7));
        assertTrue(e.getMessage().contains("Nominal cannot be negative"),
                e.getMessage());
    }

    @Test
    public void testErrorWhenNoPaymentCalendar() {
        System.out.println(
                "Testing error when payment calendar is missing...");

        CommonVars vars = new CommonVars();

        Schedule sch = new Schedule(new Date(5, Month.JANUARY, 2023),
                new Date(5, Month.APRIL, 2023),
                new Period(3, TimeUnit.MONTHS), new Calendar() { },
                BusinessDayConvention.UNADJUSTED,
                BusinessDayConvention.UNADJUSTED,
                DateGenerationRule.BACKWARD, false, new Date(), new Date());

        IllegalArgumentException e = assertThrows(
                IllegalArgumentException.class,
                () -> vars.createTRS(Swap.Type.Receiver, sch, false));
        assertTrue(e.getMessage().contains(
                "Calendar in schedule cannot be empty"), e.getMessage());
    }

    @Test
    public void testEquityLegNPV() {
        System.out.println("Testing equity leg NPV replication...");

        CommonVars vars = new CommonVars();

        final double tolerance = 1.0e-8;

        Date start = new Date(5, Month.JANUARY, 2023);
        Date end = new Date(5, Month.APRIL, 2023);

        EquityTotalReturnSwap trs = vars.createTRS(Swap.Type.Receiver,
                start, end, false);
        double actualEquityLegNPV = trs.equityLegNPV();

        EquityIndex eqIdx = trs.equityIndex();
        double discount = vars.interestHandle.currentLink()
                .discount(end);
        double expectedEquityLegNPV = (eqIdx.fixing(end, false)
                / eqIdx.fixing(start, false) - 1.0) * trs.nominal() * discount;

        if (Math.abs(actualEquityLegNPV - expectedEquityLegNPV) > tolerance)
            fail("unable to replicate equity leg NPV\n"
                    + "    actual NPV:    " + actualEquityLegNPV + "\n"
                    + "    expected NPV:    " + expectedEquityLegNPV + "\n");
    }

    @Test
    public void testTRSNPV() {
        System.out.println("Testing TRS NPV...");

        // Check TRS vs Libor-type index
        checkNPVCalculation(Swap.Type.Receiver,
                new Date(5, Month.JANUARY, 2023),
                new Date(5, Month.APRIL, 2023), false);
        checkNPVCalculation(Swap.Type.Payer,
                new Date(5, Month.JANUARY, 2023),
                new Date(5, Month.APRIL, 2023), false, 0.01);
        checkNPVCalculation(Swap.Type.Payer,
                new Date(5, Month.JANUARY, 2023),
                new Date(5, Month.APRIL, 2023), false, 0.0, 0.0);
        checkNPVCalculation(Swap.Type.Receiver,
                new Date(31, Month.JANUARY, 2023),
                new Date(30, Month.APRIL, 2023), false, -0.005, 1.0, 2);

        //// Check TRS vs overnight index
        checkNPVCalculation(Swap.Type.Receiver,
                new Date(5, Month.JANUARY, 2023),
                new Date(5, Month.APRIL, 2023), true);
        checkNPVCalculation(Swap.Type.Payer,
                new Date(5, Month.JANUARY, 2023),
                new Date(5, Month.APRIL, 2023), true, 0.01);
        checkNPVCalculation(Swap.Type.Receiver,
                new Date(31, Month.JANUARY, 2023),
                new Date(30, Month.APRIL, 2023), true, -0.005, 1.0, 2);
    }
}
