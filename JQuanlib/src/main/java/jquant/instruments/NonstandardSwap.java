package jquant.instruments;

import jquant.CashFlow;
import jquant.cashflows.FixedRateLeg;
import jquant.cashflows.IborLeg;
import jquant.cashflows.OvernightLeg;
import jquant.cashflows.RateAveraging;
import jquant.cashflows.Redemption;
import jquant.indexes.IborIndex;
import jquant.indexes.OvernightIndex;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.DayCounter;
import jquant.time.Schedule;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.math.MathUtils.QL_EPSILON;
import static jquant.math.MathUtils.close;

/**
 * Vanilla swap but possibly with period-dependent nominal and strike.
 *
 * <p>Port of QuantLib's {@code NonstandardSwap} in
 * {@code ql/instruments/nonstandardswap.{hpp,cpp}}: the two official value
 * constructors with scalar and vector gearing/spreads, including the
 * intermediate and final capital-exchange branches of {@code init()}, plus
 * the conversion constructor. The official conversion constructor takes a
 * {@code FixedVsFloatingSwap}; in this port {@code FixedVsFloatingSwap} is an
 * interface implemented by {@link VanillaSwap} and
 * {@link OvernightIndexedSwap}, whose inspectors do not expose payment lag,
 * payment calendar, or per-coupon nominals. A concrete conversion constructor
 * therefore takes {@link MultipleResetsSwap}, which provides those
 * inspectors, instead of adding them to the shared interface.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/nonstandardswap.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/nonstandardswap.cpp
 */
public class NonstandardSwap extends Swap {
    private final Swap.Type type_;
    private final List<Double> fixedNominal_;
    private final List<Double> floatingNominal_;
    private final Schedule fixedSchedule_;
    private final List<Double> fixedRate_;
    private final DayCounter fixedDayCount_;
    private final Schedule floatingSchedule_;
    private final IborIndex iborIndex_;
    private final List<Double> spread_;
    private final List<Double> gearing_;
    private final boolean singleSpreadAndGearing_;
    private final DayCounter floatingDayCount_;
    private final BusinessDayConvention paymentConvention_;
    private final int paymentLag_;
    private final Calendar paymentCalendar_;
    private final boolean intermediateCapitalExchange_;
    private final boolean finalCapitalExchange_;

    // Overnight-index options. The official conversion constructor copies
    // these from an OvernightIndexedSwap; a MultipleResetsSwap keeps the
    // official default values.
    private boolean telescopicValueDates_ = false;
    private RateAveraging averagingMethod_ = RateAveraging.Compound;
    private Integer lookbackDays_ = null;
    private int lockoutDays_ = 0;
    private boolean applyObservationShift_ = false;

    /**
     * Official conversion constructor. A standard leg may carry fewer
     * nominals than coupons; the last notional is then repeated, as in the
     * official {@code resize(..., back())} calls.
     */
    public NonstandardSwap(final MultipleResetsSwap fromVanilla) {
        super(2);

        type_ = fromVanilla.type();
        fixedNominal_ = new ArrayList<>(fromVanilla.fixedNominals());
        floatingNominal_ = new ArrayList<>(fromVanilla.floatingNominals());
        fixedSchedule_ = fromVanilla.fixedSchedule();
        fixedRate_ = new ArrayList<>(Collections.<Double>nCopies(
                fromVanilla.fixedLeg().size(), fromVanilla.fixedRate()));
        fixedDayCount_ = fromVanilla.fixedDayCount();
        floatingSchedule_ = fromVanilla.floatingSchedule();
        iborIndex_ = fromVanilla.iborIndex();
        spread_ = new ArrayList<>(Collections.<Double>nCopies(
                fromVanilla.floatingLeg().size(), fromVanilla.spread()));
        gearing_ = new ArrayList<>(Collections.<Double>nCopies(
                fromVanilla.floatingLeg().size(), 1.0));
        singleSpreadAndGearing_ = true;
        floatingDayCount_ = fromVanilla.floatingDayCount();
        paymentConvention_ = fromVanilla.paymentConvention();
        paymentLag_ = fromVanilla.paymentLag();
        paymentCalendar_ = fromVanilla.paymentCalendar();
        intermediateCapitalExchange_ = false;
        finalCapitalExchange_ = false;

        // Standard legs repeat the last notional when the input vector is shorter.
        resize(fixedNominal_, fromVanilla.fixedLeg().size());
        resize(floatingNominal_, fromVanilla.floatingLeg().size());

        init();
    }

    /**
     * Official conversion constructor from any fixed-vs-floating swap.
     * Observation conventions are preserved when the source is an
     * {@link OvernightIndexedSwap}.
     */
    public NonstandardSwap(final FixedVsFloatingSwap fromVanilla) {
        super(2);

        type_ = fromVanilla.swapType();
        fixedNominal_ = new ArrayList<>(fromVanilla.fixedNominals());
        floatingNominal_ = new ArrayList<>(fromVanilla.floatingNominals());
        fixedSchedule_ = fromVanilla.fixedSchedule();
        fixedRate_ = new ArrayList<>(Collections.<Double>nCopies(
                fromVanilla.fixedLeg().size(), fromVanilla.fixedRate()));
        fixedDayCount_ = fromVanilla.fixedDayCount();
        floatingSchedule_ = fromVanilla.floatingSchedule();
        iborIndex_ = fromVanilla.iborIndex();
        spread_ = new ArrayList<>(Collections.<Double>nCopies(
                fromVanilla.floatingLeg().size(), fromVanilla.spread()));
        gearing_ = new ArrayList<>(Collections.<Double>nCopies(
                fromVanilla.floatingLeg().size(), 1.0));
        singleSpreadAndGearing_ = true;
        floatingDayCount_ = fromVanilla.floatingDayCount();
        paymentConvention_ = fromVanilla.paymentConvention();
        paymentLag_ = fromVanilla.paymentLag();
        paymentCalendar_ = fromVanilla.paymentCalendar();
        intermediateCapitalExchange_ = false;
        finalCapitalExchange_ = false;

        // Standard legs repeat the last notional when the input vector is shorter.
        resize(fixedNominal_, fromVanilla.fixedLeg().size());
        resize(floatingNominal_, fromVanilla.floatingLeg().size());

        if (fromVanilla instanceof OvernightIndexedSwap ois) {
            telescopicValueDates_ = ois.telescopicValueDates();
            averagingMethod_ = ois.averagingMethod();
            lookbackDays_ = ois.lookbackDays();
            lockoutDays_ = ois.lockoutDays();
            applyObservationShift_ = ois.applyObservationShift();
        }

        init();
    }

    /**
     * Official value constructor with scalar gearing and spread.
     * {@code std::optional<BusinessDayConvention>} is mapped to a nullable
     * argument; {@code std::nullopt} means the floating schedule's business
     * day convention. A null calendar stands for the official empty
     * {@code Calendar()}.
     */
    public NonstandardSwap(final Swap.Type type,
                           final List<Double> fixedNominal,
                           final List<Double> floatingNominal,
                           final Schedule fixedSchedule,
                           final List<Double> fixedRate,
                           final DayCounter fixedDayCount,
                           final Schedule floatingSchedule,
                           final IborIndex iborIndex,
                           final double gearing,
                           final double spread,
                           final DayCounter floatingDayCount,
                           final boolean intermediateCapitalExchange,
                           final boolean finalCapitalExchange,
                           final BusinessDayConvention paymentConvention,
                           final int paymentLag,
                           final Calendar paymentCalendar) {
        super(2);

        type_ = type;
        fixedNominal_ = new ArrayList<>(fixedNominal);
        floatingNominal_ = new ArrayList<>(floatingNominal);
        fixedSchedule_ = fixedSchedule;
        fixedRate_ = new ArrayList<>(fixedRate);
        fixedDayCount_ = fixedDayCount;
        floatingSchedule_ = floatingSchedule;
        iborIndex_ = iborIndex;
        spread_ = new ArrayList<>(Collections.<Double>nCopies(
                floatingNominal.size(), spread));
        gearing_ = new ArrayList<>(Collections.<Double>nCopies(
                floatingNominal.size(), gearing));
        singleSpreadAndGearing_ = true;
        floatingDayCount_ = floatingDayCount;
        paymentConvention_ = paymentConvention != null
                ? paymentConvention : floatingSchedule.businessDayConvention();
        paymentLag_ = paymentLag;
        paymentCalendar_ = paymentCalendar;
        intermediateCapitalExchange_ = intermediateCapitalExchange;
        finalCapitalExchange_ = finalCapitalExchange;

        init();
    }

    /** Official value constructor with vector gearing and spreads. */
    public NonstandardSwap(final Swap.Type type,
                           final List<Double> fixedNominal,
                           final List<Double> floatingNominal,
                           final Schedule fixedSchedule,
                           final List<Double> fixedRate,
                           final DayCounter fixedDayCount,
                           final Schedule floatingSchedule,
                           final IborIndex iborIndex,
                           final List<Double> gearing,
                           final List<Double> spread,
                           final DayCounter floatingDayCount,
                           final boolean intermediateCapitalExchange,
                           final boolean finalCapitalExchange,
                           final BusinessDayConvention paymentConvention,
                           final int paymentLag,
                           final Calendar paymentCalendar) {
        super(2);

        type_ = type;
        fixedNominal_ = new ArrayList<>(fixedNominal);
        floatingNominal_ = new ArrayList<>(floatingNominal);
        fixedSchedule_ = fixedSchedule;
        fixedRate_ = new ArrayList<>(fixedRate);
        fixedDayCount_ = fixedDayCount;
        floatingSchedule_ = floatingSchedule;
        iborIndex_ = iborIndex;
        spread_ = new ArrayList<>(spread);
        gearing_ = new ArrayList<>(gearing);
        singleSpreadAndGearing_ = false;
        floatingDayCount_ = floatingDayCount;
        paymentConvention_ = paymentConvention != null
                ? paymentConvention : floatingSchedule.businessDayConvention();
        paymentLag_ = paymentLag;
        paymentCalendar_ = paymentCalendar;
        intermediateCapitalExchange_ = intermediateCapitalExchange;
        finalCapitalExchange_ = finalCapitalExchange;

        init();
    }

    /** Convenience overload: no capital exchange and official defaults for
        the payment convention (floating schedule's), lag (0) and calendar
        (empty). */
    public NonstandardSwap(final Swap.Type type,
                           final List<Double> fixedNominal,
                           final List<Double> floatingNominal,
                           final Schedule fixedSchedule,
                           final List<Double> fixedRate,
                           final DayCounter fixedDayCount,
                           final Schedule floatingSchedule,
                           final IborIndex iborIndex,
                           final List<Double> gearing,
                           final List<Double> spread,
                           final DayCounter floatingDayCount) {
        this(type, fixedNominal, floatingNominal, fixedSchedule, fixedRate,
                fixedDayCount, floatingSchedule, iborIndex, gearing, spread,
                floatingDayCount, false, false, null, 0, null);
    }

    private static void resize(final List<Double> values, int size) {
        // Official back() is undefined on an empty vector; the conversion
        // constructor always starts from a non-empty nominal vector.
        while (!values.isEmpty() && values.size() < size)
            values.add(values.get(values.size() - 1));
        if (values.size() > size)
            values.subList(size, values.size()).clear();
    }

    /** Official {@code NonstandardSwap::init()} (capital exchange omitted). */
    private void init() {
        QL_REQUIRE(fixedNominal_.size() == fixedRate_.size(),
                "Fixed nominal size (" + fixedNominal_.size()
                        + ") does not match fixed rate size ("
                        + fixedRate_.size() + ")");

        QL_REQUIRE(fixedNominal_.size() == fixedSchedule_.size() - 1,
                "Fixed nominal size (" + fixedNominal_.size()
                        + ") does not match schedule size ("
                        + fixedSchedule_.size() + ") - 1");

        QL_REQUIRE(floatingNominal_.size() == floatingSchedule_.size() - 1,
                "Floating nominal size (" + floatingNominal_.size()
                        + ") does not match schedule size ("
                        + floatingSchedule_.size() + ") - 1");

        QL_REQUIRE(floatingNominal_.size() == spread_.size(),
                "Floating nominal size (" + floatingNominal_.size()
                        + ") does not match spread size (" + spread_.size() + ")");

        QL_REQUIRE(floatingNominal_.size() == gearing_.size(),
                "Floating nominal size (" + floatingNominal_.size()
                        + ") does not match gearing size (" + gearing_.size() + ")");

        // If the gearing is zero then the Ibor leg would be set up with fixed
        // coupons, which makes trouble here. Enforce the gearing to be non-zero.
        for (int i = 0; i < gearing_.size(); ++i) {
            if (close(gearing_.get(i), 0.0))
                gearing_.set(i, QL_EPSILON);
        }

        legs_.set(0, new FixedRateLeg(fixedSchedule_)
                .withNotionals(fixedNominal_)
                .withCouponRates(fixedRate_, fixedDayCount_)
                .withPaymentAdjustment(paymentConvention_)
                .withPaymentLag(paymentLag_)
                .withPaymentCalendar(
                        paymentCalendar_ == null || paymentCalendar_.empty()
                                ? fixedSchedule_.calendar() : paymentCalendar_)
                .leg());

        // The Ibor/overnight legs replace an empty payment calendar with the
        // leg schedule's calendar internally; pass that calendar explicitly so
        // the Java leg builders never receive a null calendar.
        Calendar floatingPaymentCalendar =
                paymentCalendar_ == null || paymentCalendar_.empty()
                        ? floatingSchedule_.calendar() : paymentCalendar_;

        if (iborIndex_ instanceof OvernightIndex overnightIndex) {
            // Only compounded averaging is supported; OvernightLeg uses it by default.
            legs_.set(1, new OvernightLeg(floatingSchedule_, overnightIndex)
                    .withNotionals(floatingNominal_)
                    .withPaymentDayCounter(floatingDayCount_)
                    .withPaymentAdjustment(paymentConvention_)
                    .withPaymentLag(paymentLag_)
                    .withPaymentCalendar(floatingPaymentCalendar)
                    .withSpreads(spread_)
                    .withGearings(gearing_)
                    .withTelescopicValueDates(telescopicValueDates_)
                    .withAveragingMethod(averagingMethod_)
                    .withLookbackDays(lookbackDays_)
                    .withLockoutDays(lockoutDays_)
                    .withObservationShift(applyObservationShift_)
                    .build());
        } else {
            legs_.set(1, new IborLeg(floatingSchedule_, iborIndex_)
                    .withNotionals(floatingNominal_)
                    .withPaymentDayCounter(floatingDayCount_)
                    .withPaymentAdjustment(paymentConvention_)
                    .withPaymentLag(paymentLag_)
                    .withPaymentCalendar(floatingPaymentCalendar)
                    .withSpreads(spread_)
                    .withGearings(gearing_)
                    .leg());
        }

        if (intermediateCapitalExchange_) {
            for (int i = 0; i < legs_.get(0).size() - 1; i++) {
                double cap = fixedNominal_.get(i) - fixedNominal_.get(i + 1);
                if (!close(cap, 0.0)) {
                    legs_.get(0).add(i + 1, new Redemption(
                            cap, legs_.get(0).get(i).date()));
                    fixedNominal_.add(i + 1, fixedNominal_.get(i));
                    fixedRate_.add(i + 1, 0.0);
                    i++;
                }
            }
            for (int i = 0; i < legs_.get(1).size() - 1; i++) {
                double cap = floatingNominal_.get(i) - floatingNominal_.get(i + 1);
                if (!close(cap, 0.0)) {
                    legs_.get(1).add(i + 1, new Redemption(
                            cap, legs_.get(1).get(i).date()));
                    floatingNominal_.add(i + 1, floatingNominal_.get(i));
                    i++;
                }
            }
        }

        if (finalCapitalExchange_) {
            final int fixedLast = legs_.get(0).size() - 1;
            legs_.get(0).add(new Redemption(fixedNominal_.get(fixedLast),
                    legs_.get(0).get(fixedLast).date()));
            fixedNominal_.add(fixedNominal_.get(fixedNominal_.size() - 1));
            fixedRate_.add(0.0);
            final int floatingLast = legs_.get(1).size() - 1;
            legs_.get(1).add(new Redemption(floatingNominal_.get(floatingLast),
                    legs_.get(1).get(floatingLast).date()));
            floatingNominal_.add(floatingNominal_.get(floatingNominal_.size() - 1));
        }

        for (CashFlow cashflow : legs_.get(1))
            registerWith(cashflow);

        switch (type_) {
            case Payer:
                payer_[0] = -1.0;
                payer_[1] = +1.0;
                break;
            case Receiver:
                payer_[0] = +1.0;
                payer_[1] = -1.0;
                break;
            default:
                QL_FAIL("Unknown nonstandard-swap type");
        }
    }

    //! \name Inspectors
    public Swap.Type type() {
        return type_;
    }

    public List<Double> fixedNominal() {
        return List.copyOf(fixedNominal_);
    }

    public List<Double> floatingNominal() {
        return List.copyOf(floatingNominal_);
    }

    public Schedule fixedSchedule() {
        return fixedSchedule_;
    }

    public List<Double> fixedRate() {
        return List.copyOf(fixedRate_);
    }

    public DayCounter fixedDayCount() {
        return fixedDayCount_;
    }

    public Schedule floatingSchedule() {
        return floatingSchedule_;
    }

    public IborIndex iborIndex() {
        return iborIndex_;
    }

    public double spread() {
        QL_REQUIRE(singleSpreadAndGearing_,
                "spread is a vector, use spreads inspector instead");
        return spread_.get(0);
    }

    public double gearing() {
        QL_REQUIRE(singleSpreadAndGearing_,
                "gearing is a vector, use gearings inspector instead");
        return gearing_.get(0);
    }

    public List<Double> spreads() {
        return List.copyOf(spread_);
    }

    public List<Double> gearings() {
        return List.copyOf(gearing_);
    }

    public DayCounter floatingDayCount() {
        return floatingDayCount_;
    }

    public BusinessDayConvention paymentConvention() {
        return paymentConvention_;
    }

    public int paymentLag() {
        return paymentLag_;
    }

    public Calendar paymentCalendar() {
        return paymentCalendar_;
    }

    public List<CashFlow> fixedLeg() {
        return List.copyOf(legs_.get(0));
    }

    public List<CashFlow> floatingLeg() {
        return List.copyOf(legs_.get(1));
    }
}
