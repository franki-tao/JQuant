package jquant.termstructures.yield;

import jquant.Handle;
import jquant.Quote;
import jquant.RelinkableHandle;
import jquant.Settings;
import jquant.cashflows.RateAveraging;
import jquant.instruments.OvernightIndexFuture;
import jquant.indexes.OvernightIndex;
import jquant.patterns.Observable;
import jquant.patterns.ObservableSettings;
import jquant.patterns.Observer;
import jquant.termstructures.Pillar;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * RateHelper for bootstrapping over overnight compounding futures.
 *
 * <p>Official {@code RateHelper} is Observable and registers with the future's
 * observables (not with the future itself), so that a user can attach a flag
 * and observe the helper. JQuant's {@link RateHelper} is not observable, so
 * this class implements {@link Observer} and {@link Observable} itself,
 * following the {@code Index} observer-list pattern.
 *
 * <p>Port of official
 * {@code ql/termstructures/yield/overnightindexfutureratehelper.{hpp,cpp}}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/yield/overnightindexfutureratehelper.hpp
 */
public class OvernightIndexFutureRateHelper extends RateHelper
        implements Observer, Observable {
    private final OvernightIndexFuture future_;
    private final RelinkableHandle<YieldTermStructure> termStructureHandle_ =
            new RelinkableHandle<>();
    private final Handle<Quote> convexityAdjustment_;

    private final Set<Observable> registeredObservables = new HashSet<>();
    private final Set<Observer> observers = new HashSet<>();

    /** Official constructor with the default optional arguments. */
    public OvernightIndexFutureRateHelper(Handle<Quote> price,
                                          Date valueDate,
                                          Date maturityDate,
                                          OvernightIndex overnightIndex) {
        this(price, valueDate, maturityDate, overnightIndex,
                new Handle<>(null, false), RateAveraging.Compound,
                Pillar.Choice.LastRelevantDate, new Date());
    }

    public OvernightIndexFutureRateHelper(Handle<Quote> price,
                                          Date valueDate,
                                          Date maturityDate,
                                          OvernightIndex overnightIndex,
                                          Handle<Quote> convexityAdjustment) {
        this(price, valueDate, maturityDate, overnightIndex,
                convexityAdjustment, RateAveraging.Compound,
                Pillar.Choice.LastRelevantDate, new Date());
    }

    public OvernightIndexFutureRateHelper(Handle<Quote> price,
                                          Date valueDate,
                                          Date maturityDate,
                                          OvernightIndex overnightIndex,
                                          Handle<Quote> convexityAdjustment,
                                          RateAveraging averagingMethod) {
        this(price, valueDate, maturityDate, overnightIndex,
                convexityAdjustment, averagingMethod,
                Pillar.Choice.LastRelevantDate, new Date());
    }

    public OvernightIndexFutureRateHelper(Handle<Quote> price,
                                          Date valueDate,
                                          Date maturityDate,
                                          OvernightIndex overnightIndex,
                                          Handle<Quote> convexityAdjustment,
                                          RateAveraging averagingMethod,
                                          Pillar.Choice pillar) {
        this(price, valueDate, maturityDate, overnightIndex,
                convexityAdjustment, averagingMethod, pillar, new Date());
    }

    /** Official constructor. */
    public OvernightIndexFutureRateHelper(Handle<Quote> price,
                                          Date valueDate,
                                          Date maturityDate,
                                          OvernightIndex overnightIndex,
                                          Handle<Quote> convexityAdjustment,
                                          RateAveraging averagingMethod,
                                          Pillar.Choice pillar,
                                          Date customPillarDate) {
        super(price);
        QL_REQUIRE(overnightIndex != null, "null overnight index");
        convexityAdjustment_ = convexityAdjustment;
        OvernightIndex index = overnightIndex.clone(termStructureHandle_);
        index.unregisterWith(termStructureHandle_.get());
        future_ = new OvernightIndexFuture(index, valueDate, maturityDate,
                convexityAdjustment, averagingMethod);
        // Official registerWithObservables(future_): register the helper with
        // the future's observables, not with the future itself.
        registerWith(index);
        if (convexityAdjustment != null)
            registerWith(convexityAdjustment.get());
        registerWith(Settings.instance.evaluationDate());

        earliestDate_ = valueDate == null ? new Date() : valueDate.copy();
        // Official assigns latestDate_ = maturityDate and leaves
        // maturityDate_ / latestRelevantDate_ empty, so its accessors fall
        // back to that value. In this port set all three explicitly.
        latestRelevantDate_ = maturityDate == null ? new Date() : maturityDate.copy();
        maturityDate_ = maturityDate == null ? new Date() : maturityDate.copy();

        switch (pillar) {
            case MaturityDate:
                pillarDate_ = maturityDate == null ? new Date() : maturityDate.copy();
                break;

            case LastRelevantDate:
                pillarDate_ = latestRelevantDate_.copy();
                break;

            case CustomDate:
                QL_REQUIRE(customPillarDate != null
                                && customPillarDate.serialNumber() != 0,
                        "custom pillar date must be provided");
                QL_REQUIRE(TimeUtils.geq(customPillarDate, earliestDate_),
                        "custom pillar date before start of reference period");
                QL_REQUIRE(TimeUtils.leq(customPillarDate, latestRelevantDate_),
                        "custom pillar date after end of reference period");
                pillarDate_ = customPillarDate.copy();
                break;

            default:
                QL_FAIL("unknown Pillar::Choice");
        }
    }

    @Override
    public double impliedQuote() {
        future_.recalculate();
        return future_.NPV();
    }

    @Override
    public void setTermStructure(YieldTermStructure termStructure) {
        // do not set the relinkable handle as an observer - force
        // recalculation when needed
        termStructureHandle_.linkTo(termStructure, false);
        super.setTermStructure(termStructure);
    }

    public double convexityAdjustment() {
        return future_.convexityAdjustment();
    }

    public OvernightIndexFuture future() {
        return future_;
    }

    @Override
    public List<Quote> notifications() {
        List<Quote> quotes = new ArrayList<>();
        quotes.add(quote().getValue());
        if (convexityAdjustment_ != null && !convexityAdjustment_.empty())
            quotes.add(convexityAdjustment_.getValue());
        return quotes;
    }

    @Override
    public List<Observable> notificationObservables() {
        List<Observable> observables = new ArrayList<>();
        observables.add(Settings.instance.evaluationDate());
        observables.add(future_.overnightIndex());
        return observables;
    }

    // Observer interface, following the Index pattern.

    @Override
    public void registerWith(Observable observable) {
        if (observable != null) {
            observable.registerObserver(this);
            registeredObservables.add(observable);
        }
    }

    @Override
    public void unregisterWith(Observable observable) {
        if (observable != null) {
            observable.unregisterObserver(this);
            registeredObservables.remove(observable);
        }
    }

    @Override
    public void unregisterWithAll() {
        for (Observable observable : registeredObservables)
            observable.unregisterObserver(this);
        registeredObservables.clear();
    }

    @Override
    public void update() {
        notifyObservers();
    }

    // Observable interface.

    @Override
    public void registerObserver(Observer observer) {
        observers.add(observer);
    }

    @Override
    public void unregisterObserver(Observer observer) {
        observers.remove(observer);
    }

    @Override
    public void notifyObservers() {
        if (!ObservableSettings.getInstance().isUpdatesEnabled()) {
            ObservableSettings.getInstance().registerDeferred(observers);
        } else {
            for (Observer observer : new ArrayList<>(observers)) {
                try {
                    observer.update();
                } catch (Exception e) {
                    System.err.println("Error notifying observer: "
                            + e.getMessage());
                }
            }
        }
    }
}
