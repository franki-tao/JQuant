package jquant.pricingengines.swaption;

import jquant.CashFlow;
import jquant.Handle;
import jquant.Option;
import jquant.instruments.Settlement;
import jquant.instruments.Swap;
import jquant.instruments.Swaption;
import jquant.math.Array;
import jquant.math.interpolations.CubicInterpolation;
import jquant.models.shortrate.onefactormodels.Gaussian1dModel;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.Schedule;
import jquant.time.TimeUtils;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * One-factor Gaussian model swaption engine.
 *
 * <p>Ported from QuantLib
 * {@code ql/pricingengines/swaption/gaussian1dswaptionengine.{hpp,cpp}},
 * including the overnight-index (RFR) underlying support and the static
 * payment-delay handling of the 2026 official source.
 *
 * <p>Java has no {@code GenericModelEngine}; the model is held directly and
 * the engine observes it.
 */
public class Gaussian1dSwaptionEngine extends Swaption.engine {

    public enum Probabilities implements Serializable {
        None,
        Naive,
        Digital
    }

    private final Gaussian1dModel model_;
    private final int integrationPoints_;
    private final double stddevs_;
    private final boolean extrapolatePayoff_;
    private final boolean flatPayoffExtrapolation_;
    private final Handle<YieldTermStructure> discountCurve_;
    private final Probabilities probabilities_;

    public Gaussian1dSwaptionEngine(final Gaussian1dModel model) {
        this(model, 64, 7.0, true, false, new Handle<>(null, false),
                Probabilities.None);
    }

    public Gaussian1dSwaptionEngine(final Gaussian1dModel model,
                                    final int integrationPoints,
                                    final double stddevs) {
        this(model, integrationPoints, stddevs, true, false,
                new Handle<>(null, false), Probabilities.None);
    }

    public Gaussian1dSwaptionEngine(final Gaussian1dModel model,
                                    final int integrationPoints,
                                    final double stddevs,
                                    final boolean extrapolatePayoff,
                                    final boolean flatPayoffExtrapolation) {
        this(model, integrationPoints, stddevs, extrapolatePayoff,
                flatPayoffExtrapolation, new Handle<>(null, false),
                Probabilities.None);
    }

    public Gaussian1dSwaptionEngine(final Gaussian1dModel model,
                                    final int integrationPoints,
                                    final double stddevs,
                                    final boolean extrapolatePayoff,
                                    final boolean flatPayoffExtrapolation,
                                    final Handle<YieldTermStructure> discountCurve) {
        this(model, integrationPoints, stddevs, extrapolatePayoff,
                flatPayoffExtrapolation, discountCurve, Probabilities.None);
    }

    public Gaussian1dSwaptionEngine(final Gaussian1dModel model,
                                    final int integrationPoints,
                                    final double stddevs,
                                    final boolean extrapolatePayoff,
                                    final boolean flatPayoffExtrapolation,
                                    final Handle<YieldTermStructure> discountCurve,
                                    final Probabilities probabilities) {
        model_ = model;
        integrationPoints_ = integrationPoints;
        stddevs_ = stddevs;
        extrapolatePayoff_ = extrapolatePayoff;
        flatPayoffExtrapolation_ = flatPayoffExtrapolation;
        discountCurve_ = discountCurve != null
                ? discountCurve : new Handle<>(null, false);
        probabilities_ = probabilities;
        results_.additionalResults = new HashMap<>();
        registerWith(model_);
        if (!discountCurve_.empty())
            registerWith(discountCurve_.get());
    }

    @Override
    public void calculate() {
        QL_REQUIRE(arguments_.settlementMethod != Settlement.Method.ParYieldCurve,
                "cash settled (ParYieldCurve) swaptions not priced with "
                        + "Gaussian1dSwaptionEngine");

        QL_REQUIRE(!Double.isNaN(arguments_.nominal),
                "non-constant nominals are not supported yet");

        final Date settlement = model_.termStructure().currentLink().referenceDate();

        List<Date> exerciseDates = arguments_.exercise.dates();
        if (TimeUtils.leq(exerciseDates.get(exerciseDates.size() - 1), settlement)) {
            // swaption is expired, possibly generated swap is not valued
            results_.value = 0.0;
            return;
        }

        int idx = exerciseDates.size() - 1;
        int minIdxAlive = upperBound(exerciseDates, settlement);

        final Option.Type type = arguments_.swap.swapType() == Swap.Type.Payer
                ? Option.Type.Call : Option.Type.Put;
        final Schedule fixedSchedule = arguments_.swap.fixedSchedule();
        final Schedule floatSchedule = arguments_.swap.floatingSchedule();

        final Handle<YieldTermStructure> forwardingCurve =
                arguments_.swap.iborIndex().forwardingTermStructure();

        SwaptionCashflowData data = SwaptionCashflowData.from(arguments_.swap);

        final List<OvernightIndexedCouponView> overnightCoupons =
                OvernightIndexedCouponView.list(arguments_.swap.floatingLeg());

        Array npv0 = new Array(2 * integrationPoints_ + 1, 0.0);
        Array npv1 = new Array(2 * integrationPoints_ + 1, 0.0);
        Array z = model_.yGrid(stddevs_, integrationPoints_);
        Array p = new Array(z.size(), 0.0);

        // for probability computation
        List<Array> npvp0 = new ArrayList<>();
        List<Array> npvp1 = new ArrayList<>();
        if (probabilities_ != Probabilities.None) {
            for (int i = 0; i < idx - minIdxAlive + 2; ++i) {
                npvp0.add(new Array(2 * integrationPoints_ + 1, 0.0));
                npvp1.add(new Array(2 * integrationPoints_ + 1, 0.0));
            }
        }
        // end probability computation

        Date expiry1 = new Date();
        double expiry1Time = Double.NaN;

        do {
            Date expiry0;
            if (idx == minIdxAlive - 1)
                expiry0 = settlement;
            else
                expiry0 = exerciseDates.get(idx);

            final double expiry0Time = Math.max(
                    model_.termStructure().currentLink().timeFromReference(expiry0),
                    0.0);

            final int j1 = upperBound(fixedSchedule.dates(), expiry0.add(-1));
            final int k1 = upperBound(floatSchedule.dates(), expiry0.add(-1));

            final boolean alive = TimeUtils.greater(expiry0, settlement);

            for (int k = 0; k < (alive ? npv0.size() : 1); ++k) {

                double price = 0.0;
                if (!Double.isNaN(expiry1Time)) {
                    Array yg = model_.yGrid(stddevs_, integrationPoints_,
                            expiry1Time, expiry0Time, alive ? z.get(k) : 0.0);
                    CubicInterpolation payoff0 = new CubicInterpolation(
                            z.toArray(), npv1.toArray(),
                            CubicInterpolation.DerivativeApprox.Spline, true,
                            CubicInterpolation.BoundaryCondition.Lagrange, 0.0,
                            CubicInterpolation.BoundaryCondition.Lagrange, 0.0);
                    for (int i = 0; i < yg.size(); ++i)
                        p.set(i, payoff0.value(yg.get(i), true));
                    CubicInterpolation payoff1 = new CubicInterpolation(
                            z.toArray(), p.toArray(),
                            CubicInterpolation.DerivativeApprox.Spline, true,
                            CubicInterpolation.BoundaryCondition.Lagrange, 0.0,
                            CubicInterpolation.BoundaryCondition.Lagrange, 0.0);
                    for (int i = 0; i < z.size() - 1; ++i) {
                        price += Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                                0.0, payoff1.cCoefficients().get(i),
                                payoff1.bCoefficients().get(i),
                                payoff1.aCoefficients().get(i), p.get(i), z.get(i),
                                z.get(i), z.get(i + 1));
                    }
                    if (extrapolatePayoff_) {
                        if (flatPayoffExtrapolation_) {
                            price += Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                                    0.0, 0.0, 0.0, 0.0, p.get(z.size() - 2),
                                    z.get(z.size() - 2), z.get(z.size() - 1), 100.0);
                            price += Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                                    0.0, 0.0, 0.0, 0.0, p.get(0), z.get(0),
                                    -100.0, z.get(0));
                        } else {
                            if (type == Option.Type.Call)
                                price += Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                                        0.0, payoff1.cCoefficients().get(z.size() - 2),
                                        payoff1.bCoefficients().get(z.size() - 2),
                                        payoff1.aCoefficients().get(z.size() - 2),
                                        p.get(z.size() - 2), z.get(z.size() - 2),
                                        z.get(z.size() - 1), 100.0);
                            if (type == Option.Type.Put)
                                price += Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                                        0.0, payoff1.cCoefficients().get(0),
                                        payoff1.bCoefficients().get(0),
                                        payoff1.aCoefficients().get(0), p.get(0),
                                        z.get(0), -100.0, z.get(0));
                        }
                    }
                }

                npv0.set(k, price);

                // for probability computation
                if (probabilities_ != Probabilities.None) {
                    for (int m = 0; m < npvp0.size(); ++m) {
                        double probabilityPrice = 0.0;
                        if (!Double.isNaN(expiry1Time)) {
                            Array yg = model_.yGrid(stddevs_, integrationPoints_,
                                    expiry1Time, expiry0Time, alive ? z.get(k) : 0.0);
                            CubicInterpolation payoff0 = new CubicInterpolation(
                                    z.toArray(), npvp1.get(m).toArray(),
                                    CubicInterpolation.DerivativeApprox.Spline, true,
                                    CubicInterpolation.BoundaryCondition.Lagrange, 0.0,
                                    CubicInterpolation.BoundaryCondition.Lagrange, 0.0);
                            for (int i = 0; i < yg.size(); ++i)
                                p.set(i, payoff0.value(yg.get(i), true));
                            CubicInterpolation payoff1 = new CubicInterpolation(
                                    z.toArray(), p.toArray(),
                                    CubicInterpolation.DerivativeApprox.Spline, true,
                                    CubicInterpolation.BoundaryCondition.Lagrange, 0.0,
                                    CubicInterpolation.BoundaryCondition.Lagrange, 0.0);
                            for (int i = 0; i < z.size() - 1; ++i) {
                                probabilityPrice +=
                                        Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                                                0.0, payoff1.cCoefficients().get(i),
                                                payoff1.bCoefficients().get(i),
                                                payoff1.aCoefficients().get(i),
                                                p.get(i), z.get(i), z.get(i),
                                                z.get(i + 1));
                            }
                            if (extrapolatePayoff_) {
                                if (flatPayoffExtrapolation_) {
                                    probabilityPrice +=
                                            Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                                                    0.0, 0.0, 0.0, 0.0,
                                                    p.get(z.size() - 2),
                                                    z.get(z.size() - 2),
                                                    z.get(z.size() - 1), 100.0);
                                    probabilityPrice +=
                                            Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                                                    0.0, 0.0, 0.0, 0.0, p.get(0),
                                                    z.get(0), -100.0, z.get(0));
                                } else {
                                    if (type == Option.Type.Call)
                                        probabilityPrice +=
                                                Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                                                        0.0,
                                                        payoff1.cCoefficients().get(z.size() - 2),
                                                        payoff1.bCoefficients().get(z.size() - 2),
                                                        payoff1.aCoefficients().get(z.size() - 2),
                                                        p.get(z.size() - 2),
                                                        z.get(z.size() - 2),
                                                        z.get(z.size() - 1), 100.0);
                                    if (type == Option.Type.Put)
                                        probabilityPrice +=
                                                Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                                                        0.0,
                                                        payoff1.cCoefficients().get(0),
                                                        payoff1.bCoefficients().get(0),
                                                        payoff1.aCoefficients().get(0),
                                                        p.get(0), z.get(0), -100.0,
                                                        z.get(0));
                                }
                            }
                        }
                        npvp0.get(m).set(k, probabilityPrice);
                    }
                }
                // end probability computation

                if (alive) {
                    double floatingLegNpv = 0.0;
                    for (int l = k1; l < data.floatingCoupons.size(); ++l) {
                        double floatingRate = overnightCoupons.get(l) != null
                                ? model_.compoundedRate(
                                        overnightCoupons.get(l).coupon, expiry0,
                                        z.get(k), forwardingCurve)
                                : model_.forwardRate(
                                        data.floatingFixingDates.get(l), expiry0,
                                        z.get(k), arguments_.swap.iborIndex());
                        floatingLegNpv += arguments_.nominal
                                * data.floatingAccrualTimes.get(l)
                                * (data.floatingSpreads.get(l) + floatingRate)
                                * model_.zerobond(data.floatingPayDates.get(l),
                                expiry0, z.get(k), discountCurve_);
                    }
                    double fixedLegNpv = 0.0;
                    for (int l = j1; l < data.fixedCoupons.size(); ++l) {
                        fixedLegNpv += data.fixedCoupons.get(l)
                                * model_.zerobond(data.fixedPayDates.get(l),
                                expiry0, z.get(k), discountCurve_);
                    }
                    double exerciseValue =
                            (type == Option.Type.Call ? 1.0 : -1.0)
                                    * (floatingLegNpv - fixedLegNpv)
                                    / model_.numeraire(expiry0Time, z.get(k),
                                    discountCurve_);

                    // for probability computation
                    if (probabilities_ != Probabilities.None) {
                        if (idx == exerciseDates.size() - 1)
                            npvp0.get(npvp0.size() - 1).set(k,
                                    probabilities_ == Probabilities.Naive
                                            ? 1.0
                                            : 1.0 / (model_.zerobond(expiry0Time,
                                            0.0, 0.0, discountCurve_)
                                            * model_.numeraire(expiry0, z.get(k),
                                            discountCurve_)));
                        if (exerciseValue >= npv0.get(k)) {
                            npvp0.get(idx - minIdxAlive).set(k,
                                    probabilities_ == Probabilities.Naive
                                            ? 1.0
                                            : 1.0 / (model_.zerobond(expiry0Time,
                                            0.0, 0.0, discountCurve_)
                                            * model_.numeraire(expiry0Time, z.get(k),
                                            discountCurve_)));
                            for (int ii = idx - minIdxAlive + 1;
                                 ii < npvp0.size(); ++ii)
                                npvp0.get(ii).set(k, 0.0);
                        }
                    }
                    // end probability computation

                    npv0.set(k, Math.max(npv0.get(k), exerciseValue));
                }
            }

            npv1.swap(npv0);

            // for probability computation
            if (probabilities_ != Probabilities.None) {
                for (int i = 0; i < npvp0.size(); ++i) {
                    npvp1.get(i).swap(npvp0.get(i));
                }
            }
            // end probability computation

            expiry1 = expiry0;
            expiry1Time = expiry0Time;

        } while (--idx >= minIdxAlive - 1);

        results_.value = npv1.get(0) * model_.numeraire(0.0, 0.0, discountCurve_);

        // for probability computation
        if (probabilities_ != Probabilities.None) {
            double[] prob = new double[npvp0.size()];
            for (int i = 0; i < npvp0.size(); ++i) {
                prob[i] = npvp1.get(i).get(0)
                        * (probabilities_ == Probabilities.Naive
                        ? 1.0
                        : model_.numeraire(0.0, 0.0, discountCurve_));
            }
            results_.additionalResults.put("probabilities", prob);
        }
        // end probability computation
    }

    private static int upperBound(final List<Date> dates, final Date target) {
        for (int i = 0; i < dates.size(); ++i) {
            if (TimeUtils.greater(dates.get(i), target))
                return i;
        }
        return dates.size();
    }

    /** Holds an {@code OvernightIndexedCoupon} when the leg flow is one. */
    private static final class OvernightIndexedCouponView {
        final jquant.cashflows.OvernightIndexedCoupon coupon;

        private OvernightIndexedCouponView(
                final jquant.cashflows.OvernightIndexedCoupon coupon) {
            this.coupon = coupon;
        }

        static List<OvernightIndexedCouponView> list(final List<CashFlow> leg) {
            List<OvernightIndexedCouponView> result = new ArrayList<>(leg.size());
            for (CashFlow cashflow : leg) {
                result.add(cashflow instanceof jquant.cashflows.OvernightIndexedCoupon c
                        ? new OvernightIndexedCouponView(c) : null);
            }
            return result;
        }
    }
}
