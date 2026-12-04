# JQuant Workbench Tutorial

This is a short operation guide for the four workbench tabs. The cases use the bundled official or demo presets. Quotes are realistic demo levels, not live market data. Wall-clock times vary by run; figures below are taken from the screenshot they accompany.

## Launch the workbench

You need **JDK 17**, **Maven**, and **Node.js**.

From the repository root on Windows, run `start-jquant.bat`. It installs JQuanlib into the local Maven repository if needed, starts the Spring Boot backend on port 8080 and the Vite UI on port 5173, then opens [http://localhost:5173](http://localhost:5173). Swagger / OpenAPI is at [http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html).

The top bar has four tabs: **Yield Curves**, **Convertibles**, **Fixed-Rate Bonds**, and **Option Engine Lab**.

![JQuant Workbench on the Yield Curves tab, with the USD SOFR OIS curve already bootstrapped](assets/workbench-tutorial/00-tabs-overview.png)

*Overview after a USD SOFR OIS bootstrap (evaluation date 2026-12-01). In this shot the reprice time is 41 ms · SOFR; the KPIs otherwise match the detailed results below.*

## 1. Yield Curves

1. Open the **Yield Curves** tab.
2. Select the **USD SOFR OIS** preset.
3. Keep interpolation on **LogLinear DF**.
4. Click **Bootstrap / Recalculate**.

![USD SOFR OIS bootstrap results: zero, forward, and discount charts plus pillar nodes](assets/workbench-tutorial/01a-curve-results.png)

*USD SOFR OIS, LogLinear DF, evaluation date 2026-12-01. Reprice / time in this shot: 3.2e-9 bp, 76 ms · SOFR.*

Key results (from the shot above):

| Metric | Value |
| --- | --- |
| 5Y Zero | 3.538% (Continuous · ACT_365F) |
| 10Y Zero | 3.787% (Continuous · ACT_365F) |
| 30Y Discount | 0.313106 (2026-12-01 → 2056-12-04) |
| Reprice error | 3.2e-9 bp |

The left-hand quote sheet is editable. The charts show the continuous zero curve, the 3M simply compounded forward curve, and the discount factor. **Pillar Nodes** lists market vs implied rates at the helper dates.

## 2. Swap on this curve

The swap panel is on the same **Yield Curves** tab, under the curve results. Price an overnight-indexed swap, or a vanilla IRS, after the curve has been bootstrapped. This is honest single-curve pricing: discount and forecast use the same bootstrapped SOFR / ESTR / SONIA OIS curve. It is not a dual-curve LIBOR/OIS setup.

**Limitation:** no historical fixings are supplied, so a start date before the evaluation date can fail if the floating leg needs past fixings.

1. After the USD SOFR OIS curve has been bootstrapped, scroll to **Swap on this curve**.
2. Select the **USD SOFR 5Y OIS** preset (Product: **OIS**).
3. Set **Side** to **Pay fixed**, **Notional** to `10000000`, and leave the start date blank (spot start).
4. Check **Use par / fair fixed rate**.
5. Click **Price swap**.

![Swap on this curve form with USD SOFR 5Y OIS, Pay fixed, notional 10,000,000, and Use par / fair fixed rate](assets/workbench-tutorial/01b-swap-form.png)

![USD SOFR 5Y OIS pricing KPIs and cash-flow table](assets/workbench-tutorial/02-swap-results.png)

*Par 5Y USD SOFR OIS, pay fixed, notional 10,000,000. Engine / time in this shot: DiscountingSwapEngine, 89 ms · SOFR. The caption under the KPIs reads: “OIS is discounted and forecast on the same bootstrapped USD SOFR curve.”*

Key results (from the shot above):

| Metric | Value |
| --- | --- |
| NPV | -0.00 |
| Fair / Par Rate | 3.550% (coupon 3.550% · 2026-12-03 → 2031-12-03) |
| DV01 | 4,567.39 (central ±1bp parallel OIS quote bump) |
| PV01 | 4,567.39 (\|fixed-leg BPS\| · 1bp annuity) |
| Engine | DiscountingSwapEngine |

There are 10 annual **FIXED** vs **OVERNIGHT** cash flows through 2031-12-03:

![Cash-flow table for the 5Y USD SOFR OIS](assets/workbench-tutorial/03-swap-cashflows.png)

| # | Date | Type | Rate | Amount | DF | PV |
| --- | --- | --- | ---: | ---: | ---: | ---: |
| 1 | 2027-12-03 | FIXED | 3.550% | -359,930.56 | 0.962482 | -346,426.84 |
| 2 | 2027-12-03 | OVERNIGHT | 3.820% | 387,305.56 | 0.962482 | 372,774.80 |
| 3 | 2028-12-04 | FIXED | 3.550% | -361,902.78 | 0.931409 | -337,079.61 |
| 4 | 2028-12-04 | OVERNIGHT | 3.273% | 333,614.51 | 0.931409 | 310,731.65 |
| 5 | 2029-12-03 | FIXED | 3.550% | -358,944.44 | 0.901052 | -323,427.62 |
| 6 | 2029-12-03 | OVERNIGHT | 3.332% | 336,909.05 | 0.901052 | 303,572.58 |
| 7 | 2030-12-03 | FIXED | 3.550% | -359,930.56 | 0.869625 | -313,004.66 |
| 8 | 2030-12-03 | OVERNIGHT | 3.564% | 361,384.46 | 0.869625 | 314,269.01 |
| 9 | 2031-12-03 | FIXED | 3.550% | -359,930.56 | 0.837618 | -301,484.18 |
| 10 | 2031-12-03 | OVERNIGHT | 3.769% | 382,125.27 | 0.837618 | 320,074.87 |

## 3. Fixed-Rate Bonds

1. Open the **Fixed-Rate Bonds** tab.
2. Select the **US Treasury 5Y (4.25%)** preset.
3. Click **Price & Analyze Bond**.

The engine badge is **DiscountingBondEngine**. The preset uses evaluation and issue dates of 2025-01-15, maturity 2030-01-15, face 1,000,000, a 4.25% coupon, and a 4.50% flat discount rate.

![US Treasury 5Y bond results, quote bump-and-revalue, and price-yield curve](assets/workbench-tutorial/04a-bond-results.png)

Key results (from the shot above):

| Metric | Value |
| --- | --- |
| Clean Price (per 100) | 98.8920 |
| Dirty | 98.9038 |
| Accrued | 0.0117 |
| YTM | 4.4997% |
| Modified Duration | 4.4513 y |
| Macaulay | 4.5515 y |
| Convexity | 23.17 |
| Settlement Value | 989,037.81 |
| Yield BPV | -440.14 |
| Quote-bump central PV change | -440.22 |
| Z-Spread | 0.000 bp |

The cash-flow schedule has 11 flows, from 2025-07-15 through the 2030-01-15 redemption (flows on or before the settlement date are excluded):

![Bond cash-flow schedule, 11 flows](assets/workbench-tutorial/04b-bond-cashflows.png)

| # | Payment date | Type | Amount | Discount factor | Present value |
| --- | --- | --- | ---: | ---: | ---: |
| 1 | 2025-07-15 | COUPON | 21,250.00 | 0.977995 | 20,782.40 |
| 2 | 2026-01-15 | COUPON | 21,250.00 | 0.956474 | 20,325.08 |
| 3 | 2026-07-15 | COUPON | 21,250.00 | 0.935427 | 19,877.83 |
| 4 | 2027-01-15 | COUPON | 21,250.00 | 0.914843 | 19,440.42 |
| 5 | 2027-07-15 | COUPON | 21,250.00 | 0.894712 | 19,012.64 |
| 6 | 2028-01-18 | COUPON | 21,250.00 | 0.875024 | 18,594.27 |
| 7 | 2028-07-17 | COUPON | 21,250.00 | 0.855769 | 18,185.10 |
| 8 | 2029-01-16 | COUPON | 21,250.00 | 0.836938 | 17,784.94 |
| 9 | 2029-07-16 | COUPON | 21,250.00 | 0.818522 | 17,393.58 |
| 10 | 2030-01-15 | COUPON | 21,250.00 | 0.800510 | 17,010.84 |
| 11 | 2030-01-15 | REDEMPTION | 1,000,000.00 | 0.800510 | 800,510.13 |

## 4. Convertibles

1. Open the **Convertibles** tab and stay in **Convertible** mode.
2. Select the **Official 10Y American 5%** preset.
3. Click **Recalculate**.

![Official 10Y American 5% convertible results and three-line chart](assets/workbench-tutorial/05a-convertible-results.png)

Key results (from the shot above):

| Metric | Value |
| --- | --- |
| Convertible NPV | 123.201 |
| Bond Floor | 95.051 (clean 95.037) |
| Conversion Parity | 100.000 (2 × 50.00) |
| Premium / Floor | 28.150 (vs parity 23.201) |
| Engine | COX ROSS RUBINSTEIN, 121 steps |

The three-line profile plots convertible value, the pure-debt bond floor, and conversion parity against the underlying (spot marked at S = 50.0):

![Convertible three-line chart: convertible, bond floor, and parity versus the underlying](assets/workbench-tutorial/05b-convertible-profile.png)

### Callable

Still on the **Convertibles** tab, switch to **Callable**, select **Official 10Y 5% call 110**, and click **Recalculate**.

![Official 10Y 5% call 110 callable results and callable versus option-free price chart](assets/workbench-tutorial/05c-callable-results.png)

Key results (from the shot above):

| Metric | Value |
| --- | --- |
| Model Clean | 110.607 (Dirty 112.052) |
| Option-Free | 114.659 (Call option 4.052) |
| OAS | -0.1 bp vs market 110.610 |
| Eff. Duration | 3.853 |
| Eff. Convexity | -408.4 |

## 5. Option Engine Lab

1. Open the **Option Engine Lab** tab.
2. Select the **European ATM Call (1Y, 22% Vol)** preset.
3. Click **Compare All Engines**.

![European ATM call: multi-engine comparison matrix, value versus intrinsic, and delta profile](assets/workbench-tutorial/06a-option-results.png)

*European ATM call, S = 100, K = 100, T = 1.000y. In this shot the five engines took 8.9 ms in total.*

Key results (from the shot above):

| Metric | Value |
| --- | --- |
| Benchmark NPV | 10.035464 (Analytic Black-Scholes) |
| Contract | EUROPEAN CALL, S = 100, K = 100, T = 1.000y |
| Engines evaluated | 5 |
| Max lattice/FDM error | 5.03e-2 (vs Analytic Black-Scholes) |

Multi-engine comparison (as shown):

| Engine | Method | NPV | Diff vs bench | Delta | Gamma | Vega | Time (ms) |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Analytic Black-Scholes | Analytic | 10.035464 | 0.000000 | 0.5884 | 0.01733 | 38.1255 | 0.13 |
| Binomial CRR (200 steps) | Lattice | 10.024660 | -0.010805 | 0.5883 | 0.01740 | — | 0.39 |
| Binomial Leisen-Reimer (200 steps) | Lattice | 9.985143 | -0.050321 | 0.5880 | 0.01746 | — | 0.33 |
| Binomial Joshi (200 steps) | Lattice | 9.985153 | -0.050311 | 0.5880 | 0.01746 | — | 0.31 |
| FDM Black-Scholes (100×100) | Finite Differences | 10.041519 | +0.006055 | 0.5888 | 0.01735 | — | 7.07 |

The lower charts show option value versus intrinsic payoff and the delta profile across the underlying range (spot / strike marked at 100):

![Option value versus intrinsic payoff, and delta profile](assets/workbench-tutorial/06b-option-profile.png)
