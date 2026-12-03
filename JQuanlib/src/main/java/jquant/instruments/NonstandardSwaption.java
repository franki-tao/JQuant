package jquant.instruments;

import jquant.CashFlow;
import jquant.Exercise;
import jquant.Instrument;
import jquant.Option;
import jquant.Payoff;
import jquant.PricingEngine;
import jquant.Settings;
import jquant.cashflows.FixedRateCoupon;
import jquant.cashflows.FloatingRateCoupon;
import jquant.indexes.IborIndex;
import jquant.pricingengines.DiscountingMultiLegSwapEngine;
import jquant.pricingengines.GenericEngine;
import jquant.time.Date;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Nonstandard swap option.
 *
 * <p>Ported from QuantLib {@code ql/instruments/nonstandardswaption.{hpp,cpp}}.
 * Java has no multiple inheritance, so the official
 * {@code NonstandardSwaption::arguments}, which derives both
 * {@code NonstandardSwap::arguments} and {@code Option::arguments}, derives
 * here from {@link DiscountingMultiLegSwapEngine.arguments} (the Java home of
 * {@code Swap::arguments}) and repeats the option fields explicitly. The
 * {@code NonstandardSwap::arguments} arrays are filled by
 * {@link #setupArguments(PricingEngine.arguments)} scanning the swap legs,
 * following the official {@code NonstandardSwap::setupArguments}.
 *
 * <p>As in the official class the {@link Option} payoff is null; the
 * nonstandard arguments do not validate it.
 */
public class NonstandardSwaption extends Option {

    /** Arguments for nonstandard swaption calculation. */
    public static class arguments extends DiscountingMultiLegSwapEngine.arguments {
        public NonstandardSwap swap;
        public Settlement.Type settlementType = Settlement.Type.Physical;
        public Settlement.Method settlementMethod;

        // Option part (official Option::arguments)
        public Payoff payoff;
        public Exercise exercise;

        // NonstandardSwap part (official NonstandardSwap::arguments)
        public Swap.Type type = Swap.Type.Receiver;
        public List<Double> fixedNominal;
        public List<Double> floatingNominal;

        public List<Date> fixedResetDates;
        public List<Date> fixedPayDates;
        public List<Double> floatingAccrualTimes;
        public List<Date> floatingResetDates;
        public List<Date> floatingFixingDates;
        public List<Date> floatingPayDates;

        public List<Double> fixedCoupons;
        public List<Double> fixedRate;
        public List<Double> floatingSpreads;
        public List<Double> floatingGearings;
        public List<Double> floatingCoupons;

        public IborIndex iborIndex;

        public List<Boolean> fixedIsRedemptionFlow;
        public List<Boolean> floatingIsRedemptionFlow;

        @Override
        public void validate() {
            super.validate();
            QL_REQUIRE(swap != null, "underlying non standard swap not set");
            QL_REQUIRE(exercise != null, "exercise not set");
            Settlement.checkTypeAndMethodConsistency(settlementType,
                    settlementMethod);

            QL_REQUIRE(fixedNominal.size() == fixedPayDates.size(),
                    "number of fixed leg nominals plus redemption flows "
                            + "different from number of payment dates");
            QL_REQUIRE(fixedRate.size() == fixedPayDates.size(),
                    "number of fixed rates plus redemption flows different from "
                            + "number of payment dates");
            QL_REQUIRE(floatingNominal.size() == floatingPayDates.size(),
                    "number of float leg nominals different from number of "
                            + "payment dates");
            QL_REQUIRE(fixedResetDates.size() == fixedPayDates.size(),
                    "number of fixed start dates different from "
                            + "number of fixed payment dates");
            QL_REQUIRE(fixedPayDates.size() == fixedCoupons.size(),
                    "number of fixed payment dates different from "
                            + "number of fixed coupon amounts");
            QL_REQUIRE(floatingResetDates.size() == floatingPayDates.size(),
                    "number of floating start dates different from "
                            + "number of floating payment dates");
            QL_REQUIRE(floatingFixingDates.size() == floatingPayDates.size(),
                    "number of floating fixing dates different from "
                            + "number of floating payment dates");
            QL_REQUIRE(floatingAccrualTimes.size() == floatingPayDates.size(),
                    "number of floating accrual Times different from "
                            + "number of floating payment dates");
            QL_REQUIRE(floatingSpreads.size() == floatingPayDates.size(),
                    "number of floating spreads different from "
                            + "number of floating payment dates");
            QL_REQUIRE(floatingPayDates.size() == floatingCoupons.size(),
                    "number of floating payment dates different from "
                            + "number of floating coupon amounts");
        }
    }

    /** Results from nonstandard swaption calculation. */
    public static class results extends Instrument.results {
    }

    /** Base class for nonstandard swaption engines. */
    public abstract static class engine
            extends GenericEngine<NonstandardSwaption.arguments,
                    NonstandardSwaption.results> {
        protected engine() {
            super(new NonstandardSwaption.arguments(),
                    new NonstandardSwaption.results());
            results_.additionalResults = new HashMap<>();
        }
    }

    private final NonstandardSwap swap_;
    private final Settlement.Type settlementType_;
    private final Settlement.Method settlementMethod_;

    /** Official constructor from a standard swaption. */
    public NonstandardSwaption(final Swaption fromSwaption) {
        super(null, fromSwaption.exercise());
        swap_ = new NonstandardSwap(fromSwaption.underlying());
        settlementType_ = fromSwaption.settlementType();
        settlementMethod_ = fromSwaption.settlementMethod();

        registerWith(swap_);
        // When we ask for the NPV of an expired swaption, the swap is not
        // recalculated and thus wouldn't forward later notifications according
        // to the default LazyObject behaviour. Override it as in QuantLib.
        swap_.alwaysForwardNotifications();
    }

    public NonstandardSwaption(final NonstandardSwap swap,
                               final Exercise exercise) {
        this(swap, exercise, Settlement.Type.Physical,
                Settlement.Method.PhysicalOTC);
    }

    public NonstandardSwaption(final NonstandardSwap swap,
                               final Exercise exercise,
                               final Settlement.Type delivery,
                               final Settlement.Method settlementMethod) {
        super(null, exercise);
        swap_ = swap;
        settlementType_ = delivery;
        settlementMethod_ = settlementMethod;
        registerWith(swap_);
        swap_.alwaysForwardNotifications();
    }

    public Settlement.Type settlementType() {
        return settlementType_;
    }

    public Settlement.Method settlementMethod() {
        return settlementMethod_;
    }

    public Swap.Type type() {
        return swap_.type();
    }

    public NonstandardSwap underlyingSwap() {
        return swap_;
    }

    @Override
    public boolean isExpired() {
        Date exerciseDate = exercise_.dates().get(exercise_.dates().size() - 1);
        return CashFlow.hasOccurred(exerciseDate,
                Settings.instance.evaluationDate().Date(), java.util.Optional.empty());
    }

    @Override
    public void setupArguments(final PricingEngine.arguments args) {
        swap_.setupArguments(args);

        QL_REQUIRE(args instanceof NonstandardSwaption.arguments,
                "argument types do not match");
        NonstandardSwaption.arguments arguments =
                (NonstandardSwaption.arguments) args;

        fillNonstandardArguments(swap_, arguments);

        arguments.swap = swap_;
        arguments.payoff = payoff_;
        arguments.exercise = exercise_;
        arguments.settlementType = settlementType_;
        arguments.settlementMethod = settlementMethod_;
    }

    /**
     * Java home of {@code NonstandardSwap::setupArguments}'s nonstandard
     * array part. Redemption flows are matched to the coupon with the same
     * payment date, as in the official code.
     */
    private static void fillNonstandardArguments(
            final NonstandardSwap swap, final NonstandardSwaption.arguments a) {
        a.type = swap.type();
        a.fixedNominal = new ArrayList<>(swap.fixedNominal());
        a.floatingNominal = new ArrayList<>(swap.floatingNominal());
        a.fixedRate = new ArrayList<>(swap.fixedRate());

        List<CashFlow> fixedCoupons = swap.fixedLeg();

        int fixedSize = fixedCoupons.size();
        a.fixedResetDates = new ArrayList<>(java.util.Collections.nCopies(fixedSize, (Date) null));
        a.fixedPayDates = new ArrayList<>(java.util.Collections.nCopies(fixedSize, (Date) null));
        a.fixedCoupons = new ArrayList<>(java.util.Collections.nCopies(fixedSize, 0.0));
        a.fixedIsRedemptionFlow = new ArrayList<>(
                java.util.Collections.nCopies(fixedSize, false));

        for (int i = 0; i < fixedSize; ++i) {
            CashFlow cashflow = fixedCoupons.get(i);
            if (cashflow instanceof FixedRateCoupon coupon) {
                a.fixedPayDates.set(i, coupon.date());
                a.fixedResetDates.set(i, coupon.accrualStartDate());
                a.fixedCoupons.set(i, coupon.amount());
            } else {
                Date date = cashflow.date();
                int jIdx = indexOfDate(a.fixedPayDates, date);
                QL_REQUIRE(jIdx >= 0,
                        "nominal redemption on " + date
                                + "has no corresponding coupon");
                a.fixedIsRedemptionFlow.set(i, true);
                a.fixedCoupons.set(i, cashflow.amount());
                a.fixedResetDates.set(i, a.fixedResetDates.get(jIdx));
                a.fixedPayDates.set(i, cashflow.date());
            }
        }

        List<CashFlow> floatingCoupons = swap.floatingLeg();

        int floatingSize = floatingCoupons.size();
        a.floatingResetDates = new ArrayList<>(
                java.util.Collections.nCopies(floatingSize, (Date) null));
        a.floatingPayDates = new ArrayList<>(
                java.util.Collections.nCopies(floatingSize, (Date) null));
        a.floatingFixingDates = new ArrayList<>(
                java.util.Collections.nCopies(floatingSize, (Date) null));
        a.floatingAccrualTimes = new ArrayList<>(
                java.util.Collections.nCopies(floatingSize, 0.0));
        a.floatingSpreads = new ArrayList<>(
                java.util.Collections.nCopies(floatingSize, 0.0));
        a.floatingGearings = new ArrayList<>(
                java.util.Collections.nCopies(floatingSize, 1.0));
        a.floatingCoupons = new ArrayList<>(
                java.util.Collections.nCopies(floatingSize, Double.NaN));
        a.floatingIsRedemptionFlow = new ArrayList<>(
                java.util.Collections.nCopies(floatingSize, false));

        for (int i = 0; i < floatingSize; ++i) {
            CashFlow cashflow = floatingCoupons.get(i);
            if (cashflow instanceof FloatingRateCoupon coupon) {
                a.floatingResetDates.set(i, coupon.accrualStartDate());
                a.floatingPayDates.set(i, coupon.date());
                a.floatingFixingDates.set(i, coupon.fixingDate());
                a.floatingAccrualTimes.set(i, coupon.accrualPeriod());
                a.floatingSpreads.set(i, coupon.spread());
                a.floatingGearings.set(i, coupon.gearing());
                try {
                    a.floatingCoupons.set(i, coupon.amount());
                } catch (RuntimeException e) {
                    a.floatingCoupons.set(i, Double.NaN);
                }
            } else {
                Date date = cashflow.date();
                int jIdx = indexOfDate(a.floatingPayDates, date);
                QL_REQUIRE(jIdx >= 0,
                        "nominal redemption on " + date
                                + "has no corresponding coupon");
                a.floatingIsRedemptionFlow.set(i, true);
                a.floatingCoupons.set(i, cashflow.amount());
                a.floatingResetDates.set(i, a.floatingResetDates.get(jIdx));
                a.floatingFixingDates.set(i, a.floatingFixingDates.get(jIdx));
                a.floatingAccrualTimes.set(i, 0.0);
                a.floatingSpreads.set(i, 0.0);
                a.floatingGearings.set(i, 1.0);
                a.floatingPayDates.set(i, cashflow.date());
            }
        }

        a.iborIndex = swap.iborIndex();
    }

    private static int indexOfDate(final List<Date> dates, final Date date) {
        for (int i = 0; i < dates.size(); ++i) {
            Date candidate = dates.get(i);
            if (candidate != null && TimeUtils.equals(candidate, date))
                return i;
        }
        return -1;
    }
}
