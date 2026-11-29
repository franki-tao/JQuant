package jquant.instruments;

import jquant.CashFlow;
import jquant.Handle;
import jquant.Instrument;
import jquant.PricingEngine;
import jquant.Settings;
import jquant.cashflows.CashFlows;
import jquant.cashflows.YoYInflationCoupon;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.pricingengines.GenericEngine;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.inflation.YoYInflationTermStructure;
import jquant.time.Date;
import jquant.time.Period;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Base class for year-on-year inflation cap-like instruments.
 *
 * <p>Note that the standard YoY inflation cap/floor defined here is
 * different from the nominal one, because in the nominal world standard
 * cap/floors do not have the first optionlet (they set in advance).  YoY
 * inflation generally sets in arrears (with a lag of a few months) so the
 * first optionlet is relevant.
 *
 * <p>Port of {@code YoYInflationCapFloor} from
 * {@code ql/instruments/inflationcapfloor.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/inflationcapfloor.hpp
 */
public class YoYInflationCapFloor extends Instrument {

    public enum Type {
        Cap, Floor, Collar;

        @Override
        public String toString() {
            switch (this) {
                case Cap:
                    return "YoYInflationCap";
                case Floor:
                    return "YoYInflationFloor";
                default:
                    return "YoYInflationCollar";
            }
        }
    }

    public static class arguments implements PricingEngine.arguments {
        public Type type = null;
        public YoYInflationIndex index;
        public Period observationLag;
        public List<Date> startDates;
        public List<Date> fixingDates;
        public List<Date> payDates;
        public List<Double> accrualTimes;
        public List<Double> capRates;
        public List<Double> floorRates;
        public List<Double> gearings;
        public List<Double> spreads;
        public List<Double> nominals;

        @Override
        public void validate() {
            QL_REQUIRE(payDates.size() == startDates.size(),
                    "number of start dates (" + startDates.size()
                            + ") different from that of pay dates ("
                            + payDates.size() + ")");
            QL_REQUIRE(accrualTimes.size() == startDates.size(),
                    "number of start dates (" + startDates.size()
                            + ") different from that of accrual times ("
                            + accrualTimes.size() + ")");
            QL_REQUIRE(type == Type.Floor || capRates.size() == startDates.size(),
                    "number of start dates (" + startDates.size()
                            + ") different from that of cap rates ("
                            + capRates.size() + ")");
            QL_REQUIRE(type == Type.Cap || floorRates.size() == startDates.size(),
                    "number of start dates (" + startDates.size()
                            + ") different from that of floor rates ("
                            + floorRates.size() + ")");
            QL_REQUIRE(gearings.size() == startDates.size(),
                    "number of start dates (" + startDates.size()
                            + ") different from that of gearings ("
                            + gearings.size() + ")");
            QL_REQUIRE(spreads.size() == startDates.size(),
                    "number of start dates (" + startDates.size()
                            + ") different from that of spreads ("
                            + spreads.size() + ")");
            QL_REQUIRE(nominals.size() == startDates.size(),
                    "number of start dates (" + startDates.size()
                            + ") different from that of nominals ("
                            + nominals.size() + ")");
        }
    }

    public static class results extends Instrument.results {
    }

    /** Base class for YoY inflation cap/floor engines. */
    public abstract static class engine
            extends GenericEngine<YoYInflationCapFloor.arguments,
                    YoYInflationCapFloor.results> {
        protected engine() {
            super(new YoYInflationCapFloor.arguments(),
                    new YoYInflationCapFloor.results());
            results_.additionalResults = new HashMap<>();
        }
    }

    private final Type type_;
    private final List<CashFlow> yoyLeg_;
    private final List<Double> capRates_;
    private final List<Double> floorRates_;

    public YoYInflationCapFloor(Type type,
                                List<CashFlow> yoyLeg,
                                List<Double> capRates,
                                List<Double> floorRates) {
        type_ = type;
        yoyLeg_ = new ArrayList<>(yoyLeg);
        capRates_ = new ArrayList<>(capRates);
        floorRates_ = new ArrayList<>(floorRates);

        if (type_ == Type.Cap || type_ == Type.Collar) {
            QL_REQUIRE(!capRates_.isEmpty(), "no cap rates given");
            while (capRates_.size() < yoyLeg_.size())
                capRates_.add(capRates_.get(capRates_.size() - 1));
        }
        if (type_ == Type.Floor || type_ == Type.Collar) {
            QL_REQUIRE(!floorRates_.isEmpty(), "no floor rates given");
            while (floorRates_.size() < yoyLeg_.size())
                floorRates_.add(floorRates_.get(floorRates_.size() - 1));
        }
        for (CashFlow i : yoyLeg_)
            registerWith(i);
        registerWith(Settings.instance.evaluationDate());
    }

    public YoYInflationCapFloor(Type type,
                                List<CashFlow> yoyLeg,
                                List<Double> strikes) {
        type_ = type;
        yoyLeg_ = new ArrayList<>(yoyLeg);
        capRates_ = new ArrayList<>();
        floorRates_ = new ArrayList<>();

        QL_REQUIRE(!strikes.isEmpty(), "no strikes given");
        if (type_ == Type.Cap) {
            capRates_.addAll(strikes);
            while (capRates_.size() < yoyLeg_.size())
                capRates_.add(capRates_.get(capRates_.size() - 1));
        } else if (type_ == Type.Floor) {
            floorRates_.addAll(strikes);
            while (floorRates_.size() < yoyLeg_.size())
                floorRates_.add(floorRates_.get(floorRates_.size() - 1));
        } else {
            QL_FAIL("only Cap/Floor types allowed in this constructor");
        }

        for (CashFlow i : yoyLeg_)
            registerWith(i);
        registerWith(Settings.instance.evaluationDate());
    }

    @Override
    public boolean isExpired() {
        for (int i = yoyLeg_.size(); i > 0; --i)
            if (!yoyLeg_.get(i - 1).hasOccurred())
                return false;
        return true;
    }

    public Type type() {
        return type_;
    }

    public List<Double> capRates() {
        return capRates_;
    }

    public List<Double> floorRates() {
        return floorRates_;
    }

    public List<CashFlow> yoyLeg() {
        return yoyLeg_;
    }

    public Date startDate() {
        return CashFlows.startDate(yoyLeg_);
    }

    public Date maturityDate() {
        return CashFlows.maturityDate(yoyLeg_);
    }

    public YoYInflationCoupon lastYoYInflationCoupon() {
        CashFlow lastCF = yoyLeg_.get(yoyLeg_.size() - 1);
        return (lastCF instanceof YoYInflationCoupon c) ? c : null;
    }

    /** Returns the n-th optionlet as a new cap/floor with only one cash flow. */
    public YoYInflationCapFloor optionlet(int n) {
        QL_REQUIRE(n < yoyLeg().size(),
                ordinal(n + 1) + " optionlet does not exist, only "
                        + yoyLeg().size());
        List<CashFlow> cf = new ArrayList<>();
        cf.add(yoyLeg().get(n));

        List<Double> cap = new ArrayList<>();
        List<Double> floor = new ArrayList<>();
        if (type() == Type.Cap || type() == Type.Collar)
            cap.add(capRates().get(n));
        if (type() == Type.Floor || type() == Type.Collar)
            floor.add(floorRates().get(n));

        return new YoYInflationCapFloor(type(), cf, cap, floor);
    }

    public double atmRate(YieldTermStructure discountCurve) {
        boolean includeSettlementDateFlows = false;
        Date settlementDate = discountCurve.referenceDate();
        return CashFlows.atmRate(yoyLeg_, discountCurve,
                includeSettlementDateFlows, settlementDate);
    }

    /** Implied term volatility: not implemented in the official class. */
    public double impliedVolatility(double price,
                                    Handle<YoYInflationTermStructure> yoyCurve,
                                    double guess,
                                    double accuracy,
                                    int maxEvaluations,
                                    double minVol,
                                    double maxVol) {
        QL_FAIL("not implemented yet");
        return 0.0;
    }

    @Override
    public void setupArguments(PricingEngine.arguments args) {
        QL_REQUIRE(args instanceof YoYInflationCapFloor.arguments,
                "wrong argument type");
        YoYInflationCapFloor.arguments arguments =
                (YoYInflationCapFloor.arguments) args;

        int n = yoyLeg_.size();

        arguments.startDates = new ArrayList<>(n);
        arguments.fixingDates = new ArrayList<>(n);
        arguments.payDates = new ArrayList<>(n);
        arguments.accrualTimes = new ArrayList<>(n);
        arguments.nominals = new ArrayList<>(n);
        arguments.gearings = new ArrayList<>(n);
        arguments.capRates = new ArrayList<>(n);
        arguments.floorRates = new ArrayList<>(n);
        arguments.spreads = new ArrayList<>(n);

        arguments.type = type_;

        for (int i = 0; i < n; ++i) {
            CashFlow cashFlow = yoyLeg_.get(i);
            QL_REQUIRE(cashFlow instanceof YoYInflationCoupon,
                    "non-YoYInflationCoupon given");
            YoYInflationCoupon coupon = (YoYInflationCoupon) cashFlow;
            arguments.startDates.add(coupon.accrualStartDate());
            arguments.fixingDates.add(coupon.fixingDate());
            arguments.payDates.add(coupon.date());

            // this is passed explicitly for precision
            arguments.accrualTimes.add(coupon.accrualPeriod());

            arguments.nominals.add(coupon.nominal());
            double spread = coupon.spread();
            double gearing = coupon.gearing();
            arguments.gearings.add(gearing);
            arguments.spreads.add(spread);

            if (type_ == Type.Cap || type_ == Type.Collar)
                arguments.capRates.add((capRates_.get(i) - spread) / gearing);
            else
                arguments.capRates.add(Double.NaN);

            if (type_ == Type.Floor || type_ == Type.Collar)
                arguments.floorRates.add((floorRates_.get(i) - spread) / gearing);
            else
                arguments.floorRates.add(Double.NaN);
        }
    }

    private static String ordinal(int n) {
        if (n <= 0)
            return Integer.toString(n);
        int mod100 = n % 100;
        if (mod100 == 11 || mod100 == 12 || mod100 == 13)
            return n + "th";
        switch (n % 10) {
            case 1:
                return n + "st";
            case 2:
                return n + "nd";
            case 3:
                return n + "rd";
            default:
                return n + "th";
        }
    }
}
