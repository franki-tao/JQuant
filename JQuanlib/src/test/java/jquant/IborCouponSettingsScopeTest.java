package jquant;

import jquant.cashflows.IborCoupon;
import jquant.indexes.IndexManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Scoping of {@link IborCoupon.Settings}.
 *
 * <p>The at-par flag lives in a per-thread stack of states. A thread without
 * an open scope uses its own root state (official default: at-par coupons).
 * {@link IborCoupon.Settings#openScope()} copies the current flag;
 * {@link IborCoupon.Settings#openIsolatedScope()} starts from the official
 * default.
 *
 * <p>Official quirk kept: the C++ comments on {@code createAtParCoupons()} and
 * {@code createIndexedCoupons()} are swapped relative to their
 * implementations. The methods still set the flag to {@code true} and
 * {@code false} respectively.
 */
public class IborCouponSettingsScopeTest {

    private SavedSettings savedSettings_;
    private boolean savedAtPar_;

    @BeforeEach
    void setUp() {
        savedSettings_ = new SavedSettings();
        IndexManager.Instance.clearHistories();
        savedAtPar_ = IborCoupon.Settings.instance().usingAtParCoupons();
        IborCoupon.Settings.instance().createAtParCoupons();
    }

    @AfterEach
    void tearDown() {
        IndexManager.Instance.clearHistories();
        savedSettings_.restore();
        if (savedAtPar_)
            IborCoupon.Settings.instance().createAtParCoupons();
        else
            IborCoupon.Settings.instance().createIndexedCoupons();
    }

    @Test
    void testOfficialDefaultOnFreshRootIsAtPar() {
        // clearThread makes the next access create a fresh root state.
        IborCoupon.Settings.clearThread();

        assertTrue(IborCoupon.Settings.instance().usingAtParCoupons(),
                "official default has no QL_USE_INDEXED_COUPON switch and is at-par");
    }

    @Test
    void testCreateIndexedAndAtPar() {
        IborCoupon.Settings settings = IborCoupon.Settings.instance();
        assertTrue(settings.usingAtParCoupons());

        // Official implementation sets false. (The C++ comment on this
        // method is swapped; it is kept as an official quirk.)
        settings.createIndexedCoupons();
        assertFalse(settings.usingAtParCoupons());

        // Official implementation sets true. (The C++ comment is swapped.)
        settings.createAtParCoupons();
        assertTrue(settings.usingAtParCoupons());
    }

    @Test
    void testNestedScopeCopiesAndRestoresFlag() {
        IborCoupon.Settings settings = IborCoupon.Settings.instance();
        settings.createAtParCoupons();

        try (IborCoupon.Settings.Scope outer = IborCoupon.Settings.openScope()) {
            assertTrue(settings.usingAtParCoupons());

            settings.createIndexedCoupons();
            assertFalse(settings.usingAtParCoupons());

            try (IborCoupon.Settings.Scope inner = IborCoupon.Settings.openScope()) {
                assertFalse(settings.usingAtParCoupons());

                settings.createAtParCoupons();
                assertTrue(settings.usingAtParCoupons());
            }

            // Closing the inner scope restores the outer flag.
            assertFalse(settings.usingAtParCoupons());
        }

        // Closing the outer scope restores the thread's root flag.
        assertTrue(settings.usingAtParCoupons());

        // The same copy/restore rule in the other direction.
        settings.createIndexedCoupons();
        try (IborCoupon.Settings.Scope scope = IborCoupon.Settings.openScope()) {
            assertFalse(settings.usingAtParCoupons());
            settings.createAtParCoupons();
            assertTrue(settings.usingAtParCoupons());
        }
        assertFalse(settings.usingAtParCoupons());
    }

    @Test
    void testIsolatedScopeResetsToOfficialAtParDefault() {
        IborCoupon.Settings settings = IborCoupon.Settings.instance();
        settings.createIndexedCoupons();
        assertFalse(settings.usingAtParCoupons());

        try (IborCoupon.Settings.Scope scope = IborCoupon.Settings.openIsolatedScope()) {
            assertTrue(settings.usingAtParCoupons(),
                    "an isolated scope must start from the official at-par default");

            settings.createIndexedCoupons();
            assertFalse(settings.usingAtParCoupons());
        }

        // Changes inside the isolated scope are discarded on close.
        assertFalse(settings.usingAtParCoupons());
    }

    @Test
    void testTwoThreadsDoNotLeakFlag() throws Exception {
        IborCoupon.Settings.instance().createIndexedCoupons(); // main: false

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            executor.submit(() -> {
                // A new thread starts from its own official-default root.
                assertTrue(IborCoupon.Settings.instance().usingAtParCoupons());
                IborCoupon.Settings.instance().createIndexedCoupons();
                assertFalse(IborCoupon.Settings.instance().usingAtParCoupons());
            }).get();

            assertFalse(IborCoupon.Settings.instance().usingAtParCoupons(),
                    "the worker changed the test thread's flag");

            IborCoupon.Settings.instance().createAtParCoupons();
            assertTrue(IborCoupon.Settings.instance().usingAtParCoupons());
            assertFalse(executor.submit(
                            () -> IborCoupon.Settings.instance().usingAtParCoupons()).get(),
                    "the test thread changed the worker's flag");
        } finally {
            executor.submit(IborCoupon.Settings::clearThread).get();
            executor.shutdownNow();
        }
    }

    @Test
    void testConcurrentIsolatedScopesDoNotLeakFlag() throws Exception {
        IborCoupon.Settings.instance().createIndexedCoupons(); // main: false

        int workers = 4;
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch changed = new CountDownLatch(workers);
        List<Future<Void>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < workers; ++i) {
                final int id = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    try (IborCoupon.Settings.Scope scope =
                                 IborCoupon.Settings.openIsolatedScope()) {
                        assertTrue(IborCoupon.Settings.instance().usingAtParCoupons(),
                                "worker " + id + " inherited a non-default flag");

                        if (id % 2 == 0)
                            IborCoupon.Settings.instance().createIndexedCoupons();
                        else
                            IborCoupon.Settings.instance().createAtParCoupons();
                        assertEquals(id % 2 != 0,
                                IborCoupon.Settings.instance().usingAtParCoupons());

                        changed.countDown();
                        assertTrue(changed.await(10, TimeUnit.SECONDS));
                        assertEquals(id % 2 != 0,
                                IborCoupon.Settings.instance().usingAtParCoupons(),
                                "worker " + id + " saw another scope's flag");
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

        assertFalse(IborCoupon.Settings.instance().usingAtParCoupons());
    }

    @Test
    void testClearThreadDropsStateAndScopes() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            executor.submit(() -> {
                IborCoupon.Settings.instance().createIndexedCoupons();
                assertFalse(IborCoupon.Settings.instance().usingAtParCoupons());

                IborCoupon.Settings.Scope scope = IborCoupon.Settings.openScope();
                IborCoupon.Settings.instance().createAtParCoupons();
                assertTrue(IborCoupon.Settings.instance().usingAtParCoupons());

                IborCoupon.Settings.clearThread();

                // A fresh default root state; the open scope is gone.
                assertTrue(IborCoupon.Settings.instance().usingAtParCoupons());

                // Closing a scope from before clearThread cannot restore it.
                scope.close();
                scope.close();
                assertTrue(IborCoupon.Settings.instance().usingAtParCoupons());

                IborCoupon.Settings.clearThread();
            }).get();
        } finally {
            executor.shutdownNow();
        }
    }
}
