package jquant.termstructures.inflation;

import jquant.Handle;
import jquant.Quote;
import jquant.patterns.Observable;
import jquant.time.Date;

import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Base helper class for bootstrapping inflation term structures.
 *
 * <p>Port of {@code BootstrapHelper<TS>} from
 * {@code ql/termstructures/bootstraphelper.hpp}, restricted to the methods
 * used by the inflation helpers.
 *
 * <p>As in the JQuant yield curve port, helpers are not {@code Observable};
 * curves register with the observables returned by {@link #notifications()}
 * and {@link #notificationObservables()}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/bootstraphelper.hpp
 */
public abstract class InflationBootstrapHelper<T extends InflationTermStructure> {
    private final Handle<Quote> quote_;
    protected Date earliestDate_;
    protected Date latestDate_;
    protected Date maturityDate_;
    protected Date latestRelevantDate_;
    protected Date pillarDate_;
    protected T termStructure_;

    protected InflationBootstrapHelper(Handle<Quote> quote) {
        QL_REQUIRE(quote != null, "null quote");
        quote_ = quote;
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
     * helper, e.g. the evaluation date for relative-date helpers.
     */
    public List<Observable> notificationObservables() {
        return List.of();
    }

    public Date earliestDate() {
        return earliestDate_;
    }

    public Date maturityDate() {
        if (maturityDate_ == null)
            return latestRelevantDate();
        return maturityDate_;
    }

    public Date latestRelevantDate() {
        if (latestRelevantDate_ == null)
            return latestDate();
        return latestRelevantDate_;
    }

    public Date pillarDate() {
        if (pillarDate_ == null)
            return latestDate();
        return pillarDate_;
    }

    /** latest date; equal to pillarDate() when latestDate_ is not set */
    public Date latestDate() {
        if (latestDate_ == null)
            return pillarDate_;
        return latestDate_;
    }

    public abstract double impliedQuote();

    /** Sets the term structure to be used for pricing. */
    public void setTermStructure(T termStructure) {
        termStructure_ = termStructure;
    }

    /**
     * Type-safe bridge used by the curve, whose helpers are stored with a
     * wildcard type parameter.
     */
    @SuppressWarnings("unchecked")
    public final void setTermStructureUnchecked(InflationTermStructure termStructure) {
        setTermStructure((T) termStructure);
    }

    public double quoteError() {
        QL_REQUIRE(quote_.getValue().isValid(), "invalid quote");
        return quote_.getValue().value() - impliedQuote();
    }
}
