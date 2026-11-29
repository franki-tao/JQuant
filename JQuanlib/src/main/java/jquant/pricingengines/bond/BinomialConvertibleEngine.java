package jquant.pricingengines.bond;

import jquant.Compounding;
import jquant.Handle;
import jquant.Quote;
import jquant.TimeGrid;
import jquant.cashflows.Dividend;
import jquant.instruments.ConvertibleBond;
import jquant.methods.lattices.AdditiveEQPBinomialTree;
import jquant.methods.lattices.BinomialTree;
import jquant.methods.lattices.CoxRossRubinstein;
import jquant.methods.lattices.JarrowRudd;
import jquant.methods.lattices.Joshi4;
import jquant.methods.lattices.LeisenReimer;
import jquant.methods.lattices.Tian;
import jquant.methods.lattices.Trigeorgis;
import jquant.methods.lattices.TsiveriotisFernandesLattice;
import jquant.processes.EulerDiscretization;
import jquant.processes.GeneralizedBlackScholesProcess;
import jquant.quotes.SimpleQuote;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.volatility.equityfx.BlackConstantVol;
import jquant.termstructures.volatility.equityfx.BlackVolTermStructure;
import jquant.termstructures.yield.FlatForward;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Binomial Tsiveriotis-Fernandes engine for convertible bonds.
 *
 * <p>Port of {@code BinomialConvertibleEngine<T>} from
 * {@code ql/pricingengines/bond/binomialconvertibleengine.hpp}. Java has no
 * class templates, so, following {@link jquant.pricingengines.vanilla.BinomialVanillaEngine},
 * the tree is selected at construction time.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/pricingengines/bond/binomialconvertibleengine.hpp
 */
public class BinomialConvertibleEngine extends ConvertibleBond.engine {
    /** Binomial tree used by the engine. */
    public enum TreeType {
        JARROW_RUDD,
        COX_ROSS_RUBINSTEIN,
        ADDITIVE_EQP,
        TRIGEORGIS,
        TIAN,
        LEISEN_REIMER,
        JOSHI
    }

    private final GeneralizedBlackScholesProcess process_;
    private final int timeSteps_;
    private final List<Dividend> dividends_;
    private final Handle<Quote> creditSpread_;
    private final TreeType treeType_;

    public BinomialConvertibleEngine(GeneralizedBlackScholesProcess process,
                                     int timeSteps,
                                     Handle<Quote> creditSpread,
                                     TreeType treeType) {
        this(process, timeSteps, creditSpread, new ArrayList<>(), treeType);
    }

    public BinomialConvertibleEngine(GeneralizedBlackScholesProcess process,
                                     int timeSteps,
                                     Handle<Quote> creditSpread,
                                     List<Dividend> dividends,
                                     TreeType treeType) {
        QL_REQUIRE(timeSteps > 0,
                "timeSteps must be positive, " + timeSteps + " not allowed");

        process_ = process;
        timeSteps_ = timeSteps;
        dividends_ = dividends == null ? new ArrayList<>() : new ArrayList<>(dividends);
        creditSpread_ = creditSpread;
        treeType_ = treeType;

        registerWith(process_);
        registerWith(creditSpread_.get());
    }

    /** Official inspector {@code creditSpread()}. */
    public Handle<Quote> creditSpread() {
        return creditSpread_;
    }

    /** Official inspector {@code dividends()}. */
    public List<Dividend> dividends() {
        return new ArrayList<>(dividends_);
    }

    @Override
    public void calculate() {
        DayCounter rfdc = process_.riskFreeRate().getValue().dayCounter();
        DayCounter divdc = process_.dividendYield().getValue().dayCounter();
        DayCounter voldc = process_.blackVolatility().getValue().dayCounter();
        Calendar volcal = process_.blackVolatility().getValue().calendar();

        double s0 = process_.x0();
        QL_REQUIRE(s0 > 0.0, "negative or null underlying");
        Date maturityDate = arguments_.exercise.lastDate();
        double v = process_.blackVolatility().getValue()
                .blackVol(maturityDate, s0);
        double riskFreeRate = process_.riskFreeRate().getValue()
                .zeroRate(maturityDate, rfdc, Compounding.Continuous,
                        Frequency.NO_FREQUENCY).rate();
        double q = process_.dividendYield().getValue()
                .zeroRate(maturityDate, divdc, Compounding.Continuous,
                        Frequency.NO_FREQUENCY).rate();
        Date referenceDate = process_.riskFreeRate().getValue().referenceDate();

        // Subtract every dividend that has not yet occurred as of the
        // evaluation date. Note that a dividend falling strictly between the
        // evaluation date and the settlement date is subtracted here but never
        // added back: the tree prices the bond at the settlement date, where
        // the underlying already reflects that dividend as already paid, so
        // dropping it on the spot is the correct thing to do.
        for (Dividend dividend : dividends_) {
            if (!TimeUtils.less(dividend.date(), referenceDate))
                s0 -= dividend.amount()
                        * process_.riskFreeRate().getValue().discount(dividend.date());
        }
        QL_REQUIRE(s0 > 0.0,
                "negative value after subtracting dividends");

        // Roll the spot forward from the evaluation date to the settlement
        // date by dividing out the discount factor between the two. This is
        // correct even in the absence of any dividends: the tree and
        // DiscretizedConvertible anchor all dividend/coupon/callability times
        // at arguments_.settlementDate (see issue #2701), so the spot the
        // tree prices from must be the settlement-date forward price, not the
        // evaluation-date spot.
        s0 /= process_.riskFreeRate().getValue().discount(arguments_.settlementDate);

        // binomial trees with constant coefficient
        Handle<Quote> underlying = new Handle<>(new SimpleQuote(s0), true);
        Handle<YieldTermStructure> flatRiskFree =
                new Handle<>(new FlatForward(referenceDate, riskFreeRate, rfdc), true);
        Handle<YieldTermStructure> flatDividends =
                new Handle<>(new FlatForward(referenceDate, q, divdc), true);
        Handle<BlackVolTermStructure> flatVol =
                new Handle<>(new BlackConstantVol(referenceDate, volcal, v, voldc), true);

        double maturity = rfdc.yearFraction(arguments_.settlementDate, maturityDate);
        double strike = arguments_.redemption / arguments_.conversionRatio;

        GeneralizedBlackScholesProcess bs = new GeneralizedBlackScholesProcess(
                underlying, flatDividends, flatRiskFree, flatVol,
                new EulerDiscretization(), false);
        BinomialTree<?> tree = makeTree(bs, maturity, timeSteps_, strike);

        double creditSpread = creditSpread_.getValue().value();

        TsiveriotisFernandesLattice lattice = new TsiveriotisFernandesLattice(
                tree, riskFreeRate, maturity, timeSteps_, creditSpread, v, q);

        DiscretizedConvertible convertible = new DiscretizedConvertible(
                arguments_, bs, dividends_, creditSpread_,
                new TimeGrid(maturity, timeSteps_));

        convertible.initialize(lattice, maturity);
        convertible.rollback(0.0);
        results_.value = results_.settlementValue = convertible.presentValue();
        QL_REQUIRE(results_.value < Double.MAX_VALUE,
                "floating-point overflow on tree grid");
    }

    private BinomialTree<?> makeTree(GeneralizedBlackScholesProcess bs,
                                     double maturity, int steps, double strike) {
        return switch (treeType_) {
            case JARROW_RUDD -> new JarrowRudd(bs, maturity, steps, strike);
            case COX_ROSS_RUBINSTEIN -> new CoxRossRubinstein(bs, maturity, steps, strike);
            case ADDITIVE_EQP -> new AdditiveEQPBinomialTree(bs, maturity, steps, strike);
            case TRIGEORGIS -> new Trigeorgis(bs, maturity, steps, strike);
            case TIAN -> new Tian(bs, maturity, steps, strike);
            case LEISEN_REIMER -> new LeisenReimer(bs, maturity, steps, strike);
            case JOSHI -> new Joshi4(bs, maturity, steps, strike);
        };
    }
}
