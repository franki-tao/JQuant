package jquant.pricingengines.capfloor;

import jquant.Handle;
import jquant.instruments.CapFloor;
import jquant.indexes.IborIndex;
import jquant.indexes.InterestRateIndex;
import jquant.math.Array;
import jquant.math.interpolations.CubicInterpolation;
import jquant.models.shortrate.onefactormodels.Gaussian1dModel;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Gaussian1d cap/floor engine.
 *
 * <p>Ported from QuantLib
 * {@code ql/pricingengines/capfloor/gaussian1dcapfloorengine.hpp/.cpp}.
 * Java has no {@code GenericModelEngine}; the model is held directly and the
 * engine observes it.
 */
public class Gaussian1dCapFloorEngine extends CapFloor.engine {

    private final Gaussian1dModel model_;
    private final int integrationPoints_;
    private final double stddevs_;
    private final boolean extrapolatePayoff_, flatPayoffExtrapolation_;
    private final Handle<YieldTermStructure> discountCurve_;

    public Gaussian1dCapFloorEngine(final Gaussian1dModel model) {
        this(model, 64, 7.0, true, false, new Handle<>(null, false));
    }

    public Gaussian1dCapFloorEngine(final Gaussian1dModel model,
                                    final int integrationPoints,
                                    final double stddevs) {
        this(model, integrationPoints, stddevs, true, false,
                new Handle<>(null, false));
    }

    public Gaussian1dCapFloorEngine(final Gaussian1dModel model,
                                    final int integrationPoints,
                                    final double stddevs,
                                    final boolean extrapolatePayoff,
                                    final boolean flatPayoffExtrapolation,
                                    final Handle<YieldTermStructure> discountCurve) {
        model_ = model;
        integrationPoints_ = integrationPoints;
        stddevs_ = stddevs;
        extrapolatePayoff_ = extrapolatePayoff;
        flatPayoffExtrapolation_ = flatPayoffExtrapolation;
        discountCurve_ = discountCurve != null
                ? discountCurve : new Handle<>(null, false);
        registerWith(model_);
        if (!discountCurve_.empty())
            registerWith(discountCurve_.get());
    }

    @Override
    public void calculate() {

        for (double spread : arguments_.spreads)
            QL_REQUIRE(spread == 0.0,
                    "Non zero spreads (" + spread + ") are not allowed.");

        int optionlets = arguments_.startDates.size();
        List<Double> values = new ArrayList<>(optionlets);
        List<Double> forwards = new ArrayList<>(optionlets);
        for (int i = 0; i < optionlets; i++) {
            values.add(0.0);
            forwards.add(0.0);
        }
        double value = 0.0;

        Date settlement = model_.termStructure().currentLink().referenceDate();

        CapFloor.Type type = arguments_.type;

        Array z = model_.yGrid(stddevs_, integrationPoints_);
        Array p = new Array(z.size());

        for (int i = 0; i < optionlets; i++) {

            Date valueDate = arguments_.startDates.get(i);
            Date paymentDate = arguments_.endDates.get(i);
            InterestRateIndex index = arguments_.indexes.get(i);
            IborIndex iborIndex = index instanceof IborIndex ? (IborIndex) index : null;
            // if we do not find an ibor index with associated forwarding curve
            // we fall back on the model curve

            if (TimeUtils.greater(paymentDate, settlement)) {

                double f = arguments_.nominals.get(i) * arguments_.gearings.get(i);
                Date fixingDate = arguments_.fixingDates.get(i);
                double fixingTime = model_.termStructure().currentLink()
                        .timeFromReference(fixingDate);

                double strike;

                if (type == CapFloor.Type.Cap || type == CapFloor.Type.Collar) {
                    strike = arguments_.capRates.get(i);
                    if (TimeUtils.leq(fixingDate, settlement)) {
                        values.set(i,
                                Math.max(arguments_.forwards.get(i) - strike, 0.0) * f
                                        * arguments_.accrualTimes.get(i));
                    } else {

                        // todo add openmp support later on (as in
                        // gaussian1dswaptionengine)

                        for (int j = 0; j < z.size(); j++) {
                            double floatingLegNpv;
                            if (iborIndex != null)
                                floatingLegNpv =
                                        arguments_.accrualTimes.get(i)
                                                * model_.forwardRate(fixingDate, fixingDate,
                                                z.get(j), iborIndex)
                                                * model_.zerobond(paymentDate, fixingDate,
                                                z.get(j), discountCurve_);
                            else
                                floatingLegNpv =
                                        (model_.zerobond(valueDate, fixingDate, z.get(j))
                                                - model_.zerobond(paymentDate, fixingDate,
                                                z.get(j)));
                            double fixedLegNpv =
                                    arguments_.capRates.get(i)
                                            * arguments_.accrualTimes.get(i)
                                            * model_.zerobond(paymentDate, fixingDate, z.get(j));
                            p.set(j,
                                    Math.max((floatingLegNpv - fixedLegNpv), 0.0)
                                            / model_.numeraire(fixingTime, z.get(j),
                                            discountCurve_));
                        }
                        CubicInterpolation payoff = new CubicInterpolation(
                                z.toArray(), p.toArray(),
                                CubicInterpolation.DerivativeApprox.Spline, true,
                                CubicInterpolation.BoundaryCondition.Lagrange, 0.0,
                                CubicInterpolation.BoundaryCondition.Lagrange, 0.0);
                        double price = 0.0;
                        for (int j = 0; j < z.size() - 1; j++)
                            price += Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                                    0.0, payoff.cCoefficients().get(j),
                                    payoff.bCoefficients().get(j),
                                    payoff.aCoefficients().get(j), p.get(j), z.get(j),
                                    z.get(j), z.get(j + 1));
                        if (extrapolatePayoff_) {
                            if (flatPayoffExtrapolation_) {
                                price += Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                                        0.0, 0.0, 0.0, 0.0, p.get(z.size() - 2),
                                        z.get(z.size() - 2), z.get(z.size() - 1),
                                        100.0);
                                price += Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                                        0.0, 0.0, 0.0, 0.0, p.get(0), z.get(0),
                                        -100.0, z.get(0));
                            } else {
                                price += Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                                        0.0, payoff.cCoefficients().get(z.size() - 2),
                                        payoff.bCoefficients().get(z.size() - 2),
                                        payoff.aCoefficients().get(z.size() - 2),
                                        p.get(z.size() - 2), z.get(z.size() - 2),
                                        z.get(z.size() - 1), 100.0);
                            }
                        }
                        values.set(i,
                                price * model_.numeraire(0.0, 0.0, discountCurve_) * f);
                    }
                }
                if (type == CapFloor.Type.Floor || type == CapFloor.Type.Collar) {
                    strike = arguments_.floorRates.get(i);
                    double floorlet;
                    if (TimeUtils.leq(fixingDate, settlement)) {
                        floorlet =
                                Math.max(-(arguments_.forwards.get(i) - strike), 0.0)
                                        * f * arguments_.accrualTimes.get(i);
                    } else {
                        for (int j = 0; j < z.size(); j++) {
                            double floatingLegNpv;
                            if (iborIndex != null)
                                floatingLegNpv =
                                        arguments_.accrualTimes.get(i)
                                                * model_.forwardRate(fixingDate, fixingDate,
                                                z.get(j), iborIndex)
                                                * model_.zerobond(paymentDate, fixingDate,
                                                z.get(j), discountCurve_);
                            else
                                floatingLegNpv =
                                        (model_.zerobond(valueDate, fixingDate, z.get(j))
                                                - model_.zerobond(paymentDate, fixingDate,
                                                z.get(j)));
                            double fixedLegNpv =
                                    arguments_.floorRates.get(i)
                                            * arguments_.accrualTimes.get(i)
                                            * model_.zerobond(paymentDate, fixingDate, z.get(j));
                            p.set(j,
                                    Math.max(-(floatingLegNpv - fixedLegNpv), 0.0)
                                            / model_.numeraire(fixingTime, z.get(j),
                                            discountCurve_));
                        }
                        CubicInterpolation payoff = new CubicInterpolation(
                                z.toArray(), p.toArray(),
                                CubicInterpolation.DerivativeApprox.Spline, true,
                                CubicInterpolation.BoundaryCondition.Lagrange, 0.0,
                                CubicInterpolation.BoundaryCondition.Lagrange, 0.0);
                        double price = 0.0;
                        for (int j = 0; j < z.size() - 1; j++)
                            price += Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                                    0.0, payoff.cCoefficients().get(j),
                                    payoff.bCoefficients().get(j),
                                    payoff.aCoefficients().get(j), p.get(j), z.get(j),
                                    z.get(j), z.get(j + 1));
                        if (extrapolatePayoff_) {
                            if (flatPayoffExtrapolation_) {
                                price += Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                                        0.0, 0.0, 0.0, 0.0, p.get(z.size() - 2),
                                        z.get(z.size() - 2), z.get(z.size() - 1),
                                        100.0);
                                price += Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                                        0.0, 0.0, 0.0, 0.0, p.get(0), z.get(0),
                                        -100.0, z.get(0));
                            } else {
                                price += Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                                        0.0, payoff.cCoefficients().get(0),
                                        payoff.bCoefficients().get(0),
                                        payoff.aCoefficients().get(0), p.get(0),
                                        z.get(0), -100.0, z.get(0));
                            }
                        }
                        floorlet = price
                                * model_.numeraire(0.0, 0.0, discountCurve_) * f;
                    }
                    if (type == CapFloor.Type.Floor) {
                        values.set(i, floorlet);
                    } else {
                        // a collar is long a cap and short a floor
                        values.set(i, values.get(i) - floorlet);
                    }
                }

                value += values.get(i);
            }
        }

        results_.value = value;

        results_.additionalResults.put("optionletsPrice", values);
        results_.additionalResults.put("optionletsAtmForward", forwards);
    }
}
