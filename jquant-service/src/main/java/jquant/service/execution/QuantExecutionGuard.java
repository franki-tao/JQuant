package jquant.service.execution;

import jakarta.annotation.PreDestroy;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.indexes.IndexManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Serializes JQuanlib calculations on a single pricing thread and isolates
 * each request's {@link Settings} evaluation context.
 *
 * <p>Each task runs inside {@link Settings#openIsolatedScope()}, so a reused
 * worker starts from official defaults (a raw-null evaluation date reads as
 * today) rather than inheriting the previous request's evaluation date.
 * {@link Settings.Scope#close()} is called in {@code finally} and is
 * idempotent. {@link IndexManager} histories are still process-wide and are
 * cleared after every request. {@link SavedSettings} is kept as a
 * belt-and-suspenders snapshot of the isolated scope.
 *
 * <p>{@link IndexManager} and {@code IborCoupon.Settings} remain process-wide,
 * so this guard keeps a single-thread executor and a request timeout. Do not
 * introduce a thread pool until those are isolated as well. On shutdown the
 * worker calls {@link Settings#clearThread()} before the executor is stopped.
 */
@Component
public class QuantExecutionGuard {

    private final ExecutorService executor;
    private final long timeoutSeconds;

    public QuantExecutionGuard(@Value("${jquant.execution.timeout-seconds:15}") long timeoutSeconds) {
        this.timeoutSeconds = timeoutSeconds;
        this.executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "jquant-pricing-worker");
            t.setDaemon(true);
            return t;
        });
    }

    public <T> T execute(Supplier<T> task) {
        Future<T> future = executor.submit(() -> {
            Settings.Scope scope = Settings.openIsolatedScope();
            SavedSettings saved = new SavedSettings();
            try {
                return task.get();
            } finally {
                IndexManager.Instance.clearHistories();
                saved.restore();
                scope.close();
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
            executor.submit(Settings::clearThread).get(waitSeconds, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // Still shut the worker down; leftover thread-local state dies with it.
        } finally {
            executor.shutdownNow();
        }
    }
}
