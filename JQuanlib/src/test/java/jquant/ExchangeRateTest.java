package jquant;

import jquant.currencies.ExchangeRateManager;
import jquant.indexes.Currencies;
import jquant.indexes.IndexManager;
import jquant.patterns.Observer;
import jquant.time.Date;
import jquant.time.Month;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Official QuantLib {@code test-suite/exchangerate.cpp} tests
 * (suite {@code ExchangeRateTests}).
 *
 * <p>Official {@code BOOST_FAIL} aborts the test case immediately; the
 * failure message is reproduced verbatim.
 *
 * <p>Class placed in package {@code jquant} because {@link Money} and
 * {@link ExchangeRate} live there, as their official counterparts live in
 * {@code ql/}.
 */
public class ExchangeRateTest {

    private SavedSettings savedSettings;
    private Set<Observer> evalObserversAtStart;
    private Money.ConversionType savedConversionType;
    private Currency savedBaseCurrency;

    @BeforeEach
    void saveSettings() {
        savedSettings = new SavedSettings();
        evalObserversAtStart = snapshotEvalDateObservers();
        // ExchangeRateManager is process-wide, like IndexManager. The
        // official tests start from the state seeded by the constructor
        // (known rates only); clear() re-seeds the known rates.
        ExchangeRateManager.instance().clear();
        savedConversionType = Money.Settings.instance().conversionType();
        savedBaseCurrency = Money.Settings.instance().baseCurrency();
    }

    @AfterEach
    void restoreSettings() {
        final Set<Observer> added = snapshotEvalDateObservers();
        if (evalObserversAtStart != null)
            added.removeAll(evalObserversAtStart);
        for (Observer o : added)
            o.unregisterWithAll();
        IndexManager.Instance.clearHistories();
        savedSettings.restore();
        Money.Settings.instance().setConversionType(savedConversionType);
        Money.Settings.instance().setBaseCurrency(savedBaseCurrency);
        ExchangeRateManager.instance().clear();
    }

    @SuppressWarnings("unchecked")
    private static Set<Observer> snapshotEvalDateObservers() {
        final Object observable = Settings.instance.evaluationDate();
        Class<?> c = observable.getClass();
        while (c != null) {
            try {
                final Field f = c.getDeclaredField("observers");
                f.setAccessible(true);
                final Object v = f.get(observable);
                if (v instanceof Set) {
                    return new HashSet<>((Set<Observer>) v);
                }
            } catch (NoSuchFieldException ignored) {
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
            c = c.getSuperclass();
        }
        return Set.of();
    }

    private static void message(String text) {
        System.out.println(text);
    }

    /** Official {@code close(calculated, expected)} (Money, n = 42). */
    private static void checkClose(Money calculated, Money expected) {
        if (!Money.close(calculated, expected)) {
            fail("Wrong result: \n"
                    + "    expected:   " + expected + "\n"
                    + "    calculated: " + calculated);
        }
    }

    @Test
    public void testDirect() {
        message("Testing direct exchange rates...");

        Currency EUR = Currencies.eur(), USD = Currencies.usd();

        ExchangeRate eur_usd = new ExchangeRate(EUR, USD, 1.2042);

        Money m1 = new Money(50000.0, EUR);
        Money m2 = new Money(100000.0, USD);

        Money.Settings.instance().setConversionType(
                Money.ConversionType.NoConversion);

        Money calculated = eur_usd.exchange(m1);
        Money expected = new Money(m1.value() * eur_usd.rate(), USD);

        checkClose(calculated, expected);

        calculated = eur_usd.exchange(m2);
        expected = new Money(m2.value() / eur_usd.rate(), EUR);

        checkClose(calculated, expected);
    }

    @Test
    public void testDerived() {
        message("Testing derived exchange rates...");

        Currency EUR = Currencies.eur(), USD = Currencies.usd(),
                GBP = Currencies.gbp();

        ExchangeRate eur_usd = new ExchangeRate(EUR, USD, 1.2042);
        ExchangeRate eur_gbp = new ExchangeRate(EUR, GBP, 0.6612);

        ExchangeRate derived = ExchangeRate.chain(eur_usd, eur_gbp);

        Money m1 = new Money(50000.0, GBP);
        Money m2 = new Money(100000.0, USD);

        Money.Settings.instance().setConversionType(
                Money.ConversionType.NoConversion);

        Money calculated = derived.exchange(m1);
        Money expected = new Money(m1.value() * eur_usd.rate() / eur_gbp.rate(),
                USD);

        checkClose(calculated, expected);

        calculated = derived.exchange(m2);
        expected = new Money(m2.value() * eur_gbp.rate() / eur_usd.rate(), GBP);

        checkClose(calculated, expected);
    }

    @Test
    public void testDirectLookup() {
        message("Testing lookup of direct exchange rates...");

        ExchangeRateManager rateManager = ExchangeRateManager.instance();

        Currency EUR = Currencies.eur(), USD = Currencies.usd();

        ExchangeRate eur_usd1 = new ExchangeRate(EUR, USD, 1.1983);
        ExchangeRate eur_usd2 = new ExchangeRate(USD, EUR, 1.0 / 1.2042);
        rateManager.add(eur_usd1, new Date(4, Month.AUGUST, 2004));
        rateManager.add(eur_usd2, new Date(5, Month.AUGUST, 2004));

        Money m1 = new Money(50000.0, EUR);
        Money m2 = new Money(100000.0, USD);

        Money.Settings.instance().setConversionType(
                Money.ConversionType.NoConversion);

        ExchangeRate eur_usd = rateManager.lookup(EUR, USD,
                new Date(4, Month.AUGUST, 2004),
                ExchangeRate.Type.Direct);
        Money calculated = eur_usd.exchange(m1);
        Money expected = new Money(m1.value() * eur_usd1.rate(), USD);

        checkClose(calculated, expected);

        eur_usd = rateManager.lookup(EUR, USD,
                new Date(5, Month.AUGUST, 2004),
                ExchangeRate.Type.Direct);
        calculated = eur_usd.exchange(m1);
        expected = new Money(m1.value() / eur_usd2.rate(), USD);

        checkClose(calculated, expected);

        ExchangeRate usd_eur = rateManager.lookup(USD, EUR,
                new Date(4, Month.AUGUST, 2004),
                ExchangeRate.Type.Direct);

        calculated = usd_eur.exchange(m2);
        expected = new Money(m2.value() / eur_usd1.rate(), EUR);

        checkClose(calculated, expected);

        usd_eur = rateManager.lookup(USD, EUR,
                new Date(5, Month.AUGUST, 2004),
                ExchangeRate.Type.Direct);

        calculated = usd_eur.exchange(m2);
        expected = new Money(m2.value() * eur_usd2.rate(), EUR);

        checkClose(calculated, expected);
    }

    @Test
    public void testTriangulatedLookup() {
        message("Testing lookup of triangulated exchange rates...");

        ExchangeRateManager rateManager = ExchangeRateManager.instance();

        Currency EUR = Currencies.eur(), USD = Currencies.usd(),
                ITL = Currencies.itl();

        ExchangeRate eur_usd1 = new ExchangeRate(EUR, USD, 1.1983);
        ExchangeRate eur_usd2 = new ExchangeRate(EUR, USD, 1.2042);
        rateManager.add(eur_usd1, new Date(4, Month.AUGUST, 2004));
        rateManager.add(eur_usd2, new Date(5, Month.AUGUST, 2004));

        Money m1 = new Money(50000000.0, ITL);
        Money m2 = new Money(100000.0, USD);

        Money.Settings.instance().setConversionType(
                Money.ConversionType.NoConversion);

        ExchangeRate itl_usd = rateManager.lookup(ITL, USD,
                new Date(4, Month.AUGUST, 2004));
        Money calculated = itl_usd.exchange(m1);
        Money expected = new Money(m1.value() * eur_usd1.rate() / 1936.27, USD);

        checkClose(calculated, expected);

        itl_usd = rateManager.lookup(ITL, USD,
                new Date(5, Month.AUGUST, 2004));
        calculated = itl_usd.exchange(m1);
        expected = new Money(m1.value() * eur_usd2.rate() / 1936.27, USD);

        checkClose(calculated, expected);

        ExchangeRate usd_itl = rateManager.lookup(USD, ITL,
                new Date(4, Month.AUGUST, 2004));

        calculated = usd_itl.exchange(m2);
        expected = new Money(m2.value() * 1936.27 / eur_usd1.rate(), ITL);

        checkClose(calculated, expected);

        usd_itl = rateManager.lookup(USD, ITL,
                new Date(5, Month.AUGUST, 2004));

        calculated = usd_itl.exchange(m2);
        expected = new Money(m2.value() * 1936.27 / eur_usd2.rate(), ITL);

        checkClose(calculated, expected);
    }

    @Test
    public void testSmartLookup() {
        message("Testing lookup of derived exchange rates...");

        Currency EUR = Currencies.eur(), USD = Currencies.usd(),
                GBP = Currencies.gbp(), CHF = Currencies.chf(),
                SEK = Currencies.sek(), JPY = Currencies.jpy();

        ExchangeRateManager rateManager = ExchangeRateManager.instance();

        ExchangeRate eur_usd1 = new ExchangeRate(EUR, USD, 1.1983);
        ExchangeRate eur_usd2 = new ExchangeRate(USD, EUR, 1.0 / 1.2042);
        rateManager.add(eur_usd1, new Date(4, Month.AUGUST, 2004));
        rateManager.add(eur_usd2, new Date(5, Month.AUGUST, 2004));

        ExchangeRate eur_gbp1 = new ExchangeRate(GBP, EUR, 1.0 / 0.6596);
        ExchangeRate eur_gbp2 = new ExchangeRate(EUR, GBP, 0.6612);
        rateManager.add(eur_gbp1, new Date(4, Month.AUGUST, 2004));
        rateManager.add(eur_gbp2, new Date(5, Month.AUGUST, 2004));

        ExchangeRate usd_chf1 = new ExchangeRate(USD, CHF, 1.2847);
        ExchangeRate usd_chf2 = new ExchangeRate(CHF, USD, 1.0 / 1.2774);
        rateManager.add(usd_chf1, new Date(4, Month.AUGUST, 2004));
        rateManager.add(usd_chf2, new Date(5, Month.AUGUST, 2004));

        ExchangeRate chf_sek1 = new ExchangeRate(SEK, CHF, 0.1674);
        ExchangeRate chf_sek2 = new ExchangeRate(CHF, SEK, 1.0 / 0.1677);
        rateManager.add(chf_sek1, new Date(4, Month.AUGUST, 2004));
        rateManager.add(chf_sek2, new Date(5, Month.AUGUST, 2004));

        ExchangeRate jpy_sek1 = new ExchangeRate(SEK, JPY, 14.5450);
        ExchangeRate jpy_sek2 = new ExchangeRate(JPY, SEK, 1.0 / 14.6110);
        rateManager.add(jpy_sek1, new Date(4, Month.AUGUST, 2004));
        rateManager.add(jpy_sek2, new Date(5, Month.AUGUST, 2004));

        Money m1 = new Money(100000.0, USD);
        Money m2 = new Money(100000.0, EUR);
        Money m3 = new Money(100000.0, GBP);
        Money m4 = new Money(100000.0, CHF);
        Money m5 = new Money(100000.0, SEK);
        Money m6 = new Money(100000.0, JPY);

        Money.Settings.instance().setConversionType(
                Money.ConversionType.NoConversion);

        // two-rate chain

        ExchangeRate usd_sek = rateManager.lookup(USD, SEK,
                new Date(4, Month.AUGUST, 2004));
        Money calculated = usd_sek.exchange(m1);
        Money expected = new Money(m1.value() * usd_chf1.rate()
                / chf_sek1.rate(), SEK);

        checkClose(calculated, expected);

        usd_sek = rateManager.lookup(SEK, USD, new Date(5, Month.AUGUST, 2004));
        calculated = usd_sek.exchange(m5);
        expected = new Money(m5.value() * usd_chf2.rate()
                / chf_sek2.rate(), USD);

        checkClose(calculated, expected);

        // three-rate chain

        ExchangeRate eur_sek = rateManager.lookup(EUR, SEK,
                new Date(4, Month.AUGUST, 2004));
        calculated = eur_sek.exchange(m2);
        expected = new Money(m2.value() * eur_usd1.rate()
                * usd_chf1.rate() / chf_sek1.rate(), SEK);

        checkClose(calculated, expected);

        eur_sek = rateManager.lookup(SEK, EUR, new Date(5, Month.AUGUST, 2004));
        calculated = eur_sek.exchange(m5);
        expected = new Money(m5.value() * eur_usd2.rate()
                * usd_chf2.rate() / chf_sek2.rate(), EUR);

        checkClose(calculated, expected);

        // four-rate chain

        ExchangeRate eur_jpy = rateManager.lookup(EUR, JPY,
                new Date(4, Month.AUGUST, 2004));
        calculated = eur_jpy.exchange(m2);
        expected = new Money(m2.value() * eur_usd1.rate() * usd_chf1.rate()
                * jpy_sek1.rate() / chf_sek1.rate(), JPY);

        checkClose(calculated, expected);

        eur_jpy = rateManager.lookup(JPY, EUR, new Date(5, Month.AUGUST, 2004));
        calculated = eur_jpy.exchange(m6);
        expected = new Money(m6.value() * jpy_sek2.rate() * eur_usd2.rate()
                * usd_chf2.rate() / chf_sek2.rate(), EUR);

        checkClose(calculated, expected);

        // five-rate chain

        ExchangeRate gbp_jpy = rateManager.lookup(GBP, JPY,
                new Date(4, Month.AUGUST, 2004));
        calculated = gbp_jpy.exchange(m3);
        expected = new Money(m3.value() * eur_gbp1.rate() * eur_usd1.rate()
                * usd_chf1.rate() * jpy_sek1.rate() / chf_sek1.rate(), JPY);

        checkClose(calculated, expected);

        gbp_jpy = rateManager.lookup(JPY, GBP, new Date(5, Month.AUGUST, 2004));
        calculated = gbp_jpy.exchange(m6);
        expected = new Money(m6.value() * jpy_sek2.rate() * eur_usd2.rate()
                * usd_chf2.rate() * eur_gbp2.rate() / chf_sek2.rate(), GBP);

        checkClose(calculated, expected);
    }
}
