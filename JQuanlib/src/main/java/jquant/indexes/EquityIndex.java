package jquant.indexes;

import jquant.Currency;
import jquant.Handle;
import jquant.Index;
import jquant.Quote;
import jquant.Settings;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.TimeUtils;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Base class for equity indexes.
 *
 * <p>The equity index object allows to retrieve past fixings, as well as
 * project future fixings using either both the risk free interest rate term
 * structure and the dividend term structure, or just the interest rate term
 * structure in which case one can provide a term structure of equity forwards
 * implied from, e.g., option prices.
 *
 * <p>In case of the first method, the forward is calculated as
 * <pre>
 * I(t, T) = I(t, t) P_D(t, T) / P_R(t, T)
 * </pre>
 * where {@code I(t, t)} is today's value of the index, {@code P_D(t, T)} is a
 * discount factor of the dividend curve at future time {@code T}, and
 * {@code P_R(t, T)} is a discount factor of the risk free curve at future time
 * {@code T}.
 *
 * <p>In case of the latter method, the forward is calculated as
 * <pre>
 * I(t, T) = I(t, t) / P_F(t, T)
 * </pre>
 * where {@code P_F(t, T)} is a discount factor of the equity forward term
 * structure.
 *
 * <p>To forecast future fixings, the user can either provide a handle to the
 * current index spot. If spot handle is empty, today's fixing will be used,
 * instead.
 *
 * <p>Port of {@code ql/indexes/equityindex.{hpp,cpp}}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/indexes/equityindex.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/indexes/equityindex.cpp
 */
public class EquityIndex extends Index {

    private final String name_;
    private final Calendar fixingCalendar_;
    private final Currency currency_;
    private final Handle<YieldTermStructure> interest_;
    private final Handle<YieldTermStructure> dividend_;
    private final Handle<Quote> spot_;

    public EquityIndex(String name,
                       Calendar fixingCalendar,
                       Currency currency) {
        this(name, fixingCalendar, currency,
                new Handle<>(null, false),
                new Handle<>(null, false),
                new Handle<>(null, false));
    }

    public EquityIndex(String name,
                       Calendar fixingCalendar,
                       Currency currency,
                       Handle<YieldTermStructure> interest) {
        this(name, fixingCalendar, currency, interest,
                new Handle<>(null, false),
                new Handle<>(null, false));
    }

    public EquityIndex(String name,
                       Calendar fixingCalendar,
                       Currency currency,
                       Handle<YieldTermStructure> interest,
                       Handle<YieldTermStructure> dividend) {
        this(name, fixingCalendar, currency, interest, dividend,
                new Handle<>(null, false));
    }

    public EquityIndex(String name,
                       Calendar fixingCalendar,
                       Currency currency,
                       Handle<YieldTermStructure> interest,
                       Handle<YieldTermStructure> dividend,
                       Handle<Quote> spot) {
        name_ = name;
        fixingCalendar_ = fixingCalendar;
        currency_ = currency;
        interest_ = interest != null ? interest : new Handle<>(null, false);
        dividend_ = dividend != null ? dividend : new Handle<>(null, false);
        spot_ = spot != null ? spot : new Handle<>(null, false);

        registerWith(interest_.get());
        registerWith(dividend_.get());
        registerWith(spot_.get());
        registerWith(Settings.instance.evaluationDate());
        registerWith(notifier());
    }

    //! \name Index interface
    //@{
    @Override
    public String name() {
        return name_;
    }

    @Override
    public Calendar fixingCalendar() {
        return fixingCalendar_;
    }

    @Override
    public boolean isValidFixingDate(final Date fixingDate) {
        return fixingCalendar().isBusinessDay(fixingDate);
    }

    @Override
    public double fixing(final Date fixingDate, boolean forecastTodaysFixing) {
        QL_REQUIRE(isValidFixingDate(fixingDate),
                "Fixing date " + fixingDate + " is not valid");

        Date today = Settings.instance.evaluationDate().Date();

        if (TimeUtils.greater(fixingDate, today)
                || (TimeUtils.equals(fixingDate, today) && forecastTodaysFixing))
            return forecastFixing(fixingDate);

        double result = pastFixing(fixingDate);

        if (!Double.isNaN(result))
            // if historical fixing is present use it
            return result;

        if (TimeUtils.equals(fixingDate, today) && !spot_.empty())
            // Today's fixing is missing, but spot is
            // provided, so use it as proxy
            return spot_.currentLink().value();

        QL_FAIL("Missing " + name() + " fixing for " + fixingDate);
        return Double.NaN;
    }

    //! \name Inspectors
    //@{
    //! The index currency
    public Currency currency() {
        return currency_;
    }

    //! the rate curve used to forecast fixings
    public Handle<YieldTermStructure> equityInterestRateCurve() {
        return interest_;
    }

    //! the dividend curve used to forecast fixings
    public Handle<YieldTermStructure> equityDividendCurve() {
        return dividend_;
    }

    //! index spot value
    public Handle<Quote> spot() {
        return spot_;
    }

    //! \name Fixing calculations
    //@{
    //! It can be overridden to implement particular conventions
    public double forecastFixing(final Date fixingDate) {
        QL_REQUIRE(!interest_.empty(),
                "null interest rate term structure set to this instance of " + name());

        Date today = Settings.instance.evaluationDate().Date();
        Date lastFixingDate = fixingCalendar_.adjust(today,
                BusinessDayConvention.PRECEDING);

        double spot = resolveSpot(spot_, pastFixing(lastFixingDate));

        double forward;
        if (!dividend_.empty()) {
            forward = spot * dividend_.currentLink().discount(fixingDate)
                    / interest_.currentLink().discount(fixingDate);
        } else {
            forward = spot / interest_.currentLink().discount(fixingDate);
        }
        return forward;
    }

    //! returns a copy of itself linked to different interest, dividend curves
    //! or spot quote
    public EquityIndex clone(final Handle<YieldTermStructure> interest,
                             final Handle<YieldTermStructure> dividend,
                             final Handle<Quote> spot) {
        return new EquityIndex(name(), fixingCalendar(), currency(),
                interest, dividend, spot);
    }

    private static double resolveSpot(final Handle<Quote> spot,
                                      double lastFixing) {
        // JQuant maps the official Null<Real>() sentinel to NaN.
        QL_REQUIRE(!spot.empty() || !Double.isNaN(lastFixing),
                "Cannot forecast equity index, missing both spot and historical index");
        return spot.empty() ? lastFixing : spot.currentLink().value();
    }
}
