package jquant.instruments;

import jquant.CashFlow;
import jquant.PricingEngine;
import jquant.Settings;
import jquant.cashflows.FixedRateLeg;
import jquant.cashflows.YoYInflationLeg;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.Schedule;

import java.util.List;
import java.util.Optional;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Year-on-year inflation-indexed swap.
 *
 * <p>Fixed leg against a leg of year-on-year inflation coupons.  The passed
 * type (Payer or Receiver) refers to the inflation leg.
 *
 * <p>Port of {@code YearOnYearInflationSwap} from
 * {@code ql/instruments/yearonyearinflationswap.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/yearonyearinflationswap.hpp
 */
public class YearOnYearInflationSwap extends Swap {
    private final Type type_;
    private final double nominal_;
    private final Schedule fixedSchedule_;
    private final double fixedRate_;
    private final DayCounter fixedDayCount_;
    private final Schedule yoySchedule_;
    private final YoYInflationIndex yoyIndex_;
    private final Period observationLag_;
    private final CPI.InterpolationType interpolation_;
    private final double spread_;
    private final DayCounter yoyDayCount_;
    private final Calendar paymentCalendar_;
    private final BusinessDayConvention paymentConvention_;
    private double fairRate_ = Double.NaN;
    private double fairSpread_ = Double.NaN;

    public YearOnYearInflationSwap(Type type,
                                   double nominal,
                                   Schedule fixedSchedule,
                                   double fixedRate,
                                   DayCounter fixedDayCount,
                                   Schedule yoySchedule,
                                   YoYInflationIndex yoyIndex,
                                   Period observationLag,
                                   CPI.InterpolationType interpolation,
                                   double spread,
                                   DayCounter yoyDayCount,
                                   Calendar paymentCalendar,
                                   BusinessDayConvention paymentConvention) {
        super(2);
        this.type_ = type;
        this.nominal_ = nominal;
        this.fixedSchedule_ = fixedSchedule;
        this.fixedRate_ = fixedRate;
        this.fixedDayCount_ = fixedDayCount;
        this.yoySchedule_ = yoySchedule;
        this.yoyIndex_ = yoyIndex;
        this.observationLag_ = observationLag;
        this.interpolation_ = interpolation;
        this.spread_ = spread;
        this.yoyDayCount_ = yoyDayCount;
        this.paymentCalendar_ = paymentCalendar;
        this.paymentConvention_ = paymentConvention;

        // N.B. fixed leg gets its calendar from the schedule!
        List<CashFlow> fixedLeg = new FixedRateLeg(fixedSchedule_)
                .withNotionals(nominal_)
                .withCouponRates(fixedRate_, fixedDayCount_) // Simple compounding by default
                .withPaymentAdjustment(paymentConvention_)
                .leg();

        List<CashFlow> yoyLeg = new YoYInflationLeg(yoySchedule_, paymentCalendar_,
                yoyIndex_, observationLag_, interpolation_)
                .withNotionals(nominal_)
                .withPaymentDayCounter(yoyDayCount_)
                .withPaymentAdjustment(paymentConvention_)
                .withSpreads(spread_)
                .toLeg();

        legs_.set(0, fixedLeg);
        legs_.set(1, yoyLeg);
        if (type_ == Type.Payer) {
            payer_[0] = -1.0;
            payer_[1] = +1.0;
        } else {
            payer_[0] = +1.0;
            payer_[1] = -1.0;
        }
        registerLegs();
    }

    public Type type() {
        return type_;
    }

    public double nominal() {
        return nominal_;
    }

    public Schedule fixedSchedule() {
        return fixedSchedule_;
    }

    public double fixedRate() {
        return fixedRate_;
    }

    public DayCounter fixedDayCount() {
        return fixedDayCount_;
    }

    public Schedule yoySchedule() {
        return yoySchedule_;
    }

    public YoYInflationIndex yoyIndex() {
        return yoyIndex_;
    }

    public Period observationLag() {
        return observationLag_;
    }

    public CPI.InterpolationType interpolation() {
        return interpolation_;
    }

    public double spread() {
        return spread_;
    }

    public DayCounter yoyDayCount() {
        return yoyDayCount_;
    }

    public Calendar paymentCalendar() {
        return paymentCalendar_;
    }

    public BusinessDayConvention paymentConvention() {
        return paymentConvention_;
    }

    public List<CashFlow> fixedLeg() {
        return legs_.get(0);
    }

    public List<CashFlow> yoyLeg() {
        return legs_.get(1);
    }

    public double fairRate() {
        calculate();
        QL_REQUIRE(!Double.isNaN(fairRate_), "result not available");
        return fairRate_;
    }

    public double fairSpread() {
        calculate();
        QL_REQUIRE(!Double.isNaN(fairSpread_), "result not available");
        return fairSpread_;
    }

    public double fixedLegNPV() {
        calculate();
        QL_REQUIRE(!Double.isNaN(legNPV_[0]), "result not available");
        return legNPV_[0];
    }

    public double yoyLegNPV() {
        calculate();
        QL_REQUIRE(!Double.isNaN(legNPV_[1]), "result not available");
        return legNPV_[1];
    }

    @Override
    protected void setupExpired() {
        super.setupExpired();
        legBPS_[0] = legBPS_[1] = 0.0;
        fairRate_ = Double.NaN;
        fairSpread_ = Double.NaN;
    }

    @Override
    public void fetchResults(PricingEngine.results r) {
        final double basisPoint = 1.0e-4;

        // copy from VanillaSwap
        // works because similarly simple instrument
        // that we always expect to be priced with a swap engine
        super.fetchResults(r);

        fairRate_ = Double.NaN;
        fairSpread_ = Double.NaN;

        if (Double.isNaN(fairRate_)) {
            // calculate it from other results
            if (!Double.isNaN(legBPS_[0]) && legBPS_[0] != 0.0)
                fairRate_ = fixedRate_ - NPV_ / (legBPS_[0] / basisPoint);
        }
        if (Double.isNaN(fairSpread_)) {
            // ditto
            if (!Double.isNaN(legBPS_[1]) && legBPS_[1] != 0.0)
                fairSpread_ = spread_ - NPV_ / (legBPS_[1] / basisPoint);
        }
    }

    /**
     * Swap expiry uses the evaluation date, as the official
     * {@code Swap::isExpired()} does.  The Java base {@code Swap} uses the
     * system date, which would make the official aged-swap cases expire
     * immediately; the inflation swap keeps the official semantics locally.
     */
    @Override
    public boolean isExpired() {
        Date today = Settings.instance.evaluationDate().Date();
        for (List<CashFlow> leg : legs_) {
            for (CashFlow cashflow : leg) {
                if (!cashflow.hasOccurred(today, Optional.empty()))
                    return false;
            }
        }
        return true;
    }
}
