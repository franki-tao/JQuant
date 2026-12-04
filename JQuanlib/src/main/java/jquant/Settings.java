package jquant;

import jquant.patterns.Singleton;
import jquant.time.Date;
import jquant.time.TimeUtils;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;

/**
 * Global repository for run-time library settings.
 *
 * <p>The familiar API is kept: {@link #instance} is a stable facade object and
 * call sites continue to use
 * {@code Settings.instance.evaluationDate().equal(d)} and
 * {@code Settings.instance.evaluationDate().Date()}. The mutable state
 * (evaluation date and the three flags) lives in a per-thread stack of
 * {@link State} objects; every access through the facade resolves to the
 * state of the calling thread.
 *
 * <p>A thread that has not opened a scope uses a lazily created root state.
 * This keeps the existing {@code @BeforeEach}/{@code @AfterEach} pattern
 * working: setting the evaluation date on a test thread and restoring it
 * afterwards changes only that thread's root state.
 *
 * <p>{@link #openScope()} pushes a copy of the current state (nested
 * adjustment); {@link #openIsolatedScope()} pushes a fresh default state
 * (e.g. a request boundary on a pooled worker). Closing the returned
 * {@link Scope} restores the previous state. Each {@link State} owns its
 * {@link DateProxy}, so observers registered with
 * {@code Settings.instance.evaluationDate()} belong to the scope in which
 * they were registered. Instruments should therefore be built on the pricing
 * thread / inside the scope in which they will be priced.
 *
 * <p>The thread-local state is not inherited by new threads; a new thread
 * starts from its own default root state.
 *
 * <p>Pooled-thread callers must close their scopes (or call
 * {@link #clearThread()}) or the thread-local state and its observers are
 * retained for the life of the thread.
 */
public class Settings implements Singleton<Settings> {
    private static final class State {
        // Official default: null date, i.e. "not explicitly set"; Date()
        // then returns today's date.
        private final DateProxy evaluationDate_ = new DateProxy();
        private boolean includeReferenceDateEvents_ = false;
        private Optional<Boolean> includeTodaysCashFlows_ = Optional.empty();
        private boolean enforcesTodaysHistoricFixings_ = false;

        private State() {
        }

        private State(State other) {
            evaluationDate_.equal(other.evaluationDate_.getValue());
            includeReferenceDateEvents_ = other.includeReferenceDateEvents_;
            includeTodaysCashFlows_ = other.includeTodaysCashFlows_;
            enforcesTodaysHistoricFixings_ = other.enforcesTodaysHistoricFixings_;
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

    public static Settings instance = new Settings();

    private Settings() {
    }

    /** Alias for the {@link #instance} facade. */
    public static Settings instance() {
        return instance;
    }

    private static State currentState() {
        return states_.get().peek();
    }

    /**
     * Runs a block with a copy of the current settings; closing the scope
     * restores the previous state. Scopes must be closed in the reverse order
     * in which they were opened. Closing an outer scope first also discards
     * scopes opened after it, so a later close of those is a no-op.
     *
     * <p>Pooled-thread callers must close the returned scope (try-with-
     * resources is recommended); otherwise the thread-local state leaks.
     */
    public static Scope openScope() {
        Deque<State> stack = states_.get();
        State state = new State(currentState());
        stack.push(state);
        return new Scope(state);
    }

    /**
     * Runs a block with a fresh default state (null evaluation date, official
     * default flags); closing the scope restores the previous state. This is
     * the recommended request boundary on a pooled thread.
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
     * Drops the calling thread's settings state, including any open scopes.
     * A subsequent access lazily creates a fresh default root state. Open
     * scopes from before the call can no longer restore anything and their
     * close is a no-op.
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

    //! the date at which pricing is to be performed.
    /*! Client code can inspect the evaluation date, as in:
        \code
        Date d = Settings::instance().evaluationDate();
        \endcode
        where today's date is returned if the evaluation date is
        set to the null date (its default value;) can set it to a
        new value, as in:
        \code
        Settings::instance().evaluationDate() = d;
        \endcode
        and can register with it, as in:
        \code
        registerWith(Settings::instance().evaluationDate());
        \endcode
        to be notified when it is set to a new value.
        \warning a notification is not sent when the evaluation
                 date changes for natural causes---i.e., a date
                 was not explicitly set (which results in today's
                 date being used for pricing) and the current date
                 changes as the clock strikes midnight.
    */
    public DateProxy evaluationDate() {
        return currentState().evaluationDate_;
    }
    /*! Call this to prevent the evaluation date to change at
        midnight (and, incidentally, to gain quite a bit of
        performance.)  If no evaluation date was previously set,
        it is equivalent to setting the evaluation date to
        Date::todaysDate(); if an evaluation date other than
        Date() was already set, it has no effect.
    */
    public void anchorEvaluationDate() {
        State state = currentState();
        // set to today's date if not already set.
        if (TimeUtils.equals(state.evaluationDate_.getValue(), new Date()))
            state.evaluationDate_.equal(Date.todaysDate());
        // If set, no-op since the date is already anchored.
    }
    /*! Call this to reset the evaluation date to
        Date::todaysDate() and allow it to change at midnight.  It
        is equivalent to setting the evaluation date to Date().
        This comes at the price of losing some performance, since
        the evaluation date is re-evaluated each time it is read.
    */
    public void resetEvaluationDate() {
        currentState().evaluationDate_.equal(new Date());
    }
    /*! This flag specifies whether or not Events occurring on the reference
        date should, by default, be taken into account as not happened yet.
        It can be overridden locally when calling the Event::hasOccurred
        method.
    */
    // 支持对返回值修改
    public boolean includeReferenceDateEvents() {
        return currentState().includeReferenceDateEvents_;
    }
    public void setIncludeReferenceDateEvents(boolean includeReferenceDateEvents) {
        currentState().includeReferenceDateEvents_ = includeReferenceDateEvents;
    }
    /*! If set, this flag specifies whether or not CashFlows
        occurring on today's date should enter the NPV.  When the
        NPV date (i.e., the date at which the cash flows are
        discounted) equals today's date, this flag overrides the
        behavior chosen for includeReferenceDate. It cannot be overridden
        locally when calling the CashFlow::hasOccurred method.
    */
    public Optional<Boolean> includeTodaysCashFlows() {
        return currentState().includeTodaysCashFlows_;
    }
    public void setIncludeTodaysCashFlows(Optional<Boolean> value) {
        currentState().includeTodaysCashFlows_ =
                value == null ? Optional.empty() : value;
    }
    public void setIncludeTodaysCashFlows(Boolean value) {
        currentState().includeTodaysCashFlows_ =
                value == null ? Optional.empty() : Optional.of(value);
    }
    public void setIncludeTodaysCashFlows(boolean value) {
        currentState().includeTodaysCashFlows_ = Optional.of(value);
    }

    public boolean enforcesTodaysHistoricFixings() {
        return currentState().enforcesTodaysHistoricFixings_;
    }
    public void setEnforcesTodaysHistoricFixings(boolean todaysCashFlows) {
        currentState().enforcesTodaysHistoricFixings_ = todaysCashFlows;
    }
}
