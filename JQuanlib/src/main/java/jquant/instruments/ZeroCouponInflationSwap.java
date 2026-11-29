package jquant.instruments;

import jquant.CashFlow;
import jquant.cashflows.IndexedCashFlow;
import jquant.cashflows.SimpleCashFlow;
import jquant.cashflows.ZeroInflationCashFlow;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.ZeroInflationIndex;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.TimeUtils;

import java.util.List;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Zero-coupon inflation-indexed swap.
 *
 * <p>Quoted as a fixed rate {@code K}:
 * {@code P_n(0,T) N [(1+K)^T - 1] = P_n(0,T) N [I(T)/I(0) - 1]}.
 * The passed type (Payer or Receiver) refers to the inflation leg.
 *
 * <p>Port of {@code ZeroCouponInflationSwap} from
 * {@code ql/instruments/zerocouponinflationswap.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/zerocouponinflationswap.hpp
 */
public class ZeroCouponInflationSwap extends Swap {
    private final Type type_;
    private final double nominal_;
    private final Date startDate_, maturityDate_;
    private final Calendar fixCalendar_;
    private final BusinessDayConvention fixConvention_;
    private final double fixedRate_;
    private final ZeroInflationIndex infIndex_;
    private final Period observationLag_;
    private final CPI.InterpolationType observationInterpolation_;
    private final boolean adjustInfObsDates_;
    private final Calendar infCalendar_;
    private final BusinessDayConvention infConvention_;
    private final DayCounter dayCounter_;

    public ZeroCouponInflationSwap(Type type,
                                   double nominal,
                                   Date startDate,
                                   Date maturity,
                                   Calendar fixCalendar,
                                   BusinessDayConvention fixConvention,
                                   DayCounter dayCounter,
                                   double fixedRate,
                                   ZeroInflationIndex infIndex,
                                   Period observationLag,
                                   CPI.InterpolationType observationInterpolation) {
        this(type, nominal, startDate, maturity, fixCalendar, fixConvention,
                dayCounter, fixedRate, infIndex, observationLag,
                observationInterpolation, false, null, null);
    }

    public ZeroCouponInflationSwap(Type type,
                                   double nominal,
                                   Date startDate,
                                   Date maturity,
                                   Calendar fixCalendar,
                                   BusinessDayConvention fixConvention,
                                   DayCounter dayCounter,
                                   double fixedRate,
                                   ZeroInflationIndex infIndex,
                                   Period observationLag,
                                   CPI.InterpolationType observationInterpolation,
                                   boolean adjustInfObsDates,
                                   Calendar infCalendar,
                                   BusinessDayConvention infConvention) {
        super(2);
        this.type_ = type;
        this.nominal_ = nominal;
        this.startDate_ = startDate.copy();
        this.maturityDate_ = maturity.copy();
        this.fixCalendar_ = fixCalendar;
        this.fixConvention_ = fixConvention;
        this.fixedRate_ = fixedRate;
        this.infIndex_ = infIndex;
        this.observationLag_ = observationLag;
        this.observationInterpolation_ = observationInterpolation;
        this.adjustInfObsDates_ = adjustInfObsDates;
        this.dayCounter_ = dayCounter;

        // first check compatibility of index and swap definitions
        if (CPI.effectiveInterpolationType(observationInterpolation_)
                == CPI.InterpolationType.Linear) {
            Period pShift = new Period(infIndex_.frequency());
            QL_REQUIRE(TimeUtils.geq(TimeUtils.subtract(observationLag_, pShift),
                            infIndex_.availabilityLag()),
                    "inconsistency between swap observation lag "
                            + observationLag_ + ", interpolated index period "
                            + pShift + " and index availability "
                            + infIndex_.availabilityLag()
                            + ": need (obsLag-index period) >= availLag");
        } else {
            QL_REQUIRE(TimeUtils.leq(infIndex_.availabilityLag(), observationLag_),
                    "index tries to observe inflation fixings that do not yet exist: "
                            + " availability lag " + infIndex_.availabilityLag()
                            + " versus obs lag = " + observationLag_);
        }

        this.infCalendar_ = (infCalendar == null || infCalendar.empty())
                ? fixCalendar : infCalendar;
        // Official default-constructed convention is Following (enum value 0),
        // which makes the check indistinguishable from the default.  A null
        // argument stands for that default here.
        this.infConvention_ = infConvention == null ? fixConvention : infConvention;

        Date infPayDate = infCalendar_.adjust(maturity, infConvention_);
        Date fixedPayDate = fixCalendar_.adjust(maturity, fixConvention_);

        boolean growthOnly = true;

        ZeroInflationCashFlow inflationCashFlow =
                new ZeroInflationCashFlow(nominal, infIndex_,
                        observationInterpolation_, startDate_, maturityDate_,
                        observationLag_, infPayDate, growthOnly);

        // At this point the index may not be able to forecast, i.e. we do
        // not want to force the existence of an inflation term structure
        // before allowing users to create instruments.
        double T = dayCounter_.yearFraction(startDate_, maturityDate_);
        // N.B. the -1.0 is because swaps only exchange growth, not notionals
        double fixedAmount = nominal * (Math.pow(1.0 + fixedRate, T) - 1.0);

        CashFlow fixedCashFlow = new SimpleCashFlow(fixedAmount, fixedPayDate);

        legs_.get(0).add(fixedCashFlow);
        legs_.get(1).add(inflationCashFlow);

        registerWith(inflationCashFlow);

        switch (type_) {
            case Payer:
                payer_[0] = +1.0;
                payer_[1] = -1.0;
                break;
            case Receiver:
                payer_[0] = -1.0;
                payer_[1] = +1.0;
                break;
            default:
                QL_FAIL("Unknown zero-inflation-swap type");
        }
    }

    public Type type() {
        return type_;
    }

    public double nominal() {
        return nominal_;
    }

    @Override
    public Date startDate() {
        return startDate_.copy();
    }

    @Override
    public Date maturityDate() {
        return maturityDate_.copy();
    }

    public Calendar fixedCalendar() {
        return fixCalendar_;
    }

    public BusinessDayConvention fixedConvention() {
        return fixConvention_;
    }

    public DayCounter dayCounter() {
        return dayCounter_;
    }

    /** {@code K} in the formula above. */
    public double fixedRate() {
        return fixedRate_;
    }

    public ZeroInflationIndex inflationIndex() {
        return infIndex_;
    }

    public Period observationLag() {
        return observationLag_;
    }

    public CPI.InterpolationType observationInterpolation() {
        return observationInterpolation_;
    }

    public boolean adjustObservationDates() {
        return adjustInfObsDates_;
    }

    public Calendar inflationCalendar() {
        return infCalendar_;
    }

    public BusinessDayConvention inflationConvention() {
        return infConvention_;
    }

    /** just one cashflow (that is not a coupon) in each leg */
    public List<CashFlow> fixedLeg() {
        return legs_.get(0);
    }

    /** just one cashflow (that is not a coupon) in each leg */
    public List<CashFlow> inflationLeg() {
        return legs_.get(1);
    }

    public double fixedLegNPV() {
        calculate();
        QL_REQUIRE(!Double.isNaN(legNPV_[0]), "result not available");
        return legNPV_[0];
    }

    public double inflationLegNPV() {
        calculate();
        QL_REQUIRE(!Double.isNaN(legNPV_[1]), "result not available");
        return legNPV_[1];
    }

    public double fixedLegBPS() {
        // legBPS_[0] is 0, because the fixed leg uses a SimpleCashFlow.
        // BPSCalculator assumes that simple cashflows are not sensitive to
        // fixedRate; a FixedRateCoupon would not compute the right number
        // either because the fixed leg uses annual compounding.
        calculate();
        QL_REQUIRE(!Double.isNaN(endDiscounts_[0]),
                "cannot calculate fixedLegBPS because end discount is not populated");

        final double basisPoint = 1.0e-4;
        double df = payer_[0] * endDiscounts_[0];
        double T = dayCounter_.yearFraction(startDate_, maturityDate_);

        return df * nominal_
                * (Math.pow(1.0 + fixedRate_ + basisPoint, T)
                - Math.pow(1.0 + fixedRate_, T));
    }

    public double fairRate() {
        // What does this mean before or after trade date?
        // Always means that NPV is zero for _this_ instrument
        // if it was created with _this_ rate
        // _knowing_ the time from base to obs (etc).
        CashFlow first = legs_.get(1).get(0);
        QL_REQUIRE(first instanceof IndexedCashFlow,
                "failed to downcast to IndexedCashFlow in ::fairRate()");
        IndexedCashFlow icf = (IndexedCashFlow) first;

        // +1 because the IndexedCashFlow has growthOnly=true
        double growth = icf.amount() / icf.notional() + 1.0;
        double T = dayCounter_.yearFraction(startDate_, maturityDate_);

        return Math.pow(growth, 1.0 / T) - 1.0;
    }
}
