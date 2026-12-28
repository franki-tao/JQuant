# Market snapshots and portfolio risk

Open **Risk → Portfolio Risk** at `/risk/portfolio`. The demo uses the workbench's dated USD SOFR and EUR ESTR presets, a USD fixed-rate bond, two overnight swaps, an FX forward and a European FX call. All quotes are illustrative.

## Run and replay

1. Select **Run portfolio**. The five demo trades on 2026-12-01 give USD 1,052,639.29 of reporting NPV, rounded for display.
2. Select **Rebuild per quote** and run again. Select `QUOTE:USD:5Y` in the scenario menu or click the corresponding curve bar. The example's change in USD NPV is about +6.98. Compare this with `KEY:USD:5Y`, which moves a zero yield.
3. Change the signed units or reporting currency and rerun. **Use session curves** copies both curves from Yield Curves only when their dates match. It retains the current spot, volatility, historical fixings and contracted dates. Review those inputs before running a different as-of date.
4. Use **Save JSON** to keep the complete request, including the market inputs. Paste a saved request into **Edit / replay**, select **Apply JSON**, then run it. This also lets you edit contracts, books, curves and stress definitions.

## REST API

| Method and path | Result |
|---|---|
| GET `/api/v1/portfolios/example` | A ready-to-run request with an inline snapshot |
| POST `/api/v1/market/snapshots` | Validate and bootstrap a snapshot, return its ID and inputs |
| GET `/api/v1/market/snapshots/{id}` | Retrieve recent market inputs. Unknown IDs return 404 |
| POST `/api/v1/portfolios/risk` | Return snapshot ID, valuation date, reporting currency, positions, native totals, book and portfolio risk |

With the backend running, try the following in PowerShell.

```powershell
$base = 'http://localhost:8080/api/v1'
$request = Invoke-RestMethod "$base/portfolios/example"
$market = $request.snapshot | ConvertTo-Json -Depth 20
$saved = Invoke-RestMethod "$base/market/snapshots" -Method Post -ContentType application/json -Body $market
$request.snapshot = $null
$request.snapshotId = $saved.snapshotId
$request.quoteRisk = $true
$body = $request | ConvertTo-Json -Depth 20
$report = Invoke-RestMethod "$base/portfolios/risk" -Method Post -ContentType application/json -Body $body
$report.result.total
```

Supply exactly one of `snapshot` and `snapshotId`. A successful inline valuation also captures the snapshot. The ID is a SHA-256 fingerprint of the service's serialized input record. Quote and fixing order matter. A process-local LRU holds 32 snapshots without trades. IDs may expire on eviction or restart. Retain the JSON for durable replay and record the application revision alongside it. The store is shared across the service process and has no per-user isolation.

## Market input and contract conventions

- One `evaluationDate` applies to all curves. Supply `curves.USD` with SOFR and/or `curves.EUR` with ESTR. Each curve contains `overnightIndex`, `interpolation`, `settlementDays` and ordered `quotes` with `tenor` and decimal `rate`. Use at least two distinct standard pillar tenors from the example, in ascending maturity order. Interpolation follows the existing OIS factory. No extrapolation beyond the curve end.
- `usdPerEur` is USD per EUR, required for cross-currency reporting and FX contracts. `fxVolatility` is one absolute Black volatility, e.g. 0.10 for 10%. An FX option needs both curves, spot and volatility.
- Historical `fixings` are optional entries such as `{"index":"SOFR","date":"2026-11-30","rate":0.042}`. Only valid index fixing dates strictly before the as-of date are accepted. Supply all required past fixings for unpaid OIS coupons. The current day's rate is forecast. Fixings live in the isolated pricing worker scope.
- Use 1–100 trades with unique `id`, `book`, signed nonzero `quantity` and `terms`. Rates, strikes and notionals remain fixed under shocks. Negative quantity reverses the position. A valuation fails as a whole if one trade cannot be priced.
- `OIS` is pay fixed, annual, with explicit start and maturity dates, discounted and forecast on the currency's overnight curve. `FIXED_BOND` is long, redeems at 100 and uses the existing backward schedule. The portfolio uses valuation-date NPV throughout. The bond ticket's IR01 is based on settlement value, so it may differ.
- `FX_FORWARD` buys the EUR amount and sells USD at the contracted USD-per-EUR forward on the value date. `FX_OPTION` buys a CALL or PUT on EUR, priced on expiry with the existing Garman–Kohlhagen engine. Both have a single USD NPV. No double counting of the alternative EUR display value.
- Only unexpired contracts are accepted. The example uses explicit dates to keep contract terms fixed when the market moves. The workbench does not initiate trades.

## Risk conventions

The signed sum follows [QuantLib CompositeInstrument](https://github.com/lballabio/QuantLib/blob/v1.44.1/ql/instruments/compositeinstrument.cpp). JQuant adds multiple books, currency conversion and named full-revaluation scenarios. Each `risk.pnl` entry equals shocked reporting NPV less base reporting NPV. Repricing and conversion both use the shocked market. `nativeNpv` groups signed base values before conversion.

| Factor | Shock |
|---|---|
| `IR01:USD` or `IR01:EUR` | Add 1 bp to that continuous zero curve |
| `KEY:USD:5Y` | If `keyRates` is enabled, add 1 bp at one of 12 zero-rate keys with the existing piecewise spread convention |
| `QUOTE:USD:5Y` | If `quoteRisk` is enabled, add 1 bp to one input quote and bootstrap again. Each shifted curve is shared across positions and bypasses the market cache |
| `FX:+1%` | Multiply USD per EUR by 1.01, including EUR translation |
| `VOL:+1pt` | Add 0.01 to Black volatility |
| `STRESS:<name>` | Up to ten joint scenarios. Combine additive `zeroBp` by currency, fractional `spotRelative` and additive `volAbsolute` |

The factor values are finite P&L changes. Do not sum alternative shock definitions as portfolio losses. In particular a quote shock includes recalibration, and a one-point volatility shock includes nonlinear effects.

## Implementation

The immutable market record and generic valuation engine are in `JQuanlib/src/main/java/jquant/portfolio`. The four instrument adapters, OIS bootstrap, snapshot cache and API are in `jquant-service/src/main/java/jquant/service/api/portfolio`. A whole request uses one isolated worker and the configured pricing timeout. Large portfolios with per-pillar recalibration can reach that timeout. No live pricing objects are stored with the snapshot.

Run the focused tests from the repository root.

```shell
mvn -pl jquant-service -am test "-Dtest=PortfolioRiskEngineTest,PortfolioIntegrationTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```
