package jquant.instruments;

import jquant.CashFlow;
import jquant.Exercise;
import jquant.PricingEngine;
import jquant.pricingengines.GenericEngine;
import jquant.time.Date;
import jquant.time.Schedule;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Base class for convertible bonds.
 *
 * <p>Port of {@code ql/instruments/bonds/convertiblebonds.hpp/.cpp}. The
 * official implicit conversion operators and {@code GenericEngine} base are
 * mapped to nested Java types.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/bonds/convertiblebonds.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/bonds/convertiblebonds.cpp
 */
public class ConvertibleBond extends Bond {

    public static class arguments implements PricingEngine.arguments {
        public Exercise exercise;
        public double conversionRatio = Double.NaN;
        public List<Date> callabilityDates = new ArrayList<>();
        public List<Callability.Type> callabilityTypes = new ArrayList<>();
        public List<Double> callabilityPrices = new ArrayList<>();
        public List<Double> callabilityTriggers = new ArrayList<>();
        public List<CashFlow> cashflows = new ArrayList<>();
        public Date issueDate = new Date();
        public Date settlementDate = new Date();
        public Integer settlementDays = null;
        public double redemption = Double.NaN;

        @Override
        public void validate() {
            QL_REQUIRE(exercise != null, "no exercise given");
            QL_REQUIRE(!Double.isNaN(conversionRatio), "null conversion ratio");
            QL_REQUIRE(conversionRatio > 0.0,
                    "positive conversion ratio required: " + conversionRatio
                            + " not allowed");

            QL_REQUIRE(!Double.isNaN(redemption), "null redemption");
            QL_REQUIRE(redemption >= 0.0,
                    "positive redemption required: " + redemption + " not allowed");

            QL_REQUIRE(TimeUtils.neq(settlementDate, new Date()),
                    "null settlement date");

            QL_REQUIRE(settlementDays != null, "null settlement days");

            QL_REQUIRE(callabilityDates.size() == callabilityTypes.size(),
                    "different number of callability dates and types");
            QL_REQUIRE(callabilityDates.size() == callabilityPrices.size(),
                    "different number of callability dates and prices");
            QL_REQUIRE(callabilityDates.size() == callabilityTriggers.size(),
                    "different number of callability dates and triggers");

            QL_REQUIRE(!cashflows.isEmpty(), "no cashflows given");
        }
    }

    /** Base class for convertible-bond pricing engines. */
    public static abstract class engine
            extends GenericEngine<ConvertibleBond.arguments, Bond.results> {
        protected engine() {
            super(new ConvertibleBond.arguments(), new Bond.results());
        }
    }

    private final Exercise exercise_;
    private final double conversionRatio_;
    private final List<Callability> callability_;
    private final double redemption_;

    protected ConvertibleBond(Exercise exercise,
                              double conversionRatio,
                              List<Callability> callability,
                              Date issueDate,
                              int settlementDays,
                              Schedule schedule,
                              double redemption) {
        super(settlementDays, schedule.calendar(), issueDate);
        exercise_ = exercise;
        conversionRatio_ = conversionRatio;
        callability_ = callability == null ? new ArrayList<>()
                : new ArrayList<>(callability);
        redemption_ = redemption;

        maturityDate_ = schedule.endDate();

        if (!callability_.isEmpty()) {
            QL_REQUIRE(TimeUtils.leq(
                            callability_.get(callability_.size() - 1).date(),
                            maturityDate_),
                    "last callability date ("
                            + callability_.get(callability_.size() - 1).date()
                            + ") later than maturity (" + maturityDate_ + ")");
        }
    }

    public double conversionRatio() {
        return conversionRatio_;
    }

    public List<Callability> callability() {
        return new ArrayList<>(callability_);
    }

    @Override
    public void setupArguments(PricingEngine.arguments a) {
        QL_REQUIRE(a instanceof ConvertibleBond.arguments, "wrong argument type");
        ConvertibleBond.arguments args = (ConvertibleBond.arguments) a;

        args.exercise = exercise_;
        args.conversionRatio = conversionRatio_;

        Date settlement = settlementDate();

        int n = callability_.size();
        args.callabilityDates.clear();
        args.callabilityTypes.clear();
        args.callabilityPrices.clear();
        args.callabilityTriggers.clear();
        for (int i = 0; i < n; i++) {
            Callability callability = callability_.get(i);
            if (!callability.hasOccurred(settlement, Optional.of(false))) {
                args.callabilityTypes.add(callability.type());
                args.callabilityDates.add(callability.date());
                double price = callability.price().amount();
                if (callability.price().type() == Bond.Price.Type.CLEAN)
                    price += accruedAmount(callability.date());
                args.callabilityPrices.add(price);
                if (callability instanceof SoftCallability softCall)
                    args.callabilityTriggers.add(softCall.trigger());
                else
                    args.callabilityTriggers.add(Double.NaN);
            }
        }

        args.cashflows = new ArrayList<>(cashflows());

        args.issueDate = issueDate_;
        args.settlementDate = settlement;
        args.settlementDays = settlementDays_;
        args.redemption = redemption_;
    }
}
