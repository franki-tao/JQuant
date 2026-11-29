package instruments;

import jquant.CashFlow;
import jquant.Handle;
import jquant.Option;
import jquant.Quote;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.YoYInflationCoupon;
import jquant.cashflows.YoYInflationLeg;
import jquant.indexes.IndexManager;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.EUHICP;
import jquant.indexes.inflation.UKRPI;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.instruments.Swap;
import jquant.instruments.YearOnYearInflationSwap;
import jquant.instruments.YoYInflationCap;
import jquant.instruments.YoYInflationCapFloor;
import jquant.instruments.YoYInflationCollar;
import jquant.instruments.YoYInflationFloor;
import jquant.patterns.Observer;
import jquant.pricingengines.BlackFormula;
import jquant.pricingengines.DiscountingMultiLegSwapEngine;
import jquant.pricingengines.inflation.YoYInflationBachelierCapFloorEngine;
import jquant.pricingengines.inflation.YoYInflationBlackCapFloorEngine;
import jquant.pricingengines.inflation.YoYInflationUnitDisplacedBlackCapFloorEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.inflation.InflationBootstrapHelper;
import jquant.termstructures.inflation.PiecewiseYoYInflationCurve;
import jquant.termstructures.inflation.YoYInflationCurve;
import jquant.termstructures.inflation.YoYInflationTermStructure;
import jquant.termstructures.inflation.YearOnYearInflationSwapHelper;
import jquant.termstructures.volatility.inflation.ConstantYoYOptionletVolatility;
import jquant.termstructures.volatility.inflation.YoYOptionletVolatilitySurface;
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
import jquant.time.calendars.UnitedKingdom;
import jquant.time.daycounters.Actual365Fixed;
import jquant.time.daycounters.ActualActual;
import jquant.time.daycounters.Thirty360;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Official QuantLib {@code test-suite/inflationcapfloor.cpp} tests
 * (suite {@code InflationCapFloorTests}).
 */
public class InflationCapFloorTest {

    private SavedSettings savedSettings;
    private Set<Observer> evalObserversAtStart;
    private final List<String> boostErrors = new ArrayList<>();

    @BeforeEach
    void saveSettings() {
        savedSettings = new SavedSettings();
        evalObserversAtStart = snapshotEvalDateObservers();
        boostErrors.clear();
    }

    @AfterEach
    void restoreSettings() {
        try {
            if (!boostErrors.isEmpty())
                fail(String.join("\n", boostErrors));
        } finally {
            Set<Observer> added = snapshotEvalDateObservers();
            if (evalObserversAtStart != null)
                added.removeAll(evalObserversAtStart);
            for (Observer o : added)
                o.unregisterWithAll();
            IndexManager.Instance.clearHistories();
            savedSettings.restore();
        }
    }

    @SuppressWarnings("unchecked")
    private static Set<Observer> snapshotEvalDateObservers() {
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
        return Set.of();
    }

    private void check(boolean ok, String message) {
        if (!ok)
            boostErrors.add(message);
    }

    private void checkLess(double value, double tolerance, String message) {
        check(value < tolerance, message);
    }

    private static void require(boolean ok, String message) {
        if (!ok)
            fail(message);
    }

    private static double relativeError(double x, double y, double reference) {
        if (reference == 0.0)
            return Math.abs(x - y);
        return Math.abs(x - y) / Math.abs(reference);
    }

    private static double fabs(double x) {
        return Math.abs(x);
    }

    private record Datum(Date date, double rate) {
    }

    private static final double[] FIX_DATA = {
            189.9, 189.9, 189.6, 190.5, 191.6, 192.0,
            192.2, 192.2, 192.6, 193.1, 193.3, 193.6,
            194.1, 193.4, 194.2, 195.0, 196.5, 197.7,
            198.5, 198.5, 199.2, 200.1, 200.4, 201.1,
            202.7, 201.6, 203.1, 204.4, 205.4, 206.2,
            207.3, -999.0, -999.0};

    private static final List<Datum> YY_DATA = List.of(
            new Datum(new Date(13, Month.AUGUST, 2008), 2.95),
            new Datum(new Date(13, Month.AUGUST, 2009), 2.95),
            new Datum(new Date(13, Month.AUGUST, 2010), 2.93),
            new Datum(new Date(15, Month.AUGUST, 2011), 2.955),
            new Datum(new Date(13, Month.AUGUST, 2012), 2.945),
            new Datum(new Date(13, Month.AUGUST, 2013), 2.985),
            new Datum(new Date(13, Month.AUGUST, 2014), 3.01),
            new Datum(new Date(13, Month.AUGUST, 2015), 3.035),
            new Datum(new Date(13, Month.AUGUST, 2016), 3.055),  // note that
            new Datum(new Date(13, Month.AUGUST, 2017), 3.075),  // some dates will be on
            new Datum(new Date(13, Month.AUGUST, 2019), 3.105),  // holidays but the payment
            new Datum(new Date(15, Month.AUGUST, 2022), 3.135),  // calendar will roll them
            new Datum(new Date(13, Month.AUGUST, 2027), 3.155),
            new Datum(new Date(13, Month.AUGUST, 2032), 3.145),
            new Datum(new Date(13, Month.AUGUST, 2037), 3.145));

    private static List<InflationBootstrapHelper<YoYInflationTermStructure>> makeHelpers(
            List<Datum> iiData,
            YoYInflationIndex ii,
            CPI.InterpolationType interpolation,
            Period observationLag,
            Calendar calendar,
            BusinessDayConvention bdc,
            DayCounter dc,
            Handle<YieldTermStructure> discountCurve) {
        List<InflationBootstrapHelper<YoYInflationTermStructure>> instruments =
                new ArrayList<>();
        for (Datum datum : iiData) {
            Date maturity = datum.date();
            Handle<Quote> quote = new Handle<>(
                    new SimpleQuote(datum.rate() / 100.0), true);
            instruments.add(new YearOnYearInflationSwapHelper(quote,
                    observationLag, maturity, calendar, bdc, dc, ii,
                    interpolation, discountCurve));
        }
        return instruments;
    }

    /** Port of the official {@code CommonVars} fixture. */
    private static final class CommonVars {
        final Frequency frequency;
        final List<Double> nominals;
        final Calendar calendar;
        final BusinessDayConvention convention;
        final int fixingDays;
        final Date evaluationDate;
        final int settlementDays;
        final Date settlement;
        final Period observationLag;
        final DayCounter dc;
        YoYInflationIndex iir;

        final Handle<YieldTermStructure> nominalTS;
        YoYInflationTermStructure yoyTS;
        Handle<YoYInflationTermStructure> hy;

        CommonVars() {
            nominals = List.of(1000000.0);
            frequency = Frequency.ANNUAL;
            calendar = new UnitedKingdom();
            convention = BusinessDayConvention.MODIFIED_FOLLOWING;
            Date today = new Date(13, Month.AUGUST, 2007);
            evaluationDate = calendar.adjust(today);
            Settings.instance.evaluationDate().equal(evaluationDate);
            settlementDays = 0;
            fixingDays = 0;
            settlement = calendar.advance(today, settlementDays,
                    TimeUnit.DAYS);
            dc = new Thirty360(Thirty360.Convention.BondBasis);

            Date from = new Date(1, Month.JANUARY, 2005);
            Date to = new Date(13, Month.AUGUST, 2007);
            Schedule rpiSchedule = new MakeSchedule().from(from).to(to)
                    .withTenor(new Period(1, TimeUnit.MONTHS))
                    .withCalendar(new UnitedKingdom())
                    .withConvention(BusinessDayConvention.MODIFIED_FOLLOWING)
                    .toSchedule();
            UKRPI rpi = new UKRPI();
            require(rpiSchedule.size() == FIX_DATA.length,
                    "RPI schedule has " + rpiSchedule.size()
                            + " dates but there are " + FIX_DATA.length
                            + " fixings");
            for (int i = 0; i < rpiSchedule.size(); i++)
                rpi.addFixing(rpiSchedule.date(i), FIX_DATA[i]);

            iir = new YoYInflationIndex(rpi, null);

            YieldTermStructure nominalFF = new FlatForward(evaluationDate,
                    0.05, new ActualActual(ActualActual.Convention.ISDA));
            nominalTS = new Handle<>(nominalFF, true);

            // Official quirk: in the C++ fixture the constructor declares a
            // local `Period observationLag = Period(2,Months);` which shadows
            // the (default-constructed, hence zero) member of the same name.
            // Only the curve helpers use the local 2M lag; the coupon leg, the
            // volatility surface and the parity swap use the zero-lag member.
            Period helperObservationLag = new Period(2, TimeUnit.MONTHS);
            observationLag = new Period(0, TimeUnit.DAYS);

            List<InflationBootstrapHelper<YoYInflationTermStructure>> helpers =
                    makeHelpers(YY_DATA, iir, CPI.InterpolationType.Flat,
                            helperObservationLag, calendar, convention, dc,
                            nominalTS);

            Date baseDate = rpi.lastFixingDate();
            double baseYYRate = YY_DATA.get(0).rate() / 100.0;
            PiecewiseYoYInflationCurve pYYTS = new PiecewiseYoYInflationCurve(
                    evaluationDate, baseDate, baseYYRate, iir.frequency(),
                    dc, helpers);
            yoyTS = pYYTS;

            hy = new Handle<>(pYYTS, true);
            iir = new YoYInflationIndex(rpi, hy);
        }

        List<CashFlow> makeYoYLeg(Date startDate, int length) {
            Date endDate = calendar.advance(startDate,
                    length, TimeUnit.YEARS, BusinessDayConvention.UNADJUSTED);
            Schedule schedule = new Schedule(startDate, endDate,
                    new Period(frequency), calendar,
                    BusinessDayConvention.UNADJUSTED,
                    BusinessDayConvention.UNADJUSTED,
                    DateGenerationRule.FORWARD, false,
                    new Date(), new Date());
            return new YoYInflationLeg(schedule, calendar, iir,
                    observationLag, CPI.InterpolationType.Flat)
                    .withNotionals(nominals)
                    .withPaymentDayCounter(dc)
                    .withPaymentAdjustment(convention)
                    .toLeg();
        }

        Handle<YoYOptionletVolatilitySurface> makeVol(double volatility) {
            return new Handle<>(new ConstantYoYOptionletVolatility(
                    volatility, settlementDays, calendar, convention, dc,
                    observationLag, frequency, false), true);
        }

        jquant.PricingEngine makeEngine(double volatility, int which) {
            Handle<YoYOptionletVolatilitySurface> vol = makeVol(volatility);
            switch (which) {
                case 0:
                    return new YoYInflationBlackCapFloorEngine(iir, vol,
                            nominalTS);
                case 1:
                    return new YoYInflationUnitDisplacedBlackCapFloorEngine(
                            iir, vol, nominalTS);
                case 2:
                    return new YoYInflationBachelierCapFloorEngine(iir, vol,
                            nominalTS);
                default:
                    throw new IllegalArgumentException(
                            "unknown engine request: which = " + which
                                    + " should be 0=Black,1=DD,2=Bachelier");
            }
        }

        YoYInflationCapFloor makeYoYCapFloor(YoYInflationCapFloor.Type type,
                                             List<CashFlow> leg,
                                             double strike,
                                             double volatility,
                                             int which) {
            YoYInflationCapFloor result;
            switch (type) {
                case Cap:
                    result = new YoYInflationCap(leg, List.of(strike));
                    break;
                case Floor:
                    result = new YoYInflationFloor(leg, List.of(strike));
                    break;
                default:
                    throw new IllegalArgumentException(
                            "unknown YoYInflation cap/floor type");
            }
            result.setPricingEngine(makeEngine(volatility, which));
            return result;
        }
    }

    @Test
    public void testConsistency() {
        System.out.println("Testing consistency between yoy inflation cap,"
                + " floor and collar...");

        CommonVars vars = new CommonVars();

        int[] lengths = {1, 2, 3, 5, 7, 10, 15, 20};
        double[] capRates = {0.01, 0.025, 0.029, 0.03, 0.031, 0.035, 0.07};
        double[] floorRates = {0.01, 0.025, 0.029, 0.03, 0.031, 0.035, 0.07};
        double[] vols = {0.001, 0.005, 0.010, 0.015, 0.020};

        for (int whichPricer = 0; whichPricer < 3; whichPricer++) {
            for (int length : lengths) {
                for (double capRate : capRates) {
                    for (double floorRate : floorRates) {
                        for (double vol : vols) {

                            List<CashFlow> leg =
                                    vars.makeYoYLeg(vars.evaluationDate, length);

                            YoYInflationCapFloor cap = vars.makeYoYCapFloor(
                                    YoYInflationCapFloor.Type.Cap, leg, capRate,
                                    vol, whichPricer);

                            YoYInflationCapFloor floor = vars.makeYoYCapFloor(
                                    YoYInflationCapFloor.Type.Floor, leg,
                                    floorRate, vol, whichPricer);

                            YoYInflationCollar collar = new YoYInflationCollar(
                                    leg, List.of(capRate), List.of(floorRate));
                            collar.setPricingEngine(
                                    vars.makeEngine(vol, whichPricer));

                            if (fabs((cap.NPV() - floor.NPV()) - collar.NPV())
                                    > 1e-6) {
                                fail("inconsistency between cap, floor and collar:\n"
                                        + "    length:       " + length + " years\n"
                                        + "    volatility:   " + vol + "\n"
                                        + "    cap value:    " + cap.NPV()
                                        + " at strike: " + capRate + "\n"
                                        + "    floor value:  " + floor.NPV()
                                        + " at strike: " + floorRate + "\n"
                                        + "    collar value: " + collar.NPV());
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    public void testParity() {
        System.out.println("Testing yoy inflation cap/floor parity...");

        CommonVars vars = new CommonVars();

        int[] lengths = {1, 2, 3, 5, 7, 10, 15, 20};
        // vol is low ...
        double[] strikes = {0., 0.025, 0.029, 0.03, 0.031, 0.035, 0.07};
        // yoy inflation vol is generally very low
        double[] vols = {0.001, 0.005, 0.010, 0.015, 0.020};

        // cap-floor-swap parity is model-independent
        for (int whichPricer = 0; whichPricer < 3; whichPricer++) {
            for (int length : lengths) {
                for (double strike : strikes) {
                    for (double vol : vols) {

                        List<CashFlow> leg =
                                vars.makeYoYLeg(vars.evaluationDate, length);

                        YoYInflationCapFloor cap = vars.makeYoYCapFloor(
                                YoYInflationCapFloor.Type.Cap, leg, strike,
                                vol, whichPricer);

                        YoYInflationCapFloor floor = vars.makeYoYCapFloor(
                                YoYInflationCapFloor.Type.Floor, leg, strike,
                                vol, whichPricer);

                        Date from = vars.nominalTS.currentLink().referenceDate();
                        Date to = from.add(new Period(length, TimeUnit.YEARS));
                        Schedule yoySchedule = new MakeSchedule().from(from).to(to)
                                .withTenor(new Period(1, TimeUnit.YEARS))
                                .withCalendar(new UnitedKingdom())
                                .withConvention(BusinessDayConvention.UNADJUSTED)
                                .backwards()
                                .toSchedule();

                        YearOnYearInflationSwap swap =
                                new YearOnYearInflationSwap(Swap.Type.Payer,
                                        1000000.0,
                                        yoySchedule, // fixed schedule, but same as yoy
                                        strike, vars.dc, yoySchedule, vars.iir,
                                        vars.observationLag,
                                        CPI.InterpolationType.Flat,
                                        0.0, // spread on index
                                        vars.dc, new UnitedKingdom(),
                                        BusinessDayConvention.MODIFIED_FOLLOWING);

                        swap.setPricingEngine(
                                new DiscountingMultiLegSwapEngine(
                                        vars.nominalTS));

                        // N.B. nominals are 10e6
                        if (fabs((cap.NPV() - floor.NPV()) - swap.NPV())
                                > 1.0e-6) {
                            fail("put/call parity violated:\n"
                                    + "    length:      " + length + " years\n"
                                    + "    volatility:  " + vol + "\n"
                                    + "    strike:      " + strike + "\n"
                                    + "    cap value:   " + cap.NPV() + "\n"
                                    + "    floor value: " + floor.NPV() + "\n"
                                    + "    swap value:  " + swap.NPV());
                        }
                    }
                }
            }
        }
    }

    @Test
    public void testTimeValueNearVolatilityBaseDate() {
        System.out.println(
                "Testing yoy inflation optionlet time value near the"
                        + " volatility base date...");

        Date today = new Date(21, Month.SEPTEMBER, 2026);
        Settings.instance.evaluationDate().equal(today);
        DayCounter dc = new Actual365Fixed();
        Period observationLag = new Period(3, TimeUnit.MONTHS);
        Handle<YieldTermStructure> discountCurve = new Handle<>(
                new FlatForward(today, 0.03, dc), true);
        double forward = 0.024, strike = 0.0225;
        Handle<YoYInflationTermStructure> yoyCurve = new Handle<>(
                new YoYInflationCurve(today,
                        List.of(new Date(1, Month.JULY, 2026),
                                new Date(1, Month.JULY, 2027)),
                        List.of(forward, forward), Frequency.MONTHLY, dc),
                true);
        YoYInflationIndex index = new YoYInflationIndex(new EUHICP(), yoyCurve);
        YoYInflationCoupon coupon = new YoYInflationCoupon(
                new Date(15, Month.NOVEMBER, 2026), 1000000.0,
                new Date(15, Month.NOVEMBER, 2025),
                new Date(15, Month.NOVEMBER, 2026), 0, index, observationLag,
                CPI.InterpolationType.Flat, dc);
        List<CashFlow> leg = List.of(coupon);
        Date fixingDate = coupon.fixingDate();
        double discount = coupon.nominal() * coupon.accrualPeriod()
                * discountCurve.currentLink().discount(coupon.date());
        double vol = 0.40;
        String[] engineNames = {"Black", "unit-displaced Black", "Bachelier"};

        for (boolean interpolated : new boolean[]{false, true}) {
            Handle<YoYOptionletVolatilitySurface> volatility = new Handle<>(
                    new ConstantYoYOptionletVolatility(vol, 0,
                            new NullCalendar(), BusinessDayConvention.UNADJUSTED,
                            dc, observationLag, Frequency.MONTHLY,
                            interpolated), true);

            require(TimeUtils.greater(fixingDate, volatility.currentLink().baseDate()),
                    "fixing date should be after the volatility base date");
            require(TimeUtils.less(fixingDate,
                            volatility.currentLink().baseDate()
                                    .add(observationLag)),
                    "fixing date should be before base date plus observation lag");
            require(volatility.currentLink().timeFromBase(fixingDate) < 0.0,
                    "time from base should be negative");

            // Flat observations use August 1; interpolated observations use August 15.
            Date observationDate = interpolated ? fixingDate
                    : new Date(1, Month.AUGUST, 2026);
            double time = dc.yearFraction(
                    volatility.currentLink().baseDate(), observationDate);
            double variance = volatility.currentLink()
                    .totalVariance(fixingDate, strike, new Period(0, TimeUnit.DAYS));
            require(variance > 0.0, "variance should be positive");
            require(Math.abs(variance - vol * vol * time) <= 1.0e-14,
                    "variance (" + variance + ") differs from vol*vol*time ("
                            + (vol * vol * time) + ")");
            double stdDev = Math.sqrt(variance);

            List<jquant.PricingEngine> engines = List.of(
                    new YoYInflationBlackCapFloorEngine(index, volatility,
                            discountCurve),
                    new YoYInflationUnitDisplacedBlackCapFloorEngine(index,
                            volatility, discountCurve),
                    new YoYInflationBachelierCapFloorEngine(index, volatility,
                            discountCurve));

            for (int which = 0; which < engines.size(); ++which) {
                for (YoYInflationCapFloor.Type type : YoYInflationCapFloor.Type.values()) {
                    if (type == YoYInflationCapFloor.Type.Collar)
                        continue;
                    String context = engineNames[which] + ", " + type
                            + ", interpolated=" + interpolated;
                    YoYInflationCapFloor option = new YoYInflationCapFloor(type,
                            leg, List.of(strike));
                    option.setPricingEngine(engines.get(which));
                    Option.Type optionType =
                            type == YoYInflationCapFloor.Type.Cap
                                    ? Option.Type.Call : Option.Type.Put;
                    double expected;
                    if (which == 2) {
                        expected = BlackFormula.bachelierBlackFormula(optionType,
                                strike, forward, stdDev, discount);
                    } else {
                        double displacement = which == 1 ? 1.0 : 0.0;
                        expected = BlackFormula.blackFormula(optionType, strike,
                                forward, stdDev, discount, displacement);
                    }
                    double intrinsic = discount * Math.max(
                            optionType == Option.Type.Call
                                    ? forward - strike : strike - forward, 0.0);
                    double price = option.NPV();
                    check(price > intrinsic,
                            "optionlet price " + price
                                    + " does not exceed intrinsic value "
                                    + intrinsic + " [" + context + "]");
                    check(fabs(price - expected) < 1.0e-8,
                            "optionlet price " + price
                                    + " differs from formula value " + expected
                                    + " [" + context + "]");
                    @SuppressWarnings("unchecked")
                    List<Double> stdDevs = option.result("optionletsStdDev",
                            List.class);
                    require(stdDevs.size() == 1,
                            "expected one reported standard deviation, got "
                                    + stdDevs.size() + " [" + context + "]");
                    check(fabs(stdDevs.get(0) - stdDev) < 1.0e-14,
                            "reported standard deviation " + stdDevs.get(0)
                                    + " differs from surface value " + stdDev
                                    + " [" + context + "]");
                }
            }
        }
    }

    @Test
    public void testVolatilityQuoteObservability() {
        System.out.println(
                "Testing yoy inflation cap repricing when its volatility"
                        + " quote moves...");

        CommonVars vars = new CommonVars();

        SimpleQuote quote = new SimpleQuote(0.01);
        Handle<YoYOptionletVolatilitySurface> volatility = new Handle<>(
                new ConstantYoYOptionletVolatility(new Handle<>(quote, true),
                        vars.settlementDays, vars.calendar, vars.convention,
                        vars.dc, vars.observationLag, vars.frequency, false),
                true);

        List<CashFlow> leg = vars.makeYoYLeg(vars.evaluationDate, 2);
        YoYInflationCap cap = new YoYInflationCap(leg, List.of(0.0295));
        cap.setPricingEngine(new YoYInflationBlackCapFloorEngine(
                vars.iir, volatility, vars.nominalTS));

        double quoted = cap.NPV();
        quote.setValue(0.02);
        double moved = cap.NPV();

        check(moved != quoted,
                "yoy cap NPV did not move when its volatility quote did: "
                        + quoted + " at vol 0.01 and " + moved + " at vol 0.02");

        List<CashFlow> other = vars.makeYoYLeg(vars.evaluationDate, 2);
        YoYInflationCap fixed = new YoYInflationCap(other, List.of(0.0295));
        fixed.setPricingEngine(vars.makeEngine(0.02, 0));

        double expected = fixed.NPV();
        check(relativeError(moved, expected, expected) < 1.0e-10,
                "yoy cap priced off a quote of 0.02 gives " + moved
                        + ", off a value of 0.02 gives " + expected);
    }

    @Test
    public void testCachedValue() {
        System.out.println("Testing Black yoy inflation cap/floor price"
                + " against cached values...");

        CommonVars vars = new CommonVars();

        int whichPricer = 0; // black

        double K = 0.0295; // one centi-point is fair rate error i.e. < 1 cp
        int j = 2;
        List<CashFlow> leg = vars.makeYoYLeg(vars.evaluationDate, j);
        YoYInflationCapFloor cap = vars.makeYoYCapFloor(
                YoYInflationCapFloor.Type.Cap, leg, K, 0.01, whichPricer);

        YoYInflationCapFloor floor = vars.makeYoYCapFloor(
                YoYInflationCapFloor.Type.Floor, leg, K, 0.01, whichPricer);

        // close to atm prices
        double cachedCapNPVblack = 219.452;
        double cachedFloorNPVblack = 314.641;
        // N.B. notionals are 10e6.
        checkLess(fabs(cap.NPV() - cachedCapNPVblack), 0.02,
                "yoy cap cached NPV wrong " + cap.NPV() + " should be "
                        + cachedCapNPVblack + " Black pricer diff was "
                        + fabs(cap.NPV() - cachedCapNPVblack));
        checkLess(fabs(floor.NPV() - cachedFloorNPVblack), 0.02,
                "yoy floor cached NPV wrong " + floor.NPV() + " should be "
                        + cachedFloorNPVblack + " Black pricer diff was "
                        + fabs(floor.NPV() - cachedFloorNPVblack));

        whichPricer = 1; // dd

        cap = vars.makeYoYCapFloor(YoYInflationCapFloor.Type.Cap, leg, K, 0.01,
                whichPricer);
        floor = vars.makeYoYCapFloor(YoYInflationCapFloor.Type.Floor, leg, K,
                0.01, whichPricer);

        // close to atm prices
        double cachedCapNPVdd = 9114.61;
        double cachedFloorNPVdd = 9209.8;
        // N.B. notionals are 10e6.
        checkLess(fabs(cap.NPV() - cachedCapNPVdd), 0.22,
                "yoy cap cached NPV wrong " + cap.NPV() + " should be "
                        + cachedCapNPVdd + " dd Black pricer diff was "
                        + fabs(cap.NPV() - cachedCapNPVdd));
        checkLess(fabs(floor.NPV() - cachedFloorNPVdd), 0.22,
                "yoy floor cached NPV wrong " + floor.NPV() + " should be "
                        + cachedFloorNPVdd + " dd Black pricer diff was "
                        + fabs(floor.NPV() - cachedFloorNPVdd));

        whichPricer = 2; // bachelier

        cap = vars.makeYoYCapFloor(YoYInflationCapFloor.Type.Cap, leg, K, 0.01,
                whichPricer);
        floor = vars.makeYoYCapFloor(YoYInflationCapFloor.Type.Floor, leg, K,
                0.01, whichPricer);

        // close to atm prices
        double cachedCapNPVbac = 8852.4;
        double cachedFloorNPVbac = 8947.59;
        // N.B. notionals are 10e6.
        checkLess(fabs(cap.NPV() - cachedCapNPVbac), 0.22,
                "yoy cap cached NPV wrong " + cap.NPV() + " should be "
                        + cachedCapNPVbac + " bac Black pricer diff was "
                        + fabs(cap.NPV() - cachedCapNPVbac));
        checkLess(fabs(floor.NPV() - cachedFloorNPVbac), 0.22,
                "yoy floor cached NPV wrong " + floor.NPV() + " should be "
                        + cachedFloorNPVbac + " bac Black pricer diff was "
                        + fabs(floor.NPV() - cachedFloorNPVbac));
    }
}
