package jquant.experimental.fx;

import jquant.CashFlow;
import jquant.Currency;
import jquant.Handle;
import jquant.Quote;
import jquant.Settings;
import jquant.cashflows.CashFlows;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Discounting engine for mark-to-market cross-currency basis swaps.
 *
 * <p>Prices a {@link MtMCrossCurrencyBasisSwap} by discounting each leg on its
 * own currency curve and converting to the domestic currency through the FX
 * spot. For the resettable leg the engine makes local wrappers of its
 * FX-linked cash flows and gives those a {@link DiscountingFxResetPricer} built
 * from the engine's market data, so that pricing does not modify the
 * instrument's live cash flows.
 *
 * <p>Port of QuantLib
 * {@code ql/experimental/fx/discountingmtmcrosscurrencybasisswapengine.{hpp,cpp}}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/experimental/fx/discountingmtmcrosscurrencybasisswapengine.hpp
 */
public class DiscountingMtMCrossCurrencyBasisSwapEngine
        extends MtMCrossCurrencyBasisSwap.engine {
    private final Currency domesticCcy_;
    private final Handle<YieldTermStructure> domesticCcyDiscountcurve_;
    private final Currency foreignCcy_;
    private final Handle<YieldTermStructure> foreignCcyDiscountcurve_;
    private final Handle<Quote> spotFX_;
    private final Optional<Boolean> includeSettlementDateFlows_;
    private final Date settlementDate_;
    private final Date npvDate_;
    private final Date spotFXSettleDate_;

    public DiscountingMtMCrossCurrencyBasisSwapEngine(
            Currency domesticCcy,
            Handle<YieldTermStructure> domesticCcyDiscountCurve,
            Currency foreignCcy,
            Handle<YieldTermStructure> foreignCcyDiscountCurve,
            Handle<Quote> spotFX) {
        this(domesticCcy, domesticCcyDiscountCurve, foreignCcy,
                foreignCcyDiscountCurve, spotFX, Optional.empty(), null, null, null);
    }

    public DiscountingMtMCrossCurrencyBasisSwapEngine(
            Currency domesticCcy,
            Handle<YieldTermStructure> domesticCcyDiscountCurve,
            Currency foreignCcy,
            Handle<YieldTermStructure> foreignCcyDiscountCurve,
            Handle<Quote> spotFX,
            Optional<Boolean> includeSettlementDateFlows,
            Date settlementDate,
            Date npvDate,
            Date spotFXSettleDate) {
        domesticCcy_ = domesticCcy;
        domesticCcyDiscountcurve_ = domesticCcyDiscountCurve;
        foreignCcy_ = foreignCcy;
        foreignCcyDiscountcurve_ = foreignCcyDiscountCurve;
        spotFX_ = spotFX;
        includeSettlementDateFlows_ = includeSettlementDateFlows == null
                ? Optional.empty() : includeSettlementDateFlows;
        settlementDate_ = settlementDate == null ? new Date() : settlementDate.copy();
        npvDate_ = npvDate == null ? new Date() : npvDate.copy();
        spotFXSettleDate_ = spotFXSettleDate == null
                ? new Date() : spotFXSettleDate.copy();

        registerObservable(domesticCcyDiscountcurve_.get());
        registerObservable(foreignCcyDiscountcurve_.get());
        registerObservable(spotFX_.get());
    }

    @Override
    public void calculate() {
        QL_REQUIRE(!domesticCcyDiscountcurve_.empty()
                        && !foreignCcyDiscountcurve_.empty(),
                "Discounting term structure handle is empty.");
        QL_REQUIRE(!spotFX_.empty(), "FX spot quote handle is empty.");
        QL_REQUIRE(TimeUtils.equals(
                        domesticCcyDiscountcurve_.currentLink().referenceDate(),
                        foreignCcyDiscountcurve_.currentLink().referenceDate()),
                "Term structures should have the same reference date.");

        Date referenceDate = domesticCcyDiscountcurve_.currentLink().referenceDate();
        Date settlementDate = settlementDate_.serialNumber() == 0
                ? referenceDate : settlementDate_;
        QL_REQUIRE(TimeUtils.geq(settlementDate, referenceDate),
                "Settlement date (" + settlementDate
                        + ") cannot be before discount curve reference date ("
                        + referenceDate + ")");

        Date valuationDate = npvDate_.serialNumber() == 0
                ? referenceDate : npvDate_;
        QL_REQUIRE(TimeUtils.geq(valuationDate, referenceDate),
                "NPV date (" + valuationDate
                        + ") cannot be before discount curve reference date ("
                        + referenceDate + ")");

        Date spotFXSettleDate = spotFXSettleDate_;
        if (spotFXSettleDate.serialNumber() == 0) {
            spotFXSettleDate =
                    arguments_.fxResetFixingCalendar == null
                            || arguments_.fxResetFixingCalendar.empty()
                            ? referenceDate
                            : new FxResetConvention(arguments_.fxResetFixingDays,
                            arguments_.fxResetFixingCalendar)
                            .valueDate(Settings.instance.evaluationDate().Date());
        }
        QL_REQUIRE(TimeUtils.geq(spotFXSettleDate, referenceDate),
                "FX settlement date (" + spotFXSettleDate
                        + ") cannot be before discount curve reference date ("
                        + referenceDate + ")");

        double domesticFxSettlementDiscount =
                domesticCcyDiscountcurve_.currentLink().discount(spotFXSettleDate);
        double foreignFxSettlementDiscount =
                foreignCcyDiscountcurve_.currentLink().discount(spotFXSettleDate);
        QL_REQUIRE(foreignFxSettlementDiscount != 0.0,
                "Discount factor for currency " + foreignCcy_ + " at "
                        + spotFXSettleDate + " cannot be zero");
        double referenceDateFx = spotFX_.currentLink().value()
                * domesticFxSettlementDiscount / foreignFxSettlementDiscount;

        double domesticValuationDiscount =
                domesticCcyDiscountcurve_.currentLink().discount(valuationDate);
        double foreignValuationDiscount =
                foreignCcyDiscountcurve_.currentLink().discount(valuationDate);
        QL_REQUIRE(domesticValuationDiscount != 0.0,
                "Discount factor for currency " + domesticCcy_ + " at "
                        + valuationDate + " cannot be zero");
        double valuationDateFx = referenceDateFx * foreignValuationDiscount
                / domesticValuationDiscount;

        int numLegs = arguments_.legs.size();
        boolean includeReferenceDateFlows = includeSettlementDateFlows_.orElse(
                Settings.instance.includeReferenceDateEvents());

        results_.value = 0.0;
        results_.errorEstimate = Double.NaN;
        results_.valuationDate = valuationDate;
        results_.npvDateDiscount = domesticValuationDiscount;
        results_.legNPV = new double[numLegs];
        results_.legBPS = new double[numLegs];
        results_.startDiscounts = new double[numLegs];
        results_.endDiscounts = new double[numLegs];
        results_.inCcyLegNPV = new double[numLegs];
        results_.inCcyLegBPS = new double[numLegs];
        results_.npvDateDiscounts = new double[numLegs];
        results_.fxResetRates.clear();
        results_.fxResetNotionals.clear();

        for (int legNo = 0; legNo < numLegs; ++legNo) {
            try {
                Handle<YieldTermStructure> legDiscountCurve;
                Handle<YieldTermStructure> otherLegCurve;
                if (arguments_.currencies.get(legNo).equals(domesticCcy_)) {
                    legDiscountCurve = domesticCcyDiscountcurve_;
                    otherLegCurve = foreignCcyDiscountcurve_;
                } else {
                    QL_REQUIRE(arguments_.currencies.get(legNo).equals(foreignCcy_),
                            "leg ccy (" + arguments_.currencies.get(legNo)
                                    + ") must be domesticCcy (" + domesticCcy_
                                    + ") or foreignCcy (" + foreignCcy_ + ")");
                    legDiscountCurve = foreignCcyDiscountcurve_;
                    otherLegCurve = domesticCcyDiscountcurve_;
                }
                results_.npvDateDiscounts[legNo] =
                        legDiscountCurve.currentLink().discount(valuationDate);

                List<CashFlow> pricingLeg = arguments_.legs.get(legNo);
                List<CashFlow> localResettingLeg = null;

                if (legNo == arguments_.resettingLegIndex) {
                    // The resettable leg pays in currency R; the
                    // constant-notional leg pays in currency C. Its cash flows
                    // convert at FX rates quoted R per C, which they obtain
                    // from a pricer built from this engine's market data.
                    // Price local wrappers so that a logically const engine
                    // calculation does not modify the instrument's live cash
                    // flows.
                    Currency resettableCcy = arguments_.currencies.get(legNo);
                    Currency constantLegCcy = arguments_.currencies.get(
                            arguments_.constantLegIndex);
                    boolean spotIsResettablePerConstant =
                            resettableCcy.equals(domesticCcy_);
                    DiscountingFxResetPricer fxResetPricer =
                            new DiscountingFxResetPricer(
                                    constantLegCcy, resettableCcy, otherLegCurve,
                                    legDiscountCurve, spotFX_,
                                    spotIsResettablePerConstant, spotFXSettleDate);
                    localResettingLeg = copyWithFxResetPricer(
                            arguments_.legs.get(legNo), fxResetPricer);
                    pricingLeg = localResettingLeg;

                    for (CashFlow cf : localResettingLeg) {
                        if (cf instanceof FxResetCoupon coupon
                                && !coupon.hasOccurred(settlementDate,
                                Optional.of(includeReferenceDateFlows))) {
                            double fxResetRate = fxResetPricer.fxRate(coupon.fxReset());
                            results_.fxResetRates.add(fxResetRate);
                            results_.fxResetNotionals.add(
                                    coupon.constantLegNotional() * fxResetRate);
                        }
                    }
                }

                CashFlows.NpvBps npvBps = CashFlows.npvbps(pricingLeg,
                        legDiscountCurve.currentLink(), includeReferenceDateFlows,
                        settlementDate, valuationDate);
                results_.inCcyLegNPV[legNo] = npvBps.npv();
                results_.inCcyLegBPS[legNo] = npvBps.bps();
                results_.inCcyLegNPV[legNo] *= arguments_.payer[legNo];
                results_.inCcyLegBPS[legNo] *= arguments_.payer[legNo];
                results_.legNPV[legNo] = results_.inCcyLegNPV[legNo];
                results_.legBPS[legNo] = results_.inCcyLegBPS[legNo];

                if (!arguments_.currencies.get(legNo).equals(domesticCcy_)) {
                    results_.legNPV[legNo] *= valuationDateFx;
                    results_.legBPS[legNo] *= valuationDateFx;
                }

                Date startDate = CashFlows.startDate(arguments_.legs.get(legNo));
                results_.startDiscounts[legNo] = TimeUtils.geq(startDate, referenceDate)
                        ? legDiscountCurve.currentLink().discount(startDate)
                        : Double.NaN;
                Date maturityDate = CashFlows.maturityDate(arguments_.legs.get(legNo));
                results_.endDiscounts[legNo] = TimeUtils.geq(maturityDate, referenceDate)
                        ? legDiscountCurve.currentLink().discount(maturityDate)
                        : Double.NaN;
                results_.value += results_.legNPV[legNo];
            } catch (RuntimeException e) {
                throw new IllegalArgumentException(
                        ordinal(legNo + 1) + " leg: " + e.getMessage(), e);
            }
        }
    }

    /** Local copies of the FX-linked cash flows carrying an FX-reset pricer. */
    private static List<CashFlow> copyWithFxResetPricer(
            List<CashFlow> leg, FxResetPricer pricer) {
        List<CashFlow> result = new ArrayList<>(leg.size());
        for (CashFlow cf : leg) {
            if (cf instanceof FxResetCoupon coupon) {
                result.add(new FxResetCoupon(coupon.underlying(),
                        coupon.constantLegNotional(), coupon.fxReset()));
            } else if (cf instanceof FxResetNotionalExchange exchange) {
                result.add(new FxResetNotionalExchange(exchange.date(),
                        exchange.constantLegNotional(), exchange.previousReset(),
                        exchange.currentReset()));
            } else {
                result.add(cf);
            }
        }
        FxResetCashFlows.setFxResetPricer(result, pricer);
        return result;
    }

    private static String ordinal(int n) {
        int mod100 = n % 100;
        if (mod100 >= 11 && mod100 <= 13)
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

    // ------------------------------------------------------------------
    // Inspectors
    // ------------------------------------------------------------------
    public Handle<YieldTermStructure> domesticCcyDiscountCurve() {
        return domesticCcyDiscountcurve_;
    }

    public Handle<YieldTermStructure> foreignCcyDiscountCurve() {
        return foreignCcyDiscountcurve_;
    }

    public Currency domesticCurrency() {
        return domesticCcy_;
    }

    public Currency foreignCurrency() {
        return foreignCcy_;
    }

    public Handle<Quote> spotFX() {
        return spotFX_;
    }
}
