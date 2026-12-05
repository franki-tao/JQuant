package jquant.service.api.risk;

import jquant.Settings;
import jquant.indexes.Sofr;
import jquant.termstructures.YieldTermStructure;
import jquant.termstructures.yield.FlatForward;
import jquant.time.Date;
import jquant.time.Month;
import jquant.time.daycounters.Actual365Fixed;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Lightweight sanity for the DON-83 key-rate wrapper — no invented NPVs.
 */
class PiecewiseZeroSpreadedCurveTest {

    private Date savedEval;

    @BeforeEach
    void setEval() {
        savedEval = Settings.instance.evaluationDate().Date();
        Settings.instance.evaluationDate().equal(new Date(1, Month.DECEMBER, 2026));
    }

    @AfterEach
    void restoreEval() {
        Settings.instance.evaluationDate().equal(savedEval);
    }

    @Test
    void keyRateWrapperIsFiniteLocalizedAndTracksBaseMaxDate() {
        Date ref = new Date(1, Month.DECEMBER, 2026);
        FlatForward base = new FlatForward(ref, 0.035, new Actual365Fixed());
        base.enableExtrapolation();

        Sofr sofr = new Sofr();
        Date[] keys = RiskBumpHelpers.keyRateDates(base, sofr, 0);
        assertThat(keys).hasSize(RiskBumpHelpers.KEY_RATE_TENORS.size());

        YieldTermStructure bump5y = RiskBumpHelpers.zeroSpreadedAtKeyRate(
                base, keys, RiskBumpHelpers.KEY_RATE_TENORS.indexOf("5Y"), RiskBumpHelpers.BP);

        assertThat(bump5y.discount(0.0)).isEqualTo(1.0);
        assertThat(bump5y.maxDate().serialNumber()).isEqualTo(base.maxDate().serialNumber());
        assertThat(bump5y.discount(keys[0], true)).isFinite();
        assertThat(bump5y.discount(keys[keys.length - 1], true)).isFinite();

        // Localization: discount at the bumped key should differ from base;
        // a far-away short key (1M) should be much closer to base than 5Y is.
        int i5y = RiskBumpHelpers.KEY_RATE_TENORS.indexOf("5Y");
        int i1m = RiskBumpHelpers.KEY_RATE_TENORS.indexOf("1M");
        double dBase5 = base.discount(keys[i5y], true);
        double dBump5 = bump5y.discount(keys[i5y], true);
        double dBase1 = base.discount(keys[i1m], true);
        double dBump1 = bump5y.discount(keys[i1m], true);
        assertThat(Math.abs(dBump5 - dBase5)).isGreaterThan(Math.abs(dBump1 - dBase1));
        assertThat(dBump5).isLessThan(dBase5); // +1bp zero → lower DF
    }
}
