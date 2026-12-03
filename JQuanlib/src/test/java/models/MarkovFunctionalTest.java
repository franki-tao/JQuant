package models;

import jquant.BermudanExercise;
import jquant.EuropeanExercise;
import jquant.Exercise;
import jquant.Handle;
import jquant.Option;
import jquant.SavedSettings;
import jquant.Settings;
import jquant.indexes.Euribor;
import jquant.indexes.EuriborSwapIsdaFixA;
import jquant.indexes.IborIndex;
import jquant.indexes.IndexManager;
import jquant.indexes.SwapIndex;
import jquant.instruments.CapFloor;
import jquant.instruments.MakeCapFloor;
import jquant.instruments.MakeSwaption;
import jquant.instruments.MakeVanillaSwap;
import jquant.instruments.Swaption;
import jquant.instruments.VanillaSwap;
import jquant.math.Array;
import jquant.math.Matrix;
import jquant.math.interpolations.CubicInterpolation;
import jquant.math.optimization.EndCriteria;
import jquant.math.optimization.LevenbergMarquardt;
import jquant.models.CalibrationHelper;
import jquant.models.shortrate.calibrationhelpers.SwaptionHelper;
import jquant.models.shortrate.onefactormodels.Gaussian1dModel;
import jquant.models.shortrate.onefactormodels.MarkovFunctional;
import jquant.pricingengines.capfloor.BlackCapFloorEngine;
import jquant.pricingengines.capfloor.Gaussian1dCapFloorEngine;
import jquant.pricingengines.swaption.BlackSwaptionEngine;
import jquant.pricingengines.swaption.Gaussian1dSwaptionEngine;
import jquant.processes.MfStateProcess;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.SmileSection;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.volatility.InterpolatedSmileSection;
import jquant.termstructures.volatility.KahaleSmileSection;
import jquant.termstructures.volatility.SmileSectionUtils;
import jquant.termstructures.volatility.capfloor.CapFloorTermVolSurface;
import jquant.termstructures.volatility.optionlet.ConstantOptionletVolatility;
import jquant.termstructures.volatility.optionlet.OptionletStripper1;
import jquant.termstructures.volatility.optionlet.OptionletVolatilityStructure;
import jquant.termstructures.volatility.optionlet.StrippedOptionletAdapter;
import jquant.termstructures.volatility.swaption.ConstantSwaptionVolatility;
import jquant.termstructures.volatility.swaption.SabrSwaptionVolatilityCube;
import jquant.termstructures.volatility.swaption.SwaptionVolatilityCube;
import jquant.termstructures.volatility.swaption.SwaptionVolatilityMatrix;
import jquant.termstructures.volatility.swaption.SwaptionVolatilityStructure;
import jquant.termstructures.yield.DepositRateHelper;
import jquant.termstructures.yield.FlatForward;
import jquant.termstructures.yield.FraRateHelper;
import jquant.termstructures.yield.PiecewiseYieldCurve;
import jquant.termstructures.yield.RateHelper;
import jquant.termstructures.yield.SwapRateHelper;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.Frequency;
import jquant.time.Month;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import jquant.time.calendars.Target;
import jquant.time.daycounters.Actual360;
import jquant.time.daycounters.Actual365Fixed;
import jquant.time.daycounters.Thirty360;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static jquant.Option.Type.Call;
import static jquant.math.MathUtils.NULL_REAL;
import static jquant.pricingengines.BlackFormula.blackFormula;
import static jquant.pricingengines.BlackFormula.blackFormulaImpliedStdDev;
import static jquant.termstructures.volatility.Sarb.VolatilityType.ShiftedLognormal;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Official QuantLib {@code test-suite/markovfunctional.cpp}, all 20 cases.
 *
 * <p>Fixtures, market data, tolerances and expected values are ported
 * verbatim. Where the official code uses defaults that Java cannot express,
 * the official default values are spelled out explicitly.
 */
public class MarkovFunctionalTest {

    private SavedSettings savedSettings;

    @BeforeEach
    public void setUp() {
        savedSettings = new SavedSettings();
    }

    @AfterEach
    public void tearDown() {
        IndexManager.Instance.clearHistories();
        savedSettings.restore();
    }

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

    private static Calendar target() {
        return new Target();
    }

    private static Handle<YieldTermStructure> flatYts() {
        return new Handle<>(new FlatForward(0, target(), 0.03,
                new Actual365Fixed()), true);
    }

    private static Handle<SwaptionVolatilityStructure> flatSwaptionVts() {
        return new Handle<>(new ConstantSwaptionVolatility(0, target(),
                BusinessDayConvention.MODIFIED_FOLLOWING, 0.20,
                new Actual365Fixed(), ShiftedLognormal, 0.0), true);
    }

    private static Handle<OptionletVolatilityStructure> flatOptionletVts() {
        return new Handle<>(new ConstantOptionletVolatility(0, target(),
                BusinessDayConvention.MODIFIED_FOLLOWING, 0.20,
                new Actual365Fixed()), true);
    }

    private static final double[] Q6MH = {
            0.0001, 0.0001, 0.0001, 0.0003, 0.00055, 0.0009,
            0.0014, 0.0019, 0.0025, 0.0031, 0.00325, 0.00313,
            0.0031, 0.00307, 0.00309, 0.00339, 0.00316, 0.00326,
            0.00335, 0.00343, 0.00358, 0.00351, 0.00388, 0.00404,
            0.00425, 0.00442, 0.00462, 0.00386, 0.00491, 0.00647,
            0.00837, 0.01033, 0.01218, 0.01382, 0.01527, 0.01654,
            0.0177, 0.01872, 0.01959, 0.0203, 0.02088, 0.02132,
            0.02164, 0.02186, 0.02202, 0.02213, 0.02222, 0.02229,
            0.02234, 0.02238, 0.02241, 0.02243, 0.02244, 0.02245,
            0.02247, 0.0225, 0.02284, 0.02336, 0.02407, 0.0245
    };

    private static final Period[] Q6MH1 = {
            new Period(1, TimeUnit.DAYS), new Period(1, TimeUnit.DAYS),
            new Period(1, TimeUnit.DAYS), new Period(1, TimeUnit.WEEKS),
            new Period(1, TimeUnit.MONTHS), new Period(2, TimeUnit.MONTHS),
            new Period(3, TimeUnit.MONTHS), new Period(4, TimeUnit.MONTHS),
            new Period(5, TimeUnit.MONTHS), new Period(6, TimeUnit.MONTHS)
    };

    private static final Period[] Q6MH2 = {
            new Period(7, TimeUnit.MONTHS), new Period(8, TimeUnit.MONTHS),
            new Period(9, TimeUnit.MONTHS), new Period(10, TimeUnit.MONTHS),
            new Period(11, TimeUnit.MONTHS), new Period(1, TimeUnit.YEARS),
            new Period(13, TimeUnit.MONTHS), new Period(14, TimeUnit.MONTHS),
            new Period(15, TimeUnit.MONTHS), new Period(16, TimeUnit.MONTHS),
            new Period(17, TimeUnit.MONTHS), new Period(18, TimeUnit.MONTHS),
            new Period(19, TimeUnit.MONTHS), new Period(20, TimeUnit.MONTHS),
            new Period(21, TimeUnit.MONTHS), new Period(22, TimeUnit.MONTHS),
            new Period(23, TimeUnit.MONTHS), new Period(2, TimeUnit.YEARS),
            new Period(3, TimeUnit.YEARS), new Period(4, TimeUnit.YEARS),
            new Period(5, TimeUnit.YEARS), new Period(6, TimeUnit.YEARS),
            new Period(7, TimeUnit.YEARS), new Period(8, TimeUnit.YEARS),
            new Period(9, TimeUnit.YEARS), new Period(10, TimeUnit.YEARS),
            new Period(11, TimeUnit.YEARS), new Period(12, TimeUnit.YEARS),
            new Period(13, TimeUnit.YEARS), new Period(14, TimeUnit.YEARS),
            new Period(15, TimeUnit.YEARS), new Period(16, TimeUnit.YEARS),
            new Period(17, TimeUnit.YEARS), new Period(18, TimeUnit.YEARS),
            new Period(19, TimeUnit.YEARS), new Period(20, TimeUnit.YEARS),
            new Period(21, TimeUnit.YEARS), new Period(22, TimeUnit.YEARS),
            new Period(23, TimeUnit.YEARS), new Period(24, TimeUnit.YEARS),
            new Period(25, TimeUnit.YEARS), new Period(26, TimeUnit.YEARS),
            new Period(27, TimeUnit.YEARS), new Period(28, TimeUnit.YEARS),
            new Period(29, TimeUnit.YEARS), new Period(30, TimeUnit.YEARS),
            new Period(35, TimeUnit.YEARS), new Period(40, TimeUnit.YEARS),
            new Period(50, TimeUnit.YEARS), new Period(60, TimeUnit.YEARS)
    };

    private static Handle<jquant.Quote> q(double value) {
        return new Handle<>(new SimpleQuote(value), true);
    }

    private static Handle<YieldTermStructure> md0Yts() {

        IborIndex euribor6mEmpty = new Euribor(new Period(6, TimeUnit.MONTHS));

        List<RateHelper> r6m = new ArrayList<>();

        for (int i = 0; i < 10; i++) {
            r6m.add(new DepositRateHelper(q(Q6MH[i]), Q6MH1[i],
                    i < 2 ? i : 2, target(),
                    BusinessDayConvention.MODIFIED_FOLLOWING, false,
                    new Actual360()));
        }

        for (int i = 0; i < 18; i++) {
            if (i + 1 != 6 && i + 1 != 12 && i + 1 != 18) {
                r6m.add(new FraRateHelper(q(Q6MH[10 + i]), i + 1, i + 7, 2,
                        target(), BusinessDayConvention.MODIFIED_FOLLOWING,
                        false, new Actual360(),
                        FraRateHelper.Pillar.LastRelevantDate, true));
            }
        }

        for (int i = 0; i < 15 + 35; i++) {
            if (i + 7 == 12 || i + 7 == 18 || i + 7 >= 24) {
                r6m.add(new SwapRateHelper(q(Q6MH[10 + i]), Q6MH2[i],
                        target(), Frequency.ANNUAL,
                        BusinessDayConvention.MODIFIED_FOLLOWING,
                        new Actual360(), euribor6mEmpty));
            }
        }

        YieldTermStructure curve = new PiecewiseYieldCurve(0, target(), r6m,
                new Actual365Fixed());
        curve.enableExtrapolation();

        return new Handle<>(curve, true);
    }

    private static final Period[] OPTION_TENORS = {
            new Period(1, TimeUnit.MONTHS), new Period(2, TimeUnit.MONTHS),
            new Period(3, TimeUnit.MONTHS), new Period(6, TimeUnit.MONTHS),
            new Period(9, TimeUnit.MONTHS), new Period(1, TimeUnit.YEARS),
            new Period(18, TimeUnit.MONTHS), new Period(2, TimeUnit.YEARS),
            new Period(3, TimeUnit.YEARS), new Period(4, TimeUnit.YEARS),
            new Period(5, TimeUnit.YEARS), new Period(6, TimeUnit.YEARS),
            new Period(7, TimeUnit.YEARS), new Period(8, TimeUnit.YEARS),
            new Period(9, TimeUnit.YEARS), new Period(10, TimeUnit.YEARS),
            new Period(15, TimeUnit.YEARS), new Period(20, TimeUnit.YEARS),
            new Period(25, TimeUnit.YEARS), new Period(30, TimeUnit.YEARS)
    };

    private static final Period[] SWAP_TENORS_ATM = {
            new Period(1, TimeUnit.YEARS), new Period(2, TimeUnit.YEARS),
            new Period(3, TimeUnit.YEARS), new Period(4, TimeUnit.YEARS),
            new Period(5, TimeUnit.YEARS), new Period(6, TimeUnit.YEARS),
            new Period(7, TimeUnit.YEARS), new Period(8, TimeUnit.YEARS),
            new Period(9, TimeUnit.YEARS), new Period(10, TimeUnit.YEARS),
            new Period(15, TimeUnit.YEARS), new Period(20, TimeUnit.YEARS),
            new Period(25, TimeUnit.YEARS), new Period(30, TimeUnit.YEARS)
    };

    private static final double[][] QSW_ATM = {
            {1.81, 0.897, 0.819, 0.692, 0.551, 0.47, 0.416, 0.379, 0.357, 0.335, 0.283, 0.279, 0.283, 0.287},
            {1.717, 0.886, 0.79, 0.69, 0.562, 0.481, 0.425, 0.386, 0.359, 0.339, 0.29, 0.287, 0.292, 0.296},
            {1.762, 0.903, 0.804, 0.693, 0.582, 0.5, 0.448, 0.411, 0.387, 0.365, 0.31, 0.307, 0.312, 0.317},
            {1.662, 0.882, 0.764, 0.67, 0.586, 0.513, 0.468, 0.432, 0.408, 0.388, 0.331, 0.325, 0.33, 0.334},
            {1.53, 0.854, 0.728, 0.643, 0.565, 0.503, 0.464, 0.435, 0.415, 0.393, 0.337, 0.33, 0.333, 0.338},
            {1.344, 0.786, 0.683, 0.609, 0.54, 0.488, 0.453, 0.429, 0.411, 0.39, 0.335, 0.329, 0.332, 0.336},
            {1.1, 0.711, 0.617, 0.548, 0.497, 0.456, 0.43, 0.408, 0.392, 0.374, 0.328, 0.323, 0.326, 0.33},
            {0.956, 0.638, 0.553, 0.496, 0.459, 0.427, 0.403, 0.385, 0.371, 0.359, 0.321, 0.318, 0.323, 0.327},
            {0.671, 0.505, 0.45, 0.42, 0.397, 0.375, 0.36, 0.347, 0.337, 0.329, 0.305, 0.303, 0.309, 0.313},
            {0.497, 0.406, 0.378, 0.36, 0.348, 0.334, 0.323, 0.315, 0.309, 0.304, 0.289, 0.289, 0.294, 0.297},
            {0.404, 0.352, 0.334, 0.322, 0.313, 0.304, 0.296, 0.291, 0.288, 0.286, 0.278, 0.277, 0.281, 0.282},
            {0.345, 0.312, 0.302, 0.294, 0.286, 0.28, 0.276, 0.274, 0.273, 0.273, 0.267, 0.265, 0.268, 0.269},
            {0.305, 0.285, 0.277, 0.271, 0.266, 0.262, 0.26, 0.259, 0.26, 0.262, 0.259, 0.256, 0.257, 0.256},
            {0.282, 0.265, 0.259, 0.254, 0.251, 0.25, 0.25, 0.251, 0.253, 0.256, 0.253, 0.25, 0.249, 0.246},
            {0.263, 0.248, 0.244, 0.241, 0.24, 0.24, 0.242, 0.245, 0.249, 0.252, 0.249, 0.245, 0.243, 0.238},
            {0.242, 0.234, 0.232, 0.232, 0.233, 0.235, 0.239, 0.243, 0.247, 0.249, 0.246, 0.242, 0.237, 0.231},
            {0.233, 0.234, 0.241, 0.246, 0.249, 0.253, 0.257, 0.261, 0.263, 0.264, 0.251, 0.236, 0.222, 0.214},
            {0.262, 0.26, 0.262, 0.263, 0.263, 0.266, 0.268, 0.269, 0.269, 0.265, 0.237, 0.214, 0.202, 0.196},
            {0.26, 0.26, 0.261, 0.261, 0.258, 0.255, 0.252, 0.248, 0.245, 0.24, 0.207, 0.187, 0.182, 0.176},
            {0.236, 0.223, 0.221, 0.218, 0.214, 0.21, 0.207, 0.204, 0.202, 0.2, 0.175, 0.167, 0.163, 0.158}
    };

    private static final Period[] OPTION_TENORS_SMILE = {
            new Period(3, TimeUnit.MONTHS), new Period(1, TimeUnit.YEARS),
            new Period(5, TimeUnit.YEARS), new Period(10, TimeUnit.YEARS),
            new Period(20, TimeUnit.YEARS), new Period(30, TimeUnit.YEARS)
    };

    private static final Period[] SWAP_TENORS_SMILE = {
            new Period(2, TimeUnit.YEARS), new Period(5, TimeUnit.YEARS),
            new Period(10, TimeUnit.YEARS), new Period(20, TimeUnit.YEARS),
            new Period(30, TimeUnit.YEARS)
    };

    private static final double[] STRIKE_SPREADS = {
            -0.02, -0.01, -0.0050, -0.0025, 0.0, 0.0025, 0.0050, 0.01, 0.02
    };

    private static final double[][] QSW_SMILEH = {
            {2.2562, 2.2562, 2.2562, 0.1851, 0.0, -0.0389, -0.0507, -0.0571, -0.06},
            {14.9619, 14.9619, 0.1249, 0.0328, 0.0, -0.0075, -0.005, 0.0078, 0.0328},
            {0.2296, 0.2296, 0.0717, 0.0267, 0.0, -0.0115, -0.0126, -0.0002, 0.0345},
            {0.6665, 0.1607, 0.0593, 0.0245, 0.0, -0.0145, -0.0204, -0.0164, 0.0102},
            {0.6509, 0.1649, 0.0632, 0.027, 0.0, -0.018, -0.0278, -0.0303, -0.0105},
            {0.6303, 0.6303, 0.6303, 0.1169, 0.0, -0.0469, -0.0699, -0.091, -0.1065},
            {0.4437, 0.4437, 0.0944, 0.0348, 0.0, -0.0206, -0.0327, -0.0439, -0.0472},
            {2.1557, 0.1501, 0.0531, 0.0225, 0.0, -0.0161, -0.0272, -0.0391, -0.0429},
            {0.4365, 0.1077, 0.0414, 0.0181, 0.0, -0.0137, -0.0237, -0.0354, -0.0401},
            {0.4415, 0.1117, 0.0437, 0.0193, 0.0, -0.015, -0.0264, -0.0407, -0.0491},
            {0.4301, 0.0776, 0.0283, 0.0122, 0.0, -0.0094, -0.0165, -0.0262, -0.035},
            {0.2496, 0.0637, 0.0246, 0.0109, 0.0, -0.0086, -0.0153, -0.0247, -0.0334},
            {0.1912, 0.0569, 0.023, 0.0104, 0.0, -0.0085, -0.0155, -0.0256, -0.0361},
            {0.2095, 0.06, 0.0239, 0.0107, 0.0, -0.0087, -0.0156, -0.0254, -0.0348},
            {0.2357, 0.0669, 0.0267, 0.012, 0.0, -0.0097, -0.0174, -0.0282, -0.0383},
            {0.1291, 0.0397, 0.0158, 0.007, 0.0, -0.0056, -0.01, -0.0158, -0.0203},
            {0.1281, 0.0397, 0.0159, 0.0071, 0.0, -0.0057, -0.0102, -0.0164, -0.0215},
            {0.1547, 0.0468, 0.0189, 0.0085, 0.0, -0.0069, -0.0125, -0.0205, -0.0283},
            {0.1851, 0.0522, 0.0208, 0.0093, 0.0, -0.0075, -0.0135, -0.0221, -0.0304},
            {0.1782, 0.0506, 0.02, 0.0089, 0.0, -0.0071, -0.0128, -0.0206, -0.0276},
            {0.2665, 0.0654, 0.0255, 0.0113, 0.0, -0.0091, -0.0163, -0.0265, -0.0367},
            {0.2873, 0.0686, 0.0269, 0.0121, 0.0, -0.0098, -0.0179, -0.0298, -0.043},
            {0.2993, 0.0688, 0.0273, 0.0123, 0.0, -0.0103, -0.0189, -0.0324, -0.0494},
            {0.1869, 0.0501, 0.0202, 0.0091, 0.0, -0.0076, -0.014, -0.0239, -0.0358},
            {0.1573, 0.0441, 0.0178, 0.008, 0.0, -0.0066, -0.0121, -0.0202, -0.0294},
            {0.196, 0.0525, 0.0204, 0.009, 0.0, -0.0071, -0.0125, -0.0197, -0.0253},
            {0.1795, 0.0497, 0.0197, 0.0088, 0.0, -0.0071, -0.0128, -0.0208, -0.0286},
            {0.1401, 0.0415, 0.0171, 0.0078, 0.0, -0.0066, -0.0122, -0.0209, -0.0318},
            {0.112, 0.0344, 0.0142, 0.0065, 0.0, -0.0055, -0.01, -0.0171, -0.0256},
            {0.1077, 0.0328, 0.0134, 0.0061, 0.0, -0.005, -0.0091, -0.0152, -0.0216}
    };

    private static Handle<SwaptionVolatilityStructure> md0SwaptionVts() {

        List<List<Handle<jquant.Quote>>> qSwAtm = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            List<Handle<jquant.Quote>> row = new ArrayList<>();
            for (int j = 0; j < 14; j++)
                row.add(q(QSW_ATM[i][j]));
            qSwAtm.add(row);
        }

        Handle<SwaptionVolatilityStructure> swaptionVolAtm = new Handle<>(
                new SwaptionVolatilityMatrix(target(),
                        BusinessDayConvention.MODIFIED_FOLLOWING,
                        List.of(OPTION_TENORS), List.of(SWAP_TENORS_ATM),
                        qSwAtm, new Actual365Fixed()), true);

        List<List<Handle<jquant.Quote>>> qSwSmile = new ArrayList<>();
        List<List<Handle<jquant.Quote>>> parameterGuess = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            List<Handle<jquant.Quote>> smileRow = new ArrayList<>();
            for (int j = 0; j < 9; j++)
                smileRow.add(q(QSW_SMILEH[i][j]));
            qSwSmile.add(smileRow);

            List<Handle<jquant.Quote>> guessRow = new ArrayList<>();
            double[] guess = {0.01, 0.2, 0.8, -0.2};
            for (int j = 0; j < 4; j++)
                guessRow.add(q(guess[j]));
            parameterGuess.add(guessRow);
        }

        boolean[] parameterFixed = {false, false, false, false};

        EndCriteria ec = new EndCriteria(50000, 250, 1E-6, 1E-6, 1E-6);

        SwapIndex swapIndex = new EuriborSwapIsdaFixA(
                new Period(30, TimeUnit.YEARS), md0Yts());
        SwapIndex shortSwapIndex = new EuriborSwapIsdaFixA(
                new Period(1, TimeUnit.YEARS), md0Yts());

        SabrSwaptionVolatilityCube cube = new SabrSwaptionVolatilityCube(
                swaptionVolAtm, List.of(OPTION_TENORS_SMILE),
                List.of(SWAP_TENORS_SMILE), STRIKE_SPREADS, qSwSmile,
                swapIndex, shortSwapIndex, true, parameterGuess, parameterFixed,
                true, ec, 0.0050, null, NULL_REAL, false, 50, false, 0.0001,
                false);

        cube.enableExtrapolation();
        return new Handle<>(cube, true);
    }

    private static final Period[] OPTION_TENORS_CAPLET = {
            new Period(1, TimeUnit.YEARS), new Period(18, TimeUnit.MONTHS),
            new Period(2, TimeUnit.YEARS), new Period(3, TimeUnit.YEARS),
            new Period(4, TimeUnit.YEARS), new Period(5, TimeUnit.YEARS),
            new Period(6, TimeUnit.YEARS), new Period(7, TimeUnit.YEARS),
            new Period(8, TimeUnit.YEARS), new Period(9, TimeUnit.YEARS),
            new Period(10, TimeUnit.YEARS), new Period(12, TimeUnit.YEARS),
            new Period(15, TimeUnit.YEARS), new Period(20, TimeUnit.YEARS),
            new Period(25, TimeUnit.YEARS), new Period(30, TimeUnit.YEARS)
    };

    private static final double[] CAPLET_STRIKES = {
            0.0025, 0.0050, 0.0100, 0.0150, 0.0200, 0.0225,
            0.0250, 0.0300, 0.0350, 0.0400, 0.0500, 0.0600
    };

    private static final double[][] VOLSA = {
            {1.3378, 1.3032, 1.2514, 1.081, 1.019, 0.961, 0.907, 0.862, 0.822, 0.788, 0.758, 0.709, 0.66, 0.619, 0.597, 0.579},
            {1.1882, 1.1057, 0.9823, 0.879, 0.828, 0.779, 0.736, 0.7, 0.67, 0.644, 0.621, 0.582, 0.544, 0.513, 0.496, 0.482},
            {1.1646, 1.0356, 0.857, 0.742, 0.682, 0.626, 0.585, 0.553, 0.527, 0.506, 0.488, 0.459, 0.43, 0.408, 0.396, 0.386},
            {1.1932, 1.0364, 0.8291, 0.691, 0.618, 0.553, 0.509, 0.477, 0.452, 0.433, 0.417, 0.391, 0.367, 0.35, 0.342, 0.335},
            {1.2233, 1.0489, 0.8268, 0.666, 0.582, 0.51, 0.463, 0.43, 0.405, 0.387, 0.372, 0.348, 0.326, 0.312, 0.306, 0.301},
            {1.2369, 1.0555, 0.8283, 0.659, 0.57, 0.495, 0.447, 0.414, 0.388, 0.37, 0.355, 0.331, 0.31, 0.298, 0.293, 0.289},
            {1.2498, 1.0622, 0.8307, 0.653, 0.56, 0.483, 0.434, 0.4, 0.374, 0.356, 0.341, 0.318, 0.297, 0.286, 0.282, 0.279},
            {1.2719, 1.0747, 0.8368, 0.646, 0.546, 0.465, 0.415, 0.38, 0.353, 0.335, 0.32, 0.296, 0.277, 0.268, 0.265, 0.263},
            {1.2905, 1.0858, 0.8438, 0.643, 0.536, 0.453, 0.403, 0.367, 0.339, 0.32, 0.305, 0.281, 0.262, 0.255, 0.254, 0.252},
            {1.3063, 1.0953, 0.8508, 0.642, 0.53, 0.445, 0.395, 0.358, 0.329, 0.31, 0.294, 0.271, 0.252, 0.246, 0.246, 0.244},
            {1.332, 1.1108, 0.8631, 0.642, 0.521, 0.436, 0.386, 0.348, 0.319, 0.298, 0.282, 0.258, 0.24, 0.237, 0.237, 0.236},
            {1.3513, 1.1226, 0.8732, 0.645, 0.517, 0.43, 0.381, 0.344, 0.314, 0.293, 0.277, 0.252, 0.235, 0.233, 0.234, 0.233},
            {1.395, 1.1491, 0.9003, 0.661, 0.511, 0.425, 0.38, 0.344, 0.314, 0.292, 0.275, 0.251, 0.236, 0.236, 0.238, 0.235}
    };

    private static Handle<OptionletVolatilityStructure> md0OptionletVts() {

        int nOptTen = 16;
        int nStrikes = 12;

        Matrix vols = new Matrix(nOptTen, nStrikes);
        for (int i = 0; i < nStrikes; i++) {
            for (int j = 0; j < nOptTen; j++) {
                vols.set(j, i, VOLSA[i][j]);
            }
        }

        IborIndex iborIndex = new Euribor(new Period(6, TimeUnit.MONTHS), md0Yts());
        CapFloorTermVolSurface cf = new CapFloorTermVolSurface(0, target(),
                BusinessDayConvention.MODIFIED_FOLLOWING,
                List.of(OPTION_TENORS_CAPLET), CAPLET_STRIKES, vols,
                new Actual365Fixed());
        OptionletStripper1 stripper = new OptionletStripper1(cf, iborIndex,
                null, 1.0e-6);

        return new Handle<>(new StrippedOptionletAdapter(stripper), true);
    }

    private static List<Date> expiriesCalBasket1() {
        Date referenceDate = Settings.instance.evaluationDate().Date();
        List<Date> res = new ArrayList<>();
        for (int i = 1; i <= 5; i++)
            res.add(target().advance(referenceDate, i, TimeUnit.YEARS));
        return res;
    }

    private static List<Period> tenorsCalBasket1() {
        return new ArrayList<>(Collections.nCopies(5,
                new Period(10, TimeUnit.YEARS)));
    }

    private static List<Date> expiriesCalBasket2() {
        Date referenceDate = Settings.instance.evaluationDate().Date();
        List<Date> res = new ArrayList<>();
        int[] months = {6, 12, 18, 24, 30, 36, 42, 48, 54, 60};
        for (int m : months)
            res.add(target().advance(referenceDate, m, TimeUnit.MONTHS));
        return res;
    }

    private static List<Date> expiriesCalBasket3() {
        Date referenceDate = Settings.instance.evaluationDate().Date();
        List<Date> res = new ArrayList<>();
        for (int i = 1; i <= 9; i++)
            res.add(target().advance(referenceDate, i, TimeUnit.YEARS));
        return res;
    }

    private static List<Period> tenorsCalBasket3() {
        List<Period> res = new ArrayList<>();
        for (int i = 9; i >= 1; i--)
            res.add(new Period(i, TimeUnit.YEARS));
        return res;
    }

    private static double[] impliedStdDevs(double atm, double[] strikes,
                                           double[] prices) {
        double[] result = new double[prices.length];
        for (int i = 0; i < prices.length; i++) {
            result[i] = blackFormulaImpliedStdDev(Call, strikes[i], atm,
                    prices[i], 1.0, 0.0, 0.2, 1E-8, 1000);
        }
        return result;
    }

    private static SwapIndex swapIndex1y() {
        return new EuriborSwapIsdaFixA(new Period(1, TimeUnit.YEARS),
                new Handle<>(null, false));
    }

    private static Date referenceDate() {
        return new Date(14, Month.NOVEMBER, 2012);
    }

    /** Official {@code QL_CHECK_SMALL}: absolute smallness. */
    private static void checkSmall(double value, double tolerance) {
        if (Math.abs(value) > tolerance)
            fail("value (" + value + ") is not small enough, tolerance is "
                    + tolerance);
    }

    private static void checkSmall(double value, double tolerance,
                                   String message) {
        if (Math.abs(value) > tolerance)
            fail(message + ": value (" + value
                    + ") is not small enough, tolerance is " + tolerance);
    }

    private static final List<Double> MONEY = List.of(
            0.1, 0.25, 0.50, 0.75, 1.0, 1.25, 1.50, 2.0, 5.0);

    // ------------------------------------------------------------------
    // Tests
    // ------------------------------------------------------------------

    @Test
    public void testMfStateProcess() {

        final double tolerance = 1E-10;

        Array times1 = new Array(0);
        Array vols1 = new Array(1, 1.0);
        MfStateProcess sp1 = new MfStateProcess(0.00, times1, vols1);
        double var11 = sp1.variance(0.0, 0.0, 1.0);
        double var12 = sp1.variance(0.0, 0.0, 2.0);
        checkSmall(var11 - 1.0, tolerance,
                "process 1 has not variance 1.0 for dt = 1.0");
        checkSmall(var12 - 2.0, tolerance,
                "process 1 has not variance 1.0 for dt = 1.0");

        Array times2 = new Array(2);
        Array vols2 = new Array(3);
        times2.set(0, 1.0);
        times2.set(1, 2.0);
        vols2.set(0, 1.0);
        vols2.set(1, 2.0);
        vols2.set(2, 3.0);
        MfStateProcess sp2 = new MfStateProcess(0.00, times2, vols2);
        double dif21 = sp2.diffusion(0.0, 0.0);
        double dif22 = sp2.diffusion(0.99, 0.0);
        double dif23 = sp2.diffusion(1.0, 0.0);
        double dif24 = sp2.diffusion(1.9, 0.0);
        double dif25 = sp2.diffusion(2.0, 0.0);
        double dif26 = sp2.diffusion(3.0, 0.0);
        double dif27 = sp2.diffusion(5.0, 0.0);
        checkSmall(dif21 - 1.0, tolerance, "process 2 has wrong drift at 0.0");
        checkSmall(dif22 - 1.0, tolerance, "process 2 has wrong drift at 0.99");
        checkSmall(dif23 - 2.0, tolerance, "process 2 has wrong drift at 1.0");
        checkSmall(dif24 - 2.0, tolerance, "process 2 has wrong drift at 1.9");
        checkSmall(dif25 - 3.0, tolerance, "process 2 has wrong drift at 2.0");
        checkSmall(dif26 - 3.0, tolerance, "process 2 has wrong drift at 3.0");
        checkSmall(dif27 - 3.0, tolerance, "process 2 has wrong drift at 5.0");

        double var21 = sp2.variance(0.0, 0.0, 0.0);
        double var22 = sp2.variance(0.0, 0.0, 0.5);
        double var23 = sp2.variance(0.0, 0.0, 1.0);
        double var24 = sp2.variance(0.0, 0.0, 1.5);
        double var25 = sp2.variance(0.0, 0.0, 3.0);
        double var26 = sp2.variance(0.0, 0.0, 5.0);
        double var27 = sp2.variance(1.2, 0.0, 1.0);
        checkSmall(var21 - 0.0, tolerance, "process 2 has wrong variance at 0.0");
        checkSmall(var22 - 0.5, tolerance, "process 2 has wrong variance at 0.5");
        checkSmall(var23 - 1.0, tolerance, "process 2 has wrong variance at 1.0");
        checkSmall(var24 - 3.0, tolerance, "process 2 has wrong variance at 1.5");
        checkSmall(var25 - 14.0, tolerance, "process 2 has wrong variance at 3.0");
        checkSmall(var26 - 32.0, tolerance, "process 2 has wrong variance at 5.0");
        checkSmall(var27 - 5.0, tolerance,
                "process 2 has wrong variance between 1.2 and 2.2");

        MfStateProcess sp3 = new MfStateProcess(0.01, times2, vols2);
        double var31 = sp3.variance(0.0, 0.0, 0.0);
        double var32 = sp3.variance(0.0, 0.0, 0.5);
        double var33 = sp3.variance(0.0, 0.0, 1.0);
        double var34 = sp3.variance(0.0, 0.0, 1.5);
        double var35 = sp3.variance(0.0, 0.0, 3.0);
        double var36 = sp3.variance(0.0, 0.0, 5.0);
        double var37 = sp3.variance(1.2, 0.0, 1.0);
        checkSmall(var31 - 0.0, tolerance, "process 3 has wrong variance at 0.0");
        checkSmall(var32 - 0.502508354208, tolerance,
                "process 3 has wrong variance at 0.5");
        checkSmall(var33 - 1.01006700134, tolerance,
                "process 3 has wrong variance at 1.0");
        checkSmall(var34 - 3.06070578669, tolerance,
                "process 3 has wrong variance at 1.5");
        checkSmall(var35 - 14.5935513933, tolerance,
                "process 3 has wrong variance at 3.0");
        checkSmall(var36 - 34.0940185819, tolerance,
                "process 3 has wrong variance at 5.0");
        checkSmall(var37 - 5.18130257358, tolerance,
                "process 3 has wrong variance between 1.2 and 2.2");
    }

    @Test
    public void testKahaleSmileSection() {

        final double tol = 1E-8;

        final double atm = 0.05;
        final double t = 1.0;

        final double[] strikes0 = {0.01, 0.02, 0.03, 0.04, 0.05,
                0.06, 0.07, 0.08, 0.09, 0.10};

        List<Double> money = new ArrayList<>();
        double[] calls0 = new double[strikes0.length];
        for (int i = 0; i < strikes0.length; i++) {
            money.add(strikes0[i] / atm);
            calls0[i] = blackFormula(Call, strikes0[i], atm,
                    0.50 * Math.sqrt(t), 1.0, 0.0);
        }

        double[] stdDevs0 = impliedStdDevs(atm, strikes0, calls0);
        SmileSection sec1 = new InterpolatedSmileSection(t, strikes0,
                stdDevs0, atm);

        KahaleSmileSection ksec11 = new KahaleSmileSection(sec1, atm,
                false, false, false, money);
        checkSmall(ksec11.leftCoreStrike() - 0.01, tol,
                "smile11 left af strike is " + ksec11.leftCoreStrike()
                        + " expected 0.01");
        checkSmall(ksec11.rightCoreStrike() - 0.10, tol,
                "smile11 right af strike is " + ksec11.rightCoreStrike()
                        + " expected 0.10");

        double k = strikes0[0];
        while (k <= strikes0[strikes0.length - 1] + tol) {
            double pric0 = sec1.optionPrice(k, Call, 1.0);
            double pric1 = ksec11.optionPrice(k, Call, 1.0);
            checkSmall(pric0 - pric1, tol,
                    "smile11 is not reproduced at strike " + k);
            k += 0.0001;
        }

        KahaleSmileSection ksec12 = new KahaleSmileSection(sec1, atm,
                true, false, false, money);

        assertTrue(Math.abs(ksec12.leftCoreStrike() - 0.02) <= tol
                        || Math.abs(ksec12.leftCoreStrike() - 0.01) <= tol,
                "smile12 left af strike is " + ksec12.leftCoreStrike()
                        + " expected 0.01 or 0.02");
        checkSmall(ksec12.rightCoreStrike() - 0.10, tol,
                "smile12 right af strike is " + ksec12.rightCoreStrike()
                        + " expected 0.10");

        for (int i = 1; i < strikes0.length; i++) {
            double pric0 = sec1.optionPrice(strikes0[i], Call, 1.0);
            double pric1 = ksec12.optionPrice(strikes0[i], Call, 1.0);
            checkSmall(pric0 - pric1, tol,
                    "smile12 is not reproduced on grid at strike "
                            + strikes0[i]);
        }

        k = 0.0010;
        double dig00 = 1.0, dig10 = 1.0;
        while (k <= 2.0 * strikes0[strikes0.length - 1] + tol) {
            double dig0 = ksec11.digitalOptionPrice(k, Call, 1.0, 1.0e-5);
            double dig1 = ksec12.digitalOptionPrice(k, Call, 1.0, 1.0e-5);
            assertTrue(dig0 <= dig00 + tol && dig0 >= 0.0,
                    "arbitrage in digitals11 (" + dig00 + "," + dig0
                            + ") at strike " + k);
            assertTrue(dig1 <= dig10 + tol && dig1 >= 0.0,
                    "arbitrage in digitals12 (" + dig10 + "," + dig1
                            + ") at strike " + k);
            dig00 = dig0;
            dig10 = dig1;
            k += 0.0001;
        }

        KahaleSmileSection ksec13 = new KahaleSmileSection(sec1, atm,
                false, true, false, money);

        k = strikes0[strikes0.length - 1];
        double dig0 = ksec13.digitalOptionPrice(k - 0.0010, Call, 1.0, 1.0e-5);
        while (k <= 10.0 * strikes0[strikes0.length - 1] + tol) {
            double dig = ksec13.digitalOptionPrice(k, Call, 1.0, 1.0e-5);
            assertTrue(dig <= dig0 + tol && dig >= 0.0,
                    "arbitrage in digitals13 (" + dig0 + "," + dig
                            + ") at strike " + k);
            k += 0.0001;
        }

        double[] calls1 = calls0.clone();
        calls1[0] = (atm - strikes0[0]) + 0.0010;
        double[] stdDevs1 = impliedStdDevs(atm, strikes0, calls1);
        SmileSection sec2 = new InterpolatedSmileSection(t, strikes0,
                stdDevs1, atm);

        KahaleSmileSection ksec21 = new KahaleSmileSection(sec2, atm,
                false, false, false, money);
        KahaleSmileSection ksec22 = new KahaleSmileSection(sec2, atm,
                true, false, true, money);

        checkSmall(ksec21.leftCoreStrike() - 0.02, tol,
                "smile21 left af strike is " + ksec21.leftCoreStrike()
                        + " expected 0.02");
        checkSmall(ksec22.leftCoreStrike() - 0.02, tol,
                "smile22 left af strike is " + ksec22.leftCoreStrike()
                        + " expected 0.02");
        checkSmall(ksec21.rightCoreStrike() - 0.10, tol,
                "smile21 right af strike is " + ksec21.rightCoreStrike()
                        + " expected 0.10");
        checkSmall(ksec22.rightCoreStrike() - 0.10, tol,
                "smile22 right af strike is " + ksec22.rightCoreStrike()
                        + " expected 0.10");

        k = 0.0010;
        dig00 = dig10 = 1.0;
        while (k <= 2.0 * strikes0[strikes0.length - 1] + tol) {
            double d0 = ksec21.digitalOptionPrice(k, Call, 1.0, 1.0e-5);
            double d1 = ksec22.digitalOptionPrice(k, Call, 1.0, 1.0e-5);
            assertTrue(d0 <= dig00 + tol && d0 >= 0.0,
                    "arbitrage in digitals21 (" + dig00 + "," + d0
                            + ") at strike " + k);
            assertTrue(d1 <= dig10 + tol && d1 >= 0.0,
                    "arbitrage in digitals22 (" + dig10 + "," + d1
                            + ") at strike " + k);
            dig00 = d0;
            dig10 = d1;
            k += 0.0001;
        }

        double[] calls2 = calls0.clone();
        calls2[8] = 0.9 * calls2[9] + 0.1 * calls2[8];
        double[] stdDevs2 = impliedStdDevs(atm, strikes0, calls2);
        SmileSection sec3 = new InterpolatedSmileSection(t, strikes0,
                stdDevs2, atm);

        KahaleSmileSection ksec31 = new KahaleSmileSection(sec3, atm,
                false, false, false, money);
        KahaleSmileSection ksec32 = new KahaleSmileSection(sec3, atm,
                true, false, true, money);

        checkSmall(ksec31.leftCoreStrike() - 0.01, tol,
                "smile31 left af strike is " + ksec31.leftCoreStrike()
                        + " expected 0.01");
        assertTrue(Math.abs(ksec32.leftCoreStrike() - 0.02) <= tol
                        || Math.abs(ksec32.leftCoreStrike() - 0.01) <= tol,
                "smile32 left af strike is " + ksec32.leftCoreStrike()
                        + " expected 0.01 or 0.02");
        checkSmall(ksec31.rightCoreStrike() - 0.08, tol,
                "smile31 right af strike is " + ksec31.rightCoreStrike()
                        + " expected 0.08");
        checkSmall(ksec32.rightCoreStrike() - 0.10, tol,
                "smile32 right af strike is " + ksec32.rightCoreStrike()
                        + " expected 0.10");

        k = 0.0010;
        dig00 = dig10 = 1.0;
        while (k <= 2.0 * strikes0[strikes0.length - 1] + tol) {
            double d0 = ksec31.digitalOptionPrice(k, Call, 1.0, 1.0e-5);
            double d1 = ksec32.digitalOptionPrice(k, Call, 1.0, 1.0e-5);
            assertTrue(d0 <= dig00 + tol && d0 >= 0.0,
                    "arbitrage in digitals31 (" + dig00 + "," + d0
                            + ") at strike " + k);
            assertTrue(d1 <= dig10 + tol && d1 >= 0.0,
                    "arbitrage in digitals32 (" + dig10 + "," + d1
                            + ") at strike " + k);
            dig00 = d0;
            dig10 = d1;
            k += 0.0001;
        }
    }

    @Test
    public void testSmileSectionUtilsWShapedSmile() {

        final double atm = 0.05;
        final double t = 1.0;

        final double[] strikes0 = {0.01, 0.02, 0.03, 0.04, 0.05,
                0.06, 0.07, 0.08, 0.09, 0.10};
        final double[] vols0 = {0.35, 0.15, 0.40, 0.15, 0.35,
                0.15, 0.40, 0.15, 0.35, 0.20};

        List<Double> money = new ArrayList<>();
        double[] calls = new double[strikes0.length];
        for (int i = 0; i < strikes0.length; i++) {
            money.add(strikes0[i] / atm);
            calls[i] = blackFormula(Call, strikes0[i], atm,
                    vols0[i] * Math.sqrt(t), 1.0, 0.0);
        }

        double[] stdDevs = impliedStdDevs(atm, strikes0, calls);
        SmileSection sec = new InterpolatedSmileSection(t, strikes0,
                stdDevs, atm);

        SmileSectionUtils utils = new SmileSectionUtils(sec, money, atm);

        int[] idx = utils.arbitragefreeIndices();
        assertTrue(idx[1] > idx[0],
                "arbitrage-free region is empty: left index "
                        + idx[0] + ", right index " + idx[1]);
    }

    private static class ValidationOnlySmileFactory
            implements MarkovFunctional.CustomSmileFactory {
        @Override
        public MarkovFunctional.CustomSmileSection smileSection(
                SmileSection source, double atm) {
            throw new IllegalArgumentException(
                    "smile factory must not be called during settings validation");
        }
    }

    @Test
    public void testConflictingSmileSettings() {

        MarkovFunctional.CustomSmileFactory factory =
                new ValidationOnlySmileFactory();
        int[] conflicts = {
                MarkovFunctional.ModelSettings.KahaleSmile
                        | MarkovFunctional.ModelSettings.SabrSmile,
                MarkovFunctional.ModelSettings.KahaleSmile
                        | MarkovFunctional.ModelSettings.CustomSmile,
                MarkovFunctional.ModelSettings.SabrSmile
                        | MarkovFunctional.ModelSettings.CustomSmile,
                MarkovFunctional.ModelSettings.KahaleSmile
                        | MarkovFunctional.ModelSettings.SabrSmile
                        | MarkovFunctional.ModelSettings.CustomSmile,
                MarkovFunctional.ModelSettings.KahaleInterpolation
                        | MarkovFunctional.ModelSettings.SabrSmile,
                MarkovFunctional.ModelSettings.KahaleInterpolation
                        | MarkovFunctional.ModelSettings.CustomSmile
        };
        for (int adjustments : conflicts) {
            MarkovFunctional.ModelSettings settings =
                    new MarkovFunctional.ModelSettings()
                            .withAdjustments(adjustments)
                            .withCustomSmileFactory(factory);
            IllegalArgumentException e = assertThrows(
                    IllegalArgumentException.class, settings::validate);
            assertTrue(e.getMessage().contains(
                            "At most one of KahaleSmile, SabrSmile and CustomSmile "
                                    + "can be specified at the same time"),
                    "unexpected message: " + e.getMessage());
        }
    }

    @Test
    public void testSmileSettingsValidation() {

        MarkovFunctional.ModelSettings defaults =
                new MarkovFunctional.ModelSettings();
        defaults.validate();

        MarkovFunctional.CustomSmileFactory factory =
                new ValidationOnlySmileFactory();
        int[] valid = {
                MarkovFunctional.ModelSettings.AdjustNone,
                MarkovFunctional.ModelSettings.KahaleSmile,
                MarkovFunctional.ModelSettings.SabrSmile,
                MarkovFunctional.ModelSettings.CustomSmile,
                MarkovFunctional.ModelSettings.KahaleInterpolation,
                MarkovFunctional.ModelSettings.KahaleSmile
                        | MarkovFunctional.ModelSettings.SmileDeleteArbitragePoints,
                MarkovFunctional.ModelSettings.SabrSmile
                        | MarkovFunctional.ModelSettings.SmileExponentialExtrapolation,
                MarkovFunctional.ModelSettings.AdjustDigitals
                        | MarkovFunctional.ModelSettings.AdjustYts
                        | MarkovFunctional.ModelSettings.ExtrapolatePayoffFlat
                        | MarkovFunctional.ModelSettings.NoPayoffExtrapolation
        };
        for (int adjustments : valid) {
            MarkovFunctional.ModelSettings settings =
                    new MarkovFunctional.ModelSettings()
                            .withAdjustments(adjustments)
                            .withCustomSmileFactory(factory);
            settings.validate();
            if ((adjustments & MarkovFunctional.ModelSettings.KahaleInterpolation) != 0)
                assertTrue((settings.adjustments_
                                & MarkovFunctional.ModelSettings.KahaleSmile) != 0);
            if ((adjustments & MarkovFunctional.ModelSettings.KahaleSmile) != 0
                    && (adjustments
                    & MarkovFunctional.ModelSettings.SmileDeleteArbitragePoints) != 0)
                assertTrue((settings.adjustments_
                        & MarkovFunctional.ModelSettings.KahaleInterpolation) != 0);
        }

        MarkovFunctional.ModelSettings withoutFactory =
                new MarkovFunctional.ModelSettings()
                        .withAdjustments(MarkovFunctional.ModelSettings.CustomSmile);
        IllegalArgumentException e = assertThrows(
                IllegalArgumentException.class, withoutFactory::validate);
        assertTrue(e.getMessage().contains("missing CustomSmile"),
                "unexpected message: " + e.getMessage());
    }

    @Test
    public void testMinimumYGridPoints() {
        for (int points : new int[]{0, 1}) {
            MarkovFunctional.ModelSettings settings =
                    new MarkovFunctional.ModelSettings()
                            .withYGridPoints(points);
            IllegalArgumentException e = assertThrows(
                    IllegalArgumentException.class, settings::validate);
            assertTrue(e.getMessage().contains("At least two grid points"),
                    "unexpected message: " + e.getMessage());
        }
        MarkovFunctional.ModelSettings settings =
                new MarkovFunctional.ModelSettings().withYGridPoints(2);
        settings.validate();
    }

    @Test
    public void testNullSwapIndex() {

        Date referenceDate = referenceDate();
        Settings.instance.evaluationDate().equal(referenceDate);
        List<Date> expiries = List.of(
                target().advance(referenceDate, 1, TimeUnit.YEARS));
        List<Period> tenors = List.of(new Period(1, TimeUnit.YEARS));
        List<Double> volatilities = List.of(1.0);

        IllegalArgumentException e1 = assertThrows(
                IllegalArgumentException.class,
                () -> new MarkovFunctional(flatYts(), 0.01,
                        new ArrayList<>(), volatilities, flatSwaptionVts(),
                        expiries, tenors, null));
        assertTrue(e1.getMessage().contains("null swap index"),
                "unexpected message: " + e1.getMessage());

        EuriborSwapIsdaFixA base = new EuriborSwapIsdaFixA(
                new Period(1, TimeUnit.YEARS), new Handle<>(null, false));
        SwapIndex withoutIbor = new SwapIndex(
                "MissingIbor", base.tenor(), base.fixingDays(),
                base.currency(), base.fixingCalendar(), base.fixedLegTenor(),
                base.fixedLegConvention(), base.dayCounter(), null);
        IllegalArgumentException e2 = assertThrows(
                IllegalArgumentException.class,
                () -> new MarkovFunctional(flatYts(), 0.01,
                        new ArrayList<>(), volatilities, flatSwaptionVts(),
                        expiries, tenors, withoutIbor));
        assertTrue(e2.getMessage().contains("null ibor index"),
                "unexpected message: " + e2.getMessage());
    }

    @Test
    public void testNullIborIndex() {

        Date referenceDate = referenceDate();
        Settings.instance.evaluationDate().equal(referenceDate);
        List<Date> expiries = List.of(
                target().advance(referenceDate, 1, TimeUnit.YEARS));
        List<Double> volatilities = List.of(1.0);

        IllegalArgumentException e = assertThrows(
                IllegalArgumentException.class,
                () -> MarkovFunctional.capletModel(flatYts(), 0.01,
                        new ArrayList<>(), volatilities, flatOptionletVts(),
                        expiries, null));
        assertTrue(e.getMessage().contains("null ibor index"),
                "unexpected message: " + e.getMessage());
    }

    @Test
    public void testCalibrationOneInstrumentSet() {

        final double tol0 = 0.0001;
        final double tol1 = 0.0001;

        Date referenceDate = referenceDate();
        Settings.instance.evaluationDate().equal(referenceDate);

        Handle<YieldTermStructure> flatYts_ = flatYts();
        Handle<YieldTermStructure> md0Yts_ = md0Yts();
        Handle<SwaptionVolatilityStructure> flatSwaptionVts_ = flatSwaptionVts();
        Handle<SwaptionVolatilityStructure> md0SwaptionVts_ = md0SwaptionVts();
        Handle<OptionletVolatilityStructure> flatOptionletVts_ = flatOptionletVts();
        Handle<OptionletVolatilityStructure> md0OptionletVts_ = md0OptionletVts();

        SwapIndex swapIndexBase = swapIndex1y();
        IborIndex iborIndex = new Euribor(new Period(6, TimeUnit.MONTHS));

        List<Date> volStepDates = new ArrayList<>();
        List<Double> vols = List.of(1.0);

        List<Double> money = MONEY;

        MarkovFunctional mf1 = new MarkovFunctional(
                flatYts_, 0.01, volStepDates, vols, flatSwaptionVts_,
                expiriesCalBasket1(), tenorsCalBasket1(), swapIndexBase,
                new MarkovFunctional.ModelSettings()
                        .withYGridPoints(64)
                        .withYStdDevs(7.0)
                        .withGaussHermitePoints(32)
                        .withDigitalGap(1e-5)
                        .withMarketRateAccuracy(1e-7)
                        .withLowerRateBound(0.0)
                        .withUpperRateBound(2.0)
                        .withAdjustments(
                                MarkovFunctional.ModelSettings.KahaleSmile
                                        | MarkovFunctional.ModelSettings.SmileExponentialExtrapolation)
                        .withSmileMoneynessCheckpoints(money));

        MarkovFunctional.ModelOutputs outputs1 = mf1.modelOutputs();

        for (int i = 0; i < outputs1.expiries_.size(); i++) {
            checkSmall(outputs1.marketZerorate_.get(i)
                            - outputs1.modelZerorate_.get(i), tol0,
                    "Basket 1 / flat termstructures : Market zero rate ("
                            + outputs1.marketZerorate_.get(i)
                            + ") and model zero rate ("
                            + outputs1.modelZerorate_.get(i)
                            + ") do not agree.");
        }

        for (int i = 0; i < outputs1.expiries_.size(); i++) {
            for (int j = 0; j < outputs1.smileStrikes_.get(i).size(); j++) {
                checkSmall(outputs1.marketCallPremium_.get(i).get(j)
                                - outputs1.modelCallPremium_.get(i).get(j),
                        tol1,
                        "Basket 1 / flat termstructures : Market call premium ("
                                + outputs1.marketCallPremium_.get(i).get(j)
                                + ") does not match model premium ("
                                + outputs1.modelCallPremium_.get(i).get(j) + ")");
                checkSmall(outputs1.marketPutPremium_.get(i).get(j)
                                - outputs1.modelPutPremium_.get(i).get(j),
                        tol1,
                        "Basket 1 / flat termstructures : Market put premium ("
                                + outputs1.marketPutPremium_.get(i).get(j)
                                + ") does not match model premium ("
                                + outputs1.modelPutPremium_.get(i).get(j) + ")");
            }
        }

        MarkovFunctional mf2 = MarkovFunctional.capletModel(
                flatYts_, 0.01, volStepDates, vols, flatOptionletVts_,
                expiriesCalBasket2(), iborIndex,
                new MarkovFunctional.ModelSettings()
                        .withYGridPoints(64)
                        .withYStdDevs(7.0)
                        .withGaussHermitePoints(32)
                        .withDigitalGap(1e-5)
                        .withMarketRateAccuracy(1e-7)
                        .withLowerRateBound(0.0)
                        .withUpperRateBound(2.0)
                        .withAdjustments(MarkovFunctional.ModelSettings.AdjustNone)
                        .withSmileMoneynessCheckpoints(money));

        MarkovFunctional.ModelOutputs outputs2 = mf2.modelOutputs();

        for (int i = 0; i < outputs2.expiries_.size(); i++) {
            checkSmall(outputs2.marketZerorate_.get(i)
                            - outputs2.modelZerorate_.get(i), tol0,
                    "Basket 2 / flat termstructures : Market zero rate ("
                            + outputs2.marketZerorate_.get(i)
                            + ") and model zero rate ("
                            + outputs2.modelZerorate_.get(i)
                            + ") do not agree.");
        }

        for (int i = 0; i < outputs2.expiries_.size(); i++) {
            for (int j = 0; j < outputs2.smileStrikes_.get(i).size(); j++) {
                checkSmall(outputs2.marketCallPremium_.get(i).get(j)
                                - outputs2.modelCallPremium_.get(i).get(j),
                        tol1,
                        "Basket 2 / flat termstructures : Market call premium ("
                                + outputs2.marketCallPremium_.get(i).get(j)
                                + ") does not match model premium ("
                                + outputs2.modelCallPremium_.get(i).get(j) + ")");
                checkSmall(outputs2.marketPutPremium_.get(i).get(j)
                                - outputs2.modelPutPremium_.get(i).get(j),
                        tol1,
                        "Basket 2/ flat termstructures : Market put premium ("
                                + outputs2.marketPutPremium_.get(i).get(j)
                                + ") does not match model premium ("
                                + outputs2.modelPutPremium_.get(i).get(j) + ")");
            }
        }

        MarkovFunctional mf3 = new MarkovFunctional(
                md0Yts_, 0.01, volStepDates, vols, md0SwaptionVts_,
                expiriesCalBasket1(), tenorsCalBasket1(), swapIndexBase,
                new MarkovFunctional.ModelSettings()
                        .withYGridPoints(128)
                        .withYStdDevs(7.0)
                        .withGaussHermitePoints(64)
                        .withDigitalGap(1e-5)
                        .withMarketRateAccuracy(1e-7)
                        .withLowerRateBound(0.0)
                        .withUpperRateBound(2.0)
                        .withSmileMoneynessCheckpoints(money));

        MarkovFunctional.ModelOutputs outputs3 = mf3.modelOutputs();

        for (int i = 0; i < outputs3.expiries_.size(); i++) {
            checkSmall(outputs3.marketZerorate_.get(i)
                            - outputs3.modelZerorate_.get(i), tol0,
                    "Basket 1 / real termstructures: Market zero rate ("
                            + outputs3.marketZerorate_.get(i)
                            + ") and model zero rate ("
                            + outputs3.modelZerorate_.get(i)
                            + ") do not agree.");
        }

        for (int i = 0; i < outputs3.expiries_.size(); i++) {
            for (int j = 0; j < outputs3.smileStrikes_.get(i).size(); j++) {
                checkSmall(outputs3.marketCallPremium_.get(i).get(j)
                                - outputs3.modelCallPremium_.get(i).get(j),
                        tol1,
                        "Basket 1 / real termstructures: Market call premium ("
                                + outputs3.marketCallPremium_.get(i).get(j)
                                + ") does not match model premium ("
                                + outputs3.modelCallPremium_.get(i).get(j) + ")");
                checkSmall(outputs3.marketPutPremium_.get(i).get(j)
                                - outputs3.modelPutPremium_.get(i).get(j),
                        tol1,
                        "Basket 1 /  real termstructures: Market put premium ("
                                + outputs3.marketPutPremium_.get(i).get(j)
                                + ") does not match model premium ("
                                + outputs3.modelPutPremium_.get(i).get(j) + ")");
            }
        }

        MarkovFunctional mf4 = MarkovFunctional.capletModel(
                md0Yts_, 0.01, volStepDates, vols, md0OptionletVts_,
                expiriesCalBasket2(), iborIndex,
                new MarkovFunctional.ModelSettings()
                        .withYGridPoints(64)
                        .withYStdDevs(7.0)
                        .withGaussHermitePoints(32)
                        .withDigitalGap(1e-5)
                        .withMarketRateAccuracy(1e-7)
                        .withLowerRateBound(0.0)
                        .withUpperRateBound(2.0)
                        .withSmileMoneynessCheckpoints(money));

        MarkovFunctional.ModelOutputs outputs4 = mf4.modelOutputs();

        for (int i = 0; i < outputs4.expiries_.size(); i++) {
            checkSmall(outputs4.marketZerorate_.get(i)
                            - outputs4.modelZerorate_.get(i), tol0,
                    "Basket 2 / real termstructures : Market zero rate ("
                            + outputs4.marketZerorate_.get(i)
                            + ") and model zero rate ("
                            + outputs4.modelZerorate_.get(i)
                            + ") do not agree.");
        }

        for (int i = 0; i < outputs4.expiries_.size(); i++) {
            for (int j = 0; j < outputs4.smileStrikes_.get(i).size(); j++) {
                checkSmall(outputs4.marketCallPremium_.get(i).get(j)
                                - outputs4.modelCallPremium_.get(i).get(j),
                        tol1,
                        "Basket 2 / real termstructures : Market call premium ("
                                + outputs4.marketCallPremium_.get(i).get(j)
                                + ") does not match model premium ("
                                + outputs4.modelCallPremium_.get(i).get(j) + ")");
                checkSmall(outputs4.marketPutPremium_.get(i).get(j)
                                - outputs4.modelPutPremium_.get(i).get(j),
                        tol1,
                        "Basket 2/ real termstructures : Market put premium ("
                                + outputs4.marketPutPremium_.get(i).get(j)
                                + ") does not match model premium ("
                                + outputs4.modelPutPremium_.get(i).get(j) + ")");
            }
        }
    }

    @Test
    public void testFlatPayoffExtrapolationUsesLastGridPoint() {

        Date referenceDate = referenceDate();
        Settings.instance.evaluationDate().equal(referenceDate);

        Handle<YieldTermStructure> yts = flatYts();
        Handle<OptionletVolatilityStructure> optionletVol = flatOptionletVts();
        IborIndex iborIndex = new Euribor(new Period(6, TimeUnit.MONTHS));
        final int gridPoints = 16;
        final double yStdDevs = 1.0;

        MarkovFunctional.ModelSettings settings =
                new MarkovFunctional.ModelSettings();
        settings.withYGridPoints(gridPoints)
                .withYStdDevs(yStdDevs)
                .withAdjustments(
                        MarkovFunctional.ModelSettings.ExtrapolatePayoffFlat)
                .withSmileMoneynessCheckpoints(MONEY);

        final Date expiry = target().advance(referenceDate, 18,
                TimeUnit.MONTHS);
        MarkovFunctional model = MarkovFunctional.capletModel(
                yts, 0.01, new ArrayList<>(), List.of(1.0), optionletVol,
                List.of(expiry), iborIndex, settings);
        MarkovFunctional.ModelOutputs outputs = model.modelOutputs();

        final double strike = outputs.smileStrikes_.get(0).get(0);
        final double fixingTime = yts.currentLink().timeFromReference(expiry);
        final Array z = model.yGrid(yStdDevs, gridPoints);
        final Array yg = model.yGrid(yStdDevs, gridPoints, fixingTime, 0.0);
        Array p = new Array(yg.size());

        final Date valueDate = iborIndex.valueDate(expiry);
        final Date endDate = iborIndex.fixingCalendar().advance(valueDate,
                iborIndex.tenor(), iborIndex.businessDayConvention(),
                iborIndex.endOfMonth());
        final double dcf = iborIndex.dayCounter().yearFraction(expiry, endDate);

        for (int i = 0; i < yg.size(); ++i) {
            final double annuity = model.zerobond(endDate, expiry, yg.get(i))
                    * dcf;
            final double forward =
                    (model.zerobond(expiry, expiry, yg.get(i))
                            - model.zerobond(endDate, expiry, yg.get(i)))
                            / (dcf * model.zerobond(endDate, expiry, yg.get(i)));
            p.set(i, annuity * Math.max(forward - strike, 0.0)
                    / model.numeraire(fixingTime, yg.get(i)));
        }

        CubicInterpolation payoff = new CubicInterpolation(
                z.toArray(), p.toArray(),
                CubicInterpolation.DerivativeApprox.Spline, true,
                CubicInterpolation.BoundaryCondition.Lagrange, 0.0,
                CubicInterpolation.BoundaryCondition.Lagrange, 0.0);

        double expectedPrice = 0.0;
        for (int i = 0; i < z.size() - 1; ++i) {
            expectedPrice += Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                    0.0, payoff.cCoefficients().get(i),
                    payoff.bCoefficients().get(i),
                    payoff.aCoefficients().get(i), p.get(i), z.get(i),
                    z.get(i), z.get(i + 1));
        }

        final int lastNode = z.size() - 1;
        final int lastInterval = lastNode - 1;
        final double correctTail =
                Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                        0.0, 0.0, 0.0, 0.0, p.get(p.size() - 1),
                        z.get(z.size() - 1), z.get(z.size() - 1), 100.0);
        final double oldTail =
                Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                        0.0, 0.0, 0.0, 0.0, p.get(lastInterval),
                        z.get(lastInterval), z.get(z.size() - 1), 100.0);
        assertTrue(Math.abs(correctTail - oldTail) > 1e-12);

        expectedPrice += correctTail;
        expectedPrice += Gaussian1dModel.gaussianShiftedPolynomialIntegral(
                0.0, 0.0, 0.0, 0.0, p.get(0), z.get(0), -100.0, z.get(0));
        expectedPrice *= model.numeraire(0.0);

        checkSmall(outputs.modelCallPremium_.get(0).get(0) - expectedPrice,
                1e-12);
    }

    @Test
    public void testTimeZeroNumeraireAfterDateChange() {

        Date referenceDate = referenceDate();
        for (boolean useDiscountCurve : new boolean[]{false, true}) {
            Settings.instance.evaluationDate().equal(referenceDate);
            Handle<YieldTermStructure> curve = flatYts();
            Handle<YieldTermStructure> discountCurve;
            if (useDiscountCurve)
                discountCurve = new Handle<>(new FlatForward(0, target(),
                        0.05, new Actual365Fixed()), true);
            else
                discountCurve = new Handle<>(null, false);
            Date expiry = target().advance(referenceDate, 1, TimeUnit.YEARS);
            MarkovFunctional model = MarkovFunctional.capletModel(
                    curve, 0.01, new ArrayList<>(), List.of(1.0),
                    flatOptionletVts(), List.of(expiry),
                    new Euribor(new Period(6, TimeUnit.MONTHS)),
                    new MarkovFunctional.ModelSettings()
                            .withYGridPoints(8)
                            .withGaussHermitePoints(8)
                            .withAdjustments(
                                    MarkovFunctional.ModelSettings.AdjustNone));
            final Handle<YieldTermStructure> expectedCurve =
                    useDiscountCurve ? discountCurve : curve;
            double initial = model.numeraire(0.0, 0.0, discountCurve);
            checkSmall(initial - expectedCurve.currentLink()
                    .discount(model.numeraireDate(), true), 1.0e-12);
            for (int days : new int[]{1, 2}) {
                Settings.instance.evaluationDate().equal(
                        referenceDate.add(days));
                double actual = model.numeraire(0.0, 0.0, discountCurve);
                double expected = expectedCurve.currentLink()
                        .discount(model.numeraireDate(), true);
                checkSmall(actual - expected, 1.0e-12);
                assertTrue(actual > initial);
            }
        }
    }

    @Test
    public void testModelOutputsAfterRecalculation() {

        Date referenceDate = referenceDate();
        Settings.instance.evaluationDate().equal(referenceDate);
        Date expiry = target().advance(referenceDate, 1, TimeUnit.YEARS);
        MarkovFunctional model = MarkovFunctional.capletModel(
                flatYts(), 0.01, new ArrayList<>(), List.of(1.0),
                flatOptionletVts(), List.of(expiry),
                new Euribor(new Period(6, TimeUnit.MONTHS)),
                new MarkovFunctional.ModelSettings()
                        .withYGridPoints(8)
                        .withGaussHermitePoints(8)
                        .withAdjustments(
                                MarkovFunctional.ModelSettings.AdjustNone));
        final MarkovFunctional.ModelOutputs initial = model.modelOutputs();
        assertEquals(1, initial.expiries_.size());
        assertEquals(1, initial.atm_.size());
        assertEquals(1, initial.annuity_.size());
        final int initialExpiries = initial.expiries_.size();
        final double initialAtm = initial.atm_.get(0);
        final double initialAnnuity = initial.annuity_.get(0);
        for (int iteration = 0; iteration < 2; ++iteration) {
            model.recalculate();
            MarkovFunctional.ModelOutputs outputs = model.modelOutputs();
            assertTrue(!outputs.dirty_);
            assertEquals(initialExpiries, outputs.expiries_.size());
            assertEquals(1, outputs.atm_.size());
            assertEquals(1, outputs.annuity_.size());
            checkSmall(outputs.atm_.get(0) - initialAtm, 1.0e-12);
            checkSmall(outputs.annuity_.get(0) - initialAnnuity, 1.0e-12);
        }
    }

    @Test
    public void testModelOutputsAfterMarketUpdate() {

        Date referenceDate = referenceDate();
        Settings.instance.evaluationDate().equal(referenceDate);
        SimpleQuote rateQuote = new SimpleQuote(0.03);
        Handle<YieldTermStructure> curve = new Handle<>(
                new FlatForward(referenceDate, new Handle<>(rateQuote, true),
                        new Actual365Fixed()), true);
        Date expiry = target().advance(referenceDate, 1, TimeUnit.YEARS);
        IborIndex index = new Euribor(new Period(6, TimeUnit.MONTHS));
        MarkovFunctional model = MarkovFunctional.capletModel(
                curve, 0.01, new ArrayList<>(), List.of(1.0),
                flatOptionletVts(), List.of(expiry), index,
                new MarkovFunctional.ModelSettings()
                        .withYGridPoints(8)
                        .withGaussHermitePoints(8)
                        .withAdjustments(
                                MarkovFunctional.ModelSettings.AdjustNone));
        MarkovFunctional.ModelOutputs initial = model.modelOutputs();
        assertEquals(1, initial.marketZerorate_.size());
        checkSmall(initial.marketZerorate_.get(0) - 0.03, 1.0e-12);

        for (double rate : new double[]{0.04, 0.02}) {
            rateQuote.setValue(rate);
            MarkovFunctional.ModelOutputs outputs = model.modelOutputs();
            assertTrue(!outputs.dirty_);
            assertEquals(1, outputs.expiries_.size());
            assertEquals(1, outputs.marketZerorate_.size());
            assertEquals(1, outputs.atm_.size());
            assertEquals(1, outputs.annuity_.size());
            checkSmall(outputs.marketZerorate_.get(0) - rate, 1.0e-12);
            double accrual = index.dayCounter().yearFraction(expiry,
                    model.numeraireDate());
            double expectedAnnuity = accrual * curve.currentLink()
                    .discount(model.numeraireDate());
            double expectedAtm = (curve.currentLink().discount(expiry)
                    - curve.currentLink().discount(model.numeraireDate()))
                    / expectedAnnuity;
            checkSmall(outputs.annuity_.get(0) - expectedAnnuity, 1.0e-12);
            checkSmall(outputs.atm_.get(0) - expectedAtm, 1.0e-12);

            MarkovFunctional.ModelOutputs cached = model.modelOutputs();
            assertEquals(cached.marketZerorate_, outputs.marketZerorate_);
            assertEquals(cached.atm_, outputs.atm_);
            assertEquals(cached.annuity_, outputs.annuity_);
        }
    }

    @Test
    public void testModelOutputsTrace() {

        Date referenceDate = referenceDate();
        Settings.instance.evaluationDate().equal(referenceDate);
        Date expiry = target().advance(referenceDate, 1, TimeUnit.YEARS);
        MarkovFunctional model = MarkovFunctional.capletModel(
                flatYts(), 0.01, new ArrayList<>(), List.of(1.0),
                flatOptionletVts(), List.of(expiry),
                new Euribor(new Period(6, TimeUnit.MONTHS)),
                new MarkovFunctional.ModelSettings()
                        .withYGridPoints(32)
                        .withGaussHermitePoints(16));
        MarkovFunctional.ModelOutputs outputs = model.modelOutputs();
        assertTrue(!outputs.dirty_);
        assertEquals(1, outputs.expiries_.size());
        assertTrue(TimeUtils.equals(outputs.expiries_.get(0), expiry));
        assertEquals(1, outputs.atm_.size());
        assertEquals(1, outputs.annuity_.size());
        assertEquals(1, outputs.marketZerorate_.size());
        checkSmall(outputs.marketZerorate_.get(0) - 0.03, 1.0e-12);
        assertTrue(outputs.annuity_.get(0) > 0.0);

        String trace = outputs.toString();
        assertTrue(trace.contains("Markov functional model trace output"));
        assertTrue(trace.contains("Model settings"));
        assertTrue(trace.contains("Yield termstructure fit:"));
        assertTrue(trace.contains("Volatility smile fit:"));
        assertTrue(trace.contains("marketCallRaw"));
        assertTrue(trace.contains("marketVega"));
    }

    @Test
    public void testSabrSmileCalibration() {

        Date referenceDate = referenceDate();
        Settings.instance.evaluationDate().equal(referenceDate);
        Date expiry = target().advance(referenceDate, 1, TimeUnit.YEARS);
        MarkovFunctional model = MarkovFunctional.capletModel(
                flatYts(), 0.01, new ArrayList<>(), List.of(1.0),
                flatOptionletVts(), List.of(expiry),
                new Euribor(new Period(6, TimeUnit.MONTHS)),
                new MarkovFunctional.ModelSettings()
                        .withYGridPoints(64)
                        .withGaussHermitePoints(32)
                        .withAdjustments(
                                MarkovFunctional.ModelSettings.SabrSmile
                                        | MarkovFunctional.ModelSettings.SmileExponentialExtrapolation)
                        .withSmileMoneynessCheckpoints(MONEY));
        MarkovFunctional.ModelOutputs outputs = model.modelOutputs();
        assertEquals(1, outputs.expiries_.size());
        assertTrue(!outputs.smileStrikes_.get(0).isEmpty());
        checkSmall(outputs.modelZerorate_.get(0)
                - outputs.marketZerorate_.get(0), 1.0e-4);
        for (int strike = 0; strike < outputs.smileStrikes_.get(0).size();
             ++strike) {
            assertTrue(Double.isFinite(outputs.modelCallPremium_.get(0).get(strike)));
            assertTrue(Double.isFinite(outputs.modelPutPremium_.get(0).get(strike)));
            checkSmall(outputs.modelCallPremium_.get(0).get(strike)
                            - outputs.marketCallPremium_.get(0).get(strike),
                    1.0e-4);
            checkSmall(outputs.modelPutPremium_.get(0).get(strike)
                            - outputs.marketPutPremium_.get(0).get(strike),
                    1.0e-4);
        }
        assertEquals(1, model.arbitrageIndices().size());
    }

    @Test
    public void testShiftedSmileUpperRateBound() {

        Date referenceDate = referenceDate();
        Settings.instance.evaluationDate().equal(referenceDate);
        Date expiry = target().advance(referenceDate, 1, TimeUnit.YEARS);
        Handle<YieldTermStructure> curve = new Handle<>(
                new FlatForward(referenceDate, 0.03, new Actual365Fixed()), true);
        SwapIndex index = new EuriborSwapIsdaFixA(
                new Period(1, TimeUnit.YEARS), new Handle<>(null, false));
        double volatility = 0.5;
        for (double shift : new double[]{0.0, 0.05}) {
            for (double upperBound : new double[]{0.10, 2.0}) {
                Handle<SwaptionVolatilityStructure> surface = new Handle<>(
                        new ConstantSwaptionVolatility(referenceDate, target(),
                                BusinessDayConvention.FOLLOWING, volatility,
                                new Actual365Fixed(), ShiftedLognormal, shift),
                        true);
                assertEquals(shift, surface.currentLink()
                                .smileSection(expiry,
                                        new Period(1, TimeUnit.YEARS), true)
                                .shift(),
                        0.0);
                MarkovFunctional model = new MarkovFunctional(
                        curve, 0.01, new ArrayList<>(), List.of(1.0), surface,
                        List.of(expiry),
                        List.of(new Period(1, TimeUnit.YEARS)), index,
                        new MarkovFunctional.ModelSettings()
                                .withYGridPoints(64)
                                .withYStdDevs(7.0)
                                .withGaussHermitePoints(32)
                                .withUpperRateBound(upperBound)
                                .withDigitalGap(1.0e-7)
                                .withMarketRateAccuracy(1.0e-10)
                                .withAdjustments(
                                        MarkovFunctional.ModelSettings.AdjustNone));
                Date terminal = model.numeraireDate();
                double accrual = index.dayCounter().yearFraction(expiry,
                        terminal);
                double forward = (curve.currentLink().discount(expiry)
                        / curve.currentLink().discount(terminal) - 1.0)
                        / accrual;
                double stdDev = volatility * Math.sqrt(curve.currentLink()
                        .timeFromReference(expiry));
                for (double state : new double[]{0.0, 1.09375, 3.0625}) {
                    double uncappedRate = (forward + shift)
                            * Math.exp(-0.5 * stdDev * stdDev
                            + stdDev * state) - shift;
                    double expectedRate = Math.min(uncappedRate, upperBound);
                    double modelRate =
                            (1.0 / model.zerobond(terminal, expiry, state) - 1.0)
                                    / accrual;
                    assertTrue(Double.isFinite(modelRate));
                    checkSmall(modelRate - expectedRate, 1.0e-8);
                }

                MarkovFunctional.ModelOutputs outputs = model.modelOutputs();
                assertEquals(1, outputs.expiries_.size());
                List<Double> strikes = outputs.smileStrikes_.get(0);
                assertTrue(!strikes.isEmpty());
                int atmIndex = 0;
                for (int strike = 1; strike < strikes.size(); ++strike) {
                    if (Math.abs(strikes.get(strike) - forward)
                            < Math.abs(strikes.get(atmIndex) - forward))
                        atmIndex = strike;
                }
                checkSmall(strikes.get(atmIndex) - forward, 1.0e-12);
                double annuity = accrual
                        * curve.currentLink().discount(terminal);
                double uncappedCall = blackFormula(Call, strikes.get(atmIndex),
                        forward, stdDev, annuity, shift);
                double callAboveUpperBound = blackFormula(Call, upperBound,
                        forward, stdDev, annuity, shift);
                double expectedCappedCall = uncappedCall - callAboveUpperBound;
                double modelCall = outputs.modelCallPremium_.get(0).get(atmIndex);
                assertTrue(Double.isFinite(modelCall));
                checkSmall(modelCall - expectedCappedCall, 1.0e-5);
            }
        }
    }

    @Test
    public void testPayoffExtrapolation() {

        Date referenceDate = referenceDate();
        Settings.instance.evaluationDate().equal(referenceDate);
        Date expiry = target().advance(referenceDate, 1, TimeUnit.YEARS);
        for (boolean caplet : new boolean[]{false, true}) {
            for (int extrapolation : new int[]{
                    MarkovFunctional.ModelSettings.ExtrapolatePayoffFlat,
                    MarkovFunctional.ModelSettings.NoPayoffExtrapolation}) {
                final int adjustments =
                        MarkovFunctional.ModelSettings.KahaleSmile
                                | MarkovFunctional.ModelSettings.SmileExponentialExtrapolation
                                | extrapolation;
                MarkovFunctional.ModelSettings settings =
                        new MarkovFunctional.ModelSettings()
                                .withYGridPoints(64)
                                .withGaussHermitePoints(32)
                                .withAdjustments(adjustments)
                                .withSmileMoneynessCheckpoints(MONEY);
                MarkovFunctional model;
                if (caplet) {
                    model = MarkovFunctional.capletModel(
                            flatYts(), 0.01, new ArrayList<>(), List.of(1.0),
                            flatOptionletVts(), List.of(expiry),
                            new Euribor(new Period(6, TimeUnit.MONTHS)),
                            settings);
                } else {
                    model = new MarkovFunctional(
                            flatYts(), 0.01, new ArrayList<>(), List.of(1.0),
                            flatSwaptionVts(), List.of(expiry),
                            List.of(new Period(1, TimeUnit.YEARS)),
                            new EuriborSwapIsdaFixA(
                                    new Period(1, TimeUnit.YEARS),
                                    new Handle<>(null, false)),
                            settings);
                }
                MarkovFunctional.ModelOutputs outputs = model.modelOutputs();
                assertEquals(1, outputs.expiries_.size());
                assertTrue(!outputs.smileStrikes_.get(0).isEmpty());
                checkSmall(outputs.modelZerorate_.get(0)
                        - outputs.marketZerorate_.get(0), 1.0e-4);
                for (int strike = 0;
                     strike < outputs.smileStrikes_.get(0).size(); ++strike) {
                    assertTrue(Double.isFinite(
                            outputs.modelCallPremium_.get(0).get(strike)));
                    assertTrue(Double.isFinite(
                            outputs.modelPutPremium_.get(0).get(strike)));
                    checkSmall(outputs.modelCallPremium_.get(0).get(strike)
                                    - outputs.marketCallPremium_.get(0).get(strike),
                            1.0e-4);
                    checkSmall(outputs.modelPutPremium_.get(0).get(strike)
                                    - outputs.marketPutPremium_.get(0).get(strike),
                            1.0e-4);
                }
            }
        }
    }

    @Test
    public void testVanillaEngines() {

        final double tol1 = 0.0001;

        Date referenceDate = referenceDate();
        Settings.instance.evaluationDate().equal(referenceDate);

        Handle<YieldTermStructure> flatYts_ = flatYts();
        Handle<YieldTermStructure> md0Yts_ = md0Yts();
        Handle<SwaptionVolatilityStructure> flatSwaptionVts_ = flatSwaptionVts();
        Handle<SwaptionVolatilityStructure> md0SwaptionVts_ = md0SwaptionVts();
        Handle<OptionletVolatilityStructure> flatOptionletVts_ = flatOptionletVts();
        Handle<OptionletVolatilityStructure> md0OptionletVts_ = md0OptionletVts();

        SwapIndex swapIndexBase = swapIndex1y();

        List<Date> volStepDates = new ArrayList<>();
        List<Double> vols = List.of(1.0);

        List<Double> money = MONEY;

        IborIndex iborIndex1 = new Euribor(new Period(6, TimeUnit.MONTHS),
                flatYts_);

        MarkovFunctional mf1 = new MarkovFunctional(
                flatYts_, 0.01, volStepDates, vols, flatSwaptionVts_,
                expiriesCalBasket1(), tenorsCalBasket1(), swapIndexBase,
                new MarkovFunctional.ModelSettings()
                        .withYGridPoints(64)
                        .withYStdDevs(7.0)
                        .withGaussHermitePoints(32)
                        .withDigitalGap(1e-5)
                        .withMarketRateAccuracy(1e-7)
                        .withLowerRateBound(0.0)
                        .withUpperRateBound(2.0)
                        .withSmileMoneynessCheckpoints(money));

        MarkovFunctional.ModelOutputs outputs1 = mf1.modelOutputs();

        Gaussian1dSwaptionEngine mfSwaptionEngine1 =
                new Gaussian1dSwaptionEngine(mf1, 64, 7.0);
        BlackSwaptionEngine blackSwaptionEngine1 =
                BlackSwaptionEngine.withVolatility(flatYts_, flatSwaptionVts_);

        for (int i = 0; i < outputs1.expiries_.size(); i++) {
            for (int j = 0; j < outputs1.smileStrikes_.get(0).size(); j++) {
                Date effectiveDate = target().advance(
                        outputs1.expiries_.get(i), 2, TimeUnit.DAYS);
                VanillaSwap underlyingCall =
                        new MakeVanillaSwap(outputs1.tenors_.get(i), iborIndex1)
                                .withFixedRate(
                                        outputs1.smileStrikes_.get(i).get(j))
                                .withEffectiveDate(effectiveDate)
                                .receiveFixed(false)
                                .makeSwap();
                VanillaSwap underlyingPut =
                        new MakeVanillaSwap(outputs1.tenors_.get(i), iborIndex1)
                                .withFixedRate(
                                        outputs1.smileStrikes_.get(i).get(j))
                                .withEffectiveDate(effectiveDate)
                                .receiveFixed(true)
                                .makeSwap();
                Exercise exercise = new EuropeanExercise(
                        outputs1.expiries_.get(i));
                Swaption swaptionC = new Swaption(underlyingCall, exercise);
                Swaption swaptionP = new Swaption(underlyingPut, exercise);
                swaptionC.setPricingEngine(blackSwaptionEngine1);
                swaptionP.setPricingEngine(blackSwaptionEngine1);
                double blackPriceCall = swaptionC.NPV();
                double blackPricePut = swaptionP.NPV();
                swaptionC.setPricingEngine(mfSwaptionEngine1);
                swaptionP.setPricingEngine(mfSwaptionEngine1);
                double mfPriceCall = swaptionC.NPV();
                double mfPricePut = swaptionP.NPV();
                checkSmall(blackPriceCall - mfPriceCall, tol1,
                        "Basket 1 / flat termstructures: Call premium market ("
                                + blackPriceCall + ") does not match model premium ("
                                + mfPriceCall + ")");
                checkSmall(blackPricePut - mfPricePut, tol1,
                        "Basket 1 / flat termstructures: Put premium market ("
                                + blackPricePut + ") does not match model premium ("
                                + mfPricePut + ")");
            }
        }

        IborIndex iborIndex2 = new Euribor(new Period(6, TimeUnit.MONTHS),
                flatYts_);

        MarkovFunctional mf2 = MarkovFunctional.capletModel(
                flatYts_, 0.01, volStepDates, vols, flatOptionletVts_,
                expiriesCalBasket2(), iborIndex2,
                new MarkovFunctional.ModelSettings()
                        .withYGridPoints(64)
                        .withYStdDevs(7.0)
                        .withGaussHermitePoints(16)
                        .withDigitalGap(1e-5)
                        .withMarketRateAccuracy(1e-7)
                        .withLowerRateBound(0.0)
                        .withUpperRateBound(2.0)
                        .withSmileMoneynessCheckpoints(money));

        mf2.modelOutputs();

        BlackCapFloorEngine blackCapFloorEngine2 =
                BlackCapFloorEngine.withVolatility(flatYts_,
                        flatOptionletVts_, null);
        Gaussian1dCapFloorEngine mfCapFloorEngine2 =
                new Gaussian1dCapFloorEngine(mf2, 64, 7.0);

        List<CapFloor> c2 = new ArrayList<>();
        double[] capStrikes = {0.01, 0.02, 0.03, 0.04, 0.05, 0.07, 0.10};
        for (double strike : capStrikes)
            c2.add(new MakeCapFloor(CapFloor.Type.Cap,
                    new Period(5, TimeUnit.YEARS), iborIndex2)
                    .withStrike(strike).makeCapFloor());
        for (double strike : capStrikes)
            c2.add(new MakeCapFloor(CapFloor.Type.Floor,
                    new Period(5, TimeUnit.YEARS), iborIndex2)
                    .withStrike(strike).makeCapFloor());

        for (CapFloor i : c2) {
            i.setPricingEngine(blackCapFloorEngine2);
            double blackPrice = i.NPV();
            i.setPricingEngine(mfCapFloorEngine2);
            double mfPrice = i.NPV();
            checkSmall(blackPrice - mfPrice, tol1,
                    "Basket 2 / flat termstructures: Cap/Floor premium market ("
                            + blackPrice + ") does not match model premium ("
                            + mfPrice + ")");
        }

        IborIndex iborIndex3 = new Euribor(new Period(6, TimeUnit.MONTHS),
                md0Yts_);

        MarkovFunctional mf3 = new MarkovFunctional(
                md0Yts_, 0.01, volStepDates, vols, md0SwaptionVts_,
                expiriesCalBasket1(), tenorsCalBasket1(), swapIndexBase,
                new MarkovFunctional.ModelSettings()
                        .withYGridPoints(64)
                        .withYStdDevs(7.0)
                        .withGaussHermitePoints(32)
                        .withDigitalGap(1e-5)
                        .withMarketRateAccuracy(1e-7)
                        .withLowerRateBound(0.0)
                        .withUpperRateBound(2.0)
                        .withSmileMoneynessCheckpoints(money));

        Gaussian1dSwaptionEngine mfSwaptionEngine3 =
                new Gaussian1dSwaptionEngine(mf3, 64, 7.0);
        BlackSwaptionEngine blackSwaptionEngine3 =
                BlackSwaptionEngine.withVolatility(md0Yts_, md0SwaptionVts_);

        MarkovFunctional.ModelOutputs outputs3 = mf3.modelOutputs();

        for (int i = 0; i < outputs3.expiries_.size(); i++) {
            for (int j = 0; j < outputs3.smileStrikes_.get(0).size(); j++) {
                Date effectiveDate = target().advance(
                        outputs3.expiries_.get(i), 2, TimeUnit.DAYS);
                VanillaSwap underlyingCall =
                        new MakeVanillaSwap(outputs3.tenors_.get(i), iborIndex3)
                                .withFixedRate(
                                        outputs3.smileStrikes_.get(i).get(j))
                                .withEffectiveDate(effectiveDate)
                                .receiveFixed(false)
                                .makeSwap();
                VanillaSwap underlyingPut =
                        new MakeVanillaSwap(outputs3.tenors_.get(i), iborIndex3)
                                .withFixedRate(
                                        outputs3.smileStrikes_.get(i).get(j))
                                .withEffectiveDate(effectiveDate)
                                .receiveFixed(true)
                                .makeSwap();
                Exercise exercise = new EuropeanExercise(
                        outputs3.expiries_.get(i));
                Swaption swaptionC = new Swaption(underlyingCall, exercise);
                Swaption swaptionP = new Swaption(underlyingPut, exercise);
                swaptionC.setPricingEngine(blackSwaptionEngine3);
                swaptionP.setPricingEngine(blackSwaptionEngine3);
                double blackPriceCall = swaptionC.NPV();
                double blackPricePut = swaptionP.NPV();
                swaptionC.setPricingEngine(mfSwaptionEngine3);
                swaptionP.setPricingEngine(mfSwaptionEngine3);
                double mfPriceCall = swaptionC.NPV();
                double mfPricePut = swaptionP.NPV();
                double smileCorrectionCall =
                        outputs3.marketCallPremium_.get(i).get(j)
                                - outputs3.marketRawCallPremium_.get(i).get(j);
                double smileCorrectionPut =
                        outputs3.marketPutPremium_.get(i).get(j)
                                - outputs3.marketRawPutPremium_.get(i).get(j);
                checkSmall(blackPriceCall - mfPriceCall
                                + smileCorrectionCall, tol1,
                        "Basket 1 / real termstructures: Call premium market ("
                                + blackPriceCall + ") does not match model premium ("
                                + mfPriceCall + ")");
                checkSmall(blackPricePut - mfPricePut
                                + smileCorrectionPut, tol1,
                        "Basket 1 / real termstructures: Put premium market ("
                                + blackPricePut + ") does not match model premium ("
                                + mfPricePut + ")");
            }
        }

        IborIndex iborIndex4 = new Euribor(new Period(6, TimeUnit.MONTHS),
                md0Yts_);

        MarkovFunctional mf4 = MarkovFunctional.capletModel(
                md0Yts_, 0.01, volStepDates, vols, md0OptionletVts_,
                expiriesCalBasket2(), iborIndex4,
                new MarkovFunctional.ModelSettings()
                        .withYGridPoints(64)
                        .withYStdDevs(7.0)
                        .withGaussHermitePoints(32)
                        .withDigitalGap(1e-5)
                        .withMarketRateAccuracy(1e-7)
                        .withLowerRateBound(0.0)
                        .withUpperRateBound(2.0)
                        .withSmileMoneynessCheckpoints(money));

        mf4.modelOutputs();

        BlackCapFloorEngine blackCapFloorEngine4 =
                BlackCapFloorEngine.withVolatility(md0Yts_,
                        md0OptionletVts_, null);
        Gaussian1dCapFloorEngine mfCapFloorEngine4 =
                new Gaussian1dCapFloorEngine(mf4, 64, 7.0);

        List<CapFloor> c4 = new ArrayList<>();
        double[] capStrikes4 = {0.01, 0.02, 0.03, 0.04, 0.05, 0.06};
        for (double strike : capStrikes4)
            c4.add(new MakeCapFloor(CapFloor.Type.Cap,
                    new Period(5, TimeUnit.YEARS), iborIndex4)
                    .withStrike(strike).makeCapFloor());
        for (double strike : capStrikes4)
            c4.add(new MakeCapFloor(CapFloor.Type.Floor,
                    new Period(5, TimeUnit.YEARS), iborIndex4)
                    .withStrike(strike).makeCapFloor());

        for (CapFloor i : c4) {
            i.setPricingEngine(blackCapFloorEngine4);
            double blackPrice = i.NPV();
            i.setPricingEngine(mfCapFloorEngine4);
            double mfPrice = i.NPV();
            checkSmall(blackPrice - mfPrice, tol1,
                    "Basket 2 / real termstructures: Cap/Floor premium market ("
                            + blackPrice + ") does not match model premium ("
                            + mfPrice + ")");
        }
    }

    @Test
    public void testCalibrationTwoInstrumentSets() {

        final double tol1 = 0.1;

        Date referenceDate = referenceDate();
        Settings.instance.evaluationDate().equal(referenceDate);

        Handle<YieldTermStructure> flatYts_ = flatYts();
        Handle<YieldTermStructure> md0Yts_ = md0Yts();
        Handle<SwaptionVolatilityStructure> flatSwaptionVts_ = flatSwaptionVts();
        Handle<SwaptionVolatilityStructure> md0SwaptionVts_ = md0SwaptionVts();
        Handle<OptionletVolatilityStructure> flatOptionletVts_ = flatOptionletVts();
        Handle<OptionletVolatilityStructure> md0OptionletVts_ = md0OptionletVts();

        SwapIndex swapIndexBase = swapIndex1y();

        List<Date> volStepDates = List.of(
                target().advance(referenceDate, 1, TimeUnit.YEARS),
                target().advance(referenceDate, 2, TimeUnit.YEARS),
                target().advance(referenceDate, 3, TimeUnit.YEARS),
                target().advance(referenceDate, 4, TimeUnit.YEARS));
        List<Double> vols = List.of(1.0, 1.0, 1.0, 1.0, 1.0);
        List<Double> money = MONEY;

        LevenbergMarquardt om = new LevenbergMarquardt(1e-8, 1e-8, 1e-8);
        EndCriteria ec = new EndCriteria(1000, 500, 1e-2, 1e-2, 1e-2);

        IborIndex iborIndex1 = new Euribor(new Period(6, TimeUnit.MONTHS),
                flatYts_);

        List<CalibrationHelper> calibrationHelper1 = new ArrayList<>();
        double[] calibrationHelperVols1 = {0.20, 0.20, 0.20, 0.20};

        calibrationHelper1.add(new SwaptionHelper(
                new Period(1, TimeUnit.YEARS), new Period(4, TimeUnit.YEARS),
                q(calibrationHelperVols1[0]), iborIndex1,
                new Period(1, TimeUnit.YEARS),
                new Thirty360(Thirty360.Convention.BondBasis),
                new Actual360(), flatYts_));
        calibrationHelper1.add(new SwaptionHelper(
                new Period(2, TimeUnit.YEARS), new Period(3, TimeUnit.YEARS),
                q(calibrationHelperVols1[1]), iborIndex1,
                new Period(1, TimeUnit.YEARS),
                new Thirty360(Thirty360.Convention.BondBasis),
                new Actual360(), flatYts_));
        calibrationHelper1.add(new SwaptionHelper(
                new Period(3, TimeUnit.YEARS), new Period(2, TimeUnit.YEARS),
                q(calibrationHelperVols1[2]), iborIndex1,
                new Period(1, TimeUnit.YEARS),
                new Thirty360(Thirty360.Convention.BondBasis),
                new Actual360(), flatYts_));
        calibrationHelper1.add(new SwaptionHelper(
                new Period(4, TimeUnit.YEARS), new Period(1, TimeUnit.YEARS),
                q(calibrationHelperVols1[3]), iborIndex1,
                new Period(1, TimeUnit.YEARS),
                new Thirty360(Thirty360.Convention.BondBasis),
                new Actual360(), flatYts_));

        MarkovFunctional mf1 = new MarkovFunctional(
                flatYts_, 0.01, volStepDates, vols, flatSwaptionVts_,
                expiriesCalBasket1(), tenorsCalBasket1(), swapIndexBase,
                new MarkovFunctional.ModelSettings()
                        .withYGridPoints(64)
                        .withYStdDevs(7.0)
                        .withGaussHermitePoints(32)
                        .withDigitalGap(1e-5)
                        .withMarketRateAccuracy(1e-7)
                        .withLowerRateBound(0.0)
                        .withUpperRateBound(2.0)
                        .withSmileMoneynessCheckpoints(money));

        Gaussian1dSwaptionEngine mfSwaptionEngine1 =
                new Gaussian1dSwaptionEngine(mf1, 64, 7.0);
        for (CalibrationHelper helper : calibrationHelper1)
            ((SwaptionHelper) helper).setPricingEngine(mfSwaptionEngine1);

        mf1.calibrate(calibrationHelper1, om, ec);

        List<Swaption> ch1 = new ArrayList<>();
        ch1.add(new MakeSwaption(new EuriborSwapIsdaFixA(
                new Period(4, TimeUnit.YEARS), flatYts_),
                new Period(1, TimeUnit.YEARS)).makeSwaption());
        ch1.add(new MakeSwaption(new EuriborSwapIsdaFixA(
                new Period(3, TimeUnit.YEARS), flatYts_),
                new Period(2, TimeUnit.YEARS)).makeSwaption());
        ch1.add(new MakeSwaption(new EuriborSwapIsdaFixA(
                new Period(2, TimeUnit.YEARS), flatYts_),
                new Period(3, TimeUnit.YEARS)).makeSwaption());
        ch1.add(new MakeSwaption(new EuriborSwapIsdaFixA(
                new Period(1, TimeUnit.YEARS), flatYts_),
                new Period(4, TimeUnit.YEARS)).makeSwaption());

        for (int i = 0; i < ch1.size(); i++) {
            BlackSwaptionEngine blackEngine = new BlackSwaptionEngine(
                    flatYts_, calibrationHelperVols1[i],
                    new Actual365Fixed(), 0.0);
            ch1.get(i).setPricingEngine(blackEngine);
            double blackPrice = ch1.get(i).NPV();
            double blackVega = ch1.get(i).result("vega", Double.class);
            ch1.get(i).setPricingEngine(mfSwaptionEngine1);
            double mfPrice = ch1.get(i).NPV();
            if (Math.abs(blackPrice - mfPrice) / blackVega > tol1)
                System.out.println(
                        "Basket 1 / flat yts, vts: Secondary instrument set "
                                + "calibration failed for instrument #" + i
                                + " black premium is " + blackPrice
                                + " while model premium is " + mfPrice
                                + " (market vega is " + blackVega + ")");
        }

        IborIndex iborIndex2 = new Euribor(new Period(6, TimeUnit.MONTHS),
                md0Yts_);

        MarkovFunctional mf2 = new MarkovFunctional(
                md0Yts_, 0.01, volStepDates, vols, md0SwaptionVts_,
                expiriesCalBasket1(), tenorsCalBasket1(), swapIndexBase,
                new MarkovFunctional.ModelSettings()
                        .withYGridPoints(64)
                        .withYStdDevs(7.0)
                        .withGaussHermitePoints(32)
                        .withDigitalGap(1e-5)
                        .withMarketRateAccuracy(1e-7)
                        .withLowerRateBound(0.0)
                        .withUpperRateBound(2.0)
                        .withSmileMoneynessCheckpoints(money));

        SwaptionVolatilityCube cube =
                (SwaptionVolatilityCube) md0SwaptionVts_.currentLink();
        List<Double> calibrationHelperVols2 = new ArrayList<>();
        calibrationHelperVols2.add(md0SwaptionVts_.currentLink().volatility(
                new Period(1, TimeUnit.YEARS), new Period(4, TimeUnit.YEARS),
                cube.atmStrike(new Period(1, TimeUnit.YEARS),
                        new Period(4, TimeUnit.YEARS))));
        calibrationHelperVols2.add(md0SwaptionVts_.currentLink().volatility(
                new Period(2, TimeUnit.YEARS), new Period(3, TimeUnit.YEARS),
                cube.atmStrike(new Period(2, TimeUnit.YEARS),
                        new Period(3, TimeUnit.YEARS))));
        calibrationHelperVols2.add(md0SwaptionVts_.currentLink().volatility(
                new Period(3, TimeUnit.YEARS), new Period(2, TimeUnit.YEARS),
                cube.atmStrike(new Period(3, TimeUnit.YEARS),
                        new Period(2, TimeUnit.YEARS))));
        calibrationHelperVols2.add(md0SwaptionVts_.currentLink().volatility(
                new Period(4, TimeUnit.YEARS), new Period(1, TimeUnit.YEARS),
                cube.atmStrike(new Period(4, TimeUnit.YEARS),
                        new Period(1, TimeUnit.YEARS))));

        List<CalibrationHelper> calibrationHelper2 = new ArrayList<>();
        calibrationHelper2.add(new SwaptionHelper(
                new Period(1, TimeUnit.YEARS), new Period(4, TimeUnit.YEARS),
                q(calibrationHelperVols2.get(0)), iborIndex2,
                new Period(1, TimeUnit.YEARS),
                new Thirty360(Thirty360.Convention.BondBasis),
                new Actual360(), md0Yts_));
        calibrationHelper2.add(new SwaptionHelper(
                new Period(2, TimeUnit.YEARS), new Period(3, TimeUnit.YEARS),
                q(calibrationHelperVols2.get(1)), iborIndex2,
                new Period(1, TimeUnit.YEARS),
                new Thirty360(Thirty360.Convention.BondBasis),
                new Actual360(), md0Yts_));
        calibrationHelper2.add(new SwaptionHelper(
                new Period(3, TimeUnit.YEARS), new Period(2, TimeUnit.YEARS),
                q(calibrationHelperVols2.get(2)), iborIndex2,
                new Period(1, TimeUnit.YEARS),
                new Thirty360(Thirty360.Convention.BondBasis),
                new Actual360(), md0Yts_));
        calibrationHelper2.add(new SwaptionHelper(
                new Period(4, TimeUnit.YEARS), new Period(1, TimeUnit.YEARS),
                q(calibrationHelperVols2.get(3)), iborIndex2,
                new Period(1, TimeUnit.YEARS),
                new Thirty360(Thirty360.Convention.BondBasis),
                new Actual360(), md0Yts_));

        Gaussian1dSwaptionEngine mfSwaptionEngine2 =
                new Gaussian1dSwaptionEngine(mf2, 64, 7.0);
        for (CalibrationHelper helper : calibrationHelper2)
            ((SwaptionHelper) helper).setPricingEngine(mfSwaptionEngine2);

        mf2.calibrate(calibrationHelper2, om, ec);

        List<Swaption> ch2 = new ArrayList<>();
        ch2.add(new MakeSwaption(new EuriborSwapIsdaFixA(
                new Period(4, TimeUnit.YEARS), md0Yts_),
                new Period(1, TimeUnit.YEARS)).makeSwaption());
        ch2.add(new MakeSwaption(new EuriborSwapIsdaFixA(
                new Period(3, TimeUnit.YEARS), md0Yts_),
                new Period(2, TimeUnit.YEARS)).makeSwaption());
        ch2.add(new MakeSwaption(new EuriborSwapIsdaFixA(
                new Period(2, TimeUnit.YEARS), md0Yts_),
                new Period(3, TimeUnit.YEARS)).makeSwaption());
        ch2.add(new MakeSwaption(new EuriborSwapIsdaFixA(
                new Period(1, TimeUnit.YEARS), md0Yts_),
                new Period(4, TimeUnit.YEARS)).makeSwaption());

        for (int i = 0; i < ch2.size(); i++) {
            BlackSwaptionEngine blackEngine = new BlackSwaptionEngine(
                    md0Yts_, calibrationHelperVols2.get(i),
                    new Actual365Fixed(), 0.0);
            ch2.get(i).setPricingEngine(blackEngine);
            double blackPrice = ch2.get(i).NPV();
            double blackVega = ch2.get(i).result("vega", Double.class);
            ch2.get(i).setPricingEngine(mfSwaptionEngine2);
            double mfPrice = ch2.get(i).NPV();
            if (Math.abs(blackPrice - mfPrice) / blackVega > tol1)
                System.out.println(
                        "Basket 1 / real yts, vts: Secondary instrument set "
                                + "calibration failed for instrument #" + i
                                + " black premium is " + blackPrice
                                + " while model premium is " + mfPrice
                                + " (market vega is " + blackVega + ")");
        }
    }

    @Test
    public void testBermudanSwaption() {

        final double tol0 = 0.0001;

        Date referenceDate = referenceDate();
        Settings.instance.evaluationDate().equal(referenceDate);

        Handle<YieldTermStructure> flatYts_ = flatYts();
        Handle<YieldTermStructure> md0Yts_ = md0Yts();
        Handle<SwaptionVolatilityStructure> flatSwaptionVts_ = flatSwaptionVts();
        Handle<SwaptionVolatilityStructure> md0SwaptionVts_ = md0SwaptionVts();
        Handle<OptionletVolatilityStructure> flatOptionletVts_ = flatOptionletVts();
        Handle<OptionletVolatilityStructure> md0OptionletVts_ = md0OptionletVts();

        SwapIndex swapIndexBase = swapIndex1y();

        List<Date> volStepDates = new ArrayList<>();
        List<Double> vols = List.of(1.0);

        IborIndex iborIndex1 = new Euribor(new Period(6, TimeUnit.MONTHS),
                md0Yts_);

        MarkovFunctional mf1 = new MarkovFunctional(
                md0Yts_, 0.01, volStepDates, vols, md0SwaptionVts_,
                expiriesCalBasket3(), tenorsCalBasket3(), swapIndexBase,
                new MarkovFunctional.ModelSettings()
                        .withYGridPoints(32)
                        .withYStdDevs(7.0)
                        .withGaussHermitePoints(16)
                        .withMarketRateAccuracy(1e-7)
                        .withDigitalGap(1e-5)
                        .withLowerRateBound(0.0)
                        .withUpperRateBound(2.0));

        Gaussian1dSwaptionEngine mfSwaptionEngine1 =
                new Gaussian1dSwaptionEngine(mf1, 64, 7.0);

        VanillaSwap underlyingCall =
                new MakeVanillaSwap(new Period(10, TimeUnit.YEARS), iborIndex1)
                        .withFixedRate(0.03)
                        .withEffectiveDate(target().advance(referenceDate, 2,
                                TimeUnit.DAYS))
                        .receiveFixed(false)
                        .makeSwap();

        List<Date> expiries = expiriesCalBasket3();
        List<Swaption> europeanSwaptions = new ArrayList<>();
        for (Date expiry : expiries) {
            Exercise europeanExercise = new EuropeanExercise(expiry);
            Swaption swaption = new Swaption(underlyingCall, europeanExercise);
            swaption.setPricingEngine(mfSwaptionEngine1);
            europeanSwaptions.add(swaption);
        }

        Exercise bermudanExercise = new BermudanExercise(expiries);
        Swaption bermudanSwaption = new Swaption(underlyingCall,
                bermudanExercise);
        bermudanSwaption.setPricingEngine(mfSwaptionEngine1);

        double[] cachedValues = {0.0030757, 0.0107344, 0.0179862,
                0.0225881, 0.0243215, 0.0229148,
                0.0191415, 0.0139035, 0.0076354};
        double cachedValue = 0.0327776;

        for (int i = 0; i < expiries.size(); i++) {
            double npv = europeanSwaptions.get(i).NPV();
            checkSmall(npv - cachedValues[i], tol0,
                    "European swaption value (" + npv
                            + ") deviates from cached value ("
                            + cachedValues[i] + ")");
        }

        double npv = bermudanSwaption.NPV();
        checkSmall(npv - cachedValue, tol0,
                "Bermudan swaption value (" + npv
                        + ") deviates from cached value (" + cachedValue + ")");
    }
}
