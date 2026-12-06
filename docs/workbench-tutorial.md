# JQuant Workbench Tutorial

This is a short operation guide for the workbench. The landing page at `/` is a menu home; each product lives on a grouped route such as `/fx/xccy` or `/rates/sofr-capfloor`. The cases use the bundled official or demo presets. Quotes are realistic demo levels, not live market data. Wall-clock times vary by run; figures below are taken from the screenshot they accompany.

## Contents

- [Launch the workbench](#launch-the-workbench)
- [Menu home & navigation](#menu-home--navigation)
- [1. Yield Curves](#1-yield-curves)
- [2. Swap on this curve](#2-swap-on-this-curve)
- [3. Fixed-Rate Bonds](#3-fixed-rate-bonds)
- [4. FRN](#4-frn)
- [5. OIS](#5-ois)
- [6. European Swaptions](#6-european-swaptions)
- [7. SOFR Cap/Floor](#7-sofr-capfloor)
- [8. CDS](#8-cds)
- [9. Equity TRS](#9-equity-trs)
- [10. Convertibles](#10-convertibles)
- [11. Option Engine Lab](#11-option-engine-lab)
- [12. XCCY basis (constant + MtM)](#12-xccy-basis-constant--mtm)
- [13. FX Forward](#13-fx-forward)
- [14. FX Swap](#14-fx-swap)
- [15. NDF](#15-ndf)
- [16. FX Option](#16-fx-option)

## Launch the workbench

You need **JDK 17**, **Maven**, and **Node.js**.

From the repository root on Windows, run `start-jquant.bat`. It installs JQuanlib into the local Maven repository if needed, starts the Spring Boot backend on port 8080 and the Vite UI on port 5173, then opens [http://localhost:5173](http://localhost:5173). Swagger / OpenAPI is at [http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html).

The browser opens at the menu home (`/`). From there, or from the grouped header (Curves, Rates, Credit, Equity, FX, Labs), you can open a product. The overview below is the **Yield Curves** ticket after both the USD SOFR and EUR ESTR session curves have been bootstrapped; the current header and menu home are shown in the next section.

![JQuant Workbench on Yield Curves, with USD SOFR and EUR ESTR session pills attached](assets/workbench-tutorial/00-tabs-overview.png)

*Overview after USD SOFR and EUR ESTR bootstraps (evaluation date 2026-12-01), with both session pills attached. In this shot the reprice time is 22 ms · SOFR; the USD KPIs otherwise match the detailed results below.*

## Menu home & navigation

The menu home at `/` is a pricing-studio directory, not another tab row. Fifteen workbenches are grouped by desk: **Curves** (Yield Curves); **Rates** (Fixed-Rate Bonds, FRN, OIS, Swaptions, SOFR Cap/Floor); **Credit** (CDS); **Equity** (Equity TRS); **FX** (XCCY, FX Forward, FX Swap, NDF, FX Option); and **Labs** (Convertibles, Option Engine Lab). A click opens that product's route — for example `/fx/xccy` or `/fx/fx-option`. The JQ brand in the header returns home. The grouped header nav switches pages without dropping the session curves. Yield Curves publishes two slots — **USD SOFR** and **EUR ESTR** — and both stay attached when you move between desks. XCCY, FX Forward, FX Swap, and FX Option require both sessions, with matching as-of dates. The NDF ticket binds the USD SOFR slot only; EUR is not required. The OIS ticket binds only the selected currency's session (USD SOFR or EUR ESTR); it does not require both. The FRN ticket binds the USD SOFR slot only. The other Rates tickets, plus Credit and Equity, also bind the USD SOFR slot only.

![Menu home at /, with the six desks and the FX panel showing XCCY, FX Forward, FX Swap, and NDF](assets/workbench-tutorial/16-home-fx-desk-panel.png)

*Menu home FX panel as it looked when the NDF ticket was added (XCCY, FX Forward, FX Swap, NDF). The current FX desk, including FX Option, is shown in figure 25. The subtitle names both USD SOFR and EUR ESTR session curves; when a slot is attached, a matching chip appears in the home header.*

![FX header dropdown on the menu home, listing XCCY, FX Forward, FX Swap, and NDF](assets/workbench-tutorial/16b-fx-header-dropdown.png)

*The FX header menu as it looked when the NDF ticket was added (XCCY, FX Forward, FX Swap, NDF). The current FX list, including FX Option, is shown in figure 25.*

## 1. Yield Curves

Yield Curves holds two workbench session slots, shown as pills under the preset chips: **USD SOFR · as-of …** (cyan) or **USD SOFR · not attached**, and **EUR ESTR · as-of …** (emerald) or **EUR ESTR · not attached**. Bootstrap USD first, then EUR; a later EUR bootstrap does not wipe the USD slot. **GBP SONIA** still bootstraps and charts on this page, but it is chart-only for now — it does not attach a workbench session curve (a one-line note appears when the GBP preset is selected).

1. Open **Yield Curves** (`/curves`).
2. Select the **USD SOFR OIS** preset.
3. Keep interpolation on **LogLinear DF**.
4. Click **Bootstrap / Recalculate**. The USD SOFR pill should read as-of the evaluation date (2026-12-01 in these shots); the EUR ESTR pill stays **not attached** until the next step.
5. Select the **EUR ESTR OIS** preset, keep the same evaluation date and **LogLinear DF**, and click **Bootstrap / Recalculate** again. The USD SOFR pill remains; the EUR ESTR pill now shows the matching as-of.

The USD SOFR results below are with both session slots attached (evaluation date 2026-12-01).

![USD SOFR OIS bootstrap results: zero, forward, and discount charts plus pillar nodes](assets/workbench-tutorial/01a-curve-results.png)

*USD SOFR OIS, LogLinear DF, evaluation date 2026-12-01. Reprice / time in this shot: 3.2e-9 bp, 22 ms · SOFR.*

Key results (from the shot above):

| Metric | Value |
| --- | --- |
| 5Y Zero | 3.538% (Continuous · ACT_365F) |
| 10Y Zero | 3.787% (Continuous · ACT_365F) |
| 30Y Discount | 0.313106 (2026-12-01 → 2056-12-04) |
| Reprice error | 3.2e-9 bp |

The left-hand quote sheet is editable. The charts show the continuous zero curve, the 3M simply compounded forward curve, and the discount factor. **Pillar Nodes** lists market vs implied rates at the helper dates.

## 2. Swap on this curve

The swap panel is on the same **Yield Curves** page, under the curve results. Price an overnight-indexed swap, or a vanilla IRS, after the curve has been bootstrapped. This is honest single-curve pricing: discount and forecast use the same bootstrapped SOFR / ESTR / SONIA OIS curve. It is not a dual-curve LIBOR/OIS setup.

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

This Curves-tab DV01 re-bootstraps the OIS helpers after a parallel quote bump. Bond, swaption, and SOFR Cap/Floor IR01 on the Rates tickets use a request-local continuous zero spread on the attached curve instead, and do not re-bootstrap quotes.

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

Open **Rates · Fixed-Rate Bonds** (`/rates/bonds`). The ticket discounts on either the session **USD SOFR** OIS curve or a standalone **FLAT** yield. Bonds bind the USD session only; an EUR-only bootstrap does not attach here — that tightening is intentional, because this is a USD product on this workbench. The walkthrough below keeps the FLAT preset; the OIS-mode subsection after it covers the curve-based IR01 strip and bucket table.

### Flat discount (US Treasury 5Y)

1. Open **Rates · Fixed-Rate Bonds** (`/rates/bonds`) and switch mode to **Flat yield** (presets keep your chosen mode).
2. Select the **US Treasury 5Y (4.25%)** preset.
3. Click **Price & Analyze Bond**.

The engine badge is **DiscountingBondEngine**. The preset uses evaluation and issue dates of 2025-01-15, maturity 2030-01-15, face 1,000,000, a 4.25% coupon, and a 4.50% flat discount rate. FLAT mode still returns a parallel **IR01 · per 1bp** hero (continuous +1bp zero on the request-local flat curve) and keeps **DV01 · central ±1bp** secondary. There is no **Bucketed IR01** table in FLAT mode.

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

### OIS curve mode

1. Bootstrap the **USD SOFR OIS** session curve on Yield Curves (evaluation date 2026-12-01 in these shots). This ticket does not use the EUR ESTR session.
2. Open **Rates · Fixed-Rate Bonds** (`/rates/bonds`) and switch mode to **OIS curve**.
3. Keep a demo fixed-rate bond on the ticket (face 1,000,000) and click **Price & Analyze Bond**.

Pricing stays on **DiscountingBondEngine**. The risk strip is titled **Risk vs OIS curve**. The primary hero is **IR01 · per 1bp** — the change in settlement value after a request-local continuous +1bp zero spread on the attached OIS curve. **DV01 · central ±1bp** remains secondary (OIS quote re-bootstrap / method badge as returned). Par Z-spread and related analytics stay as before.

Below the strip, **Bucketed IR01 · per 1bp** lists twelve key-rate tenors:

`1M`, `3M`, `6M`, `1Y`, `2Y`, `3Y`, `5Y`, `7Y`, `10Y`, `15Y`, `20Y`, `30Y`.

Each row is the settlement-value change from a triangular continuous-zero bump at that key. The table columns are **Tenor** and **IR01**. FLAT mode omits this table.

![Bond OIS risk strip and twelve-row bucketed IR01 table](assets/workbench-tutorial/13-bond-ois-bucketed-ir01.png)

*OIS-mode Fixed-Rate Bond after Price & Analyze: IR01 · per 1bp and DV01 · central ±1bp in the risk strip, with the Bucketed IR01 · per 1bp table (12 tenors) below.*



## 4. FRN

The Rates desk order is **Fixed-Rate Bonds**, **FRN**, **OIS**, **Swaptions**, then **SOFR Cap/Floor**. FRN is a USD SOFR compounded-in-arrears floating-rate note — not a legacy LIBOR `FloatingRateBond`. Open it at `/rates/frn`.

![Menu home Rates panel listing Fixed-Rate Bonds, FRN, OIS, Swaptions, and SOFR Cap/Floor among fourteen workbenches](assets/workbench-tutorial/22-home-rates-panel-frn.png)

*Menu home Rates panel as it looked when the FRN ticket was added. The current directory, with fifteen workbenches including FX Option, is shown in figure 25. Demo spreads and curve pillars are illustrative, not live market data.*

With no USD SOFR session attached, Price & Analyze stays muted (slate) and the ticket shows a session-required banner. The workbench never pastes preset pillars and never falls back to a flat discount curve.

![FRN ticket with no session: session-required banner and muted Price & Analyze button](assets/workbench-tutorial/23-frn-no-session-curve.png)

*FRN at `/rates/frn` with no USD SOFR session. Pricing is disabled until the Yield Curves bootstrap is attached. Issue is SOFR spot T+2; conventions are locked (quarterly Actual/360, lookback 2, observation shift, payment lag 2).*

After bootstrapping the **USD SOFR** session (as-of 2026-12-01) and clicking **Price & Analyze FRN** on the default demo ticket (5Y, face 1,000,000, explicit 25 bp spread):

![FRN results after the USD SOFR session is attached: dirty/clean price, money NPV, fair and applied spread, IR01, engine Discounting](assets/workbench-tutorial/24-frn-results-heroes.png)

*USD SOFR 5Y FRN, session as-of 2026-12-01, explicit 25 bp margin. Engine: Discounting. Issue / maturity 2026-12-03 / 2031-12-03. Elapsed time is taken from this shot (see the table). Demo spreads and curve pillars are illustrative, not live market data.*

Key results (from the shot above):

| Metric | Value |
| --- | --- |
| Dirty price | 101.1367 |
| Clean price | 101.1367 |
| NPV (dirty settlement) | 1,011,366.83 |
| Fair spread | 0.44 bp |
| Applied spread | 25.00 bp |
| Engine | Discounting |
| Elapsed | 45.5 ms |
| IR01 · per 1bp | −3.53 |
| Issue / maturity | 2026-12-03 / 2031-12-03 |

The 25 bp margin is above the near-zero single-curve fair spread, so the note prices above par (accrued is zero at the T+2 issue date). **IR01 · per 1bp** is the change in dirty settlement value after a request-local continuous +1bp zero spread on the session curve, with the quoted margin held fixed; it is small and slightly negative on this premium FRN. **Bucketed IR01 · per 1bp** uses the same twelve tenors as the other Rates tickets (`1M` … `30Y`); the 5Y bucket is about −1.59 on this demo. A solve-fair-spread ticket prices near par, with fair spread near zero.

## 5. OIS

The Rates desk order is **Fixed-Rate Bonds**, **FRN**, **OIS**, **Swaptions**, then **SOFR Cap/Floor**. OIS is the linear overnight-indexed swap underlying the options tickets. Open it at `/rates/ois`.

![Menu home Rates panel listing Fixed-Rate Bonds, OIS, Swaptions, and SOFR Cap/Floor among thirteen workbenches](assets/workbench-tutorial/19-home-rates-panel-ois.png)

*Menu home Rates panel as it looked when the OIS ticket was added (OIS between Bonds and Swaptions). The current Rates order, including FRN, is shown in figure 22. Demo rates are illustrative, not live market data.*

With no matching session attached, Price & Analyze stays muted (slate) and the ticket shows a session-required banner. A USD ticket needs the USD SOFR session; an EUR ticket needs EUR ESTR. Only the selected currency's session is required — unlike XCCY / FX Forward / FX Swap, which need both.

![OIS ticket with no session: session-required banner and muted Price & Analyze button](assets/workbench-tutorial/20-ois-no-session-curve.png)

*OIS at `/rates/ois` with no bootstrapped session for the selected currency. Pricing is disabled until that currency's Yield Curves bootstrap is attached.*

After bootstrapping the **USD SOFR** session (as-of 2026-12-01) and clicking **Price & Analyze OIS** on the default demo ticket (Pay fixed, 5Y, explicit 3.00% coupon, notional 10,000,000):

![OIS results after the USD SOFR session is attached: NPV, fair/par rate, IR01, engine Discounting](assets/workbench-tutorial/21-ois-results-heroes.png)

*USD SOFR 5Y OIS, session as-of 2026-12-01, Pay fixed at 3.00%. Engine: Discounting. In this shot the elapsed time is 6.1 ms. Start / maturity 2026-12-03 / 2031-12-03. Demo fixed rates and curve pillars are illustrative, not live market data.*

Key results (from the shot above):

| Metric | Value |
| --- | --- |
| NPV | 251,206.37 |
| Fair / par rate | 3.5500% |
| Fixed rate | 3.0000% |
| Fixed leg NPV | −1,370,216.55 |
| Overnight leg NPV | 1,621,422.91 |
| Engine | Discounting |
| Elapsed | 6.1 ms |
| IR01 · per 1bp | 4,590.93 |
| Start / maturity | 2026-12-03 / 2031-12-03 |

**IR01 · per 1bp** is the change in NPV after a request-local continuous +1bp zero spread on the session curve, with the fixed coupon held at the priced rate. **Bucketed IR01 · per 1bp** uses the same twelve tenors as the bond OIS table (`1M` … `30Y`); the 5Y bucket is about 4,362.82 on this demo. An EUR ESTR 10Y solve-par ticket prices near zero NPV on the EUR session alone.

## 6. European Swaptions

Open **Rates · Swaptions** (`/rates/swaptions`) after a USD SOFR session curve is attached. Swaptions bind the USD session only; an EUR-only bootstrap does not attach here. Load a demo European swaption preset (ATM matrix or constant vol as offered on the ticket) and click **Price & Analyze**.

The result strip includes **IR01 · per 1bp**: NPV change after a continuous +1bp zero spread on the discount/forecast curve used by the engine. Under it, **Bucketed IR01 · per 1bp** shows the same twelve tenors as the bond OIS table (`1M` … `30Y`), each a triangular key-rate bump. No separate official QuantLib risk document is implied; these are workbench sensitivities on the demo ticket.

## 7. SOFR Cap/Floor

Open **Rates · SOFR Cap/Floor** (`/rates/sofr-capfloor`) with the session USD SOFR curve attached. This ticket binds the USD session only; an EUR-only bootstrap does not attach here. Load the demo notional / tenor / flat vol as offered, keep Cap or Floor and the chosen side, then click **Price & Analyze**.

**IR01 · per 1bp** is the change in **signed NPV** after a continuous +1bp zero spread (the same sign convention as the headline NPV, including Sell). **Bucketed IR01 · per 1bp** uses the twelve-tenor key-rate grid on that signed NPV. Optional screenshot slot:

![SOFR Cap/Floor IR01 hero and bucketed IR01 table](assets/workbench-tutorial/15-sofr-capfloor-bucketed-ir01.png)

*SOFR Cap/Floor after Price & Analyze: IR01 · per 1bp on signed NPV and the Bucketed IR01 · per 1bp table.*

## 8. CDS

Open **Credit · CDS** (`/credit/cds`) after a USD SOFR session curve is attached. CDS binds the USD session only; an EUR-only bootstrap does not attach here. The demo loads an illustrative USD senior par-spread pillar set (not live). Price & Analyze requires a valid pillar set; there is no silent flat-hazard fallback.

The risk hero is **CS01 · par-spread bump**: every par-spread pillar is shifted +1bp and the same ticket is repriced. Buy protection and sell protection flip the CS01 sign with the NPV convention. CDS does **not** expose IR01 or a bucketed IR01 table on this workbench.

## 9. Equity TRS

Open **Equity · Equity TRS** (`/equity/equity-trs`) after a USD SOFR session curve is attached. Equity TRS binds the USD session only; an EUR-only bootstrap leaves the ticket empty until a USD SOFR session is attached. Load a demo preset as offered on the ticket and click **Price & Analyze**. This tutorial does not include a dedicated Equity TRS results figure.

## 10. Convertibles

1. Open **Labs · Convertibles** (`/labs/convertibles`) and stay in **Convertible** mode.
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

Still on **Labs · Convertibles** (`/labs/convertibles`), switch to **Callable**, select **Official 10Y 5% call 110**, and click **Recalculate**.

![Official 10Y 5% call 110 callable results and callable versus option-free price chart](assets/workbench-tutorial/05c-callable-results.png)

Key results (from the shot above):

| Metric | Value |
| --- | --- |
| Model Clean | 110.607 (Dirty 112.052) |
| Option-Free | 114.659 (Call option 4.052) |
| OAS | -0.1 bp vs market 110.610 |
| Eff. Duration | 3.853 |
| Eff. Convexity | -408.4 |

## 11. Option Engine Lab

1. Open **Labs · Option Engine Lab** (`/labs/options`).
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

## 12. XCCY basis (constant + MtM)

Open **FX · XCCY** (`/fx/xccy`) after both session curves have been bootstrapped on Yield Curves: **USD SOFR** and **EUR ESTR**, with the same as-of date (2026-12-01 in these shots). The ticket is a USD/EUR overnight basis swap. The EUR curve is the session EUR ESTR OIS, not a ticket-local pillar set and not a cross-currency implied discount. FX spot and basis are illustrative demo levels, not a live feed. Price & Analyze stays disabled — and is a muted slate button, not a live teal CTA — until both sessions are attached and their as-of dates match. An empty EUR slot or an as-of mismatch disables Price the same way a missing USD session does; the banners point back to Yield Curves. There is no silent flat-discount, ticket-local EUR pillar, or FX = 1 fallback. Presets load ticket terms (FX, notionals, tenor, and basis) but do not copy EUR quotes.

The mode control at the top of the ticket is **Constant notional** (the default) or **Mark-to-market**. Switching mode clears the previous result and does not auto-fire. The demo preset leaves the ticket in constant-notional mode and does not auto-fire. There is no control for which leg resets.

### Constant notional

1. Leave **Mode** on **Constant notional**.
2. Load the USD/EUR overnight basis demo if you need the default ticket (10,000,000 USD, EUR derived from the 1.10 USD per EUR spot, −25 bp EUR basis, 5Y, Pay EUR / receive USD).
3. Click **Price & Analyze XCCY**.

![USD/EUR constant-notional XCCY results: NPV, fair EUR basis, fair USD spread, and engine Discounting](assets/workbench-tutorial/10-xccy-constant-notional.png)

*Constant-notional USD/EUR overnight basis, session as-of 2026-12-01. Engine / time in this shot: Discounting, 50.7 ms. Notionals USD 10,000,000 / EUR 9,090,909.09.*

Key results (from the shot above):

| Metric | Value |
| --- | --- |
| NPV (USD) | 119,968.13 |
| Fair EUR basis | -0.00 bp |
| Fair USD spread | -25.93 bp |
| Engine | Discounting |
| Notionals | USD 10,000,000 / EUR 9,090,909.09 |

The same Price click also fills three risk heroes and a dual-currency bucket table (values come from the live ticket; they are not copied into this guide):

| Risk hero | Meaning |
| --- | --- |
| **USD IR01 · per 1bp** | USD NPV change after continuous +1bp zero on the session USD SOFR curve |
| **EUR IR01 · per 1bp** | USD NPV change after continuous +1bp zero on the session EUR ESTR curve |
| **FX delta · per 1%** | USD NPV change after a +1% relative bump of the quoted USD-per-EUR spot |

**Bucketed IR01 · per 1bp** lists the twelve key-rate tenors (`1M`, `3M`, `6M`, `1Y`, `2Y`, `3Y`, `5Y`, `7Y`, `10Y`, `15Y`, `20Y`, `30Y`) with columns **Tenor**, **USD IR01**, and **EUR IR01** (triangular continuous-zero bumps, one currency at a time).

![XCCY constant-notional risk heroes and dual-currency bucketed IR01 table](assets/workbench-tutorial/14-xccy-bucketed-ir01.png)

*Constant-notional XCCY after Price & Analyze: USD IR01 · per 1bp, EUR IR01 · per 1bp, and FX delta · per 1%, with the Tenor | USD IR01 | EUR IR01 bucket table.*

### Mark-to-market

On the same ticket, switch **Mode** to **Mark-to-market**. That clears the previous result. The USD notional resets each period; the EUR notional stays constant and remains the basis (quoted-spread) leg. Click **Price & Analyze XCCY** once (first click on the default 10mm ticket).

![USD/EUR mark-to-market XCCY results on the default ticket: NPV, fair spreads, engine Discounting MtM, and notionals](assets/workbench-tutorial/11-xccy-mtm-default-notionals.png)

*Default mark-to-market ticket, first-click Price, session as-of 2026-12-01. Engine / time in this shot: Discounting MtM, 72.4 ms. Notionals USD 10,000,000.00 / EUR 9,090,909.09.*

Key results (from the shot above):

| Metric | Value |
| --- | --- |
| NPV (USD) | 119,968.13 |
| Fair EUR basis | 0.00 bp |
| Fair USD spread | -25.08 bp |
| Engine | Discounting MtM |
| Notionals | USD 10,000,000.00 / EUR 9,090,909.09 |

Mark-to-market returns the same three risk heroes (**USD IR01 · per 1bp**, **EUR IR01 · per 1bp**, **FX delta · per 1%**) and the same twelve-tenor dual-currency **Bucketed IR01 · per 1bp** table as constant-notional. Values differ with the MtM cash-flow schedule; do not copy the constant-notional NPV/spread figures into the risk strip.

The **FX Resets** panel lists 20 projected resets on the USD domestic leg (FX in USD per EUR, period reset notionals in USD):

![FX Resets panel on the default mark-to-market XCCY ticket, 20 rows](assets/workbench-tutorial/12-xccy-mtm-default-fx-resets.png)

*FX Resets (20) on the default MtM ticket. First row: reset 2026-12-03, FX 1.1001, USD notional 10,001,263.16.*

## 13. FX Forward

**FX · FX Forward** (`/fx/fx-forward`) is the spot-starting USD/EUR outright forward on the same FX desk. It uses the session USD SOFR and session EUR ESTR curves, with a demo spot of 1.10 USD per EUR (not live). Bootstrap both curves on Yield Curves, with matching as-of dates, before Price. Price & Analyze is disabled until both sessions are attached and their as-of dates match; an empty EUR slot or an as-of mismatch disables Price the same way a missing USD session does, and the banners point back to Yield Curves. A blocked Price button is a muted slate control, not a live teal CTA. Presets load ticket terms but not EUR quotes; there is no ticket-local EUR pillar editor. For a near+far package of two official forwards, use the FX Swap ticket in the next section.

After a successful Price, the ticket shows **FX delta · per 1%**: the USD NPV change from a +1% relative bump of the quoted USD-per-EUR spot (contracted rate held). There is no IR01 hero and no bucketed IR01 table on FX Forward in this workbench.

## 14. FX Swap

Open **FX · FX Swap** (`/fx/fx-swap`). The ticket is a spot-starting USD/EUR FX swap: a near official `FxForward` plus a far official `FxForward` (opposite sides, typically the same EUR source notional). The near date is the rolled T+2 spot date; the far date is spot + tenor. Quotes are demo levels, not live FX. Discounting uses the session USD SOFR and session EUR ESTR curves; there is no ticket-local EUR pillar editor.

Both session curves are required, with matching as-of dates. Until both are bootstrapped on Yield Curves, or if the as-of dates differ, Price & Analyze stays disabled and is visually a muted slate button (not a faded teal CTA). An empty EUR slot or an as-of mismatch disables Price the same way a missing USD session does; the banners point back to Yield Curves. Presets load ticket terms but not EUR quotes:

![FX Swap ticket with no session curve: session-required banner and muted Price & Analyze button](assets/workbench-tutorial/08-fx-swap-no-session-curve.png)

*FX Swap at `/fx/fx-swap` with no bootstrapped session curves. Pricing is disabled until both USD SOFR and EUR ESTR are attached with matching as-of; there is no silent flat-discount, ticket-local EUR pillar, or FX = 1 fallback.*

![Close-up of the muted slate Price & Analyze FX Swap button when no session curve is attached](assets/workbench-tutorial/08b-fx-swap-muted-price.png)

*The disabled Price & Analyze control is a muted slate fill, so it is visually distinct from the live cyan/emerald CTA.*

After bootstrapping both the USD SOFR and EUR ESTR session curves (as-of 2026-12-01) and clicking **Price & Analyze FX Swap** on the demo ticket (10,000,000 EUR, near outright 1.10, far points 0, 3M, Buy EUR near / Sell EUR far):

![FX Swap results after the session curve is attached: NPV, fair swap points, contracted points, and fair near/far](assets/workbench-tutorial/09-fx-swap-results-heroes.png)

*Spot-starting USD/EUR 3M FX swap, session as-of 2026-12-01. Engine: Discounting × 2. Fair near/far 1.1000 / 1.1061.*

Key results (from the shot above):

| Metric | Value |
| --- | --- |
| NPV (USD) | -60,360.88 |
| Fair swap points | +61.0 |
| Contracted swap points | +0.0 |
| Fair near/far | 1.1000 / 1.1061 |
| Engine | Discounting × 2 |

The same Price click also returns **FX delta · per 1%** (USD NPV change from a +1% relative spot bump, contracted near/far held). FX Swap does not expose IR01 or a bucketed IR01 table.

## 15. NDF

Open **FX · NDF** (`/fx/ndf`). The ticket prices a cash-settled USD non-deliverable forward for **USD/CNY**, **USD/KRW**, **USD/TWD**, or **USD/BRL** on the same page. It is marked to a quoted NDF outright and discounted on the **USD SOFR session only**. There is no EUR session requirement and no local-currency discount curve. USD/CNY is the default. Settlement is USD cash. Spot, contracted NDF, and market NDF are required outrights in quote currency per USD; points are display-only at the pair's pip scale (CNY and BRL × 10,000, TWD × 1,000, KRW × 100).

Bootstrap USD SOFR on Yield Curves before Price. A missing EUR session does not block pricing. Until the USD SOFR session is attached, Price & Analyze stays disabled and is a muted slate button (not a live teal CTA). The banners point back to Yield Curves. There is no silent flat-discount fallback. The pair selector, and each pair's preset, load that pair's illustrative spot, contracted, and market marks, plus notional and tenor; they keep your side and do not copy USD curve pillars. Demo FX and NDF levels are illustrative, not a CFETS, KFTC, TAIFX, PTAX, or other live fix. China SSE/IB holiday tables in the library currently end in 2025, so 2026–2027 variable holidays (including Spring Festival) may be incomplete; Taiwan TSEC variable-holiday tables end in 2026, so 2027 lunar festivals may be incomplete. Weekends and each calendar's rule-based holidays still apply. Dates roll on a joint US SOFR + local calendar (T+2 spot, value = spot + tenor Modified Following, fixing = value minus two business days). That is a simplification versus the EMTA split of a valuation-city calendar from a New York-only settlement calendar.

![NDF ticket with no USD SOFR session: session-required banner and muted Price & Analyze button](assets/workbench-tutorial/17-ndf-no-session-curve.png)

*NDF at `/fx/ndf` as it looked when the USD/CNY ticket was added, with no bootstrapped USD SOFR session. The current multi-pair ticket is shown in figures 28 and 29. Pricing is disabled until USD SOFR is attached; EUR is not required.*

After bootstrapping the USD SOFR session (as-of 2026-12-01) and clicking **Price & Analyze NDF** on the USD/CNY demo ticket (10,000,000 USD, spot 7.2500, contracted 7.2500, market 7.2600, 3M, Buy USD / sell CNY):

![NDF results after the USD SOFR session is attached: NPV, contracted versus market NDF, FX delta, and USD IR01](assets/workbench-tutorial/18-ndf-results-heroes.png)

*USD/CNY 3M NDF as it looked when the ticket was added, session as-of 2026-12-01. Engine: Cash Settlement. In this shot the elapsed time is 3.0 ms. Spot / fixing / value dates 2026-12-03 / 2027-03-01 / 2027-03-03. The current ticket, with a pair selector, is shown in figures 28 and 29.*

Key results (from the shot above):

| Metric | Value |
| --- | --- |
| NPV (USD) | 13,626.02 |
| Contracted NDF | 7.2500 |
| Market NDF | 7.2600 |
| Market points | +100.0 |
| Engine | Cash Settlement |
| Elapsed | 3.0 ms |
| FX delta · per 1% | 97,810.55 |
| IR01 · per 1bp | -0.34 |
| Spot / fixing / value | 2026-12-03 / 2027-03-01 / 2027-03-03 |

The FX delta is the USD NPV change from a +1% relative bump of the **market NDF** mark (contracted rate held). The IR01 is a single parallel +1 bp USD discounting bump; there is no bucketed IR01 table on this ticket.

The same ticket also prices USD/KRW, USD/TWD, and USD/BRL. Changing the pair, or applying that pair's preset, loads the illustrative marks below, clears the previous result, and keeps your side. The locked USD/CNY demo fields do not change.

| Pair | Quote | Pip scale | Illustrative spot / contracted / market |
| --- | --- | --- | --- |
| USD/CNY | CNY per USD | × 10,000 | 7.2500 / 7.2500 / 7.2600 |
| USD/KRW | KRW per USD | × 100 | 1350.00 / 1350.00 / 1351.00 |
| USD/TWD | TWD per USD | × 1,000 | 32.000 / 32.000 / 32.100 |
| USD/BRL | BRL per USD | × 10,000 | 5.2500 / 5.2500 / 5.2600 |

![NDF ticket with a pair selector and one demo preset per pair](assets/workbench-tutorial/28-ndf-pair-selector.png)

*NDF at `/fx/ndf` with the pair selector and four demo presets. USD/CNY remains first. Demo marks are illustrative, not live fixes.*

On the USD/KRW 3M demo (10,000,000 USD, spot 1350.00, contracted 1350.00, market 1351.00, Buy USD / sell KRW), after Price:

![USD/KRW NDF results: NPV, market points at a × 100 pip scale, and a 2027-02-26 fixing date](assets/workbench-tutorial/29-ndf-krw-results-heroes.png)

*USD/KRW 3M NDF, session as-of 2026-12-01. Engine: Cash Settlement. In this shot the elapsed time is 2.6 ms. Spot / fixing / value dates 2026-12-03 / 2027-02-26 / 2027-03-03. The fixing is two business days before value on the joint US SOFR + South-Korean settlement calendar; 1 March 2027 is a Korean holiday, so the fixing rolls to 26 February. The USD discount factor to 2027-03-03 is the same as on the USD/CNY ticket.*

| Metric | Value |
| --- | --- |
| NPV (USD) | 7,322.35 |
| Contracted / Market NDF | 1350.00 / 1351.00 |
| Market points | +100.0 |
| Pip scale | × 100 |
| Engine | Cash Settlement |
| Elapsed | 2.6 ms |
| Spot / fixing / value | 2026-12-03 / 2027-02-26 / 2027-03-03 |

The USD/TWD 3M demo (spot 32.000, market 32.100) uses the same 2027-02-26 fixing and carries the 2026 table caveat; its demo NPV is 30,817.73. The USD/BRL 3M demo (spot 5.2500, market 5.2600) keeps the 2027-03-01 / 2027-03-03 dates; its demo NPV is 18,807.02. All four demos use a 100-pip illustrative gap.

## 16. FX Option

The FX desk order is **XCCY**, **FX Forward**, **FX Swap**, **NDF**, then **FX Option**. This is a first-class USD/EUR European Call/Put ticket priced with Garman–Kohlhagen on the session curves — not a replacement for Option Engine Lab. Open it at `/fx/fx-option`.

![Menu home FX panel listing XCCY, FX Forward, FX Swap, NDF, and FX Option among fifteen workbenches](assets/workbench-tutorial/25-home-fx-panel-fx-option.png)

*Menu home (`/`) with the FX panel. FX Option sits after NDF. The subtitle names fifteen workbenches; demo spots, strikes and vols are illustrative, not live market data.*

The ticket needs both the **USD SOFR** and **EUR ESTR** sessions, with matching as-of dates. Until both are attached, Price & Analyze stays muted (slate). The workbench never pastes preset pillars and never falls back to a flat discount curve. Spot and implied vol are ticket inputs (USD per EUR, vol in percent).

![FX Option ticket with no sessions: session-required banner and muted Price & Analyze button](assets/workbench-tutorial/26-fx-option-no-session-curve.png)

*FX Option at `/fx/fx-option` with no USD SOFR / EUR ESTR sessions. Pricing is disabled until both Yield Curves bootstraps are attached. Delivery matches the FX Forward value date; expiry is two business days before delivery.*

After bootstrapping **USD SOFR** and **EUR ESTR** (as-of 2026-12-01) and clicking **Price & Analyze FX Option** on the default ATM-spot demo (BUY CALL, 3M, EUR notional 1,000,000, spot 1.10, strike 1.10, vol 10%):

![FX Option results after both sessions are attached: NPV, unit premium, delta, vega, fair forward, FX delta and dual IR01](assets/workbench-tutorial/27-fx-option-results-heroes.png)

*USD/EUR 3M ATM-spot European call, sessions as-of 2026-12-01. Engine: GarmanKohlhagen. In this shot the elapsed time is 97.1 ms. Expiry / delivery 2027-03-01 / 2027-03-03. Demo spots, strikes and vols are illustrative, not live market data.*

Key results (from the shot above):

| Metric | Value |
| --- | --- |
| NPV (USD) | 24,776.62 |
| Unit premium | 0.0248 |
| Delta | 551,453.02 |
| Vega | 214,807.28 |
| Fair forward | 1.1062 |
| Engine | GarmanKohlhagen |
| Elapsed | 97.1 ms |
| FX delta · per 1% | 6,494.76 |
| IR01 USD · per 1bp | 14.35 |
| IR01 EUR · per 1bp | −14.95 |
| Expiry / delivery | 2027-03-01 / 2027-03-03 |

The 3M cash-and-carry fair forward is a little above the 1.10 ATM-spot strike, so this long call is slightly in-the-money on a forward basis (unit delta about 0.55). **FX delta · per 1%** is the change in USD NPV after a request-local +1% spot bump, with strike, vol and the session curves held fixed. **IR01 USD / EUR · per 1bp** are parallel +1 bp zero-spread bumps on each session curve; higher USD rates lift the forward and help the call, while higher EUR rates do the opposite.

