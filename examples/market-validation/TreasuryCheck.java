import java.time.LocalDate;
import java.util.Locale;
import jquant.Compounding;
import jquant.Settings;
import jquant.service.api.bond.BondPricingService;
import jquant.time.BusinessDayConvention;
import static jquant.service.common.QuantTypeMapper.*;

// Same CUSIP 91282CKQ3, original auction and June reopening.
// https://www.treasurydirect.gov/instit/annceresult/press/preanre/2024/R_20240508_2.pdf
// https://www.treasurydirect.gov/instit/annceresult/press/preanre/2024/R_20240611_3.pdf
class TreasuryCheck {
    public static void main(String[] args) {
        check("2024-05-15", 0.04483, "99.137260");
        check("2024-06-17", 0.04438, "99.492212");
    }

    static void check(String date, double ytm, String expected) {
        var settlement = toQuantDate(LocalDate.parse(date));
        Settings.instance.evaluationDate().equal(settlement);
        var dc = toDayCounter("ACT_ACT_ISMA");
        var freq = toFrequency("SEMIANNUAL");
        var bond = BondPricingService.fixedRateBond(
            toQuantDate(LocalDate.parse("2024-05-15")), toQuantDate(LocalDate.parse("2034-05-15")),
            freq, toCalendar("US_GOV"), dc, BusinessDayConvention.UNADJUSTED, 0, 100, 0.04375, 100);
        for (var convention : new Compounding[]{Compounding.Compounded, Compounding.SimpleThenCompounded}) {
            double price = bond.cleanPrice(ytm, dc, convention, freq, settlement);
            String actual = String.format(Locale.ROOT, "%.6f", price);
            System.out.printf("%s %s YTM clean price %s | published %s | %s%n",
                date, convention, actual, expected, actual.equals(expected) ? "PASS" : "DIFF");
            if (convention == Compounding.SimpleThenCompounded && !actual.equals(expected))
                throw new AssertionError("Treasury yield pricing mismatch on " + date);
        }
    }
}
