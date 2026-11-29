package jquant.cashflows;

import jquant.indexes.inflation.CPI;
import jquant.indexes.inflation.ZeroInflationIndex;
import jquant.time.Date;
import jquant.time.Period;

/**
 * Cash flow dependent on a zero inflation index ratio.
 *
 * <p>The ratio is taken between fixings observed at the start date and the
 * end date minus the observation lag.  Port of
 * {@code ql/cashflows/zeroinflationcashflow.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/cashflows/zeroinflationcashflow.hpp
 */
public class ZeroInflationCashFlow extends IndexedCashFlow {
    private final ZeroInflationIndex zeroInflationIndex_;
    private final CPI.InterpolationType interpolation_;
    private final Date startDate_, endDate_;
    private final Period observationLag_;

    public ZeroInflationCashFlow(double notional,
                                 ZeroInflationIndex index,
                                 CPI.InterpolationType observationInterpolation,
                                 Date startDate,
                                 Date endDate,
                                 Period observationLag,
                                 Date paymentDate) {
        this(notional, index, observationInterpolation, startDate, endDate,
                observationLag, paymentDate, false);
    }

    public ZeroInflationCashFlow(double notional,
                                 ZeroInflationIndex index,
                                 CPI.InterpolationType observationInterpolation,
                                 Date startDate,
                                 Date endDate,
                                 Period observationLag,
                                 Date paymentDate,
                                 boolean growthOnly) {
        super(notional, index,
                startDate.substract(observationLag),
                endDate.substract(observationLag),
                paymentDate, growthOnly);
        this.zeroInflationIndex_ = index;
        this.interpolation_ = observationInterpolation;
        this.startDate_ = startDate.copy();
        this.endDate_ = endDate.copy();
        this.observationLag_ = observationLag;
    }

    public ZeroInflationIndex zeroInflationIndex() {
        return zeroInflationIndex_;
    }

    public CPI.InterpolationType observationInterpolation() {
        return interpolation_;
    }

    @Override
    public double baseFixing() {
        return CPI.laggedFixing(zeroInflationIndex_, startDate_,
                observationLag_, interpolation_);
    }

    @Override
    public double indexFixing() {
        return CPI.laggedFixing(zeroInflationIndex_, endDate_,
                observationLag_, interpolation_);
    }
}
