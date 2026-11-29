package jquant.experimental.inflation;

import jquant.CashFlow;
import jquant.Handle;
import jquant.Quote;
import jquant.cashflows.YoYInflationCoupon;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.instruments.MakeYoYInflationCapFloor;
import jquant.instruments.YoYInflationCapFloor;
import jquant.pricingengines.inflation.YoYInflationCapFloorEngine;
import jquant.termstructures.volatility.inflation.YoYOptionletVolatilitySurface;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Year-on-year inflation-volatility bootstrap helper.
 *
 * <p>Port of {@code YoYOptionletHelper} from
 * {@code ql/experimental/inflation/yoyoptionlethelpers.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/inflation/yoyoptionlethelpers.hpp
 */
public class YoYOptionletHelper {

    private final Handle<Quote> quote_;
    private final double notional_; // get the price level right (e.g., bps = 10,000)
    private final YoYInflationCapFloor.Type capFloorType_;
    private final Period lag_;
    private final int fixingDays_;
    private final YoYInflationIndex index_;
    private final double strike_;
    private final int n_; // how many payments
    private final DayCounter yoyDayCounter_;
    private final Calendar calendar_;
    private final YoYInflationCapFloorEngine pricer_;
    // what you make
    private final YoYInflationCapFloor yoyCapFloor_;
    private Date earliestDate_;
    private Date latestDate_;
    private YoYOptionletVolatilitySurface termStructure_;

    public YoYOptionletHelper(Handle<Quote> price,
                              double notional,
                              YoYInflationCapFloor.Type capFloorType,
                              Period lag,
                              DayCounter yoyDayCounter,
                              Calendar paymentCalendar,
                              int fixingDays,
                              YoYInflationIndex index,
                              CPI.InterpolationType interpolation,
                              double strike,
                              int n,
                              YoYInflationCapFloorEngine pricer) {
        quote_ = price;
        notional_ = notional;
        capFloorType_ = capFloorType;
        lag_ = lag;
        fixingDays_ = fixingDays;
        index_ = index;
        strike_ = strike;
        n_ = n;
        yoyDayCounter_ = yoyDayCounter;
        calendar_ = paymentCalendar;
        pricer_ = pricer;

        // build the instrument to reprice (only need do this once)
        yoyCapFloor_ = new MakeYoYInflationCapFloor(capFloorType_, index_,
                n_, calendar_, lag_, interpolation)
                .withNominal(notional)
                .withFixingDays(fixingDays_)
                .withPaymentDayCounter(yoyDayCounter_)
                .withStrike(strike_)
                .makeYoYInflationCapFloor();

        // dates already build in lag of index/instrument
        // these are the dates of the values of the index
        // that fix the capfloor
        earliestDate_ = couponAt(0).fixingDate();
        latestDate_ = couponAt(yoyCapFloor_.yoyLeg().size() - 1).fixingDate();

        // each reprice is resetting the inflation surf in the
        // pricer... so set the pricer
        yoyCapFloor_.setPricingEngine(pricer_);
        // haven't yet set the vol (term structure = surface)
    }

    private YoYInflationCoupon couponAt(int i) {
        CashFlow cashFlow = yoyCapFloor_.yoyLeg().get(i);
        QL_REQUIRE(cashFlow instanceof YoYInflationCoupon,
                "non-YoYInflationCoupon given");
        return (YoYInflationCoupon) cashFlow;
    }

    public Handle<Quote> quote() {
        return quote_;
    }

    public double impliedQuote() {
        yoyCapFloor_.update();
        return yoyCapFloor_.NPV();
    }

    public double quoteError() {
        QL_REQUIRE(quote_.currentLink().isValid(), "invalid quote");
        return quote_.currentLink().value() - impliedQuote();
    }

    public Date earliestDate() {
        return earliestDate_;
    }

    public Date latestRelevantDate() {
        return latestDate_;
    }

    public Date pillarDate() {
        return latestDate_;
    }

    public Date latestDate() {
        return latestDate_;
    }

    public void setTermStructure(YoYOptionletVolatilitySurface v) {
        QL_REQUIRE(v != null, "null term structure given");
        termStructure_ = v;
        // create a handle to the new vol surface; it does NOT own its
        // inflation term structure
        boolean own = false;
        Handle<YoYOptionletVolatilitySurface> volSurf =
                new Handle<>(v, own);
        // in this case all we need to do is reset the vol in the pricer;
        // we must do it because the surface is a different one each time,
        // i.e. the pointer (handle) changes, not just what it points to
        pricer_.setVolatility(volSurf);
    }

    public YoYOptionletVolatilitySurface termStructure() {
        return termStructure_;
    }
}
