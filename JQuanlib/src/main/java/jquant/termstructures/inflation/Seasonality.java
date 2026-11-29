package jquant.termstructures.inflation;

import jquant.time.Date;
import jquant.time.DayCounter;
import jquant.time.Frequency;
import jquant.time.Period;
import jquant.time.TimeUnit;
import jquant.time.TimeUtils;

import java.util.ArrayList;
import java.util.List;

import static jquant.math.CommonUtil.QL_FAIL;
import static jquant.math.CommonUtil.QL_REQUIRE;
import static jquant.time.TimeUnit.DAYS;
import static jquant.time.TimeUnit.MONTHS;
import static jquant.time.TimeUnit.WEEKS;
import static jquant.time.TimeUnit.YEARS;

/**
 * A transformation of an existing inflation swap rate.
 *
 * <p>Port of {@code ql/termstructures/inflation/seasonality.hpp/.cpp}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflation/seasonality.hpp
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/termstructures/inflation/seasonality.cpp
 */
public abstract class Seasonality {

    public abstract double correctZeroRate(Date d, double r, InflationTermStructure iTS);

    public abstract double correctYoYRate(Date d, double r, InflationTermStructure iTS);

    /**
     * It is possible for multi-year seasonalities to be inconsistent with
     * the inflation term structure they are given to.  This method enables
     * testing - but programmers are not required to implement it.
     */
    public boolean isConsistent(InflationTermStructure iTS) {
        return true;
    }
}
