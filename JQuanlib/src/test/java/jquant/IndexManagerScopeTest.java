package jquant;

import jquant.indexes.IndexManager;
import jquant.patterns.Observable;
import jquant.patterns.Observer;
import jquant.time.Date;
import jquant.time.Month;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Scoping of the process-wide {@link IndexManager} facade.
 *
 * <p>Histories and notifiers live in a per-thread stack of states. A thread
 * without an open scope uses its own root state, so the existing
 * {@code clearHistories()} / {@code SavedSettings.restore()} test pattern
 * keeps working. {@link IndexManager#openScope()} pushes a deep copy of the
 * histories; {@link IndexManager#openIsolatedScope()} pushes a fresh empty
 * state.
 *
 * <p>SavedSettings deliberately does not snapshot fixings: clearing the
 * histories followed by {@code SavedSettings.restore()} restores the
 * evaluation date and flags but leaves the fixings cleared.
 */
public class IndexManagerScopeTest {

    private static final String INDEX = "USDLIBOR3M";

    private SavedSettings savedSettings_;

    @BeforeEach
    void setUp() {
        savedSettings_ = new SavedSettings();
        IndexManager.Instance.clearHistories();
    }

    @AfterEach
    void tearDown() {
        // Official TopLevelFixture style: fixings are cleared, then the
        // Settings values are restored. Settings does not restore fixings.
        IndexManager.Instance.clearHistories();
        savedSettings_.restore();
    }

    @Test
    void testRootAddAndClearHistoriesStillWorks() {
        Date fixingDate = date(2, Month.JANUARY, 2024);
        IndexManager.Instance.addFixing(INDEX, fixingDate, 0.011, false);

        assertTrue(IndexManager.Instance.hasHistory(INDEX));
        assertTrue(IndexManager.Instance.hasHistoricalFixing(INDEX, fixingDate));
        assertFixing(0.011, fixing(INDEX, fixingDate));
        // Official index names are case insensitive.
        assertTrue(IndexManager.Instance.hasHistory(INDEX.toLowerCase()));
        assertFixing(0.011, fixing(INDEX.toLowerCase(), fixingDate));

        IndexManager.Instance.clearHistories();

        assertFalse(IndexManager.Instance.hasHistory(INDEX));
        assertFalse(IndexManager.Instance.hasHistoricalFixing(INDEX, fixingDate));
        assertNull(fixing(INDEX, fixingDate));
        assertTrue(IndexManager.Instance.histories().isEmpty());
    }

    @Test
    void testNestedScopeCopiesHistories() {
        Date rootDate = date(3, Month.JANUARY, 2024);
        Date innerDate = date(4, Month.JANUARY, 2024);
        IndexManager.Instance.addFixing(INDEX, rootDate, 0.012, false);

        try (IndexManager.Scope outer = IndexManager.openScope()) {
            // A scope starts from a copy of the histories that were current
            // when it was opened.
            assertFixing(0.012, fixing(INDEX, rootDate));

            IndexManager.Instance.addFixing(INDEX, innerDate, 0.013, false);
            IndexManager.Instance.addFixing("INNER_ONLY", innerDate, 0.014, false);

            assertFixing(0.013, fixing(INDEX, innerDate));
            assertTrue(IndexManager.Instance.hasHistory("INNER_ONLY"));

            try (IndexManager.Scope inner = IndexManager.openScope()) {
                assertFixing(0.012, fixing(INDEX, rootDate));
                assertFixing(0.013, fixing(INDEX, innerDate));
                assertTrue(IndexManager.Instance.hasHistory("INNER_ONLY"));

                IndexManager.Instance.addFixing("INNERMOST", innerDate, 0.015, false);
            }

            // Closing the inner scope restores the outer state.
            assertFalse(IndexManager.Instance.hasHistory("INNERMOST"));
            assertFixing(0.013, fixing(INDEX, innerDate));
        }

        // Closing the outer scope restores the thread's root state: the
        // scope-only fixings and histories disappear.
        assertFixing(0.012, fixing(INDEX, rootDate));
        assertNull(fixing(INDEX, innerDate));
        assertFalse(IndexManager.Instance.hasHistory("INNER_ONLY"));
        assertEquals(List.of(INDEX), IndexManager.Instance.histories());
    }

    @Test
    void testScopeDeepCopiesHistories() {
        Date fixingDate = date(5, Month.JANUARY, 2024);
        IndexManager.Instance.addFixing(INDEX, fixingDate, 0.016, false);
        TimeSeries<Double> rootHistory = IndexManager.Instance.getHistory(INDEX);

        try (IndexManager.Scope scope = IndexManager.openScope()) {
            TimeSeries<Double> scopeHistory = IndexManager.Instance.getHistory(INDEX);
            assertNotSame(rootHistory, scopeHistory,
                    "openScope must copy the TimeSeries, not share it");

            // Overwriting inside the scope must not touch the outer series.
            IndexManager.Instance.addFixing(INDEX, fixingDate, 0.017, true);
            assertFixing(0.017, fixing(INDEX, fixingDate));
            assertFixing(0.016, rootHistory.getValue(fixingDate));
        }

        assertFixing(0.016, fixing(INDEX, fixingDate));
        assertFixing(0.016, rootHistory.getValue(fixingDate));
    }

    @Test
    void testIsolatedScopeStartsEmpty() {
        Date rootDate = date(6, Month.JANUARY, 2024);
        Date innerDate = date(7, Month.JANUARY, 2024);
        IndexManager.Instance.addFixing(INDEX, rootDate, 0.018, false);

        try (IndexManager.Scope scope = IndexManager.openIsolatedScope()) {
            assertTrue(IndexManager.Instance.histories().isEmpty());
            assertFalse(IndexManager.Instance.hasHistory(INDEX));
            assertNull(fixing(INDEX, rootDate));

            IndexManager.Instance.addFixing("ISOLATED_ONLY", innerDate, 0.019, false);
            assertTrue(IndexManager.Instance.hasHistory("ISOLATED_ONLY"));
        }

        // Changes inside the isolated scope are discarded on close.
        assertFalse(IndexManager.Instance.hasHistory("ISOLATED_ONLY"));
        assertFixing(0.018, fixing(INDEX, rootDate));
        assertEquals(List.of(INDEX), IndexManager.Instance.histories());
    }

    @Test
    void testClearHistoriesThenSavedSettingsRestoreDoesNotRestoreFixings() {
        Date evaluationDate = date(8, Month.JANUARY, 2024);
        Date otherEvaluationDate = date(9, Month.JANUARY, 2024);
        Date fixingDate = date(10, Month.JANUARY, 2024);
        Settings.instance.evaluationDate().equal(evaluationDate);
        IndexManager.Instance.addFixing(INDEX, fixingDate, 0.020, false);

        SavedSettings saved = new SavedSettings();
        Settings.instance.evaluationDate().equal(otherEvaluationDate);
        IndexManager.Instance.clearHistories();
        saved.restore();

        // Settings are restored...
        assertDate(evaluationDate, Settings.instance.evaluationDate().getValue());
        // ...but SavedSettings never snapshots fixings.
        assertFalse(IndexManager.Instance.hasHistory(INDEX));
        assertNull(fixing(INDEX, fixingDate));
    }

    @Test
    void testNotifiersStayInTheirScope() throws Exception {
        Date rootDate = date(11, Month.JANUARY, 2024);
        Date workerDate = date(12, Month.JANUARY, 2024);
        Date innerDate = date(13, Month.JANUARY, 2024);
        Date laterRootDate = date(14, Month.JANUARY, 2024);

        Flag outerFlag = new Flag();
        outerFlag.registerWith(IndexManager.Instance.notifier(INDEX));

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            executor.submit(() -> {
                try (IndexManager.Scope scope = IndexManager.openIsolatedScope()) {
                    IndexManager.Instance.addFixing(INDEX, workerDate, 0.021, false);
                }
            }).get();

            assertFalse(outerFlag.isUp(),
                    "a fixing in another thread's isolated scope must not notify this scope");

            IndexManager.Instance.addFixing(INDEX, rootDate, 0.022, false);
            assertTrue(outerFlag.isUp());

            // An observer registered inside a scope belongs to that scope.
            Flag innerFlag = new Flag();
            try (IndexManager.Scope scope = IndexManager.openScope()) {
                innerFlag.registerWith(IndexManager.Instance.notifier(INDEX));
                IndexManager.Instance.addFixing(INDEX, innerDate, 0.023, false);
                assertTrue(innerFlag.isUp());
            }

            innerFlag.lower();
            IndexManager.Instance.addFixing(INDEX, laterRootDate, 0.024, false);
            assertFalse(innerFlag.isUp(),
                    "changes in the outer scope must not notify observers of a closed scope");
            innerFlag.unregisterWithAll();
        } finally {
            outerFlag.unregisterWithAll();
            executor.shutdownNow();
        }
    }

    @Test
    void testTwoThreadsDoNotLeakFixings() throws Exception {
        Date mainDate = date(15, Month.JANUARY, 2024);
        Date workerDate = date(16, Month.JANUARY, 2024);
        IndexManager.Instance.addFixing("MAIN_INDEX", mainDate, 0.025, false);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            executor.submit(() -> {
                // A new thread starts from its own empty root state.
                assertTrue(IndexManager.Instance.histories().isEmpty());
                assertFalse(IndexManager.Instance.hasHistory("MAIN_INDEX"));

                IndexManager.Instance.addFixing("WORKER_INDEX", workerDate, 0.026, false);
                assertFixing(0.026, fixing("WORKER_INDEX", workerDate));
                assertEquals(List.of("WORKER_INDEX"), IndexManager.Instance.histories());
            }).get();

            // The test thread is unaffected by the worker's fixings...
            assertFixing(0.025, fixing("MAIN_INDEX", mainDate));
            assertFalse(IndexManager.Instance.hasHistory("WORKER_INDEX"));
            assertEquals(List.of("MAIN_INDEX"), IndexManager.Instance.histories());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void testConcurrentIsolatedScopesDoNotLeakFixings() throws Exception {
        int workers = 4;
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch added = new CountDownLatch(workers);
        List<Future<Void>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < workers; ++i) {
                final int id = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    try (IndexManager.Scope scope = IndexManager.openIsolatedScope()) {
                        assertTrue(IndexManager.Instance.histories().isEmpty(),
                                "worker " + id + " inherited outside fixings");

                        String name = "ISO_INDEX_" + id;
                        Date fixingDate = date(17 + id, Month.JANUARY, 2024);
                        IndexManager.Instance.addFixing(name, fixingDate, 0.03 + id, false);
                        assertFixing(0.03 + id, fixing(name, fixingDate));

                        added.countDown();
                        assertTrue(added.await(10, TimeUnit.SECONDS));
                        assertEquals(1, IndexManager.Instance.histories().size(),
                                "worker " + id + " saw another scope's history");
                        assertEquals(name, IndexManager.Instance.histories().get(0));
                        assertFalse(IndexManager.Instance.hasHistory(
                                "ISO_INDEX_" + ((id + 1) % workers)));
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<Void> future : futures)
                future.get();
        } finally {
            pool.shutdownNow();
        }

        assertTrue(IndexManager.Instance.histories().isEmpty());
    }

    @Test
    void testClearThreadDropsStateAndScopes() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            executor.submit(() -> {
                Date outerDate = date(21, Month.JANUARY, 2024);
                Date innerDate = date(22, Month.JANUARY, 2024);
                IndexManager.Instance.addFixing(INDEX, outerDate, 0.027, false);
                IndexManager.Scope scope = IndexManager.openScope();
                IndexManager.Instance.addFixing("INNER_INDEX", innerDate, 0.028, false);

                IndexManager.clearThread();

                // A fresh empty root state; the open scope is gone.
                assertTrue(IndexManager.Instance.histories().isEmpty());
                assertNull(fixing(INDEX, outerDate));
                assertFalse(IndexManager.Instance.hasHistory("INNER_INDEX"));

                // Closing a scope from before clearThread cannot restore it.
                scope.close();
                scope.close();
                assertTrue(IndexManager.Instance.histories().isEmpty());

                // Leave the pooled thread with no retained state.
                IndexManager.clearThread();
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

    private static Double fixing(String name, Date fixingDate) {
        return IndexManager.Instance.getHistory(name).getValue(fixingDate);
    }

    private static void assertFixing(double expected, Double actual) {
        assertNotNull(actual, "missing fixing");
        assertEquals(expected, actual, 0.0);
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
