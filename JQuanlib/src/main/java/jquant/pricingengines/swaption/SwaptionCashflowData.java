package jquant.pricingengines.swaption;

import jquant.CashFlow;
import jquant.cashflows.FixedRateCoupon;
import jquant.cashflows.FloatingRateCoupon;
import jquant.instruments.FixedVsFloatingSwap;
import jquant.time.Date;

import java.util.ArrayList;
import java.util.List;

/**
 * Coupon-date and amount arrays that QuantLib's
 * {@code DiscountingSwapEngine::arguments} carries but the Java
 * {@link jquant.pricingengines.DiscountingSwapEngine.arguments} does not.
 *
 * <p>The Gaussian1d and Jamshidian swaption engines derive these arrays from
 * the underlying swap legs, following the official
 * {@code NonstandardSwap::setupArguments} / {@code FixedVsFloatingSwap}
 * argument filling. This keeps {@link jquant.instruments.Swaption} unchanged.
 */
final class SwaptionCashflowData {

    final List<Date> fixedResetDates = new ArrayList<>();
    final List<Date> fixedPayDates = new ArrayList<>();
    final List<Double> fixedCoupons = new ArrayList<>();

    final List<Date> floatingResetDates = new ArrayList<>();
    final List<Date> floatingPayDates = new ArrayList<>();
    final List<Date> floatingFixingDates = new ArrayList<>();
    final List<Double> floatingAccrualTimes = new ArrayList<>();
    final List<Double> floatingSpreads = new ArrayList<>();
    final List<Double> floatingGearings = new ArrayList<>();
    final List<Double> floatingCoupons = new ArrayList<>();

    private SwaptionCashflowData() {
    }

    static SwaptionCashflowData from(final FixedVsFloatingSwap swap) {
        SwaptionCashflowData data = new SwaptionCashflowData();

        for (CashFlow cashflow : swap.fixedLeg()) {
            if (cashflow instanceof FixedRateCoupon coupon) {
                data.fixedResetDates.add(coupon.accrualStartDate());
                data.fixedPayDates.add(coupon.date());
                data.fixedCoupons.add(coupon.amount());
            } else {
                // Redemption-style flow: use the flow date and amount, as in
                // the official fallback branch.
                data.fixedResetDates.add(cashflow.date());
                data.fixedPayDates.add(cashflow.date());
                data.fixedCoupons.add(cashflow.amount());
            }
        }

        for (CashFlow cashflow : swap.floatingLeg()) {
            if (cashflow instanceof FloatingRateCoupon coupon) {
                data.floatingResetDates.add(coupon.accrualStartDate());
                data.floatingPayDates.add(coupon.date());
                data.floatingFixingDates.add(coupon.fixingDate());
                data.floatingAccrualTimes.add(coupon.accrualPeriod());
                data.floatingSpreads.add(coupon.spread());
                data.floatingGearings.add(coupon.gearing());
                try {
                    data.floatingCoupons.add(coupon.amount());
                } catch (RuntimeException e) {
                    // Official catches Error& and stores Null<Real>().
                    data.floatingCoupons.add(Double.NaN);
                }
            } else {
                data.floatingResetDates.add(cashflow.date());
                data.floatingPayDates.add(cashflow.date());
                data.floatingFixingDates.add(cashflow.date());
                data.floatingAccrualTimes.add(0.0);
                data.floatingSpreads.add(0.0);
                data.floatingGearings.add(1.0);
                data.floatingCoupons.add(cashflow.amount());
            }
        }

        return data;
    }
}
