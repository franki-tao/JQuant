<p align="center">
  <img src="docs/assets/jquant-banner.png" alt="JQuant — QuantLib for the JVM" width="100%">
</p>

<p align="center">
  <a href="https://github.com/franki-tao/JQuant"><img src="https://img.shields.io/badge/Java-17-38bdf8?style=flat-square&logo=openjdk&logoColor=white" alt="Java 17"></a>
  <a href="https://github.com/franki-tao/JQuant"><img src="https://img.shields.io/badge/Maven-3-34d399?style=flat-square&logo=apachemaven&logoColor=white" alt="Maven 3"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-94a3b8?style=flat-square" alt="Apache License 2.0"></a>
  <a href="#测试"><img src="https://img.shields.io/badge/JQuanlib%20tests-1035-38bdf8?style=flat-square" alt="JQuanlib tests 1035"></a>
</p>

**JQuant** 是 [QuantLib](https://www.quantlib.org/) 的 Java 实现：把机构日常定价用到的曲线、互换、波动率、债券、信用和期权接到 JVM 上，并用官方测试对齐数值。

它不是对 C++ 源码的逐行翻译，也不是 QuantLib 官方项目。核心库 **JQuanlib** 按官方语义实现；上面还有一层 Spring Boot 服务，以及一个本地 Workbench，用来直接跑曲线、债券、可转债和期权。

## 覆盖范围

| 类别 | 已经能做的 |
| --- | --- |
| 曲线与利率 | OIS、SOFR 期货、FRA、香草 / 零息互换、基差、交叉货币（含 MtM）、funding / COF 辅助、CMS |
| 波动率 | Cap / Floor、optionlet 剥离、欧式 / Bermudan swaption、波动率矩阵 / cube / ZABR |
| 债券 | 固息 / 浮息、可赎回、可转债、摊还债、债券远期、拟合债券曲线 |
| 信用与通胀 | CDS、违约概率曲线、CPI 债券 / 上下限 / 互换 |
| 外汇与期权 | FX Forward、欧式香草、障碍、亚式等 |

主干场景已经比较齐。更专项的模型（例如 GSR、Markov Functional）以及部分已有工具的官方补测，还没有全部跟进。

## 架构

```mermaid
flowchart LR
  W["jquant-web<br/>Vite / React Workbench"] --> S["jquant-service<br/>Spring Boot + OpenAPI"]
  S --> C["JQuanlib<br/>Java 17 定价内核"]
```

Workbench 目前有四个实验室：Yield Curves、Convertibles、Fixed-Rate Bonds、Option Engine Lab。

## 快速开始

需要 **JDK 17** 和 **Maven**。跑 Workbench 时还需要 **Node.js**。

核心库测试：

```bash
mvn -f JQuanlib/pom.xml test
```

把核心库装进本地 Maven 仓库：

```bash
mvn -f pom.xml -pl JQuanlib install -DskipTests
```

在 Windows 上启动 Workbench，运行仓库根目录的 `start-jquant.bat`。它会拉起后端 `:8080` 和前端 `:5173`，并打开界面：

- Workbench UI：<http://localhost:5173>
- Swagger / OpenAPI：<http://localhost:8080/swagger-ui.html>

## 测试

截至 2026 年 12 月，`JQuanlib` 全量回归是 **1035** 个用例通过，另有 1 个既有跳过项。官方用例按官方方法名移植，期望值和公差不放宽；官方相对比较宏按百分比相对处理。

## 许可

代码以 [Apache License 2.0](LICENSE) 发布。JQuant 是独立的 Java 移植，与 QuantLib 官方项目没有从属关系。
