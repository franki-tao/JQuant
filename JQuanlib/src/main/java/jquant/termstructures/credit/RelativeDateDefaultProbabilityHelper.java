package jquant.termstructures.credit;

import jquant.Handle;
import jquant.Quote;
import jquant.Settings;
import jquant.patterns.Observable;
import jquant.time.Date;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Default-probability bootstrap helper with a date schedule relative to the
 * global evaluation date.
 *
 * <p>Port of
 * {@code RelativeDateBootstrapHelper<DefaultProbabilityTermStructure>} from
 * {@code ql/termstructures/bootstraphelper.hpp}. Derived classes must rebuild
 * their date schedule when the global evaluation date changes.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/bootstraphelper.hpp
 */
public abstract class RelativeDateDefaultProbabilityHelper
        extends DefaultProbabilityHelper {
    private final boolean updateDates_;
    protected Date evaluationDate_;

    protected RelativeDateDefaultProbabilityHelper(Handle<Quote> quote) {
        this(quote, true);
    }

    protected RelativeDateDefaultProbabilityHelper(double quote) {
        this(new Handle<>(new jquant.quotes.SimpleQuote(quote), true), true);
    }

    protected RelativeDateDefaultProbabilityHelper(Handle<Quote> quote,
                                                   boolean updateDates) {
        super(quote);
        updateDates_ = updateDates;
        if (updateDates)
            evaluationDate_ = Settings.instance.evaluationDate().Date();
    }

    protected RelativeDateDefaultProbabilityHelper(double quote,
                                                   boolean updateDates) {
        this(new Handle<>(new jquant.quotes.SimpleQuote(quote), true),
                updateDates);
    }

    @Override
    public void update() {
        if (updateDates_
                && !TimeUtils.equals(evaluationDate_,
                Settings.instance.evaluationDate().Date())) {
            evaluationDate_ = Settings.instance.evaluationDate().Date();
            initializeDates();
        }
    }

    @Override
    public List<Observable> notificationObservables() {
        if (!updateDates_)
            return super.notificationObservables();
        List<Observable> observables = new ArrayList<>(
                super.notificationObservables());
        observables.add(Settings.instance.evaluationDate());
        return observables;
    }

    protected abstract void initializeDates();
}
