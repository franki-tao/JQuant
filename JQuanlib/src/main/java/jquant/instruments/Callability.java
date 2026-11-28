package jquant.instruments;

import jquant.Event;
import jquant.CashFlow;
import jquant.patterns.AcyclicVisitor;
import jquant.patterns.LazyObject;
import jquant.patterns.Visitor;
import jquant.time.Date;

import java.util.Optional;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Instrument callability.
 *
 * <p>Ported from QuantLib {@code ql/instruments/callabilityschedule.hpp}.
 * Official {@code Callability} derives from {@code Event}; in this port
 * {@link Event} is an interface, so the {@code Observable} machinery comes
 * from {@link LazyObject} (which has no calculation of its own here).
 */
public class Callability extends LazyObject implements Event {

    /** Type of the callability. */
    public enum Type {
        Call,
        Put
    }

    private final Bond.Price price_;
    private final Type type_;
    private final Date date_;

    public Callability(final Bond.Price price, Type type, final Date date) {
        price_ = price;
        type_ = type;
        date_ = date == null ? new Date() : date.copy();
    }

    public Bond.Price price() {
        QL_REQUIRE(price_.isValid(), "no price given");
        return price_;
    }

    public Type type() {
        return type_;
    }

    //! \name Event interface
    //@{
    @Override
    public Date date() {
        return date_.copy();
    }

    @Override
    public boolean hasOccurred(final Date refDate, Optional<Boolean> includeRefDate) {
        return CashFlow.hasOccurred(date_, refDate, includeRefDate);
    }
    //@}

    //! \name Visitability
    //@{
    @Override
    @SuppressWarnings("unchecked")
    public void accept(AcyclicVisitor v) {
        if (v instanceof Visitor) {
            ((Visitor<Callability>) v).visit(this);
        }
    }
    //@}

    /** Callability has no calculated state; the method satisfies
     *  {@link LazyObject}'s contract. */
    @Override
    protected void performCalculations() {
    }
}
