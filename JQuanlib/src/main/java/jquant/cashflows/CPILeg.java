package jquant.cashflows;

import jquant.CashFlow;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.ZeroInflationIndex;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUtils;
import jquant.time.daycounters.Thirty360;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.math.CommonUtil.effectiveFixedRate;
import static jquant.math.CommonUtil.get;
import static jquant.math.CommonUtil.noOption;

/**
 * Helper class building a sequence of CPI coupons.
 *
 * <p>Port of {@code CPILeg} from
 * {@code ql/cashflows/cpicoupon.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/cpicoupon.hpp
 */
public class CPILeg {

    private final Schedule schedule_;
    private final ZeroInflationIndex index_;
    private final double baseCPI_;
    private final Period observationLag_;
    private List<Double> notionals_ = new ArrayList<>();
    private List<Double> fixedRates_ = new ArrayList<>();
    private DayCounter paymentDayCounter_;
    private BusinessDayConvention paymentAdjustment_ =
            BusinessDayConvention.MODIFIED_FOLLOWING;
    private Calendar paymentCalendar_;
    private CPI.InterpolationType observationInterpolation_ =
            CPI.InterpolationType.Flat;
    private boolean subtractInflationNominal_ = true;
    private List<Double> caps_ = new ArrayList<>();
    private List<Double> floors_ = new ArrayList<>();
    private Period exCouponPeriod_ = new Period();
    private Calendar exCouponCalendar_;
    private BusinessDayConvention exCouponAdjustment_ =
            BusinessDayConvention.FOLLOWING;
    private boolean exCouponEndOfMonth_ = false;
    private Date baseDate_ = new Date();

    public CPILeg(Schedule schedule,
                  ZeroInflationIndex index,
                  double baseCPI,
                  Period observationLag) {
        this.schedule_ = schedule;
        this.index_ = index;
        this.baseCPI_ = baseCPI;
        this.observationLag_ = observationLag;
        this.paymentDayCounter_ =
                new Thirty360(Thirty360.Convention.BondBasis);
        this.paymentCalendar_ = schedule.calendar();
    }

    public CPILeg withObservationInterpolation(CPI.InterpolationType interp) {
        observationInterpolation_ = interp;
        return this;
    }

    public CPILeg withFixedRates(double fixedRate) {
        fixedRates_ = new ArrayList<>(List.of(fixedRate));
        return this;
    }

    public CPILeg withFixedRates(List<Double> fixedRates) {
        fixedRates_ = fixedRates;
        return this;
    }

    public CPILeg withNotionals(double notional) {
        notionals_ = new ArrayList<>(List.of(notional));
        return this;
    }

    public CPILeg withNotionals(List<Double> notionals) {
        notionals_ = notionals;
        return this;
    }

    public CPILeg withSubtractInflationNominal(boolean growthOnly) {
        subtractInflationNominal_ = growthOnly;
        return this;
    }

    public CPILeg withPaymentDayCounter(DayCounter dayCounter) {
        paymentDayCounter_ = dayCounter;
        return this;
    }

    public CPILeg withPaymentAdjustment(BusinessDayConvention convention) {
        paymentAdjustment_ = convention;
        return this;
    }

    public CPILeg withPaymentCalendar(Calendar cal) {
        paymentCalendar_ = cal;
        return this;
    }

    public CPILeg withCaps(double cap) {
        caps_ = new ArrayList<>(List.of(cap));
        return this;
    }

    public CPILeg withCaps(List<Double> caps) {
        caps_ = caps;
        return this;
    }

    public CPILeg withFloors(double floor) {
        floors_ = new ArrayList<>(List.of(floor));
        return this;
    }

    public CPILeg withFloors(List<Double> floors) {
        floors_ = floors;
        return this;
    }

    public CPILeg withExCouponPeriod(Period period,
                                     Calendar cal,
                                     BusinessDayConvention convention,
                                     boolean endOfMonth) {
        exCouponPeriod_ = period;
        exCouponCalendar_ = cal;
        exCouponAdjustment_ = convention;
        exCouponEndOfMonth_ = endOfMonth;
        return this;
    }

    public CPILeg withBaseDate(Date baseDate) {
        baseDate_ = baseDate == null ? new Date() : baseDate.copy();
        return this;
    }

    public List<CashFlow> toLeg() {
        QL_REQUIRE(!notionals_.isEmpty(), "no notional given");
        int n = schedule_.size() - 1;
        List<CashFlow> leg = new ArrayList<>(n + 1);

        Date baseDate = baseDate_;
        // BaseDate and baseCPI are not given: use the first date as start
        // and the base fixing at startDate - observationLag.
        if (n > 0) {
            QL_REQUIRE(!fixedRates_.isEmpty(), "no fixedRates given");

            if (isEmpty(baseDate_) && Double.isNaN(baseCPI_))
                baseDate = schedule_.date(0).substract(observationLag_);

            for (int i = 0; i < n; ++i) {
                Date refStart, start, refEnd, end;
                refStart = start = schedule_.date(i).copy();
                refEnd = end = schedule_.date(i + 1).copy();
                Date paymentDate = paymentCalendar_.adjust(end,
                        paymentAdjustment_);

                Date exCouponDate = new Date();
                if (exCouponPeriod_.length() != 0) {
                    exCouponDate = exCouponCalendar_.advance(paymentDate,
                            jquant.time.TimeUtils.negetive(exCouponPeriod_),
                            exCouponAdjustment_, exCouponEndOfMonth_);
                }

                if (i == 0 && schedule_.hasIsRegular()
                        && !schedule_.isRegular(i + 1)) {
                    BusinessDayConvention bdc =
                            schedule_.businessDayConvention();
                    refStart = schedule_.calendar().adjust(
                            end.substract(schedule_.tenor()), bdc);
                }
                if (i == n - 1 && schedule_.hasIsRegular()
                        && !schedule_.isRegular(i + 1)) {
                    BusinessDayConvention bdc =
                            schedule_.businessDayConvention();
                    refEnd = schedule_.calendar().adjust(
                            start.add(schedule_.tenor()), bdc);
                }
                if (get(fixedRates_, i, 1.0) == 0.0) { // fixed coupon
                    leg.add(new FixedRateCoupon(paymentDate,
                            get(notionals_, i, 0.0),
                            effectiveFixedRate(new ArrayList<>(), caps_,
                                    floors_, i),
                            paymentDayCounter_, start, end, refStart, refEnd,
                            exCouponDate));
                } else { // zero inflation coupon
                    if (noOption(caps_, floors_, i)) { // just swaplet
                        leg.add(new CPICoupon(
                                baseCPI_,    // all have the same base for ratio
                                baseDate, paymentDate,
                                get(notionals_, i, 0.0), start, end, index_,
                                observationLag_, observationInterpolation_,
                                paymentDayCounter_, get(fixedRates_, i, 0.0),
                                refStart, refEnd, exCouponDate));
                    } else {     // cap/floorlet
                        QL_FAIL("caps/floors on CPI coupons not implemented.");
                    }
                }
            }
        }

        // in CPI legs there is always a notional flow of some sort
        Date paymentDate = paymentCalendar_.adjust(schedule_.date(n),
                paymentAdjustment_);
        leg.add(new CPICashFlow(get(notionals_, n, 0.0), index_, baseDate,
                baseCPI_, schedule_.date(n), observationLag_,
                observationInterpolation_, paymentDate,
                subtractInflationNominal_));

        // no caps and floors here, so this is enough
        setCouponPricer(leg, new CPICouponPricer());

        return leg;
    }

    private static boolean isEmpty(Date d) {
        return d == null || d.serialNumber() == 0;
    }

    public static void setCouponPricer(List<CashFlow> leg,
                                       InflationCouponPricer pricer) {
        for (CashFlow cashflow : leg) {
            if (cashflow instanceof InflationCoupon coupon)
                coupon.setPricer(pricer);
        }
    }
}
