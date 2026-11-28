package jquant.instruments;

import jquant.CashFlow;
import jquant.Handle;
import jquant.Instrument;
import jquant.PricingEngine;
import jquant.Protection;
import jquant.Quote;
import jquant.Settings;
import jquant.cashflows.FixedRateCoupon;
import jquant.cashflows.FixedRateLeg;
import jquant.cashflows.SimpleCashFlow;
import jquant.math.Function;
import jquant.math.solvers1d.Brent;
import jquant.patterns.Observable;
import jquant.patterns.ObservableSettings;
import jquant.patterns.Observer;
import jquant.pricingengines.credit.IsdaCdsEngine;
import jquant.pricingengines.credit.MidPointCdsEngine;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.DefaultProbabilityTermStructure;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.credit.FlatHazardRate;
import jquant.time.BusinessDayConvention;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.DayCounter;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import jquant.time.calendars.WeekendsOnly;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Credit default swap.
 *
 * <p>Port of {@code ql/instruments/creditdefaultswap.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/creditdefaultswap.hpp
 */
public class CreditDefaultSwap extends Instrument {
    public enum PricingModel {
        Midpoint,
        ISDA
    }

    private Protection.Side side_;
    private double notional_;
    private Double upfront_;
    private double runningSpread_;
    private boolean settlesAccrual_;
    private boolean paysAtDefaultTime_;
    private Claim claim_;
    private List<CashFlow> leg_;
    private SimpleCashFlow upfrontPayment_;
    private SimpleCashFlow accrualRebate_;
    private Date protectionStart_;
    private Date tradeDate_;
    private int cashSettlementDays_;
    private Date maturity_;

    // results
    private double fairUpfront_ = Double.NaN;
    private double fairSpread_ = Double.NaN;
    private double couponLegBPS_ = Double.NaN;
    private double couponLegNPV_ = Double.NaN;
    private double upfrontBPS_ = Double.NaN;
    private double upfrontNPV_ = Double.NaN;
    private double defaultLegNPV_ = Double.NaN;
    private double accrualRebateNPV_ = Double.NaN;

    /*! \name Constructors */

    //! CDS quoted as running-spread only
    public CreditDefaultSwap(Protection.Side side,
                             double notional,
                             double spread,
                             Schedule schedule,
                             BusinessDayConvention paymentConvention,
                             DayCounter dayCounter) {
        this(side, notional, spread, schedule, paymentConvention, dayCounter,
                true, true);
    }

    public CreditDefaultSwap(Protection.Side side,
                             double notional,
                             double spread,
                             Schedule schedule,
                             BusinessDayConvention paymentConvention,
                             DayCounter dayCounter,
                             boolean settlesAccrual) {
        this(side, notional, spread, schedule, paymentConvention, dayCounter,
                settlesAccrual, true);
    }

    public CreditDefaultSwap(Protection.Side side,
                             double notional,
                             double spread,
                             Schedule schedule,
                             BusinessDayConvention paymentConvention,
                             DayCounter dayCounter,
                             boolean settlesAccrual,
                             boolean paysAtDefaultTime) {
        this(side, notional, spread, schedule, paymentConvention, dayCounter,
                settlesAccrual, paysAtDefaultTime, new Date(), null,
                new DayCounter(), true, new Date(), 3);
    }

    public CreditDefaultSwap(Protection.Side side,
                             double notional,
                             double spread,
                             Schedule schedule,
                             BusinessDayConvention paymentConvention,
                             DayCounter dayCounter,
                             boolean settlesAccrual,
                             boolean paysAtDefaultTime,
                             Date protectionStart,
                             Claim claim,
                             DayCounter lastPeriodDayCounter,
                             boolean rebatesAccrual,
                             Date tradeDate,
                             int cashSettlementDays) {
        side_ = side;
        notional_ = notional;
        upfront_ = null;
        runningSpread_ = spread;
        settlesAccrual_ = settlesAccrual;
        paysAtDefaultTime_ = paysAtDefaultTime;
        claim_ = claim;
        protectionStart_ = (protectionStart == null
                || protectionStart.serialNumber() == 0)
                ? schedule.date(0) : protectionStart.copy();
        tradeDate_ = tradeDate != null ? tradeDate.copy() : new Date();
        cashSettlementDays_ = cashSettlementDays;
        init(schedule, paymentConvention, dayCounter,
                lastPeriodDayCounter != null ? lastPeriodDayCounter : new DayCounter(),
                rebatesAccrual, new Date());
    }

    //! CDS quoted as upfront and running spread
    public CreditDefaultSwap(Protection.Side side,
                             double notional,
                             double upfront,
                             double spread,
                             Schedule schedule,
                             BusinessDayConvention paymentConvention,
                             DayCounter dayCounter,
                             boolean settlesAccrual,
                             boolean paysAtDefaultTime) {
        this(side, notional, upfront, spread, schedule, paymentConvention,
                dayCounter, settlesAccrual, paysAtDefaultTime, new Date(),
                new Date(), null, new DayCounter(), true, new Date(), 3);
    }

    public CreditDefaultSwap(Protection.Side side,
                             double notional,
                             double upfront,
                             double spread,
                             Schedule schedule,
                             BusinessDayConvention paymentConvention,
                             DayCounter dayCounter,
                             boolean settlesAccrual,
                             boolean paysAtDefaultTime,
                             Date protectionStart,
                             Date upfrontDate,
                             Claim claim,
                             DayCounter lastPeriodDayCounter,
                             boolean rebatesAccrual,
                             Date tradeDate,
                             int cashSettlementDays) {
        side_ = side;
        notional_ = notional;
        upfront_ = upfront;
        runningSpread_ = spread;
        settlesAccrual_ = settlesAccrual;
        paysAtDefaultTime_ = paysAtDefaultTime;
        claim_ = claim;
        protectionStart_ = (protectionStart == null
                || protectionStart.serialNumber() == 0)
                ? schedule.date(0) : protectionStart.copy();
        tradeDate_ = tradeDate != null ? tradeDate.copy() : new Date();
        cashSettlementDays_ = cashSettlementDays;
        init(schedule, paymentConvention, dayCounter,
                lastPeriodDayCounter != null ? lastPeriodDayCounter : new DayCounter(),
                rebatesAccrual, upfrontDate != null ? upfrontDate : new Date());
    }

    private void init(Schedule schedule,
                      BusinessDayConvention paymentConvention,
                      DayCounter dayCounter,
                      DayCounter lastPeriodDayCounter,
                      boolean rebatesAccrual,
                      Date upfrontDate) {
        QL_REQUIRE(!schedule.empty(),
                "CreditDefaultSwap needs a non-empty schedule.");

        boolean postBigBang = false;
        if (schedule.hasRule()) {
            DateGenerationRule rule = schedule.rule();
            postBigBang = rule == DateGenerationRule.CDS
                    || rule == DateGenerationRule.CDS2015;
        }

        if (!postBigBang) {
            QL_REQUIRE(TimeUtils.leq(protectionStart_, schedule.date(0)),
                    "protection can not start after accrual");
        }

        leg_ = new FixedRateLeg(schedule)
                .withNotionals(notional_)
                .withCouponRates(runningSpread_, dayCounter)
                .withPaymentAdjustment(paymentConvention)
                .withLastPeriodDayCounter(lastPeriodDayCounter)
                .leg();

        // Deduce the trade date if not given.
        if (isNullDate(tradeDate_)) {
            if (postBigBang) {
                tradeDate_ = protectionStart_.copy();
            } else {
                tradeDate_ = isNullDate(protectionStart_)
                        ? new Date() : protectionStart_.substract(1);
            }
        }

        // Deduce the cash settlement date if not given.
        Date effectiveUpfrontDate = upfrontDate;
        if (isNullDate(effectiveUpfrontDate)) {
            if (isNullDate(tradeDate_))
                effectiveUpfrontDate = new Date();
            else
                effectiveUpfrontDate = schedule.calendar().advance(tradeDate_,
                        cashSettlementDays_, TimeUnit.DAYS, paymentConvention);
        }
        QL_REQUIRE(TimeUtils.geq(effectiveUpfrontDate, protectionStart_),
                "The cash settlement date must not be before the protection start date.");

        // Create the upfront payment, if one is provided.
        double upfrontAmount = 0.0;
        if (upfront_ != null)
            upfrontAmount = upfront_ * notional_;
        upfrontPayment_ = new SimpleCashFlow(upfrontAmount, effectiveUpfrontDate);

        // Set the maturity date.
        maturity_ = schedule.dates().get(schedule.dates().size() - 1);

        // Deal with the accrual rebate. We use the standard conventions for
        // accrual calculation introduced with the CDS Big Bang in 2009.
        if (rebatesAccrual) {
            double rebateAmount = 0.0;
            Date refDate = tradeDate_.add(1);

            if (TimeUtils.geq(tradeDate_, schedule.dates().get(0))) {
                for (int i = 0; i < leg_.size(); ++i) {
                    CashFlow cf = leg_.get(i);
                    if (TimeUtils.greater(refDate, cf.date())) {
                        // This coupon is in the past; check the next one
                        continue;
                    } else if (TimeUtils.equals(refDate, cf.date())) {
                        // This coupon pays at the reference date.
                        if (i < leg_.size() - 1)
                            rebateAmount = 0.0;
                        else {
                            // On last coupon
                            FixedRateCoupon frc = (FixedRateCoupon) cf;
                            rebateAmount = frc.amount();
                        }
                        break;
                    } else {
                        // This coupon pays in the future, and is the first
                        // coupon to do so (since they're sorted).
                        FixedRateCoupon frc = (FixedRateCoupon) cf;
                        rebateAmount = frc.accruedAmount(refDate);
                        break;
                    }
                }
            }

            accrualRebate_ = new SimpleCashFlow(rebateAmount, effectiveUpfrontDate);
        }

        if (claim_ == null)
            claim_ = new FaceValueClaim();
        registerWith(claim_);
    }

    private static boolean isNullDate(Date d) {
        return d == null || d.serialNumber() == 0;
    }

    /*! \name Instrument interface */

    @Override
    public boolean isExpired() {
        for (int i = leg_.size() - 1; i >= 0; --i) {
            if (!leg_.get(i).hasOccurred())
                return false;
        }
        return true;
    }

    @Override
    public void setupArguments(PricingEngine.arguments args) {
        QL_REQUIRE(args instanceof arguments, "wrong argument type");
        arguments arguments = (arguments) args;

        arguments.side = side_;
        arguments.notional = notional_;
        arguments.leg = new ArrayList<>(leg_);
        arguments.upfrontPayment = upfrontPayment_;
        arguments.accrualRebate = accrualRebate_;
        arguments.settlesAccrual = settlesAccrual_;
        arguments.paysAtDefaultTime = paysAtDefaultTime_;
        arguments.claim = claim_;
        arguments.upfront = upfront_;
        arguments.spread = runningSpread_;
        arguments.protectionStart = protectionStart_.copy();
        arguments.maturity = maturity_.copy();
    }

    @Override
    public void fetchResults(PricingEngine.results r) {
        super.fetchResults(r);

        QL_REQUIRE(r instanceof results, "wrong result type");
        results results = (results) r;

        fairSpread_ = results.fairSpread;
        fairUpfront_ = results.fairUpfront;
        couponLegBPS_ = results.couponLegBPS;
        couponLegNPV_ = results.couponLegNPV;
        defaultLegNPV_ = results.defaultLegNPV;
        upfrontNPV_ = results.upfrontNPV;
        upfrontBPS_ = results.upfrontBPS;
        accrualRebateNPV_ = results.accrualRebateNPV;
    }

    @Override
    protected void setupExpired() {
        super.setupExpired();
        fairSpread_ = fairUpfront_ = 0.0;
        couponLegBPS_ = upfrontBPS_ = 0.0;
        couponLegNPV_ = defaultLegNPV_ = upfrontNPV_ = 0.0;
    }

    /*! \name Inspectors */

    public Protection.Side side() {
        return side_;
    }

    public double notional() {
        return notional_;
    }

    public double runningSpread() {
        return runningSpread_;
    }

    public Optional<Double> upfront() {
        return Optional.ofNullable(upfront_);
    }

    public boolean settlesAccrual() {
        return settlesAccrual_;
    }

    public boolean paysAtDefaultTime() {
        return paysAtDefaultTime_;
    }

    public List<CashFlow> coupons() {
        return new ArrayList<>(leg_);
    }

    //! The first date for which defaults will trigger the contract
    public Date protectionStartDate() {
        return protectionStart_.copy();
    }

    //! The last date for which defaults will trigger the contract
    public Date protectionEndDate() {
        return ((FixedRateCoupon) leg_.get(leg_.size() - 1)).accrualEndDate();
    }

    public boolean rebatesAccrual() {
        return accrualRebate_ != null;
    }

    public SimpleCashFlow upfrontPayment() {
        return upfrontPayment_;
    }

    public SimpleCashFlow accrualRebate() {
        return accrualRebate_;
    }

    public Date tradeDate() {
        return tradeDate_.copy();
    }

    public int cashSettlementDays() {
        return cashSettlementDays_;
    }

    /*! \name Results */

    public double fairUpfront() {
        calculate();
        QL_REQUIRE(!Double.isNaN(fairUpfront_), "fair upfront not available");
        return fairUpfront_;
    }

    public double fairSpread() {
        calculate();
        QL_REQUIRE(!Double.isNaN(fairSpread_), "fair spread not available");
        return fairSpread_;
    }

    public double couponLegBPS() {
        calculate();
        QL_REQUIRE(!Double.isNaN(couponLegBPS_), "coupon-leg BPS not available");
        return couponLegBPS_;
    }

    public double couponLegNPV() {
        calculate();
        QL_REQUIRE(!Double.isNaN(couponLegNPV_), "coupon-leg NPV not available");
        return couponLegNPV_;
    }

    public double defaultLegNPV() {
        calculate();
        QL_REQUIRE(!Double.isNaN(defaultLegNPV_), "default-leg NPV not available");
        return defaultLegNPV_;
    }

    public double upfrontNPV() {
        calculate();
        QL_REQUIRE(!Double.isNaN(upfrontNPV_), "upfront NPV not available");
        return upfrontNPV_;
    }

    public double upfrontBPS() {
        calculate();
        QL_REQUIRE(!Double.isNaN(upfrontBPS_), "upfront BPS not available");
        return upfrontBPS_;
    }

    public double accrualRebateNPV() {
        calculate();
        QL_REQUIRE(!Double.isNaN(accrualRebateNPV_),
                "accrual Rebate NPV not available");
        return accrualRebateNPV_;
    }

    /*! \name Implied hazard rate / conventional spread */

    private static final class ObjectiveFunction implements Function {
        private final double target_;
        private final SimpleQuote quote_;
        private final PricingEngine engine_;
        private final results results_;

        ObjectiveFunction(double target, SimpleQuote quote,
                          PricingEngine engine, results results) {
            target_ = target;
            quote_ = quote;
            engine_ = engine;
            results_ = results;
        }

        @Override
        public double value(double guess) {
            quote_.setValue(guess);
            engine_.calculate();
            return results_.value - target_;
        }
    }

    public double impliedHazardRate(double targetNPV,
                                    Handle<YieldTermStructure> discountCurve,
                                    DayCounter dayCounter,
                                    double recoveryRate,
                                    double accuracy,
                                    PricingModel model) {
        SimpleQuote flatRate = new SimpleQuote(0.0);

        Handle<DefaultProbabilityTermStructure> probability =
                new Handle<>(new FlatHazardRate(0, new WeekendsOnly(),
                        new Handle<Quote>(flatRate, true), dayCounter), true);

        PricingEngine engine;
        switch (model) {
            case Midpoint:
                engine = new MidPointCdsEngine(probability, recoveryRate,
                        discountCurve);
                break;
            case ISDA:
                engine = new IsdaCdsEngine(probability, recoveryRate,
                        discountCurve, null, IsdaCdsEngine.NumericalFix.Taylor,
                        IsdaCdsEngine.AccrualBias.HalfDayBias,
                        IsdaCdsEngine.ForwardsInCouponPeriod.Piecewise);
                break;
            default:
                QL_FAIL("unknown CDS pricing model: " + model);
                return 0.0;
        }

        setupArguments(engine.getArguments());
        results results = (results) engine.getResults();

        ObjectiveFunction f = new ObjectiveFunction(targetNPV, flatRate,
                engine, results);
        // very close guess if targetNPV = 0.
        double guess = runningSpread_ / (1 - recoveryRate) * 365.0 / 360.0;
        double step = 0.1 * guess;
        return new Brent().solve(f, accuracy, guess, step);
    }

    public double impliedHazardRate(double targetNPV,
                                    Handle<YieldTermStructure> discountCurve,
                                    DayCounter dayCounter,
                                    double recoveryRate) {
        return impliedHazardRate(targetNPV, discountCurve, dayCounter,
                recoveryRate, 1.0e-8, PricingModel.Midpoint);
    }

    public double conventionalSpread(double conventionalRecovery,
                                     Handle<YieldTermStructure> discountCurve,
                                     DayCounter dayCounter,
                                     PricingModel model) {
        SimpleQuote flatRate = new SimpleQuote(0.0);

        Handle<DefaultProbabilityTermStructure> probability =
                new Handle<>(new FlatHazardRate(0, new WeekendsOnly(),
                        new Handle<Quote>(flatRate, true), dayCounter), true);

        PricingEngine engine;
        switch (model) {
            case Midpoint:
                engine = new MidPointCdsEngine(probability, conventionalRecovery,
                        discountCurve);
                break;
            case ISDA:
                engine = new IsdaCdsEngine(probability, conventionalRecovery,
                        discountCurve, null, IsdaCdsEngine.NumericalFix.Taylor,
                        IsdaCdsEngine.AccrualBias.HalfDayBias,
                        IsdaCdsEngine.ForwardsInCouponPeriod.Piecewise);
                break;
            default:
                QL_FAIL("unknown CDS pricing model: " + model);
                return 0.0;
        }

        setupArguments(engine.getArguments());
        results results = (results) engine.getResults();

        ObjectiveFunction f = new ObjectiveFunction(0.0, flatRate, engine, results);
        double guess = runningSpread_ / (1 - conventionalRecovery) * 365.0 / 360.0;
        double step = guess * 0.1;

        new Brent().solve(f, 1e-9, guess, step);
        return results.fairSpread;
    }

    public double conventionalSpread(double conventionalRecovery,
                                     Handle<YieldTermStructure> discountCurve,
                                     DayCounter dayCounter) {
        return conventionalSpread(conventionalRecovery, discountCurve,
                dayCounter, PricingModel.Midpoint);
    }

    /**
     * Standard CDS maturity for a trade date and tenor, as the official free
     * function {@code cdsMaturity}.
     */
    public static Date cdsMaturity(Date tradeDate, Period tenor,
                                   DateGenerationRule rule) {
        QL_REQUIRE(rule == DateGenerationRule.CDS2015
                        || rule == DateGenerationRule.CDS
                        || rule == DateGenerationRule.OLD_CDS,
                "cdsMaturity should only be used with date generation rule "
                        + "CDS2015, CDS or OldCDS");

        QL_REQUIRE(tenor.units() == TimeUnit.YEARS
                        || (tenor.units() == TimeUnit.MONTHS
                        && tenor.length() % 3 == 0),
                "cdsMaturity expects a tenor that is a multiple of 3 months.");

        if (rule == DateGenerationRule.OLD_CDS) {
            QL_REQUIRE(tenor.length() != 0,
                    "A tenor of 0M is not supported for OldCDS.");
        }

        Date anchorDate = TimeUtils.previousTwentieth(tradeDate, rule);
        if (rule == DateGenerationRule.CDS2015
                && (TimeUtils.equals(anchorDate,
                        new Date(20, Month.DECEMBER, anchorDate.year()))
                || TimeUtils.equals(anchorDate,
                        new Date(20, Month.JUNE, anchorDate.year())))) {
            if (tenor.length() == 0) {
                return new Date();
            } else {
                anchorDate = anchorDate.substract(new Period(3, TimeUnit.MONTHS));
            }
        }

        Date maturity = anchorDate.add(tenor)
                .add(new Period(3, TimeUnit.MONTHS));
        QL_REQUIRE(TimeUtils.greater(maturity, tradeDate),
                "error calculating CDS maturity. Tenor is " + tenor
                        + ", trade date is " + tradeDate
                        + " generating a maturity of " + maturity
                        + " <= trade date.");

        return maturity;
    }

    /*! \name Argument / result / engine structures */

    public static class arguments implements PricingEngine.arguments {
        public Protection.Side side;
        public double notional = Double.NaN;
        public Double upfront;
        public double spread = Double.NaN;
        public List<CashFlow> leg = new ArrayList<>();
        // if not initialized by constructors means theres no flows.
        public SimpleCashFlow upfrontPayment;
        public SimpleCashFlow accrualRebate;
        public boolean settlesAccrual;
        public boolean paysAtDefaultTime;
        public Claim claim;
        public Date protectionStart = new Date();
        public Date maturity = new Date();

        @Override
        public void validate() {
            QL_REQUIRE(side != null, "side not set");
            QL_REQUIRE(!Double.isNaN(notional), "notional not set");
            QL_REQUIRE(notional != 0.0, "null notional set");
            QL_REQUIRE(!Double.isNaN(spread), "spread not set");
            QL_REQUIRE(!leg.isEmpty(), "coupons not set");
            QL_REQUIRE(upfrontPayment != null, "upfront payment not set");
            QL_REQUIRE(claim != null, "claim not set");
            QL_REQUIRE(TimeUtils.neq(protectionStart, new Date()),
                    "protection start date not set");
            QL_REQUIRE(TimeUtils.neq(maturity, new Date()),
                    "maturity date not set");
        }
    }

    public static class results extends Instrument.results {
        public double fairSpread = Double.NaN;
        public double fairUpfront = Double.NaN;
        public double couponLegBPS = Double.NaN;
        public double couponLegNPV = Double.NaN;
        public double defaultLegNPV = Double.NaN;
        public double upfrontBPS = Double.NaN;
        public double upfrontNPV = Double.NaN;
        public double accrualRebateNPV = Double.NaN;

        public results() {
            additionalResults = new java.util.HashMap<>();
        }

        @Override
        public void reset() {
            super.reset();
            fairSpread = Double.NaN;
            fairUpfront = Double.NaN;
            couponLegBPS = Double.NaN;
            couponLegNPV = Double.NaN;
            defaultLegNPV = Double.NaN;
            upfrontBPS = Double.NaN;
            upfrontNPV = Double.NaN;
            accrualRebateNPV = Double.NaN;
        }
    }

    /** Base class for CDS pricing engines, as {@code CreditDefaultSwap::engine}. */
    public static abstract class engine implements PricingEngine {
        // Note: qualify the names explicitly.  Inside this class, the simple
        // names "arguments" and "results" would otherwise resolve to the
        // member types inherited from PricingEngine.
        protected final CreditDefaultSwap.arguments arguments_ =
                new CreditDefaultSwap.arguments();
        protected final CreditDefaultSwap.results results_ =
                new CreditDefaultSwap.results();
        private final Set<Observer> observers_ = new HashSet<>();

        @Override
        public CreditDefaultSwap.arguments getArguments() {
            return arguments_;
        }

        @Override
        public CreditDefaultSwap.results getResults() {
            return results_;
        }

        @Override
        public void reset() {
            results_.reset();
        }

        @Override
        public void registerObserver(Observer observer) {
            observers_.add(observer);
        }

        @Override
        public void unregisterObserver(Observer observer) {
            observers_.remove(observer);
        }

        @Override
        public void notifyObservers() {
            if (!ObservableSettings.getInstance().isUpdatesEnabled()) {
                ObservableSettings.getInstance().registerDeferred(observers_);
            } else {
                for (Observer observer : Set.copyOf(observers_))
                    observer.update();
            }
        }

        protected void registerWithHandle(Observable observable) {
            observable.registerObserver(new Observer() {
                @Override
                public void registerWith(Observable ignored) {
                }

                @Override
                public void unregisterWithAll() {
                }

                @Override
                public void unregisterWith(Observable ignored) {
                }

                @Override
                public void update() {
                    notifyObservers();
                }
            });
        }
    }
}
