package jquant.pricingengines.bond;

import jquant.Compounding;
import jquant.DiscretizedAsset;
import jquant.Exercise;
import jquant.Handle;
import jquant.Quote;
import jquant.cashflows.Dividend;
import jquant.instruments.Callability;
import jquant.instruments.ConvertibleBond;
import jquant.math.Array;
import jquant.processes.GeneralizedBlackScholesProcess;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.TimeGrid;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.MathUtils.close;

/**
 * Discretized convertible bond used by the Tsiveriotis-Fernandes lattice.
 *
 * <p>Port of {@code ql/pricingengines/bond/discretizedconvertible.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/pricingengines/bond/discretizedconvertible.cpp
 */
public class DiscretizedConvertible extends DiscretizedAsset {
    private Array conversionProbability_;
    private Array spreadAdjustedRate_;
    private Array dividendValues_;

    private final ConvertibleBond.arguments arguments_;
    private final GeneralizedBlackScholesProcess process_;
    private final List<Double> stoppingTimes_ = new ArrayList<>();
    private final List<Double> callabilityTimes_ = new ArrayList<>();
    private final List<Double> couponTimes_ = new ArrayList<>();
    private final List<Double> couponAmounts_ = new ArrayList<>();
    private final List<Double> dividendTimes_ = new ArrayList<>();
    private final Handle<Quote> creditSpread_;
    private final List<Dividend> dividends_ = new ArrayList<>();
    private final List<Date> dividendDates_ = new ArrayList<>();

    public DiscretizedConvertible(ConvertibleBond.arguments args,
                                  GeneralizedBlackScholesProcess process,
                                  List<Dividend> dividends,
                                  Handle<Quote> creditSpread) {
        this(args, process, dividends, creditSpread, new TimeGrid());
    }

    public DiscretizedConvertible(ConvertibleBond.arguments args,
                                  GeneralizedBlackScholesProcess process,
                                  List<Dividend> dividends,
                                  Handle<Quote> creditSpread,
                                  TimeGrid grid) {
        arguments_ = args;
        process_ = process;
        creditSpread_ = creditSpread;

        if (dividends != null) {
            for (Dividend dividend : dividends) {
                if (!dividend.hasOccurred(args.settlementDate, Optional.of(false))) {
                    dividends_.add(dividend);
                    dividendDates_.add(dividend.date());
                }
            }
        }

        dividendValues_ = new Array(dividends_.size(), 0.0);

        YieldTermStructure riskFreeRate = process_.riskFreeRate().getValue();
        for (int i = 0; i < dividends_.size(); i++) {
            dividendValues_.set(i,
                    dividends_.get(i).amount() * riskFreeRate.discount(dividendDates_.get(i)));
        }

        DayCounter dayCounter = riskFreeRate.dayCounter();
        Date bondSettlement = arguments_.settlementDate;

        for (Date date : arguments_.exercise.dates())
            stoppingTimes_.add(dayCounter.yearFraction(bondSettlement, date));

        for (Date callabilityDate : arguments_.callabilityDates)
            callabilityTimes_.add(dayCounter.yearFraction(bondSettlement, callabilityDate));

        couponTimes_.clear();
        couponAmounts_.clear();
        for (int i = 0; i < arguments_.cashflows.size() - 1; ++i) {
            if (!arguments_.cashflows.get(i).hasOccurred(bondSettlement, Optional.of(false))) {
                couponTimes_.add(dayCounter.yearFraction(bondSettlement,
                        arguments_.cashflows.get(i).date()));
                couponAmounts_.add(arguments_.cashflows.get(i).amount());
            }
        }

        for (Date dividendDate : dividendDates_)
            dividendTimes_.add(dayCounter.yearFraction(bondSettlement, dividendDate));

        if (!grid.empty()) {
            // adjust times to grid
            for (int i = 0; i < stoppingTimes_.size(); i++)
                stoppingTimes_.set(i, grid.closestTime(stoppingTimes_.get(i)));
            for (int i = 0; i < couponTimes_.size(); i++)
                couponTimes_.set(i, grid.closestTime(couponTimes_.get(i)));
            for (int i = 0; i < callabilityTimes_.size(); i++)
                callabilityTimes_.set(i, grid.closestTime(callabilityTimes_.get(i)));
            for (int i = 0; i < dividendTimes_.size(); i++)
                dividendTimes_.set(i, grid.closestTime(dividendTimes_.get(i)));
        }
    }

    public Array conversionProbability() {
        return conversionProbability_;
    }

    public Array spreadAdjustedRate() {
        return spreadAdjustedRate_;
    }

    public Array dividendValues() {
        return dividendValues_;
    }

    @Override
    public List<Double> mandatoryTimes() {
        List<Double> result = new ArrayList<>();
        result.addAll(stoppingTimes_);
        result.addAll(callabilityTimes_);
        result.addAll(couponTimes_);
        return result;
    }

    @Override
    public void reset(int size) {
        // Set to bond redemption values
        values_ = new Array(size, arguments_.redemption);

        // coupon amounts should be added when adjusting
        // values_ = Array(size, arguments_.cashFlows.back()->amount());

        conversionProbability_ = new Array(size, 0.0);
        spreadAdjustedRate_ = new Array(size, 0.0);

        DayCounter rfdc = process_.riskFreeRate().getValue().dayCounter();

        // this takes care of convertibility and conversion probabilities
        adjustValues();

        double creditSpread = creditSpread_.getValue().value();

        Date exercise = arguments_.exercise.lastDate();

        double riskFreeRate = process_.riskFreeRate().getValue()
                .zeroRate(exercise, rfdc, Compounding.Continuous,
                        Frequency.NO_FREQUENCY).rate();

        // Calculate blended discount rate to be used on roll back.
        for (int j = 0; j < values_.size(); j++) {
            spreadAdjustedRate_.set(j,
                    conversionProbability_.get(j) * riskFreeRate
                            + (1 - conversionProbability_.get(j))
                            * (riskFreeRate + creditSpread));
        }
    }

    @Override
    protected void preAdjustValuesImpl() {
        // Official has no pre-adjustment for a convertible bond.
    }

    @Override
    protected void postAdjustValuesImpl() {
        boolean convertible = false;
        switch (arguments_.exercise.type()) {
            case American:
                if ((time() <= stoppingTimes_.get(1) || isOnTime(stoppingTimes_.get(1)))
                        && (time() >= stoppingTimes_.get(0) || isOnTime(stoppingTimes_.get(0))))
                    convertible = true;
                break;
            case European:
                if (isOnTime(stoppingTimes_.get(0)))
                    convertible = true;
                break;
            case Bermudan:
                for (double stoppingTime : stoppingTimes_) {
                    if (isOnTime(stoppingTime))
                        convertible = true;
                }
                break;
            default:
                QL_FAIL("invalid option type");
        }

        for (int i = 0; i < callabilityTimes_.size(); i++) {
            if (isOnTime(callabilityTimes_.get(i)))
                applyCallability(i, convertible);
        }

        for (int i = 0; i < couponTimes_.size(); i++) {
            if (isOnTime(couponTimes_.get(i)))
                addCoupon(i);
        }

        if (convertible)
            applyConvertibility();
    }

    private void applyConvertibility() {
        Array grid = adjustedGrid();
        for (int j = 0; j < values_.size(); j++) {
            double payoff = arguments_.conversionRatio * grid.get(j);
            if (values_.get(j) <= payoff) {
                values_.set(j, payoff);
                conversionProbability_.set(j, 1.0);
            }
        }
    }

    private void applyCallability(int i, boolean convertible) {
        Array grid = adjustedGrid();
        switch (arguments_.callabilityTypes.get(i)) {
            case Call:
                if (!Double.isNaN(arguments_.callabilityTriggers.get(i))) {
                    double conversionValue =
                            arguments_.redemption / arguments_.conversionRatio;
                    double trigger =
                            conversionValue * arguments_.callabilityTriggers.get(i);
                    for (int j = 0; j < values_.size(); j++) {
                        // the callability is conditioned by the trigger...
                        if (grid.get(j) >= trigger) {
                            // ...and might trigger conversion
                            values_.set(j, Math.min(Math.max(
                                            arguments_.callabilityPrices.get(i),
                                            arguments_.conversionRatio * grid.get(j)),
                                    values_.get(j)));
                        }
                    }
                } else if (convertible) {
                    for (int j = 0; j < values_.size(); j++) {
                        // exercising the callability might trigger conversion
                        values_.set(j, Math.min(Math.max(
                                        arguments_.callabilityPrices.get(i),
                                        arguments_.conversionRatio * grid.get(j)),
                                values_.get(j)));
                    }
                } else {
                    for (int j = 0; j < values_.size(); j++) {
                        values_.set(j, Math.min(
                                arguments_.callabilityPrices.get(i),
                                values_.get(j)));
                    }
                }
                break;
            case Put:
                for (int j = 0; j < values_.size(); j++) {
                    values_.set(j, Math.max(values_.get(j),
                            arguments_.callabilityPrices.get(i)));
                }
                break;
            default:
                QL_FAIL("unknown callability type");
        }
    }

    private void addCoupon(int i) {
        for (int j = 0; j < values_.size(); j++)
            values_.addEq(j, couponAmounts_.get(i));
    }

    private Array adjustedGrid() {
        double t = time();
        Array grid = method().grid(t);
        // add back all dividend amounts in the future
        for (int i = 0; i < dividends_.size(); i++) {
            double dividendTime = dividendTimes_.get(i);
            if (dividendTime >= t || close(dividendTime, t)) {
                Dividend d = dividends_.get(i);
                double dividendDiscount =
                        process_.riskFreeRate().getValue().discount(dividendTime)
                                / process_.riskFreeRate().getValue().discount(t);
                for (int j = 0; j < grid.size(); j++)
                    grid.set(j, grid.get(j) + d.amount(grid.get(j)) * dividendDiscount);
            }
        }
        return grid;
    }
}
