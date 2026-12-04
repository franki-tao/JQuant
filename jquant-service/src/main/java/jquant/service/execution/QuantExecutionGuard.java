package jquant.service.execution;

import jakarta.annotation.PreDestroy;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.cashflows.IborCoupon;
import jquant.indexes.IndexManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Runs JQuant calculations on a bounded pool of pricing workers and isolates
 * every request's process-wide QuantLib state.
 *
 * <p>Each task runs inside an isolated scope of all three per-thread facades:
 * {@link Settings}, {@link IndexManager} and {@link IborCoupon.Settings}. A
 * reused worker therefore starts from official defaults (a raw-null
 * evaluation date reads as today, no historic fixings, at-par coupons)
 * rather than inheriting the previous request's state. The scopes are closed
 * in reverse order in {@code finally}; {@code clearThread()} then drops any
 * remaining per-thread state before the worker takes another task.
 * {@link SavedSettings} and {@code clearHistories()} are kept as a
 * belt-and-suspenders snapshot inside the isolated scope.
 *
 * <p>Because the three facades are per-thread, a bounded pool is safe: two
 * concurrent requests cannot see each other's evaluation date, fixings or
 * at-par flag. The pool size defaults to
 * {@code min(availableProcessors, 16)} and can be overridden with
 * {@code jquant.execution.pool-size} (a positive value). The 16-thread cap
 * keeps the burst small on large machines; there is deliberately no cached
 * or unbounded pool.
 *
 * <p>Other process-wide QuantLib state (for example
 * {@code ObservableSettings} and compiled-in defaults) is not scoped here.
 *
 * <p>On shutdown the guard makes a best-effort attempt to clear one worker's
 * thread state, then interrupts the pool. Leftover thread-local state on the
 * remaining daemon workers dies with them at JVM exit.
 */
@Component
public class QuantExecutionGuard {

    /** Default upper bound for the pricing pool. */
    public static final int MAX_DEFAULT_POOL_SIZE = 16;

    private final ExecutorService executor;
    private final long timeoutSeconds;
    private final int poolSize;

    public QuantExecutionGuard(
            @Value("${jquant.execution.timeout-seconds:15}") long timeoutSeconds,
            @Value("${jquant.execution.pool-size:0}") int configuredPoolSize) {
        this.timeoutSeconds = timeoutSeconds;
        this.poolSize = configuredPoolSize > 0
                ? configuredPoolSize
                : Math.max(1, Math.min(Runtime.getRuntime().availableProcessors(), MAX_DEFAULT_POOL_SIZE));
        AtomicInteger workerNumber = new AtomicInteger(1);
        this.executor = Executors.newFixedThreadPool(poolSize, runnable -> {
            Thread thread = new Thread(runnable, "jquant-pricing-worker-" + workerNumber.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        });
    }

    /** Effective pool size, exposed for diagnostics and tests. */
    public int poolSize() {
        return poolSize;
    }

    public <T> T execute(Supplier<T> task) {
        Future<T> future = executor.submit(() -> {
            try (Settings.Scope settingsScope = Settings.openIsolatedScope();
                 IndexManager.Scope indexScope = IndexManager.openIsolatedScope();
                 IborCoupon.Settings.Scope iborScope = IborCoupon.Settings.openIsolatedScope()) {
                SavedSettings saved = new SavedSettings();
                try {
                    return task.get();
                } finally {
                    IndexManager.Instance.clearHistories();
                    saved.restore();
                }
            } finally {
                // Drop the scopes (already closed) and any state left behind
                // by the task, so a reused worker always starts clean.
                Settings.clearThread();
                IndexManager.clearThread();
                IborCoupon.Settings.clearThread();
            }
        });

        try {
            return future.get(timeoutSeconds, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new IllegalStateException("Pricing calculation exceeded timeout of " + timeoutSeconds + "s", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Pricing calculation interrupted", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Pricing calculation failed: " + cause.getMessage(), cause);
        }
    }

    @PreDestroy
    public void shutdown() {
        try {
            long waitSeconds = Math.min(5, Math.max(1, timeoutSeconds));
            executor.submit(() -> {
                Settings.clearThread();
                IndexManager.clearThread();
                IborCoupon.Settings.clearThread();
            }).get(waitSeconds, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // Still shut the workers down; leftover thread-local state dies with them.
        } finally {
            executor.shutdownNow();
        }
    }
}
