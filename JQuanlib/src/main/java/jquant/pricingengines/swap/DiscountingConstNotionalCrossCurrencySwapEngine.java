package jquant.pricingengines.swap;

import jquant.Currency;
import jquant.Handle;
import jquant.Quote;
import jquant.Settings;
import jquant.cashflows.CashFlows;
import jquant.instruments.ConstNotionalCrossCurrencySwap;
import jquant.termstructures.YieldTermStructure;
import jquant.time.Date;
import jquant.time.TimeUtils;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;

/**
 * Discounting cross-currency swap engine.
 *
 * <p>This class implements an engine for pricing swaps comprising legs that
 * involve two currencies. The npv is expressed in {@code domesticCcy}. The
 * given currencies {@code domesticCcy} and {@code foreignCcy} are matched to
 * the correct swap legs. The evaluation date is the reference date of either
 * discounting curve (which must be equal).
 *
 * <p>Port of QuantLib
 * {@code ql/pricingengines/swap/discountingconstnotionalcrosscurrencyswapengine.{hpp,cpp}}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/pricingengines/swap/discountingconstnotionalcrosscurrencyswapengine.hpp
 */
public class DiscountingConstNotionalCrossCurrencySwapEngine
        extends ConstNotionalCrossCurrencySwap.engine {

    private final Currency domesticCcy_;
    private final Handle<YieldTermStructure> domesticCcyDiscountCurve_;
    private final Currency foreignCcy_;
    private final Handle<YieldTermStructure> foreignCcyDiscountCurve_;
    private final Handle<Quote> spotFX_;
    private final Boolean includeSettlementDateFlows_;
    private final Date settlementDate_;
    private final Date npvDate_;
    private final Date spotFXSettleDate_;

    /** Official constructor with the default optional arguments. */
    public DiscountingConstNotionalCrossCurrencySwapEngine(
            Currency domesticCcy,
            Handle<YieldTermStructure> domesticCcyDiscountCurve,
            Currency foreignCcy,
            Handle<YieldTermStructure> foreignCcyDiscountCurve,
            Handle<Quote> spotFX) {
        this(domesticCcy, domesticCcyDiscountCurve, foreignCcy,
                foreignCcyDiscountCurve, spotFX, null, new Date(),
                new Date(), new Date());
    }

    /** Official constructor. */
    public DiscountingConstNotionalCrossCurrencySwapEngine(
            Currency domesticCcy,
            Handle<YieldTermStructure> domesticCcyDiscountCurve,
            Currency foreignCcy,
            Handle<YieldTermStructure> foreignCcyDiscountCurve,
            Handle<Quote> spotFX,
            Boolean includeSettlementDateFlows,
            Date settlementDate,
            Date npvDate,
            Date spotFXSettleDate) {
        domesticCcy_ = domesticCcy;
        domesticCcyDiscountCurve_ = domesticCcyDiscountCurve;
        foreignCcy_ = foreignCcy;
        foreignCcyDiscountCurve_ = foreignCcyDiscountCurve;
        spotFX_ = spotFX;
        includeSettlementDateFlows_ = includeSettlementDateFlows;
        settlementDate_ = settlementDate == null ? new Date() : settlementDate.copy();
        npvDate_ = npvDate == null ? new Date() : npvDate.copy();
        spotFXSettleDate_ = spotFXSettleDate == null
                ? new Date() : spotFXSettleDate.copy();

        registerObservable(domesticCcyDiscountCurve_.get());
        registerObservable(foreignCcyDiscountCurve_.get());
        registerObservable(spotFX_.get());
    }

    public Handle<YieldTermStructure> domesticCcyDiscountCurve() {
        return domesticCcyDiscountCurve_;
    }

    public Handle<YieldTermStructure> foreignCcyDiscountCurve() {
        return foreignCcyDiscountCurve_;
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

    @Override
    public void calculate() {
        QL_REQUIRE(!domesticCcyDiscountCurve_.empty()
                        && !foreignCcyDiscountCurve_.empty(),
                "Discounting term structure handle is empty.");

        QL_REQUIRE(!spotFX_.empty(), "FX spot quote handle is empty.");

        QL_REQUIRE(TimeUtils.equals(
                        domesticCcyDiscountCurve_.currentLink().referenceDate(),
                        foreignCcyDiscountCurve_.currentLink().referenceDate()),
                "Term structures should have the same reference date.");
        Date referenceDate =
                domesticCcyDiscountCurve_.currentLink().referenceDate();
        Date settlementDate;
        if (TimeUtils.equals(settlementDate_, new Date())) {
            settlementDate = referenceDate;
        } else {
            settlementDate = settlementDate_;
            QL_REQUIRE(TimeUtils.geq(settlementDate, referenceDate),
                    "Settlement date (" + settlementDate
                            + ") cannot be before discount curve "
                            + "reference date (" + referenceDate + ")");
        }

        int numLegs = arguments_.legs.size();
        // - Instrument::Results
        if (TimeUtils.equals(npvDate_, new Date())) {
            results_.valuationDate = referenceDate.copy();
        } else {
            QL_REQUIRE(TimeUtils.geq(npvDate_, referenceDate),
                    "NPV date (" + npvDate_ + ") cannot be before "
                            + "discount curve reference date ("
                            + referenceDate + ")");
            results_.valuationDate = npvDate_.copy();
        }

        Date spotFXSettleDate;
        if (TimeUtils.equals(spotFXSettleDate_, new Date())) {
            spotFXSettleDate = referenceDate;
        } else {
            spotFXSettleDate = spotFXSettleDate_;
            QL_REQUIRE(TimeUtils.geq(spotFXSettleDate, referenceDate),
                    "FX settlement date (" + spotFXSettleDate
                            + ") cannot be before discount curve "
                            + "reference date (" + referenceDate + ")");
        }

        results_.value = 0.0;
        results_.errorEstimate = Double.NaN;
        // - Swap::Results
        results_.legNPV = new double[numLegs];
        results_.legBPS = new double[numLegs];
        results_.startDiscounts = new double[numLegs];
        results_.endDiscounts = new double[numLegs];
        // - ConstNotionalCrossCurrencySwap::Results
        results_.inCcyLegNPV = new double[numLegs];
        results_.inCcyLegBPS = new double[numLegs];
        results_.npvDateDiscounts = new double[numLegs];

        boolean includeReferenceDateFlows = includeSettlementDateFlows_ != null
                ? includeSettlementDateFlows_
                : Settings.instance.includeReferenceDateEvents();

        for (int legNo = 0; legNo < numLegs; legNo++) {
            try {
                // Choose the correct discount curve for the leg.
                Handle<YieldTermStructure> legDiscountCurve;
                if (arguments_.currencies.get(legNo).equals(domesticCcy_)) {
                    legDiscountCurve = domesticCcyDiscountCurve_;
                } else if (arguments_.currencies.get(legNo).equals(foreignCcy_)) {
                    legDiscountCurve = foreignCcyDiscountCurve_;
                } else {
                    // The official QL_REQUIRE message is evaluated only on
                    // failure; a Java argument would be evaluated eagerly and
                    // could call code() on an empty currency.
                    QL_FAIL("leg ccy ("
                            + arguments_.currencies.get(legNo).code()
                            + ") must be domesticCcy (" + domesticCcy_.code()
                            + ") or foreignCcy (" + foreignCcy_.code() + ")");
                    legDiscountCurve = foreignCcyDiscountCurve_;
                }
                results_.npvDateDiscounts[legNo] =
                        legDiscountCurve.currentLink().discount(results_.valuationDate);

                // Calculate the NPV and BPS of each leg in its currency.
                CashFlows.NpvBps npvBps = CashFlows.npvbps(
                        arguments_.legs.get(legNo),
                        legDiscountCurve.currentLink(),
                        includeReferenceDateFlows, settlementDate,
                        results_.valuationDate);
                results_.inCcyLegNPV[legNo] = npvBps.npv();
                results_.inCcyLegBPS[legNo] = npvBps.bps();
                results_.inCcyLegNPV[legNo] *= arguments_.payer[legNo];
                results_.inCcyLegBPS[legNo] *= arguments_.payer[legNo];

                results_.legNPV[legNo] = results_.inCcyLegNPV[legNo];
                results_.legBPS[legNo] = results_.inCcyLegBPS[legNo];

                // Convert to NPV currency if necessary.
                if (!arguments_.currencies.get(legNo).equals(domesticCcy_)) {
                    double spotFXRate = spotFX_.currentLink().value();
                    if (!TimeUtils.equals(spotFXSettleDate, referenceDate)) {
                        // Use the parity relation between discount factors and
                        // fx rates to compute spotFXRate.
                        double domesticCcyDF = domesticCcyDiscountCurve_
                                .currentLink().discount(spotFXSettleDate);
                        double foreignCcyDF = foreignCcyDiscountCurve_
                                .currentLink().discount(spotFXSettleDate);
                        QL_REQUIRE(foreignCcyDF != 0.0,
                                "Discount Factor associated with currency "
                                        + foreignCcy_.code() + " at maturity "
                                        + spotFXSettleDate + " cannot be zero");
                        spotFXRate *= domesticCcyDF / foreignCcyDF;
                    }
                    results_.legNPV[legNo] *= spotFXRate;
                    results_.legBPS[legNo] *= spotFXRate;
                }

                // Get start date and end date discount for the leg
                Date startDate = CashFlows.startDate(arguments_.legs.get(legNo));
                if (TimeUtils.geq(startDate,
                        domesticCcyDiscountCurve_.currentLink().referenceDate())) {
                    results_.startDiscounts[legNo] =
                            legDiscountCurve.currentLink().discount(startDate);
                } else {
                    results_.startDiscounts[legNo] = Double.NaN;
                }

                Date maturityDate =
                        CashFlows.maturityDate(arguments_.legs.get(legNo));
                if (TimeUtils.geq(maturityDate,
                        domesticCcyDiscountCurve_.currentLink().referenceDate())) {
                    results_.endDiscounts[legNo] =
                            legDiscountCurve.currentLink().discount(maturityDate);
                } else {
                    results_.endDiscounts[legNo] = Double.NaN;
                }

            } catch (RuntimeException e) {
                QL_FAIL(ordinal(legNo + 1) + " leg: " + e.getMessage());
            }

            results_.value += results_.legNPV[legNo];
        }
    }

    /** QuantLib {@code io::ordinal}. */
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
}
