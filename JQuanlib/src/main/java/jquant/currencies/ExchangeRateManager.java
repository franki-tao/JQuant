package jquant.currencies;

import jquant.Currency;
import jquant.ExchangeRate;
import jquant.Settings;
import jquant.indexes.Currencies;
import jquant.patterns.Singleton;
import jquant.time.Date;
import jquant.time.Month;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static jquant.math.CommonUtil.QL_FAIL;

/**
 * Exchange-rate repository.
 *
 * <p>Port of QuantLib {@code ql/currencies/exchangeratemanager.{hpp,cpp}}.
 * Lookup of direct, triangulated, and derived exchange rates is supported.
 * As in QuantLib, the instance is process-wide and the constructor seeds the
 * known rates (the currencies obsoleted by the Euro and the other historical
 * rates).
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/currencies/exchangeratemanager.hpp
 */
public class ExchangeRateManager implements Singleton<ExchangeRateManager> {
    private static final ExchangeRateManager INSTANCE = new ExchangeRateManager();

    public static ExchangeRateManager instance() {
        return INSTANCE;
    }

    /** Official {@code ExchangeRateManager::Entry}. */
    public static class Entry {
        ExchangeRate rate;
        Date startDate;
        Date endDate;

        public Entry() {
        }

        public Entry(ExchangeRate rate, Date start, Date end) {
            this.rate = rate;
            this.startDate = start;
            this.endDate = end;
        }
    }

    private final TreeMap<Long, LinkedList<Entry>> data_ = new TreeMap<>();

    private ExchangeRateManager() {
        addKnownRates();
    }

    /** Official {@code ExchangeRateManager::add} (default date range). */
    public void add(final ExchangeRate rate) {
        add(rate, Date.minDate(), Date.maxDate());
    }

    /** Official {@code ExchangeRateManager::add} (default end date). */
    public void add(final ExchangeRate rate, final Date startDate) {
        add(rate, startDate, Date.maxDate());
    }

    /** Official {@code ExchangeRateManager::add}. */
    public void add(final ExchangeRate rate,
                    final Date startDate,
                    final Date endDate) {
        long k = hash(rate.source(), rate.target());
        data_.computeIfAbsent(k, key -> new LinkedList<>())
                .addFirst(new Entry(rate, startDate, endDate));
    }

    /** Official {@code ExchangeRateManager::lookup} (default date/type). */
    public ExchangeRate lookup(final Currency source,
                               final Currency target) {
        return lookup(source, target, new Date(), ExchangeRate.Type.Derived);
    }

    /** Official {@code ExchangeRateManager::lookup} (default type). */
    public ExchangeRate lookup(final Currency source,
                               final Currency target,
                               Date date) {
        return lookup(source, target, date, ExchangeRate.Type.Derived);
    }

    /** Official {@code ExchangeRateManager::lookup}. */
    public ExchangeRate lookup(final Currency source,
                               final Currency target,
                               Date date,
                               ExchangeRate.Type type) {
        if (source.equals(target))
            return new ExchangeRate(source, target, 1.0);

        if (TimeUtils.equals(date, new Date()))
            date = Settings.instance.evaluationDate().Date();

        if (type == ExchangeRate.Type.Direct) {
            return directLookup(source, target, date);
        } else if (!source.triangulationCurrency().empty()) {
            final Currency link = source.triangulationCurrency();
            if (link.equals(target))
                return directLookup(source, link, date);
            else
                return ExchangeRate.chain(directLookup(source, link, date),
                        lookup(link, target, date));
        } else if (!target.triangulationCurrency().empty()) {
            final Currency link = target.triangulationCurrency();
            if (source.equals(link))
                return directLookup(link, target, date);
            else
                return ExchangeRate.chain(lookup(source, link, date),
                        directLookup(link, target, date));
        } else {
            return smartLookup(source, target, date);
        }
    }

    /** Official {@code ExchangeRateManager::clear}. */
    public void clear() {
        data_.clear();
        addKnownRates();
    }

    private long hash(final Currency c1, final Currency c2) {
        return (long) Math.min(c1.numericCode(), c2.numericCode()) * 1000
                + Math.max(c1.numericCode(), c2.numericCode());
    }

    private boolean hashes(long k, final Currency c) {
        return c.numericCode() == k % 1000 || c.numericCode() == k / 1000;
    }

    private void addKnownRates() {
        // currencies obsoleted by Euro
        add(new ExchangeRate(Currencies.eur(), Currencies.ats(), 13.7603),
                new Date(1, Month.JANUARY, 1999), Date.maxDate());
        add(new ExchangeRate(Currencies.eur(), Currencies.bef(), 40.3399),
                new Date(1, Month.JANUARY, 1999), Date.maxDate());
        add(new ExchangeRate(Currencies.eur(), Currencies.dem(), 1.95583),
                new Date(1, Month.JANUARY, 1999), Date.maxDate());
        add(new ExchangeRate(Currencies.eur(), Currencies.esp(), 166.386),
                new Date(1, Month.JANUARY, 1999), Date.maxDate());
        add(new ExchangeRate(Currencies.eur(), Currencies.fim(), 5.94573),
                new Date(1, Month.JANUARY, 1999), Date.maxDate());
        add(new ExchangeRate(Currencies.eur(), Currencies.frf(), 6.55957),
                new Date(1, Month.JANUARY, 1999), Date.maxDate());
        add(new ExchangeRate(Currencies.eur(), Currencies.grd(), 340.750),
                new Date(1, Month.JANUARY, 2001), Date.maxDate());
        add(new ExchangeRate(Currencies.eur(), Currencies.iep(), 0.787564),
                new Date(1, Month.JANUARY, 1999), Date.maxDate());
        add(new ExchangeRate(Currencies.eur(), Currencies.itl(), 1936.27),
                new Date(1, Month.JANUARY, 1999), Date.maxDate());
        add(new ExchangeRate(Currencies.eur(), Currencies.luf(), 40.3399),
                new Date(1, Month.JANUARY, 1999), Date.maxDate());
        add(new ExchangeRate(Currencies.eur(), Currencies.nlg(), 2.20371),
                new Date(1, Month.JANUARY, 1999), Date.maxDate());
        add(new ExchangeRate(Currencies.eur(), Currencies.pte(), 200.482),
                new Date(1, Month.JANUARY, 1999), Date.maxDate());
        // other obsoleted currencies
        add(new ExchangeRate(Currencies.tryCurrency(), Currencies.trl(), 1000000.0),
                new Date(1, Month.JANUARY, 2005), Date.maxDate());
        add(new ExchangeRate(Currencies.ron(), Currencies.rol(), 10000.0),
                new Date(1, Month.JULY, 2005), Date.maxDate());
        add(new ExchangeRate(Currencies.pen(), Currencies.pei(), 1000000.0),
                new Date(1, Month.JULY, 1991), Date.maxDate());
        add(new ExchangeRate(Currencies.pei(), Currencies.peh(), 1000.0),
                new Date(1, Month.FEBRUARY, 1985), Date.maxDate());
    }

    private ExchangeRate directLookup(final Currency source,
                                      final Currency target,
                                      final Date date) {
        ExchangeRate rate = fetch(source, target, date);
        if (rate != null)
            return rate;
        else
            QL_FAIL("no direct conversion available from "
                    + source.code() + " to " + target.code()
                    + " for " + date);
        return null; // unreachable
    }

    private ExchangeRate smartLookup(final Currency source,
                                     final Currency target,
                                     final Date date) {
        return smartLookup(source, target, date, new ArrayList<>());
    }

    private ExchangeRate smartLookup(final Currency source,
                                     final Currency target,
                                     final Date date,
                                     final List<Integer> forbiddenCodes) {
        // direct exchange rates are preferred.
        ExchangeRate direct = fetch(source, target, date);
        if (direct != null)
            return direct;

        // if none is found, turn to smart lookup. The source currency
        // is forbidden to subsequent lookups in order to avoid cycles.
        forbiddenCodes.add(source.numericCode());
        for (Map.Entry<Long, LinkedList<Entry>> i : data_.entrySet()) {
            // we look for exchange-rate data which involve our source
            // currency...
            if (hashes(i.getKey(), source) && !(i.getValue().isEmpty())) {
                // ...whose other currency is not forbidden...
                final Entry e = i.getValue().getFirst();
                final Currency other =
                        source.equals(e.rate.source())
                                ? e.rate.target() : e.rate.source();
                if (!forbiddenCodes.contains(other.numericCode())) {
                    // ...and which carries information for the requested date.
                    ExchangeRate head = fetch(source, other, date);
                    if (head != null) {
                        // if we can get to the target from here...
                        try {
                            // Official passes the forbidden list by value.
                            ExchangeRate tail = smartLookup(other, target, date,
                                    new ArrayList<>(forbiddenCodes));
                            // ..we're done.
                            return ExchangeRate.chain(head, tail);
                        } catch (RuntimeException ex) {
                            // otherwise, we just discard this rate.
                            ;
                        }
                    }
                }
            }
        }
        // if the loop completed, we have no way to return the requested rate.
        QL_FAIL("no conversion available from "
                + source.code() + " to " + target.code()
                + " for " + date);
        return null; // unreachable
    }

    private ExchangeRate fetch(final Currency source,
                               final Currency target,
                               final Date date) {
        final LinkedList<Entry> rates = data_.get(hash(source, target));
        if (rates == null)
            return null;
        for (Entry e : rates) {
            if (TimeUtils.geq(date, e.startDate) && TimeUtils.leq(date, e.endDate))
                return e.rate;
        }
        return null;
    }
}
