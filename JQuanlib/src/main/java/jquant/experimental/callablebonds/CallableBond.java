package jquant.experimental.callablebonds;

import jquant.Compounding;
import jquant.Handle;
import jquant.InterestRate;
import jquant.Instrument;
import jquant.PricingEngine;
import jquant.Quote;
import jquant.CashFlow;
import jquant.cashflows.Coupon;
import jquant.instruments.Bond;
import jquant.instruments.Callability;
import jquant.math.Function;
import jquant.math.solvers1d.Brent;
import jquant.pricingengines.GenericEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Callable bond base class.
 *
 * <p>Ported from QuantLib
 * {@code ql/experimental/callablebonds/callablebond.{hpp,cpp}}.
 * At present only European and Bermudan put/call schedules are supported
 * (no American optionality), as defined by {@link Callability}.
 */
public class CallableBond extends Bond {

    /** Arguments for a callable-bond calculation. */
    public static class arguments extends Bond.arguments {
        public List<Date> couponDates = new ArrayList<>();
        public List<Double> couponAmounts = new ArrayList<>();
        public double faceAmount = Double.NaN;
        /** redemption = face amount * redemption / 100. */
        public double redemption = Double.NaN;
        public Date redemptionDate = new Date();
        public DayCounter paymentDayCounter = new DayCounter();
        public Frequency frequency = Frequency.NO_FREQUENCY;
        public List<Callability> putCallSchedule = new ArrayList<>();
        /** bond full/dirty/cash prices */
        public List<Double> callabilityPrices = new ArrayList<>();
        public List<Date> callabilityDates = new ArrayList<>();
        public List<Callability.Type> callabilityTypes = new ArrayList<>();
        /**
         * Spread to apply to the valuation. This is a continuously compounded
         * rate added to the model. Currently only applied by the
         * TreeCallableFixedRateBondEngine.
         */
        public double spread;

        @Override
        public void validate() {
            QL_REQUIRE(settlementDate != null && TimeUtils.neq(settlementDate, new Date()),
                    "null settlement date");

            QL_REQUIRE(!Double.isNaN(redemption), "null redemption");
            QL_REQUIRE(redemption >= 0.0,
                    "positive redemption required: " + redemption + " not allowed");

            QL_REQUIRE(callabilityDates.size() == callabilityPrices.size(),
                    "different number of callability dates and prices");
            QL_REQUIRE(callabilityDates.size() == callabilityTypes.size(),
                    "different number of callability dates and types");
            QL_REQUIRE(couponDates.size() == couponAmounts.size(),
                    "different number of coupon dates and amounts");
        }
    }

    /** Results for a callable-bond calculation. */
    public static class results extends Bond.results {
        // no extra results set yet
    }

    /** Base class for callable fixed rate bond engines. */
    public abstract static class engine
            extends GenericEngine<CallableBond.arguments, CallableBond.results> {
        protected engine() {
            super(new CallableBond.arguments(), new CallableBond.results());
        }
    }

    protected DayCounter paymentDayCounter_;
    protected Frequency frequency_ = Frequency.NO_FREQUENCY;
    protected List<Callability> putCallSchedule_ = new ArrayList<>();
    protected double faceAmount_;
    // helper class for Black implied volatility calculation
    private final class ImpliedVolHelper implements Function {
        private final PricingEngine engine_;
        private final double targetValue_;
        private final boolean matchNPV_;
        private final SimpleQuote vol_;
        private final CallableBond.results results_;

        ImpliedVolHelper(final CallableBond bond,
                         final Handle<YieldTermStructure> discountCurve,
                         double targetValue,
                         boolean matchNPV) {
            targetValue_ = targetValue;
            matchNPV_ = matchNPV;

            vol_ = new SimpleQuote(0.0);
            engine_ = new BlackCallableFixedRateBondEngine(
                    new Handle<Quote>(vol_, true), discountCurve);

            bond.setupArguments(engine_.getArguments());
            results_ = (CallableBond.results) engine_.getResults();
        }

        @Override
        public double value(double x) {
            vol_.setValue(x);
            engine_.calculate(); // get the Black NPV based on vol x
            double value = matchNPV_ ? results_.value : results_.settlementValue;
            return value - targetValue_;
        }
    }

    // helper class for option adjusted spread calculations
    private final class NPVSpreadHelper implements Function {
        private final CallableBond bond_;
        private final Instrument.results results_;

        NPVSpreadHelper(CallableBond bond) {
            bond_ = bond;
            QL_REQUIRE(bond.engine() != null, "no engine set");
            results_ = (Instrument.results) bond.engine().getResults();
            bond.setupArguments(bond.engine().getArguments());
        }

        @Override
        public double value(double x) {
            CallableBond.arguments args =
                    (CallableBond.arguments) bond_.engine().getArguments();
            // Pops the original value when the function finishes
            double originalSpread = args.spread;
            try {
                args.spread = x;
                bond_.engine().calculate();
                return results_.value;
            } finally {
                args.spread = originalSpread;
            }
        }
    }

    private static final class OASHelper implements Function {
        private final Function npvHelper_;
        private final double targetValue_;

        OASHelper(final Function npvHelper, double targetValue) {
            npvHelper_ = npvHelper;
            targetValue_ = targetValue;
        }

        @Override
        public double value(double x) {
            return targetValue_ - npvHelper_.value(x);
        }
    }

    protected CallableBond(int settlementDays,
                           final Date maturityDate,
                           final jquant.time.Calendar calendar,
                           DayCounter paymentDayCounter,
                           double faceAmount,
                           final Date issueDate,
                           List<Callability> putCallSchedule) {
        super(settlementDays, calendar, issueDate);
        paymentDayCounter_ = paymentDayCounter;
        putCallSchedule_ = putCallSchedule == null
                ? new ArrayList<>() : new ArrayList<>(putCallSchedule);
        faceAmount_ = faceAmount;

        maturityDate_ = maturityDate == null ? new Date() : maturityDate.copy();

        if (!putCallSchedule_.isEmpty()) {
            Date finalOptionDate = Date.minDate();
            for (Callability i : putCallSchedule_) {
                finalOptionDate = TimeUtils.max(finalOptionDate, i.date());
            }
            QL_REQUIRE(TimeUtils.leq(finalOptionDate, maturityDate_),
                    "Bond cannot mature before last call/put date");
        }

        // derived classes must set cashflows_ and frequency_
    }

    //! \name Inspectors
    //@{
    /** Return the bond's put/call schedule. */
    public List<Callability> callability() {
        return new ArrayList<>(putCallSchedule_);
    }
    //@}

    //! \name Calculations
    //@{
    /**
     * Returns the Black implied forward yield volatility.
     *
     * <p>The forward yield volatility, see Hull, Fourth Edition, Chapter 20,
     * pg 536). Relevant only to European put/call schedules.
     */
    public double impliedVolatility(final Bond.Price targetPrice,
                                    final Handle<YieldTermStructure> discountCurve,
                                    double accuracy,
                                    int maxEvaluations,
                                    double minVol,
                                    double maxVol) {
        QL_REQUIRE(!isExpired(), "instrument expired");

        double dirtyTargetPrice;
        switch (targetPrice.type()) {
            case DIRTY:
                dirtyTargetPrice = targetPrice.amount();
                break;
            case CLEAN:
                dirtyTargetPrice = targetPrice.amount() + accruedAmount();
                break;
            default:
                QL_FAIL("unknown price type");
                dirtyTargetPrice = Double.NaN;
        }

        double targetValue = dirtyTargetPrice * faceAmount_ / 100.0;
        double guess = 0.5 * (minVol + maxVol);
        ImpliedVolHelper f = new ImpliedVolHelper(this, discountCurve,
                targetValue, false);
        Brent solver = new Brent();
        solver.setMaxEvaluations(maxEvaluations);
        return solver.solve(f, accuracy, guess, minVol, maxVol);
    }

    /**
     * Calculate the Option Adjusted Spread (OAS).
     *
     * <p>Calculates the spread that needs to be added to the reference curve
     * so that the theoretical model value matches the marketPrice.
     */
    public double OAS(double cleanPrice,
                      final Handle<YieldTermStructure> engineTS,
                      final DayCounter dayCounter,
                      Compounding compounding,
                      Frequency frequency,
                      Date settlementDate,
                      double accuracy,
                      int maxIterations,
                      double guess) {
        if (settlementDate == null || TimeUtils.equals(settlementDate, new Date()))
            settlementDate = settlementDate();

        double dirtyPrice = cleanPrice + accruedAmount(settlementDate);
        dirtyPrice /= 100.0 / notional(settlementDate);

        Function f = new NPVSpreadHelper(this);
        OASHelper obj = new OASHelper(f, dirtyPrice);

        Brent solver = new Brent();
        solver.setMaxEvaluations(maxIterations);

        double step = 0.001;
        double oas = solver.solve(obj, accuracy, guess, step);

        return continuousToConv(oas, this, engineTS, dayCounter,
                compounding, frequency);
    }

    public double OAS(double cleanPrice,
                      final Handle<YieldTermStructure> engineTS,
                      final DayCounter dayCounter,
                      Compounding compounding,
                      Frequency frequency) {
        return OAS(cleanPrice, engineTS, dayCounter, compounding, frequency,
                new Date(), 1.0e-10, 100, 0.0);
    }

    public double OAS(double cleanPrice,
                      final Handle<YieldTermStructure> engineTS,
                      final DayCounter dayCounter,
                      Compounding compounding,
                      Frequency frequency,
                      Date settlementDate) {
        return OAS(cleanPrice, engineTS, dayCounter, compounding, frequency,
                settlementDate, 1.0e-10, 100, 0.0);
    }

    /**
     * Calculate the clean price based on the given option-adjust-spread
     * (oas) over the given yield term structure (engineTS).
     */
    public double cleanPriceOAS(double oas,
                                final Handle<YieldTermStructure> engineTS,
                                final DayCounter dayCounter,
                                Compounding compounding,
                                Frequency frequency,
                                Date settlement) {
        if (settlement == null || TimeUtils.equals(settlement, new Date()))
            settlement = settlementDate();

        oas = convToContinuous(oas, this, engineTS, dayCounter,
                compounding, frequency);

        Function f = new NPVSpreadHelper(this);

        return f.value(oas) * 100.0 / notional(settlement)
                - accruedAmount(settlement);
    }

    public double cleanPriceOAS(double oas,
                                final Handle<YieldTermStructure> engineTS,
                                final DayCounter dayCounter,
                                Compounding compounding,
                                Frequency frequency) {
        return cleanPriceOAS(oas, engineTS, dayCounter, compounding, frequency,
                new Date());
    }

    /**
     * Calculate the effective duration, i.e., the first differential of the
     * dirty price w.r.t. a parallel shift of the yield term structure divided
     * by current dirty price.
     */
    public double effectiveDuration(double oas,
                                    final Handle<YieldTermStructure> engineTS,
                                    final DayCounter dayCounter,
                                    Compounding compounding,
                                    Frequency frequency,
                                    double bump) {
        double P = cleanPriceOAS(oas, engineTS, dayCounter, compounding, frequency);

        double Ppp = cleanPriceOAS(oas + bump, engineTS, dayCounter,
                compounding, frequency);
        double Pmm = cleanPriceOAS(oas - bump, engineTS, dayCounter,
                compounding, frequency);

        double accrued = accruedAmount();
        double dirtyP = P + accrued;

        if (dirtyP == 0.0)
            return 0;
        else
            return (Pmm - Ppp) / (2 * dirtyP * bump);
    }

    /**
     * Calculate the effective convexity, i.e., the second differential of the
     * dirty price w.r.t. a parallel shift of the yield term structure divided
     * by current dirty price.
     */
    public double effectiveConvexity(double oas,
                                     final Handle<YieldTermStructure> engineTS,
                                     final DayCounter dayCounter,
                                     Compounding compounding,
                                     Frequency frequency,
                                     double bump) {
        double P = cleanPriceOAS(oas, engineTS, dayCounter, compounding, frequency);

        double Ppp = cleanPriceOAS(oas + bump, engineTS, dayCounter,
                compounding, frequency);
        double Pmm = cleanPriceOAS(oas - bump, engineTS, dayCounter,
                compounding, frequency);

        double accrued = accruedAmount();
        double dirtyP = P + accrued;

        if (dirtyP == 0.0)
            return 0;
        else
            return (Ppp + Pmm - 2 * P) / (bump * bump * dirtyP);
    }
    //@}

    /* Convert a continuous spread to a conventional spread to a
       reference yield curve. */
    private static double continuousToConv(double oas,
                                           final Bond b,
                                           final Handle<YieldTermStructure> yts,
                                           final DayCounter dayCounter,
                                           Compounding compounding,
                                           Frequency frequency) {
        double zz = yts.currentLink().zeroRate(b.maturityDate(),
                dayCounter, Compounding.Continuous, Frequency.NO_FREQUENCY).rate();
        InterestRate baseRate = new InterestRate(zz, dayCounter,
                Compounding.Continuous, Frequency.NO_FREQUENCY);
        InterestRate spreadedRate = new InterestRate(oas + zz, dayCounter,
                Compounding.Continuous, Frequency.NO_FREQUENCY);
        double br = baseRate.equivalentRate(dayCounter, compounding, frequency,
                yts.currentLink().referenceDate(), b.maturityDate(),
                new Date(), new Date()).rate();
        double sr = spreadedRate.equivalentRate(dayCounter, compounding, frequency,
                yts.currentLink().referenceDate(), b.maturityDate(),
                new Date(), new Date()).rate();
        // Return the spread
        return sr - br;
    }

    /* Convert a conventional spread to a reference yield curve to a
       continuous spread. */
    private static double convToContinuous(double oas,
                                           final Bond b,
                                           final Handle<YieldTermStructure> yts,
                                           final DayCounter dayCounter,
                                           Compounding compounding,
                                           Frequency frequency) {
        double zz = yts.currentLink().zeroRate(b.maturityDate(),
                dayCounter, compounding, frequency).rate();
        InterestRate baseRate = new InterestRate(zz, dayCounter,
                compounding, frequency);

        InterestRate spreadedRate = new InterestRate(oas + zz, dayCounter,
                compounding, frequency);
        double br = baseRate.equivalentRate(dayCounter, Compounding.Continuous,
                Frequency.NO_FREQUENCY,
                yts.currentLink().referenceDate(), b.maturityDate(),
                new Date(), new Date()).rate();
        double sr = spreadedRate.equivalentRate(dayCounter, Compounding.Continuous,
                Frequency.NO_FREQUENCY,
                yts.currentLink().referenceDate(), b.maturityDate(),
                new Date(), new Date()).rate();
        // Return the spread
        return sr - br;
    }

    @Override
    public void setupArguments(PricingEngine.arguments args) {
        super.setupArguments(args);

        QL_REQUIRE(args instanceof CallableBond.arguments, "no arguments given");
        CallableBond.arguments arguments = (CallableBond.arguments) args;

        Date settlement = arguments.settlementDate;

        arguments.faceAmount = faceAmount_;
        arguments.redemption = redemption().amount();
        arguments.redemptionDate = redemption().date();

        List<CashFlow> cfs = cashflows();

        arguments.couponDates.clear();
        arguments.couponAmounts.clear();

        for (int i = 0; i < cfs.size() - 1; i++) {
            if (!cfs.get(i).hasOccurred(settlement, Optional.of(false))
                    && !cfs.get(i).tradingExCoupon(settlement)) {
                arguments.couponDates.add(cfs.get(i).date());
                arguments.couponAmounts.add(cfs.get(i).amount());
            }
        }

        arguments.callabilityPrices.clear();
        arguments.callabilityDates.clear();
        arguments.callabilityTypes.clear();

        arguments.paymentDayCounter = paymentDayCounter_;
        arguments.frequency = frequency_;

        arguments.putCallSchedule = putCallSchedule_;
        for (Callability i : putCallSchedule_) {
            if (!i.hasOccurred(settlement, Optional.of(false))) {
                arguments.callabilityDates.add(i.date());
                arguments.callabilityTypes.add(i.type());
                arguments.callabilityPrices.add(i.price().amount());

                if (i.price().type() == Bond.Price.Type.CLEAN) {
                    /* Convert clean call price to dirty using accrued interest
                       at the call date. We ignore ex-coupon conventions here
                       because the call is an issuer action governed by the
                       indenture: the holder receives the call price plus
                       accrued from the last payment date. Using market
                       (ex-coupon) accrued would create an inconsistency with
                       the tree's continuation value, which includes future
                       coupons filtered at the settlement date (see GitHub
                       issue #2236). */
                    Date callDate = i.date();
                    double callAccrued = 0.0;
                    for (CashFlow cf : cashflows_) {
                        if (!cf.hasOccurred(callDate, Optional.of(false))) {
                            if (cf instanceof Coupon coupon) {
                                double acc = coupon.accruedAmount(callDate);
                                if (coupon.tradingExCoupon(callDate))
                                    acc = coupon.amount() + acc;
                                callAccrued = acc / notional(callDate) * 100.0;
                            }
                            break;
                        }
                    }
                    int last = arguments.callabilityPrices.size() - 1;
                    arguments.callabilityPrices.set(last,
                            arguments.callabilityPrices.get(last) + callAccrued);
                }
            }
        }

        arguments.spread = 0.0;
    }
}
