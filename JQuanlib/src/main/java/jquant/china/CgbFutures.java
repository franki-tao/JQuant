package jquant.china;

import jquant.time.TimeUnit;
import jquant.time.calendars.China;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static java.time.temporal.ChronoUnit.DAYS;
import static java.time.temporal.ChronoUnit.MONTHS;
import static jquant.china.ChinaDates.*;

/** CFFEX-style physical delivery analysis for regular fixed-coupon book-entry CGBs. */
public final class CgbFutures {
    private CgbFutures() {}

    public enum Contract {
        TS(2_000_000, 5, 18, 27),
        TF(1_000_000, 7, 48, 63),
        T(1_000_000, 10, 78, null),
        TL(1_000_000, 30, 300, null);

        public final int face;
        private final int maxOriginalYears;
        private final int minMonths;
        private final Integer maxMonths;

        Contract(int face, int maxOriginalYears, int minMonths, Integer maxMonths) {
            this.face = face;
            this.maxOriginalYears = maxOriginalYears;
            this.minMonths = minMonths;
            this.maxMonths = maxMonths;
        }

        private String exclusion(Bond bond, LocalDate first) {
            if (bond.maturity.isAfter(bond.issueDate.plusYears(maxOriginalYears)))
                return "Original term exceeds " + maxOriginalYears + " years";
            if (bond.maturity.isBefore(first.plusMonths(minMonths)))
                return "Remaining term below " + minMonths + " months";
            if (maxMonths != null && bond.maturity.isAfter(first.plusMonths(maxMonths)))
                return "Remaining term exceeds " + maxMonths + " months";
            return null;
        }
    }

    /** issueDate is the original interest accrual start, also for reopened bonds. */
    public record Bond(String id, LocalDate issueDate, LocalDate maturity, Double coupon,
                       int frequency, Double cleanPrice) {
        public Bond {
            if (id == null || id.isBlank() || id.length() > 64 || issueDate == null || maturity == null
                    || !issueDate.isBefore(maturity) || (frequency != 1 && frequency != 2)
                    || coupon == null || !(coupon > 0 && coupon < 1)
                    || cleanPrice == null || !(cleanPrice > 0 && cleanPrice < 1000))
                throw new IllegalArgumentException("Expected bond ID, dates, decimal coupon, frequency 1 or 2 and clean price");
            id = id.strip();
            long months = MONTHS.between(YearMonth.from(issueDate), YearMonth.from(maturity));
            if (months == 0 || months % (12 / frequency) != 0 || !issueDate.plusMonths(months).equals(maturity))
                throw new IllegalArgumentException(id + " requires a regular coupon schedule");
        }

        private double payment() { return 100 * coupon / frequency; }

        private LocalDate couponDate(int periodsBeforeMaturity) {
            // Preserve the original day of month when February has clipped the maturity date.
            long months = MONTHS.between(YearMonth.from(issueDate), YearMonth.from(maturity));
            return issueDate.plusMonths(months - periodsBeforeMaturity * (12L / frequency));
        }
    }

    public record Request(Contract contract, LocalDate settlement, LocalDate matchingDate,
                          Double futuresPrice, Double repoRate, List<Bond> basket) {}
    public record Excluded(String id, String reason) {}
    public record Delivery(String id, double conversionFactor, double accruedSpot, double accruedDelivery,
                           double dirtyPrice, double invoice, double contractInvoiceCny, double couponIncome,
                           double carry, double grossBasis, double netBasis, double impliedRepo, double fairFutures) {}
    public record Report(Contract contract, int face, LocalDate lastTradingDay, LocalDate paymentDate,
                         LocalDate deliveryEnd, long financingDays, int holidaysThrough, String ctd,
                         String lowestNetBasis, List<Delivery> deliveries, List<Excluded> excluded) {}

    /** Price per unit face at 3% nominal, using whole calendar months and four-place rounding. */
    public static double conversionFactor(Bond bond, YearMonth deliveryMonth) {
        long months = MONTHS.between(deliveryMonth, YearMonth.from(bond.maturity));
        if (months <= 0) throw new IllegalArgumentException("Maturity must follow the delivery month");
        int f = bond.frequency;
        int period = 12 / f;
        long n = (months + period - 1) / period;
        double fraction = (months - (n - 1) * period) / (double) period;
        double c = bond.coupon;
        double r = 0.03;
        double base = 1 + r / f;
        double value = (c / f + c / r + (1 - c / r) * Math.pow(base, 1 - n))
                * Math.pow(base, -fraction) - c / f * (1 - fraction);
        return round(value, 4);
    }

    public static Report analyze(Request input) {
        if (input == null || input.contract == null || input.basket == null
                || input.basket.isEmpty() || input.basket.size() > 500
                || input.futuresPrice == null || !(input.futuresPrice > 0 && input.futuresPrice < 1000)
                || input.repoRate == null || !(Math.abs(input.repoRate) < 1))
            throw new IllegalArgumentException("Expected contract, 1–500 bonds, futures price and decimal repo rate");
        China exchange = new China(China.Market.SSE);
        checkBusinessDay(exchange, input.matchingDate, "matchingDate");
        checkBusinessDay(new China(China.Market.IB), input.settlement, "settlement");
        LocalDate first = input.matchingDate.withDayOfMonth(1);
        LocalDate friday = first.with(TemporalAdjusters.dayOfWeekInMonth(2, DayOfWeek.FRIDAY));
        LocalDate lastTrade = local(exchange.adjust(date(friday)));
        if (first.getMonthValue() % 3 != 0 || input.matchingDate.isAfter(lastTrade)
                || input.settlement.isAfter(input.matchingDate))
            throw new IllegalArgumentException("Match in Mar/Jun/Sep/Dec between cash settlement and last trading day");
        LocalDate payment = local(exchange.advance(date(input.matchingDate), 2, TimeUnit.DAYS));
        LocalDate end = local(exchange.advance(date(input.matchingDate), 3, TimeUnit.DAYS));
        long days = DAYS.between(input.settlement, payment);
        List<Delivery> rows = new ArrayList<>();
        List<Excluded> excluded = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (Bond bond : input.basket) {
            if (bond == null || !ids.add(bond.id))
                throw new IllegalArgumentException("Expected unique non-null bonds");
            String reason = input.contract.exclusion(bond, first);
            if (bond.issueDate.isAfter(input.settlement)) reason = "Not issued at settlement";
            if (reason != null) excluded.add(new Excluded(bond.id, reason));
            else rows.add(price(input, bond, payment, days));
        }
        rows.sort(Comparator.comparingDouble(Delivery::impliedRepo).reversed().thenComparing(Delivery::id));
        String cheapest = rows.stream().min(Comparator.comparingDouble(Delivery::netBasis))
                .map(Delivery::id).orElse(null);
        return new Report(input.contract, input.contract.face, lastTrade, payment, end, days, LAST_HOLIDAY_YEAR,
                rows.isEmpty() ? null : rows.get(0).id, cheapest, List.copyOf(rows), List.copyOf(excluded));
    }

    private static Delivery price(Request input, Bond bond, LocalDate payment, long days) {
        double cf = conversionFactor(bond, YearMonth.from(input.matchingDate));
        double spotAi = accrued(bond, input.settlement);
        double deliveryAi = accrued(bond, payment);
        double dirty = bond.cleanPrice + spotAi;
        BigDecimal cash = BigDecimal.valueOf(input.futuresPrice).multiply(BigDecimal.valueOf(cf))
                .add(BigDecimal.valueOf(deliveryAi));
        double invoice = cash.doubleValue();
        double perContract = cash.multiply(BigDecimal.valueOf(input.contract.face / 100))
                .setScale(2, RoundingMode.HALF_UP).doubleValue();

        // Reinvest each interim coupon at the same simple rate used for funding.
        double income = 0;
        double couponYears = 0;
        for (int i = 1; ; i++) {
            LocalDate couponDate = bond.couponDate(i);
            if (!couponDate.isAfter(input.settlement)) break;
            if (!couponDate.isAfter(payment)) {
                income += bond.payment();
                couponYears += bond.payment() * DAYS.between(couponDate, payment) / 365.0;
            }
        }
        double exposure = dirty * days / 365.0 - couponYears;
        if (exposure <= 0) throw new IllegalArgumentException(bond.id + " has non-positive financing exposure");
        double irr = (invoice + income - dirty) / exposure;
        double carry = deliveryAi - spotAi + income - input.repoRate * exposure;
        double gross = bond.cleanPrice - input.futuresPrice * cf;
        double fair = (bond.cleanPrice - carry) / cf;
        return new Delivery(bond.id, cf, spotAi, deliveryAi, dirty, invoice,
                perContract, income, carry, gross, gross - carry, irr, fair);
    }

    private static double accrued(Bond bond, LocalDate d) {
        LocalDate next = bond.maturity;
        for (int i = 1; ; i++) {
            LocalDate previous = bond.couponDate(i);
            if (!previous.isAfter(d)) {
                return BigDecimal.valueOf(bond.coupon).movePointRight(2)
                        .multiply(BigDecimal.valueOf(DAYS.between(previous, d)))
                        .divide(BigDecimal.valueOf(bond.frequency * DAYS.between(previous, next)),
                                7, RoundingMode.HALF_UP).doubleValue();
            }
            next = previous;
        }
    }

    private static double round(double value, int places) {
        return BigDecimal.valueOf(value).setScale(places, RoundingMode.HALF_UP).doubleValue();
    }
}
