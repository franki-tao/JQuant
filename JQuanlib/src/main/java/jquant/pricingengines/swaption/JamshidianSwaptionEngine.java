package jquant.pricingengines.swaption;

import jquant.Exercise;
import jquant.Handle;
import jquant.Option;
import jquant.instruments.Settlement;
import jquant.instruments.Swaption;
import jquant.math.Function;
import jquant.math.solvers1d.Brent;
import jquant.models.TermStructureConsistentModel;
import jquant.models.shortrate.OneFactorAffineModel;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Jamshidian swaption engine for one-factor affine models.
 *
 * <p>Ported from QuantLib
 * {@code ql/pricingengines/swaption/jamshidianswaptionengine.{hpp,cpp}}.
 *
 * <p>Java has no {@code GenericModelEngine}; the model is held directly and
 * the engine observes it, as the other JQuant model engines do.
 */
public class JamshidianSwaptionEngine extends Swaption.engine {

    private final OneFactorAffineModel model_;
    private final Handle<YieldTermStructure> termStructure_;

    public JamshidianSwaptionEngine(final OneFactorAffineModel model) {
        this(model, new Handle<>(null, false));
    }

    public JamshidianSwaptionEngine(final OneFactorAffineModel model,
                                    final Handle<YieldTermStructure> termStructure) {
        model_ = model;
        termStructure_ = termStructure;
        registerWith(model_);
        if (termStructure_ != null && !termStructure_.empty())
            registerWith(termStructure_.get());
    }

    /** Official {@code JamshidianSwaptionEngine::rStarFinder}. */
    private static final class RStarFinder implements Function {
        private final OneFactorAffineModel model_;
        private final double strike_;
        private final List<Double> discountRatios_;
        private final List<Double> rateCoefficients_;
        private final List<Double> amounts_;

        RStarFinder(final OneFactorAffineModel model,
                    final double nominal,
                    final double maturity,
                    final double valueTime,
                    final List<Double> fixedPayTimes,
                    final List<Double> amounts) {
            model_ = model;
            strike_ = nominal;
            discountRatios_ = new ArrayList<>(fixedPayTimes.size());
            rateCoefficients_ = new ArrayList<>(fixedPayTimes.size());
            amounts_ = amounts;

            /* Optimization: P(t_e,T;r) = A(t_e,T) exp(-B(t_e,T) r), so the
               ratios R_i(r) = P(t_e,T_i;r)/P(t_e,T_0;r) have the form
               c_i exp(d_i r); c_i and d_i are determined by plugging r=0
               and r=1 into the formula. */
            final double valueDiscount0 = model.discountBond(maturity, valueTime, 0.0);
            final double valueDiscount1 = model.discountBond(maturity, valueTime, 1.0);

            for (int i = 0; i < fixedPayTimes.size(); ++i) {
                final double discount0 =
                        model.discountBond(maturity, fixedPayTimes.get(i), 0.0);
                final double discount1 =
                        model.discountBond(maturity, fixedPayTimes.get(i), 1.0);
                final double ratio = discount0 / valueDiscount0;
                discountRatios_.add(ratio);
                rateCoefficients_.add(Math.log((discount1 / valueDiscount1) / ratio));
            }
        }

        double discountBondRatio(final int i, final double x) {
            return discountRatios_.get(i) * Math.exp(rateCoefficients_.get(i) * x);
        }

        @Override
        public double value(final double x) {
            double value = strike_;
            for (int i = 0; i < discountRatios_.size(); ++i)
                value -= amounts_.get(i) * discountBondRatio(i, x);
            return value;
        }
    }

    @Override
    public void calculate() {
        QL_REQUIRE(arguments_.settlementMethod != Settlement.Method.ParYieldCurve,
                "cash settled (ParYieldCurve) swaptions not priced with "
                        + "JamshidianSwaptionEngine");

        QL_REQUIRE(arguments_.exercise.type() == Exercise.Type.European,
                "cannot use the Jamshidian decomposition "
                        + "on exotic swaptions");

        QL_REQUIRE(arguments_.swap.spread() == 0.0,
                "non zero spread (" + arguments_.swap.spread() + ") not allowed");

        QL_REQUIRE(!Double.isNaN(arguments_.nominal),
                "non-constant nominals are not supported yet");

        QL_REQUIRE(model_ != null, "no model specified");

        final Date referenceDate;
        final DayCounter dayCounter;

        if (model_ instanceof TermStructureConsistentModel tsmodel) {
            referenceDate = tsmodel.termStructure().currentLink().referenceDate();
            dayCounter = tsmodel.termStructure().currentLink().dayCounter();
        } else {
            QL_REQUIRE(termStructure_ != null && !termStructure_.empty(),
                    "no term structure specified");
            referenceDate = termStructure_.currentLink().referenceDate();
            dayCounter = termStructure_.currentLink().dayCounter();
        }

        SwaptionCashflowData data = SwaptionCashflowData.from(arguments_.swap);

        List<Double> amounts = new ArrayList<>(data.fixedCoupons);
        amounts.set(amounts.size() - 1,
                amounts.get(amounts.size() - 1) + arguments_.nominal);

        double maturity = dayCounter.yearFraction(referenceDate,
                arguments_.exercise.date(0));

        List<Double> fixedPayTimes = new ArrayList<>(data.fixedPayDates.size());
        double valueTime = dayCounter.yearFraction(referenceDate,
                data.fixedResetDates.get(0));
        for (Date payDate : data.fixedPayDates)
            fixedPayTimes.add(dayCounter.yearFraction(referenceDate, payDate));

        RStarFinder finder = new RStarFinder(model_, arguments_.nominal,
                maturity, valueTime, fixedPayTimes, amounts);
        Brent s1d = new Brent();
        double minStrike = -10.0;
        double maxStrike = 10.0;
        s1d.setMaxEvaluations(10000);
        s1d.setLowerBound(minStrike);
        s1d.setUpperBound(maxStrike);
        double rStar = s1d.solve(finder, 1e-8, 0.05, minStrike, maxStrike);

        Option.Type w = arguments_.swap.swapType() == jquant.instruments.Swap.Type.Payer
                ? Option.Type.Put : Option.Type.Call;

        double value = 0.0;
        for (int i = 0; i < data.fixedCoupons.size(); ++i) {
            double fixedPayTime = dayCounter.yearFraction(referenceDate,
                    data.fixedPayDates.get(i));
            double strike = finder.discountBondRatio(i, rStar);
            double dboValue = model_.discountBondOption(w, strike, maturity,
                    valueTime, fixedPayTime);
            value += amounts.get(i) * dboValue;
        }
        results_.value = value;
    }

    private static int upperBound(final List<Date> dates, final Date target) {
        for (int i = 0; i < dates.size(); ++i) {
            if (TimeUtils.greater(dates.get(i), target))
                return i;
        }
        return dates.size();
    }
}
