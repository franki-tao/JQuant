package jquant.instruments;

import jquant.CashFlow;
import jquant.Handle;
import jquant.PricingEngine;
import jquant.Settings;
import jquant.cashflows.CashFlows;
import jquant.cashflows.YoYInflationLeg;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import jquant.time.daycounters.Thirty360;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Helper class to instantiate standard year-on-year inflation caps/floors.
 *
 * <p>Port of {@code MakeYoYInflationCapFloor} from
 * {@code ql/instruments/makeyoyinflationcapfloor.hpp/.cpp}.  The official
 * conversion operators are exposed as {@link #makeYoYInflationCapFloor()}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/makeyoyinflationcapfloor.hpp
 */
public class MakeYoYInflationCapFloor {
    private final YoYInflationCapFloor.Type capFloorType_;
    private final int length_;
    private final Calendar calendar_;
    private final YoYInflationIndex index_;
    private final Period observationLag_;
    private final CPI.InterpolationType interpolation_;
    private double strike_ = Double.NaN;
    private boolean firstCapletExcluded_ = false;
    private boolean asOptionlet_ = false;
    private Date effectiveDate_ = new Date();
    private Period forwardStart_ = new Period(0, TimeUnit.DAYS);
    private DayCounter dayCounter_ = new Thirty360(Thirty360.Convention.BondBasis);
    private BusinessDayConvention roll_ = BusinessDayConvention.MODIFIED_FOLLOWING;
    private int fixingDays_ = 0;
    private double nominal_ = 1000000.0;
    private Handle<YieldTermStructure> nominalTermStructure_;
    private PricingEngine engine_;

    public MakeYoYInflationCapFloor(YoYInflationCapFloor.Type capFloorType,
                                    YoYInflationIndex index,
                                    int length,
                                    Calendar cal,
                                    Period observationLag,
                                    CPI.InterpolationType interpolation) {
        capFloorType_ = capFloorType;
        length_ = length;
        calendar_ = cal;
        index_ = index;
        observationLag_ = observationLag;
        interpolation_ = interpolation;
    }

    /** Builds the cap/floor, as the official conversion operator. */
    public YoYInflationCapFloor makeYoYInflationCapFloor() {
        Date startDate;
        if (!TimeUtils.equals(effectiveDate_, new Date())) {
            startDate = effectiveDate_;
        } else {
            Date referenceDate = Settings.instance.evaluationDate().Date();
            Date spotDate = calendar_.advance(referenceDate, fixingDays_,
                    TimeUnit.DAYS);
            startDate = spotDate.add(forwardStart_);
        }

        Date endDate = calendar_.advance(startDate,
                new Period(length_, TimeUnit.YEARS),
                BusinessDayConvention.UNADJUSTED);
        Schedule schedule = new Schedule(startDate, endDate,
                new Period(1, TimeUnit.YEARS), calendar_,
                BusinessDayConvention.UNADJUSTED,
                BusinessDayConvention.UNADJUSTED,
                DateGenerationRule.FORWARD, false,
                new Date(), new Date());
        List<CashFlow> leg = new YoYInflationLeg(schedule, calendar_, index_,
                observationLag_, interpolation_)
                .withPaymentAdjustment(roll_)
                .withPaymentDayCounter(dayCounter_)
                .withNotionals(nominal_)
                .toLeg();

        if (firstCapletExcluded_ && !leg.isEmpty())
            leg.remove(0);

        // only leaves the last coupon
        if (asOptionlet_ && leg.size() > 1)
            leg = new ArrayList<>(leg.subList(leg.size() - 1, leg.size()));

        List<Double> strikeVector = new ArrayList<>(1);
        strikeVector.add(strike_);
        if (Double.isNaN(strike_)) {
            // ATM on the forecasting curve
            strikeVector.set(0, CashFlows.atmRate(leg,
                    nominalTermStructure_.currentLink(),
                    false, nominalTermStructure_.currentLink().referenceDate()));
        }

        YoYInflationCapFloor capFloor = new YoYInflationCapFloor(capFloorType_,
                leg, strikeVector);
        capFloor.setPricingEngine(engine_);
        return capFloor;
    }

    public MakeYoYInflationCapFloor withNominal(double n) {
        nominal_ = n;
        return this;
    }

    public MakeYoYInflationCapFloor withEffectiveDate(Date effectiveDate) {
        effectiveDate_ = effectiveDate;
        return this;
    }

    public MakeYoYInflationCapFloor withFirstCapletExcluded() {
        firstCapletExcluded_ = true;
        return this;
    }

    public MakeYoYInflationCapFloor withPaymentDayCounter(DayCounter dc) {
        dayCounter_ = dc;
        return this;
    }

    public MakeYoYInflationCapFloor withPaymentAdjustment(
            BusinessDayConvention bdc) {
        roll_ = bdc;
        return this;
    }

    public MakeYoYInflationCapFloor withFixingDays(int fixingDays) {
        fixingDays_ = fixingDays;
        return this;
    }

    public MakeYoYInflationCapFloor withPricingEngine(PricingEngine engine) {
        engine_ = engine;
        return this;
    }

    /** Only get the last coupon. */
    public MakeYoYInflationCapFloor asOptionlet(boolean b) {
        asOptionlet_ = b;
        return this;
    }

    public MakeYoYInflationCapFloor withStrike(double strike) {
        QL_REQUIRE(nominalTermStructure_ == null || nominalTermStructure_.empty(),
                "ATM strike already given");
        strike_ = strike;
        return this;
    }

    public MakeYoYInflationCapFloor withAtmStrike(
            Handle<YieldTermStructure> nominalTermStructure) {
        QL_REQUIRE(Double.isNaN(strike_), "explicit strike already given");
        nominalTermStructure_ = nominalTermStructure;
        return this;
    }

    public MakeYoYInflationCapFloor withForwardStart(Period forwardStart) {
        forwardStart_ = forwardStart;
        return this;
    }
}
