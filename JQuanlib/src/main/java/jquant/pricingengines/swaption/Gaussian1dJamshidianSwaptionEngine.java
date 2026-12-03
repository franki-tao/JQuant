package jquant.pricingengines.swaption;

import jquant.Exercise;
import jquant.Handle;
import jquant.Option;
import jquant.instruments.Settlement;
import jquant.instruments.Swaption;
import jquant.math.Function;
import jquant.math.solvers1d.Brent;
import jquant.models.shortrate.onefactormodels.Gaussian1dModel;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Jamshidian decomposition swaption engine for {@link Gaussian1dModel}.
 *
 * <p>Ported from QuantLib
 * {@code ql/pricingengines/swaption/gaussian1djamshidianswaptionengine.{hpp,cpp}}.
 * The payment-lag handling of the 2026 official source (folding the frozen
 * delay adjustment into the par nominal) is included.
 */
public class Gaussian1dJamshidianSwaptionEngine extends Swaption.engine {

    private final Gaussian1dModel model_;

    public Gaussian1dJamshidianSwaptionEngine(final Gaussian1dModel model) {
        model_ = model;
        results_.additionalResults = new java.util.HashMap<>();
        registerWith(model_);
    }

    private static final class RStarFinder implements Function {
        private final Gaussian1dModel model_;
        private final double strike_;
        private final Date maturityDate_;
        private final Date valueDate_;
        private final int startIndex_;
        private final List<Date> times_;
        private final List<Double> amounts_;

        RStarFinder(final Gaussian1dModel model,
                    final double nominal,
                    final Date maturityDate,
                    final Date valueDate,
                    final List<Date> fixedPayDates,
                    final List<Double> amounts,
                    final int startIndex) {
            model_ = model;
            strike_ = nominal;
            maturityDate_ = maturityDate;
            valueDate_ = valueDate;
            startIndex_ = startIndex;
            times_ = fixedPayDates;
            amounts_ = amounts;
        }

        @Override
        public double value(final double y) {
            double value = strike_;
            for (int i = startIndex_; i < times_.size(); ++i) {
                double dbValue = model_.zerobond(times_.get(i), maturityDate_, y)
                        / model_.zerobond(valueDate_, maturityDate_, y);
                value -= amounts_.get(i) * dbValue;
            }
            return value;
        }
    }

    @Override
    public void calculate() {
        QL_REQUIRE(arguments_.settlementMethod != Settlement.Method.ParYieldCurve,
                "cash settled (ParYieldCurve) swaptions not priced with "
                        + "Gaussian1dJamshidianSwaptionEngine");

        QL_REQUIRE(arguments_.exercise.type() == Exercise.Type.European,
                "cannot use the Jamshidian decomposition "
                        + "on exotic swaptions");

        QL_REQUIRE(arguments_.swap.spread() == 0.0,
                "non zero spread (" + arguments_.swap.spread() + ") not allowed");

        QL_REQUIRE(!Double.isNaN(arguments_.nominal),
                "non-constant nominals are not supported yet");

        final DayCounter dayCounter =
                model_.termStructure().currentLink().dayCounter();

        SwaptionCashflowData data = SwaptionCashflowData.from(arguments_.swap);

        int startIndex = upperBound(data.fixedResetDates,
                arguments_.exercise.date(0).add(-1));
        // only consider coupons with start date >= exercise dates

        List<Double> amounts = new ArrayList<>(data.fixedCoupons);
        List<Date> payDates = new ArrayList<>(data.fixedPayDates);
        Date floatingAccrualEnd =
                arguments_.swap.floatingSchedule().dates()
                        .get(arguments_.swap.floatingSchedule().dates().size() - 1);
        amounts.add(arguments_.nominal);
        payDates.add(floatingAccrualEnd);

        double parNominal = arguments_.nominal;
        {
            Handle<YieldTermStructure> curve = model_.termStructure();
            List<Date> floatDates = arguments_.swap.floatingSchedule().dates();
            double dfValue = curve.currentLink().discount(
                    data.fixedResetDates.get(startIndex));
            for (int j = 0; j + 1 < floatDates.size()
                    && j < data.floatingPayDates.size(); ++j) {
                if (TimeUtils.less(floatDates.get(j),
                        data.fixedResetDates.get(startIndex)))
                    continue;
                Date accrualEnd = floatDates.get(j + 1);
                if (TimeUtils.greater(data.floatingPayDates.get(j), accrualEnd)) {
                    double dfStart = curve.currentLink().discount(floatDates.get(j));
                    double dfEnd = curve.currentLink().discount(accrualEnd);
                    double dfPay = curve.currentLink().discount(
                            data.floatingPayDates.get(j));
                    /* Without a lag the NPV is N*(dfStart-dfEnd); with a lag it
                       is N*(dfStart-dfEnd)*(dfPay/dfEnd). Jamshidian cannot
                       discount coupons to separate dates, so the difference is
                       frozen at time zero and folded into the notional at the
                       value date. */
                    parNominal -= arguments_.nominal * (dfStart - dfEnd)
                            * (1.0 - dfPay / dfEnd) / dfValue;
                }
            }
        }

        RStarFinder finder = new RStarFinder(model_, parNominal,
                arguments_.exercise.date(0),
                data.fixedResetDates.get(startIndex),
                payDates, amounts, startIndex);
        Brent s1d = new Brent();
        double minStrike = -8.0;
        double maxStrike = 8.0;
        s1d.setMaxEvaluations(10000);
        s1d.setLowerBound(minStrike);
        s1d.setUpperBound(maxStrike);
        double rStar = s1d.solve(finder, 1e-8, 0.00, minStrike, maxStrike);

        Option.Type w = arguments_.swap.swapType() == jquant.instruments.Swap.Type.Payer
                ? Option.Type.Put : Option.Type.Call;

        double value = 0.0;
        for (int i = startIndex; i < amounts.size(); ++i) {
            double strike = model_.zerobond(payDates.get(i),
                    arguments_.exercise.date(0), rStar)
                    / model_.zerobond(data.fixedResetDates.get(startIndex),
                    arguments_.exercise.date(0), rStar);
            double dboValue = model_.zerobondOption(w,
                    arguments_.exercise.date(0),
                    data.fixedResetDates.get(startIndex),
                    payDates.get(i), strike);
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
