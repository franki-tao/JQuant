package jquant.indexes;

import jquant.TimeSeries;
import jquant.indexes.util.FuncDateValid;
import jquant.patterns.Observable;
import jquant.patterns.ObservableSettings;
import jquant.patterns.Observer;
import jquant.patterns.Singleton;
import jquant.time.Date;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.math.MathUtils.close;

//! global repository for past index fixings
/**
 * Repository for historical index fixings.
 *
 * <p>{@link #Instance} is a stable facade; the mutable state (histories and
 * notifiers) lives in a per-thread stack of {@link State} objects and every
 * access through the facade resolves to the state of the calling thread. This
 * mirrors the official per-session singleton ({@code thread_local} with
 * {@code QL_ENABLE_SESSIONS}) and adds the same stack semantics as
 * {@link jquant.Settings}:
 *
 * <ul>
 *   <li>{@link #openScope()} pushes a deep copy of the current histories and a
 *       fresh notifier map. Inner mutations do not leak to the outer history;
 *       observers belong to the scope in which they registered.</li>
 *   <li>{@link #openIsolatedScope()} pushes a fresh empty state, e.g. as a
 *       request boundary on a pooled worker.</li>
 *   <li>{@link #clearThread()} drops the calling thread's stack; a later
 *       access lazily creates a new empty root state, and closing a scope
 *       opened before the clear is a no-op.</li>
 * </ul>
 *
 * <p>A thread that has not opened a scope uses a lazily created empty root
 * state, so the existing {@code @BeforeEach}/{@code @AfterEach} pattern
 * ({@code clearHistories()} then {@code SavedSettings.restore()}) keeps
 * working.
 *
 * <p>Index names remain case insensitive. The thread-local state is not
 * inherited by new threads.
 */
public class IndexManager implements Singleton<IndexManager> {
    public static IndexManager Instance = new IndexManager();

    private static final class State {
        private final TreeMap<String, TimeSeries<Double>> data_;
        private final TreeMap<String, Observable> notifiers_;

        private State() {
            data_ = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            notifiers_ = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        }

        private State(State other) {
            data_ = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (Map.Entry<String, TimeSeries<Double>> entry : other.data_.entrySet()) {
                TimeSeries<Double> source = entry.getValue();
                List<Date> sourceDates = source.dates();
                List<Date> dates = new ArrayList<>(sourceDates.size());
                for (Date date : sourceDates)
                    dates.add(date.copy());
                data_.put(entry.getKey(), new TimeSeries<>(dates, source.values()));
            }
            // Observers belong to the scope in which they registered, as in
            // Settings.DateProxy; a scope gets a fresh notifier map.
            notifiers_ = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        }
    }

    /**
     * The state stack of the calling thread. The bottom element is the
     * thread's root state; each open scope pushes one additional state.
     */
    private static final ThreadLocal<Deque<State>> states_ =
            ThreadLocal.withInitial(() -> {
                Deque<State> stack = new ArrayDeque<>();
                stack.push(new State());
                return stack;
            });

    private IndexManager() {
    }

    private static State currentState() {
        return states_.get().peek();
    }

    /**
     * Runs a block with a deep copy of the current histories and a fresh
     * notifier map; closing the scope restores the previous state. Scopes
     * must be closed in the reverse order in which they were opened. Closing
     * an outer scope first also discards scopes opened after it, so a later
     * close of those is a no-op.
     *
     * <p>Pooled-thread callers must close the returned scope
     * (try-with-resources is recommended); otherwise the thread-local state
     * leaks.
     */
    public static Scope openScope() {
        Deque<State> stack = states_.get();
        State state = new State(currentState());
        stack.push(state);
        return new Scope(state);
    }

    /**
     * Runs a block with a fresh empty state, e.g. as the request boundary on a
     * pooled thread; closing the scope restores the previous state.
     *
     * <p>Pooled-thread callers must close the returned scope.
     */
    public static Scope openIsolatedScope() {
        Deque<State> stack = states_.get();
        State state = new State();
        stack.push(state);
        return new Scope(state);
    }

    /**
     * Drops the calling thread's index-manager state, including any open
     * scopes. A subsequent access lazily creates a fresh empty root state.
     * Open scopes from before the call can no longer restore anything and
     * their close is a no-op.
     */
    public static void clearThread() {
        states_.remove();
    }

    /**
     * Handle returned by {@link #openScope()} and
     * {@link #openIsolatedScope()}. {@link #close()} pops the scope once; a
     * second call is a no-op.
     */
    public static final class Scope implements AutoCloseable {
        private final State state_;
        private boolean closed_ = false;

        private Scope(State state) {
            state_ = state;
        }

        @Override
        public void close() {
            if (closed_)
                return;
            closed_ = true;
            Deque<State> stack = states_.get();
            if (!stack.contains(state_))
                return; // the thread state was cleared while this scope was open
            // Drop scopes opened after this one (out-of-order close), then
            // this scope itself. Never removes the thread's root state.
            while (!stack.isEmpty() && stack.peek() != state_)
                stack.pop();
            if (!stack.isEmpty())
                stack.pop();
        }
    }

    //! returns all names of the indexes for which fixings were stored
    public List<String> histories() {
        return currentState().data_.keySet().stream().toList();
    }

    //! clears all stored fixings
    public void clearHistories() {
        State state = currentState();
        state.data_.clear();
        for (Observable notifier : state.notifiers_.values())
            notifier.notifyObservers();
    }

    // deprecated in order to be moved into the private section
    /*! \deprecated Use Index::hasHistoricalFixing instead.
                    Deprecated in version 1.37.
    */
    public boolean hasHistory(String name) {
        return currentState().data_.containsKey(name);
    }

    /*! \deprecated Use Index::timeSeries instead.
                    Deprecated in version 1.37.
    */
    public final TimeSeries<Double> getHistory(final String name) {
        TimeSeries<Double> history = currentState().data_.get(name);
        // Official getHistory returns data_[name], which inserts an empty
        // series on a miss. The Java port intentionally returns a fresh empty
        // series without mutating the repository; preserve that behaviour.
        return history == null ? new TimeSeries<>() : history;
    }

    /*! \deprecated Use Index::clearFixings instead.
                    Deprecated in version 1.37.
    */
    public void clearHistory(final String name) {
        State state = currentState();
        state.data_.remove(name);
        Observable notifier = state.notifiers_.get(name);
        if (notifier != null)
            notifier.notifyObservers();
    }

    /*! \deprecated Use Index::hasHistoricalFixing instead.
                    Deprecated in version 1.37.
    */
    public boolean hasHistoricalFixing(final String name, final Date fixingDate) {
        TimeSeries<Double> history = currentState().data_.get(name);
        return history != null && history.getValue(fixingDate) != null;
    }

    /*! \deprecated Use Index::addFixings instead.
                    Deprecated in version 1.37.
    */
    public void setHistory(final String name, final TimeSeries<Double> fixing) {
        QL_REQUIRE(fixing != null, "null fixing history");
        currentState().data_.put(name, fixing);
        notifier(name).notifyObservers();
    }

    /*! \deprecated Register with the relevant index instead.
                    Deprecated in version 1.37.
    */
    public Observable notifier(final String name) {
        return currentState().notifiers_.computeIfAbsent(name, key -> new IndexNotifier());
    }

    public void addFixing(final String name,
                          final Date fixingDate,
                          double fixing,
                          boolean forceOverwrite) {
        addFixings(name, List.of(fixingDate), List.of(fixing), forceOverwrite, null);
    }

    public void addFixings(final String name, List<Date> dates, List<Double> values,
                           boolean forceOverwrite, FuncDateValid isValidFixingDate) {
        QL_REQUIRE(dates != null && values != null && dates.size() == values.size(),
                "dates and values must have the same size");
        TimeSeries<Double> history = currentState().data_.computeIfAbsent(
                name, key -> new TimeSeries<>());
        boolean updated = false;
        boolean invalid = false;
        boolean duplicated = false;
        Date invalidDate = new Date();
        Date duplicatedDate = new Date();
        double invalidValue = Double.NaN;
        double duplicatedValue = Double.NaN;
        for (int i = 0; i < dates.size(); ++i) {
            Date date = dates.get(i);
            double value = values.get(i);
            boolean validFixing = isValidFixingDate == null || isValidFixingDate.value(date);
            if (!validFixing) {
                invalid = true;
                invalidDate = date;
                invalidValue = value;
                continue;
            }
            Double current = history.getValue(date);
            if (current == null) {
                history.insert(date, value);
                updated = true;
            } else if (close(current, value)) {
                continue;
            } else if (forceOverwrite) {
                history.insert(date, value);
                updated = true;
            } else {
                duplicated = true;
                duplicatedDate = date;
                duplicatedValue = value;
            }
        }
        if (updated)
            notifier(name).notifyObservers();
        QL_REQUIRE(!invalid, "At least one invalid fixing provided: "
                + invalidDate.weekday() + " " + invalidDate + ", " + invalidValue);
        QL_REQUIRE(!duplicated, "At least one duplicated fixing provided: "
                + duplicatedDate + ", " + duplicatedValue
                + " while " + history.getValue(duplicatedDate)
                + " value is already present");
    }

    private static final class IndexNotifier implements Observable {
        private final Set<Observer> observers = new HashSet<>();

        @Override
        public void registerObserver(Observer o) {
            observers.add(o);
        }

        @Override
        public void unregisterObserver(Observer o) {
            observers.remove(o);
        }

        @Override
        public void notifyObservers() {
            if (!ObservableSettings.getInstance().isUpdatesEnabled()) {
                ObservableSettings.getInstance().registerDeferred(observers);
            } else {
                for (Observer observer : Set.copyOf(observers)) {
                    try {
                        observer.update();
                    } catch (Exception e) {
                        System.err.println("Error notifying observer: " + e.getMessage());
                    }
                }
            }
        }
    }
}
