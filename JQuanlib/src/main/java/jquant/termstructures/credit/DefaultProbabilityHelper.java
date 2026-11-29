package jquant.termstructures.credit;

import jquant.Handle;
import jquant.Quote;
import jquant.patterns.Observable;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.DefaultProbabilityTermStructure;
import jquant.time.Date;

import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Base helper class for bootstrapping default-probability term structures.
 *
 * <p>Port of {@code BootstrapHelper<DefaultProbabilityTermStructure>} from
 * {@code ql/termstructures/bootstraphelper.hpp}, restricted to the methods
 * used by the credit helpers. As in the JQuant yield and inflation ports the
 * helper is not itself observable; curves register with the observables
 * returned by {@link #notifications()} and
 * {@link #notificationObservables()}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/bootstraphelper.hpp
 */
public abstract class DefaultProbabilityHelper {
    private final Handle<Quote> quote_;
    protected Date earliestDate_;
    protected Date latestDate_;
    protected Date maturityDate_;
    protected Date latestRelevantDate_;
    protected Date pillarDate_;
    protected DefaultProbabilityTermStructure termStructure_;

    protected DefaultProbabilityHelper(Handle<Quote> quote) {
        QL_REQUIRE(quote != null, "null quote");
        quote_ = quote;
    }

    protected DefaultProbabilityHelper(double quote) {
        this(new Handle<>(new SimpleQuote(quote), true));
    }

    public Handle<Quote> quote() {
        return quote_;
    }

    /** Quotes whose changes must rebuild a curve that uses this helper. */
    public List<Quote> notifications() {
        return List.of(quote_.getValue());
    }

    /**
     * Other observables whose changes must rebuild a curve that uses this
     * helper, e.g. the evaluation date for relative-date helpers or a
     * relinkable discount curve. Empty by default.
     */
    public List<Observable> notificationObservables() {
        return List.of();
    }

    public Date earliestDate() {
        return earliestDate_;
    }

    public Date maturityDate() {
        if (isNullDate(maturityDate_))
            return latestRelevantDate();
        return maturityDate_;
    }

    public Date latestRelevantDate() {
        if (isNullDate(latestRelevantDate_))
            return latestDate();
        return latestRelevantDate_;
    }

    public Date pillarDate() {
        if (isNullDate(pillarDate_))
            return latestDate();
        return pillarDate_;
    }

    /** latest date; equal to pillarDate() when latestDate_ is not set */
    public Date latestDate() {
        if (isNullDate(latestDate_))
            return pillarDate_;
        return latestDate_;
    }

    public abstract double impliedQuote();

    /** Sets the term structure to be used for pricing. */
    public void setTermStructure(DefaultProbabilityTermStructure termStructure) {
        QL_REQUIRE(termStructure != null, "null term structure given");
        termStructure_ = termStructure;
    }

    public double quoteError() {
        QL_REQUIRE(quote_.getValue().isValid(), "invalid quote");
        return quote_.getValue().value() - impliedQuote();
    }

    /** Official {@code BootstrapHelper::update()}; relative-date helpers add
     *  schedule rebuilding to this. */
    public void update() {
        // Nothing to do: the helper holds no observable state of its own.
    }

    static boolean isNullDate(Date d) {
        return d == null || d.serialNumber() == 0;
    }
}
