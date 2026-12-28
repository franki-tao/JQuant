<p align="center">
  <img src="docs/assets/jquant-banner.png" alt="JQuant — QuantLib for the JVM" width="100%">
</p>

<p align="center">
  <a href="https://github.com/franki-tao/JQuant"><img src="https://img.shields.io/badge/Java-17-38bdf8?style=flat-square&logo=openjdk&logoColor=white" alt="Java 17"></a>
  <a href="https://github.com/franki-tao/JQuant"><img src="https://img.shields.io/badge/Maven-3-34d399?style=flat-square&logo=apachemaven&logoColor=white" alt="Maven 3"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-94a3b8?style=flat-square" alt="Apache License 2.0"></a>
  <a href="#tests"><img src="https://img.shields.io/badge/JQuanlib%20tests-1100-38bdf8?style=flat-square" alt="JQuanlib tests 1100"></a>
</p>

**JQuant** is a Java implementation of [QuantLib](https://www.quantlib.org/). It brings the curves, swaps, volatilities, bonds, credit, and options used in everyday institutional pricing onto the JVM, and checks the numbers against official tests.

It is not a line-by-line translation of the C++ sources, and it is not an official QuantLib project. The core library, **JQuanlib**, follows official semantics. On top of it sit a Spring Boot service and a local workbench — a multi-desk pricing studio (Curves, Rates, Credit, Equity, FX, and Labs).

## Coverage

| Area | What's included |
| --- | --- |
| Curves and rates | OIS, SOFR futures, FRA, vanilla and zero-coupon swaps, basis swaps, cross-currency (including MtM), funding / COF helpers, CMS, range accrual |
| Volatility and short-rate models | Cap / floor, optionlet stripping, European and Bermudan swaptions, volatility matrix / cube / ZABR, GSR, Markov Functional |
| Bonds | Fixed- and floating-rate, callable, convertibles, amortizing, bond forwards, fitted bond curves |
| Credit and inflation | CDS, default-probability curves, CPI bonds / caps / floors / swaps |
| FX, equity, and options | FX forwards, equity total return swaps, European vanillas, barriers, Asians, and related engines |

The day-to-day pricing stack is in place.

## Architecture

```mermaid
flowchart LR
  W["jquant-web<br/>Vite / React Workbench"] --> S["jquant-service<br/>Spring Boot + OpenAPI"]
  S --> C["JQuanlib<br/>Java 17 pricing core"]
```

The workbench opens at a standalone menu home (`/`). Products are grouped by desk: **Curves** (Yield Curves); **Rates** (Fixed-Rate Bonds, FRN, OIS, Swaptions, SOFR Cap/Floor); **Credit** (CDS); **Equity** (Equity TRS); **FX** (XCCY with constant-notional or mark-to-market, FX Forward, FX Swap, a cash-settled USD NDF (USD/CNY, USD/KRW, USD/TWD, USD/BRL), and a USD/EUR European FX Option); and **Labs** (Convertibles, Option Engine Lab). Yield Curves publishes dual USD SOFR and EUR ESTR session curves for the FX desk. The NDF ticket discounts on the USD SOFR session only; EUR is not required. The FX Option ticket binds both the USD SOFR and EUR ESTR sessions (Garman–Kohlhagen). The OIS ticket binds only the selected currency's session (USD SOFR or EUR ESTR); it does not require both. The FRN ticket binds the USD SOFR session only. A Price click returns parallel IR01 / CS01 / FX delta and key-rate (bucketed) IR01 on the rates and XCCY tickets. The root Maven POM builds JQuanlib and jquant-service only; jquant-web is a separate npm app.

## Quick start

You need **JDK 17** and **Maven**. The workbench also requires **Node.js**.

Run the core library tests:

```bash
mvn -f JQuanlib/pom.xml test
```

Install the core library into your local Maven repository:

```bash
mvn -f pom.xml -pl JQuanlib install -DskipTests
```

On Windows, start the workbench with `start-jquant.bat` in the repository root. It launches the Spring Boot backend on `:8080` and the Vite frontend on `:5173`, then opens the UI:

- Workbench UI: <http://localhost:5173>
- Swagger / OpenAPI: <http://localhost:8080/swagger-ui.html>

The [Workbench Tutorial](docs/workbench-tutorial.md) covers Curves, Rates, Credit, Equity, FX and Labs. Open **Risk → Portfolio Risk** to revalue a book under one USD/EUR market snapshot. The [portfolio guide](docs/portfolio-risk.md) explains snapshot replay, risk measures and the API.

Under **China**, open **CNY Swap Curves** for FR007 and Shibor 3M calibration or **CGB Futures** for TS, TF, T and TL delivery analysis. The [China desk guide](docs/china-rates.md) covers API examples, units, calendar coverage and model assumptions.

## Tests

As of 3 December 2026, 14:36 Asia/Shanghai, the JQuanlib full suite is **1100/0/0/0**. Official cases are ported under official method names; expected values and tolerances are not relaxed. Official relative-comparison macros are treated as percentage-relative.

The official VanillaSwap suite from `swap.cpp` is complete (15 official cases, plus two retained engineering tests). BasisSwapRateHelpers is 24/24, including the former skip `testOvernightIborStubIndexBootstrap`.

## License

Released under the [Apache License 2.0](LICENSE). JQuant is an independent Java port and is not an official QuantLib project.
