package jquant.instruments;

import jquant.PricingEngine;
import jquant.Protection;
import jquant.Settings;
import jquant.time.BusinessDayConvention;
import jquant.time.Calendar;
import jquant.time.Date;
import jquant.time.DateGenerationRule;
import jquant.time.DayCounter;
import jquant.time.Period;
import jquant.time.Schedule;
import jquant.time.TimeUnit;
import jquant.time.calendars.WeekendsOnly;
import jquant.time.daycounters.Actual360;

/**
 * Helper class to instantiate standard market CDS.
 *
 * <p>Port of {@code ql/instruments/makecds.hpp/.cpp}. The official implicit
 * conversion operators are replaced by {@link #makeCds()}.
 *
 * <p>https://github.com/lballabio/QuantLib/blob/master/ql/instruments/makecds.hpp
 */
public class MakeCreditDefaultSwap {
    private final Period tenor_;
    private final Date termDate_;
    private final Schedule schedule_;
    private final double runningSpread_;

    private Protection.Side side_ = Protection.Side.Buyer;
    private double nominal_ = 1.0;
    private double upfrontRate_ = 0.0;
    private Period couponTenor_ = new Period(3, TimeUnit.MONTHS);
    private DateGenerationRule rule_ = DateGenerationRule.CDS;
    private BusinessDayConvention convention_ = BusinessDayConvention.FOLLOWING;
    private DayCounter dayCounter_ = new Actual360();
    private boolean settlesAccrual_ = true;
    private boolean paysAtDefaultTime_ = true;
    private Date protectionStart_ = new Date();
    private Date upfrontDate_ = new Date();
    private Claim claim_ = null;
    private DayCounter lastPeriodDayCounter_ = new Actual360(true);
    private boolean rebatesAccrual_ = true;
    private Date tradeDate_ = new Date();
    private int cashSettlementDays_ = 3;

    private PricingEngine engine_ = null;

    public MakeCreditDefaultSwap(Period tenor, double runningSpread) {
        tenor_ = tenor;
        termDate_ = null;
        schedule_ = null;
        runningSpread_ = runningSpread;
    }

    public MakeCreditDefaultSwap(Date termDate, double runningSpread) {
        tenor_ = null;
        termDate_ = termDate;
        schedule_ = null;
        runningSpread_ = runningSpread;
    }

    public MakeCreditDefaultSwap(Schedule schedule, double runningSpread) {
        tenor_ = null;
        termDate_ = null;
        schedule_ = schedule;
        runningSpread_ = runningSpread;
    }

    /** Replacement for the official conversion operator. */
    public CreditDefaultSwap makeCds() {
        Date tradeDate = tradeDate_ != null && tradeDate_.serialNumber() != 0
                ? tradeDate_ : Settings.instance.evaluationDate().Date();
        Date upfrontDate = upfrontDate_ != null && upfrontDate_.serialNumber() != 0
                ? upfrontDate_
                : new WeekendsOnly().advance(tradeDate, cashSettlementDays_,
                TimeUnit.DAYS);

        Date protectionStart = protectionStart_;
        if (protectionStart == null || protectionStart.serialNumber() == 0) {
            if (schedule_ != null) {
                protectionStart = schedule_.date(0);
            } else {
                if (rule_ == DateGenerationRule.CDS2015
                        || rule_ == DateGenerationRule.CDS) {
                    protectionStart = tradeDate;
                } else {
                    protectionStart = tradeDate.add(1);
                }
            }
        }

        // schedule, tenor and term date come from different constructors;
        // exactly one of them is not null.
        Schedule schedule;
        if (schedule_ != null) {
            schedule = schedule_;
        } else {
            Date end;
            if (tenor_ != null) {
                if (rule_ == DateGenerationRule.CDS2015
                        || rule_ == DateGenerationRule.CDS
                        || rule_ == DateGenerationRule.OLD_CDS) {
                    end = CreditDefaultSwap.cdsMaturity(tradeDate, tenor_, rule_);
                } else {
                    end = tradeDate.add(tenor_);
                }
            } else {
                end = termDate_;
            }

            schedule = new Schedule(protectionStart, end, couponTenor_,
                    new WeekendsOnly(), convention_,
                    BusinessDayConvention.UNADJUSTED, rule_, false,
                    new Date(), new Date());
        }

        CreditDefaultSwap cds = new CreditDefaultSwap(side_, nominal_,
                upfrontRate_, runningSpread_, schedule, convention_,
                dayCounter_, settlesAccrual_, paysAtDefaultTime_,
                protectionStart, upfrontDate, claim_, lastPeriodDayCounter_,
                rebatesAccrual_, tradeDate, cashSettlementDays_);

        cds.setPricingEngine(engine_);
        return cds;
    }

    public MakeCreditDefaultSwap withSide(Protection.Side side) {
        side_ = side;
        return this;
    }

    public MakeCreditDefaultSwap withNominal(double nominal) {
        nominal_ = nominal;
        return this;
    }

    public MakeCreditDefaultSwap withUpfrontRate(double upfrontRate) {
        upfrontRate_ = upfrontRate;
        return this;
    }

    public MakeCreditDefaultSwap withCouponTenor(Period couponTenor) {
        couponTenor_ = couponTenor;
        return this;
    }

    public MakeCreditDefaultSwap withDateGenerationRule(DateGenerationRule rule) {
        rule_ = rule;
        return this;
    }

    public MakeCreditDefaultSwap withConvention(BusinessDayConvention convention) {
        convention_ = convention;
        return this;
    }

    public MakeCreditDefaultSwap withDayCounter(DayCounter dayCounter) {
        dayCounter_ = dayCounter;
        return this;
    }

    public MakeCreditDefaultSwap settleAccrual(boolean b) {
        settlesAccrual_ = b;
        return this;
    }

    public MakeCreditDefaultSwap payAtDefaultTime(boolean b) {
        paysAtDefaultTime_ = b;
        return this;
    }

    public MakeCreditDefaultSwap withProtectionStart(Date d) {
        protectionStart_ = d;
        return this;
    }

    public MakeCreditDefaultSwap withUpfrontDate(Date d) {
        upfrontDate_ = d;
        return this;
    }

    public MakeCreditDefaultSwap withClaim(Claim claim) {
        claim_ = claim;
        return this;
    }

    public MakeCreditDefaultSwap withLastPeriodDayCounter(
            DayCounter lastPeriodDayCounter) {
        lastPeriodDayCounter_ = lastPeriodDayCounter;
        return this;
    }

    public MakeCreditDefaultSwap rebateAccrual(boolean b) {
        rebatesAccrual_ = b;
        return this;
    }

    public MakeCreditDefaultSwap withTradeDate(Date tradeDate) {
        tradeDate_ = tradeDate;
        return this;
    }

    public MakeCreditDefaultSwap withCashSettlementDays(int cashSettlementDays) {
        cashSettlementDays_ = cashSettlementDays;
        return this;
    }

    public MakeCreditDefaultSwap withPricingEngine(PricingEngine engine) {
        engine_ = engine;
        return this;
    }
}
