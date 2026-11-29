package instruments;

import jquant.CashFlow;
import jquant.Handle;
import jquant.Quote;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.BachelierYoYInflationCouponPricer;
import jquant.cashflows.BlackYoYInflationCouponPricer;
import jquant.cashflows.CashFlows;
import jquant.cashflows.FixedRateLeg;
import jquant.cashflows.UnitDisplacedBlackYoYInflationCouponPricer;
import jquant.cashflows.YoYInflationCouponPricer;
import jquant.cashflows.YoYInflationLeg;
import jquant.indexes.IndexManager;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.UKRPI;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.instruments.Swap;
import jquant.instruments.YearOnYearInflationSwap;
import jquant.instruments.YoYInflationCap;
import jquant.instruments.YoYInflationCapFloor;
import jquant.instruments.YoYInflationCollar;
import jquant.instruments.YoYInflationFloor;
import jquant.patterns.Observer;
import jquant.pricingengines.DiscountingMultiLegSwapEngine;
import jquant.pricingengines.inflation.YoYInflationBachelierCapFloorEngine;
import jquant.pricingengines.inflation.YoYInflationBlackCapFloorEngine;
import jquant.pricingengines.inflation.YoYInflationUnitDisplacedBlackCapFloorEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.inflation.InflationBootstrapHelper;
import jquant.termstructures.inflation.PiecewiseYoYInflationCurve;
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
import jquant.time.calendars.UnitedKingdom;
import jquant.time.daycounters.ActualActual;
import jquant.time.daycounters.Thirty360;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Official QuantLib {@code test-suite/inflationcapflooredcoupon.cpp} tests
 * (suite {@code InflationCapFlooredCouponTests}).
 */
public class InflationCapFlooredCouponTest {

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

    private static void require(boolean ok, String message) {
        if (!ok)
            fail(message);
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
            Period observationLag,
            CPI.InterpolationType interpolation,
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
        final int length = 7;
        final Date startDate;
        final double volatility = 0.01;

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
            startDate = settlement;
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

            observationLag = new Period(2, TimeUnit.MONTHS);

            List<InflationBootstrapHelper<YoYInflationTermStructure>> helpers =
                    makeHelpers(YY_DATA, iir, observationLag,
                            CPI.InterpolationType.Flat, calendar, convention,
                            dc, nominalTS);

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
            return makeYoYLeg(startDate, length, 1.0, 0.0);
        }

        List<CashFlow> makeYoYLeg(Date startDate, int length,
                                  double gearing, double spread) {
            Date endDate = calendar.advance(startDate, length,
                    TimeUnit.YEARS, BusinessDayConvention.UNADJUSTED);
            Schedule schedule = new Schedule(startDate, endDate,
                    new Period(frequency), calendar,
                    BusinessDayConvention.UNADJUSTED,
                    BusinessDayConvention.UNADJUSTED,
                    DateGenerationRule.FORWARD, false,
                    new Date(), new Date());

            List<Double> gearingVector =
                    new ArrayList<>(Collections.nCopies(length, gearing));
            List<Double> spreadVector =
                    new ArrayList<>(Collections.nCopies(length, spread));

            return new YoYInflationLeg(schedule, calendar, iir,
                    observationLag, CPI.InterpolationType.Flat)
                    .withNotionals(nominals)
                    .withPaymentDayCounter(dc)
                    .withGearings(gearingVector)
                    .withSpreads(spreadVector)
                    .withPaymentAdjustment(convention)
                    .toLeg();
        }

        List<CashFlow> makeFixedLeg(Date startDate, int length) {
            Date endDate = calendar.advance(startDate, length,
                    TimeUnit.YEARS, convention);
            Schedule schedule = new Schedule(startDate, endDate,
                    new Period(frequency), calendar, convention, convention,
                    DateGenerationRule.FORWARD, false,
                    new Date(), new Date());
            List<Double> coupons =
                    new ArrayList<>(Collections.nCopies(length, 0.0));
            return new FixedRateLeg(schedule)
                    .withNotionals(nominals)
                    .withCouponRates(coupons, dc)
                    .leg();
        }

        List<CashFlow> makeYoYCapFlooredLeg(int which,
                                            Date startDate,
                                            int length,
                                            List<Double> caps,
                                            List<Double> floors,
                                            double volatility,
                                            double gearing,
                                            double spread) {
            Handle<YoYOptionletVolatilitySurface> vol = new Handle<>(
                    new ConstantYoYOptionletVolatility(volatility,
                            settlementDays, calendar, convention, dc,
                            observationLag, frequency, false), true);

            YoYInflationCouponPricer pricer;
            switch (which) {
                case 0:
                    pricer = new BlackYoYInflationCouponPricer(vol, nominalTS);
                    break;
                case 1:
                    pricer = new UnitDisplacedBlackYoYInflationCouponPricer(
                            vol, nominalTS);
                    break;
                case 2:
                    pricer = new BachelierYoYInflationCouponPricer(vol,
                            nominalTS);
                    break;
                default:
                    throw new IllegalArgumentException(
                            "unknown coupon pricer request: which = " + which
                                    + " should be 0=Black,1=DD,2=Bachelier");
            }

            List<Double> gearingVector =
                    new ArrayList<>(Collections.nCopies(length, gearing));
            List<Double> spreadVector =
                    new ArrayList<>(Collections.nCopies(length, spread));

            Date endDate = calendar.advance(startDate, length,
                    TimeUnit.YEARS, BusinessDayConvention.UNADJUSTED);
            Schedule schedule = new Schedule(startDate, endDate,
                    new Period(frequency), calendar,
                    BusinessDayConvention.UNADJUSTED,
                    BusinessDayConvention.UNADJUSTED,
                    DateGenerationRule.FORWARD, false,
                    new Date(), new Date());

            List<CashFlow> yoyLeg = new YoYInflationLeg(schedule, calendar,
                    iir, observationLag, CPI.InterpolationType.Flat)
                    .withNotionals(nominals)
                    .withPaymentDayCounter(dc)
                    .withPaymentAdjustment(convention)
                    .withGearings(gearingVector)
                    .withSpreads(spreadVector)
                    .withCaps(caps)
                    .withFloors(floors)
                    .toLeg();

            YoYInflationLeg.setCouponPricer(yoyLeg, pricer);

            return yoyLeg;
        }

        jquant.PricingEngine makeEngine(double volatility, int which) {
            Handle<YoYOptionletVolatilitySurface> vol = new Handle<>(
                    new ConstantYoYOptionletVolatility(volatility,
                            settlementDays, calendar, convention, dc,
                            observationLag, frequency, false), true);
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
    public void testDecomposition() {
        System.out.println("Testing collared coupon against its decomposition...");

        CommonVars vars = new CommonVars();

        double tolerance = 1e-10;
        double floorstrike = 0.05;
        double capstrike = 0.10;
        List<Double> caps = new ArrayList<>(
                Collections.nCopies(vars.length, capstrike));
        List<Double> caps0 = new ArrayList<>();
        List<Double> floors = new ArrayList<>(
                Collections.nCopies(vars.length, floorstrike));
        List<Double> floors0 = new ArrayList<>();
        double gearingP = 0.5;
        double spreadP = 0.002;
        double gearingN = -1.5;
        double spreadN = 0.12;
        // fixed leg with zero rate
        List<CashFlow> fixedLeg = vars.makeFixedLeg(vars.startDate, vars.length);
        // floating leg with gearing=1 and spread=0
        List<CashFlow> floatLeg = vars.makeYoYLeg(vars.startDate, vars.length);
        // floating leg with positive gearing (gearingP) and spread<>0
        List<CashFlow> floatLegP = vars.makeYoYLeg(vars.startDate,
                vars.length, gearingP, spreadP);
        // floating leg with negative gearing (gearingN) and spread<>0
        List<CashFlow> floatLegN = vars.makeYoYLeg(vars.startDate,
                vars.length, gearingN, spreadN);
        // Swap with null fixed leg and floating leg with gearing=1 and spread=0
        Swap vanillaLeg = new Swap(fixedLeg, floatLeg);
        // Swap with null fixed leg and floating leg with positive gearing and spread<>0
        Swap vanillaLegP = new Swap(fixedLeg, floatLegP);
        // Swap with null fixed leg and floating leg with negative gearing and spread<>0
        Swap vanillaLegN = new Swap(fixedLeg, floatLegN);

        jquant.PricingEngine engine =
                new DiscountingMultiLegSwapEngine(vars.nominalTS);

        vanillaLeg.setPricingEngine(engine);    // here use the autoset feature
        vanillaLegP.setPricingEngine(engine);
        vanillaLegN.setPricingEngine(engine);

        // CAPPED coupon - Decomposition of payoff
        // Payoff = Nom * Min(rate,strike) * accrualperiod =
        // = Nom * [rate + Min(0,strike-rate)] * accrualperiod =
        // = Nom * rate * accrualperiod - Nom * Max(rate-strike,0) * accrualperiod =
        // = VanillaFloatingLeg - Call
        //

        int whichPricer = 0;

        // Case gearing = 1 and spread = 0
        List<CashFlow> cappedLeg = vars.makeYoYCapFlooredLeg(whichPricer,
                vars.startDate, vars.length, caps, floors0, vars.volatility,
                1.0, 0.0);
        Swap capLeg = new Swap(fixedLeg, cappedLeg);
        capLeg.setPricingEngine(engine);
        YoYInflationCap cap = new YoYInflationCap(floatLeg, List.of(capstrike));
        cap.setPricingEngine(vars.makeEngine(vars.volatility, whichPricer));
        double npvVanilla = vanillaLeg.NPV();
        double npvCappedLeg = capLeg.NPV();
        double npvCap = cap.NPV();
        double error = Math.abs(npvCappedLeg - (npvVanilla - npvCap));
        check(error <= tolerance,
                "\nYoY Capped Leg: gearing=1, spread=0%, strike="
                        + capstrike * 100 + "%\n"
                        + "  Capped Floating Leg NPV: " + npvCappedLeg + "\n"
                        + "  Floating Leg NPV - Cap NPV: "
                        + (npvVanilla - npvCap) + "\n"
                        + "  Diff: " + error);

        // gearing = 1 and spread = 0
        // FLOORED coupon - Decomposition of payoff
        // Payoff = Nom * Max(rate,strike) * accrualperiod =
        // = Nom * [rate + Max(0,strike-rate)] * accrualperiod =
        // = Nom * rate * accrualperiod + Nom * Max(strike-rate,0) * accrualperiod =
        // = VanillaFloatingLeg + Put
        //

        List<CashFlow> flooredLeg = vars.makeYoYCapFlooredLeg(whichPricer,
                vars.startDate, vars.length, caps0, floors, vars.volatility,
                1.0, 0.0);
        Swap floorLeg = new Swap(fixedLeg, flooredLeg);
        floorLeg.setPricingEngine(engine);
        YoYInflationFloor floor = new YoYInflationFloor(floatLeg,
                List.of(floorstrike));
        floor.setPricingEngine(vars.makeEngine(vars.volatility, whichPricer));
        double npvFlooredLeg = floorLeg.NPV();
        double npvFloor = floor.NPV();
        error = Math.abs(npvFlooredLeg - (npvVanilla + npvFloor));
        check(error <= tolerance,
                "YoY Floored Leg: gearing=1, spread=0%, strike="
                        + floorstrike * 100 + "%\n"
                        + "  Floored Floating Leg NPV: " + npvFlooredLeg + "\n"
                        + "  Floating Leg NPV + Floor NPV: "
                        + (npvVanilla + npvFloor) + "\n"
                        + "  Diff: " + error);

        // gearing = 1 and spread = 0
        // COLLARED coupon - Decomposition of payoff
        // Payoff = Nom * Min(strikem,Max(rate,strikeM)) * accrualperiod =
        // = VanillaFloatingLeg - Collar
        //

        List<CashFlow> collaredLeg = vars.makeYoYCapFlooredLeg(whichPricer,
                vars.startDate, vars.length, caps, floors, vars.volatility,
                1.0, 0.0);
        Swap collarLeg = new Swap(fixedLeg, collaredLeg);
        collarLeg.setPricingEngine(engine);
        YoYInflationCollar collar = new YoYInflationCollar(floatLeg,
                List.of(capstrike), List.of(floorstrike));
        collar.setPricingEngine(vars.makeEngine(vars.volatility, whichPricer));
        double npvCollaredLeg = collarLeg.NPV();
        double npvCollar = collar.NPV();
        error = Math.abs(npvCollaredLeg - (npvVanilla - npvCollar));
        check(error <= tolerance,
                "\nYoY Collared Leg: gearing=1, spread=0%, strike="
                        + floorstrike * 100 + "% and " + capstrike * 100
                        + "%\n"
                        + "  Collared Floating Leg NPV: " + npvCollaredLeg
                        + "\n"
                        + "  Floating Leg NPV - Collar NPV: "
                        + (npvVanilla - npvCollar) + "\n"
                        + "  Diff: " + error);

        // gearing = a and spread = b
        // CAPPED coupon - Decomposition of payoff
        // Payoff
        // = Nom * Min(a*rate+b,strike) * accrualperiod =
        // = Nom * [a*rate+b + Min(0,strike-a*rate-b)] * accrualperiod =
        // = Nom * a*rate+b * accrualperiod + Nom * Min(strike-b-a*rate,0) * accrualperiod
        // --> If a>0 (assuming positive effective strike):
        // Payoff = VanillaFloatingLeg - Call(a*rate+b,strike)
        // --> If a<0 (assuming positive effective strike):
        // Payoff = VanillaFloatingLeg + Nom * Min(strike-b+|a|*rate+,0) * accrualperiod =
        // = VanillaFloatingLeg + Put(|a|*rate+b,strike)
        //

        // Positive gearing
        List<CashFlow> cappedLegP = vars.makeYoYCapFlooredLeg(whichPricer,
                vars.startDate, vars.length, caps, floors0, vars.volatility,
                gearingP, spreadP);
        Swap capLegP = new Swap(fixedLeg, cappedLegP);
        capLegP.setPricingEngine(engine);
        YoYInflationCap capP = new YoYInflationCap(floatLegP,
                List.of(capstrike));
        capP.setPricingEngine(vars.makeEngine(vars.volatility, whichPricer));
        npvVanilla = vanillaLegP.NPV();
        npvCappedLeg = capLegP.NPV();
        npvCap = capP.NPV();
        error = Math.abs(npvCappedLeg - (npvVanilla - npvCap));
        check(error <= tolerance,
                "\nYoY Capped Leg: gearing=" + gearingP + ", "
                        + "spread= " + spreadP * 100
                        + "%, strike=" + capstrike * 100 + "%, "
                        + "effective strike= " + (capstrike - spreadP) / gearingP * 100
                        + "%\n"
                        + "  Capped Floating Leg NPV: " + npvCappedLeg + "\n"
                        + "  Vanilla Leg NPV: " + npvVanilla + "\n"
                        + "  Cap NPV: " + npvCap + "\n"
                        + "  Floating Leg NPV - Cap NPV: "
                        + (npvVanilla - npvCap) + "\n"
                        + "  Diff: " + error);

        // Negative gearing
        List<CashFlow> cappedLegN = vars.makeYoYCapFlooredLeg(whichPricer,
                vars.startDate, vars.length, caps, floors0, vars.volatility,
                gearingN, spreadN);
        Swap capLegN = new Swap(fixedLeg, cappedLegN);
        capLegN.setPricingEngine(engine);
        YoYInflationFloor floorN = new YoYInflationFloor(floatLeg,
                List.of((capstrike - spreadN) / gearingN));
        floorN.setPricingEngine(vars.makeEngine(vars.volatility, whichPricer));
        npvVanilla = vanillaLegN.NPV();
        npvCappedLeg = capLegN.NPV();
        npvFloor = floorN.NPV();
        error = Math.abs(npvCappedLeg - (npvVanilla + gearingN * npvFloor));
        check(error <= tolerance,
                "\nYoY Capped Leg: gearing=" + gearingN + ", "
                        + "spread= " + spreadN * 100
                        + "%, strike=" + capstrike * 100 + "%, "
                        + "effective strike= " + (capstrike - spreadN) / gearingN * 100
                        + "%\n"
                        + "  Capped Floating Leg NPV: " + npvCappedLeg + "\n"
                        + "  npv Vanilla: " + npvVanilla + "\n"
                        + "  npvFloor: " + npvFloor + "\n"
                        + "  Floating Leg NPV - Cap NPV: "
                        + (npvVanilla + gearingN * npvFloor) + "\n"
                        + "  Diff: " + error);

        // gearing = a and spread = b
        // FLOORED coupon - Decomposition of payoff
        // Payoff
        // = Nom * Max(a*rate+b,strike) * accrualperiod =
        // = Nom * [a*rate+b + Max(0,strike-a*rate-b)] * accrualperiod =
        // = Nom * a*rate+b * accrualperiod + Nom * Max(strike-b-a*rate,0) * accrualperiod
        // --> If a>0 (assuming positive effective strike):
        // Payoff = VanillaFloatingLeg + Put(a*rate+b,strike)
        // --> If a<0 (assuming positive effective strike):
        // Payoff = VanillaFloatingLeg + Nom * Max(strike-b+|a|*rate+,0) * accrualperiod =
        // = VanillaFloatingLeg - Call(|a|*rate+b,strike)
        //

        // Positive gearing
        List<CashFlow> flooredLegP1 = vars.makeYoYCapFlooredLeg(whichPricer,
                vars.startDate, vars.length, caps0, floors, vars.volatility,
                gearingP, spreadP);
        Swap floorLegP1 = new Swap(fixedLeg, flooredLegP1);
        floorLegP1.setPricingEngine(engine);
        YoYInflationFloor floorP1 = new YoYInflationFloor(floatLegP,
                List.of(floorstrike));
        floorP1.setPricingEngine(vars.makeEngine(vars.volatility, whichPricer));
        npvVanilla = vanillaLegP.NPV();
        npvFlooredLeg = floorLegP1.NPV();
        npvFloor = floorP1.NPV();
        error = Math.abs(npvFlooredLeg - (npvVanilla + npvFloor));
        check(error <= tolerance,
                "\nYoY Floored Leg: gearing=" + gearingP + ", "
                        + "spread= " + spreadP * 100 + "%, strike="
                        + floorstrike * 100 + "%, "
                        + "effective strike= " + (floorstrike - spreadP) / gearingP * 100
                        + "%\n"
                        + "  Floored Floating Leg NPV: " + npvFlooredLeg
                        + "\n"
                        + "  Floating Leg NPV + Floor NPV: "
                        + (npvVanilla + npvFloor) + "\n"
                        + "  Diff: " + error);
        // Negative gearing
        List<CashFlow> flooredLegN = vars.makeYoYCapFlooredLeg(whichPricer,
                vars.startDate, vars.length, caps0, floors, vars.volatility,
                gearingN, spreadN);
        Swap floorLegN = new Swap(fixedLeg, flooredLegN);
        floorLegN.setPricingEngine(engine);
        YoYInflationCap capN = new YoYInflationCap(floatLeg,
                List.of((floorstrike - spreadN) / gearingN));
        capN.setPricingEngine(vars.makeEngine(vars.volatility, whichPricer));
        npvVanilla = vanillaLegN.NPV();
        npvFlooredLeg = floorLegN.NPV();
        npvCap = capN.NPV();
        error = Math.abs(npvFlooredLeg - (npvVanilla - gearingN * npvCap));
        check(error <= tolerance,
                "\nYoY Capped Leg: gearing=" + gearingN + ", "
                        + "spread= " + spreadN * 100
                        + "%, strike=" + floorstrike * 100 + "%, "
                        + "effective strike= " + (floorstrike - spreadN) / gearingN * 100
                        + "%\n"
                        + "  Capped Floating Leg NPV: " + npvFlooredLeg + "\n"
                        + "  Floating Leg NPV - Cap NPV: "
                        + (npvVanilla - gearingN * npvCap) + "\n"
                        + "  Diff: " + error);
        // gearing = a and spread = b
        // COLLARED coupon - Decomposition of payoff
        // Payoff = Nom * Min(caprate,Max(a*rate+b,floorrate)) * accrualperiod
        // --> If a>0 (assuming positive effective strike):
        // Payoff = VanillaFloatingLeg - Collar(a*rate+b, floorrate, caprate)
        // --> If a<0 (assuming positive effective strike):
        // Payoff = VanillaFloatingLeg + Collar(|a|*rate+b, caprate, floorrate)
        //
        // Positive gearing
        List<CashFlow> collaredLegP = vars.makeYoYCapFlooredLeg(whichPricer,
                vars.startDate, vars.length, caps, floors, vars.volatility,
                gearingP, spreadP);
        Swap collarLegP1 = new Swap(fixedLeg, collaredLegP);
        collarLegP1.setPricingEngine(engine);
        YoYInflationCollar collarP = new YoYInflationCollar(floatLegP,
                List.of(capstrike), List.of(floorstrike));
        collarP.setPricingEngine(vars.makeEngine(vars.volatility, whichPricer));
        npvVanilla = vanillaLegP.NPV();
        npvCollaredLeg = collarLegP1.NPV();
        npvCollar = collarP.NPV();
        error = Math.abs(npvCollaredLeg - (npvVanilla - npvCollar));
        check(error <= tolerance,
                "\nYoY Collared Leg: gearing=" + gearingP + ", "
                        + "spread= " + spreadP * 100 + "%, strike="
                        + floorstrike * 100 + "% and " + capstrike * 100
                        + "%, "
                        + "effective strike=" + (floorstrike - spreadP) / gearingP * 100
                        + "% and " + (capstrike - spreadP) / gearingP * 100
                        + "%\n"
                        + "  Collared Floating Leg NPV: " + npvCollaredLeg
                        + "\n"
                        + "  Floating Leg NPV - Collar NPV: "
                        + (npvVanilla - npvCollar) + "\n"
                        + "  Diff: " + error);
        // Negative gearing
        List<CashFlow> collaredLegN = vars.makeYoYCapFlooredLeg(whichPricer,
                vars.startDate, vars.length, caps, floors, vars.volatility,
                gearingN, spreadN);
        Swap collarLegN1 = new Swap(fixedLeg, collaredLegN);
        collarLegN1.setPricingEngine(engine);
        YoYInflationCollar collarN = new YoYInflationCollar(floatLeg,
                List.of((floorstrike - spreadN) / gearingN),
                List.of((capstrike - spreadN) / gearingN));
        collarN.setPricingEngine(vars.makeEngine(vars.volatility, whichPricer));
        npvVanilla = vanillaLegN.NPV();
        npvCollaredLeg = collarLegN1.NPV();
        npvCollar = collarN.NPV();
        error = Math.abs(npvCollaredLeg - (npvVanilla - gearingN * npvCollar));
        check(error <= tolerance,
                "\nYoY Collared Leg: gearing=" + gearingN + ", "
                        + "spread= " + spreadN * 100 + "%, strike="
                        + floorstrike * 100 + "% and " + capstrike * 100
                        + "%, "
                        + "effective strike=" + (floorstrike - spreadN) / gearingN * 100
                        + "% and " + (capstrike - spreadN) / gearingN * 100
                        + "%\n"
                        + "  Collared Floating Leg NPV: " + npvCollaredLeg
                        + "\n"
                        + "  Floating Leg NPV - Collar NPV: "
                        + (npvVanilla - gearingN * npvCollar) + "\n"
                        + "  Diff: " + error);
    }

    @Test
    public void testInstrumentEquality() {
        System.out.println("Testing inflation capped/floored coupon against"
                + " inflation capfloor instrument...");

        CommonVars vars = new CommonVars();

        int[] lengths = {1, 2, 3, 5, 7, 10, 15, 20};
        // vol is low ...
        double[] strikes = {0.01, 0.025, 0.029, 0.03, 0.031, 0.035, 0.07};
        // yoy inflation vol is generally very low
        double[] vols = {0.001, 0.005, 0.010, 0.015, 0.020};

        // this is model independent
        // capped coupon = fwd - cap, and fwd = swap(0)
        // floored coupon = fwd + floor
        for (int whichPricer = 0; whichPricer < 3; whichPricer++) {
            for (int length : lengths) {
                for (double strike : strikes) {
                    for (double vol : vols) {

                        List<CashFlow> leg = vars.makeYoYLeg(
                                vars.evaluationDate, length);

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
                                        0.0, // strikes[j],
                                        vars.dc,
                                        yoySchedule,
                                        vars.iir,
                                        vars.observationLag,
                                        CPI.InterpolationType.Flat,
                                        0.0,        // spread on index
                                        vars.dc,
                                        new UnitedKingdom(),
                                        BusinessDayConvention.MODIFIED_FOLLOWING);

                        swap.setPricingEngine(
                                new DiscountingMultiLegSwapEngine(
                                        vars.nominalTS));

                        List<CashFlow> leg2 = vars.makeYoYCapFlooredLeg(
                                whichPricer, from, length,
                                new ArrayList<>(Collections.nCopies(length, strike)), // cap
                                new ArrayList<>(),                                  // floor
                                vol, 1.0, 0.0); // gearing, spread

                        List<CashFlow> leg3 = vars.makeYoYCapFlooredLeg(
                                whichPricer, from, length,
                                new ArrayList<>(),                                  // cap
                                new ArrayList<>(Collections.nCopies(length, strike)), // floor
                                vol, 1.0, 0.0); // gearing, spread

                        // N.B. nominals are 10e6
                        YieldTermStructure nominalCurve =
                                vars.nominalTS.currentLink();
                        double capped = CashFlows.npv(leg2, nominalCurve, false,
                                nominalCurve.referenceDate(),
                                nominalCurve.referenceDate());
                        if (Math.abs(capped - (swap.NPV() - cap.NPV())) > 1.0e-6) {
                            fail("capped coupon != swap(0) - cap:\n"
                                    + "    length:      " + length + " years\n"
                                    + "    volatility:  " + vol + "\n"
                                    + "    strike:      " + strike + "\n"
                                    + "    cap value:   " + cap.NPV() + "\n"
                                    + "    swap value:  " + swap.NPV() + "\n"
                                    + "   capped coupon " + capped);
                        }

                        // N.B. nominals are 10e6
                        double floored = CashFlows.npv(leg3, nominalCurve,
                                false, nominalCurve.referenceDate(),
                                nominalCurve.referenceDate());
                        if (Math.abs(floored - (swap.NPV() + floor.NPV())) > 1.0e-6) {
                            fail("floored coupon != swap(0) + floor :\n"
                                    + "    length:      " + length + " years\n"
                                    + "    volatility:  " + vol + "\n"
                                    + "    strike:      " + strike + "\n"
                                    + "    floor value: " + floor.NPV() + "\n"
                                    + "    swap value:  " + swap.NPV() + "\n"
                                    + "  floored coupon " + floored);
                        }
                    }
                }
            }
        }
    }
}
