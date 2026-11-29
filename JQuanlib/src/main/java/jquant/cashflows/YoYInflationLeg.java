package jquant.cashflows;

import jquant.CashFlow;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.math.CommonUtil.effectiveFixedRate;
import static jquant.math.CommonUtil.get;
import static jquant.math.CommonUtil.noOption;

/**
 * Helper class building a sequence of year-on-year inflation coupons.
 *
 * <p>Port of {@code yoyInflationLeg} from
 * {@code ql/cashflows/yoyinflationcoupon.hpp/.cpp}.  Capped/floored coupons
 * are added by the inflation cap/floor batch; plain swaplets are supported
 * here.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/yoyinflationcoupon.hpp
 */
public class YoYInflationLeg {
    private final Schedule schedule_;
    private final YoYInflationIndex index_;
    private final Period observationLag_;
    private final CPI.InterpolationType interpolation_;
    private List<Double> notionals_ = new ArrayList<>();
    private DayCounter paymentDayCounter_ = new DayCounter();
    private BusinessDayConvention paymentAdjustment_ = BusinessDayConvention.MODIFIED_FOLLOWING;
    private final Calendar paymentCalendar_;
    private List<Integer> fixingDays_ = new ArrayList<>();
    private List<Double> gearings_ = new ArrayList<>();
    private List<Double> spreads_ = new ArrayList<>();
    private List<Double> caps_ = new ArrayList<>();
    private List<Double> floors_ = new ArrayList<>();

    public YoYInflationLeg(Schedule schedule,
                           Calendar paymentCalendar,
                           YoYInflationIndex index,
                           Period observationLag,
                           CPI.InterpolationType interpolation) {
        this.schedule_ = schedule;
        this.paymentCalendar_ = paymentCalendar;
        this.index_ = index;
        this.observationLag_ = observationLag;
        this.interpolation_ = interpolation;
    }

    public YoYInflationLeg withNotionals(double notional) {
        notionals_ = new ArrayList<>(List.of(notional));
        return this;
    }

    public YoYInflationLeg withNotionals(List<Double> notionals) {
        notionals_ = notionals;
        return this;
    }

    public YoYInflationLeg withPaymentDayCounter(DayCounter dayCounter) {
        paymentDayCounter_ = dayCounter;
        return this;
    }

    public YoYInflationLeg withPaymentAdjustment(BusinessDayConvention convention) {
        paymentAdjustment_ = convention;
        return this;
    }

    public YoYInflationLeg withFixingDays(int fixingDays) {
        fixingDays_ = new ArrayList<>(List.of(fixingDays));
        return this;
    }

    public YoYInflationLeg withFixingDays(List<Integer> fixingDays) {
        fixingDays_ = fixingDays;
        return this;
    }

    public YoYInflationLeg withGearings(double gearing) {
        gearings_ = new ArrayList<>(List.of(gearing));
        return this;
    }

    public YoYInflationLeg withGearings(List<Double> gearings) {
        gearings_ = gearings;
        return this;
    }

    public YoYInflationLeg withSpreads(double spread) {
        spreads_ = new ArrayList<>(List.of(spread));
        return this;
    }

    public YoYInflationLeg withSpreads(List<Double> spreads) {
        spreads_ = spreads;
        return this;
    }

    public YoYInflationLeg withCaps(double cap) {
        caps_ = new ArrayList<>(List.of(cap));
        return this;
    }

    public YoYInflationLeg withCaps(List<Double> caps) {
        caps_ = caps;
        return this;
    }

    public YoYInflationLeg withFloors(double floor) {
        floors_ = new ArrayList<>(List.of(floor));
        return this;
    }

    public YoYInflationLeg withFloors(List<Double> floors) {
        floors_ = floors;
        return this;
    }

    public List<CashFlow> toLeg() {
        int n = schedule_.size() - 1;
        QL_REQUIRE(!paymentDayCounter_.empty(), "no payment daycounter given");
        QL_REQUIRE(!notionals_.isEmpty(), "no notional given");
        QL_REQUIRE(notionals_.size() <= n,
                "too many nominals (" + notionals_.size()
                        + "), only " + n + " required");
        QL_REQUIRE(gearings_.size() <= n,
                "too many gearings (" + gearings_.size()
                        + "), only " + n + " required");
        QL_REQUIRE(spreads_.size() <= n,
                "too many spreads (" + spreads_.size()
                        + "), only " + n + " required");
        QL_REQUIRE(caps_.size() <= n,
                "too many caps (" + caps_.size()
                        + "), only " + n + " required");
        QL_REQUIRE(floors_.size() <= n,
                "too many floors (" + floors_.size()
                        + "), only " + n + " required");

        List<CashFlow> leg = new ArrayList<>(n);

        for (int i = 0; i < n; ++i) {
            Date refStart = schedule_.date(i);
            Date start = schedule_.date(i);
            Date refEnd = schedule_.date(i + 1);
            Date end = schedule_.date(i + 1);
            Date paymentDate = paymentCalendar_.adjust(end, paymentAdjustment_);
            if (i == 0 && schedule_.hasIsRegular() && !schedule_.isRegular(i + 1)) {
                BusinessDayConvention bdc = schedule_.businessDayConvention();
                refStart = schedule_.calendar().adjust(
                        end.substract(schedule_.tenor()), bdc);
            }
            if (i == n - 1 && schedule_.hasIsRegular() && !schedule_.isRegular(i + 1)) {
                BusinessDayConvention bdc = schedule_.businessDayConvention();
                refEnd = schedule_.calendar().adjust(
                        start.add(schedule_.tenor()), bdc);
            }
            if (get(gearings_, i, 1.0) == 0.0) { // fixed coupon
                leg.add(new FixedRateCoupon(paymentDate,
                        get(notionals_, i, 1.0),
                        effectiveFixedRate(spreads_, caps_, floors_, i),
                        paymentDayCounter_,
                        start, end, refStart, refEnd));
            } else if (noOption(caps_, floors_, i)) { // just swaplet
                leg.add(new YoYInflationCoupon(paymentDate,
                        get(notionals_, i, 1.0),
                        start, end,
                        get(fixingDays_, i, 0),
                        index_,
                        observationLag_,
                        interpolation_,
                        paymentDayCounter_,
                        get(gearings_, i, 1.0),
                        get(spreads_, i, 0.0),
                        refStart, refEnd));
            } else { // cap/floorlet
                leg.add(new CappedFlooredYoYInflationCoupon(paymentDate,
                        get(notionals_, i, 1.0),
                        start, end,
                        get(fixingDays_, i, 0),
                        index_,
                        observationLag_,
                        interpolation_,
                        paymentDayCounter_,
                        get(gearings_, i, 1.0),
                        get(spreads_, i, 0.0),
                        get(caps_, i, Double.NaN),
                        get(floors_, i, Double.NaN),
                        refStart, refEnd));
            }
        }

        // Without caps or floors set the swaplet pricer; a more specific
        // pricer must be set in client code otherwise.
        if (caps_.isEmpty() && floors_.isEmpty())
            setCouponPricer(leg, new YoYInflationCouponPricer());

        return leg;
    }

    public static void setCouponPricer(List<CashFlow> leg,
                                       InflationCouponPricer pricer) {
        for (CashFlow cashflow : leg) {
            if (cashflow instanceof InflationCoupon coupon)
                coupon.setPricer(pricer);
        }
    }
}
