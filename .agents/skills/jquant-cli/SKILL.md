---
name: jquant-cli
description: 使用 JQuant CLI 查询金融工具和输入结构，执行本地定价、利率曲线校准、国债期货交割分析、组合风险及批量情景重估。当用户要求用 JQuant 计算或复核金融数值、生成可重放的 JSON 或 NDJSON 请求时使用。
---

# JQuant CLI

**所有金融数值结论必须来自本次成功执行的 JQuant 命令输出。禁止心算、估算、套用记忆中的数字或用演示结果填补缺失行情。** 批量情景优先使用 `jquant batch`。

## 1. 先发现工具，再构造请求

下文用 `jquant` 代表已安装的命令。在仓库根目录，PowerShell 用 `.\jquant.cmd`，POSIX shell 用 `sh ./jquant`。也可直接调用 `java -jar jquant-service/target/jquant-service-1.0-SNAPSHOT-cli.jar`。若启动器返回 `NOT_BUILT`，在有 JDK 17 和 Maven 的仓库根目录运行 `mvn -pl jquant-service -am package -DskipTests`。无需启动 Web 服务。

```text
jquant list
jquant describe curve.cny
jquant example curve.cny FR007
```

1. 用 `list` 按 `name` 和 `description` 选择工具。需要一次获取所有工具的输入结构时用 `list --schemas`。只调用当前版本列出的名称。
2. 用 `describe TOOL` 检查 `inputSchema`、`presets[].id` 和 `example`。核对嵌套字段、必填项、枚举、单位与日期约束。结构校验通过后仍须执行计算，服务层还会检查业务规则。
3. 用 `example TOOL [PRESET]` 取得纯请求体。预设 ID 区分大小写，省略时返回第一个示例。`describe` 和 `example` 均不产生定价结论。仅在用户要求演示或同意示例假设时使用预设，并标明“演示数据”。
4. 单笔用 `run TOOL`。从标准输入、`--input FILE`、`--json OBJECT` 或 `--preset ID` 中选择一个输入源。省略输入参数会读取 stdin 至 EOF。用 JSON 序列化器写入 stdin 或文件，禁止把用户文本拼成 shell 命令。

```text
jquant run curve.cny --input request.json
jquant run curve.cny --preset FR007 --set /quotes/0/rate=0.0145 --select /nodes/0
jquant run portfolio.risk --preset demo --set /quoteRisk=true --select /result/total/pnl/QUOTE:USD:5Y
```

首行需要用户的完整请求文件，后两行为独立演示。`--set` 只能替换已有路径，右值须是合法 JSON，可重复使用。`--select` 按 JSON Pointer 提取输出，数组从 0 开始。输出结构未知时先看完整结果，确认币种、日期和路径后再筛选。单次响应可用 `--pretty`。

## 2. 金融约定与数值证据

| 项目 | 必须遵守的口径 |
| --- | --- |
| 利率、票息、利差、波动率 | 使用十进制 JSON 数字。4.25% 写作 `0.0425`，90 bp 利差写作 `0.009`，22% 波动率写作 `0.22`。不要传百分号、数值字符串或百分数点值。 |
| 基点与冲击 | 明确以 bp 计的字段保留基点数，如 `dv01BumpBps: 1`、`zeroBp: {"USD": 25}`。`spotRelative` 是相对变化，`volAbsolute` 是绝对增量。现汇下跌 5% 用 `-0.05`，波动率上升 2 个百分点用 `0.02`。 |
| 日期与期限 | 所有日期用 `YYYY-MM-DD`。区分估值、起息、结算、到期与配对日。曲线和交易的估值日按工具要求对齐。期限按字段传入，例如 `curve.cny` 用整数 `months`，`curve.ois` 报价用 `tenor` 字符串。 |
| 币种、方向与价格 | 核对报告币种、名义本金、买卖方向、带符号数量与 FX 报价方向。`usdPerEur` 是每欧元的美元数。`futures.cgb` 价格按每百元面值输入，`invoice` 为每百元交割款，`contractInvoiceCny` 为每手人民币交割款。 |

- 必要输入缺失、单位有歧义或市场数据时点不明时，先从已获授权的输入核实，仍不明确就询问。禁止自行补行情、改日期、换模型或默认使用预设。输入单位转换与情景构造使用可复核的程序处理。
- **只引用成功响应中存在且有效的字段。** 缺失、`null`、非有限值、失败或不适用均不得当成零。保留原始精度和符号，展示舍入或百分比格式化交给程序。脚本可组装输入、解析和格式化结果，不得自行计算金融结论。
- 优先取引擎直接返回的指标。例如组合净值用 `/result/total/npv`，损益用 `/result/total/pnl` 下的对应键。`KEY:USD:5Y` 移动零息曲线关键点，`QUOTE:USD:5Y` 移动市场报价后重建曲线。不要混用。国债期货的 `ctd` 与 `lowestNetBasis` 分别读取。
- 需要差额、收益率、汇总或敏感度时，先找直接返回该指标的命令或内置情景。若无对应输出，只列已验证的原始值，说明缺少哪项结果，禁止自行相减、折算或推导。命令不可用时明确报告阻塞，禁止编造结果。
- 报告数值时给出工具名、数据来源、相关日期、单位或币种，以及可复核的输出路径。批量结果附情景 ID。区分用户输入、演示假设和计算结果，避免回显敏感持仓。

## 3. 批量情景优先使用 NDJSON

多笔交易、参数扫描或多个独立情景，优先构造一组 NDJSON，交给同一个 `jquant batch` 进程。避免为每行启动 JVM。若同一组合需要相对基准的压力损益，将命名冲击写进 `portfolio.risk` 的 `stresses`，读取 `STRESS:<name>` 的引擎损益。每个组合请求最多 10 个压力情景。

1. 从已核实的基准请求复制完整对象。保留基准行，给每行分配唯一字符串或整数 `id`，只变更指定风险因子。
2. 每行一个紧凑 UTF-8 JSON 对象，最多 4 MiB。外层仅允许 `id`、`tool` 和二选一的 `input` 或 `preset`。`input` 是完整对象，`preset` 是演示 ID 字符串。禁止外层数组、跨行缩进、注释或额外字段。批量不支持 `--set`、`--select`、`--pretty`。
3. 写入 stdin 并逐行读取，或将下列演示保存为 `scenarios.ndjson` 后执行 `jquant batch --input scenarios.ndjson`。

```ndjson
{"id":"base","tool":"curve.cny","input":{"tradeDate":"2026-05-18","index":"FR007","quotes":[{"months":1,"rate":0.0141},{"months":3,"rate":0.0143}]}}
{"id":"short-up","tool":"curve.cny","input":{"tradeDate":"2026-05-18","index":"FR007","quotes":[{"months":1,"rate":0.0145},{"months":3,"rate":0.0143}]}}
```

每个非空行按顺序返回一条响应。以 `id` 匹配请求，用 `line` 定位原始行，尤其是解析失败、没有 `id` 的行。成功行从外层 `result` 读取，例如曲线首节点折现因子为 `/result/nodes/0/discount`。组合风险另有内层 `result`，批量净值路径为 `/result/result/total/npv`。核对每个预期 ID 恰好有一条响应，单列失败、重复或缺失项。

`market.snapshot` 的 ID 仅在同一进程的缓存中有效。需要按 ID 重放时，先在同一批处理进程读取快照响应，再写入引用该 ID 的请求。跨进程使用已保存的完整 `snapshot`。组合请求中 `snapshot` 与 `snapshotId` 只能有一个非空。

| 退出码 | 处理 |
| --- | --- |
| `0` | 解析 stdout，核实目标字段及单位。 |
| `2` | 检查参数、JSON、路径和业务校验。只修正有依据的问题。 |
| `3` | 计算失败或超时。报告失败原因，不沿用旧结果。 |
| `4` | 核对构建产物、文件和流。输出可能不完整。 |
| `5` | 批次中至少一条失败。继续解析 stdout 中所有行，保留成功项，修正后仅重试受影响的请求。 |

单笔失败从 stderr 读取 `error.code`、`error.exitCode`、`error.message`，批量失败从对应 stdout 行的 `error` 读取。不要合并两个输出流。
