package jquant.service.api.ndf;

import jquant.time.Calendar;

import java.util.function.Supplier;

/**
 * Per-pair NDF quotation and calendar convention.
 *
 * <p>String labels only — no official currency-type ports. Local calendars are
 * built lazily so constructing the registry never touches Settings.
 */
public record NdfPairConvention(
        String pair,
        String quoteConvention,
        String quoteCurrency,
        String quoteLabel,
        String calendarName,
        String holidayCaveat,
        double pipScale,
        int displayDecimals,
        String demoPresetId,
        String demoName,
        double demoFxSpot,
        double demoContractedNdf,
        double demoMarketNdf,
        String fixSourceLabel,
        Supplier<Calendar> localCalendar) {

    public Calendar createLocalCalendar() {
        return localCalendar.get();
    }

    public String sideLabel(String side) {
        if ("BUY_USD".equals(side)) {
            return "Buy USD / sell " + quoteCurrency;
        }
        return "Sell USD / buy " + quoteCurrency;
    }

    public String formatOutright(double value) {
        return String.format("%." + displayDecimals + "f", value);
    }
}
