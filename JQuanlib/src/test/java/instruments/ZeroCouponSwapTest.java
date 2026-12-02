package instruments;

import jquant.CashFlow;
import jquant.PricingEngine;
import jquant.RelinkableHandle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.CompoundingMultipleResetsPricer;
import jquant.cashflows.MultipleResetsCoupon;
import jquant.indexes.Euribor6M;
import jquant.indexes.IborIndex;
import jquant.indexes.IndexManager;
import jquant.instruments.Swap;
import jquant.instruments.ZeroCouponSwap;
import jquant.pricingengines.DiscountingMultiLegSwapEngine;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.FlatForward;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.MakeSchedule;
import jquant.time.Month;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import jquant.time.calendars.Target;
import jquant.time.daycounters.Actual365Fixed;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Official BOOST ports of {@code test-suite/zerocouponswap.cpp}:
 * <ul>
 *   <li>{@link #testInstrumentValuation()};</li>
 *   <li>{@link #testFairFixedPayment()};</li>
 *   <li>{@link #testFairFixedRate()};</li>
 *   <li>{@link #testFixedPaymentFromRate()};</li>
 *   <li>{@link #testArgumentsValidation()};</li>
 *   <li>{@link #testExpectedCashFlowsInLegs()}.</li>
 * </ul>
 *
 * <p>Official dates, messages and the absolute {@code 1.0e-8} tolerances are
 * transcribed unchanged.
 */
public class ZeroCouponSwapTest {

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

    /** Official {@code CommonVars}. */
    private static class CommonVars {
        final Date today;
        final Date settlement;
        final Calendar calendar;
        final int settlementDays;
        final int paymentDelay;
        final DayCounter dayCount;
        final BusinessDayConvention businessConvention;
        final double baseNominal;
        final double finalPayment;

        final IborIndex euribor;
        final RelinkableHandle<YieldTermStructure> euriborHandle;
        final PricingEngine discountEngine;

        CommonVars() {
            settlementDays = 2;
            paymentDelay = 1;
            calendar = new Target();
            dayCount = new Actual365Fixed();
            businessConvention = BusinessDayConvention.MODIFIED_FOLLOWING;
            baseNominal = 1.0e6;
            finalPayment = 1.2e6;

            euriborHandle = new RelinkableHandle<>();
            euribor = new Euribor6M(euriborHandle);
            euribor.addFixing(new Date(10, Month.FEBRUARY, 2021), 0.0085,
                    false);

            today = calendar.adjust(new Date(15, Month.MARCH, 2021));
            Settings.instance.evaluationDate().equal(today);
            settlement = calendar.advance(today, settlementDays, TimeUnit.DAYS);

            // Official RelinkableHandle::linkTo defaults registerAsObserver
            // to true.
            euriborHandle.linkTo(new FlatForward(settlement, 0.007, dayCount),
                    true);
            discountEngine = new DiscountingMultiLegSwapEngine(euriborHandle);
        }

        CashFlow createMultipleResetsCoupon(final Date start, final Date end) {
            Date paymentDate = calendar.advance(end, paymentDelay,
                    TimeUnit.DAYS, businessConvention);
            // Official test helper differs from the production schedule: it
            // passes only the tenor and the index fixing calendar.
            Schedule schedule = new MakeSchedule()
                    .from(start)
                    .to(end)
                    .withTenor(euribor.tenor())
                    .withCalendar(euribor.fixingCalendar())
                    .toSchedule();
            MultipleResetsCoupon cpn = new MultipleResetsCoupon(paymentDate,
                    baseNominal, schedule, settlementDays, euribor);
            cpn.setPricer(new CompoundingMultipleResetsPricer());
            return cpn;
        }

        ZeroCouponSwap createZCSwap(Swap.Type type,
                                    final Date start,
                                    final Date end,
                                    double baseNominal,
                                    double finalPayment) {
            ZeroCouponSwap swap = new ZeroCouponSwap(type, baseNominal, start,
                    end, finalPayment, euribor, calendar, businessConvention,
                    paymentDelay);
            swap.setPricingEngine(discountEngine);
            return swap;
        }

        ZeroCouponSwap createZCSwap(Swap.Type type,
                                    final Date start,
                                    final Date end,
                                    double finalPayment) {
            return createZCSwap(type, start, end, baseNominal, finalPayment);
        }

        ZeroCouponSwap createZCSwap(Swap.Type type,
                                    final Date start,
                                    final Date end) {
            return createZCSwap(type, start, end, finalPayment);
        }

        ZeroCouponSwap createZCSwap(final Date start,
                                    final Date end,
                                    double fixedRate) {
            ZeroCouponSwap swap = new ZeroCouponSwap(Swap.Type.Receiver,
                    baseNominal, start, end, fixedRate, dayCount, euribor,
                    calendar, businessConvention, paymentDelay);
            swap.setPricingEngine(discountEngine);
            return swap;
        }
    }

    private static void checkReplicationOfZeroCouponSwapNPV(
            final Date start, final Date end, Swap.Type type) {
        CommonVars vars = new CommonVars();
        final double tolerance = 1.0e-8;

        ZeroCouponSwap zcSwap = vars.createZCSwap(type, start, end);

        double actualNPV = zcSwap.NPV();
        double actualFixedLegNPV = zcSwap.fixedLegNPV();
        double actualFloatLegNPV = zcSwap.floatingLegNPV();

        Date paymentDate = vars.calendar.advance(end,
                vars.paymentDelay, TimeUnit.DAYS, vars.businessConvention);
        double discountAtPayment = TimeUtils.less(paymentDate, vars.settlement)
                ? 0.0 : vars.euriborHandle.currentLink().discount(paymentDate);
        double expectedFixedLegNPV =
                -type.sign() * discountAtPayment * vars.finalPayment;

        CashFlow subPeriodCpn =
                vars.createMultipleResetsCoupon(start, end);
        double expectedFloatLegNPV = TimeUtils.less(paymentDate, vars.settlement)
                ? 0.0
                : type.sign() * discountAtPayment * subPeriodCpn.amount();

        double expectedNPV = expectedFloatLegNPV + expectedFixedLegNPV;

        String error = "unable to replicate NPVs of zero coupon swap and its legs\n"
                + "    actual NPV:    " + actualNPV + "\n"
                + "    expected NPV:    " + expectedNPV + "\n"
                + "    actual fixed leg NPV:    " + actualFixedLegNPV + "\n"
                + "    expected fixed leg NPV:    " + expectedFixedLegNPV + "\n"
                + "    actual float leg NPV:    " + actualFloatLegNPV + "\n"
                + "    expected float leg NPV:    " + expectedFloatLegNPV + "\n"
                + "    start:    " + start + "\n"
                + "    end:    " + end + "\n"
                + "    type:    " + type + "\n";
        assertTrue(Math.abs(actualNPV - expectedNPV) <= tolerance
                        && Math.abs(actualFixedLegNPV - expectedFixedLegNPV)
                        <= tolerance
                        && Math.abs(actualFloatLegNPV - expectedFloatLegNPV)
                        <= tolerance,
                error);
    }

    private static void checkReplicationOfZeroCouponSwapNPV(
            final Date start, final Date end) {
        checkReplicationOfZeroCouponSwapNPV(start, end, Swap.Type.Receiver);
    }

    private static void checkFairFixedPayment(final Date start,
                                              final Date end,
                                              Swap.Type type) {
        CommonVars vars = new CommonVars();
        final double tolerance = 1.0e-8;

        ZeroCouponSwap zcSwap = vars.createZCSwap(type, start, end);
        double fairFixedPayment = zcSwap.fairFixedPayment();
        ZeroCouponSwap parZCSwap =
                vars.createZCSwap(type, start, end, fairFixedPayment);
        double parZCSwapNPV = parZCSwap.NPV();

        assertTrue(Math.abs(parZCSwapNPV) <= tolerance,
                "unable to replicate fair fixed payment\n"
                        + "    actual NPV:    " + parZCSwapNPV + "\n"
                        + "    expected NPV:    0.0\n"
                        + "    fair fixed payment:    " + fairFixedPayment + "\n"
                        + "    start:    " + start + "\n"
                        + "    end:    " + end + "\n"
                        + "    type:    " + type + "\n");
    }

    private static void checkFairFixedRate(final Date start,
                                           final Date end,
                                           Swap.Type type) {
        CommonVars vars = new CommonVars();
        final double tolerance = 1.0e-8;

        ZeroCouponSwap zcSwap = vars.createZCSwap(type, start, end);
        double fairFixedRate = zcSwap.fairFixedRate(vars.dayCount);
        ZeroCouponSwap parZCSwap = vars.createZCSwap(start, end, fairFixedRate);
        double parZCSwapNPV = parZCSwap.NPV();

        assertTrue(Math.abs(parZCSwapNPV) <= tolerance,
                "unable to replicate fair fixed rate\n"
                        + "    actual NPV:    " + parZCSwapNPV + "\n"
                        + "    expected NPV:    0.0\n"
                        + "    fair fixed rate:    " + fairFixedRate + "\n"
                        + "    start:    " + start + "\n"
                        + "    end:    " + end + "\n"
                        + "    type:    " + type + "\n");
    }

    @Test
    public void testInstrumentValuation() {
        System.out.println("Testing zero coupon swap valuation...");

        // Ongoing instrument
        checkReplicationOfZeroCouponSwapNPV(
                new Date(12, Month.FEBRUARY, 2021),
                new Date(12, Month.FEBRUARY, 2041), Swap.Type.Receiver);
        // Forward starting instrument
        checkReplicationOfZeroCouponSwapNPV(
                new Date(15, Month.APRIL, 2021),
                new Date(12, Month.FEBRUARY, 2041), Swap.Type.Payer);

        // Expired instrument
        checkReplicationOfZeroCouponSwapNPV(
                new Date(12, Month.FEBRUARY, 2000),
                new Date(12, Month.FEBRUARY, 2020));
    }

    @Test
    public void testFairFixedPayment() {
        System.out.println("Testing fair fixed payment...");

        // Ongoing instrument
        checkFairFixedPayment(new Date(12, Month.FEBRUARY, 2021),
                new Date(12, Month.FEBRUARY, 2041), Swap.Type.Receiver);

        // Spot starting instrument
        checkFairFixedPayment(new Date(17, Month.MARCH, 2021),
                new Date(12, Month.FEBRUARY, 2041), Swap.Type.Payer);
    }

    @Test
    public void testFairFixedRate() {
        System.out.println("Testing fair fixed rate...");

        // Ongoing instrument
        checkFairFixedRate(new Date(12, Month.FEBRUARY, 2021),
                new Date(12, Month.FEBRUARY, 2041), Swap.Type.Receiver);

        // Spot starting instrument
        checkFairFixedRate(new Date(17, Month.MARCH, 2021),
                new Date(12, Month.FEBRUARY, 2041), Swap.Type.Payer);
    }

    @Test
    public void testFixedPaymentFromRate() {
        System.out.println("Testing fixed payment calculation from rate...");

        CommonVars vars = new CommonVars();
        final double tolerance = 1.0e-8;
        final double fixedRate = 0.01;

        Date start = new Date(12, Month.FEBRUARY, 2021);
        Date end = new Date(12, Month.FEBRUARY, 2041);

        ZeroCouponSwap zcSwap = vars.createZCSwap(start, end, fixedRate);
        double actualFxdPmt = zcSwap.fixedPayment();

        double t = vars.dayCount.yearFraction(start, end);
        double expectedFxdPmt =
                zcSwap.baseNominal() * (Math.pow(1.0 + fixedRate, t) - 1.0);

        assertTrue(Math.abs(actualFxdPmt - expectedFxdPmt) <= tolerance,
                "unable to replicate fixed payment from rate\n"
                        + "    actual fixed payment:    " + actualFxdPmt + "\n"
                        + "    expected fixed payment:    " + expectedFxdPmt + "\n"
                        + "    start:    " + start + "\n"
                        + "    end:    " + end + "\n");
    }

    @Test
    public void testArgumentsValidation() {
        System.out.println("Testing arguments validation...");

        CommonVars vars = new CommonVars();

        Date start = new Date(12, Month.FEBRUARY, 2021);
        Date end = new Date(12, Month.FEBRUARY, 2041);

        // Negative base nominal
        assertThrows(IllegalArgumentException.class,
                () -> vars.createZCSwap(Swap.Type.Payer, start, end, -1.0e6,
                        1.0e6));

        // Start date after end date
        assertThrows(IllegalArgumentException.class,
                () -> vars.createZCSwap(end, start, 0.01));
    }

    @Test
    public void testExpectedCashFlowsInLegs() {
        System.out.println("Testing expected cash flows in legs...");

        CommonVars vars = new CommonVars();
        final double tolerance = 1.0e-8;

        Date start = new Date(12, Month.FEBRUARY, 2021);
        Date end = new Date(12, Month.FEBRUARY, 2041);

        ZeroCouponSwap zcSwap = vars.createZCSwap(start, end, 0.01);
        CashFlow fixedCashFlow = zcSwap.fixedLeg().get(0);
        CashFlow floatingCashFlow = zcSwap.floatingLeg().get(0);

        Date paymentDate = vars.calendar.advance(end, vars.paymentDelay,
                TimeUnit.DAYS, vars.businessConvention);
        CashFlow subPeriodCpn = vars.createMultipleResetsCoupon(start, end);

        assertTrue(Math.abs(fixedCashFlow.amount() - zcSwap.fixedPayment())
                        <= tolerance
                        && TimeUtils.equals(fixedCashFlow.date(), paymentDate),
                "unable to replicate fixed leg\n"
                        + "    actual amount:    " + fixedCashFlow.amount() + "\n"
                        + "    expected amount:    " + zcSwap.fixedPayment() + "\n"
                        + "    actual payment date:    " + fixedCashFlow.date() + "\n"
                        + "    expected payment date:    " + paymentDate + "\n");

        assertTrue(Math.abs(floatingCashFlow.amount() - subPeriodCpn.amount())
                        <= tolerance
                        && TimeUtils.equals(floatingCashFlow.date(), paymentDate),
                "unable to replicate floating leg\n"
                        + "    actual amount:    " + floatingCashFlow.amount() + "\n"
                        + "    expected amount:    " + subPeriodCpn.amount() + "\n"
                        + "    actual payment date:    " + floatingCashFlow.date() + "\n"
                        + "    expected payment date:    " + paymentDate + "\n");
    }
}
