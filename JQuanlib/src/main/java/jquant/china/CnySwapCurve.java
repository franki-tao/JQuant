package jquant.china;

import jquant.math.Function;
import jquant.math.solvers1d.Brent;
import jquant.termstructures.yield.DiscountCurve;
import jquant.time.BusinessDayConvention;
import jquant.time.Date;
import jquant.time.TimeUnit;
import jquant.time.calendars.China;
import jquant.time.daycounters.Actual365Fixed;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToDoubleFunction;

import static jquant.china.ChinaDates.*;

/**
 * Spot-normalized CNY par IRS curve. Rates are decimals. Projection and discounting
 * share one log-linear DF curve, so compounded projected resets telescope to
 * D(start) - D(end). No historical fixings or payment lag.
 */
public final class CnySwapCurve {
    public enum Index { FR007, SHIBOR_3M }
    public record Quote(int months, Double rate) {}
    public record Node(int months, LocalDate maturity, double parRate, double discount,
                       double zeroRate, double intervalForward, double errorBp) {}
    public record Report(Index index, LocalDate tradeDate, LocalDate spot, int forwardBasis,
                         int holidaysThrough, List<Node> nodes) {}

    private final DiscountCurve curve;
    private final Report report;

    private CnySwapCurve(DiscountCurve curve, Report report) {
        this.curve = curve;
        this.report = report;
    }

    public DiscountCurve termStructure() { return curve; }
    public Report report() { return report; }
    public double discount(LocalDate d) {
        if (d == null || d.isBefore(report.spot()) || d.isAfter(local(curve.maxDate())))
            throw new IllegalArgumentException("Date outside calibrated curve");
        return curve.discount(date(d));
    }

    public static CnySwapCurve bootstrap(LocalDate tradeDate, Index index, List<Quote> quotes) {
        China ib = new China(China.Market.IB);
        checkBusinessDay(ib, tradeDate, "tradeDate");
        if (index == null || quotes == null || quotes.isEmpty() || quotes.size() > 121)
            throw new IllegalArgumentException("Expected an index and 1–121 par quotes");
        Date start = ib.advance(date(tradeDate), 1, TimeUnit.DAYS);
        LocalDate spot = local(start);
        int basis = index == Index.FR007 ? 365 : 360;
        List<Date> dates = new ArrayList<>(List.of(start));
        List<Double> dfs = new ArrayList<>(List.of(1.0));
        List<Node> nodes = new ArrayList<>();
        DiscountCurve known = null;
        for (Quote q : quotes) {
            if (q == null || q.rate() == null || !Double.isFinite(q.rate()) || Math.abs(q.rate()) >= 1)
                throw new IllegalArgumentException("Expected decimal par rates between -1 and 1");
            int months = q.months();
            boolean regular = months > 0 && months <= 360 && months % 3 == 0;
            if ((!regular && months != 1) || (index == Index.SHIBOR_3M && months < 6))
                throw new IllegalArgumentException("Use quarterly tenors through 30Y, FR007 also allows 1M, Shibor starts at 6M");
            List<Date> payments = new ArrayList<>();
            for (int m = Math.min(3, months); m <= months; m += 3)
                payments.add(ib.adjust(date(spot.plusMonths(m)), BusinessDayConvention.MODIFIED_FOLLOWING));
            Date end = payments.get(payments.size() - 1);
            Date last = dates.get(dates.size() - 1);
            double previous = dfs.get(dfs.size() - 1);
            int days = end.serialNumber() - last.serialNumber();
            if (days <= 0) throw new IllegalArgumentException("Quote tenors must be strictly increasing");

            // Solve for the change in log DF. Intermediate payments in a sparse
            // segment move with the unknown endpoint during every solver iteration.
            DiscountCurve prior = known;
            Function residual = logChange -> {
                double annuity = annuity(start, payments, d -> {
                    int offset = d.serialNumber() - last.serialNumber();
                    return offset <= 0 ? prior.discount(d) : previous * Math.exp(logChange * offset / days);
                });
                return previous * Math.exp(logChange) + q.rate() * annuity - 1;
            };
            if (residual.value(-40) >= 0 || residual.value(40) <= 0)
                throw new IllegalArgumentException("No positive discount solution at " + months + "M");
            double change = new Brent().solve(residual, 1e-14, 0, -40, 40);
            double df = previous * Math.exp(change);
            dates.add(end);
            dfs.add(df);
            known = new DiscountCurve(dates, dfs, new Actual365Fixed());
            double repriced = (1 - known.discount(end)) / annuity(start, payments, known::discount);
            double error = (repriced - q.rate()) * 10000;
            if (!Double.isFinite(error) || Math.abs(error) > 1e-6)
                throw new IllegalArgumentException("Repricing failed at " + months + "M");
            nodes.add(new Node(months, local(end), q.rate(), df,
                    -Math.log(df) * 365 / (end.serialNumber() - start.serialNumber()),
                    (previous / df - 1) * basis / days, error));
        }
        return new CnySwapCurve(known, new Report(index, tradeDate, spot, basis, LAST_HOLIDAY_YEAR, List.copyOf(nodes)));
    }

    private static double annuity(Date start, List<Date> payments, ToDoubleFunction<Date> discount) {
        double sum = 0;
        Date previous = start;
        for (Date payment : payments) {
            sum += (payment.serialNumber() - previous.serialNumber()) / 365.0 * discount.applyAsDouble(payment);
            previous = payment;
        }
        return sum;
    }
}
