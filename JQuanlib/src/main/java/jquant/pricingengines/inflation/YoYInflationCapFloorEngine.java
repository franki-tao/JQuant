package jquant.pricingengines.inflation;

import jquant.Handle;
import jquant.Option;
import jquant.instruments.YoYInflationCapFloor;
import jquant.indexes.inflation.YoYInflationIndex;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.inflation.YoYInflationTermStructure;
import jquant.termstructures.volatility.inflation.YoYOptionletVolatilitySurface;
import jquant.time.Date;
import jquant.time.Period;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;

import static jquant.time.TimeUnit.DAYS;

/**
 * Base YoY inflation cap/floor engine.  This class doesn't know yet what
 * sort of volatility it is; the inflation index must be linked to a YoY
 * inflation term structure.
 *
 * <p>Port of {@code YoYInflationCapFloorEngine} from
 * {@code ql/pricingengines/inflation/inflationcapfloorengines.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/pricingengines/inflation/inflationcapfloorengines.hpp
 */
public abstract class YoYInflationCapFloorEngine
        extends YoYInflationCapFloor.engine {

    protected YoYInflationIndex index_;
    protected Handle<YoYOptionletVolatilitySurface> volatility_;
    protected Handle<YieldTermStructure> nominalTermStructure_;

    public YoYInflationCapFloorEngine(
            YoYInflationIndex index,
            Handle<YoYOptionletVolatilitySurface> volatility,
            Handle<YieldTermStructure> nominalTermStructure) {
        this.index_ = index;
        this.volatility_ = volatility;
        this.nominalTermStructure_ = nominalTermStructure;
        registerWith(index_);
        registerWith(volatility_.get());
        registerWith(nominalTermStructure_.get());
    }

    public YoYInflationIndex index() {
        return index_;
    }

    public Handle<YoYOptionletVolatilitySurface> volatility() {
        return volatility_;
    }

    public Handle<YieldTermStructure> nominalTermStructure() {
        return nominalTermStructure_;
    }

    public void setVolatility(Handle<YoYOptionletVolatilitySurface> v) {
        if (!volatility_.empty())
            unregisterWith(volatility_.get());
        volatility_ = v;
        registerWith(volatility_.get());
        update();
    }

    /** Descendants only need to implement this. */
    protected abstract double optionletImpl(Option.Type type,
                                            double strike,
                                            double forward,
                                            double stdDev,
                                            double d);

    @Override
    public void calculate() {
        double value = 0.0;
        int optionlets = arguments_.startDates.size();
        List<Double> values = new ArrayList<>(optionlets);
        List<Double> stdDevs = new ArrayList<>(optionlets);
        List<Double> forwards = new ArrayList<>(optionlets);
        for (int i = 0; i < optionlets; ++i) {
            values.add(0.0);
            stdDevs.add(0.0);
            forwards.add(0.0);
        }
        YoYInflationCapFloor.Type type = arguments_.type;

        YoYInflationTermStructure yoyTS =
                index_.yoyInflationTermStructure().currentLink();

        Date settlement = nominalTermStructure_.currentLink().referenceDate();

        for (int i = 0; i < optionlets; ++i) {
            Date paymentDate = arguments_.payDates.get(i);
            if (TimeUtils.greater(paymentDate, settlement)) { // discard expired caplets
                double d = arguments_.nominals.get(i)
                        * arguments_.gearings.get(i)
                        * nominalTermStructure_.currentLink().discount(paymentDate)
                        * arguments_.accrualTimes.get(i);

                // We explicitly have the index and assume that the fixing is
                // natural, i.e. no convexity adjustment.  If that was required
                // then we would also need nominal vols in the pricing engine,
                // i.e. a different engine.  This also means that we do not
                // need the coupon to have a pricing engine to return the
                // swaplet rate and then the adjusted fixing in the instrument.
                forwards.set(i, yoyTS.yoyRate(arguments_.fixingDates.get(i)));
                double forward = forwards.get(i);

                Date fixingDate = arguments_.fixingDates.get(i);
                double sqrtTime = 0.0;
                if (TimeUtils.greater(fixingDate, volatility_.currentLink().baseDate()))
                    sqrtTime = Math.sqrt(volatility_.currentLink()
                            .timeFromBase(fixingDate, new Period(0, DAYS)));

                if (type == YoYInflationCapFloor.Type.Cap
                        || type == YoYInflationCapFloor.Type.Collar) {
                    double strike = arguments_.capRates.get(i);
                    if (sqrtTime > 0.0)
                        stdDevs.set(i, Math.sqrt(volatility_.currentLink()
                                .totalVariance(fixingDate, strike,
                                        new Period(0, DAYS))));

                    // stdDev=0 for already-fixed dates so everything on forward
                    values.set(i, optionletImpl(Option.Type.Call, strike,
                            forward, stdDevs.get(i), d));
                }
                if (type == YoYInflationCapFloor.Type.Floor
                        || type == YoYInflationCapFloor.Type.Collar) {
                    double strike = arguments_.floorRates.get(i);
                    if (sqrtTime > 0.0)
                        stdDevs.set(i, Math.sqrt(volatility_.currentLink()
                                .totalVariance(fixingDate, strike,
                                        new Period(0, DAYS))));
                    double floorlet = optionletImpl(Option.Type.Put, strike,
                            forward, stdDevs.get(i), d);
                    if (type == YoYInflationCapFloor.Type.Floor)
                        values.set(i, floorlet);
                    else
                        // a collar is long a cap and short a floor
                        values.set(i, values.get(i) - floorlet);
                }
                value += values.get(i);
            }
        }
        results_.value = value;

        results_.additionalResults.put("optionletsPrice", values);
        results_.additionalResults.put("optionletsAtmForward", forwards);
        if (type != YoYInflationCapFloor.Type.Collar)
            results_.additionalResults.put("optionletsStdDev", stdDevs);
    }
}
