<p align="center">
  <img src="docs/assets/jquant-banner.png" alt="JQuant — QuantLib for the JVM" width="100%">
</p>

<p align="center">
  <a href="https://github.com/franki-tao/JQuant"><img src="https://img.shields.io/badge/Java-17-38bdf8?style=flat-square&logo=openjdk&logoColor=white" alt="Java 17"></a>
  <a href="https://github.com/franki-tao/JQuant"><img src="https://img.shields.io/badge/Maven-3-34d399?style=flat-square&logo=apachemaven&logoColor=white" alt="Maven 3"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-94a3b8?style=flat-square" alt="Apache License 2.0"></a>
  <a href="#offline-cli"><img src="https://img.shields.io/badge/CLI%20tools-21-38bdf8?style=flat-square" alt="21 CLI tools"></a>
</p>

**JQuant** is an independent Java implementation of [QuantLib](https://www.quantlib.org/). Its **JQuanlib** core powers the local workbench, REST API and offline CLI. You can bootstrap curves, price trades and replay portfolio stress tests against a saved market snapshot.

[Quick start](#quick-start) · [Workbench tutorial](docs/workbench-tutorial.md) · [Agent skill](.agents/skills/jquant-cli/SKILL.md) · [Market validation](#market-validation)

## Coverage

| Area | What's included |
| --- | --- |
| Curves and rates | OIS, SOFR futures, FRA, vanilla and zero-coupon swaps, basis swaps, cross-currency (including MtM), funding / COF helpers, CMS, range accrual |
| [CNY swap curves](docs/workbench-tutorial.md#18-cny-swap-curves) | Bootstrap FR007 and Shibor 3M curves from par swap quotes |
| [Chinese government bond futures](docs/workbench-tutorial.md#19-cgb-futures) | Screen TS, TF, T and TL baskets, compute conversion factors and compare implied repo and net basis |
| [Portfolio risk](docs/workbench-tutorial.md#17-portfolio-risk-and-market-snapshots) | Replay USD/EUR snapshots, revalue positions by trade and book, compare key-rate and market-quote shocks, and run joint stress scenarios |
| Volatility and short-rate models | Cap / floor, optionlet stripping, European and Bermudan swaptions, volatility matrix / cube / ZABR, GSR, Markov Functional |
| Bonds | Fixed- and floating-rate, callable, convertibles, amortizing, bond forwards, fitted bond curves |
| Credit and inflation | CDS, default-probability curves, CPI bonds / caps / floors / swaps |
| FX, equity, and options | FX forwards, equity total return swaps, European vanillas, barriers, Asians, and related engines |

## Architecture

```mermaid
flowchart LR
  W["jquant-web<br/>Vite / React Workbench"] --> S["jquant-service<br/>Spring Boot + OpenAPI"]
  S --> P["Java pricing services"]
  CLI["JQuant CLI<br/>JSON and NDJSON"] --> P
  P --> C["JQuanlib<br/>Java 17 pricing core"]
```

The root Maven build produces JQuanlib, the Spring Boot service and a standalone CLI jar. The React workbench is a separate npm app.

## Quick start

Build from the repository root with **JDK 17** and **Maven**. Only the web workbench needs **Node.js**.

### Offline CLI

In PowerShell, list the 21 tools, inspect the government bond futures schema and try the demo presets. The CLI runs locally without starting the web service.

```powershell
mvn -pl jquant-service -am package -DskipTests
.\jquant.cmd list --pretty
.\jquant.cmd describe futures.cgb --pretty
.\jquant.cmd example futures.cgb T --select /basket/0 --pretty
.\jquant.cmd run futures.cgb --preset T --select /ctd
.\jquant.cmd run portfolio.risk --preset demo --select /result/total/npv
.\jquant.cmd run portfolio.risk --preset demo --set /quoteRisk=true --select /result/total/pnl/QUOTE:USD:5Y
```

On macOS and Linux, substitute `sh ./jquant` for `.\jquant.cmd`. The last command bumps the five-year USD market quote by 1 bp, rebuilds the curve and returns the portfolio P&L. The [CLI tutorial](docs/workbench-tutorial.md#20-jquant-cli) covers file input, JSON Pointer paths and exit codes.

![PowerShell demo showing a deliverable bond, the cheapest-to-deliver selection, portfolio NPV and five-year USD quote risk](docs/assets/workbench-tutorial/37-cli-portfolio.jpg)

### Agents and batch pricing

The [JQuant CLI skill](.agents/skills/jquant-cli/SKILL.md) guides agents that can run local commands. Use `list` to find a tool, `describe` to check its schema and `example` to inspect a request before pricing it with `run`.

- Supply rates as decimals (`0.0425` for 4.25%) and dates as `YYYY-MM-DD`. For fields measured in basis points, use `25` for a 25 bp shock.
- Report financial figures only from successful command output. Never fill missing values with mental arithmetic or demo quotes.
- For independent scenarios, send one UTF-8 JSON object per line to `batch`. Give each request a unique `id` and check each response for `result` or `error`. For joint shocks on one portfolio, use `portfolio.risk` with named `stresses`.

To [replay a snapshot](docs/workbench-tutorial.md#replay-a-snapshot), reuse its cached `snapshotId` within the same batch process. Across processes, supply the saved `snapshot` object instead.

### Java library

Install the core library into your local Maven repository.

```bash
mvn -f pom.xml -pl JQuanlib install -DskipTests
```

### Web workbench

On Windows, run [start-jquant.bat](start-jquant.bat) from the repository root. It starts Spring Boot and Vite, then opens the workbench.

- Workbench UI: <http://localhost:5173>
- Swagger / OpenAPI: <http://localhost:8080/swagger-ui.html>

The [illustrated tutorial](docs/workbench-tutorial.md) covers all eight desks. Start with [Yield Curves](docs/workbench-tutorial.md#1-yield-curves) to publish USD SOFR and EUR ESTR curves for the session. FRNs and NDFs use the USD curve, OIS uses the selected currency's curve, and FX options use both.

## Market validation

Replay [seven historical cases](examples/market-validation/jquant-public.ndjson) in one JVM after building the CLI. The inputs are stored in the repository and require no market data connection.

```powershell
.\jquant.cmd batch --input examples/market-validation/jquant-public.ndjson
```

To compare results with published values, run the [PowerShell script](examples/market-validation/Test-JQuant.ps1) on Windows from the repository root. It runs the batch and a separate [Java yield-pricing check](examples/market-validation/TreasuryCheck.java). Both files link to the source announcements. If your local Maven repository is outside `$HOME/.m2/repository`, pass its path with `-MavenRepo`.

```powershell
.\examples\market-validation\Test-JQuant.ps1
```

| Cases | What the checks verify |
| --- | --- |
| TS2606, TS2609, TL2606, TL2609, TL2612 | Conversion factors match the published values to four decimal places. Futures prices, cash prices and repo rates are placeholders. The checks cover conversion factors only. |
| US Treasury 91282CKQ3, original issue and reopening | Java yield pricing with `SimpleThenCompounded` matches both published clean prices to six decimal places. The CLI also checks the original issue price. |

**Reading `DIFF` on the reopening.** The 2024-06-17 settlement falls between coupon dates. The Treasury convention uses simple interest for the first partial period and compounding thereafter. The script prints the CLI flat-curve and fully compounded yield prices for comparison. Those two differences are expected. A mismatch in the `SimpleThenCompounded` check fails the script.

## Tests

Run the core library suite from the repository root.

```bash
mvn -f JQuanlib/pom.xml test
```

After [installing the core library](#java-library), run the service and CLI tests.

```bash
mvn -f jquant-service/pom.xml test
```

| Suite | Recorded run | Passed | Failures | Errors | Skipped |
| --- | --- | ---: | ---: | ---: | ---: |
| JQuanlib core | 2026-12-03 | 1,100 | 0 | 0 | 0 |
| Service and CLI | [3117905](https://github.com/franki-tao/JQuant/commit/3117905ed158f4ae4ac080e378a7baeb69030610) | 171 | 0 | 0 | 0 |

Ported QuantLib tests keep the original method names, expected values and tolerances. Relative comparisons use the percentage convention from the upstream macros.

The official VanillaSwap suite from `swap.cpp` is complete (15 official cases, plus two retained engineering tests). BasisSwapRateHelpers is 24/24, including the former skip `testOvernightIborStubIndexBootstrap`.

## License

Released under the [Apache License 2.0](LICENSE). JQuant is an independent Java port and is not an official QuantLib project.
