package jquant.instruments;

import jquant.CashFlow;
import jquant.PricingEngine;
import jquant.Settings;
import jquant.cashflows.CPILeg;
import jquant.cashflows.IborLeg;
import jquant.cashflows.SimpleCashFlow;
import jquant.indexes.IborIndex;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.ZeroInflationIndex;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Fixed x zero-inflation (CPI) versus floating + spread swap.
 *
 * <p>Port of {@code CPISwap} from
 * {@code ql/instruments/cpiswap.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/cpiswap.hpp
 */
public class CPISwap extends Swap {

    private final Swap.Type type_;
    private final double nominal_;
    private final boolean subtractInflationNominal_;

    // float + spread leg
    private final double spread_;
    private final DayCounter floatDayCount_;
    private final Schedule floatSchedule_;
    private final BusinessDayConvention floatPaymentRoll_;
    private final int fixingDays_;
    private final IborIndex floatIndex_;

    // fixed x inflation leg
    private final double fixedRate_;
    private final double baseCPI_;
    private final DayCounter fixedDayCount_;
    private final Schedule fixedSchedule_;
    private final BusinessDayConvention fixedPaymentRoll_;
    private final ZeroInflationIndex fixedIndex_;
    private final Period observationLag_;
    private final CPI.InterpolationType observationInterpolation_;
    private final double inflationNominal_;

    private double fairSpread_ = Double.NaN;
    private double fairRate_ = Double.NaN;

    public CPISwap(Swap.Type type,
                   double nominal,
                   boolean subtractInflationNominal,
                   double spread,
                   DayCounter floatDayCount,
                   Schedule floatSchedule,
                   BusinessDayConvention floatRoll,
                   int fixingDays,
                   IborIndex floatIndex,
                   double fixedRate,
                   double baseCPI,
                   DayCounter fixedDayCount,
                   Schedule fixedSchedule,
                   BusinessDayConvention fixedRoll,
                   Period observationLag,
                   ZeroInflationIndex fixedIndex,
                   CPI.InterpolationType observationInterpolation) {
        this(type, nominal, subtractInflationNominal, spread, floatDayCount,
                floatSchedule, floatRoll, fixingDays, floatIndex, fixedRate,
                baseCPI, fixedDayCount, fixedSchedule, fixedRoll,
                observationLag, fixedIndex, observationInterpolation,
                Double.NaN);
    }

    public CPISwap(Swap.Type type,
                   double nominal,
                   boolean subtractInflationNominal,
                   double spread,
                   DayCounter floatDayCount,
                   Schedule floatSchedule,
                   BusinessDayConvention floatRoll,
                   int fixingDays,
                   IborIndex floatIndex,
                   double fixedRate,
                   double baseCPI,
                   DayCounter fixedDayCount,
                   Schedule fixedSchedule,
                   BusinessDayConvention fixedRoll,
                   Period observationLag,
                   ZeroInflationIndex fixedIndex,
                   CPI.InterpolationType observationInterpolation,
                   Double inflationNominal) {
        super(2);
        this.type_ = type;
        this.nominal_ = nominal;
        this.subtractInflationNominal_ = subtractInflationNominal;
        this.spread_ = spread;
        this.floatDayCount_ = floatDayCount;
        this.floatSchedule_ = floatSchedule;
        this.floatPaymentRoll_ = floatRoll;
        this.fixingDays_ = fixingDays;
        this.floatIndex_ = floatIndex;
        this.fixedRate_ = fixedRate;
        this.baseCPI_ = baseCPI;
        this.fixedDayCount_ = fixedDayCount;
        this.fixedSchedule_ = fixedSchedule;
        this.fixedPaymentRoll_ = fixedRoll;
        this.fixedIndex_ = fixedIndex;
        this.observationLag_ = observationLag;
        this.observationInterpolation_ = observationInterpolation;

        QL_REQUIRE(!floatSchedule_.empty(), "empty float schedule");
        QL_REQUIRE(!fixedSchedule_.empty(), "empty fixed schedule");

        this.inflationNominal_ = (inflationNominal == null
                || Double.isNaN(inflationNominal))
                ? nominal_ : inflationNominal;

        List<CashFlow> floatingLeg = new ArrayList<>();
        if (floatSchedule_.size() > 1) {
            floatingLeg = new IborLeg(floatSchedule_, floatIndex_)
                    .withNotionals(nominal_)
                    .withSpreads(spread_)
                    .withPaymentDayCounter(floatDayCount_)
                    .withPaymentAdjustment(floatPaymentRoll_)
                    .withFixingDays(fixingDays_)
                    .leg();
        }

        if (floatSchedule_.size() == 1
                || !subtractInflationNominal_
                || (subtractInflationNominal_
                && Math.abs(nominal_ - inflationNominal_) > 0.00001)) {
            Date payNotional;
            if (floatSchedule_.size() == 1) { // no coupons
                payNotional = floatSchedule_.date(0);
                payNotional = floatSchedule_.calendar().adjust(payNotional,
                        floatPaymentRoll_);
            } else { // use the pay date of the last coupon
                payNotional = floatingLeg.get(floatingLeg.size() - 1).date();
            }

            double floatAmount = subtractInflationNominal_
                    ? nominal_ - inflationNominal_ : nominal_;
            floatingLeg.add(new SimpleCashFlow(floatAmount, payNotional));
        }

        // a CPI leg knows about zero legs and inclusion of base inflation
        List<CashFlow> cpiLeg = new CPILeg(fixedSchedule_, fixedIndex_,
                baseCPI_, observationLag_)
                .withNotionals(inflationNominal_)
                .withFixedRates(fixedRate_)
                .withPaymentDayCounter(fixedDayCount_)
                .withPaymentAdjustment(fixedPaymentRoll_)
                .withObservationInterpolation(observationInterpolation_)
                .withSubtractInflationNominal(subtractInflationNominal_)
                .toLeg();

        legs_.set(0, cpiLeg);
        legs_.set(1, floatingLeg);

        if (type_ == Swap.Type.Payer) {
            payer_[0] = 1.0;
            payer_[1] = -1.0;
        } else {
            payer_[0] = -1.0;
            payer_[1] = 1.0;
        }

        registerLegs();
    }

    public Swap.Type type() {
        return type_;
    }

    public double nominal() {
        return nominal_;
    }

    public boolean subtractInflationNominal() {
        return subtractInflationNominal_;
    }

    // float + spread
    public double spread() {
        return spread_;
    }

    public DayCounter floatDayCount() {
        return floatDayCount_;
    }

    public Schedule floatSchedule() {
        return floatSchedule_;
    }

    public BusinessDayConvention floatPaymentRoll() {
        return floatPaymentRoll_;
    }

    public int fixingDays() {
        return fixingDays_;
    }

    public IborIndex floatIndex() {
        return floatIndex_;
    }

    // fixed rate x inflation
    public double fixedRate() {
        return fixedRate_;
    }

    public double baseCPI() {
        return baseCPI_;
    }

    public DayCounter fixedDayCount() {
        return fixedDayCount_;
    }

    public Schedule fixedSchedule() {
        return fixedSchedule_;
    }

    public BusinessDayConvention fixedPaymentRoll() {
        return fixedPaymentRoll_;
    }

    public Period observationLag() {
        return observationLag_;
    }

    public ZeroInflationIndex fixedIndex() {
        return fixedIndex_;
    }

    public CPI.InterpolationType observationInterpolation() {
        return observationInterpolation_;
    }

    public double inflationNominal() {
        return inflationNominal_;
    }

    // legs
    public List<CashFlow> cpiLeg() {
        return legs_.get(0);
    }

    public List<CashFlow> floatLeg() {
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

    public double floatLegNPV() {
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

        super.fetchResults(r);

        // no CPISwap-specific results exist; compute the fair values from
        // the leg BPS as in the official implementation
        if (Double.isNaN(fairRate_)) {
            if (!Double.isNaN(legBPS_[0]) && legBPS_[0] != 0.0)
                fairRate_ = fixedRate_ - NPV_ / (legBPS_[0] / basisPoint);
        }
        if (Double.isNaN(fairSpread_)) {
            if (!Double.isNaN(legBPS_[1]) && legBPS_[1] != 0.0)
                fairSpread_ = spread_ - NPV_ / (legBPS_[1] / basisPoint);
        }
    }

    /**
     * Java adaptation, as in {@link YearOnYearInflationSwap}: the shared
     * {@link Swap#isExpired()} compares against the system date, while the
     * official instrument reacts to the evaluation date.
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
