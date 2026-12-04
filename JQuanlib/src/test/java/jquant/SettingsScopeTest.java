package jquant;

import jquant.patterns.Observable;
import jquant.patterns.Observer;
import jquant.termstructures.yield.FlatForward;
import jquant.time.BusinessDayConvention;
import jquant.time.Date;
import jquant.time.Frequency;
import jquant.time.Month;
import jquant.time.TimeUnit;
import jquant.time.calendars.Target;
import jquant.time.daycounters.Actual365Fixed;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Scoping of the process-wide {@link Settings} facade.
 *
 * <p>The mutable settings (evaluation date and the three flags) live in a
 * per-thread stack of states. A thread without an open scope uses its own root
 * state, so the existing {@code @BeforeEach}/{@code @AfterEach} pattern keeps
 * working. {@link Settings#openScope()} pushes a copy of the current state;
 * {@link Settings#openIsolatedScope()} pushes a fresh default state.
 */
public class SettingsScopeTest {

    private SavedSettings savedSettings_;

    @BeforeEach
    void saveSettings() {
        savedSettings_ = new SavedSettings();
    }

    @AfterEach
    void restoreSettings() {
        savedSettings_.restore();
    }

    @Test
    void testNestedScopesRestoreOuterSettings() {
        final Date rootDate = date(1, Month.FEBRUARY, 2023);
        final Date outerDate = date(2, Month.MARCH, 2024);
        final Date innerDate = date(3, Month.APRIL, 2025);

        Settings.instance.evaluationDate().equal(rootDate);
        Settings.instance.setIncludeReferenceDateEvents(false);
        Settings.instance.setIncludeTodaysCashFlows(Optional.empty());
        Settings.instance.setEnforcesTodaysHistoricFixings(false);

        try (Settings.Scope outer = Settings.openScope()) {
            // A scope starts from a copy of the state that was current when
            // it was opened.
            assertDate(rootDate, Settings.instance.evaluationDate().getValue());
            assertFalse(Settings.instance.includeReferenceDateEvents());
            assertEquals(Optional.empty(), Settings.instance.includeTodaysCashFlows());
            assertFalse(Settings.instance.enforcesTodaysHistoricFixings());

            Settings.instance.evaluationDate().equal(outerDate);
            Settings.instance.setIncludeReferenceDateEvents(true);
            Settings.instance.setIncludeTodaysCashFlows(false);
            Settings.instance.setEnforcesTodaysHistoricFixings(true);

            try (Settings.Scope inner = Settings.openScope()) {
                assertDate(outerDate, Settings.instance.evaluationDate().getValue());
                assertTrue(Settings.instance.includeReferenceDateEvents());
                assertEquals(Optional.of(false), Settings.instance.includeTodaysCashFlows());
                assertTrue(Settings.instance.enforcesTodaysHistoricFixings());

                Settings.instance.evaluationDate().equal(innerDate);
                Settings.instance.setIncludeReferenceDateEvents(false);
                Settings.instance.setIncludeTodaysCashFlows(true);
                Settings.instance.setEnforcesTodaysHistoricFixings(false);
            }

            // Closing the inner scope restores the outer state.
            assertDate(outerDate, Settings.instance.evaluationDate().getValue());
            assertTrue(Settings.instance.includeReferenceDateEvents());
            assertEquals(Optional.of(false), Settings.instance.includeTodaysCashFlows());
            assertTrue(Settings.instance.enforcesTodaysHistoricFixings());
        }

        // Closing the outer scope restores the thread's root state.
        assertDate(rootDate, Settings.instance.evaluationDate().getValue());
        assertFalse(Settings.instance.includeReferenceDateEvents());
        assertEquals(Optional.empty(), Settings.instance.includeTodaysCashFlows());
        assertFalse(Settings.instance.enforcesTodaysHistoricFixings());
    }

    @Test
    void testScopeIsRestoredWhenBlockThrows() {
        final Date rootDate = date(4, Month.MAY, 2023);
        final Date scopeDate = date(5, Month.JUNE, 2024);
        Settings.instance.evaluationDate().equal(rootDate);
        Settings.instance.setIncludeReferenceDateEvents(false);

        assertThrows(IllegalStateException.class, () -> {
            try (Settings.Scope scope = Settings.openScope()) {
                Settings.instance.evaluationDate().equal(scopeDate);
                Settings.instance.setIncludeReferenceDateEvents(true);
                throw new IllegalStateException("pricing failed");
            }
        });

        assertDate(rootDate, Settings.instance.evaluationDate().getValue());
        assertFalse(Settings.instance.includeReferenceDateEvents());
    }

    @Test
    void testScopeCloseIsIdempotent() {
        final Date rootDate = date(6, Month.JULY, 2023);
        final Date scopeDate = date(7, Month.AUGUST, 2024);
        Settings.instance.evaluationDate().equal(rootDate);

        Settings.Scope scope = Settings.openScope();
        Settings.instance.evaluationDate().equal(scopeDate);
        scope.close();
        assertDate(rootDate, Settings.instance.evaluationDate().getValue());

        // A second close must not pop the thread's root state.
        scope.close();
        assertDate(rootDate, Settings.instance.evaluationDate().getValue());
    }

    @Test
    void testIsolatedScopeStartsFromOfficialDefaults() {
        final Date rootDate = date(8, Month.SEPTEMBER, 2023);
        Settings.instance.evaluationDate().equal(rootDate);
        Settings.instance.setIncludeReferenceDateEvents(true);
        Settings.instance.setIncludeTodaysCashFlows(false);
        Settings.instance.setEnforcesTodaysHistoricFixings(true);
        final DateProxy rootProxy = Settings.instance.evaluationDate();

        try (Settings.Scope scope = Settings.openIsolatedScope()) {
            // Each state owns its DateProxy, so observers registered before
            // the scope are not affected by changes inside it.
            assertNotSame(rootProxy, Settings.instance.evaluationDate());

            // Null evaluation date: "not explicitly set", reading as today.
            assertEquals(0, Settings.instance.evaluationDate().getValue().serialNumber());
            assertDate(Date.todaysDate(), Settings.instance.evaluationDate().Date());
            assertFalse(Settings.instance.includeReferenceDateEvents());
            assertEquals(Optional.empty(), Settings.instance.includeTodaysCashFlows());
            assertFalse(Settings.instance.enforcesTodaysHistoricFixings());

            // Changes inside the isolated scope are discarded on close.
            Settings.instance.evaluationDate().equal(date(9, Month.OCTOBER, 2024));
            Settings.instance.setIncludeReferenceDateEvents(true);
            Settings.instance.setIncludeTodaysCashFlows(true);
            Settings.instance.setEnforcesTodaysHistoricFixings(false);
        }

        assertSame(rootProxy, Settings.instance.evaluationDate());
        assertDate(rootDate, Settings.instance.evaluationDate().getValue());
        assertTrue(Settings.instance.includeReferenceDateEvents());
        assertEquals(Optional.of(false), Settings.instance.includeTodaysCashFlows());
        assertTrue(Settings.instance.enforcesTodaysHistoricFixings());
    }

    @Test
    void testEvaluationDateAndFlagsAreIsolatedPerThread() throws Exception {
        final Date mainDate = date(10, Month.NOVEMBER, 2023);
        final Date workerDate = date(11, Month.DECEMBER, 2024);
        Settings.instance.evaluationDate().equal(mainDate);
        Settings.instance.setIncludeReferenceDateEvents(true);
        Settings.instance.setIncludeTodaysCashFlows(false);
        Settings.instance.setEnforcesTodaysHistoricFixings(true);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            // A new thread starts from its own default root state.
            assertEquals(0, executor.submit(
                    () -> Settings.instance.evaluationDate().getValue().serialNumber()).get().intValue());
            assertFalse(executor.submit(Settings.instance::includeReferenceDateEvents).get());
            assertEquals(Optional.empty(),
                    executor.submit(Settings.instance::includeTodaysCashFlows).get());
            assertFalse(executor.submit(Settings.instance::enforcesTodaysHistoricFixings).get());

            executor.submit(() -> {
                Settings.instance.evaluationDate().equal(workerDate);
                Settings.instance.setIncludeReferenceDateEvents(false);
                Settings.instance.setIncludeTodaysCashFlows(true);
                Settings.instance.setEnforcesTodaysHistoricFixings(false);
            }).get();

            // The worker reads its own values...
            assertEquals(workerDate.serialNumber(), executor.submit(
                    () -> Settings.instance.evaluationDate().getValue().serialNumber()).get().intValue());
            assertEquals(Optional.of(true),
                    executor.submit(Settings.instance::includeTodaysCashFlows).get());
            assertFalse(executor.submit(Settings.instance::enforcesTodaysHistoricFixings).get());

            // ...and the test thread is unaffected.
            assertDate(mainDate, Settings.instance.evaluationDate().getValue());
            assertTrue(Settings.instance.includeReferenceDateEvents());
            assertEquals(Optional.of(false), Settings.instance.includeTodaysCashFlows());
            assertTrue(Settings.instance.enforcesTodaysHistoricFixings());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void testSavedSettingsSnapshotsAndRestoresCurrentScope() {
        final Date rootDate = date(12, Month.JANUARY, 2023);
        final Date scopeDate = date(13, Month.FEBRUARY, 2024);
        Settings.instance.evaluationDate().equal(rootDate);
        Settings.instance.setIncludeReferenceDateEvents(false);

        try (Settings.Scope scope = Settings.openScope()) {
            Settings.instance.evaluationDate().equal(scopeDate);
            Settings.instance.setIncludeReferenceDateEvents(true);
            Settings.instance.setIncludeTodaysCashFlows(true);

            SavedSettings saved = new SavedSettings();
            Settings.instance.evaluationDate().equal(date(14, Month.MARCH, 2025));
            Settings.instance.setIncludeReferenceDateEvents(false);
            Settings.instance.setIncludeTodaysCashFlows(false);
            Settings.instance.setEnforcesTodaysHistoricFixings(true);

            saved.restore();
            assertDate(scopeDate, Settings.instance.evaluationDate().getValue());
            assertTrue(Settings.instance.includeReferenceDateEvents());
            assertEquals(Optional.of(true), Settings.instance.includeTodaysCashFlows());
            assertFalse(Settings.instance.enforcesTodaysHistoricFixings());
        }

        assertDate(rootDate, Settings.instance.evaluationDate().getValue());
        assertFalse(Settings.instance.includeReferenceDateEvents());
    }

    @Test
    void testSavedSettingsRestoresRawNullEvaluationDate() {
        // "Not explicitly set" must be restored as such, not as today's date.
        Settings.instance.resetEvaluationDate();
        assertEquals(0, Settings.instance.evaluationDate().getValue().serialNumber());

        // Supported close order: the snapshot is taken and restored in the
        // outer scope; the inner isolated scope is closed before restoring.
        SavedSettings saved = new SavedSettings();
        try (Settings.Scope scope = Settings.openIsolatedScope()) {
            Settings.instance.evaluationDate().equal(date(15, Month.APRIL, 2026));
        }

        assertEquals(0, Settings.instance.evaluationDate().getValue().serialNumber());
        assertDate(Date.todaysDate(), Settings.instance.evaluationDate().Date());

        Settings.instance.evaluationDate().equal(date(16, Month.MAY, 2027));
        saved.restore();
        assertEquals(0, Settings.instance.evaluationDate().getValue().serialNumber());
        assertDate(Date.todaysDate(), Settings.instance.evaluationDate().Date());
    }

    @Test
    void testTermStructureReadsThreadEvaluationDateWithoutOpenedScope() {
        final Date evaluationDate = date(2, Month.JANUARY, 2025);
        final Target calendar = new Target();
        Settings.instance.evaluationDate().equal(evaluationDate);

        // The existing @BeforeEach style: set the date without a scope, then
        // build an object that reads it.
        FlatForward curve = new FlatForward(2, calendar, 0.05,
                new Actual365Fixed(), Compounding.Continuous, Frequency.ANNUAL);
        try {
            final Date expected = calendar.advance(evaluationDate, 2, TimeUnit.DAYS,
                    BusinessDayConvention.FOLLOWING, false);
            assertDate(expected, curve.referenceDate());

            try (Settings.Scope scope = Settings.openIsolatedScope()) {
                final Date scopedDate = date(10, Month.JUNE, 2026);
                Settings.instance.evaluationDate().equal(scopedDate);
                FlatForward scopedCurve = new FlatForward(2, calendar, 0.05,
                        new Actual365Fixed(), Compounding.Continuous, Frequency.ANNUAL);
                try {
                    assertDate(calendar.advance(scopedDate, 2, TimeUnit.DAYS,
                                    BusinessDayConvention.FOLLOWING, false),
                            scopedCurve.referenceDate());
                } finally {
                    scopedCurve.unregisterWithAll();
                }
            }

            // The outer curve was registered with the outer DateProxy, so the
            // scope's date did not affect it.
            assertDate(expected, curve.referenceDate());
        } finally {
            curve.unregisterWithAll();
        }
    }

    @Test
    void testDateProxyNotificationsStayInTheirScope() throws Exception {
        final Date firstDate = date(17, Month.JUNE, 2023);
        final Date secondDate = date(18, Month.JULY, 2024);
        final Date workerDate = date(19, Month.AUGUST, 2025);
        Settings.instance.evaluationDate().equal(firstDate);

        final Flag outerFlag = new Flag();
        outerFlag.registerWith(Settings.instance.evaluationDate());

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            executor.submit(() -> {
                try (Settings.Scope scope = Settings.openIsolatedScope()) {
                    Settings.instance.evaluationDate().equal(workerDate);
                }
            }).get();

            assertFalse(outerFlag.isUp(),
                    "a change in another thread's scope must not notify this scope");

            Settings.instance.evaluationDate().equal(secondDate);
            assertTrue(outerFlag.isUp());

            // An observer registered inside a scope belongs to that scope.
            final Flag innerFlag = new Flag();
            try (Settings.Scope scope = Settings.openScope()) {
                innerFlag.registerWith(Settings.instance.evaluationDate());
                Settings.instance.evaluationDate().equal(date(20, Month.SEPTEMBER, 2026));
                assertTrue(innerFlag.isUp());
            }

            innerFlag.lower();
            Settings.instance.evaluationDate().equal(firstDate);
            assertFalse(innerFlag.isUp(),
                    "changes in the outer scope must not notify observers of a closed scope");
            innerFlag.unregisterWithAll();
        } finally {
            outerFlag.unregisterWithAll();
            executor.shutdownNow();
        }
    }

    @Test
    void testClearThreadDropsStateAndScopes() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            executor.submit(() -> {
                Settings.instance.evaluationDate().equal(date(21, Month.OCTOBER, 2027));
                Settings.instance.setIncludeReferenceDateEvents(true);
                Settings.Scope scope = Settings.openScope();
                Settings.instance.evaluationDate().equal(date(22, Month.NOVEMBER, 2028));
                Settings.instance.setIncludeReferenceDateEvents(false);

                Settings.clearThread();

                // A fresh default root state; the open scope is gone.
                assertEquals(0, Settings.instance.evaluationDate().getValue().serialNumber());
                assertFalse(Settings.instance.includeReferenceDateEvents());
                assertEquals(Optional.empty(), Settings.instance.includeTodaysCashFlows());
                assertFalse(Settings.instance.enforcesTodaysHistoricFixings());

                // Closing a scope from before clearThread cannot restore it.
                scope.close();
                scope.close();
                assertEquals(0, Settings.instance.evaluationDate().getValue().serialNumber());
                assertFalse(Settings.instance.includeReferenceDateEvents());

                // Leave the pooled thread with no retained state.
                Settings.clearThread();
            }).get();
        } finally {
            executor.shutdownNow();
        }
    }

    private static Date date(int day, Month month, int year) {
        return new Date(day, month, year);
    }

    private static void assertDate(Date expected, Date actual) {
        assertEquals(expected.serialNumber(), actual.serialNumber(),
                () -> "expected " + expected + " but was " + actual);
    }

    /** Observer that records notification and can unregister from all sources. */
    private static final class Flag implements Observer {
        private boolean up_ = false;
        private final Set<Observable> observables_ = new HashSet<>();

        void lower() {
            up_ = false;
        }

        boolean isUp() {
            return up_;
        }

        @Override
        public void registerWith(Observable observable) {
            if (observable == null)
                return;
            observable.registerObserver(this);
            observables_.add(observable);
        }

        @Override
        public void unregisterWith(Observable observable) {
            if (observable == null)
                return;
            observable.unregisterObserver(this);
            observables_.remove(observable);
        }

        @Override
        public void unregisterWithAll() {
            for (Observable observable : observables_)
                observable.unregisterObserver(this);
            observables_.clear();
        }

        @Override
        public void update() {
            up_ = true;
        }
    }
}
