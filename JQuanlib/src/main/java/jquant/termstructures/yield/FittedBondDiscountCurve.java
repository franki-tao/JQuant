package jquant.termstructures.yield;

import jquant.Compounding;
import jquant.InterestRate;
import jquant.cashflows.Duration;
import jquant.instruments.Bond;
import jquant.math.Array;
import jquant.math.MathUtils;
import jquant.math.optimization.Constraint;
import jquant.math.optimization.CostFunction;
import jquant.math.optimization.EndCriteria;
import jquant.math.optimization.NoConstraint;
import jquant.math.optimization.OptimizationMethod;
import jquant.math.optimization.Problem;
import jquant.math.optimization.Simplex;
import jquant.patterns.Observable;
import jquant.patterns.Observer;
import jquant.pricingengines.bond.BondFunctions;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Discount curve fitted to a set of fixed-coupon bonds.
 *
 * <p>This is a generic wrapper; the inner {@link FittingMethod} provides the
 * particular discount-function parametrization and the optimization. The
 * discount function is fitted so that all cash flows of all input bonds,
 * discounted by it, reproduce the input bond prices in a least-squares sense.
 * Price errors are weighted by the inverse of each bond duration.
 *
 * <p>Port of official
 * {@code ql/termstructures/yield/fittedbonddiscountcurve.{hpp,cpp}}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/yield/fittedbonddiscountcurve.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/yield/fittedbonddiscountcurve.cpp
 */
public class FittedBondDiscountCurve extends YieldTermStructure {

    /** Official empty {@code Calendar()} placeholder. */
    private static final Calendar EMPTY_CALENDAR = new Calendar() {
    };

    private final double accuracy_;
    private final int maxEvaluations_;
    private final double simplexLambda_;
    private final int maxStationaryStateIterations_;
    private Array guessSolution_;
    private Date maxDate_;
    private final List<BondHelper> bondHelpers_;
    private final FittingMethod fittingMethod_;

    /** LazyObject equivalent: the fit is computed on first use. */
    private boolean calculated_ = false;

    public FittedBondDiscountCurve(int settlementDays,
                                   Calendar calendar,
                                   List<BondHelper> bondHelpers,
                                   DayCounter dayCounter,
                                   FittingMethod fittingMethod) {
        this(settlementDays, calendar, bondHelpers, dayCounter, fittingMethod,
                1.0e-10, 10000, new Array(new double[0]), 1.0, 100);
    }

    public FittedBondDiscountCurve(int settlementDays,
                                   Calendar calendar,
                                   List<BondHelper> bondHelpers,
                                   DayCounter dayCounter,
                                   FittingMethod fittingMethod,
                                   double accuracy,
                                   int maxEvaluations) {
        this(settlementDays, calendar, bondHelpers, dayCounter, fittingMethod,
                accuracy, maxEvaluations, new Array(new double[0]), 1.0, 100);
    }

    public FittedBondDiscountCurve(int settlementDays,
                                   Calendar calendar,
                                   List<BondHelper> bondHelpers,
                                   DayCounter dayCounter,
                                   FittingMethod fittingMethod,
                                   double accuracy,
                                   int maxEvaluations,
                                   Array guess) {
        this(settlementDays, calendar, bondHelpers, dayCounter, fittingMethod,
                accuracy, maxEvaluations, guess, 1.0, 100);
    }

    public FittedBondDiscountCurve(int settlementDays,
                                   Calendar calendar,
                                   List<BondHelper> bondHelpers,
                                   DayCounter dayCounter,
                                   FittingMethod fittingMethod,
                                   double accuracy,
                                   int maxEvaluations,
                                   Array guess,
                                   double simplexLambda,
                                   int maxStationaryStateIterations) {
        super(settlementDays, calendar, dayCounter,
                new ArrayList<>(), new ArrayList<>());
        accuracy_ = accuracy;
        maxEvaluations_ = maxEvaluations;
        simplexLambda_ = simplexLambda;
        maxStationaryStateIterations_ = maxStationaryStateIterations;
        guessSolution_ = guess == null ? new Array(new double[0])
                : new Array(guess);
        bondHelpers_ = new ArrayList<>(bondHelpers);
        fittingMethod_ = fittingMethod.clone();
        fittingMethod_.curve_ = this;
        setup();
    }

    public FittedBondDiscountCurve(Date referenceDate,
                                   List<BondHelper> bondHelpers,
                                   DayCounter dayCounter,
                                   FittingMethod fittingMethod) {
        this(referenceDate, bondHelpers, dayCounter, fittingMethod,
                1.0e-10, 10000, new Array(new double[0]), 1.0, 100);
    }

    public FittedBondDiscountCurve(Date referenceDate,
                                   List<BondHelper> bondHelpers,
                                   DayCounter dayCounter,
                                   FittingMethod fittingMethod,
                                   double accuracy,
                                   int maxEvaluations) {
        this(referenceDate, bondHelpers, dayCounter, fittingMethod,
                accuracy, maxEvaluations, new Array(new double[0]), 1.0, 100);
    }

    public FittedBondDiscountCurve(Date referenceDate,
                                   List<BondHelper> bondHelpers,
                                   DayCounter dayCounter,
                                   FittingMethod fittingMethod,
                                   double accuracy,
                                   int maxEvaluations,
                                   Array guess) {
        this(referenceDate, bondHelpers, dayCounter, fittingMethod,
                accuracy, maxEvaluations, guess, 1.0, 100);
    }

    public FittedBondDiscountCurve(Date referenceDate,
                                   List<BondHelper> bondHelpers,
                                   DayCounter dayCounter,
                                   FittingMethod fittingMethod,
                                   double accuracy,
                                   int maxEvaluations,
                                   Array guess,
                                   double simplexLambda,
                                   int maxStationaryStateIterations) {
        super(referenceDate, EMPTY_CALENDAR, dayCounter,
                new ArrayList<>(), new ArrayList<>());
        accuracy_ = accuracy;
        maxEvaluations_ = maxEvaluations;
        simplexLambda_ = simplexLambda;
        maxStationaryStateIterations_ = maxStationaryStateIterations;
        guessSolution_ = guess == null ? new Array(new double[0])
                : new Array(guess);
        bondHelpers_ = new ArrayList<>(bondHelpers);
        fittingMethod_ = fittingMethod.clone();
        fittingMethod_.curve_ = this;
        setup();
    }

    /** Don't fit, use precalculated parameters. */
    public FittedBondDiscountCurve(int settlementDays,
                                   Calendar calendar,
                                   FittingMethod fittingMethod,
                                   Array parameters,
                                   Date maxDate,
                                   DayCounter dayCounter) {
        super(settlementDays, calendar, dayCounter,
                new ArrayList<>(), new ArrayList<>());
        accuracy_ = 1.0e-10;
        maxEvaluations_ = 0;
        simplexLambda_ = 1.0;
        maxStationaryStateIterations_ = 100;
        guessSolution_ = new Array(parameters);
        maxDate_ = maxDate.copy();
        bondHelpers_ = new ArrayList<>();
        fittingMethod_ = fittingMethod.clone();
        fittingMethod_.curve_ = this;
        setup();
    }

    /** Don't fit, use precalculated parameters. */
    public FittedBondDiscountCurve(Date referenceDate,
                                   FittingMethod fittingMethod,
                                   Array parameters,
                                   Date maxDate,
                                   DayCounter dayCounter) {
        super(referenceDate, EMPTY_CALENDAR, dayCounter,
                new ArrayList<>(), new ArrayList<>());
        accuracy_ = 1.0e-10;
        maxEvaluations_ = 0;
        simplexLambda_ = 1.0;
        maxStationaryStateIterations_ = 100;
        guessSolution_ = new Array(parameters);
        maxDate_ = maxDate.copy();
        bondHelpers_ = new ArrayList<>();
        fittingMethod_ = fittingMethod.clone();
        fittingMethod_.curve_ = this;
        setup();
    }

    private void setup() {
        for (BondHelper bondHelper : bondHelpers_)
            registerWith(bondHelper.quote().get());
    }

    /** LazyObject-style calculation, as in the official base class. */
    public void calculate() {
        if (!calculated_) {
            calculated_ = true;
            try {
                performCalculations();
            } catch (RuntimeException e) {
                calculated_ = false;
                throw e;
            }
        }
    }

    @Override
    public void update() {
        super.update();
        if (calculated_) {
            calculated_ = false;
            notifyObservers();
        }
    }

    protected void performCalculations() {
        if (maxEvaluations_ != 0) {
            // we need to fit, so we require helpers
            QL_REQUIRE(!bondHelpers_.isEmpty(), "no bond helpers given");
        }

        if (maxEvaluations_ == 0) {
            // no fit, but we need either an explicit max date or
            // helpers from which to deduce it
            QL_REQUIRE(!TimeUtils.equals(maxDate_, new Date())
                            || !bondHelpers_.isEmpty(),
                    "no bond helpers or max date given");
        }

        if (!bondHelpers_.isEmpty()) {
            maxDate_ = Date.minDate();
            Date refDate = referenceDate();

            // double check bond quotes still valid and/or instruments not
            // expired
            for (int i = 0; i < bondHelpers_.size(); ++i) {
                BondHelper helper = bondHelpers_.get(i);
                Bond bond = helper.bond();
                QL_REQUIRE(helper.quote().getValue().isValid(),
                        ordinal(i + 1) + " bond (maturity: "
                                + bond.maturityDate()
                                + ") has an invalid price quote");
                Date bondSettlement = bond.settlementDate();
                QL_REQUIRE(!TimeUtils.less(bondSettlement, refDate),
                        ordinal(i + 1) + " bond settlemente date ("
                                + bondSettlement
                                + ") before curve reference date ("
                                + refDate + ")");
                QL_REQUIRE(BondFunctions.isTradable(bond, bondSettlement),
                        ordinal(i + 1) + " bond non tradable at "
                                + bondSettlement + " settlement date (maturity"
                                + " being " + bond.maturityDate() + ")");
                maxDate_ = TimeUtils.max(maxDate_, helper.pillarDate()).copy();
                helper.setTermStructure(this);
            }
        }

        fittingMethod_.init();
        fittingMethod_.calculate();
    }

    @Override
    protected double discountImpl(double t) {
        calculate();
        return fittingMethod_.discount(fittingMethod_.solution_, t);
    }

    @Override
    public Date maxDate() {
        calculate();
        return maxDate_.copy();
    }

    //! total number of bonds used to fit the yield curve
    public int numberOfBonds() {
        return bondHelpers_.size();
    }

    //! class holding the results of the fit
    public FittingMethod fitResults() {
        calculate();
        return fittingMethod_;
    }

    /*! This allows to try out multiple guesses and avoid local minima */
    public void resetGuess(Array guess) {
        QL_REQUIRE(guess.size() == 0 || guess.size() == fittingMethod_.size(),
                "guess is of wrong size");
        guessSolution_ = new Array(guess);
        update();
    }

    private static String ordinal(int n) {
        int mod100 = n % 100;
        if (mod100 >= 11 && mod100 <= 13)
            return n + "th";
        switch (n % 10) {
            case 1:
                return n + "st";
            case 2:
                return n + "nd";
            case 3:
                return n + "rd";
            default:
                return n + "th";
        }
    }

    /**
     * Base fitting method used to construct a fitted bond discount curve.
     *
     * <p>Port of official {@code FittedBondDiscountCurve::FittingMethod}.
     */
    public abstract static class FittingMethod {

        protected boolean constrainAtZero_;
        FittedBondDiscountCurve curve_;
        Array solution_ = new Array(new double[0]);
        Array guessSolution_ = new Array(new double[0]);
        CostFunction costFunction_;

        private Array weights_ = new Array(new double[0]);
        private Array l2_ = new Array(new double[0]);
        private boolean calculateWeights_;
        private int numberOfIterations_;
        private double costValue_ = MathUtils.NULL_REAL;
        private EndCriteria.Type errorCode_ = EndCriteria.Type.None;
        private OptimizationMethod optimizationMethod_;
        private Constraint constraint_;
        private double minCutoffTime_, maxCutoffTime_;

        protected FittingMethod(boolean constrainAtZero,
                                Array weights,
                                OptimizationMethod optimizationMethod,
                                Array l2,
                                double minCutoffTime,
                                double maxCutoffTime,
                                Constraint constraint) {
            constrainAtZero_ = constrainAtZero;
            weights_ = weights == null ? new Array(new double[0])
                    : new Array(weights);
            l2_ = l2 == null ? new Array(new double[0]) : new Array(l2);
            calculateWeights_ = weights_.size() == 0;
            optimizationMethod_ = optimizationMethod;
            constraint_ = constraint;
            if (constraint_ == null || constraint_.empty())
                constraint_ = new NoConstraint();
            minCutoffTime_ = minCutoffTime;
            maxCutoffTime_ = maxCutoffTime;
        }

        /** Copy constructor used by the official {@code clone()}. */
        protected FittingMethod(FittingMethod other) {
            constrainAtZero_ = other.constrainAtZero_;
            curve_ = other.curve_;
            solution_ = new Array(other.solution_);
            guessSolution_ = new Array(other.guessSolution_);
            costFunction_ = other.costFunction_;
            weights_ = new Array(other.weights_);
            l2_ = new Array(other.l2_);
            calculateWeights_ = other.calculateWeights_;
            numberOfIterations_ = other.numberOfIterations_;
            costValue_ = other.costValue_;
            errorCode_ = other.errorCode_;
            optimizationMethod_ = other.optimizationMethod_;
            constraint_ = other.constraint_;
            minCutoffTime_ = other.minCutoffTime_;
            maxCutoffTime_ = other.maxCutoffTime_;
        }

        //! total number of coefficients to fit/solve for
        public abstract int size();

        //! output array of results of optimization problem
        public Array solution() {
            return new Array(solution_);
        }

        //! final number of iterations used in the optimization problem
        public int numberOfIterations() {
            return numberOfIterations_;
        }

        //! final value of cost function after optimization
        public double minimumCostValue() {
            return costValue_;
        }

        //! error code of the optimization
        public EndCriteria.Type errorCode() {
            return errorCode_;
        }

        //! clone of the current object
        public abstract FittingMethod clone();

        //! return whether there is a constraint at zero
        public boolean constrainAtZero() {
            return constrainAtZero_;
        }

        //! return weights being used
        public Array weights() {
            return new Array(weights_);
        }

        //! return l2 penalties being used
        public Array l2() {
            return new Array(l2_);
        }

        //! return optimization method being used
        public OptimizationMethod optimizationMethod() {
            return optimizationMethod_;
        }

        //! return optimization constraint
        public Constraint constraint() {
            return constraint_;
        }

        //! open discountFunction to public
        public double discount(Array x, double t) {
            if (t < minCutoffTime_) {
                // flat fwd extrapolation before min cutoff time
                return Math.exp(Math.log(discountFunction(x, minCutoffTime_))
                        / minCutoffTime_ * t);
            } else if (t > maxCutoffTime_) {
                // flat fwd extrapolation after max cutoff time
                return discountFunction(x, maxCutoffTime_)
                        * Math.exp((Math.log(discountFunction(
                                x, maxCutoffTime_ + 1E-4))
                                - Math.log(discountFunction(
                                        x, maxCutoffTime_)))
                                * 1E4 * (t - maxCutoffTime_));
            } else {
                return discountFunction(x, t);
            }
        }

        //! rerun every time instruments/referenceDate changes
        protected void init() {

            if (curve_.maxEvaluations_ == 0)
                return; // we can skip the rest

            // yield conventions
            DayCounter yieldDC = curve_.dayCounter();
            Compounding yieldComp = Compounding.Compounded;
            Frequency yieldFreq = Frequency.ANNUAL;

            int n = curve_.bondHelpers_.size();
            costFunction_ = new FittingCost(this);

            for (BondHelper bondHelper : curve_.bondHelpers_) {
                bondHelper.setTermStructure(curve_);
            }

            if (calculateWeights_) {
                if (weights_.size() == 0)
                    weights_ = new Array(n);

                double squaredSum = 0.0;
                for (int i = 0; i < curve_.bondHelpers_.size(); ++i) {
                    BondHelper helper = curve_.bondHelpers_.get(i);
                    Bond bond = helper.bond();

                    double amount = helper.quote().getValue().value();
                    Bond.Price price = new Bond.Price(amount,
                            helper.priceType());

                    Date bondSettlement = bond.settlementDate();
                    double ytm = BondFunctions.yield(bond, price,
                            yieldDC, yieldComp, yieldFreq,
                            bondSettlement);

                    double dur = BondFunctions.duration(bond, ytm,
                            yieldDC, yieldComp, yieldFreq,
                            Duration.Type.Modified,
                            bondSettlement);
                    weights_.set(i, 1.0 / dur);
                    squaredSum += weights_.get(i) * weights_.get(i);
                }
                weights_ = weights_.div(Math.sqrt(squaredSum));
            }

            QL_REQUIRE(weights_.size() == n,
                    "Given weights do not cover all boostrapping helpers");

            if (l2_.size() != 0) {
                QL_REQUIRE(l2_.size() == size(),
                        "Given penalty factors do not cover all parameters");

                QL_REQUIRE(curve_.guessSolution_.size() != 0,
                        "L2 penalty requires a guess");
            }
        }

        //! discount function called by FittedBondDiscountCurve
        protected abstract double discountFunction(Array x, double t);

        // curve optimization called here- adjust optimization parameters here
        private void calculate() {

            if (curve_.maxEvaluations_ == 0) {
                // Don't calculate, simply use the given parameters to
                // provide a fitted curve.

                QL_REQUIRE(curve_.guessSolution_.size() == size(),
                        "wrong number of parameters");

                solution_ = new Array(curve_.guessSolution_);

                numberOfIterations_ = 0;
                costValue_ = MathUtils.NULL_REAL;
                errorCode_ = EndCriteria.Type.None;

                return;
            }

            FittingCost costFunction = (FittingCost) costFunction_;

            // start with the guess solution, if it exists
            Array x = new Array(size(), 0.0);
            if (curve_.guessSolution_.size() != 0) {
                QL_REQUIRE(curve_.guessSolution_.size() == size(),
                        "wrong size for guess");
                x = new Array(curve_.guessSolution_);
            }

            // workaround for backwards compatibility
            OptimizationMethod optimization = optimizationMethod_;
            if (optimization == null) {
                optimization = new Simplex(curve_.simplexLambda_);
            }
            Problem problem = new Problem(costFunction, constraint_, x);

            double rootEpsilon = curve_.accuracy_;
            double functionEpsilon = curve_.accuracy_;
            double gradientNormEpsilon = curve_.accuracy_;

            EndCriteria endCriteria = new EndCriteria(
                    curve_.maxEvaluations_,
                    curve_.maxStationaryStateIterations_,
                    rootEpsilon,
                    functionEpsilon,
                    gradientNormEpsilon);

            errorCode_ = optimization.minimize(problem, endCriteria);
            solution_ = problem.currentValue();

            numberOfIterations_ = problem.functionEvaluation();
            costValue_ = problem.functionValue();

            // save the results as the guess solution, in case of recalculation
            curve_.guessSolution_ = new Array(solution_);
        }

        private static class FittingCost extends CostFunction {
            private final FittingMethod fittingMethod_;

            FittingCost(FittingMethod fittingMethod) {
                fittingMethod_ = fittingMethod;
            }

            @Override
            public double value(Array x) {
                double squaredError = 0.0;
                Array vals = values(x);
                for (int i = 0; i < vals.size(); ++i) {
                    squaredError += vals.get(i);
                }
                return squaredError;
            }

            @Override
            public Array values(Array x) {
                int n = fittingMethod_.curve_.bondHelpers_.size();
                int N = fittingMethod_.l2_.size();

                // set solution so that the curve represents the current trial
                // the final solution is set in FittingMethod.calculate() later
                fittingMethod_.solution_ = new Array(x);

                Array values = new Array(n + N);
                for (int i = 0; i < n; ++i) {
                    BondHelper helper =
                            fittingMethod_.curve_.bondHelpers_.get(i);
                    double weightedError =
                            fittingMethod_.weights_.get(i)
                                    * helper.quoteError();
                    values.set(i, weightedError * weightedError);
                }

                if (N != 0) {
                    for (int i = 0; i < N; ++i) {
                        double error = x.get(i)
                                - fittingMethod_.curve_.guessSolution_.get(i);
                        values.set(i + n,
                                fittingMethod_.l2_.get(i) * error * error);
                    }
                }
                return values;
            }
        }
    }
}
