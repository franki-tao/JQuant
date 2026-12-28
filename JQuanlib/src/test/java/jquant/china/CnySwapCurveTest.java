package jquant.china;

import jquant.time.calendars.China;
import org.junit.jupiter.api.Test;

import java.util.List;

import static java.time.LocalDate.parse;
import static jquant.china.CnySwapCurve.*;
import static org.junit.jupiter.api.Assertions.*;

class CnySwapCurveTest {
    @Test void interbankWorkingWeekendAndOneMonthSwap() {
        var curve = bootstrap(parse("2025-12-31"), Index.FR007, List.of(new Quote(1, .02)));
        var spot = parse("2026-01-04");
        assertEquals(spot, curve.report().spot());
        assertFalse(new China(China.Market.SSE).isBusinessDay(ChinaDates.date(spot)));
        assertEquals(1, curve.discount(spot));
        assertEquals(1 / (1 + .02 * 31 / 365), curve.discount(parse("2026-02-04")), 1e-12);
        assertEquals(.02, curve.report().nodes().get(0).intervalForward(), 1e-12);
    }

    @Test void shiborFixedLegUses365AndForwardsUse360() {
        var curve = bootstrap(parse("2026-05-18"), Index.SHIBOR_3M,
                List.of(new Quote(6, .017), new Quote(24, .018), new Quote(360, .022)));
        double d1 = curve.discount(parse("2026-08-19"));
        double d2 = curve.discount(parse("2026-11-19"));
        assertEquals(Math.sqrt(d2), d1, 1e-12);
        assertEquals(1 - d2, .017 * (92 * d1 + 92 * d2) / 365, 1e-12);
        assertEquals((1 / d2 - 1) * 360 / 184, curve.report().nodes().get(0).intervalForward(), 1e-12);
        for (var node : curve.report().nodes()) {
            assertEquals(0, node.errorBp(), 1e-7);
            assertEquals(node.discount(), curve.termStructure().discount(ChinaDates.date(node.maturity())), 1e-12);
        }
    }

    @Test void modifiedFollowingAndNegativeRates() {
        var curve = bootstrap(parse("2026-04-29"), Index.FR007, List.of(new Quote(1, -.002), new Quote(3, .0)));
        assertEquals(parse("2026-05-29"), curve.report().nodes().get(0).maturity());
        assertTrue(curve.report().nodes().get(0).discount() > 1);
        assertEquals(1, curve.report().nodes().get(1).discount(), 1e-12);
    }

    @Test void rejectsInvalidQuotesAndClosedMarkets() {
        var d = parse("2026-05-18");
        var q = new Quote(3, .01);
        assertThrows(IllegalArgumentException.class, () -> bootstrap(d, Index.SHIBOR_3M, List.of(q)));
        assertThrows(IllegalArgumentException.class, () -> bootstrap(d, Index.FR007, List.of(q, q)));
        assertThrows(IllegalArgumentException.class, () -> bootstrap(d, Index.FR007, List.of(new Quote(6, Double.NaN))));
        assertThrows(IllegalArgumentException.class, () -> bootstrap(parse("2026-02-17"), Index.FR007, List.of(q)));
    }
}
