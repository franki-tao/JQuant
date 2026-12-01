package jquant.experimental.termstructures;

import jquant.CashFlow;
import jquant.Handle;
import jquant.cashflows.CashFlows;
import jquant.cashflows.IborLeg;
import jquant.cashflows.OvernightLeg;
import jquant.cashflows.StubIndexSelection;
import jquant.indexes.IborIndex;
import jquant.indexes.OvernightIndex;
import jquant.termstructures.YieldTermStructure;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.Frequency;
import jquant.time.MakeSchedule;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;

import java.util.List;
import java.util.Optional;

import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Free functions used by the cross-currency rate helpers; the official source
 * keeps them in an anonymous namespace.
 */
final class CrossCurrencyRateHelperUtils {
    private CrossCurrencyRateHelperUtils() {
    }

    static final double SAMPLE_FIXED_RATE = 0.01;

    static Schedule legSchedule(Date evaluationDate,
                                Period tenor,
                                Period frequency,
                                int fixingDays,
                                Calendar calendar,
                                BusinessDayConvention convention,
                                boolean endOfMonth) {
        QL_REQUIRE(TimeUtils.geq(tenor, frequency),
                "XCCY instrument tenor should not be smaller than coupon frequency.");

        Date referenceDate = calendar.adjust(evaluationDate);
        Date earliestDate = calendar.advance(
                referenceDate, fixingDays, TimeUnit.DAYS, convention);
        Date maturity = earliestDate.add(tenor);
        return new MakeSchedule()
                .from(earliestDate)
                .to(maturity)
                .withTenor(frequency)
                .withCalendar(calendar)
                .withConvention(convention)
                .endOfMonth(endOfMonth)
                .backwards()
                .toSchedule();
    }

    static Schedule floatingLegSchedule(Date evaluationDate,
                                        Period tenor,
                                        int fixingDays,
                                        Calendar calendar,
                                        BusinessDayConvention convention,
                                        boolean endOfMonth,
                                        IborIndex idx,
                                        Optional<Frequency> paymentFrequency) {
        boolean overnightIndex = idx instanceof OvernightIndex;

        Period freqPeriod;
        if (paymentFrequency == null || paymentFrequency.isEmpty()) {
            QL_REQUIRE(!overnightIndex,
                    "Require payment frequency for overnight indices.");
            freqPeriod = idx.tenor();
        } else {
            freqPeriod = new Period(paymentFrequency.get());
        }

        return legSchedule(evaluationDate, tenor, freqPeriod, fixingDays,
                calendar, convention, endOfMonth);
    }

    static List<CashFlow> buildFloatingLeg(Schedule schedule,
                                           IborIndex idx,
                                           int paymentLag,
                                           Optional<Boolean> useIndexedCoupons,
                                           StubIndexSelection stubIndexSelection) {
        if (idx instanceof OvernightIndex overnightIndex) {
            return new OvernightLeg(schedule, overnightIndex)
                    .withNotionals(1.0)
                    .withPaymentLag(paymentLag)
                    .build();
        }
        return new IborLeg(schedule, idx)
                .withNotionals(1.0)
                .withPaymentLag(paymentLag)
                .withIndexedCoupons(useIndexedCoupons)
                .withStubIndexSelection(stubIndexSelection)
                .leg();
    }

    /** NPV and BPS of a unit-notional leg including its notional exchanges. */
    static double[] npvbpsConstNotionalLeg(List<CashFlow> leg,
                                           Date initialNotionalExchangeDate,
                                           Date finalNotionalExchangeDate,
                                           Handle<YieldTermStructure> discountCurveHandle) {
        final double basisPoint = 1.0e-4;
        Date refDt = discountCurveHandle.currentLink().referenceDate();
        YieldTermStructure discountRef = discountCurveHandle.currentLink();
        boolean includeSettleDtFlows = true;
        CashFlows.NpvBps npvBps = CashFlows.npvbps(
                leg, discountRef, includeSettleDtFlows, refDt, refDt);
        double npv = npvBps.npv();
        double bps = npvBps.bps();
        // Include NPV of the notional exchange at start and maturity.
        npv += (-1.0) * discountRef.discount(initialNotionalExchangeDate);
        npv += discountRef.discount(finalNotionalExchangeDate);
        // JQuant's npvbps already multiplies by the basis point; divide it
        // back out to match the official helper's unit-bps convention.
        bps /= basisPoint;
        return new double[]{npv, bps};
    }

    static StubIndexSelection normalizeStubIndexSelection(
            StubIndexSelection selection) {
        return selection != null ? selection : new StubIndexSelection();
    }
}
