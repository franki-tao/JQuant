package instruments;

import jquant.Handle;
import jquant.Position;
import jquant.PricingEngine;
import jquant.RelinkableHandle;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.instruments.Bond;
import jquant.instruments.BondForward;
import jquant.instruments.FixedRateBond;
import jquant.pricingengines.DiscountingBondEngine;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.FlatForward;
import jquant.time.BusinessDayConvention;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.calendars.Target;
import jquant.time.daycounters.Actual365Fixed;
import jquant.time.daycounters.ActualActual;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Official BOOST ports of {@code test-suite/bondforward.cpp}:
 * <ul>
 *   <li>{@link #testFuturesPriceReplication()};</li>
 *   <li>{@link #testCleanForwardPriceReplication()};</li>
 *   <li>{@link #testThatForwardValueIsEqualToSpotValueIfNoIncome()}.</li>
 * </ul>
 *
 * <p>Official dates, messages and the absolute {@code 1.0e-2} tolerances are
 * transcribed unchanged.
 */
public class BondForwardTest {

    private SavedSettings savedSettings;

    @BeforeEach
    void saveSettings() {
        savedSettings = new SavedSettings();
    }

    @AfterEach
    void restoreSettings() {
        savedSettings.restore();
    }

    /** Official {@code CommonVars}. */
    private static class CommonVars {
        final Date today;
        final RelinkableHandle<YieldTermStructure> curveHandle;

        CommonVars() {
            today = new Date(7, Month.MARCH, 2022);
            Settings.instance.evaluationDate().equal(today);

            curveHandle = new RelinkableHandle<>();
            // Official flatRate defaults to Continuous compounding.
            curveHandle.linkTo(new FlatForward(today, 0.0004977,
                    new Actual365Fixed()), true);
        }
    }

    private static Bond buildBond(final Date issue, final Date maturity,
                                  double cpn) {
        Schedule sch = new Schedule(issue, maturity,
                new Period(1, TimeUnit.YEARS), new Target(),
                BusinessDayConvention.FOLLOWING,
                BusinessDayConvention.FOLLOWING, DateGenerationRule.BACKWARD,
                false, new Date(), new Date());

        // Official five-argument FixedRateBond uses Following and redemption
        // 100.0 as defaults; the Java shortest constructor takes them
        // explicitly.
        return new FixedRateBond(2, 1.e5, sch, new double[]{cpn},
                new ActualActual(ActualActual.Convention.ISDA),
                BusinessDayConvention.FOLLOWING, 100.0);
    }

    private static BondForward buildBondForward(final Bond underlying,
                                                final Handle<YieldTermStructure> handle,
                                                final Date delivery,
                                                Position type) {
        Date valueDt = handle.currentLink().referenceDate();
        return new BondForward(valueDt, delivery, type, 0.0, 2,
                new ActualActual(ActualActual.Convention.ISDA), new Target(),
                BusinessDayConvention.FOLLOWING, underlying, handle, handle);
    }

    /** C++ {@code std::setprecision(5)} formatting used in official messages. */
    private static String p5(double value) {
        return String.format("%.5g", value);
    }

    @Test
    public void testFuturesPriceReplication() {
        System.out.println("Testing futures price replication...");

        CommonVars vars = new CommonVars();

        double tolerance = 1.0e-2;

        Date issue = new Date(15, Month.AUGUST, 2015);
        Date maturity = new Date(15, Month.AUGUST, 2046);
        double cpn = 0.025;

        Bond bnd = buildBond(issue, maturity, cpn);
        PricingEngine pricer = new DiscountingBondEngine(vars.curveHandle);
        bnd.setPricingEngine(pricer);

        Date delivery = new Date(10, Month.MARCH, 2022);
        double conversionFactor = 0.76871;
        BondForward bndFwd = buildBondForward(bnd, vars.curveHandle, delivery,
                Position.Long);

        double futuresPrice = bndFwd.cleanForwardPrice() / conversionFactor;
        double expectedFuturesPrice = 207.47;

        assertTrue(Math.abs(futuresPrice - expectedFuturesPrice) <= tolerance,
                "unable to replicate bond futures price\n"
                        + "    calculated:    " + p5(futuresPrice) + "\n"
                        + "    expected:    " + p5(expectedFuturesPrice) + "\n");
    }

    @Test
    public void testCleanForwardPriceReplication() {
        System.out.println("Testing clean forward price replication...");

        CommonVars vars = new CommonVars();

        double tolerance = 1.0e-2;

        Date issue = new Date(15, Month.AUGUST, 2015);
        Date maturity = new Date(15, Month.AUGUST, 2046);
        double cpn = 0.025;

        Bond bnd = buildBond(issue, maturity, cpn);
        PricingEngine pricer = new DiscountingBondEngine(vars.curveHandle);
        bnd.setPricingEngine(pricer);

        Date delivery = new Date(10, Month.MARCH, 2022);
        BondForward bndFwd = buildBondForward(bnd, vars.curveHandle, delivery,
                Position.Long);

        double fwdCleanPrice = bndFwd.cleanForwardPrice();
        double expectedFwdCleanPrice =
                bndFwd.forwardValue() - bnd.accruedAmount(delivery);

        assertTrue(Math.abs(fwdCleanPrice - expectedFwdCleanPrice) <= tolerance,
                "unable to replicate clean forward price\n"
                        + "    calculated:    " + p5(fwdCleanPrice) + "\n"
                        + "    expected:    " + p5(expectedFwdCleanPrice)
                        + "\n");
    }

    @Test
    public void testThatForwardValueIsEqualToSpotValueIfNoIncome() {
        System.out.println(
                "Testing that forward value is equal to spot value if no income...");

        CommonVars vars = new CommonVars();

        double tolerance = 1.0e-2;

        Date issue = new Date(15, Month.AUGUST, 2015);
        Date maturity = new Date(15, Month.AUGUST, 2046);
        double cpn = 0.025;

        Bond bnd = buildBond(issue, maturity, cpn);
        PricingEngine pricer = new DiscountingBondEngine(vars.curveHandle);
        bnd.setPricingEngine(pricer);

        Date delivery = new Date(10, Month.MARCH, 2022);
        BondForward bndFwd = buildBondForward(bnd, vars.curveHandle, delivery,
                Position.Long);

        double bndFwdValue = bndFwd.forwardValue();
        double underlyingDirtyPrice = bnd.dirtyPrice();

        assertTrue(Math.abs(bndFwdValue - underlyingDirtyPrice) <= tolerance,
                "unable to match the dirty price \n"
                        + "    bond forward:    " + p5(bndFwdValue) + "\n"
                        + "    underlying bond:    " + p5(underlyingDirtyPrice)
                        + "\n");
    }
}
