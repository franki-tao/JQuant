package jquant.china;

import org.junit.jupiter.api.Test;

import java.time.YearMonth;
import java.util.List;

import static java.time.LocalDate.parse;
import static jquant.china.CgbFutures.*;
import static org.junit.jupiter.api.Assertions.*;

class CgbFuturesTest {
    private static final Bond FIVE = new Bond("260008", parse("2026-04-15"), parse("2031-04-15"), .015, 1, 100.);
    private static final Bond TEN = new Bond("260005", parse("2026-02-25"), parse("2036-02-25"), .0175, 2, 99.71);

    private Request request(Contract contract, double repo, Bond... bonds) {
        return new Request(contract, parse("2026-05-18"), parse("2026-06-12"), 111.32, repo, List.of(bonds));
    }

    @Test void publishedCffexConversionFactors() {
        var june = YearMonth.of(2026, 6);
        assertEquals(.9334, conversionFactor(FIVE, june));
        assertEquals(.9366, conversionFactor(FIVE, june.plusMonths(3)));
        assertEquals(.9398, conversionFactor(FIVE, june.plusMonths(6)));
        assertEquals(.8935, conversionFactor(TEN, june.minusMonths(3)));
        assertEquals(.8958, conversionFactor(TEN, june));
        assertEquals(.8981, conversionFactor(TEN, june.plusMonths(3)));
    }

    @Test void deliveryUsesSecondDayAndDirtyPrice() {
        var r = analyze(request(Contract.T, .014, TEN, FIVE));
        assertEquals(parse("2026-06-16"), r.paymentDate());
        assertEquals(parse("2026-06-17"), r.deliveryEnd());
        assertEquals(29, r.financingDays());
        assertEquals("260008", r.excluded().get(0).id());
        var d = r.deliveries().get(0);
        assertEquals(.875 * 82 / 181, d.accruedSpot(), 5e-8);
        assertEquals(.875 * 111 / 181, d.accruedDelivery(), 5e-8);
        assertEquals(111.32 * .8958 + d.accruedDelivery(), d.invoice(), 1e-12);
        assertEquals(d.invoice() * 10000, d.contractInvoiceCny(), .00501);
        assertEquals((d.invoice() / d.dirtyPrice() - 1) * 365 / 29, d.impliedRepo(), 1e-12);
        assertEquals((d.fairFutures() - 111.32) * .8958, d.netBasis(), 1e-12);
    }

    @Test void couponReinvestmentAndCheapestToDeliver() {
        var b = new Bond("B", parse("2025-06-10"), parse("2035-06-10"), .018, 2, 98.);
        var r = analyze(request(Contract.T, .014, TEN, b));
        assertEquals("B", r.ctd());
        assertEquals("B", r.lowestNetBasis());
        var d = r.deliveries().get(0);
        assertEquals(.9, d.couponIncome(), 1e-12);
        assertEquals(d.dirtyPrice() * (1 + .014 * 29 / 365) - .9 * (1 + .014 * 6 / 365) - d.invoice(),
                d.netBasis(), 1e-12);
        assertEquals(0, analyze(request(Contract.T, d.impliedRepo(), b)).deliveries().get(0).netBasis(), 1e-12);
    }

    @Test void relativeReturnsAndAbsoluteBasisCanRankDifferently() {
        var start = parse("2026-05-18");
        var end = parse("2036-05-18");
        var low = new Bond("Low", start, end, .01, 2, 92.319);
        var high = new Bond("High", start, end, .05, 2, 130.573);
        var r = analyze(request(Contract.T, 0, high, low));
        assertEquals("Low", r.ctd());
        assertEquals("High", r.lowestNetBasis());
        assertEquals(-.10, r.deliveries().get(0).netBasis(), .001);
        assertEquals(-.11, r.deliveries().get(1).netBasis(), .001);
    }

    @Test void couponOnPaymentDayIsCountedOnce() {
        var bond = new Bond("June", parse("2025-06-16"), parse("2035-06-16"), .02, 2, 102.);
        var d = analyze(request(Contract.T, .014, bond)).deliveries().get(0);
        assertEquals(0, d.accruedDelivery());
        assertEquals(1, d.couponIncome());
        assertEquals(d.dirtyPrice() * (1 + .014 * 29 / 365) - 1 - d.invoice(), d.netBasis(), 1e-12);
    }

    @Test void tenorBoundariesAndNoEligibleBonds() {
        var lower = new Bond("L", parse("2025-12-01"), parse("2027-12-01"), .03, 1, 100.);
        var upper = new Bond("U", parse("2025-09-01"), parse("2028-09-01"), .03, 1, 100.);
        var outside = new Bond("X", parse("2025-09-02"), parse("2028-09-02"), .03, 1, 100.);
        var r = analyze(request(Contract.TS, .01, upper, lower, outside));
        assertEquals(2_000_000, r.face());
        assertEquals(2, r.deliveries().size());
        assertEquals("X", r.excluded().get(0).id());
        assertNull(analyze(request(Contract.TL, .01, TEN)).ctd());
        assertThrows(IllegalArgumentException.class, () -> analyze(request(Contract.T, .01, TEN, TEN)));
        assertThrows(IllegalArgumentException.class, () -> analyze(new Request(Contract.T, parse("2026-05-18"),
                parse("2026-06-15"), 110., .01, List.of(TEN))));
    }
}
