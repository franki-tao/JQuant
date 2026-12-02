package termstructures;

import jquant.CashFlow;
import jquant.Compounding;
import jquant.Handle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.Coupon;
import jquant.experimental.termstructures.OvernightIndexedFundingRateHelper;
import jquant.indexes.Aonia;
import jquant.indexes.IndexManager;
import jquant.indexes.Sofr;
import jquant.instruments.Swap;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.FlatForward;
import jquant.termstructures.yield.PiecewiseYieldCurve;
import jquant.termstructures.yield.RateHelper;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import jquant.time.calendars.Australia;
import jquant.time.calendars.UnitedStates;
import jquant.time.daycounters.Actual360;
import jquant.time.daycounters.Actual365Fixed;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Official BOOST ports of
 * {@code test-suite/overnightindexedfundingratehelper.cpp}:
 * <ul>
 *   <li>{@link #testUsdCofStyleBootstrap()};</li>
 *   <li>{@link #testLaggedCashFlowsAndDatedConstructor()};</li>
 *   <li>{@link #testSameDayOvernightPillar()}.</li>
 * </ul>
 *
 * <p>Official messages, dates, quotes and tolerances are transcribed
 * unchanged. The margin checks use absolute {@code std::fabs} /
 * {@code QL_CHECK_SMALL} tolerances, not percentage-relative ones.
 */
public class OvernightIndexedFundingRateHelperTest {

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

    /** Official {@code FundingQuote}. */
    private record FundingQuote(Period tenor, double margin) {
    }

    /** Official {@code flatCurve}: flat rate, Actual365Fixed, continuous. */
    private static YieldTermStructure flatCurve(Date referenceDate,
                                                double rate) {
        return new FlatForward(referenceDate, rate, new Actual365Fixed(),
                Compounding.Continuous);
    }

    @Test
    public void testUsdCofStyleBootstrap() {
        System.out.println("Testing USD COF-style bootstrap...");
        Date today = new Date(30, Month.SEPTEMBER, 2025);
        Settings.instance.evaluationDate().equal(today);

        Calendar calendar = new UnitedStates(UnitedStates.Market.Settlement);
        Handle<YieldTermStructure> projection =
                new Handle<>(flatCurve(today, 0.04), true);
        Sofr sofr = new Sofr(projection);

        List<FundingQuote> quotes = List.of(
                new FundingQuote(new Period(3, TimeUnit.MONTHS), 0.0008750000),
                new FundingQuote(new Period(6, TimeUnit.MONTHS), 0.0020333333),
                new FundingQuote(new Period(9, TimeUnit.MONTHS), 0.0026166667),
                new FundingQuote(new Period(1, TimeUnit.YEARS), 0.0032250000),
                new FundingQuote(new Period(2, TimeUnit.YEARS), 0.0053769087),
                new FundingQuote(new Period(3, TimeUnit.YEARS), 0.0068085774),
                new FundingQuote(new Period(4, TimeUnit.YEARS), 0.0076010466),
                new FundingQuote(new Period(5, TimeUnit.YEARS), 0.0083935157),
                new FundingQuote(new Period(6, TimeUnit.YEARS), 0.0083935157),
                new FundingQuote(new Period(7, TimeUnit.YEARS), 0.0083935157),
                new FundingQuote(new Period(8, TimeUnit.YEARS), 0.0083935157),
                new FundingQuote(new Period(9, TimeUnit.YEARS), 0.0083935157),
                new FundingQuote(new Period(10, TimeUnit.YEARS), 0.0083935157),
                new FundingQuote(new Period(12, TimeUnit.YEARS), 0.0083935157),
                new FundingQuote(new Period(15, TimeUnit.YEARS), 0.0083935157),
                new FundingQuote(new Period(20, TimeUnit.YEARS), 0.0083935157),
                new FundingQuote(new Period(25, TimeUnit.YEARS), 0.0083935157),
                new FundingQuote(new Period(30, TimeUnit.YEARS), 0.0083935157),
                new FundingQuote(new Period(40, TimeUnit.YEARS), 0.0083935157));

        List<RateHelper> helpers = new ArrayList<>();
        List<OvernightIndexedFundingRateHelper> fundingHelpers =
                new ArrayList<>();
        for (FundingQuote q : quotes) {
            OvernightIndexedFundingRateHelper helper =
                    new OvernightIndexedFundingRateHelper(q.margin(),
                            q.tenor(), 2, calendar,
                            BusinessDayConvention.MODIFIED_FOLLOWING, false,
                            sofr, new Period(3, TimeUnit.MONTHS),
                            new Actual360(), 2, true);
            helpers.add(helper);
            fundingHelpers.add(helper);
        }

        // Official PiecewiseYieldCurve<Discount, LogLinear>: the three-argument
        // constructor is Discount + LogLinear.
        PiecewiseYieldCurve curve = new PiecewiseYieldCurve(today, helpers,
                new Actual365Fixed());
        curve.discount(helpers.get(helpers.size() - 1).pillarDate());

        Date start = calendar.advance(today, 2, TimeUnit.DAYS,
                BusinessDayConvention.FOLLOWING);
        List<String> errors = new ArrayList<>();
        for (int i = 0; i < quotes.size(); ++i) {
            Date maturity = calendar.advance(start, quotes.get(i).tenor(),
                    BusinessDayConvention.MODIFIED_FOLLOWING, false);
            Date expectedPillar = calendar.advance(maturity, 2, TimeUnit.DAYS,
                    BusinessDayConvention.FOLLOWING);
            Date actualPillar = fundingHelpers.get(i).pillarDate();
            if (!TimeUtils.equals(actualPillar, expectedPillar))
                errors.add("pillar date mismatch for " + quotes.get(i).tenor()
                        + ": expected " + expectedPillar
                        + ", got " + actualPillar);
            double calculated = fundingHelpers.get(i).impliedQuote();
            if (Math.abs(calculated - quotes.get(i).margin()) > 1.0e-11) {
                errors.add("failed to reproduce the " + quotes.get(i).tenor()
                        + " funding margin\n"
                        + "    expected:   " + quotes.get(i).margin() + "\n"
                        + "    calculated: " + calculated);
            }
        }
        assertTrue(errors.isEmpty(), String.join("\n", errors));
    }

    @Test
    public void testLaggedCashFlowsAndDatedConstructor() {
        System.out.println("Testing lagged cash flows and dated constructor...");
        Date today = new Date(30, Month.SEPTEMBER, 2025);
        Settings.instance.evaluationDate().equal(today);

        Calendar calendar = new UnitedStates(UnitedStates.Market.Settlement);
        Handle<YieldTermStructure> projection =
                new Handle<>(flatCurve(today, 0.041), true);
        Sofr sofr = new Sofr(projection);
        Date start = new Date(2, Month.OCTOBER, 2025);
        Date end = start.add(new Period(2, TimeUnit.YEARS));

        OvernightIndexedFundingRateHelper helper =
                new OvernightIndexedFundingRateHelper(0.003, start, end,
                        calendar, BusinessDayConvention.MODIFIED_FOLLOWING,
                        false, sofr, new Period(3, TimeUnit.MONTHS),
                        new Actual360(), 2, true);
        YieldTermStructure discountCurve = flatCurve(today, 0.047);
        helper.setTermStructure(discountCurve);

        Swap swap = helper.swap();
        List<CashFlow> overnightLeg = swap.leg(0);
        List<CashFlow> exchanges = swap.leg(1);
        Date expectedInitial = calendar.advance(start, 2, TimeUnit.DAYS,
                BusinessDayConvention.FOLLOWING);
        Date expectedFinal = calendar.advance(
                calendar.adjust(end, BusinessDayConvention.MODIFIED_FOLLOWING),
                2, TimeUnit.DAYS, BusinessDayConvention.FOLLOWING);

        assertEquals(2, exchanges.size());
        assertEquals(expectedInitial.serialNumber(),
                exchanges.get(0).date().serialNumber());
        assertEquals(expectedFinal.serialNumber(),
                exchanges.get(exchanges.size() - 1).date().serialNumber());
        assertEquals(expectedFinal.serialNumber(),
                overnightLeg.get(overnightLeg.size() - 1).date()
                        .serialNumber());
        assertEquals(
                calendar.adjust(end, BusinessDayConvention.MODIFIED_FOLLOWING)
                        .serialNumber(),
                helper.maturityDate().serialNumber());
        assertEquals(expectedFinal.serialNumber(),
                helper.pillarDate().serialNumber());

        double overnightNpv = 0.0;
        double annuity = 0.0;
        for (CashFlow cf : overnightLeg) {
            Coupon coupon = assertInstanceOf(Coupon.class, cf);
            double discount = discountCurve.discount(cf.date());
            overnightNpv += cf.amount() * discount;
            annuity += coupon.nominal() * coupon.accrualPeriod() * discount;
        }
        double expectedMargin =
                (100.0 * discountCurve.discount(expectedInitial)
                        - 100.0 * discountCurve.discount(expectedFinal)
                        - overnightNpv) / annuity;

        // QL_CHECK_SMALL is an absolute check.
        assertEquals(expectedMargin, helper.impliedQuote(), 1.0e-13);
    }

    @Test
    public void testSameDayOvernightPillar() {
        System.out.println("Testing same-day overnight pillar...");
        Date today = new Date(15, Month.JULY, 2026);
        Settings.instance.evaluationDate().equal(today);
        Settings.instance.setIncludeReferenceDateEvents(false);

        Calendar calendar = new Australia();
        Handle<YieldTermStructure> projection =
                new Handle<>(flatCurve(today, 0.04), true);
        Aonia aonia = new Aonia(projection);

        double margin = 0.0004;
        OvernightIndexedFundingRateHelper helper =
                new OvernightIndexedFundingRateHelper(margin,
                        new Period(1, TimeUnit.DAYS), 0, calendar,
                        BusinessDayConvention.FOLLOWING, false, aonia,
                        new Period(12, TimeUnit.MONTHS), new Actual365Fixed(),
                        0, true);
        List<RateHelper> helpers = new ArrayList<>();
        helpers.add(helper);
        PiecewiseYieldCurve curve = new PiecewiseYieldCurve(today, helpers,
                new Actual365Fixed());

        assertEquals(new Date(16, Month.JULY, 2026).serialNumber(),
                helper.pillarDate().serialNumber());
        curve.discount(helper.pillarDate());
        // QL_CHECK_SMALL is an absolute check.
        assertEquals(margin, helper.impliedQuote(), 1.0e-11);
    }
}
