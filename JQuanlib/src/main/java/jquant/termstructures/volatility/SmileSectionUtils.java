package jquant.termstructures.volatility;

import jquant.termstructures.SmileSection;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.math.MathUtils.QL_EPSILON;
import static jquant.math.MathUtils.close;
import static jquant.termstructures.volatility.Sarb.VolatilityType.Normal;
import static jquant.termstructures.volatility.Sarb.VolatilityType.ShiftedLognormal;

/**
 * Smile-section utilities.
 *
 * <p>Ported from QuantLib
 * {@code ql/termstructures/volatility/smilesectionutils.hpp}. The moneyness
 * is expressed in absolute terms for normal and in relative terms for
 * shifted lognormal volatility smile sections.
 *
 * <p>The official class has no virtual functions; the arbitrage-free region
 * search and its point deletion are reproduced literally.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/volatility/smilesectionutils.hpp
 */
public class SmileSectionUtils {

    private final List<Double> m_;
    private final List<Double> c_;
    private final List<Double> k_;
    private int leftIndex_;
    private int rightIndex_;
    private final double f_;

    /** Official defaults: empty moneyness grid, {@code Null<Real>()} ATM, no deletion. */
    public SmileSectionUtils(final SmileSection section) {
        this(section, new ArrayList<>(), Double.NaN, false);
    }

    public SmileSectionUtils(final SmileSection section,
                             final List<Double> moneynessGrid) {
        this(section, moneynessGrid, Double.NaN, false);
    }

    public SmileSectionUtils(final SmileSection section,
                             final List<Double> moneynessGrid,
                             final double atm) {
        this(section, moneynessGrid, atm, false);
    }

    public SmileSectionUtils(final SmileSection section,
                             final List<Double> moneynessGrid,
                             final double atm,
                             final boolean deleteArbitragePoints) {

        m_ = new ArrayList<>();
        k_ = new ArrayList<>();
        c_ = new ArrayList<>();

        if (!moneynessGrid.isEmpty()) {
            QL_REQUIRE(
                    section.volatilityType() == Normal || moneynessGrid.get(0) >= 0.0,
                    "moneyness grid should only contain non negative values ("
                            + moneynessGrid.get(0) + ")");
            for (int i = 0; i < moneynessGrid.size() - 1; i++) {
                QL_REQUIRE(moneynessGrid.get(i) < moneynessGrid.get(i + 1),
                        "moneyness grid should contain strictly increasing "
                                + "values ("
                                + moneynessGrid.get(i) + ","
                                + moneynessGrid.get(i + 1) + " at indices " + i
                                + ", " + (i + 1) + ")");
            }
        }

        if (Double.isNaN(atm)) {
            f_ = section.atmLevel();
            QL_REQUIRE(!Double.isNaN(f_),
                    "atm level must be provided by source section or given "
                            + "in the constructor");
        } else {
            f_ = atm;
        }

        List<Double> tmp;

        final double[] defaultMoney = {0.0, 0.01, 0.05, 0.10, 0.25, 0.40,
                0.50, 0.60, 0.70, 0.80, 0.90, 1.0,
                1.25, 1.5, 1.75, 2.0, 5.0, 7.5,
                10.0, 15.0, 20.0};
        final double[] defaultMoneyNormal = {
                -0.20, -0.15, -0.10, -0.075, -0.05, -0.04, -0.03,
                -0.02, -0.015, -0.01, -0.0075, -0.0050, -0.0025, 0.0,
                0.0025, 0.0050, 0.0075, 0.01, 0.015, 0.02, 0.03,
                0.04, 0.05, 0.075, 0.10, 0.15, 0.20
        };

        if (moneynessGrid.isEmpty()) {
            tmp = new ArrayList<>();
            double[] source = section.volatilityType() == Normal
                    ? defaultMoneyNormal : defaultMoney;
            for (double d : source)
                tmp.add(d);
        } else
            tmp = new ArrayList<>(moneynessGrid);

        double shift = section.shift();

        if (section.volatilityType() == ShiftedLognormal && tmp.get(0) > QL_EPSILON) {
            m_.add(0.0);
            k_.add(-shift);
        }

        boolean minStrikeAdded = false, maxStrikeAdded = false;
        for (double i : tmp) {
            double k = section.volatilityType() == Normal ? f_ + i : i * (f_ + shift) - shift;
            if ((section.volatilityType() == ShiftedLognormal && i <= QL_EPSILON) ||
                    (k >= section.minStrike() && k <= section.maxStrike())) {
                if (!minStrikeAdded || !close(k, section.minStrike())) {
                    m_.add(i);
                    k_.add(k);
                }
                if (close(k, section.maxStrike()))
                    maxStrikeAdded = true;
            } else { // if the section provides a limited strike range
                // we put the respective endpoint in our grid
                // in order to not loose too much information
                if (k < section.minStrike() && !minStrikeAdded) {
                    m_.add(section.volatilityType() == Normal
                            ? section.minStrike() - f_
                            : (section.minStrike() + shift) / f_);
                    k_.add(section.minStrike());
                    minStrikeAdded = true;
                }
                if (k > section.maxStrike() && !maxStrikeAdded) {
                    m_.add(section.volatilityType() == Normal
                            ? section.maxStrike() - f_
                            : (section.maxStrike() + shift) / f_);
                    k_.add(section.maxStrike());
                    maxStrikeAdded = true;
                }
            }
        }

        // only known for shifted lognormal vols, otherwise we include
        // the lower strike in the loop below
        if (section.volatilityType() == ShiftedLognormal)
            c_.add(f_ + shift);

        for (int i = (section.volatilityType() == Normal ? 0 : 1);
             i < k_.size(); i++) {
            c_.add(section.optionPrice(k_.get(i), jquant.Option.Type.Call, 1.0));
        }

        int centralIndex =
                upperBound(m_, (section.volatilityType() == Normal ? 0.0 : 1.0)
                        - QL_EPSILON);
        QL_REQUIRE(centralIndex < k_.size() - 1 && centralIndex > 1,
                "Atm point in moneyness grid ("
                        + centralIndex + ") too close to boundary.");

        // shift central index to the right if necessary
        // (sometimes even the atm point lies in an arbitrageable area)

        while (centralIndex < k_.size() - 1 &&
                !af(centralIndex, centralIndex, centralIndex + 1))
            centralIndex++;

        QL_REQUIRE(centralIndex < k_.size(),
                "central index is at right boundary");

        leftIndex_ = centralIndex;
        rightIndex_ = centralIndex;

        boolean done = false;
        while (!done) {

            boolean isAf = true;
            done = true;

            while (isAf && rightIndex_ < k_.size() - 1) {
                rightIndex_++;
                isAf = af(leftIndex_, rightIndex_, rightIndex_) &&
                        af(leftIndex_, rightIndex_ - 1, rightIndex_);
            }
            if (!isAf)
                rightIndex_--;

            isAf = true;
            while (isAf && leftIndex_ > 1) {
                leftIndex_--;
                isAf = af(leftIndex_, leftIndex_, rightIndex_) &&
                        af(leftIndex_, leftIndex_ + 1, rightIndex_);
            }
            if (!isAf)
                leftIndex_++;

            if (rightIndex_ < leftIndex_)
                rightIndex_ = leftIndex_;

            if (deleteArbitragePoints && leftIndex_ > 1) {
                m_.remove(leftIndex_ - 1);
                k_.remove(leftIndex_ - 1);
                c_.remove(leftIndex_ - 1);
                leftIndex_--;
                if (rightIndex_ > 0)
                    rightIndex_--;
                done = false;
            }
            if (deleteArbitragePoints && rightIndex_ < k_.size() - 1) {
                m_.remove(rightIndex_ + 1);
                k_.remove(rightIndex_ + 1);
                c_.remove(rightIndex_ + 1);
                if (rightIndex_ > 0)
                    rightIndex_--;
                done = false;
            }
        }

        QL_REQUIRE(rightIndex_ > leftIndex_,
                "arbitrage free region must at least contain two "
                        + "points (only index is "
                        + leftIndex_ + ")");
    }

    public double[] arbitragefreeRegion() {
        return new double[]{k_.get(leftIndex_), k_.get(rightIndex_)};
    }

    public int[] arbitragefreeIndices() {
        return new int[]{leftIndex_, rightIndex_};
    }

    public List<Double> moneyGrid() {
        return m_;
    }

    public List<Double> strikeGrid() {
        return k_;
    }

    public List<Double> callPrices() {
        return c_;
    }

    public double atmLevel() {
        return f_;
    }

    private boolean af(final int i0, final int i, final int i1) {
        if (i == 0)
            return true;
        int im = i - 1 >= i0 ? i - 1 : 0;
        double q1 = (c_.get(i) - c_.get(im)) / (k_.get(i) - k_.get(im));
        if (q1 < -1.0 || q1 > 0.0)
            return false;
        if (i >= i1)
            return true;
        double q2 = (c_.get(i + 1) - c_.get(i)) / (k_.get(i + 1) - k_.get(i));
        return q1 <= q2 && q2 <= 0.0;
    }

    /** {@code std::upper_bound}: first index whose value is greater than x. */
    private static int upperBound(final List<Double> values, final double x) {
        int lo = 0, hi = values.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (values.get(mid) <= x)
                lo = mid + 1;
            else
                hi = mid;
        }
        return lo;
    }
}
