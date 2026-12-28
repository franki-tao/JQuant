package jquant.service.api.portfolio;

import jquant.Settings;
import jquant.indexes.OvernightIndex;
import jquant.portfolio.MarketDataSnapshot;
import jquant.service.api.curve.OisCurveCache;
import jquant.service.api.curve.OisCurveFactory;
import jquant.service.api.curve.dto.OisBootstrapRequest;
import jquant.service.api.risk.RiskBumpHelpers;
import jquant.termstructures.YieldTermStructure;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static jquant.service.api.risk.RiskBumpHelpers.BP;
import static jquant.service.common.QuantTypeMapper.toQuantDate;

/** Lives only inside one QuantExecutionGuard scope. No scenario mutates base handles. */
record PortfolioMarket(Map<String, YieldTermStructure> curves, Double spot, Double volatility) {
    private static final Set<String> TENORS = Set.of(OisCurveFactory.STANDARD_TENORS);

    static PortfolioMarket build(MarketDataSnapshot snapshot, OisCurveCache cache) {
        if (snapshot.evaluationDate().getYear() < 1901 || snapshot.evaluationDate().getYear() > 2168) {
            throw new IllegalArgumentException("evaluationDate outside supported curve range");
        }
        Settings.instance.evaluationDate().equal(toQuantDate(snapshot.evaluationDate()));
        var curves = new LinkedHashMap<String, YieldTermStructure>();
        var indexes = new LinkedHashMap<String, OvernightIndex>();
        for (var entry : snapshot.curves().entrySet()) {
            String ccy = entry.getKey();
            var spec = entry.getValue();
            if (!("USD".equals(ccy) && "SOFR".equals(spec.overnightIndex())
                    || "EUR".equals(ccy) && "ESTR".equals(spec.overnightIndex()))) {
                throw new IllegalArgumentException("expected USD/SOFR or EUR/ESTR curve");
            }
            if (spec.settlementDays() > 10 || spec.quotes().stream().anyMatch(q -> !TENORS.contains(q.tenor()))) {
                throw new IllegalArgumentException("use standard OIS tenors and settlementDays in [0,10]");
            }
            var input = curveInput(snapshot, ccy, null);
            OisCurveFactory.validateRequest(input);
            indexes.put(spec.overnightIndex(), OisCurveFactory.createIndex(ccy, spec.overnightIndex()).index());
            curves.put(ccy, cache.resolve(input).curve());
        }

        // Historical values are strictly pre-as-of and cannot affect spot-start
        // OIS helpers. Today's fixing can affect a zero-lag bootstrap; reject it
        // instead of letting a fixing-dependent curve enter the shared cache.
        if (snapshot.fixings().size() > 20000) throw new IllegalArgumentException("too many fixings");
        for (var fixing : snapshot.fixings()) {
            var index = indexes.get(fixing.index());
            if (index == null || !fixing.date().isBefore(snapshot.evaluationDate())
                    || fixing.date().getYear() < 1901 || !index.isValidFixingDate(toQuantDate(fixing.date()))) {
                throw new IllegalArgumentException("invalid historical fixing: " + fixing.index() + " " + fixing.date());
            }
            index.addFixing(toQuantDate(fixing.date()), fixing.rate(), false);
        }
        return new PortfolioMarket(curves, snapshot.usdPerEur(), snapshot.fxVolatility());
    }

    private static OisBootstrapRequest curveInput(MarketDataSnapshot snapshot, String ccy, String bumpTenor) {
        var spec = snapshot.curves().get(ccy);
        var quotes = spec.quotes().stream().map(q -> new OisBootstrapRequest.Quote(q.tenor(),
                q.rate() + (q.tenor().equals(bumpTenor) ? BP : 0))).toList();
        return new OisBootstrapRequest(snapshot.evaluationDate(), ccy, spec.overnightIndex(),
                spec.interpolation(), spec.settlementDays(), quotes);
    }

    YieldTermStructure curve(String ccy) {
        var result = curves.get(ccy);
        if (result == null) throw new IllegalArgumentException("missing curve: " + ccy);
        return result;
    }

    double fx() {
        if (spot == null) throw new IllegalArgumentException("usdPerEur is required for FX or conversion");
        return spot;
    }

    double vol() {
        if (volatility == null) throw new IllegalArgumentException("fxVolatility is required for FX options");
        return volatility;
    }

    double conversion(String nativeCcy, String reporting) {
        if (nativeCcy.equals(reporting)) return 1;
        return reporting.equals("USD") ? fx() : 1 / fx();
    }

    private PortfolioMarket withCurve(String currency, YieldTermStructure curve) {
        var bumped = new LinkedHashMap<>(curves);
        bumped.put(currency, curve);
        return new PortfolioMarket(bumped, spot, volatility);
    }

    Map<String, PortfolioMarket> scenarios(PortfolioRequest request, MarketDataSnapshot snapshot,
                                            OisCurveCache cache) {
        var result = new LinkedHashMap<String, PortfolioMarket>();
        for (String ccy : curves.keySet()) {
            var curve = curve(ccy);
            var spec = snapshot.curves().get(ccy);
            result.put("IR01:" + ccy, withCurve(ccy, RiskBumpHelpers.zeroSpreaded(curve, BP)));
            if (request.keyRates()) {
                var index = OisCurveFactory.createIndex(ccy, spec.overnightIndex()).index();
                var dates = RiskBumpHelpers.keyRateDates(curve, index, spec.settlementDays());
                for (int i = 0; i < dates.length; i++) {
                    String tenor = RiskBumpHelpers.KEY_RATE_TENORS.get(i);
                    result.put("KEY:" + ccy + ":" + tenor,
                            withCurve(ccy, RiskBumpHelpers.zeroSpreadedAtKeyRate(curve, dates, i, BP)));
                }
            }
            if (request.quoteRisk()) {
                for (var quote : spec.quotes()) {
                    if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("pricing interrupted");
                    var shifted = curveInput(snapshot, ccy, quote.tenor());
                    var bumped = cache.resolveUncached(shifted);
                    result.put("QUOTE:" + ccy + ":" + quote.tenor(), withCurve(ccy, bumped.curve()));
                }
            }
        }
        if (spot != null) result.put("FX:+1%", new PortfolioMarket(curves, RiskBumpHelpers.bumpedFxSpot(spot), volatility));
        if (volatility != null) result.put("VOL:+1pt", new PortfolioMarket(curves, spot, vol() + 0.01));
        for (var stress : request.stresses()) {
            String id = "STRESS:" + stress.name();
            if (result.putIfAbsent(id, stress(stress)) != null) {
                throw new IllegalArgumentException("duplicate stress: " + stress.name());
            }
        }
        return result;
    }

    private PortfolioMarket stress(PortfolioRequest.Stress stress) {
        var shifted = new LinkedHashMap<>(curves);
        stress.zeroBp().forEach((ccy, bp) -> {
            if (bp == null || !Double.isFinite(bp)) throw new IllegalArgumentException("invalid zeroBp");
            shifted.put(ccy, RiskBumpHelpers.zeroSpreaded(curve(ccy), bp * BP));
        });
        Double newSpot = spot;
        Double newVol = volatility;
        if (stress.spotRelative() != null) newSpot = fx() * (1 + stress.spotRelative());
        if (stress.volAbsolute() != null) newVol = vol() + stress.volAbsolute();
        if ((newSpot != null && (!Double.isFinite(newSpot) || newSpot <= 0))
                || (newVol != null && (!Double.isFinite(newVol) || newVol <= 0))) {
            throw new IllegalArgumentException("invalid stressed spot or volatility: " + stress.name());
        }
        return new PortfolioMarket(shifted, newSpot, newVol);
    }
}
