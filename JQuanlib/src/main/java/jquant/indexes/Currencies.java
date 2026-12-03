package jquant.indexes;

import jquant.Currency;
import jquant.math.ClosestRounding;
import jquant.math.Rounding;

import java.util.Set;

/**
 * Currency definitions used by the indexes in this package, mirroring
 * QuantLib's {@code ql/currencies/america.hpp}.
 */
public final class Currencies {
    private Currencies() {
    }

    public static Currency usd() {
        return new Currency("U.S. dollar", "USD", 840, "$", "¢", 100,
                new Rounding(), new Currency(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/oceania.cpp
    public static Currency aud() {
        return new Currency("Australian dollar", "AUD", 36, "A$", "", 100,
                new Rounding(), new Currency(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/oceania.cpp
    public static Currency nzd() {
        return new Currency("New Zealand dollar", "NZD", 554, "NZ$", "", 100,
                new Rounding(), new Currency(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency gbp() {
        return new Currency("British pound sterling", "GBP", 826, "£", "p", 100,
                new Rounding(), new Currency(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency eur() {
        return new Currency("European Euro", "EUR", 978, "", "", 100,
                new ClosestRounding(2, 5), new Currency(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/america.cpp
    public static Currency cad() {
        return new Currency("Canadian dollar", "CAD", 124, "Can$", "", 100,
                new Rounding(), new Currency(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency chf() {
        return new Currency("Swiss franc", "CHF", 756, "SwF", "", 100,
                new Rounding(), new Currency(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency dkk() {
        return new Currency("Danish krone", "DKK", 208, "Dkr", "", 100,
                new Rounding(), new Currency(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency sek() {
        return new Currency("Swedish krona", "SEK", 752, "kr", "", 100,
                new Rounding(), new Currency(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/asia.cpp
    public static Currency jpy() {
        return new Currency("Japanese yen", "JPY", 392, "¥", "", 100,
                new Rounding(), new Currency(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/asia.cpp
    public static Currency krw() {
        return new Currency("South-Korean won", "KRW", 410, "W", "", 100,
                new Rounding(), new Currency(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/asia.cpp
    public static Currency sgd() {
        return new Currency("Singapore dollar", "SGD", 702, "S$", "", 100,
                new Rounding(), new Currency(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/asia.cpp
    public static Currency twd() {
        return new Currency("Taiwan dollar", "TWD", 901, "NT$", "", 100,
                new Rounding(), new Currency(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency itl() {
        return new Currency("Italian lira", "ITL", 380, "L", "", 1,
                new Rounding(), eur(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency tryCurrency() {
        return new Currency("New Turkish lira", "TRY", 949, "YTL", "", 100,
                new Rounding(), new Currency(), Set.of());
    }

    // Currencies obsoleted by the Euro, and other obsolete currencies, as
    // defined by the official ExchangeRateManager::addKnownRates().

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency ats() {
        return new Currency("Austrian shilling", "ATS", 40, "", "", 100,
                new Rounding(), eur(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency bef() {
        return new Currency("Belgian franc", "BEF", 56, "", "", 1,
                new Rounding(), eur(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency dem() {
        return new Currency("Deutsche mark", "DEM", 276, "DM", "", 100,
                new Rounding(), eur(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency esp() {
        return new Currency("Spanish peseta", "ESP", 724, "Pta", "", 100,
                new Rounding(), eur(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency fim() {
        return new Currency("Finnish markka", "FIM", 246, "mk", "", 100,
                new Rounding(), eur(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency frf() {
        return new Currency("French franc", "FRF", 250, "", "", 100,
                new Rounding(), eur(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency grd() {
        return new Currency("Greek drachma", "GRD", 300, "", "", 100,
                new Rounding(), eur(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency iep() {
        return new Currency("Irish punt", "IEP", 372, "", "", 100,
                new Rounding(), eur(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency luf() {
        return new Currency("Luxembourg franc", "LUF", 442, "F", "", 100,
                new Rounding(), eur(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency nlg() {
        return new Currency("Dutch guilder", "NLG", 528, "f", "", 100,
                new Rounding(), eur(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency pte() {
        return new Currency("Portuguese escudo", "PTE", 620, "Esc", "", 100,
                new Rounding(), eur(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency trl() {
        return new Currency("Turkish lira", "TRL", 792, "TL", "", 100,
                new Rounding(), new Currency(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency rol() {
        return new Currency("Romanian leu", "ROL", 642, "L", "", 100,
                new Rounding(), new Currency(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/europe.cpp
    public static Currency ron() {
        return new Currency("Romanian new leu", "RON", 946, "L", "", 100,
                new Rounding(), new Currency(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/america.cpp
    public static Currency pen() {
        return new Currency("Peruvian nuevo sol", "PEN", 604, "S/.", "", 100,
                new Rounding(), new Currency(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/america.cpp
    public static Currency pei() {
        return new Currency("Peruvian inti", "PEI", 998, "I/.", "", 100,
                new Rounding(), new Currency(), Set.of());
    }

    // https://github.com/lballabio/QuantLib/blob/master/ql/currencies/america.cpp
    public static Currency peh() {
        return new Currency("Peruvian sol", "PEH", 999, "S./", "", 100,
                new Rounding(), new Currency(), Set.of());
    }
}
