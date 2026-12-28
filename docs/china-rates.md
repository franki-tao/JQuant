# China desk

Open **China → CNY Swap Curves** or **China → CGB Futures**. Loading an example replaces the form with illustrative data and runs it. Editing an input clears the previous report. The forms show rates in percent. Java and REST use decimals, so 1.75% is `0.0175`. All bond and futures prices are per CNY 100 face unless a field explicitly gives currency per contract.

These tools run independently of the USD/EUR portfolio snapshot. Supply your own market data, including the eligible bond universe and financing quote. The examples carry no live prices.

## REST quick start

Run the service and use PowerShell with its base URL.

```powershell
$base = 'http://localhost:8080/api/v1/china'
$curve = Invoke-RestMethod "$base/curves/example?index=FR007"
$curve.quotes[0].rate = 0.0145
$calibrated = Invoke-RestMethod "$base/curves/bootstrap" -Method Post -ContentType 'application/json' -Body ($curve | ConvertTo-Json -Depth 5)
$calibrated.nodes | Format-Table

$basket = Invoke-RestMethod "$base/futures/example?contract=T"
$basket.repoRate = 0.015
$result = Invoke-RestMethod "$base/futures/analyze" -Method Post -ContentType 'application/json' -Body ($basket | ConvertTo-Json -Depth 5)
$result.deliveries | Format-Table
$result.excluded
```

A complete request can also be sent directly to either POST endpoint. The two GET examples return the corresponding request schemas with values. Change `index` to `SHIBOR_3M` or `contract` to `TS`, `TF` or `TL` for other examples.

## CNY par swap curves

Java callers use `jquant.china.CnySwapCurve.bootstrap(tradeDate, index, quotes)`. Call `termStructure()` for a JQuanlib `DiscountCurve`, `discount(LocalDate)` within the calibrated range, or `report()` for the pillar table.

- Enter increasing maturities in months, up to 360. Quarterly multiples are supported. FR007 also accepts 1M. Shibor 3M starts at 6M. The [CFETS standard swap specifications, pages 6–7](https://www.chinamoney.com.cn/dqs/cm-s-notice-query/fileDownLoad.do?contentId=2874855&mode=open&priority=0#page=6) list the standard market tenors. Other quarterly tenors allow user scenarios.
- Spot is one China interbank business day after trade. Set D(spot) = 1. Fixed payments are quarterly ACT/365 with modified following, with one payment for 1M. Each date rolls from the original spot anchor.
- Projection and discounting use the same curve. Forward-implied compounded FR007 resets or simple Shibor resets telescope over each accrual period. Solve `par × sum(accrual × DF) = 1 − final DF` sequentially with Brent, interpolating log discounts even for intermediate payments inside the segment being solved. The model omits observed first fixings, payment lags, independent collateral discounting and historical resets.
- `zeroRate` uses continuous ACT/365. `intervalForward` is a simple rate from the prior pillar (initially spot) with ACT/365 for FR007 and ACT/360 for Shibor. Its tenor equals the interval between nodes. `errorBp` is the repriced par rate minus the quote in basis points. A residual above 0.000001 bp in magnitude fails calibration.

## Government bond futures

Java callers use `jquant.china.CgbFutures.analyze(request)` and `conversionFactor(bond, deliveryMonth)`. Provide regular fixed-rate book-entry government bonds. Use the original accrual start as `issueDate`, including for reopened issues, with one or two coupons per year. Check the exchange list for listing status, additions and removals. The engine screens [contract tenor limits](https://futures.cmschina.com/plat_files/upload/png_upload/20240311/202403111710135189153.pdf#page=1) as of the first calendar day of the matching month.

| Contract | Face CNY | Maximum original years | Remaining months |
| --- | ---: | ---: | --- |
| TS | 2,000,000 | 5 | 18–27 |
| TF | 1,000,000 | 7 | 48–63 |
| T | 1,000,000 | 10 | ≥78 |
| TL | 1,000,000 | 30 | ≥300 |

The matching date selects the delivery month (March, June, September or December). Enter a trading day through the second Friday, rolled forward if closed. The [delivery process](https://www.shcifco.com/Index/businessinfo/id/465) uses the next three trading days. Cash payment and accrued interest use day two. The model uses the SSE calendar as a trading-day proxy and the IB calendar for cash settlement. Check actual exchange notices for exceptions. Both calendars contain year-specific holiday data through **2026**. Later schedules are provisional.

- The [conversion factor](https://www.e-cffex.com.cn/web/guozhaiqh1/20200805/2088.html) uses whole months, 3% nominal yield and four decimals. Accrued interest uses actual days in the coupon period and seven decimals. Invoice per 100 equals futures price times factor plus accrued interest on payment day. The per-contract invoice rounds to cents.
- Coupons in (cash settlement, payment day] accrue to the holder on their unadjusted dates. The calculation ignores registration cutoffs, delayed coupon transfers, fees, margins and delivery options. For a chosen matching date it assumes a flat ACT/365 simple repo rate for both financing and coupon reinvestment.
- Financing exposure equals dirty price times holding years less each coupon times its reinvestment years. IRR equals (invoice + coupons − dirty price) divided by exposure. Gross basis equals clean price minus futures price times factor. Net basis equals gross basis minus carry, or equivalently (repo rate − IRR) times exposure. Fair futures is the price that makes net basis zero for that bond.
- `ctd` selects maximum IRR. `lowestNetBasis` selects the smallest signed net basis, including negative values. These rankings can differ with different financing exposures. If all bonds fail the screen, both identifiers are null and `excluded` lists the reasons.

Regression tests use [260005 terms](https://zwgls.mof.gov.cn/ywgg/202604/t20260401_3986752.htm) and [published T factors](https://www.hicend.com/Pc/CustomerService/jygg/14909) for March, June and September 2026, plus [260008 terms](https://zwgls.mof.gov.cn/ywgg/202605/t20260522_3990421.htm) and [published TF factors](https://www.eastmoneyfutures.com/pages/news-detail.html?channelID=936&newscode=202604173708946979) for June, September and December 2026.
