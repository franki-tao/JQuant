package jquant.service.api.cds;

import jquant.CashFlow;
import jquant.Handle;
import jquant.PricingEngine;
import jquant.Protection;
import jquant.Settings;
import jquant.cashflows.SimpleCashFlow;
import jquant.instruments.CreditDefaultSwap;
import jquant.instruments.MakeCreditDefaultSwap;
import jquant.pricingengines.credit.IsdaCdsEngine;
import jquant.pricingengines.credit.MidPointCdsEngine;
import jquant.service.api.cds.dto.CdsCreditCurveSpec;
import jquant.service.api.cds.dto.CdsPreset;
import jquant.service.api.cds.dto.CdsSingleNameRequest;
import jquant.service.api.cds.dto.CdsSingleNameResponse;
import jquant.service.api.curve.OisCurveCache;
import jquant.service.api.curve.OisCurveFactory;
import jquant.service.api.curve.dto.OisBootstrapRequest;
import jquant.service.common.QuantTypeMapper;
import jquant.service.execution.QuantExecutionGuard;
import jquant.termstructures.DefaultProbabilityTermStructure;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.credit.InterpolatedHazardRateCurve;
import jquant.termstructures.yield.DiscountCurve;
import jquant.time.BusinessDayConvention;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;
import jquant.time.daycounters.Actual360;
import jquant.time.daycounters.Actual365Fixed;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Single-name standard CDS pricing on the session OIS curve.
 *
 * <p>The credit curve is bootstrapped from par-spread pillars with
 * {@code SpreadCdsHelper} and {@code PiecewiseDefaultCurve}, then stored as an
 * immutable node snapshot by {@link CreditCurveCache}. Pricing always uses a
 * fresh request-local {@link InterpolatedHazardRateCurve} (BackwardFlat,
 * Act/365F) and a fresh {@link DiscountCurve} rebuilt from the OIS snapshot
 * (log-linear discounts, Act/365F, reference date equal to the evaluation
 * date). The live {@code PiecewiseDefaultCurve} and the OIS cache's private
 * snapshot curve are never handed to the ISDA engine.
 *
 * <p>All JQuant work runs on the execution guard after the isolated scopes
 * are opened. The OIS and credit caches return fresh request-local objects;
 * nothing built here is shared.
 */
@Service
public class CdsPricingService {

    private static final LocalDate DEMO_EVALUATION_DATE = LocalDate.of(2026, 12, 1);
    private static final double DEFAULT_NOTIONAL = 10_000_000.0;
    private static final double DEFAULT_RECOVERY = 0.40;
    private static final double DEFAULT_RUNNING_COUPON = 0.01;
    private static final double MAX_RECOVERY = 0.999;
    private static final double MAX_RUNNING_COUPON = 0.999;
    private static final double MAX_UPFRONT = 0.999;
    private static final double MAX_PAR_SPREAD = 0.50;
    private static final double MAX_FLAT_HAZARD = 10.0;
    private static final double CS01_BUMP = 1.0e-4;
    private static final String DEMO_DISCLAIMER =
            "Illustrative demo levels only, not live market data.";

    private final QuantExecutionGuard executionGuard;
    private final OisCurveCache oisCurveCache;
    private final CreditCurveCache creditCurveCache;

    public CdsPricingService(QuantExecutionGuard executionGuard,
                             OisCurveCache oisCurveCache,
                             CreditCurveCache creditCurveCache) {
        this.executionGuard = executionGuard;
        this.oisCurveCache = oisCurveCache;
        this.creditCurveCache = creditCurveCache;
    }

    public List<CdsPreset> presets() {
        return List.of(demoPreset());
    }

    public CdsSingleNameResponse analyze(CdsSingleNameRequest request) {
        Normalized normalized = normalize(request);
        return executionGuard.execute(() -> compute(normalized));
    }

    // ------------------------------------------------------------------
    // Normalization (no Settings / no QuantLib calculation)
    // ------------------------------------------------------------------

    private static Normalized normalize(CdsSingleNameRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("a CDS request is required");
        }
        LocalDate evaluationDate = request.evaluationDate();
        if (evaluationDate == null) {
            throw new IllegalArgumentException("evaluationDate is required");
        }

        OisBootstrapRequest curveRequest =
                normalizeCurveRequest(request.discountCurve(), evaluationDate);
        String curveCurrency = curveRequest.currency().trim().toUpperCase();
        String creditMode = normalizeCreditMode(request.creditMode());
        String engine = normalizeEngine(request.engine());
        String dateGenerationRule = normalizeDateGenerationRule(request.dateGenerationRule());
        DateGenerationRule rule = QuantTypeMapper.toDateGenerationRule(dateGenerationRule);

        String quoteConvention = normalizeQuoteConvention(request.quoteConvention());
        double notional = request.notional();
        if (!Double.isFinite(notional) || notional <= 0.0) {
            throw new IllegalArgumentException("notional must be a positive finite number");
        }

        String side = normalizeSide(request.side());

        TenorAndMaturity tenorAndMaturity =
                normalizeTenorAndMaturity(request.tenor(), request.maturityDate(), evaluationDate, rule);
        LocalDate maturityDate = tenorAndMaturity.maturityDate();
        if (!maturityDate.isAfter(evaluationDate)) {
            throw new IllegalArgumentException("maturityDate must be after evaluationDate");
        }

        double ticketRecovery = normalizeRecovery(
                request.recoveryRate(), DEFAULT_RECOVERY, "recoveryRate");
        CdsCreditCurveSpec creditCurve = request.creditCurve();
        String creditCurrency = creditCurve == null || blankToNull(creditCurve.currency()) == null
                ? curveCurrency
                : creditCurve.currency().trim().toUpperCase();
        if (!creditCurrency.equals(curveCurrency)) {
            throw new IllegalArgumentException(
                    "creditCurve.currency " + creditCurrency
                            + " must match the discount curve currency " + curveCurrency);
        }
        double creditRecovery = creditCurve != null && creditCurve.recoveryRate() != null
                ? normalizeRecovery(creditCurve.recoveryRate(), DEFAULT_RECOVERY,
                        "creditCurve.recoveryRate")
                : ticketRecovery;
        if (creditCurve != null && creditCurve.recoveryRate() != null
                && Math.abs(creditRecovery - ticketRecovery) > 1.0e-12) {
            throw new IllegalArgumentException(
                    "creditCurve.recoveryRate " + creditRecovery
                            + " must match the ticket recoveryRate " + ticketRecovery);
        }
        double recovery = creditCurve != null && creditCurve.recoveryRate() != null
                ? creditRecovery : ticketRecovery;

        String dayCounter = canonicalCreditDayCounter(
                creditCurve == null ? null : creditCurve.dayCounter());
        String interpolation = canonicalCreditInterpolation(
                creditCurve == null ? null : creditCurve.interpolation());

        List<CreditCurveCache.Pillar> pillars;
        Double flatHazard;
        if ("FLAT_HAZARD".equals(creditMode)) {
            flatHazard = normalizeFlatHazard(request.flatHazardRate());
            pillars = List.of();
        } else {
            flatHazard = null;
            pillars = normalizePillars(creditCurve);
        }

        double runningCoupon;
        double upfront;
        if ("PAR_SPREAD".equals(quoteConvention)) {
            if (request.upfront() != null && Math.abs(request.upfront()) > 1.0e-15) {
                throw new IllegalArgumentException(
                        "upfront must be omitted or zero when quoteConvention is PAR_SPREAD");
            }
            runningCoupon = normalizeRunningCoupon(request.runningCoupon());
            upfront = 0.0;
        } else {
            runningCoupon = normalizeRunningCoupon(request.runningCoupon());
            upfront = request.upfront() == null ? 0.0 : request.upfront();
            if (!Double.isFinite(upfront) || upfront <= -MAX_UPFRONT || upfront >= MAX_UPFRONT) {
                throw new IllegalArgumentException(
                        "upfront must be a finite rate between -" + MAX_UPFRONT
                                + " and " + MAX_UPFRONT);
            }
        }

        return new Normalized(
                evaluationDate,
                curveRequest,
                curveCurrency,
                creditMode,
                creditCurrency,
                recovery,
                dayCounter,
                interpolation,
                engine,
                dateGenerationRule,
                pillars,
                flatHazard,
                side,
                notional,
                tenorAndMaturity.tenorLabel(),
                maturityDate,
                runningCoupon,
                upfront,
                quoteConvention);
    }

    private static OisBootstrapRequest normalizeCurveRequest(
            OisBootstrapRequest curve, LocalDate evaluationDate) {
        if (curve == null) {
            throw new IllegalArgumentException(
                    "discountCurve is required (a single-curve OIS bootstrap request)");
        }
        if (curve.settlementDays() != null && curve.settlementDays() < 0) {
            throw new IllegalArgumentException("discountCurve.settlementDays must not be negative");
        }
        LocalDate curveDate = curve.evaluationDate() != null ? curve.evaluationDate() : evaluationDate;
        if (!curveDate.equals(evaluationDate)) {
            throw new IllegalArgumentException(
                    "discountCurve.evaluationDate " + curveDate
                            + " must match the CDS evaluationDate " + evaluationDate);
        }
        OisBootstrapRequest normalized = new OisBootstrapRequest(
                curveDate,
                curve.currency(),
                curve.overnightIndex(),
                curve.interpolation(),
                curve.settlementDays(),
                curve.quotes());
        OisCurveFactory.validateRequest(normalized);
        return normalized;
    }

    private static String normalizeCreditMode(String raw) {
        if (raw == null || raw.isBlank()) {
            return "PAR_SPREADS";
        }
        return switch (raw.trim().toUpperCase()) {
            case "PAR_SPREADS", "PAR_SPREAD", "SPREADS" -> "PAR_SPREADS";
            case "FLAT_HAZARD", "FLAT" -> "FLAT_HAZARD";
            default -> throw new IllegalArgumentException(
                    "Unsupported creditMode: " + raw + " (expected PAR_SPREADS or FLAT_HAZARD)");
        };
    }

    private static String normalizeEngine(String raw) {
        if (raw == null || raw.isBlank()) {
            return "ISDA";
        }
        return switch (raw.trim().toUpperCase()) {
            case "ISDA" -> "ISDA";
            case "MIDPOINT", "MID_POINT", "MID-POINT", "MID POINT" -> "MIDPOINT";
            default -> throw new IllegalArgumentException(
                    "Unsupported engine: " + raw + " (expected ISDA or MIDPOINT)");
        };
    }

    private static String normalizeDateGenerationRule(String raw) {
        DateGenerationRule rule = QuantTypeMapper.toDateGenerationRule(raw);
        return rule == DateGenerationRule.CDS2015 ? "CDS2015" : "CDS";
    }

    private static String normalizeQuoteConvention(String raw) {
        if (raw == null || raw.isBlank()) {
            return "STANDARD_UPFRONT";
        }
        return switch (raw.trim().toUpperCase()) {
            case "STANDARD_UPFRONT", "STANDARD", "UPFRONT" -> "STANDARD_UPFRONT";
            case "PAR_SPREAD", "PAR_SPREADS" -> "PAR_SPREAD";
            default -> throw new IllegalArgumentException(
                    "Unsupported quoteConvention: " + raw
                            + " (expected STANDARD_UPFRONT or PAR_SPREAD)");
        };
    }

    private static String normalizeSide(String raw) {
        if (raw == null || raw.isBlank()) {
            return "BUY_PROTECTION";
        }
        return switch (raw.trim().toUpperCase()) {
            case "BUY_PROTECTION", "BUY", "BUYER", "BUY_PROT" -> "BUY_PROTECTION";
            case "SELL_PROTECTION", "SELL", "SELLER", "SELL_PROT" -> "SELL_PROTECTION";
            default -> throw new IllegalArgumentException(
                    "Unsupported side: " + raw
                            + " (expected BUY_PROTECTION or SELL_PROTECTION)");
        };
    }

    private static TenorAndMaturity normalizeTenorAndMaturity(
            String rawTenor,
            LocalDate rawMaturity,
            LocalDate evaluationDate,
            DateGenerationRule rule) {
        String tenor = blankToNull(rawTenor);
        LocalDate tenorMaturity = null;
        if (tenor != null) {
            tenor = tenor.trim().toUpperCase();
            Period period = QuantTypeMapper.toPeriod(tenor);
            if (period.units() != TimeUnit.MONTHS && period.units() != TimeUnit.YEARS) {
                throw new IllegalArgumentException(
                        "tenor must use months or years for a standard CDS: " + rawTenor);
            }
            try {
                tenorMaturity = QuantTypeMapper.toLocalDate(CreditDefaultSwap.cdsMaturity(
                        QuantTypeMapper.toQuantDate(evaluationDate), period, rule));
            } catch (RuntimeException ex) {
                throw new IllegalArgumentException(
                        "tenor " + tenor + " is not a valid standard CDS tenor: " + ex.getMessage(), ex);
            }
        }
        if (tenor == null && rawMaturity == null) {
            tenor = "5Y";
            tenorMaturity = QuantTypeMapper.toLocalDate(CreditDefaultSwap.cdsMaturity(
                    QuantTypeMapper.toQuantDate(evaluationDate),
                    QuantTypeMapper.toPeriod(tenor), rule));
        }

        LocalDate maturity = rawMaturity != null ? rawMaturity : tenorMaturity;
        if (rawMaturity != null && tenorMaturity != null && !rawMaturity.equals(tenorMaturity)) {
            throw new IllegalArgumentException(
                    "tenor " + tenor + " implies maturityDate " + tenorMaturity
                            + " but maturityDate " + rawMaturity
                            + " was supplied; they must agree");
        }
        return new TenorAndMaturity(tenor, maturity);
    }

    private static double normalizeRecovery(Double raw, double fallback, String field) {
        double recovery = raw == null ? fallback : raw;
        if (!Double.isFinite(recovery) || recovery <= 0.0 || recovery >= MAX_RECOVERY) {
            throw new IllegalArgumentException(
                    field + " must be a finite rate between 0 and " + MAX_RECOVERY);
        }
        return recovery;
    }

    private static double normalizeRunningCoupon(Double raw) {
        double coupon = raw == null ? DEFAULT_RUNNING_COUPON : raw;
        if (!Double.isFinite(coupon) || coupon <= 0.0 || coupon >= MAX_RUNNING_COUPON) {
            throw new IllegalArgumentException(
                    "runningCoupon must be a finite rate between 0 and " + MAX_RUNNING_COUPON);
        }
        return coupon;
    }

    private static Double normalizeFlatHazard(Double raw) {
        if (raw == null || !Double.isFinite(raw) || raw <= 0.0 || raw >= MAX_FLAT_HAZARD) {
            throw new IllegalArgumentException(
                    "flatHazardRate is required when creditMode is FLAT_HAZARD and must be a "
                            + "positive finite rate below " + MAX_FLAT_HAZARD);
        }
        return raw;
    }

    private static List<CreditCurveCache.Pillar> normalizePillars(CdsCreditCurveSpec creditCurve) {
        if (creditCurve == null || creditCurve.pillars() == null || creditCurve.pillars().isEmpty()) {
            throw new IllegalArgumentException(
                    "creditCurve.pillars are required when creditMode is PAR_SPREADS; "
                            + "there is no flat-hazard fallback");
        }
        List<CreditCurveCache.Pillar> pillars = new ArrayList<>(creditCurve.pillars().size());
        Set<String> seen = new HashSet<>();
        Period previous = null;
        for (CdsCreditCurveSpec.Pillar pillar : creditCurve.pillars()) {
            if (pillar == null || pillar.tenor() == null || pillar.tenor().isBlank()) {
                throw new IllegalArgumentException(
                        "each credit pillar must include a tenor such as 6M or 5Y");
            }
            String label = pillar.tenor().trim().toUpperCase();
            Period period = QuantTypeMapper.toPeriod(label);
            if (period.units() != TimeUnit.MONTHS && period.units() != TimeUnit.YEARS) {
                throw new IllegalArgumentException(
                        "credit pillars must use months or years, not days or weeks: " + pillar.tenor());
            }
            if (!seen.add(label)) {
                throw new IllegalArgumentException("duplicate credit pillar tenor: " + label);
            }
            if (previous != null && !TimeUtils.greater(period, previous)) {
                throw new IllegalArgumentException(
                        "credit pillars must be strictly increasing: "
                                + previous + " then " + label);
            }
            previous = period;
            double spread = pillar.parSpread();
            if (!Double.isFinite(spread) || spread < 0.0 || spread >= MAX_PAR_SPREAD) {
                throw new IllegalArgumentException(
                        "parSpread for " + label
                                + " must be a finite rate between 0 and " + MAX_PAR_SPREAD);
            }
            pillars.add(new CreditCurveCache.Pillar(label, spread));
        }
        return List.copyOf(pillars);
    }

    private static String canonicalCreditDayCounter(String raw) {
        if (raw == null || raw.isBlank()) {
            return "ACT_365F";
        }
        String code = raw.trim().toUpperCase().replace('-', '_');
        return switch (code) {
            case "ACT_365F", "ACTUAL_365_FIXED", "ACT_365_FIXED" -> "ACT_365F";
            default -> throw new IllegalArgumentException(
                    "Unsupported credit dayCounter: " + raw + " (ISDA requires ACT_365F)");
        };
    }

    private static String canonicalCreditInterpolation(String raw) {
        if (raw == null || raw.isBlank()) {
            return "BACKWARD_FLAT";
        }
        return switch (raw.trim().toUpperCase()) {
            case "BACKWARD_FLAT", "BACKWARDFLAT", "FLAT", "HAZARD_RATE_BACKWARD_FLAT" ->
                    "BACKWARD_FLAT";
            default -> throw new IllegalArgumentException(
                    "Unsupported credit interpolation: " + raw
                            + " (expected BACKWARD_FLAT)");
        };
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    // ------------------------------------------------------------------
    // Pricing on the worker
    // ------------------------------------------------------------------

    private CdsSingleNameResponse compute(Normalized normalized) {
        long startNanos = System.nanoTime();
        Date evaluationDate = QuantTypeMapper.toQuantDate(normalized.evaluationDate());
        Settings.instance.evaluationDate().equal(evaluationDate);

        try {
            OisCurveCache.ResolvedCurve ois = oisCurveCache.resolve(normalized.curveRequest());
            LocalDate curveEnd = ois.summary().curveEnd();
            if (normalized.maturityDate().isAfter(curveEnd)) {
                throw new IllegalArgumentException(
                        "CDS maturity " + normalized.maturityDate()
                                + " is past the OIS curve end " + curveEnd
                                + "; use a shorter tenor or extend the quote set");
            }
            if (!normalized.evaluationDate().equals(ois.summary().referenceDate())) {
                throw new IllegalArgumentException(
                        "OIS curve reference date " + ois.summary().referenceDate()
                                + " must equal the evaluation date " + normalized.evaluationDate()
                                + " for CDS ISDA pricing");
            }

            DiscountCurve discountCurve = ois.discountNodes().toDiscountCurve();
            Handle<YieldTermStructure> discountHandle = new Handle<>(discountCurve, true);

            CreditCurveCache.Spec spec = creditSpec(
                    normalized, ois.discountNodes(), normalized.pillars());
            CreditCurveCache.ResolvedCreditCurve credit = creditCurveCache.resolve(spec);
            LocalDate creditCurveEnd = credit.summary().curveEnd();
            if (creditCurveEnd != null && normalized.maturityDate().isAfter(creditCurveEnd)) {
                throw new IllegalArgumentException(
                        "CDS maturity " + normalized.maturityDate()
                                + " is past the credit curve end " + creditCurveEnd
                                + "; use a shorter tenor or extend the pillar set");
            }

            DefaultProbabilityTermStructure creditCurve = credit.curve();
            CreditDefaultSwap cds = buildCds(
                    normalized, creditCurve, discountHandle);
            double npv = finite(cds.NPV(), "CDS NPV");
            double fairSpread = finite(cds.fairSpread(), "CDS fair spread");
            double fairUpfront = finite(cds.fairUpfront(), "CDS fair upfront");
            double couponLegNpv = finite(cds.couponLegNPV(), "coupon-leg NPV");
            double defaultLegNpv = finite(cds.defaultLegNPV(), "default-leg NPV");
            double upfrontNpv = finite(cds.upfrontNPV(), "upfront NPV");
            double accrualRebateNpv = finite(cds.accrualRebateNPV(), "accrual-rebate NPV");
            double riskyPv01 = finite(cds.couponLegBPS(), "coupon-leg BPS");

            Double cs01 = "PAR_SPREADS".equals(normalized.creditMode())
                    ? parSpreadCs01(normalized, ois.discountNodes(), npv)
                    : null;

            Double conventionalSpread = conventionalSpread(
                    cds, normalized, discountHandle);

            List<CdsSingleNameResponse.CashFlowRow> cashFlows = cashFlows(
                    cds, discountCurve, creditCurve, evaluationDate);

            return new CdsSingleNameResponse(
                    normalized.evaluationDate(),
                    normalized.side(),
                    normalized.notional(),
                    normalized.tenorLabel(),
                    normalized.maturityDate(),
                    normalized.runningCoupon(),
                    normalized.upfront(),
                    normalized.quoteConvention(),
                    normalized.recoveryRate(),
                    "ISDA".equals(normalized.engine()) ? "ISDA" : "Mid-point",
                    normalized.dateGenerationRule(),
                    npv,
                    fairSpread,
                    fairUpfront,
                    couponLegNpv,
                    defaultLegNpv,
                    upfrontNpv,
                    accrualRebateNpv,
                    riskyPv01,
                    cs01,
                    conventionalSpread,
                    new CdsSingleNameResponse.DiscountCurveSummary(
                            ois.summary().currency(),
                            ois.summary().overnightIndex(),
                            ois.summary().interpolation(),
                            ois.summary().interpolatorTrait(),
                            ois.summary().evaluationDate(),
                            ois.summary().referenceDate(),
                            ois.summary().curveEnd(),
                            ois.summary().settlementDays(),
                            ois.summary().curveDayCounter(),
                            ois.reused()),
                    new CdsSingleNameResponse.CreditCurveSummary(
                            credit.summary().creditMode(),
                            credit.summary().currency(),
                            credit.summary().recoveryRate(),
                            credit.summary().interpolation(),
                            credit.summary().dayCounter(),
                            credit.summary().evaluationDate(),
                            credit.summary().referenceDate(),
                            credit.summary().curveEnd(),
                            credit.summary().pillarCount(),
                            credit.summary().flatHazardRate(),
                            credit.reused()),
                    normalized.pillars().stream()
                            .map(pillar -> new CdsSingleNameResponse.PillarRow(
                                    pillar.tenor(), pillar.parSpread()))
                            .toList(),
                    hazardNodes(creditCurve, normalized),
                    cashFlows,
                    (System.nanoTime() - startNanos) / 1_000_000.0);
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("CDS pricing failed: " + ex.getMessage(), ex);
        }
    }

    private static CreditCurveCache.Spec creditSpec(
            Normalized normalized,
            OisCurveCache.DiscountNodes discountNodes,
            List<CreditCurveCache.Pillar> pillars) {
        return new CreditCurveCache.Spec(
                normalized.evaluationDate(),
                normalized.creditCurrency(),
                normalized.creditMode(),
                normalized.recoveryRate(),
                normalized.interpolation(),
                normalized.dayCounter(),
                normalized.engine(),
                normalized.dateGenerationRule(),
                pillars,
                normalized.flatHazardRate(),
                discountNodes);
    }

    private static CreditDefaultSwap buildCds(
            Normalized normalized,
            DefaultProbabilityTermStructure creditCurve,
            Handle<YieldTermStructure> discountHandle) {
        PricingEngine engine = pricingEngine(normalized, creditCurve, discountHandle);
        return new MakeCreditDefaultSwap(
                QuantTypeMapper.toQuantDate(normalized.maturityDate()),
                normalized.runningCoupon())
                .withSide(side(normalized.side()))
                .withNominal(normalized.notional())
                .withUpfrontRate(normalized.upfront())
                .withCouponTenor(new Period(3, TimeUnit.MONTHS))
                .withDateGenerationRule(QuantTypeMapper.toDateGenerationRule(
                        normalized.dateGenerationRule()))
                .withConvention(BusinessDayConvention.FOLLOWING)
                .withDayCounter(new Actual360())
                .settleAccrual(true)
                .payAtDefaultTime(true)
                .withLastPeriodDayCounter(new Actual360(true))
                .rebateAccrual(true)
                .withTradeDate(QuantTypeMapper.toQuantDate(normalized.evaluationDate()))
                .withCashSettlementDays(3)
                .withPricingEngine(engine)
                .makeCds();
    }

    private static PricingEngine pricingEngine(
            Normalized normalized,
            DefaultProbabilityTermStructure creditCurve,
            Handle<YieldTermStructure> discountHandle) {
        Handle<DefaultProbabilityTermStructure> creditHandle =
                new Handle<>(creditCurve, true);
        if ("MIDPOINT".equals(normalized.engine())) {
            return new MidPointCdsEngine(
                    creditHandle, normalized.recoveryRate(), discountHandle);
        }
        return new IsdaCdsEngine(
                creditHandle, normalized.recoveryRate(), discountHandle);
    }

    private static Protection.Side side(String normalizedSide) {
        return "SELL_PROTECTION".equals(normalizedSide)
                ? Protection.Side.Seller : Protection.Side.Buyer;
    }

    private Double parSpreadCs01(
            Normalized normalized,
            OisCurveCache.DiscountNodes discountNodes,
            double baseNpv) {
        List<CreditCurveCache.Pillar> bumped = new ArrayList<>(normalized.pillars().size());
        for (CreditCurveCache.Pillar pillar : normalized.pillars()) {
            bumped.add(new CreditCurveCache.Pillar(
                    pillar.tenor(), pillar.parSpread() + CS01_BUMP));
        }
        CreditCurveCache.ResolvedCreditCurve bumpedCredit =
                creditCurveCache.resolveUncached(
                        creditSpec(normalized, discountNodes, bumped));
        DiscountCurve discountCurve = discountNodes.toDiscountCurve();
        Handle<YieldTermStructure> discountHandle = new Handle<>(discountCurve, true);
        CreditDefaultSwap bumpedCds = buildCds(
                normalized, bumpedCredit.curve(), discountHandle);
        double bumpedNpv = finite(bumpedCds.NPV(), "bumped CDS NPV");
        return bumpedNpv - baseNpv;
    }

    private static Double conventionalSpread(
            CreditDefaultSwap cds,
            Normalized normalized,
            Handle<YieldTermStructure> discountHandle) {
        try {
            double spread = cds.conventionalSpread(
                    normalized.recoveryRate(),
                    discountHandle,
                    new Actual365Fixed(),
                    "MIDPOINT".equals(normalized.engine())
                            ? CreditDefaultSwap.PricingModel.Midpoint
                            : CreditDefaultSwap.PricingModel.ISDA);
            return Double.isFinite(spread) ? spread : null;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static List<CdsSingleNameResponse.CashFlowRow> cashFlows(
            CreditDefaultSwap cds,
            DiscountCurve discountCurve,
            DefaultProbabilityTermStructure creditCurve,
            Date evaluationDate) {
        List<CdsSingleNameResponse.CashFlowRow> rows = new ArrayList<>();

        for (CashFlow flow : cds.coupons()) {
            if (flow.hasOccurred(evaluationDate, Optional.empty())) {
                continue;
            }
            Date paymentDate = flow.date();
            double discountFactor = discountCurve.discount(paymentDate);
            double survival = creditCurve.survivalProbability(paymentDate);
            double amount = flow.amount();
            rows.add(new CdsSingleNameResponse.CashFlowRow(
                    0,
                    QuantTypeMapper.toLocalDate(paymentDate),
                    "PREMIUM",
                    amount,
                    discountFactor,
                    survival,
                    amount * discountFactor * survival));
        }

        appendNonContingent(
                rows, cds.upfrontPayment(), "UPFRONT", discountCurve, evaluationDate);
        appendNonContingent(
                rows, cds.accrualRebate(), "ACCRUAL_REBATE", discountCurve, evaluationDate);

        rows.sort((a, b) -> {
            int byDate = a.paymentDate().compareTo(b.paymentDate());
            if (byDate != 0) {
                return byDate;
            }
            return a.type().compareTo(b.type());
        });
        List<CdsSingleNameResponse.CashFlowRow> numbered = new ArrayList<>(rows.size());
        int index = 1;
        for (CdsSingleNameResponse.CashFlowRow row : rows) {
            numbered.add(new CdsSingleNameResponse.CashFlowRow(
                    index++, row.paymentDate(), row.type(), row.amount(),
                    row.discountFactor(), row.survivalProbability(), row.presentValue()));
        }
        return numbered;
    }

    private static void appendNonContingent(
            List<CdsSingleNameResponse.CashFlowRow> rows,
            SimpleCashFlow flow,
            String type,
            DiscountCurve discountCurve,
            Date evaluationDate) {
        if (flow == null || flow.amount() == 0.0
                || flow.hasOccurred(evaluationDate, Optional.empty())) {
            return;
        }
        double discountFactor = discountCurve.discount(flow.date());
        rows.add(new CdsSingleNameResponse.CashFlowRow(
                0,
                QuantTypeMapper.toLocalDate(flow.date()),
                type,
                flow.amount(),
                discountFactor,
                1.0,
                flow.amount() * discountFactor));
    }

    private static List<CdsSingleNameResponse.HazardNode> hazardNodes(
            DefaultProbabilityTermStructure creditCurve,
            Normalized normalized) {
        if (creditCurve instanceof InterpolatedHazardRateCurve interpolated) {
            List<Date> dates = interpolated.dates();
            List<Double> rates = interpolated.hazardRates();
            List<CdsSingleNameResponse.HazardNode> nodes = new ArrayList<>(dates.size());
            for (int i = 0; i < dates.size(); i++) {
                nodes.add(new CdsSingleNameResponse.HazardNode(
                        QuantTypeMapper.toLocalDate(dates.get(i)), rates.get(i)));
            }
            return nodes;
        }
        if (normalized.flatHazardRate() != null) {
            return List.of(new CdsSingleNameResponse.HazardNode(
                    normalized.evaluationDate(), normalized.flatHazardRate()));
        }
        return List.of();
    }

    private static double finite(double value, String label) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(label + " is not finite");
        }
        return value;
    }

    // ------------------------------------------------------------------
    // Demo preset
    // ------------------------------------------------------------------

    private static CdsPreset demoPreset() {
        List<CdsCreditCurveSpec.Pillar> pillars = List.of(
                new CdsCreditCurveSpec.Pillar("6M", 0.0045),
                new CdsCreditCurveSpec.Pillar("1Y", 0.0050),
                new CdsCreditCurveSpec.Pillar("2Y", 0.0060),
                new CdsCreditCurveSpec.Pillar("3Y", 0.0070),
                new CdsCreditCurveSpec.Pillar("5Y", 0.0090),
                new CdsCreditCurveSpec.Pillar("7Y", 0.0105),
                new CdsCreditCurveSpec.Pillar("10Y", 0.0120));

        CdsCreditCurveSpec creditCurve = new CdsCreditCurveSpec(
                "USD", DEFAULT_RECOVERY, "ACT_365F", "BACKWARD_FLAT", pillars);

        CdsSingleNameRequest request = new CdsSingleNameRequest(
                DEMO_EVALUATION_DATE,
                null,
                "PAR_SPREADS",
                creditCurve,
                null,
                "BUY_PROTECTION",
                DEFAULT_NOTIONAL,
                "5Y",
                null,
                DEFAULT_RUNNING_COUPON,
                0.0,
                "STANDARD_UPFRONT",
                DEFAULT_RECOVERY,
                "ISDA",
                "CDS");

        return new CdsPreset(
                "usd-snr-par-spreads-demo",
                "USD single-name 5Y standard CDS demo",
                "Demo USD senior single-name par-spread pillars 6M-10Y (45-120 bp, upward sloping) "
                        + "and a 5Y buy-protection ticket with a 100 bp running coupon. "
                        + DEMO_DISCLAIMER
                        + " Attach the USD SOFR session curve before analyzing.",
                "USD",
                "SOFR",
                "PAR_SPREADS",
                request);
    }

    // ------------------------------------------------------------------
    // Internal normalized shape
    // ------------------------------------------------------------------

    private record Normalized(
            LocalDate evaluationDate,
            OisBootstrapRequest curveRequest,
            String curveCurrency,
            String creditMode,
            String creditCurrency,
            double recoveryRate,
            String dayCounter,
            String interpolation,
            String engine,
            String dateGenerationRule,
            List<CreditCurveCache.Pillar> pillars,
            Double flatHazardRate,
            String side,
            double notional,
            String tenorLabel,
            LocalDate maturityDate,
            double runningCoupon,
            double upfront,
            String quoteConvention) {
    }

    private record TenorAndMaturity(String tenorLabel, LocalDate maturityDate) {
    }
}
