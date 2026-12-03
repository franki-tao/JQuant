package jquant.models.shortrate.onefactormodels;

import jquant.Compounding;
import jquant.Handle;
import jquant.Option;
import jquant.indexes.IborIndex;
import jquant.indexes.SwapIndex;
import jquant.instruments.VanillaSwap;
import jquant.math.Array;
import jquant.math.Matrix;
import jquant.math.integrals.GaussHermiteIntegration;
import jquant.math.interpolations.CubicInterpolation;
import jquant.math.interpolations.FlatExtrapolator;
import jquant.math.optimization.Constraint;
import jquant.math.optimization.EndCriteria;
import jquant.math.optimization.NoConstraint;
import jquant.math.optimization.OptimizationMethod;
import jquant.math.optimization.PositiveConstraint;
import jquant.math.solvers1d.Brent;
import jquant.models.BlackCalibrationHelper;
import jquant.models.CalibratedModel;
import jquant.models.CalibrationHelper;
import jquant.models.ConstantParameter;
import jquant.models.Parameter;
import jquant.models.PiecewiseConstantParameter;
import jquant.processes.MfStateProcess;
import jquant.termstructures.SmileSection;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.volatility.AtmSmileSection;
import jquant.termstructures.volatility.KahaleSmileSection;
import jquant.termstructures.volatility.SabrInterpolatedSmileSection;
import jquant.termstructures.volatility.Sarb;
import jquant.termstructures.volatility.SmileSectionUtils;
import jquant.termstructures.volatility.optionlet.OptionletVolatilityStructure;
import jquant.termstructures.volatility.swaption.SwaptionVolatilityStructure;
import jquant.time.Date;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.Frequency;
import jquant.time.TimeUtils;
import jquant.time.daycounters.Actual365Fixed;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.math.MathUtils.M_1_SQRTPI;
import static jquant.math.MathUtils.M_SQRT2;
import static jquant.math.MathUtils.QL_EPSILON;
import static jquant.math.MathUtils.QL_MAX_INTEGER;
import static jquant.termstructures.volatility.Sarb.VolatilityType.Normal;
import static jquant.termstructures.volatility.Sarb.VolatilityType.ShiftedLognormal;

/**
 * One factor Markov Functional model.
 *
 * <p>Ported from QuantLib
 * {@code ql/models/shortrate/onefactormodels/markovfunctional.hpp/.cpp}.
 *
 * <p>The official class multiply inherits from {@link Gaussian1dModel} and
 * {@link CalibratedModel}. Java has single inheritance, so this class extends
 * {@link Gaussian1dModel} and owns a small {@link CalibratedModelHelper} whose
 * only argument is the volatility parameter. Calibration is delegated to that
 * helper, whose {@code generateArguments()} forwards to this model. All other
 * behaviour follows the official implementation literally, including its
 * messages, typos and numerical parameters.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/models/shortrate/onefactormodels/markovfunctional.hpp
 */
public class MarkovFunctional extends Gaussian1dModel {

    /** Custom smile section: responsible for inverting digital prices. */
    public abstract static class CustomSmileSection extends SmileSection {
        public abstract double inverseDigitalCall(double price, double discount);
    }

    /** Factory for custom smile sections. */
    public interface CustomSmileFactory {
        CustomSmileSection smileSection(SmileSection source, double atm);
    }

    /** Model settings, mirroring the official {@code struct ModelSettings}. */
    public static class ModelSettings {

        public static final int AdjustNone = 0;
        public static final int AdjustDigitals = 1 << 0;
        public static final int AdjustYts = 1 << 1;
        public static final int ExtrapolatePayoffFlat = 1 << 2;
        public static final int NoPayoffExtrapolation = 1 << 3;
        public static final int KahaleSmile = 1 << 4;
        public static final int SmileExponentialExtrapolation = 1 << 5;
        public static final int KahaleInterpolation = 1 << 6;
        public static final int SmileDeleteArbitragePoints = 1 << 7;
        public static final int SabrSmile = 1 << 8;
        public static final int CustomSmile = 1 << 9;

        public ModelSettings() {
            adjustments_ = KahaleSmile | SmileExponentialExtrapolation;
        }

        public ModelSettings(int yGridPoints,
                             double yStdDevs,
                             int gaussHermitePoints,
                             double digitalGap,
                             double marketRateAccuracy,
                             double lowerRateBound,
                             double upperRateBound,
                             int adjustments,
                             List<Double> smileMoneyCheckpoints,
                             CustomSmileFactory customSmileFactory) {
            yGridPoints_ = yGridPoints;
            yStdDevs_ = yStdDevs;
            gaussHermitePoints_ = gaussHermitePoints;
            digitalGap_ = digitalGap;
            marketRateAccuracy_ = marketRateAccuracy;
            lowerRateBound_ = lowerRateBound;
            upperRateBound_ = upperRateBound;
            adjustments_ = adjustments;
            smileMoneynessCheckpoints_ = new ArrayList<>(smileMoneyCheckpoints);
            customSmileFactory_ = customSmileFactory;
        }

        public void validate() {

            if ((adjustments_ & KahaleInterpolation) != 0)
                addAdjustment(KahaleSmile);

            if ((adjustments_ & KahaleSmile) != 0 &&
                    (adjustments_ & SmileDeleteArbitragePoints) != 0) {
                addAdjustment(KahaleInterpolation);
            }

            final int smileTreatments = ((adjustments_ & KahaleSmile) != 0 ? 1 : 0) +
                    ((adjustments_ & SabrSmile) != 0 ? 1 : 0) +
                    ((adjustments_ & CustomSmile) != 0 ? 1 : 0);
            QL_REQUIRE(smileTreatments <= 1,
                    "At most one of KahaleSmile, SabrSmile and CustomSmile "
                            + "can be specified at the same time");
            QL_REQUIRE(yGridPoints_ >= 2, "At least two grid points ("
                    + yGridPoints_
                    + ") for the state process discretization must be given");
            QL_REQUIRE(yStdDevs_ > 0.0,
                    "Multiple of standard deviations covered by state "
                            + "process discretization (" + yStdDevs_ + ") must be positive");
            QL_REQUIRE(gaussHermitePoints_ > 0,
                    "Number of gauss hermite integration points ("
                            + gaussHermitePoints_ + ") must be positive");
            QL_REQUIRE(digitalGap_ > 0.0, "Digital gap ("
                    + digitalGap_ + ") must be positive");
            QL_REQUIRE(marketRateAccuracy_ > 0.0,
                    "Market rate accuracy (" + marketRateAccuracy_
                            + ") must be positive");
            QL_REQUIRE((adjustments_ & KahaleSmile) == 0 || lowerRateBound_ == 0.0,
                    "If Kahale extrapolation is used, the lower rate bound ("
                            + lowerRateBound_ + ") must be zero.");
            QL_REQUIRE(lowerRateBound_ < upperRateBound_,
                    "Lower rate bound (" + lowerRateBound_
                            + ") must be strictly less than upper rate bound ("
                            + upperRateBound_ + ")");
            QL_REQUIRE(((adjustments_ & CustomSmile) == 0) || customSmileFactory_ != null,
                    "missing CustomSmileFactoy");
        }

        public ModelSettings withYGridPoints(int n) {
            yGridPoints_ = n;
            return this;
        }

        public ModelSettings withYStdDevs(double s) {
            yStdDevs_ = s;
            return this;
        }

        public ModelSettings withGaussHermitePoints(int n) {
            gaussHermitePoints_ = n;
            return this;
        }

        public ModelSettings withDigitalGap(double d) {
            digitalGap_ = d;
            return this;
        }

        public ModelSettings withMarketRateAccuracy(double a) {
            marketRateAccuracy_ = a;
            return this;
        }

        public ModelSettings withUpperRateBound(double u) {
            upperRateBound_ = u;
            return this;
        }

        public ModelSettings withLowerRateBound(double l) {
            lowerRateBound_ = l;
            return this;
        }

        public ModelSettings withAdjustments(int a) {
            adjustments_ = a;
            return this;
        }

        public ModelSettings addAdjustment(int a) {
            adjustments_ |= a;
            return this;
        }

        public ModelSettings removeAdjustment(int a) {
            adjustments_ &= ~a;
            return this;
        }

        public ModelSettings withSmileMoneynessCheckpoints(List<Double> m) {
            smileMoneynessCheckpoints_ = new ArrayList<>(m);
            return this;
        }

        public ModelSettings withCustomSmileFactory(CustomSmileFactory f) {
            customSmileFactory_ = f;
            return this;
        }

        public int yGridPoints_ = 64;
        public double yStdDevs_ = 7.0;
        public int gaussHermitePoints_ = 32;
        public double digitalGap_ = 1E-5, marketRateAccuracy_ = 1E-7;
        public double lowerRateBound_ = 0.0, upperRateBound_ = 2.0;
        public int adjustments_;
        public List<Double> smileMoneynessCheckpoints_ = new ArrayList<>();
        public CustomSmileFactory customSmileFactory_;
    }

    /** Calibration point, mirroring the official {@code struct CalibrationPoint}. */
    public static class CalibrationPoint {
        public boolean isCaplet_;
        public Period tenor_;
        public List<Date> paymentDates_ = new ArrayList<>();
        public List<Double> yearFractions_ = new ArrayList<>();
        public double atm_ = Double.NaN;
        public double annuity_ = Double.NaN;
        public SmileSection smileSection_;
        public SmileSection rawSmileSection_;
        public double minRateDigital_ = Double.NaN;
        public double maxRateDigital_ = Double.NaN;
    }

    /** A pair of indices. */
    public static final class IndexPair {
        public final int first;
        public final int second;

        public IndexPair(int first, int second) {
            this.first = first;
            this.second = second;
        }
    }

    /** Model outputs, mirroring the official {@code struct ModelOutputs}. */
    public static class ModelOutputs {
        public boolean dirty_;
        public ModelSettings settings_;
        public List<Date> expiries_ = new ArrayList<>();
        public List<Period> tenors_ = new ArrayList<>();
        public List<Double> atm_ = new ArrayList<>();
        public List<Double> annuity_ = new ArrayList<>();
        public List<Double> adjustmentFactors_ = new ArrayList<>();
        public List<Double> digitalsAdjustmentFactors_ = new ArrayList<>();
        public List<String> messages_ = new ArrayList<>();
        public List<List<Double>> smileStrikes_ = new ArrayList<>();
        public List<List<Double>> marketRawCallPremium_ = new ArrayList<>();
        public List<List<Double>> marketRawPutPremium_ = new ArrayList<>();
        public List<List<Double>> marketCallPremium_ = new ArrayList<>();
        public List<List<Double>> marketPutPremium_ = new ArrayList<>();
        public List<List<Double>> modelCallPremium_ = new ArrayList<>();
        public List<List<Double>> modelPutPremium_ = new ArrayList<>();
        public List<List<Double>> marketVega_ = new ArrayList<>();
        public List<Double> marketZerorate_ = new ArrayList<>();
        public List<Double> modelZerorate_ = new ArrayList<>();

        @Override
        public String toString() {
            return MarkovFunctional.traceToString(this);
        }
    }

    /**
     * The {@link CalibratedModel} part of the official multiple inheritance.
     * Its single argument is {@link #sigma_}; recalibration forwards to the
     * owning model.
     */
    private static final class CalibratedModelHelper extends CalibratedModel {
        private final MarkovFunctional parent_;

        CalibratedModelHelper(MarkovFunctional parent) {
            super(1);
            parent_ = parent;
        }

        void setSigma(Parameter sigma) {
            arguments_.set(0, sigma);
        }

        @Override
        protected void generateArguments() {
            parent_.generateArguments();
        }

        // The outer MarkovFunctional owns the observable/observer wiring;
        // these are intentionally inert for the calibration helper.
        @Override
        public void registerWith(jquant.patterns.Observable observable) {
        }

        @Override
        public void unregisterWith(jquant.patterns.Observable observable) {
        }

        @Override
        public void unregisterWithAll() {
        }

        @Override
        public void registerObserver(jquant.patterns.Observer observer) {
        }

        @Override
        public void unregisterObserver(jquant.patterns.Observer observer) {
        }

        @Override
        public void notifyObservers() {
        }
    }

    private static final class ZeroHelper implements jquant.math.Function {
        private final MarkovFunctional model_;
        private final double marketPrice_;
        private final Date expiry_;
        private final CalibrationPoint p_;

        ZeroHelper(MarkovFunctional model, Date expiry, CalibrationPoint p,
                   double marketPrice) {
            model_ = model;
            marketPrice_ = marketPrice;
            expiry_ = expiry;
            p_ = p;
        }

        @Override
        public double value(double strike) {
            double modelPrice = model_.marketDigitalPrice(expiry_, p_, Option.Type.Call, strike);
            return modelPrice - marketPrice_;
        }
    }

    private final CalibratedModelHelper calibratedModel_;
    private ModelSettings modelSettings_;
    private final ModelOutputs modelOutputs_ = new ModelOutputs();

    private final boolean capletCalibrated_;

    private Matrix discreteNumeraire_;
    private final List<jquant.math.Interpolation> numeraire_ = new ArrayList<>();

    private final Parameter reversion_;
    private Parameter sigma_;

    private final List<Date> volstepdates_;
    private final List<Double> volsteptimes_ = new ArrayList<>();
    private final List<Double> volatilities_;

    private Date numeraireDate_ = new Date();
    private double numeraireTime_;

    private Handle<SwaptionVolatilityStructure> swaptionVol_;
    private Handle<OptionletVolatilityStructure> capletVol_;

    private final List<Date> swaptionExpiries_, capletExpiries_;
    private final List<Period> swaptionTenors_;
    private final SwapIndex swapIndexBase_;
    private IborIndex iborIndex_;

    private final TreeMap<Date, CalibrationPoint> calibrationPoints_ =
            new TreeMap<>(Comparator.comparingInt(Date::serialNumber));
    private final List<Double> times_ = new ArrayList<>();
    private Array y_;

    private Array normalIntegralX_, normalIntegralW_;

    private final List<IndexPair> arbitrageIndices_ = new ArrayList<>();
    private List<IndexPair> forcedArbitrageIndices_ = new ArrayList<>();

    /**
     * Constructor for a swaption smile calibrated model.
     */
    public MarkovFunctional(final Handle<YieldTermStructure> termStructure,
                            final double reversion,
                            final List<Date> volstepdates,
                            final List<Double> volatilities,
                            final Handle<SwaptionVolatilityStructure> swaptionVol,
                            final List<Date> swaptionExpiries,
                            final List<Period> swaptionTenors,
                            final SwapIndex swapIndexBase,
                            final ModelSettings modelSettings) {
        super(termStructure);
        calibratedModel_ = new CalibratedModelHelper(this);
        modelSettings_ = modelSettings != null ? modelSettings : new ModelSettings();
        capletCalibrated_ = false;
        reversion_ = new ConstantParameter(reversion, new NoConstraint());
        volstepdates_ = new ArrayList<>(volstepdates);
        volatilities_ = new ArrayList<>(volatilities);
        swaptionVol_ = swaptionVol;
        swaptionExpiries_ = new ArrayList<>(swaptionExpiries);
        capletExpiries_ = new ArrayList<>();
        swaptionTenors_ = new ArrayList<>(swaptionTenors);
        swapIndexBase_ = swapIndexBase;

        QL_REQUIRE(swapIndexBase_ != null, "null swap index");
        iborIndex_ = swapIndexBase_.iborIndex();
        QL_REQUIRE(iborIndex_ != null, "null ibor index");
        QL_REQUIRE(swaptionExpiries.size() == swaptionTenors.size(),
                "number of swaption expiries ("
                        + swaptionExpiries.size()
                        + ") is differnt from number of swaption tenors ("
                        + swaptionTenors.size() + ")");
        QL_REQUIRE(!swaptionExpiries.isEmpty(),
                "need at least one swaption expiry to calibrate numeraire");
        QL_REQUIRE(!termStructure.empty(),
                "yield term structure handle is empty");
        QL_REQUIRE(!swaptionVol.empty(),
                "swaption volatility structure is empty");
        modelSettings_.validate();
        initialize();
    }

    // default ModelSettings convenience constructor
    public MarkovFunctional(final Handle<YieldTermStructure> termStructure,
                            final double reversion,
                            final List<Date> volstepdates,
                            final List<Double> volatilities,
                            final Handle<SwaptionVolatilityStructure> swaptionVol,
                            final List<Date> swaptionExpiries,
                            final List<Period> swaptionTenors,
                            final SwapIndex swapIndexBase) {
        this(termStructure, reversion, volstepdates, volatilities, swaptionVol,
                swaptionExpiries, swaptionTenors, swapIndexBase, new ModelSettings());
    }

    /**
     * Factory for a caplet smile calibrated model.
     *
     * <p>Java erases the generic {@link Handle} type, so the two official
     * constructors cannot coexist; this one is exposed as a static factory.
     */
    public static MarkovFunctional capletModel(
            final Handle<YieldTermStructure> termStructure,
            final double reversion,
            final List<Date> volstepdates,
            final List<Double> volatilities,
            final Handle<OptionletVolatilityStructure> capletVol,
            final List<Date> capletExpiries,
            final IborIndex iborIndex,
            final ModelSettings modelSettings) {
        return new MarkovFunctional(termStructure, reversion, volstepdates, volatilities,
                capletVol, capletExpiries, iborIndex, modelSettings, true);
    }

    public static MarkovFunctional capletModel(
            final Handle<YieldTermStructure> termStructure,
            final double reversion,
            final List<Date> volstepdates,
            final List<Double> volatilities,
            final Handle<OptionletVolatilityStructure> capletVol,
            final List<Date> capletExpiries,
            final IborIndex iborIndex) {
        return capletModel(termStructure, reversion, volstepdates, volatilities,
                capletVol, capletExpiries, iborIndex, new ModelSettings());
    }

    private MarkovFunctional(final Handle<YieldTermStructure> termStructure,
                             final double reversion,
                             final List<Date> volstepdates,
                             final List<Double> volatilities,
                             final Handle<OptionletVolatilityStructure> capletVol,
                             final List<Date> capletExpiries,
                             final IborIndex iborIndex,
                             final ModelSettings modelSettings,
                             final boolean capletMarker) {
        super(termStructure);
        calibratedModel_ = new CalibratedModelHelper(this);
        modelSettings_ = modelSettings != null ? modelSettings : new ModelSettings();
        capletCalibrated_ = true;
        reversion_ = new ConstantParameter(reversion, new NoConstraint());
        volstepdates_ = new ArrayList<>(volstepdates);
        volatilities_ = new ArrayList<>(volatilities);
        swaptionVol_ = new Handle<>(null, false);
        swaptionExpiries_ = new ArrayList<>();
        capletVol_ = capletVol;
        capletExpiries_ = new ArrayList<>(capletExpiries);
        swaptionTenors_ = new ArrayList<>();
        swapIndexBase_ = null;
        iborIndex_ = iborIndex;

        QL_REQUIRE(iborIndex_ != null, "null ibor index");
        QL_REQUIRE(!capletExpiries.isEmpty(),
                "need at least one caplet expiry to calibrate numeraire");
        QL_REQUIRE(!termStructure.empty(),
                "yield term structure handle is empty");
        QL_REQUIRE(!capletVol.empty(), "caplet volatility structure is empty");
        modelSettings_.validate();
        initialize();
    }

    public ModelSettings modelSettings() {
        return modelSettings_;
    }

    public ModelOutputs modelOutputs() {

        calculate();
        if (modelOutputs_.dirty_) {

            // yield term structure
            modelOutputs_.marketZerorate_.clear();
            modelOutputs_.modelZerorate_.clear();
            for (int i = 1; i < times_.size() - 1; i++) {
                modelOutputs_.marketZerorate_.add(
                        termStructure().currentLink()
                                .zeroRate(times_.get(i), Compounding.Continuous,
                                        Frequency.ANNUAL, false).rate());
                // we need to put a small positive time here since the zerobond
                // implementation optimizes the case t=0.0 then using the
                // initial yts
                modelOutputs_.modelZerorate_.add(
                        -Math.log(zerobond(times_.get(i), 1.0E-10)) / times_.get(i));
            }

            // volatility surface
            modelOutputs_.atm_.clear();
            modelOutputs_.annuity_.clear();
            modelOutputs_.smileStrikes_.clear();
            modelOutputs_.marketCallPremium_.clear();
            modelOutputs_.marketPutPremium_.clear();
            modelOutputs_.modelCallPremium_.clear();
            modelOutputs_.modelPutPremium_.clear();
            modelOutputs_.marketVega_.clear();
            modelOutputs_.marketRawCallPremium_.clear();
            modelOutputs_.marketRawPutPremium_.clear();

            for (Map.Entry<Date, CalibrationPoint> entry : calibrationPoints_.entrySet()) {
                Date expiry = entry.getKey();
                CalibrationPoint p = entry.getValue();
                modelOutputs_.atm_.add(p.atm_);
                modelOutputs_.annuity_.add(p.annuity_);
                SmileSection sec = p.smileSection_;
                SmileSection rawSec = p.rawSmileSection_;
                SmileSectionUtils ssutils = new SmileSectionUtils(sec,
                        modelSettings_.smileMoneynessCheckpoints_, p.atm_);
                double shift = sec.shift();
                List<Double> money = ssutils.moneyGrid();
                List<Double> strikes = new ArrayList<>();
                List<Double> marketCall = new ArrayList<>();
                List<Double> marketPut = new ArrayList<>();
                List<Double> modelCall = new ArrayList<>();
                List<Double> modelPut = new ArrayList<>();
                List<Double> marketVega = new ArrayList<>();
                List<Double> marketRawCall = new ArrayList<>();
                List<Double> marketRawPut = new ArrayList<>();
                for (int j = 0; j < money.size(); j++) {
                    strikes.add(sec.volatilityType() == Normal
                            ? p.atm_ + money.get(j)
                            : money.get(j) * (p.atm_ + shift) - shift);
                    try {
                        marketRawCall.add(rawSec.optionPrice(
                                strikes.get(j), Option.Type.Call, p.annuity_));
                        marketRawPut.add(rawSec.optionPrice(
                                strikes.get(j), Option.Type.Put, p.annuity_));
                    } catch (RuntimeException e) {
                        // the smile section might not be able to output an
                        // option price because it has no atm level
                        marketRawCall.add(0.0);
                        marketRawPut.add(0.0);
                    }
                    marketCall.add(sec.optionPrice(strikes.get(j), Option.Type.Call,
                            p.annuity_));
                    marketPut.add(sec.optionPrice(strikes.get(j), Option.Type.Put,
                            p.annuity_));
                    modelCall.add(p.isCaplet_
                            ? capletPriceInternal(Option.Type.Call, expiry, strikes.get(j),
                            new Date(), 0.0, true, null)
                            : swaptionPriceInternal(Option.Type.Call, expiry,
                            p.tenor_, strikes.get(j), new Date(), 0.0, true, null));
                    modelPut.add(p.isCaplet_
                            ? capletPriceInternal(Option.Type.Put, expiry, strikes.get(j),
                            new Date(), 0.0, true, null)
                            : swaptionPriceInternal(Option.Type.Put, expiry,
                            p.tenor_, strikes.get(j), new Date(), 0.0, true, null));
                    marketVega.add(sec.vega(strikes.get(j), p.annuity_));
                }
                modelOutputs_.smileStrikes_.add(strikes);
                modelOutputs_.marketCallPremium_.add(marketCall);
                modelOutputs_.marketPutPremium_.add(marketPut);
                modelOutputs_.modelCallPremium_.add(modelCall);
                modelOutputs_.modelPutPremium_.add(modelPut);
                modelOutputs_.marketVega_.add(marketVega);
                modelOutputs_.marketRawCallPremium_.add(marketRawCall);
                modelOutputs_.marketRawPutPremium_.add(marketRawPut);
            }

            modelOutputs_.dirty_ = false;
        }

        return modelOutputs_;
    }

    public Date numeraireDate() {
        return numeraireDate_;
    }

    public double numeraireTime() {
        return numeraireTime_;
    }

    public Array volatility() {
        return sigma_.params();
    }

    // returns the indices of the af region from the last smile update
    public List<IndexPair> arbitrageIndices() {
        calculate();
        return arbitrageIndices_;
    }

    // forces the indices of the af region (useful for sensitivity calculation)
    // if an empty vector is given, the dynamic calculation is used again
    public void forceArbitrageIndices(final List<IndexPair> indices) {
        forcedArbitrageIndices_ = new ArrayList<>(indices);
        this.update();
    }

    // Calibration. The official overload accepting
    // vector<shared_ptr<BlackCalibrationHelper>> is subsumed: BlackCalibrationHelper
    // implements CalibrationHelper and Java erases the element type.
    public void calibrate(final List<? extends CalibrationHelper> helpers,
                          final OptimizationMethod method,
                          final EndCriteria endCriteria) {
        calibrate(helpers, method, endCriteria, new Constraint(null),
                new ArrayList<>(), new ArrayList<>());
    }

    public void calibrate(final List<? extends CalibrationHelper> helpers,
                          final OptimizationMethod method,
                          final EndCriteria endCriteria,
                          final Constraint constraint,
                          final List<Double> weights,
                          final List<Boolean> fixParameters) {
        List<CalibrationHelper> tmp = new ArrayList<>(helpers.size());
        tmp.addAll(helpers);
        calibratedModel_.calibrate(tmp, method, endCriteria, constraint, weights,
                fixParameters == null || fixParameters.isEmpty()
                        ? FixedFirstVolatility() : fixParameters);
    }

    private List<Boolean> FixedFirstVolatility() {
        List<Boolean> c = new ArrayList<>(volatilities_.size());
        for (int i = 0; i < volatilities_.size(); i++)
            c.add(false);
        c.set(0, true);
        return c;
    }

    @Override
    public void update() {
        super.update();
    }

    private void initialize() {

        mfMessage("initializing");
        modelOutputs_.dirty_ = true;

        modelOutputs_.settings_ = modelSettings_;

        GaussHermiteIntegration gaussHermite =
                new GaussHermiteIntegration(modelSettings_.gaussHermitePoints_);
        normalIntegralX_ = new Array(gaussHermite.x());
        normalIntegralW_ = new Array(gaussHermite.weights());
        for (int i = 0; i < normalIntegralX_.size(); i++) {
            normalIntegralW_.set(i,
                    normalIntegralW_.get(i)
                            * Math.exp(-normalIntegralX_.get(i) * normalIntegralX_.get(i))
                            * M_1_SQRTPI);
            normalIntegralX_.set(i, normalIntegralX_.get(i) * M_SQRT2);
        }

        updateTimes1();

        if (capletCalibrated_) {
            for (Date capletExpiry : capletExpiries_)
                makeCapletCalibrationPoint(capletExpiry);
        } else {
            for (int i = 0; i < swaptionExpiries_.size(); i++)
                makeSwaptionCalibrationPoint(swaptionExpiries_.get(i),
                        swaptionTenors_.get(i));
        }

        boolean done;
        numeraireDate_ = Date.minDate();
        do {
            Date numeraireKnown = numeraireDate_;
            done = true;
            List<Map.Entry<Date, CalibrationPoint>> snapshot =
                    new ArrayList<>(calibrationPoints_.descendingMap().entrySet());
            for (int ii = 0; ii < snapshot.size() && done; ii++) {
                Map.Entry<Date, CalibrationPoint> i = snapshot.get(ii);
                CalibrationPoint p = i.getValue();
                if (p.paymentDates_.get(p.paymentDates_.size() - 1).serialNumber()
                        > numeraireDate_.serialNumber()) {
                    numeraireDate_ = p.paymentDates_.get(p.paymentDates_.size() - 1);
                    numeraireKnown = numeraireDate_;
                    done = ii == 0;
                }
                for (int jj = p.paymentDates_.size() - 1; jj >= 0 && done; jj--) {
                    Date j = p.paymentDates_.get(jj);
                    if (j.serialNumber() < numeraireKnown.serialNumber()) {
                        if (capletCalibrated_) {
                            makeCapletCalibrationPoint(j);
                            done = false;
                            break;
                        } else {
                            int months = Math.max(1,
                                    (int) (((numeraireKnown.serialNumber()
                                            - j.serialNumber()) / 365.25) * 12.0));
                            while (underlyingSwap(swapIndexBase_, j,
                                    new Period(months, TimeUnit.MONTHS))
                                    .maturityDate().serialNumber()
                                    < numeraireKnown.serialNumber())
                                ++months;
                            makeSwaptionCalibrationPoint(j,
                                    new Period(months, TimeUnit.MONTHS));
                            done = false;
                            break;
                        }
                    }
                }
                if (done)
                    numeraireKnown = i.getKey();
            }
        } while (!done);

        updateTimes2();

        sigma_ = new PiecewiseConstantParameter(volsteptimes_,
                new PositiveConstraint());
        for (int i = 0; i < sigma_.size(); i++)
            sigma_.setParam(i, volatilities_.get(i));
        calibratedModel_.setSigma(sigma_);

        stateProcess_ = new MfStateProcess(
                reversion_.params().get(0),
                arrayOf(volsteptimes_), sigma_.params());

        y_ = yGrid(modelSettings_.yStdDevs_, modelSettings_.yGridPoints_);

        discreteNumeraire_ = new Matrix(times_.size(),
                2 * modelSettings_.yGridPoints_ + 1, 1.0);
        for (int i = 0; i < times_.size(); i++)
            numeraire_.add(makeNumeraireInterpolation(i));

        registerWith(termStructure().get());
        if (swaptionVol_ != null && !swaptionVol_.empty())
            registerWith(swaptionVol_.get());
        if (capletVol_ != null && !capletVol_.empty())
            registerWith(capletVol_.get());
    }

    private jquant.math.Interpolation makeNumeraireInterpolation(int i) {
        double[] x = y_.toArray();
        double[] values = new double[x.length];
        for (int j = 0; j < x.length; j++)
            values[j] = discreteNumeraire_.get(i, j);
        CubicInterpolation cubicInt = new CubicInterpolation(
                x, values,
                CubicInterpolation.DerivativeApprox.Spline, true,
                CubicInterpolation.BoundaryCondition.Lagrange, 0.0,
                CubicInterpolation.BoundaryCondition.Lagrange, 0.0);
        cubicInt.enableExtrapolation();
        FlatExtrapolator numInt = new FlatExtrapolator(cubicInt);
        numInt.enableExtrapolation();
        return numInt;
    }

    private void refreshNumeraire(int i) {
        numeraire_.set(i, makeNumeraireInterpolation(i));
    }

    private static Array arrayOf(final List<Double> values) {
        double[] a = new double[values.size()];
        for (int i = 0; i < values.size(); i++)
            a[i] = values.get(i);
        return new Array(a);
    }

    private void updateTimes() {
        mfMessage("updating times");
        updateTimes1();
        updateTimes2();
    }

    private void updateTimes1() {
        volsteptimes_.clear();
        int j = 0;
        for (Date volstepdate : volstepdates_) {
            volsteptimes_.add(termStructure().currentLink()
                    .timeFromReference(volstepdate));
            if (j == 0)
                QL_REQUIRE(volsteptimes_.get(0) > 0.0,
                        "volsteptimes must be positive (" + volsteptimes_.get(0) + ")");
            else
                QL_REQUIRE(volsteptimes_.get(j) > volsteptimes_.get(j - 1),
                        "volsteptimes must be strictly increasing ("
                                + volsteptimes_.get(j - 1) + "@" + (j - 1) + ", "
                                + volsteptimes_.get(j) + "@" + j + ")");
            ++j;
        }
        if (stateProcess_ != null)
            ((MfStateProcess) stateProcess_).setTimes(arrayOf(volsteptimes_));
    }

    private void updateTimes2() {
        numeraireTime_ = termStructure().currentLink()
                .timeFromReference(numeraireDate_);
        times_.clear();
        times_.add(0.0);
        modelOutputs_.expiries_.clear();
        modelOutputs_.tenors_.clear();
        for (Map.Entry<Date, CalibrationPoint> entry : calibrationPoints_.entrySet()) {
            times_.add(termStructure().currentLink()
                    .timeFromReference(entry.getKey()));
            modelOutputs_.expiries_.add(entry.getKey());
            modelOutputs_.tenors_.add(entry.getValue().tenor_);
        }
        times_.add(numeraireTime_);
        QL_REQUIRE(volatilities_.size() == volsteptimes_.size() + 1,
                "there must be n+1 volatilities ("
                        + volatilities_.size()
                        + ") for n volatility step times ("
                        + volsteptimes_.size() + ")");
    }

    private void makeSwaptionCalibrationPoint(final Date expiry,
                                              final Period tenor) {

        QL_REQUIRE(!calibrationPoints_.containsKey(expiry),
                "swaption expiry ("
                        + expiry
                        + ") occurs more than once in calibration set");

        CalibrationPoint p = new CalibrationPoint();
        p.isCaplet_ = false;
        p.tenor_ = tenor;

        VanillaSwap underlying = underlyingSwap(swapIndexBase_, expiry, tenor);

        Schedule sched = underlying.fixedSchedule();
        jquant.time.Calendar cal = sched.calendar();
        jquant.time.BusinessDayConvention bdc = underlying.paymentConvention();

        for (int k = 1; k < sched.size(); k++) {
            p.yearFractions_.add(
                    swapIndexBase_.dayCounter().yearFraction(
                            k == 1 ? expiry : sched.date(k - 1), sched.date(k)));
            p.paymentDates_.add(cal.adjust(sched.date(k), bdc));
        }
        calibrationPoints_.put(expiry, p);
    }

    private void makeCapletCalibrationPoint(final Date expiry) {

        QL_REQUIRE(!calibrationPoints_.containsKey(expiry),
                "caplet expiry (" + expiry
                        + ") occurs more than once in calibration set");

        CalibrationPoint p = new CalibrationPoint();
        p.isCaplet_ = true;
        p.tenor_ = iborIndex_.tenor();
        Date valueDate = iborIndex_.valueDate(expiry);
        Date endDate = iborIndex_.fixingCalendar().advance(
                valueDate, iborIndex_.tenor(), iborIndex_.businessDayConvention(),
                iborIndex_.endOfMonth());
        // FIXME Here we should use a calculation date calendar ?
        p.paymentDates_.add(endDate);
        p.yearFractions_.add(
                iborIndex_.dayCounter().yearFraction(expiry, endDate));
        // adjust the first period to start on expiry
        calibrationPoints_.put(expiry, p);
    }

    private void updateSmiles() {

        mfMessage("updating smiles");
        modelOutputs_.dirty_ = true;

        arbitrageIndices_.clear();

        int pointIndex = 0;

        for (Map.Entry<Date, CalibrationPoint> entry
                : calibrationPoints_.descendingMap().entrySet()) {

            Date expiry = entry.getKey();
            CalibrationPoint p = entry.getValue();

            SmileSection smileSection;
            if (p.isCaplet_) {
                p.annuity_ = p.yearFractions_.get(0)
                        * termStructure().currentLink()
                        .discount(p.paymentDates_.get(0), true);
                p.atm_ = (termStructure().currentLink().discount(expiry, true)
                        - termStructure().currentLink()
                        .discount(p.paymentDates_.get(0), true))
                        / p.annuity_;
                smileSection = capletVol_.currentLink().smileSection(expiry, true);
            } else {
                double annuity = 0.0;
                for (int k = 0; k < p.paymentDates_.size(); k++)
                    annuity += p.yearFractions_.get(k)
                            * termStructure().currentLink()
                            .discount(p.paymentDates_.get(k), true);
                p.annuity_ = annuity;
                p.atm_ = (termStructure().currentLink().discount(expiry, true)
                        - termStructure().currentLink()
                        .discount(p.paymentDates_.get(p.paymentDates_.size() - 1), true))
                        / annuity;
                smileSection = swaptionVol_.currentLink()
                        .smileSection(expiry, p.tenor_, true);
            }

            p.rawSmileSection_ = AtmSmileSection.of(smileSection, p.atm_);

            int forcedLeftIndex = -1;
            int forcedRightIndex = QL_MAX_INTEGER;
            if (forcedArbitrageIndices_.size() > pointIndex) {
                forcedLeftIndex = forcedArbitrageIndices_.get(pointIndex).first;
                forcedRightIndex = forcedArbitrageIndices_.get(pointIndex).second;
            }

            if ((modelSettings_.adjustments_ & ModelSettings.KahaleSmile) != 0) {

                KahaleSmileSection kahale = new KahaleSmileSection(
                        p.rawSmileSection_, p.atm_,
                        (modelSettings_.adjustments_ &
                                ModelSettings.KahaleInterpolation) != 0,
                        (modelSettings_.adjustments_ &
                                ModelSettings.SmileExponentialExtrapolation) != 0,
                        (modelSettings_.adjustments_ &
                                ModelSettings.SmileDeleteArbitragePoints) != 0,
                        modelSettings_.smileMoneynessCheckpoints_,
                        modelSettings_.digitalGap_,
                        forcedLeftIndex, forcedRightIndex);
                p.smileSection_ = kahale;
                int[] core = kahale.coreIndices();
                arbitrageIndices_.add(new IndexPair(core[0], core[1]));

            } else {

                if ((modelSettings_.adjustments_ & ModelSettings.SabrSmile) != 0) {

                    SmileSectionUtils ssutils = new SmileSectionUtils(
                            p.rawSmileSection_,
                            modelSettings_.smileMoneynessCheckpoints_);
                    List<Double> k = new ArrayList<>(ssutils.strikeGrid());
                    k.remove(0); // the first strike is zero which we do not want
                                 // in the sabr calibration
                    QL_REQUIRE(p.rawSmileSection_.volatilityType() == ShiftedLognormal,
                            "MarkovFunctional: SABR calibration to normal "
                                    + "input volatilities is not supported");
                    QL_REQUIRE(k.size() >= 4,
                            "for sabr calibration at least 4 points are needed (is "
                                    + k.size() + ")");
                    List<Double> v = new ArrayList<>(k.size());
                    for (double j : k)
                        v.add(p.rawSmileSection_.volatility(j));

                    // TODO should we fix beta to avoid numerical instabilities
                    // during calibration ?
                    SabrInterpolatedSmileSection sabrSection =
                            new SabrInterpolatedSmileSection(
                                    expiry, p.atm_, k, false,
                                    p.rawSmileSection_.volatility(p.atm_), v,
                                    0.03, 0.80, 0.50, 0.00, false, false, false, false,
                                    true, null, null, new Actual365Fixed(),
                                    p.rawSmileSection_.shift());

                    // we make the sabr section arbitrage free by superimposing
                    // a kahalesection

                    KahaleSmileSection kahale = new KahaleSmileSection(
                            sabrSection, p.atm_, false,
                            (modelSettings_.adjustments_ &
                                    ModelSettings.SmileExponentialExtrapolation) != 0,
                            (modelSettings_.adjustments_ &
                                    ModelSettings.SmileDeleteArbitragePoints) != 0,
                            modelSettings_.smileMoneynessCheckpoints_,
                            modelSettings_.digitalGap_,
                            forcedLeftIndex, forcedRightIndex);
                    p.smileSection_ = kahale;
                    int[] core = kahale.coreIndices();
                    arbitrageIndices_.add(new IndexPair(core[0], core[1]));

                } else if ((modelSettings_.adjustments_ & ModelSettings.CustomSmile) != 0) {

                    // Custom smile section is af by assumption
                    p.smileSection_ = modelSettings_.customSmileFactory_
                            .smileSection(p.rawSmileSection_, p.atm_);
                    arbitrageIndices_.add(new IndexPair(Integer.MAX_VALUE,
                            Integer.MAX_VALUE));
                } else { // no smile pretreatment

                    p.smileSection_ = p.rawSmileSection_;
                }
            }

            // custom smile will take care of this itself
            if ((modelSettings_.adjustments_ & ModelSettings.CustomSmile) == 0) {
                p.minRateDigital_ = p.smileSection_.digitalOptionPrice(
                        modelSettings_.lowerRateBound_ - p.smileSection_.shift(),
                        Option.Type.Call, p.annuity_, modelSettings_.digitalGap_);
                p.maxRateDigital_ = p.smileSection_.digitalOptionPrice(
                        modelSettings_.upperRateBound_,
                        Option.Type.Call, p.annuity_, modelSettings_.digitalGap_);
            }

            ++pointIndex;
        }
    }

    private void updateNumeraireTabulation() {

        mfMessage("updating numeraire tabulation");
        modelOutputs_.dirty_ = true;

        modelOutputs_.adjustmentFactors_.clear();
        modelOutputs_.digitalsAdjustmentFactors_.clear();

        int idx = times_.size() - 2;

        for (Map.Entry<Date, CalibrationPoint> entry
                : calibrationPoints_.descendingMap().entrySet()) {

            Date expiry = entry.getKey();
            CalibrationPoint p = entry.getValue();

            CustomSmileSection mfSec = null;
            if ((modelSettings_.adjustments_ & ModelSettings.CustomSmile) != 0) {
                mfSec = (CustomSmileSection) p.smileSection_;
                QL_REQUIRE(mfSec != null,
                        "no CustomSmileSection given, this is unexpected...");
            }

            Array discreteDeflatedAnnuities =
                    new Array(y_.size(), 0.0);
            Array deflatedFinalPayments = null;

            double numeraire0 = termStructure().currentLink()
                    .discount(numeraireTime_, true);
            double normalization = termStructure().currentLink()
                    .discount(times_.get(idx), true) / numeraire0;

            for (int k = 0; k < p.paymentDates_.size(); k++) {
                deflatedFinalPayments =
                        deflatedZerobondArray(termStructure().currentLink()
                                .timeFromReference(p.paymentDates_.get(k)),
                                times_.get(idx), y_);
                discreteDeflatedAnnuities = discreteDeflatedAnnuities.add(
                        deflatedFinalPayments.mutiply(p.yearFractions_.get(k)));
            }

            CubicInterpolation deflatedAnnuities = new CubicInterpolation(
                    y_.toArray(), discreteDeflatedAnnuities.toArray(),
                    CubicInterpolation.DerivativeApprox.Spline, true,
                    CubicInterpolation.BoundaryCondition.Lagrange, 0.0,
                    CubicInterpolation.BoundaryCondition.Lagrange, 0.0);
            deflatedAnnuities.enableExtrapolation();

            double digitalsCorrectionFactor = 1.0;
            modelOutputs_.digitalsAdjustmentFactors_.add(0,
                    digitalsCorrectionFactor);

            double digital = 0.0, swapRate, swapRate0;

            for (int c = 0;
                 c == 0 || (c == 1 && ((modelSettings_.adjustments_
                         & ModelSettings.AdjustDigitals) != 0));
                 c++) {

                if (c == 1) {
                    digitalsCorrectionFactor = p.annuity_ / digital;
                    modelOutputs_.digitalsAdjustmentFactors_.set(0,
                            digitalsCorrectionFactor);
                }

                digital = 0.0;
                swapRate0 = modelSettings_.upperRateBound_ / 2.0; // initial guess
                for (int j = y_.size() - 1; j >= 0; j--) {

                    double integral = 0.0;

                    if (j == y_.size() - 1) {
                        if ((modelSettings_.adjustments_ &
                                ModelSettings.NoPayoffExtrapolation) == 0) {
                            if ((modelSettings_.adjustments_ &
                                    ModelSettings.ExtrapolatePayoffFlat) != 0) {
                                integral = gaussianShiftedPolynomialIntegral(
                                        0.0, 0.0, 0.0, 0.0,
                                        discreteDeflatedAnnuities.get(j - 1),
                                        y_.get(j - 1), y_.get(j), 100.0);
                            } else {
                                double ca = deflatedAnnuities.aCoefficients().get(j - 1);
                                double cb = deflatedAnnuities.bCoefficients().get(j - 1);
                                double cc = deflatedAnnuities.cCoefficients().get(j - 1);
                                integral = gaussianShiftedPolynomialIntegral(
                                        0.0, cc, cb, ca,
                                        discreteDeflatedAnnuities.get(j - 1),
                                        y_.get(j - 1), y_.get(j), 100.0);
                            }
                        }
                    } else {
                        double ca = deflatedAnnuities.aCoefficients().get(j);
                        double cb = deflatedAnnuities.bCoefficients().get(j);
                        double cc = deflatedAnnuities.cCoefficients().get(j);
                        integral = gaussianShiftedPolynomialIntegral(
                                0.0, cc, cb, ca, discreteDeflatedAnnuities.get(j),
                                y_.get(j), y_.get(j), y_.get(j + 1));
                    }

                    if (integral < 0) {
                        mfMessage("WARNING: integral for digitalPrice is "
                                + "negative for j=" + j + " (" + integral
                                + ") --- reset it to zero.");
                        integral = 0.0;
                    }

                    digital += integral * numeraire0 * digitalsCorrectionFactor;

                    boolean check = true;
                    if ((modelSettings_.adjustments_ & ModelSettings.CustomSmile) != 0) {
                        swapRate = mfSec.inverseDigitalCall(digital, p.annuity_);
                    } else if (digital >= p.minRateDigital_) {
                        swapRate = modelSettings_.lowerRateBound_
                                - p.rawSmileSection_.shift();
                        check = false;
                    } else if (digital <= p.maxRateDigital_) {
                        swapRate = modelSettings_.upperRateBound_;
                        check = false;
                    } else {
                        swapRate = marketSwapRate(expiry, p, digital, swapRate0,
                                p.rawSmileSection_.shift());
                    }
                    if (check && j < y_.size() - 1 && swapRate > swapRate0) {
                        mfMessage("WARNING: swap rate is decreasing in y for "
                                + "t=" + times_.get(idx) + ", j=" + j
                                + " (y, swap rate) is (" + y_.get(j) + ","
                                + swapRate + ") but for j=" + (j + 1)
                                + " it is (" + y_.get(j + 1) + "," + swapRate0
                                + ") --- reset rate to " + swapRate0
                                + " in node j=" + j);
                        swapRate = swapRate0;
                    }
                    swapRate0 = swapRate;
                    double numeraire =
                            1.0 / Math.max(swapRate * discreteDeflatedAnnuities.get(j)
                                    + deflatedFinalPayments.get(j), 1E-6);
                    discreteNumeraire_.set(idx, j, numeraire * normalization);
                }
            }

            if ((modelSettings_.adjustments_ & ModelSettings.AdjustYts) != 0) {
                refreshNumeraire(idx);
                double modelDeflatedZerobond = deflatedZerobond(times_.get(idx), 0.0);
                double marketDeflatedZerobond = termStructure().currentLink()
                        .discount(times_.get(idx), true)
                        / termStructure().currentLink().discount(numeraireTime_, true);
                for (int j = y_.size() - 1; j >= 0; j--)
                    discreteNumeraire_.set(idx, j,
                            discreteNumeraire_.get(idx, j)
                                    * modelDeflatedZerobond / marketDeflatedZerobond);
                modelOutputs_.adjustmentFactors_.add(0,
                        modelDeflatedZerobond / marketDeflatedZerobond);
            } else {
                modelOutputs_.adjustmentFactors_.add(0, 1.0);
            }

            refreshNumeraire(idx);

            --idx;
        }
    }

    // --- model implementation -------------------------------------------

    private Array numeraireArray(final double t, final Array y) {

        calculate();
        Array res = new Array(y.size(), termStructure().currentLink()
                .discount(numeraireTime_, true));
        if (t < QL_EPSILON)
            return res;

        double inverseNormalization = termStructure().currentLink()
                .discount(numeraireTime_, true)
                / termStructure().currentLink().discount(t, true);

        double tz = Math.min(t, times_.get(times_.size() - 1));
        int i = Math.min(upperBoundRange(times_, times_.size() - 1, t),
                times_.size() - 1);

        double ta = times_.get(i - 1);
        double tb = times_.get(i);
        double dt = tb - ta;

        for (int j = 0; j < y.size(); j++) {
            double na = numeraire_.get(i - 1).value(y.get(j), true);
            double nb = numeraire_.get(i).value(y.get(j), true);
            res.set(j,
                    inverseNormalization / ((tz - ta) / nb + (tb - tz) / na) * dt);
        }

        return res;
    }

    private Array zerobondArray(final double T, final double t, final Array y) {
        return deflatedZerobondArray(T, t, y).multiply(numeraireArray(t, y));
    }

    private Array deflatedZerobondArray(final double T, final double t, final Array y) {

        calculate();

        Array result = new Array(y.size(), 0.0);

        // Gauss Hermite

        double stdDev_0_t = stateProcess_.stdDeviation(0.0, 0.0, t);
        // we use that the standard deviation is independent of $x$ here
        double stdDev_0_T = stateProcess_.stdDeviation(0.0, 0.0, T);
        double stdDev_t_T = stateProcess_.stdDeviation(t, 0.0, T - t);

        for (int j = 0; j < y.size(); j++) {
            Array ya = new Array(modelSettings_.gaussHermitePoints_);
            for (int i = 0; i < modelSettings_.gaussHermitePoints_; i++)
                ya.set(i,
                        (y.get(j) * stdDev_0_t + stdDev_t_T * normalIntegralX_.get(i))
                                / stdDev_0_T);
            Array res = numeraireArray(T, ya);
            for (int i = 0; i < modelSettings_.gaussHermitePoints_; i++)
                result.set(j, result.get(j) + normalIntegralW_.get(i) / res.get(i));
        }

        return result;
    }

    @Override
    protected double numeraireImpl(final double t, final double y,
                                   final Handle<YieldTermStructure> yts) {

        calculate();
        if (t == 0)
            return yts.empty()
                    ? termStructure().currentLink().discount(numeraireTime(), true)
                    : yts.currentLink().discount(numeraireTime());

        Array ya = new Array(1, y);
        return numeraireArray(t, ya).get(0)
                * (yts.empty() ? 1.0
                : (yts.currentLink().discount(numeraireTime())
                / yts.currentLink().discount(t)
                * termStructure().currentLink().discount(t)
                / termStructure().currentLink().discount(numeraireTime())));
    }

    @Override
    protected double zerobondImpl(final double T, final double t, final double y,
                                  final Handle<YieldTermStructure> yts) {

        if (t == 0.0)
            return yts.empty()
                    ? termStructure().currentLink().discount(T, true)
                    : yts.currentLink().discount(T, true);
        Array ya = new Array(1, y);
        return zerobondArray(T, t, ya).get(0)
                * (yts.empty() ? 1.0
                : (yts.currentLink().discount(T) / yts.currentLink().discount(t)
                * termStructure().currentLink().discount(t)
                / termStructure().currentLink().discount(T)));
    }

    private double deflatedZerobond(final double T, final double t, final double y) {
        Array ya = new Array(1, y);
        return deflatedZerobondArray(T, t, ya).get(0);
    }

    private double deflatedZerobond(final double T, final double t) {
        return deflatedZerobond(T, t, 0.0);
    }

    private double marketSwapRate(final Date expiry,
                                  final CalibrationPoint p,
                                  final double digitalPrice,
                                  final double guess,
                                  final double shift) {

        ZeroHelper z = new ZeroHelper(this, expiry, p, digitalPrice);
        Brent b = new Brent();
        return b.solve(z, modelSettings_.marketRateAccuracy_,
                Math.max(Math.min(guess, modelSettings_.upperRateBound_ - 0.00001),
                        modelSettings_.lowerRateBound_ - shift + 0.00001),
                modelSettings_.lowerRateBound_ - shift,
                modelSettings_.upperRateBound_);
    }

    private double marketDigitalPrice(final Date expiry,
                                      final CalibrationPoint p,
                                      final Option.Type type,
                                      final double strike) {
        return p.smileSection_.digitalOptionPrice(strike, type, p.annuity_,
                modelSettings_.digitalGap_);
    }

    private double forwardRateInternal(final Date fixing,
                                       final Date referenceDate,
                                       final double y,
                                       final boolean zeroFixingDays,
                                       IborIndex iborIdx) {

        calculate();

        if (iborIdx == null)
            iborIdx = iborIndex_;

        Date valueDate = zeroFixingDays ? fixing : iborIdx.valueDate(fixing);
        Date endDate = iborIdx.fixingCalendar().advance(
                iborIdx.valueDate(fixing), iborIdx.tenor(),
                iborIdx.businessDayConvention(), iborIdx.endOfMonth());
        double dcf = iborIdx.dayCounter().yearFraction(valueDate, endDate);

        return (zerobond(valueDate, referenceDate, y)
                - zerobond(endDate, referenceDate, y))
                / (dcf * zerobond(endDate, referenceDate, y));
    }

    private double swapRateInternal(final Date fixing,
                                    final Period tenor,
                                    final Date referenceDate,
                                    final double y,
                                    final boolean zeroFixingDays,
                                    SwapIndex swapIdx) {

        calculate();

        if (swapIdx == null)
            swapIdx = swapIndexBase_;
        QL_REQUIRE(swapIdx != null, "No swap index given");

        VanillaSwap underlying = underlyingSwap(swapIdx, fixing, tenor);

        Schedule sched = underlying.fixedSchedule();
        double annuity = swapAnnuityInternal(fixing, tenor, referenceDate, y,
                zeroFixingDays, swapIdx);
        return (zerobond(zeroFixingDays ? fixing : sched.dates().get(0),
                referenceDate, y)
                - zerobond(sched.calendar().adjust(
                        sched.dates().get(sched.dates().size() - 1),
                        underlying.paymentConvention()), referenceDate, y))
                / annuity;
    }

    private double swapAnnuityInternal(final Date fixing,
                                       final Period tenor,
                                       final Date referenceDate,
                                       final double y,
                                       final boolean zeroFixingDays,
                                       SwapIndex swapIdx) {

        calculate();

        if (swapIdx == null)
            swapIdx = swapIndexBase_;
        QL_REQUIRE(swapIdx != null, "No swap index given");

        VanillaSwap underlying = underlyingSwap(swapIdx, fixing, tenor);

        Schedule sched = underlying.fixedSchedule();

        double annuity = 0.0;
        for (int j = 1; j < sched.size(); j++) {
            annuity += zerobond(sched.calendar().adjust(
                            sched.date(j), underlying.paymentConvention()),
                    referenceDate, y)
                    * swapIdx.dayCounter().yearFraction(
                    j == 1 && zeroFixingDays ? fixing : sched.date(j - 1),
                    sched.date(j));
        }
        return annuity;
    }

    private double swaptionPriceInternal(final Option.Type type,
                                         final Date expiry,
                                         final Period tenor,
                                         final double strike,
                                         final Date referenceDate,
                                         final double y,
                                         final boolean zeroFixingDays,
                                         final SwapIndex swapIdx) {

        calculate();

        double fixingTime = termStructure().currentLink().timeFromReference(expiry);
        double referenceTime = TimeUtilsIsEmpty(referenceDate)
                ? 0.0
                : termStructure().currentLink().timeFromReference(referenceDate);

        Array yg = yGrid(modelSettings_.yStdDevs_, modelSettings_.yGridPoints_,
                fixingTime, referenceTime, y);
        Array z = yGrid(modelSettings_.yStdDevs_, modelSettings_.yGridPoints_);
        Array p = new Array(yg.size());

        for (int i = 0; i < yg.size(); i++) {
            double annuity = swapAnnuityInternal(expiry, tenor, expiry, yg.get(i),
                    zeroFixingDays, swapIdx);
            double atm = swapRateInternal(expiry, tenor, expiry, yg.get(i),
                    zeroFixingDays, swapIdx);
            p.set(i, annuity * Math.max((type == Option.Type.Call ? 1.0 : -1.0)
                            * (atm - strike), 0.0)
                    / numeraire(fixingTime, yg.get(i)));
        }

        CubicInterpolation payoff = new CubicInterpolation(
                z.toArray(), p.toArray(),
                CubicInterpolation.DerivativeApprox.Spline, true,
                CubicInterpolation.BoundaryCondition.Lagrange, 0.0,
                CubicInterpolation.BoundaryCondition.Lagrange, 0.0);

        List<Double> linearCoefficients = payoff.aCoefficients();
        List<Double> quadraticCoefficients = payoff.bCoefficients();
        List<Double> cubicCoefficients = payoff.cCoefficients();
        int lastNode = z.size() - 1;
        int lastInterval = lastNode - 1;

        double price = 0.0;
        for (int i = 0; i < lastNode; i++)
            price += gaussianShiftedPolynomialIntegral(
                    0.0, cubicCoefficients.get(i), quadraticCoefficients.get(i),
                    linearCoefficients.get(i), p.get(i), z.get(i), z.get(i),
                    z.get(i + 1));
        if ((modelSettings_.adjustments_ & ModelSettings.NoPayoffExtrapolation) == 0) {
            if ((modelSettings_.adjustments_ & ModelSettings.ExtrapolatePayoffFlat) != 0) {
                price += gaussianShiftedPolynomialIntegral(
                        0.0, 0.0, 0.0, 0.0, p.get(p.size() - 1), z.get(z.size() - 1),
                        z.get(z.size() - 1), 100.0);
                price += gaussianShiftedPolynomialIntegral(
                        0.0, 0.0, 0.0, 0.0, p.get(0), z.get(0), -100.0, z.get(0));
            } else {
                if (type == Option.Type.Call)
                    price += gaussianShiftedPolynomialIntegral(
                            0.0, cubicCoefficients.get(lastInterval),
                            quadraticCoefficients.get(lastInterval),
                            linearCoefficients.get(lastInterval), p.get(lastInterval),
                            z.get(lastInterval), z.get(lastNode), 100.0);
                if (type == Option.Type.Put)
                    price += gaussianShiftedPolynomialIntegral(
                            0.0, cubicCoefficients.get(0),
                            quadraticCoefficients.get(0),
                            linearCoefficients.get(0), p.get(0), z.get(0),
                            -100.0, z.get(0));
            }
        }

        return numeraire(referenceTime, y) * price;
    }

    private double capletPriceInternal(final Option.Type type,
                                       final Date expiry,
                                       final double strike,
                                       final Date referenceDate,
                                       final double y,
                                       final boolean zeroFixingDays,
                                       IborIndex iborIdx) {

        calculate();

        if (iborIdx == null)
            iborIdx = iborIndex_;

        double fixingTime = termStructure().currentLink().timeFromReference(expiry);
        double referenceTime = TimeUtilsIsEmpty(referenceDate)
                ? 0.0
                : termStructure().currentLink().timeFromReference(referenceDate);

        Array yg = yGrid(modelSettings_.yStdDevs_, modelSettings_.yGridPoints_,
                fixingTime, referenceTime, y);
        Array z = yGrid(modelSettings_.yStdDevs_, modelSettings_.yGridPoints_);
        Array p = new Array(yg.size());

        Date valueDate = iborIdx.valueDate(expiry);
        Date endDate = iborIdx.fixingCalendar().advance(
                valueDate, iborIdx.tenor(), iborIdx.businessDayConvention(),
                iborIdx.endOfMonth());
        double dcf = iborIdx.dayCounter().yearFraction(
                zeroFixingDays ? expiry : valueDate, endDate);

        for (int i = 0; i < yg.size(); i++) {
            double annuity = zerobond(endDate, expiry, yg.get(i)) * dcf;
            double atm = forwardRateInternal(expiry, expiry, yg.get(i),
                    zeroFixingDays, iborIdx);
            p.set(i, annuity * Math.max((type == Option.Type.Call ? 1.0 : -1.0)
                            * (atm - strike), 0.0)
                    / numeraire(fixingTime, yg.get(i)));
        }

        CubicInterpolation payoff = new CubicInterpolation(
                z.toArray(), p.toArray(),
                CubicInterpolation.DerivativeApprox.Spline, true,
                CubicInterpolation.BoundaryCondition.Lagrange, 0.0,
                CubicInterpolation.BoundaryCondition.Lagrange, 0.0);

        List<Double> linearCoefficients = payoff.aCoefficients();
        List<Double> quadraticCoefficients = payoff.bCoefficients();
        List<Double> cubicCoefficients = payoff.cCoefficients();
        int lastNode = z.size() - 1;
        int lastInterval = lastNode - 1;

        double price = 0.0;
        for (int i = 0; i < lastNode; i++)
            price += gaussianShiftedPolynomialIntegral(
                    0.0, cubicCoefficients.get(i), quadraticCoefficients.get(i),
                    linearCoefficients.get(i), p.get(i), z.get(i), z.get(i),
                    z.get(i + 1));
        if ((modelSettings_.adjustments_ & ModelSettings.NoPayoffExtrapolation) == 0) {
            if ((modelSettings_.adjustments_ & ModelSettings.ExtrapolatePayoffFlat) != 0) {
                price += gaussianShiftedPolynomialIntegral(
                        0.0, 0.0, 0.0, 0.0, p.get(p.size() - 1), z.get(z.size() - 1),
                        z.get(z.size() - 1), 100.0);
                price += gaussianShiftedPolynomialIntegral(
                        0.0, 0.0, 0.0, 0.0, p.get(0), z.get(0), -100.0, z.get(0));
            } else {
                if (type == Option.Type.Call)
                    price += gaussianShiftedPolynomialIntegral(
                            0.0, cubicCoefficients.get(lastInterval),
                            quadraticCoefficients.get(lastInterval),
                            linearCoefficients.get(lastInterval), p.get(lastInterval),
                            z.get(lastInterval), z.get(lastNode), 100.0);
                if (type == Option.Type.Put)
                    price += gaussianShiftedPolynomialIntegral(
                            0.0, cubicCoefficients.get(0),
                            quadraticCoefficients.get(0),
                            linearCoefficients.get(0), p.get(0), z.get(0),
                            -100.0, z.get(0));
            }
        }

        return numeraire(referenceTime, y) * price;
    }

    @Override
    protected void generateArguments() {
        ((MfStateProcess) stateProcess_).setVols(sigma_.params());
        if (isCalculated())
            updateNumeraireTabulation();
        else
            calculate();
        notifyObservers();
    }

    @Override
    protected void performCalculations() {
        super.performCalculations();
        updateTimes();
        updateSmiles();
        updateNumeraireTabulation();
    }

    private void mfMessage(final String message) {
        modelOutputs_.messages_.add(message);
    }

    /** Official "empty date" check ({@code Date()}). */
    private static boolean TimeUtilsIsEmpty(final Date date) {
        return date == null || TimeUtils.equals(date, new Date());
    }

    /** {@code std::upper_bound} over {@code [0, lastExclusive)}. */
    private static int upperBoundRange(final List<Double> values,
                                       final int lastExclusive,
                                       final double x) {
        int lo = 0, hi = lastExclusive;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (values.get(mid) <= x)
                lo = mid + 1;
            else
                hi = mid;
        }
        return lo;
    }

    private static String traceToString(final ModelOutputs m) {
        StringBuilder out = new StringBuilder();
        out.append("Markov functional model trace output ").append('\n');
        out.append("Model settings").append('\n');
        out.append("Grid points y        : ").append(m.settings_.yGridPoints_).append('\n');
        out.append("Std devs y           : ").append(m.settings_.yStdDevs_).append('\n');
        out.append("Lower rate bound     : ").append(m.settings_.lowerRateBound_).append('\n');
        out.append("Upper rate bound     : ").append(m.settings_.upperRateBound_).append('\n');
        out.append("Gauss Hermite points : ").append(m.settings_.gaussHermitePoints_).append('\n');
        out.append("Digital gap          : ").append(m.settings_.digitalGap_).append('\n');
        out.append("Adjustments          : ");
        if ((m.settings_.adjustments_ & ModelSettings.AdjustDigitals) != 0)
            out.append("Digitals ");
        if ((m.settings_.adjustments_ & ModelSettings.AdjustYts) != 0)
            out.append("Yts ");
        if ((m.settings_.adjustments_ & ModelSettings.ExtrapolatePayoffFlat) != 0)
            out.append("FlatPayoffExt ");
        if ((m.settings_.adjustments_ & ModelSettings.NoPayoffExtrapolation) != 0)
            out.append("NoPayoffExt ");
        if ((m.settings_.adjustments_ & ModelSettings.KahaleSmile) != 0)
            out.append("Kahale ");
        if ((m.settings_.adjustments_ & ModelSettings.SmileExponentialExtrapolation) != 0)
            out.append("SmileExp ");
        if ((m.settings_.adjustments_ & ModelSettings.KahaleInterpolation) != 0)
            out.append("KahaleInt ");
        if ((m.settings_.adjustments_ & ModelSettings.SmileDeleteArbitragePoints) != 0)
            out.append("SmileDelArb ");
        if ((m.settings_.adjustments_ & ModelSettings.SabrSmile) != 0)
            out.append("Sabr");
        out.append('\n');
        out.append("Smile moneyness checkpoints: ");
        for (int i = 0; i < m.settings_.smileMoneynessCheckpoints_.size(); i++)
            out.append(m.settings_.smileMoneynessCheckpoints_.get(i))
                    .append(i < m.settings_.smileMoneynessCheckpoints_.size() - 1
                            ? ";" : "");
        out.append('\n');

        QL_REQUIRE(!m.dirty_, "model outputs are dirty");

        if (m.expiries_.isEmpty())
            return out.toString(); // no trace information was collected so no output
        out.append('\n');
        out.append("Messages:").append('\n');
        for (String message : m.messages_)
            out.append(message).append('\n');
        out.append('\n');
        out.append("Yield termstructure fit:").append('\n');
        out.append("expiry;tenor;atm;annuity;digitalAdj;ytsAdj;marketzerorate;")
                .append("modelzerorate;diff(bp)").append('\n');
        for (int i = 0; i < m.expiries_.size(); i++) {
            out.append(m.expiries_.get(i)).append(';')
                    .append(m.tenors_.get(i)).append(';')
                    .append(m.atm_.get(i)).append(';')
                    .append(m.annuity_.get(i)).append(';')
                    .append(m.digitalsAdjustmentFactors_.get(i)).append(';')
                    .append(m.adjustmentFactors_.get(i)).append(';')
                    .append(m.marketZerorate_.get(i)).append(';')
                    .append(m.modelZerorate_.get(i)).append(';')
                    .append((m.marketZerorate_.get(i) - m.modelZerorate_.get(i))
                            * 10000.0)
                    .append('\n');
        }
        out.append('\n');
        out.append("Volatility smile fit:").append('\n');
        for (int i = 0; i < m.expiries_.size(); i++) {
            String p = m.expiries_.get(i) + "/" + m.tenors_.get(i);
            out.append("strike(").append(p).append(");marketCallRaw(")
                    .append(p).append(";marketCall(")
                    .append(p).append(");modelCall(").append(p)
                    .append(");marketPutRaw(").append(p)
                    .append(");marketPut(").append(p).append(");modelPut(")
                    .append(p).append(");marketVega(")
                    .append(p).append(")")
                    .append(i < m.expiries_.size() - 1 ? ";" : "");
        }
        out.append('\n');
        for (int j = 0; j < m.smileStrikes_.get(0).size(); j++) {
            for (int i = 0; i < m.expiries_.size(); i++) {
                out.append(m.smileStrikes_.get(i).get(j)).append(';')
                        .append(m.marketRawCallPremium_.get(i).get(j)).append(';')
                        .append(m.marketCallPremium_.get(i).get(j)).append(';')
                        .append(m.modelCallPremium_.get(i).get(j)).append(';')
                        .append(m.marketRawPutPremium_.get(i).get(j)).append(';')
                        .append(m.marketPutPremium_.get(i).get(j)).append(';')
                        .append(m.modelPutPremium_.get(i).get(j)).append(';')
                        .append(m.marketVega_.get(i).get(j))
                        .append(i < m.expiries_.size() - 1 ? ";" : "");
            }
            out.append('\n');
        }
        return out.toString();
    }
}
