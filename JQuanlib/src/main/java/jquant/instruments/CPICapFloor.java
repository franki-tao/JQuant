package jquant.instruments;

import jquant.Instrument;
import jquant.Option;
import jquant.PricingEngine;
import jquant.Settings;
import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.ZeroInflationIndex;
import jquant.pricingengines.GenericEngine;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.Period;
import jquant.time.TimeUtils;

import java.util.HashMap;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * CPI cap or floor.
 *
 * <p>Quoted as a fixed strike rate {@code K}. Payoff:
 * <pre>
 *   P_n(0,T) max(y (N [(1+K)^T - 1] - N [I(T)/I(0) - 1]), 0)
 * </pre>
 * where {@code T} is the maturity time, {@code P_n(0,t)} is the nominal
 * discount factor at time {@code t}, {@code N} is the notional, and
 * {@code I(t)} is the inflation index value at time {@code t}.
 *
 * <p>A CPI cap or floor is an option, not a cap or floor on a coupon; it
 * is very similar to a ZCIIS and has a single flow because it observes
 * cumulative inflation up to option maturity from the base date.
 *
 * <p>Port of {@code CPICapFloor} from {@code ql/instruments/cpicapfloor.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/cpicapfloor.hpp
 */
public class CPICapFloor extends Instrument {

    public static class arguments implements PricingEngine.arguments {
        public Option.Type type;
        public double nominal;
        public Date startDate, fixDate, payDate;
        public double baseCPI;
        public Date maturity;
        public Calendar fixCalendar, payCalendar;
        public BusinessDayConvention fixConvention, payConvention;
        public double strike;
        public ZeroInflationIndex index;
        public Period observationLag;
        public CPI.InterpolationType observationInterpolation;

        @Override
        public void validate() {
            // nothing yet
        }
    }

    public static class results extends Instrument.results {
    }

    /** Base class for CPI cap/floor engines. */
    public abstract static class engine
            extends GenericEngine<CPICapFloor.arguments, CPICapFloor.results> {
        protected engine() {
            super(new CPICapFloor.arguments(), new CPICapFloor.results());
            results_.additionalResults = new HashMap<>();
        }
    }

    private final Option.Type type_;
    private final double nominal_;
    private final Date startDate_;
    private final double baseCPI_;
    private final Date maturity_;
    private final Calendar fixCalendar_;
    private final BusinessDayConvention fixConvention_;
    private final Calendar payCalendar_;
    private final BusinessDayConvention payConvention_;
    private final double strike_;
    private final ZeroInflationIndex index_;
    private final Period observationLag_;
    private final CPI.InterpolationType observationInterpolation_;

    public CPICapFloor(Option.Type type,
                       double nominal,
                       Date startDate, // start date of contract (only)
                       double baseCPI,
                       Date maturity, // this is pre-adjustment!
                       Calendar fixCalendar,
                       BusinessDayConvention fixConvention,
                       Calendar payCalendar,
                       BusinessDayConvention payConvention,
                       double strike,
                       ZeroInflationIndex inflationIndex,
                       Period observationLag,
                       CPI.InterpolationType observationInterpolation) {
        type_ = type;
        nominal_ = nominal;
        startDate_ = startDate;
        baseCPI_ = baseCPI;
        maturity_ = maturity;
        fixCalendar_ = fixCalendar;
        fixConvention_ = fixConvention;
        payCalendar_ = payCalendar;
        payConvention_ = payConvention;
        strike_ = strike;
        index_ = inflationIndex;
        observationLag_ = observationLag;
        observationInterpolation_ = observationInterpolation;

        QL_REQUIRE(index_ != null, "no inflation index passed");
        QL_REQUIRE(fixCalendar_ != null, "no fixing calendar passed");
        QL_REQUIRE(payCalendar_ != null, "no payment calendar passed");

        if (!CPI.isInterpolated(observationInterpolation_)) {
            QL_REQUIRE(TimeUtils.geq(observationLag_, index_.availabilityLag()),
                    "CPIcapfloor's observationLag must be at least"
                            + " availabilityLag of inflation index: when the"
                            + " observation is effectively flat "
                            + observationLag_ + " vs "
                            + index_.availabilityLag());
        } else {
            QL_REQUIRE(TimeUtils.greater(observationLag_,
                            index_.availabilityLag()),
                    "CPIcapfloor's observationLag must be greater than"
                            + " availabilityLag of inflation index: when the"
                            + " observation is effectively linear "
                            + observationLag_ + " vs "
                            + index_.availabilityLag());
        }
    }

    //! when you fix - but remember that there is an observation
    //! interpolation factor as well.
    public Date fixingDate() {
        return fixCalendar_.adjust(maturity_.substract(observationLag_),
                fixConvention_);
    }

    public Date payDate() {
        return payCalendar_.adjust(maturity_, payConvention_);
    }

    public Option.Type type() {
        return type_;
    }

    public double nominal() {
        return nominal_;
    }

    //! K in the formula above.
    public double strike() {
        return strike_;
    }

    public ZeroInflationIndex index() {
        return index_;
    }

    public Period observationLag() {
        return observationLag_;
    }

    @Override
    public boolean isExpired() {
        return TimeUtils.greater(Settings.instance.evaluationDate().Date(),
                maturity_);
    }

    @Override
    public void setupArguments(PricingEngine.arguments args) {
        QL_REQUIRE(args instanceof CPICapFloor.arguments,
                "wrong argument type, not CPICapFloor::arguments*");
        CPICapFloor.arguments arguments = (CPICapFloor.arguments) args;

        // data move
        arguments.type = type_;
        arguments.nominal = nominal_;
        arguments.startDate = startDate_;
        arguments.baseCPI = baseCPI_;
        arguments.maturity = maturity_;
        arguments.fixCalendar = fixCalendar_;
        arguments.fixConvention = fixConvention_;
        arguments.payCalendar = payCalendar_;
        arguments.payConvention = payConvention_;
        arguments.fixDate = fixingDate();
        arguments.payDate = payDate();
        arguments.strike = strike_;
        arguments.index = index_;
        arguments.observationLag = observationLag_;
        arguments.observationInterpolation = observationInterpolation_;
    }
}
