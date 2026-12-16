---
status: review-packet
generated-by: docs-node-1
---

# 文档审核包 — mystudent

> 生成时间：2026-12-16 09:24:34　|　审核人请在「待我确认」点开本文件逐条审核。
> 审核要点：反推内容是否补原文、needs-review 项是否决断、代码不一致是否另开 issue。
> 要改正文：打开本 run「工作区」Tab 的 VS Code 直接编辑对应原子文件，改完回弹窗点通过。

## 待审清单

| 状态 | 文件 |
| --- | --- |
| draft | PROJECT_MAP.md |
| draft | STRUCTURE_REPORT.md |
| draft | decisions/adr-0001-log4j2-appender-over-agent.md |
| draft | decisions/adr-0002-at-least-once-offset.md |
| draft | decisions/adr-0003-jdk-httpclient-over-es-client.md |
| draft | decisions/adr-0004-daily-index-utc.md |
| draft | decisions/adr-0005-availability-over-delivery.md |
| draft | decisions/adr-0006-consumer-logging-isolation.md |
| draft | flows/flow-consumer-batch-commit-retry.md |
| draft | flows/flow-graceful-shutdown.md |
| draft | flows/flow-log-to-es-end-to-end.md |
| needs-review | learnings/lessons/lesson-001-app-name-default-mismatch.md |
| needs-review | learnings/lessons/lesson-002-log4j2-plugin-discovery.md |
| draft | learnings/lessons/lesson-003-logger-name-as-partition-key.md |
| needs-review | learnings/lessons/lesson-004-seek-back-on-rebalance.md |
| draft | learnings/lessons/lesson-005-partial-bulk-failure-not-retried.md |
| draft | prd/prd-0001-log-pipeline-scope.md |
| draft | runbooks/runbook-es-write-troubleshooting.md |
| draft | runbooks/runbook-local-bringup.md |
| draft | specs/spec-consumer-config.md |
| draft | specs/spec-es-bulk-indexing.md |
| draft | specs/spec-kafka-log-appender.md |
| draft | specs/spec-log-event-schema.md |

---

## 文档全文

### PROJECT_MAP.md

```markdown
---
title: mylog 项目地图（索引）
status: draft
layer: index
updated: 2026-12-16
owner: ai-project-doc-init
---

# mylog · 项目地图

> 本文件是**索引/指针**，不是内容仓库。事实细节一律落在 `docs/` 下各原子文件中。
> 全仓 AI 产出均为 `status: draft`，只有人工 review 后才能改 `verified`。

## A. 技术栈与运行形态

| 维度 | 事实 | 依据 |
| --- | --- | --- |
| 构建 | Maven，单模块 jar，`com.example:mylog:0.1.0-SNAPSHOT` | `pom.xml` |
| 语言级别 | Java 17（`maven.compiler.release=17`） | `pom.xml` |
| 打包产物 | `target/classes` + `target/lib/*`（`maven-dependency-plugin` copy-dependencies） | `pom.xml` |
| 进程形态 | 两个独立 `main` 进程：采样端（producer）、消费端（consumer）。**无自有 HTTP 服务、无前端、无小程序** | `producer/LogProducerApp.java`、`consumer/LogConsumerToEs.java` |
| 核心依赖 | `kafka-clients 3.7.0`、`log4j-core/api 2.23.1`、`jackson-databind 2.17.1`、`slf4j-api 2.0.13` + `slf4j-simple`(runtime)、`junit-jupiter 5.10.2`(test) | `pom.xml` |
| 中间件 | Kafka（KRaft 单节点，3 分区，自动建 topic）、Elasticsearch 8.13.4（单节点，关闭 xpack security） | `docker-compose.yml` |
| 数据协议 | Kafka value 为 JSON 字符串；ES 写入走 `_bulk` NDJSON over REST | `KafkaLogAppender.toJson`、`EsBulkWriter.buildBulkBody` |

链路一句话：`业务代码 log4j2 → KafkaLogAppender → Kafka(topic app-logs) → LogConsumerToEs → ES(_bulk)`。

## B. 页面 / 路由

**无。** 本仓库不提供 Web 页面、不暴露 HTTP 接口、不含小程序 `pages`。
唯一的对外网络调用方向是**出站**：消费端 → ES REST（`POST /_bulk?refresh=false`）。
若上游需要「页面/路由」清单，此处结论为「不适用」，请勿臆造接口。

## C. 可执行入口与组件边界

| 入口 / 组件 | 全限定类名 | 职责 | 文档 |
| --- | --- | --- | --- |
| 采样端示例业务 | `com.example.mylog.producer.LogProducerApp` | 演示业务只打日志、不感知 Kafka；`-Dcount=N` 控制条数 | `flows/flow-log-to-es-end-to-end.md` |
| log4j2 插件 | `com.example.mylog.appender.KafkaLogAppender` | 把 `LogEvent` 序列化为 JSON 异步发 Kafka | `specs/spec-kafka-log-appender.md` |
| 消费端主循环 | `com.example.mylog.consumer.LogConsumerToEs` | poll → 攒批 → 写 ES → 提交 offset | `flows/flow-consumer-batch-commit-retry.md` |
| ES 批量写入 | `com.example.mylog.consumer.EsBulkWriter` | NDJSON `_bulk`、按天索引、失败计数 | `specs/spec-es-bulk-indexing.md` |
| 索引模板 | `es/logs-index-template.json` | `mylog-logs-*` 的 composable index template | `specs/spec-es-bulk-indexing.md` |
| 单测 | `com.example.mylog.consumer.EsBulkWriterTest` | JDK `HttpServer` 打桩验证 `_bulk` 报文 | `specs/spec-es-bulk-indexing.md` |

## D. 关键口径（最容易踩错的常量）

| 口径 | 值 | 依据 |
| --- | --- | --- |
| Kafka topic | `app-logs` | `KafkaLogAppender.createAppender`、`Config.fromEnv` |
| 消费组 | `mylog-es-sink` | `Config.fromEnv` |
| 索引命名 | `<ES_INDEX_PREFIX>-yyyy.MM.dd`，日期取文档 `@timestamp` 前 10 字符，缺失取当天 UTC | `EsBulkWriter.indexFor` |
| 索引前缀默认 | `mylog-logs` | `Config.fromEnv` |
| 批量触发 | `buffer.size() >= BATCH_SIZE(500)` **或** 距上次写入 `>= FLUSH_INTERVAL_MS(2000)` | `LogConsumerToEs.main` |
| offset 语义 | 至少一次：`enable.auto.commit=false`，`_bulk` 返回后 `commitSync`；异常则 `seek` 回本批起点 | `LogConsumerToEs.flush` |
| 生产端可靠性 | `acks=1`、`max.block.ms=5000`、`request.timeout.ms=5000`、`delivery.timeout.ms=10000`、`compression=gzip` | `KafkaLogAppender.start` |
| 生产端降级 | 序列化/发送异常只写 stderr，**不抛给业务线程** | `KafkaLogAppender.append` |
| 索引模板 | 3 shard / 0 replica / `refresh_interval=5s` | `es/logs-index-template.json` |
| 消费端日志出口 | `slf4j-simple` → stderr，不回灌 Kafka（防回环） | `pom.xml` 注释、`log4j2.xml` 中 `org.apache.kafka` 设为 WARN |
| 采样端 app 默认值 | `log4j2.xml` 给 `mylog-producer`；`KafkaLogAppender` 代码兜底为 `mylog-app`（**两者不一致，见 lesson-001**） | `log4j2.xml` vs `KafkaLogAppender:83` |

## 文档索引

### 需求 / 范围
- `prd/prd-0001-log-pipeline-scope.md` — 这条链路要解决什么、明确不做什么

### 规格
- `specs/spec-log-event-schema.md` — 日志文档字段表（采样端产出 + 消费端补充）
- `specs/spec-kafka-log-appender.md` — log4j2 插件参数、生产端可靠性参数
- `specs/spec-es-bulk-indexing.md` — `_bulk` 报文、索引命名、模板、返回解析
- `specs/spec-consumer-config.md` — 消费端全部环境变量与默认值

### 流程
- `flows/flow-log-to-es-end-to-end.md` — 端到端一次日志的旅程
- `flows/flow-consumer-batch-commit-retry.md` — 攒批 / 提交 / 回退重试
- `flows/flow-graceful-shutdown.md` — Ctrl-C 到数据写完的停机路径

### 决策（ADR）
- `decisions/adr-0001-log4j2-appender-over-agent.md`
- `decisions/adr-0002-at-least-once-offset.md`
- `decisions/adr-0003-jdk-httpclient-over-es-client.md`
- `decisions/adr-0004-daily-index-utc.md`
- `decisions/adr-0005-availability-over-delivery.md`
- `decisions/adr-0006-consumer-logging-isolation.md`

### 运行手册
- `runbooks/runbook-local-bringup.md` — 本地起 Kafka/ES、建模板、编译、跑通、校验
- `runbooks/runbook-es-write-troubleshooting.md` — ES 写失败 / 重复 / 无数据的排查顺序

### 经验教训
- `learnings/lessons/lesson-001-app-name-default-mismatch.md`
- `learnings/lessons/lesson-002-log4j2-plugin-discovery.md`
- `learnings/lessons/lesson-003-logger-name-as-partition-key.md`
- `learnings/lessons/lesson-004-seek-back-on-rebalance.md`
- `learnings/lessons/lesson-005-partial-bulk-failure-not-retried.md`

### 元信息
- `STRUCTURE_REPORT.md` — 本次初始化清单与待审项
```

### STRUCTURE_REPORT.md

```markdown
---
title: 本次 AI 文档初始化结构报告
status: draft
layer: meta
updated: 2026-12-16
tool: ai-project-doc-init
mode: 回填（仓库原无 docs/）
---

# STRUCTURE_REPORT · mylog

## 0. 本次运行的事实边界

- 仓库此前**不存在 `docs/`**，因此本次为**全新回填**，无任何 `verified` 文件被改动。
- 本环境**没有 JDK / Maven / Docker**，所以：
  - 未执行 `mvn package` / `mvn test`；
  - 未实际启动 Kafka、ES 或任一 Java 进程；
  - 所有「预期行为」均来自**源码静态阅读**，不是运行验证。
- 未修改任何业务代码（`src/`、`pom.xml`、`docker-compose.yml`、`es/` 全部只读）。

## 1. 扫描依据

| 扫描对象 | 覆盖情况 |
| --- | --- |
| `pom.xml` | ✅ 依赖、JDK 17、打包方式、插件 |
| `docker-compose.yml` | ✅ Kafka 3.7 KRaft、ES 8.13.4、端口、分区数 |
| `README.md` | ✅ 链路、配置表、设计取舍、未包含项 |
| `src/main/resources/log4j2.xml` | ✅ appender 装配、env 占位符、logger 级别 |
| `KafkaLogAppender.java` | ✅ 全文 |
| `LogProducerApp.java` | ✅ 全文 |
| `LogConsumerToEs.java` | ✅ 全文（含内部 `Config`） |
| `EsBulkWriter.java` | ✅ 全文 |
| `EsBulkWriterTest.java` | ✅ 全文（4 个用例） |
| `es/logs-index-template.json` | ✅ 全文 |
| 前端路由 / Controller / 小程序 pages | ⛔ **不存在**。本仓库无 Web 层，`PROJECT_MAP` B 段写为「不适用」，未编造接口 |

## 2. 产出清单

### 索引
| 文件 | 状态 | 说明 |
| --- | --- | --- |
| `docs/PROJECT_MAP.md` | draft | A 技术栈 / B 页面路由(不适用) / C 入口与边界 / D 关键口径 / 全文索引；约 130 行，≤200 |

### PRD
| 文件 | 状态 |
| --- | --- |
| `docs/prd/prd-0001-log-pipeline-scope.md` | draft |

### 规格 specs
| 文件 | 状态 |
| --- | --- |
| `docs/specs/spec-log-event-schema.md` | draft |
| `docs/specs/spec-kafka-log-appender.md` | draft |
| `docs/specs/spec-es-bulk-indexing.md` | draft |
| `docs/specs/spec-consumer-config.md` | draft |

### 流程 flows
| 文件 | 状态 |
| --- | --- |
| `docs/flows/flow-log-to-es-end-to-end.md` | draft |
| `docs/flows/flow-consumer-batch-commit-retry.md` | draft |
| `docs/flows/flow-graceful-shutdown.md` | draft |

### 决策 decisions
| 文件 | 状态 |
| --- | --- |
| `docs/decisions/adr-0001-log4j2-appender-over-agent.md` | draft |
| `docs/decisions/adr-0002-at-least-once-offset.md` | draft |
| `docs/decisions/adr-0003-jdk-httpclient-over-es-client.md` | draft |
| `docs/decisions/adr-0004-daily-index-utc.md` | draft |
| `docs/decisions/adr-0005-availability-over-delivery.md` | draft |
| `docs/decisions/adr-0006-consumer-logging-isolation.md` | draft |

### 运行手册 runbooks
| 文件 | 状态 |
| --- | --- |
| `docs/runbooks/runbook-local-bringup.md` | draft |
| `docs/runbooks/runbook-es-write-troubleshooting.md` | draft |

### 经验教训 learnings
| 文件 | 状态 | 主题 |
| --- | --- | --- |
| `docs/learnings/lessons/lesson-001-app-name-default-mismatch.md` | **needs-review** | `app` 默认值两处不一致 |
| `docs/learnings/lessons/lesson-002-log4j2-plugin-discovery.md` | **needs-review** | 插件扫描路径未显式配置 |
| `docs/learnings/lessons/lesson-003-logger-name-as-partition-key.md` | draft | logger 名作 key 导致分区倾斜 |
| `docs/learnings/lessons/lesson-004-seek-back-on-rebalance.md` | **needs-review** | seek 回退 × 再均衡未验证 |
| `docs/learnings/lessons/lesson-005-partial-bulk-failure-not-retried.md` | draft | 部分失败静默丢弃 |

### 元信息
| 文件 | 状态 |
| --- | --- |
| `docs/STRUCTURE_REPORT.md` | draft（本文件） |

合计：**22 个内容文件 + 1 个本报告 = 23 个文件，全部未 verified**
（PROJECT_MAP 1、prd 1、specs 4、flows 3、decisions 6、runbooks 2、learnings 5，加 STRUCTURE_REPORT）。

其中 `status: needs-review` 3 个，其余 20 个为 `status: draft`。

## 3. 待人工 review 的 draft 列表

全部 22 份内容文件（含 PROJECT_MAP）均为 draft / needs-review，需逐份确认。优先级建议如下。

### P0 · 必须人工裁定（`needs-review`，AI 明确不猜）

| # | 文件 | 需要人回答什么 |
| --- | --- | --- |
| 1 | `learnings/lessons/lesson-001-app-name-default-mismatch.md` | `app` 的**意图默认值**是 `mylog-producer` 还是 `mylog-app`？是否需要统一？ |
| 2 | `learnings/lessons/lesson-002-log4j2-plugin-discovery.md` | 实际编译后 `Log4j2Plugins.dat` 是否生成？要不要在 `<Configuration>` 加 `packages`？ |
| 3 | `learnings/lessons/lesson-004-seek-back-on-rebalance.md` | 三点静态推演（seek on revoked partition / 无 RebalanceListener / 5min poll 上限）是否曾真实发生？ |

### P1 · 疑似缺陷，需判定是否修复

| # | 文件 | 疑点 |
| --- | --- | --- |
| 4 | `specs/spec-es-bulk-indexing.md` §6.1 | fallback 索引名 `mylog-logs-2026-12-16`（连字符）与主路径 `mylog-logs-2026.12.09`（点）风格不一致——是否 bug |
| 5 | `specs/spec-es-bulk-indexing.md` §6 其它细节 | `parse_error` 未显式映射、`mdc` 为 dynamic object 的字段爆炸风险 |
| 6 | `flows/flow-consumer-batch-commit-retry.md` §语义拆解 3 | `commitSync` 失败被统一日志为「ES 批量写入失败」，排查易误判 |
| 7 | `learnings/lessons/lesson-005-partial-bulk-failure-not-retried.md` | 部分失败静默丢弃是否为可接受取舍 |

### P2 · 事实性文档，请确认无失真

| # | 文件 |
| --- | --- |
| 8 | `PROJECT_MAP.md`（A/B/C/D 四段口径） |
| 9 | `prd/prd-0001-log-pipeline-scope.md`（尤其「明确不做」是否仍成立） |
| 10 | `specs/spec-log-event-schema.md` |
| 11 | `specs/spec-kafka-log-appender.md` |
| 12 | `specs/spec-consumer-config.md` |
| 13 | `flows/flow-log-to-es-end-to-end.md` |
| 14 | `flows/flow-graceful-shutdown.md` |
| 15 | `decisions/adr-0001` ~ `adr-0006`（6 份，均为从代码反推的「决策」，需决策人确认是否属实） |
| 16 | `runbooks/runbook-local-bringup.md`（命令未执行验证） |
| 17 | `runbooks/runbook-es-write-troubleshooting.md`（排查路径基于日志文案） |

## 4. 已知缺口（本次未覆盖，建议后续补）

| 缺口 | 原因 |
| --- | --- |
| CI / 发布流程文档 | 仓库无 `.github/workflows`、无 Dockerfile |
| 生产部署形态 | 仓库只有本地 compose，无 k8s/ansible 等产物 |
| ILM / 索引清理 runbook | README 明确未包含 ILM |
| 监控指标口径 | 代码无 metrics 埋点 |
| 构建与测试实测证据 | 环境无 JDK/Maven |

## 5. 本次未做的事（合规声明）

- 未把任何文件标为 `verified`。
- 未修改 `src/`、`pom.xml`、`docker-compose.yml`、`es/`、`README.md`。
- 未创建 `modules/*/docs`（本仓库也无多模块）。
- 未执行 git commit。

---

待人工审核：22 个 draft 文件（19 个 `status: draft` + 3 个 `status: needs-review`），外加本报告 1 个
```

### decisions/adr-0001-log4j2-appender-over-agent.md

```markdown
---
title: ADR-0001 采样用 log4j2 Appender 而非日志采集 Agent
status: draft
layer: decision
sources:
  - README.md
  - pom.xml
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
updated: 2026-12-16
---

# ADR-0001 · 采样用 log4j2 Appender 而非日志采集 Agent

## 状态

draft（AI 从代码与 README 推断，未经决策人确认）

## 背景

需要把业务日志送进 Kafka。常见两条路：
1. 部署独立采集 Agent（Filebeat / Fluent Bit / Vector）读日志文件；
2. 在应用内用日志框架的 Appender 直接发送。

## 决策

选择 **方式 2**：自定义 log4j2 `@Plugin` 的 `KafkaLogAppender`，在 `log4j2.xml` 中声明启用。

## 依据（来自代码/README 的事实）

- 仓库只依赖 `log4j-core` / `log4j-api` / `kafka-clients`，未出现任何 Agent 配置或 sidecar。
- `KafkaLogAppender` 直接持有 `KafkaProducer`，`append()` 里 `send`。
- README 强调「业务代码完全不用感知 Kafka」。

## 权衡

| | Appender（已选） | Agent |
| --- | --- | --- |
| 接入成本 | 应用加依赖 + 改 log4j2.xml | 部署运维 |
| 结构化程度 | 高（直接构造 JSON、带 MDC） | 依赖日志格式解析 |
| 与进程生命周期 | 绑死（进程挂则采集停） | 解耦 |
| 阻塞风险 | 有（`max.block.ms=5s`） | 无 |
| 多语言支持 | 仅 Java log4j2 | 通用 |

## 后果

- **正面**：MDC / 异常堆栈天然结构化，无需正则解析日志行。
- **负面**：Kafka 不可用时会在元数据阶段阻塞业务最多 5s；应用需引入 Kafka 客户端依赖；
  非 log4j2 的应用（如 logback）无法直接复用。
- 缓解：README 建议生产环境增加本地磁盘缓冲或双写兜底（**尚未实现**）。

## 待确认

- 是否允许业务应用引入 Kafka 客户端依赖（有依赖治理的团队可能不允许）。
```

### decisions/adr-0002-at-least-once-offset.md

```markdown
---
title: ADR-0002 消费端采用至少一次语义（成功后提交 offset）
status: draft
layer: decision
sources:
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
  - README.md
updated: 2026-12-16
---

# ADR-0002 · 消费端采用至少一次语义

## 状态

draft

## 背景

消费端把 Kafka 消息写入 ES。ES 没有跨写入的天然事务，offset 提交与 ES 写入之间存在不可原子化的窗口。

## 决策

- `enable.auto.commit = false`（`LogConsumerToEs.main` 第 52 行）。
- 批量 `_bulk` 返回成功后，调用 `consumer.commitSync(Duration.ofSeconds(10))`。
- 写入异常时 `seek` 回本批各分区的**最小 offset** 并等待 `RETRY_BACKOFF_MS` 后重试。

## 依据

README「设计取舍」：

> 至少一次语义：`enable.auto.commit=false`，`_bulk` 成功后 `commitSync`；写失败会 `seek` 回本批起点重试，
> 可能产生少量重复文档，日志场景可接受（需要精确一次时应基于业务 ID 做 `_id` 幂等）。

## 权衡

| 语义 | 做法 | 重复 | 丢失 |
| --- | --- | --- | --- |
| 至多一次 | 先提交后写 | 无 | 进程崩溃会丢 |
| **至少一次（已选）** | 先写后提交 | 有（重放） | 基本不丢 |
| 精确一次 | 业务 ID 做 `_id` + ES 幂等 | 无 | 需额外设计 |

## 后果

- 需要在检索侧接受重复文档。当前 `_bulk` 的 action 是 `{"index":{...}}` **不带 `_id`**，
  因此 ES 每次生成新 `_id`，重复写入 = 重复文档，**无法去重**。
- 若将来要求去重，应改为 `{"index":{"_id":"<业务ID>"}}`，代价是牺牲写入吞吐。

## 附带的取舍

在部分失败（`errors=true`）时，代码**仍然提交 offset**（注释：「即使个别文档失败也已尝试过，
提交 offset 避免整批反复重试卡死」）。这等于**放弃失败条目**，见 `lesson-005`。

## 待确认

- 日志场景是否真的能接受重复？若下游做统计（如错误数告警），重复会放大计数。
```

### decisions/adr-0003-jdk-httpclient-over-es-client.md

```markdown
---
title: ADR-0003 消费端用 JDK HttpClient 而非 Elasticsearch 官方客户端
status: draft
layer: decision
sources:
  - src/main/java/com/example/mylog/consumer/EsBulkWriter.java
  - pom.xml
  - README.md
updated: 2026-12-16
---

# ADR-0003 · 消费端用 JDK HttpClient 而非 ES 官方客户端

## 状态

draft

## 背景

向 ES 批量写入可用：
1. `elasticsearch-java` / `RestHighLevelClient`（官方客户端，含 `BulkRequest`）；
2. 直接构造 NDJSON 打 `_bulk` REST。

## 决策

选择 **2**：`java.net.http.HttpClient` + 手写 NDJSON。

## 依据

README：

> 不依赖 ES 官方客户端，消费端用 JDK 自带 `HttpClient` 调 REST 接口。

`pom.xml` 中确实无任何 `co.elastic.clients` 或 `org.elasticsearch` 依赖。

## 权衡

| | JDK HttpClient（已选） | 官方客户端 |
| --- | --- | --- |
| 依赖体积 | 0 新增（JDK 17 自带） | 数十 MB（含 Lucene 部分） |
| 版本耦合 | 无（REST 稳定） | 需与 ES 版本对齐 |
| 类型安全 | 无，手拼 JSON / 手解析响应 | 强类型 |
| 连接池/重试 | 需自建 | 内置 |
| 认证 | 只有 Basic（手写 base64） | API Key / TLS / Cloud |

## 后果

- **正面**：依赖极轻，ES 升级到 8.x/9.x 大概率不用改代码。
- **负面**：
  - `parseResult` 需手动遍历 `items[].index.status` 判断失败（已实现）。
  - 只支持 Basic 认证，不支持 ApiKey / TLS 双向认证。
  - 无内置重试/熔断，全部靠 `LogConsumerToEs.flush` 的 seek 重放。
  - `HttpClient` 连接超时（5s）与请求超时（`ES_TIMEOUT_SECONDS`）分离，需分别认知。

## 待确认

- 生产 ES 若启用 TLS 或 ApiKey，此方案需要扩展（当前代码不支持）。
```

### decisions/adr-0004-daily-index-utc.md

```markdown
---
title: ADR-0004 索引按天滚动且日期取文档 @timestamp（UTC）
status: draft
layer: decision
sources:
  - src/main/java/com/example/mylog/consumer/EsBulkWriter.java
  - es/logs-index-template.json
updated: 2026-12-16
---

# ADR-0004 · 索引按天滚动且日期取文档 `@timestamp`（UTC）

## 状态

draft

## 背景

日志量随时间增长，需要可滚动、可删除、可隔离的索引策略。

## 决策

`EsBulkWriter.indexFor`：

- 索引名 `<ES_INDEX_PREFIX>-yyyy.MM.dd`，默认前缀 `mylog-logs`；
- 日期取**文档自身的 `@timestamp`** 前 10 字符（UTC，ISO-8601），而非消费时的服务器时间；
- 无合法时间戳时退化为**当天 UTC**。

配套 `es/logs-index-template.json` 以 `mylog-logs-*` 为 pattern。

## 依据

- 用文档时间而非消费时间：避免消费滞后时日志落错日期桶（例如 23:59 产生的日志在 00:01 被消费）。
- UTF/UTC：`@timestamp` 由 `Instant` 生成，天然 UTC，避免时区漂移。

## 权衡

| | 文档时间（已选） | 消费时间 |
| --- | --- | --- |
| 迟到消息 | 落到正确日期 | 落错桶 |
| 与 ES ILM 配合 | 良好（按事件时间滚动） | 偏差 |
| 乱序回填 | 会在已滚动的旧索引上写入 | 简单 |

## 后果

- **正面**：历史补数（replay 旧 offset）会写回历史索引，语义正确。
- **负面**：
  1. fallback 分支用 `LocalDate.now(UTC)` 直接拼接得到 `mylog-logs-2026-12-16`（连字符），
     与主分支 `mylog-logs-2026.12.09`（点）**命名风格不一致**（详见 `spec-es-bulk-indexing.md` §6）。
     虽然仍匹配模板，但会让运维按日期查找索引时困惑。
  2. 按天索引数量随天数线性增长，**当前未配置 ILM**（README 明确「未包含索引生命周期」），
     需要人工清理，否则长期会耗尽集群分片数。

## 待确认

- fallback 命名是否应统一为点分隔（疑似 bug）。
- 是否需要上线 ILM 或至少一个清理 runbook（当前 runbook 未覆盖删除）。
```

### decisions/adr-0005-availability-over-delivery.md

```markdown
---
title: ADR-0005 采样端优先可用性而非投递保证
status: draft
layer: decision
sources:
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
  - README.md
updated: 2026-12-16
---

# ADR-0005 · 采样端优先可用性而非投递保证

## 状态

draft

## 背景

日志采集处于业务请求路径上（`log.info` 是同步调用）。如果 Kafka 抖动导致日志调用阻塞或抛错，会直接影响业务 SLA。

## 决策

在 `KafkaLogAppender` 中：

1. `acks = 1`（不等 ISR 全体确认）；
2. `max.block.ms = 5000`（元数据获取最多阻塞 5s）；
3. `request.timeout.ms = 5000`、`delivery.timeout.ms = 10000`；
4. `append()` 内 **try/catch 全包**，任何异常只 `System.err.println`，不向调用方抛；
5. 发送回调失败只打印，**不重试、不落盘**。

## 依据

README：

> 采样可用性优先：`acks=1`、`max.block.ms=5s`；Kafka 不可用时日志会被丢弃并打印到 stderr，
> 业务请求不会失败（仅可能在元数据拉取阶段最多阻塞 5s）。生产环境建议加本地磁盘缓冲或双写兜底。

## 权衡

| 维度 | 本决策 | 替代（保证投递） |
| --- | --- | --- |
| 业务影响 | 最大 5s 阻塞 | 可能更久 |
| 日志丢失 | Kafka 不可用即丢 | 磁盘缓冲后可补发 |
| 实现复杂度 | 低 | 需要 WAL/本地队列 |

## 后果

- **必须接受**：Kafka 故障期间的日志**永久丢失**（无重试、无磁盘缓冲）。
- 阻塞窗口上限 5s 是**单次调用**的，若高频调用且 broker 持续不可用，每个日志调用都可能阻塞 5s，
  叠加效应可能仍然伤害业务吞吐。实际上 Kafka `max.block.ms` 在元数据失败后会缓存失败状态并快速返回，
  但这依赖客户端实现细节，**不宜作为 SLA 保证**。
- README 提到的「本地磁盘缓冲或双写兜底」**未实现**。

## 待确认

- 是否接受「Kafka 故障 = 日志丢失」。
- 若不可接受，是否立项实现异步本地队列（如内存 RingBuffer + 落盘）。
```

### decisions/adr-0006-consumer-logging-isolation.md

```markdown
---
title: ADR-0006 消费端日志走独立 slf4j 绑定以隔离回环
status: draft
layer: decision
sources:
  - pom.xml
  - src/main/resources/log4j2.xml
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
updated: 2026-12-16
---

# ADR-0006 · 消费端日志走独立 slf4j 绑定以隔离回环

## 状态

draft

## 背景

采样端与消费端在同一个 Maven 模块里，共享 classpath。采样端使用 log4j2 并通过 `KafkaLogAppender` 把日志发往 Kafka。
若消费端也用 log4j2 输出日志，则消费端自身的运行日志会被采集、再写回 Kafka、再被消费——**无限回环**。

## 决策

1. 消费端（`LogConsumerToEs`、`EsBulkWriter`）统一使用 **slf4j API**：
   `LoggerFactory.getLogger(...)`，不直接用 log4j2。
2. `pom.xml` 引入 `slf4j-simple`（scope=runtime）作为绑定，输出到 stderr。
3. 采样端 `log4j2.xml` 中把 `org.apache.kafka` 设为 `WARN`，减少 Kafka 客户端噪音。

## 依据

`pom.xml` 注释：

> 消费端日志走独立 slf4j 绑定，避免消费日志再被发回 Kafka 形成回环

`log4j2.xml` 注释：

> Kafka 客户端自身的日志不打回 Kafka，避免回环

## 权衡

- `slf4j-simple` 能力有限（无滚动文件、无结构化输出），对本地调试足够，生产可能不够。
- 同一 classpath 下同时存在 log4j2（含 slf4j 绑定风险）与 slf4j-simple：需确认 log4j2 未被作为 slf4j binding 引入。
  当前 `pom.xml` **未引入 `log4j-slf4j2-impl`**，所以 slf4j 会绑定到 `slf4j-simple`，符合预期。

## 后果

- 消费端日志**不会**进入 Kafka/ES。若希望「采集器自身的日志也可观测」，需要另外的通道（当前没有）。
- 两个进程分开部署（README 的启动方式）时，此隔离其实不必要；它是为「同 classpath 运行」兜底。

## 待确认

- 生产部署时采样端与消费端是否同进程？若分离，可移除 `slf4j-simple` 改用 log4j2 统一日志。
```

### flows/flow-consumer-batch-commit-retry.md

```markdown
---
title: 流程 · 消费端攒批 / 提交 / 回退重试
status: draft
layer: flow
sources:
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
updated: 2026-12-16
---

# 流程 · 消费端攒批 / 提交 / 回退重试

## 状态机（单线程主循环）

```
        poll(POLL_TIMEOUT_MS)
               │
        records ──> buffer.addAll
               │
    batchFull = buffer.size >= BATCH_SIZE
    timeout   = !buffer.isEmpty && now-lastFlushAt >= FLUSH_INTERVAL_MS
               │
        ┌──────┴──────┐
      是│             │否
        ▼             ▼
      flush()     回到 poll
        │
   ┌────┴─────┐
 成功         异常
   │           │
commitSync   seekBack + sleep(RETRY_BACKOFF_MS)
buffer.clear  return Result(0,0)
lastFlushAt=now
```

## 关键代码点

| 步骤 | 位置 | 说明 |
| --- | --- | --- |
| 攒批 | `main` 的 `records.forEach(buffer::add)` | buffer 为 `ArrayList(batchSize)` |
| 触发 | `batchFull \|\| timeout` | **两个条件是或关系**；只按条数会导致低峰期长时间不落库，只按时间会导致高峰期批次过大 |
| 写入 | `flush` → `writer.bulk(docs)` | 每条记录先转 Map |
| 提交 | `consumer.commitSync(Duration.ofSeconds(10))` | 在 `bulk` 返回后执行 |
| 异常 | `seekBack` + `sleep` | `seekBack` 按 partition 取**最小 offset** 回退，因此同一分区中本批所有记录都会重放 |
| 计数 | `Result(total, failed)` | 异常路径返回 `(0,0)`，所以**失败批不计入 total** |

## 语义拆解

1. **`bulk` 成功（含部分失败）+ `commitSync` 成功** → 正常前进。部分失败条目丢弃。
2. **`bulk` 抛异常** → 未提交 → `seek` 回退 → 下一轮 `poll` 会重新拉到这批 → 重复写入。
   若 ES 实际已写入但响应超时，会产生重复文档。
3. **`bulk` 成功但 `commitSync` 抛异常** → 注意 `commitSync` 在同一个 `try` 块内（代码 125-135 行），
   因此**同样走 catch 分支**：`seekBack` + `sleep` + 返回 `Result(0,0)`。
   由于 `published` 实际已成功但 offset 未提交，下一轮 `poll` 会从 `seek` 位点重新拉到这批，
   产生**重复文档**。调用方此时仍会 `buffer.clear()`，但因为已 seek 回退，数据不会丢。

   > 也就是说：`flush` 的 catch 同时覆盖「写 ES 失败」与「提交 offset 失败」两种原因，
   > 日志文案统一为「ES 批量写入失败」，**排查时容易误判**为 ES 侧问题。

## 背压

无。`MAX_POLL_RECORDS = BATCH_SIZE` 限制了单次拉取量，但当 ES 持续慢时，buffer 会被反复重放，
offset 不前进，Kafka 侧 lag 增长——这是**期望的背压形式**（宁可堆积也不丢）。

## 相关

- `specs/spec-consumer-config.md`
- `decisions/adr-0002-at-least-once-offset.md`
- `learnings/lessons/lesson-004-seek-back-on-rebalance.md`
```

### flows/flow-graceful-shutdown.md

```markdown
---
title: 流程 · 消费端优雅停机
status: draft
layer: flow
sources:
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
  - src/main/java/com/example/mylog/producer/LogProducerApp.java
updated: 2026-12-16
---

# 流程 · 优雅停机

两端停机机制不同，**不可混为一谈**。

## A. 消费端（`LogConsumerToEs`）

1. 注册 shutdown hook：`new Thread(consumer::wakeup, "consumer-shutdown")`。
2. 收到 SIGTERM/SIGINT 时 JVM 启动 hook，调用 `consumer.wakeup()`。
3. 正在阻塞的 `poll` 抛 `WakeupException` → `running = false`。
4. 循环退出后检查 `buffer` 非空则**再 flush 一次**（`停机前刷新 N 条`）。
5. `finally`：
   - 尝试移除 hook（可能因 JVM 已在停机而抛 `IllegalStateException` → 吞掉）；
   - `consumer.close(Duration.ofSeconds(10))`；
   - `writer.close()`（空实现）。

**保证**：已进入 buffer 的记录会被尝试写完；`wakeup` 能让 `poll` 立即返回，避免等满 `POLL_TIMEOUT_MS`。

**不保证**：`Buffer` 未满且未到 flush 间隔时若进程被 `kill -9`，buffer 内数据丢失（但 offset 未提交，重启后会重读）。

## B. 采样端（`KafkaLogAppender` + `LogProducerApp`）

1. `LogProducerApp.main` 结束前显式调用 `LogManager.shutdown()`。
2. log4j2 遍历 appender 调用 `stop(0, TimeUnit)`。
3. `KafkaLogAppender.stop`：`setStopped()` → `producer=null` → `flush()` → `close(5s)`。

**风险**：若业务应用**没有**调用 `LogManager.shutdown()`，JVM 退出时 linger 中未发出的批次可能丢失。
log4j2 shutdown hook 是否足够取决于运行时配置，本仓库示例是显式调用。

## C. 顺序陷阱

消费端的 shutdown hook 与 `finally` 中的 `consumer.close` 存在竞态：
若 hook 线程已在运行，主线程的 `removeShutdownHook` 会抛 `IllegalStateException`（已处理）。
`consumer.close(10s)` 会尝试再均衡，可能阻塞至超时。

## 相关

- `flows/flow-consumer-batch-commit-retry.md`
- `specs/spec-kafka-log-appender.md` §5
```

### flows/flow-log-to-es-end-to-end.md

```markdown
---
title: 流程 · 一条日志的端到端旅程
status: draft
layer: flow
sources:
  - src/main/java/com/example/mylog/producer/LogProducerApp.java
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
  - src/main/java/com/example/mylog/consumer/EsBulkWriter.java
updated: 2026-12-16
---

# 流程 · 一条日志的端到端旅程

## 参与方

| 角色 | 实现 | 进程 |
| --- | --- | --- |
| 业务代码 | 任意 `Logger.info/warn/error` | 采样端 |
| 采集插件 | `KafkaLogAppender` | 采样端（同进程） |
| 消息队列 | Kafka topic `app-logs`（3 分区） | 独立 |
| 消费端 | 消费组 `mylog-es-sink` | 消费端 |
| 存储 | ES，索引 `mylog-logs-yyyy.MM.dd` | 独立 |

## 主路径（happy path）

1. 业务调用 `log.info("订单创建成功 orderId={} amount={}", id, amount)`。
2. log4j2 按 `log4j2.xml` 的 Root 配置，把事件同时交给 `Console` 和 `Kafka` 两个 appender。
3. `KafkaLogAppender.append` 被调用：
   - `toJson(event)` 构造文档：`@timestamp`、`level`、`logger`、`thread`、`app`、`host`、`message`、可选 `mdc`、可选 `exception_class`/`stack_trace`。
   - `producer.send(new ProducerRecord<>(topic, event.getLoggerName(), json))` → 立即返回，网络发送由后台 IO 线程完成。
   - 回调失败仅 stderr，不重试。
4. Kafka 按 **key=logger 名** 计算分区，消息带 offset。
5. `LogConsumerToEs` 主循环 `poll(1000ms)` 拉取，记录进本地 `buffer`。
6. 触发条件满足（`buffer.size() >= 500` 或距上次刷写 `>= 2000ms`）→ `flush`：
   - 每条记录 `MAPPER.readValue` 成 Map，补 `kafka_topic/kafka_partition/kafka_offset`。
   - `EsBulkWriter.bulk(docs)` 拼 NDJSON，`_index` 由 `@timestamp` 前 10 字符决定。
   - `POST /_bulk?refresh=false`。
7. HTTP 200 → `commitSync(10s)`，清空 buffer，累计计数并打日志。
8. 数据在 `refresh_interval=5s` 后对检索可见。

## 异常分支

| 场景 | 行为 | 后果 |
| --- | --- | --- |
| log4j 事件序列化失败 / `send` 抛异常 | `KafkaLogAppender.append` catch，stderr | 该条日志丢失，业务不受影响 |
| Kafka broker 不可用（元数据阶段） | `max.block.ms=5s` 后抛异常被 catch | 最长阻塞业务 5s，随后日志丢失 |
| Kafka broker 不可用（已发出） | `delivery.timeout.ms=10s` 后回调失败 | 日志丢失，不重试 |
| 消息不是合法 JSON | `toDoc` catch → 降级文档 `parse_error=true` | 不丢，落到当天索引 |
| ES 返回非 200 | `IOException` → `flush` catch → `seek` 回本批起点 + `sleep(2000ms)` → `Result(0,0)` | 整批重试，可能重复 |
| ES `errors=true` 部分失败 | 计数 + 打前 3 条原因 → 仍然 `commitSync` | 失败条目**永久丢弃** |
| `MAX_POLL_INTERVAL` 超时 | Kafka 触发再均衡 | 见 lesson-004 |

## 数据语义总结

- **至少一次**投递到 ES；重复窗口在「`_bulk` 成功但 `commitSync` 失败」与「`seek` 回退重试」两种情况。
- 生产端是**尽力而为**：丢了不重试。
- 因此端到端不等于「恰好一次」，日志场景可接受。

## 相关

- `flows/flow-consumer-batch-commit-retry.md`
- `flows/flow-graceful-shutdown.md`
- `decisions/adr-0002-at-least-once-offset.md`
```

### learnings/lessons/lesson-001-app-name-default-mismatch.md

```markdown
---
title: Lesson-001 app 字段默认值在两处不一致
status: needs-review
layer: learning
severity: low
sources:
  - src/main/resources/log4j2.xml
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
updated: 2026-12-16
---

# Lesson-001 · `app` 字段默认值在两处不一致

## 现象

同一个「默认 app 名」在两个地方不同：

| 位置 | 默认值 |
| --- | --- |
| `src/main/resources/log4j2.xml` 第 17 行 `${env:APP_NAME:-mylog-producer}` | `mylog-producer` |
| `KafkaLogAppender.createAppender` 第 83 行 `firstNonBlank(app, System.getenv("APP_NAME"), "mylog-app")` | `mylog-app` |

## 影响

- 只要走 `log4j2.xml`（正常路径），得到的是 `mylog-producer`，与 README 文档一致。
- 只有在**其他应用的 log4j2 配置**里声明 `<KafkaLogAppender/>` 但**不写 `app` 属性**时，才落到代码兜底的 `mylog-app`。
- 后果：ES 中 `app` 字段出现两个「默认值」，按 app 聚合时分裂，**难以察觉**（两者看起来都像真实应用名）。

## 建议

显式统一为一个值（倾向 `unknown-app` 之类的中性兜底，避免伪装成真实应用名），并在 README 中说明。
另外 `app` 属性事实上是必填的业务语义，建议缺少时打 WARN 而不是静默兜底。

## 为什么标 needs-review

无法从代码判断哪个值是团队**意图**中的默认值；需要负责人裁定，不适合 AI 自行修改。
```

### learnings/lessons/lesson-002-log4j2-plugin-discovery.md

```markdown
---
title: Lesson-002 log4j2 自定义插件需要能被扫描到
status: needs-review
layer: learning
severity: high
sources:
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
  - src/main/resources/log4j2.xml
updated: 2026-12-16
---

# Lesson-002 · log4j2 自定义插件需要能被扫描到

## 事实

`KafkaLogAppender` 用 `@Plugin(name="KafkaLogAppender", category=Node.CATEGORY, elementType=Appender.ELEMENT_TYPE)` 声明插件。

`src/main/resources/log4j2.xml` 直接写：

```xml
<KafkaLogAppender name="Kafka" bootstrapServers="..." .../>
```

但 `<Configuration>` 上**没有** `packages` 属性。

## 为什么会踩

log4j2 发现自定义插件的途径：
1. `<Configuration packages="com.example.mylog.appender">` 显式声明包；
2. `Log4j2Plugins.dat`（由 `log4j-plugin-processor` 注解处理器在编译期生成于 jar 内）；
3. `log4j2.plugin.lookup` / 系统属性指定。

本项目用 `maven-compiler-plugin` 默认配置，`log4j-core` 作为普通依赖会带上其注解处理器，
**有可能**在 `target/classes` 下生成 `META-INF/.../Log4j2Plugins.dat`。但这依赖注解处理器被正确激活。

## 风险

若插件未被发现，log4j2 会报 `Configuration ... element KafkaLogAppender is not valid` 或
`Unable to invoke factory method`，并**忽略该 appender**——表现为：控制台有日志，Kafka 里没有。
这是**静默降级**，极易误判为 Kafka 连不上。

## 自检命令

```bash
# 1. 看插件描述符是否生成
find target -name 'Log4j2Plugins.dat'

# 2. 开 log4j2 内部日志
java -Dlog4j2.debug=true -cp "target/classes:target/lib/*" \
     com.example.mylog.producer.LogProducerApp 2>&1 | grep -i KafkaLogAppender
```

## 建议

在 `<Configuration>` 上加 `packages="com.example.mylog.appender"` 作为兜底，成本极低。

## 为什么标 needs-review

本次初始化环境**无 JDK/Maven**，无法编译验证 `Log4j2Plugins.dat` 是否真的生成。
不确定是「已生效」还是「靠运气」，故不判定为 bug，只登记风险。
```

### learnings/lessons/lesson-003-logger-name-as-partition-key.md

```markdown
---
title: Lesson-003 用 logger 名作 Kafka 消息 key 导致分区不均
status: draft
layer: learning
severity: medium
sources:
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
updated: 2026-12-16
---

# Lesson-003 · 用 logger 名作 Kafka 消息 key 导致分区不均

## 事实

`KafkaLogAppender.append`：

```java
p.send(new ProducerRecord<>(topic, event.getLoggerName(), json), callback);
```

第二个参数是 **key**，值为 logger 全限定名。

## 后果

Kafka 默认分区器对 key 做 murmur2 哈希 → 同一 logger 的所有日志**固定落到同一分区**。

- 一个业务应用里 logger 数量有限（通常几十个），分区数只有 3，
  因此**分区分布取决于 logger 名的哈希，天然不均**。
- 若某 logger（例如 `com.example.mylog.producer.LogProducerApp`）日志量占比极高，
  其所在分区会成为热点，**消费端点并行度失效**（单分区只能被组内一个消费者消费）。
- 相反收益：同一 logger 的消息在分区内**保持顺序**。

## 权衡

| 需求 | 建议 key |
| --- | --- |
| 同 logger 顺序 | logger 名（当前） |
| 分区均衡 | `null` 或 `host`（几乎均匀） |
| 按 trace 顺序 | `traceId`（但会造成极端倾斜） |

日志场景通常**不需要严格顺序**，均衡更重要。示例中 3 分区 + 少量 logger，问题不明显，
但换成高吞吐应用会见效。

## 建议

若不需要顺序保证，改为 `p.send(new ProducerRecord<>(topic, null, json))` 或自定义分区器。
如需保留顺序语义，至少在 README 中写明这一取舍。

## 观察手段

```bash
kafka-run-class.sh kafka.tools.GetOffsetShell --bootstrap-server localhost:9092 --topic app-logs
```
比较各分区 offset 总量是否悬殊。
```

### learnings/lessons/lesson-004-seek-back-on-rebalance.md

```markdown
---
title: Lesson-004 seek 回退与再均衡同时发生时的边界
status: needs-review
layer: learning
severity: medium
sources:
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
updated: 2026-12-16
---

# Lesson-004 · `seek` 回退与再均衡同时发生时的边界

## 事实

`LogConsumerToEs`：

- `consumer.subscribe(List.of(cfg.topic))`（**非** assign 模式，存在再均衡）；
- 失败时 `seekBack(consumer, buffer)` 对每个 `TopicPartition` 调用 `consumer.seek(tp, minOffset)`；
- **未注册 `ConsumerRebalanceListener`**。

## 风险点（需要真实验证，故标 needs-review）

1. `seek` 只在**当前分配到的分区**上有效。若 `seekBack` 执行时分区已被再均衡收走，
   `seek` 会抛 `IllegalStateException`（partition not assigned）或静默无效。
   该异常发生在 `flush` 的 catch 分支内部，**没有被再 catch**，
   会向上冒泡到 `main`，最终导致进程退出。
2. 未实现 `ConsumerRebalanceListener.onPartitionsRevoked`：再均衡前**不会主动 flush 并提交**，
   未提交的 buffer 在分区被收走后会由新 owner 从上次 committed offset 重读 —— 语义上安全（至少一次），
   但会造成**重复写入**。
3. `MAX_POLL_INTERVAL_MS = 300_000`（硬编码 5 分钟）。若一批写入 ES 超过 5 分钟
   （大 `BATCH_SIZE` + ES 慢），会被踢出消费组，触发再均衡。此时 `commitSync` 抛
   `CommitFailedException`，进程不退出但会进入 `seekBack` + `sleep` 的循环。

## 建议

- 注册 `ConsumerRebalanceListener`，在 `onPartitionsRevoked` 中 flush + commit；
- 在 `seekBack` 外层再包一层 catch，避免 `IllegalStateException` 打死进程；
- 显式评估 `MAX_POLL_INTERVAL_MS` 与最坏单批耗时。

## 为什么标 needs-review

以上 3 点均由代码静态推演得出，**未在实际 Kafka 集群上复现**（当前环境无 Docker/Java）。
是否存在生产影响需要实测确认，不应直接当结论使用。
```

### learnings/lessons/lesson-005-partial-bulk-failure-not-retried.md

```markdown
---
title: Lesson-005 _bulk 部分失败只计数、不重试，且照常提交 offset
status: draft
layer: learning
severity: high
sources:
  - src/main/java/com/example/mylog/consumer/EsBulkWriter.java
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
updated: 2026-12-16
---

# Lesson-005 · `_bulk` 部分失败只计数、不重试，且照常提交 offset

## 事实链

1. `EsBulkWriter.parseResult`：`errors=true` 时统计 `status >= 300` 的条数，
   打印前 3 条 `reason`，返回 `Result(total, failed)`。**不抛异常**。
2. `LogConsumerToEs.flush`：

   ```java
   EsBulkWriter.Result result = writer.bulk(docs);
   // 即使个别文档失败也已尝试过,提交 offset 避免整批反复重试卡死
   consumer.commitSync(Duration.ofSeconds(10));
   return result;
   ```

   `bulk` 没抛异常 → 走 `commitSync` → offset 前进。

## 结论

**部分失败的文档被永久丢弃**，且不会自动补偿。只能依赖：
- 从 Kafka 手动重置 offset 重放整批（会引入重复）；
- 或从其他副本（如原始日志文件）恢复。

## 什么情况会导致部分失败

| reason | 典型成因 |
| --- | --- |
| `mapper_parsing_exception` | 字段类型与模板冲突（如 `level` 某次写成数字、`@timestamp` 格式非法） |
| `document_parsing_exception` | 文档本身非法 |
| `illegal_argument_exception` | 单条文档超过 `http.max_content_length` 或字段数超限 |
| `index_not_found_exception` | 索引被误删且未自动创建 |
| `version_conflict` | 当前用 `index` action 无版本，一般不出现 |
| `circuit_breaking_exception` | 集群内存压力，整批可能都失败 |

## 为什么当初这样设计

注释写明是为了「避免整批反复重试卡死」——如果一条坏文档导致整批永远失败，
消费者会停在原地，lag 无限增长。这是一个**合理的可用性取舍**，但代价是静默丢数据。

## 改进方向（不改变现状，只记录）

1. **死信 topic**：把失败条目连同 `reason` 再投递到一个 DLQ topic，便于后续补数；
2. **错误条目单独重试**：对失败 item 做有限次重试，仍失败再进 DLQ；
3. **指标**：把 `failed` 暴露为 metric 并告警（当前只有日志计数）。

以上均未实现（README 提及「后续可加死信 topic」）。

## 排查建议

定期 grep 消费端日志：

```bash
# 若容器化，按关键字过滤
<your-log-cmd> | grep -E "ES 批量写入部分失败|回退 offset 重试"
```

出现 `部分失败` 即表示已丢数据，应尽早定位映射问题。
```

### prd/prd-0001-log-pipeline-scope.md

```markdown
---
title: PRD-0001 日志采集链路（简版）的范围与目标
status: draft
layer: prd
sources:
  - README.md
  - pom.xml
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
updated: 2026-12-16
---

# PRD-0001 · 日志采集链路（简版）

> 本文由 AI 依据 README 与源码回填，用于说明「这个仓库为什么存在」。
> `status: draft`，未经产品/架构负责人确认。

## 1. 背景

业务侧需要把应用日志集中检索，但不想让每个业务应用各自接入一套日志 SDK。
本仓库验证一条**最小闭环**：

```
业务应用 ── log4j2 ──> KafkaLogAppender ──> Kafka(topic app-logs) ──> LogConsumerToEs ──> ES(_bulk)
```

目标是证明：**业务代码零改动（只打日志）也能把日志送进 ES**，并且日志链路故障不拖垮业务。

## 2. 目标

| 编号 | 目标 | 可验证方式 |
| --- | --- | --- |
| G1 | 业务代码只调 `log.info(...)`，即可把结构化日志投递到 Kafka | 启动 `LogProducerApp` 后在 topic 中看到 JSON |
| G2 | 日志写入 ES 后可被 `mylog-logs-*` 检索，含异常堆栈与 MDC | 按 README「校验」一节 `_search` 可见文档 |
| G3 | Kafka 不可用时业务线程不被长时间阻塞 | appender 侧 `max.block.ms=5s` + 异常吞掉只打 stderr |
| G4 | 消费端可批量写入并支持失败回退重试 | `LogConsumerToEs.flush` 的 seek 回退路径 |

## 3. 明确不做（简版范围外的内容）

来自 README「未包含」一节与源码事实：

- 多实例消费者的再均衡调优、背压
- 消息压缩之外的存储优化、ILM / 索引生命周期管理
- 监控指标、告警
- 鉴权 TLS 细节（目前只支持 Basic 认证头，`EsBulkWriter` 构造函数）
- 对 ES `_bulk` **部分失败条目**的单独重试或死信 topic（当前仅计数 + 打日志）
- 精确一次语义（当前为至少一次，见 `decisions/adr-0002-at-least-once-offset.md`）

## 4. 使用方与运行环境

- 使用方：需要接入集中日志的业务应用（当前仓库只含一个示例应用 `LogProducerApp`）。
- 运行环境：本地 `docker compose` 起的 Kafka 3.7 + ES 8.13.4；生产部署方式本仓库未定义。

## 5. 验收口径（从代码可推导的部分）

1. 模板 `es/logs-index-template.json` 已 PUT 到 ES。
2. 消费端启动日志打印出 `bootstrap/topic/group/es/indexPrefix/batchSize/flushIntervalMs` 实际值。
3. 生产端发送 N 条后，`curl "http://localhost:9200/mylog-logs-*/_search?pretty&size=2"` 有命中。
4. 文档包含 `@timestamp/level/logger/thread/app/host/message`，带 Kafka 元数据 `kafka_topic/kafka_partition/kafka_offset`。

## 6. 待人工确认

- 本仓库是**演示/验证工程**还是准备演进为生产采集组件？这决定上面「明确不做」是否仍然成立。
- 生产接入时 `app` 字段口径（`mylog-producer` vs `mylog-app`）需要统一，见 `learnings/lessons/lesson-001-app-name-default-mismatch.md`。
```

### runbooks/runbook-es-write-troubleshooting.md

```markdown
---
title: Runbook · ES 写入异常排查
status: draft
layer: runbook
sources:
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
  - src/main/java/com/example/mylog/consumer/EsBulkWriter.java
updated: 2026-12-16
---

# Runbook · ES 写入异常排查

> 排查顺序按「症状 → 定位点 → 动作」。所有日志文案引用自源码。

## 症状 1：消费端反复打印「ES 批量写入失败,回退 offset 重试」

`LogConsumerToEs.flush` 的 catch 分支。**注意这个文案同时覆盖两种原因**：

1. `EsBulkWriter.bulk` 抛异常（HTTP 非 200 / 网络 / 超时）；
2. `consumer.commitSync` 抛异常。

区分方法：看异常字符串（代码打印 `e.toString()`）。

| 异常关键字 | 含义 | 动作 |
| --- | --- | --- |
| `ES _bulk 返回 HTTP 4xx` | 映射冲突 / 索引只读 / 权限 | 看响应片段；`resource_already_exists` 或 `mapper_parsing_exception` 需改模板 |
| `ES _bulk 返回 HTTP 5xx` | 集群压力 / 分片不可用 | 查 `_cluster/health`、磁盘水位 |
| `HttpTimeoutException` | 单批写入超过 `ES_TIMEOUT_SECONDS` | 调小 `BATCH_SIZE` 或调大超时 |
| `CommitFailedException` | 再均衡导致提交失败 | 见 `lesson-004` |
| `ConnectException` | ES 地址/端口错误 | 核对 `ES_URL` |

## 症状 2：写入「成功」但 ES 里缺数据

可能路径：

1. **部分失败被丢弃**：ES 返回 `errors=true` 时只计数 + 打印前 3 条 `reason`，随后 `commitSync`。
   检查消费端日志中的 `ES 批量写入部分失败: x/y 条`。
   → 该批失败条目**不会重试**，只能从 Kafka 重放 offset 来补。
2. **refresh 未到**：`refresh_interval=5s`，查询前等待 6s 以上。
3. **索引名不匹配**：查询用 `mylog-logs-*`，若 fallback 路径产生了其他风格，可能查不到（实际仍匹配，但需确认）。
4. **生产端就没发出去**：Kafka 不可用时 appender 只打 stderr，日志直接丢失。
   检查采样端终端的 `[KafkaLogAppender] 发送失败`。

## 症状 3：ES 中出现重复文档

预期内（至少一次），来源：
- `seek` 回退重放（`_bulk` 已成功但被视为失败）；
- `commitSync` 失败导致的重放。

去重手段：当前 `_bulk` action **不带 `_id`**，无法去重。若要精确一次，需改成
`{"index":{"_id":"<业务ID>"}}` 或 `{"create":...}`（见 ADR-0002）。

## 症状 4：Kafka lag 持续增长

消费端卡在某批反复重试。检查：

```bash
# 消费组状态
kafka-consumer-groups.sh --bootstrap-server localhost:9092 \
  --describe --group mylog-es-sink
```

若 `CURRENT-OFFSET` 不动且 `LAG` 增大 → ES 侧持续失败。先修 ES，再等自动追平（无需重启）。

## 症状 5：消费端启动即崩

`Integer.parseInt` 失败（`Config.fromEnv` 无 try/catch）。检查 `BATCH_SIZE`/`FLUSH_INTERVAL_MS`/
`POLL_TIMEOUT_MS`/`ES_TIMEOUT_SECONDS`/`RETRY_BACKOFF_MS` 是否为纯数字。

## 快速体检命令

```bash
curl -s "http://localhost:9200/_cluster/health?pretty"
curl -s "http://localhost:9200/_cat/indices/mylog-logs-*?v&s=index"
curl -s "http://localhost:9200/mylog-logs-*/_count"
curl -s "http://localhost:9200/_index_template/mylog-logs?pretty"
```

## 相关

- `specs/spec-es-bulk-indexing.md`
- `flows/flow-consumer-batch-commit-retry.md`
- `learnings/lessons/lesson-005-partial-bulk-failure-not-retried.md`
```

### runbooks/runbook-local-bringup.md

```markdown
---
title: Runbook · 本地一键起环境并跑通链路
status: draft
layer: runbook
sources:
  - README.md
  - docker-compose.yml
  - es/logs-index-template.json
  - pom.xml
updated: 2026-12-16
---

# Runbook · 本地一键起环境并跑通链路

> 环境要求：Docker + Docker Compose、JDK 17、Maven 3.8+。
> **本文件依据 README 与配置文件编写，本次初始化环境内无 Java/Maven/Docker，命令未实际执行验证。**

## 步骤

### 1. 起 Kafka 与 ES

```bash
docker compose up -d
docker compose ps
# 等 ES 就绪（约 20-40s）
curl -s http://localhost:9200/_cluster/health?pretty
```

预期：`status` 为 `green` 或 `yellow`（单节点、`number_of_replicas=0` 时应为 `green`）。

镜像与端口（`docker-compose.yml`）：
- `bitnami/kafka:3.7`，宿主 `9092`，KRaft 模式，`NUM_PARTITIONS=3`，允许自动建 topic；
- `docker.elastic.co/elasticsearch/elasticsearch:8.13.4`，宿主 `9200`，`xpack.security.enabled=false`，堆 512m。

### 2. 建索引模板

```bash
curl -s -XPUT "http://localhost:9200/_index_template/mylog-logs" \
  -H "Content-Type: application/json" \
  -d @es/logs-index-template.json
```

预期返回 `{"acknowledged":true}`。

> ⚠️ 若返回 `mapper_parsing_exception` 或 `unknown field [template]`，说明 body 结构与
> `PUT _index_template` 期望不一致，需人工核对（见 `specs/spec-es-bulk-indexing.md` §4）。

### 3. 编译

```bash
mvn -q -DskipTests package
```

产物：`target/classes/`、`target/lib/*.jar`（`copy-dependencies` 在 package 阶段复制）。

只跑测试：

```bash
mvn -q test
```

### 4. 启动消费端（单独终端）

```bash
java -cp "target/classes:target/lib/*" com.example.mylog.consumer.LogConsumerToEs
```

启动日志应打印实际生效的 `bootstrap/topic/group/es/indexPrefix/batchSize/flushIntervalMs`。

### 5. 启动采样端（另一个终端）

```bash
java -cp "target/classes:target/lib/*" -Dcount=50 com.example.mylog.producer.LogProducerApp
# 或
mvn -q exec:java -Dexec.mainClass=com.example.mylog.producer.LogProducerApp
```

> `-Dcount` 是系统属性，`mvn exec:java` 下需 `-Dexec.args` 或 `MAVEN_OPTS` 传递，行为可能不同，请人工确认。

### 6. 校验

```bash
# 等 refresh_interval(5s) 后再查
sleep 6
curl -s "http://localhost:9200/mylog-logs-*/_search?pretty&size=2"
curl -s "http://localhost:9200/_cat/indices/mylog-logs-*?v"
```

预期：索引名形如 `mylog-logs-2026.12.16`，文档含 `kafka_offset` 等字段。

### 7. 停机

```bash
# 两个终端分别 Ctrl-C；消费端会先 flush 再关闭
docker compose down
# 需要清数据时
docker compose down -v
```

## 常见失败

| 现象 | 可能原因 | 处置 |
| --- | --- | --- |
| 采样端无任何输出 | 未配置 `KafkaLogAppender` 插件扫描路径 | 见 `lesson-002` |
| 消费端启动即报 `NumberFormatException` | 环境变量不是数字 | 检查 `BATCH_SIZE` 等 |
| `_search` 无结果 | 未等 refresh / 模板未建 / 消费端未启动 | 查 `_cat/indices`、消费端日志 |
| 索引名带连字符 | 文档缺 `@timestamp`，走了 fallback | 见 `spec-es-bulk-indexing.md` §6 |

## 相关

- `runbooks/runbook-es-write-troubleshooting.md`
```

### specs/spec-consumer-config.md

```markdown
---
title: 消费端配置项规格（环境变量）
status: draft
layer: spec
sources:
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
  - README.md
updated: 2026-12-16
---

# 消费端配置项规格

全部来自 `LogConsumerToEs.Config.fromEnv()`，**只读环境变量**，无配置文件、无命令行参数。
`env()` 的实现：值为 null 或 blank 时回退默认值，否则 `trim()`。

## 1. 配置表

| 常量字段 | 环境变量 | 默认值 | 解析方式 | 用途 |
| --- | --- | --- | --- | --- |
| `bootstrapServers` | `KAFKA_BOOTSTRAP` | `localhost:9092` | 字符串 | Kafka 地址 |
| `topic` | `KAFKA_TOPIC` | `app-logs` | 字符串 | 订阅 topic |
| `groupId` | `KAFKA_GROUP` | `mylog-es-sink` | 字符串 | 消费组 |
| `autoOffsetReset` | `KAFKA_AUTO_OFFSET_RESET` | `earliest` | 字符串 | 无提交位点时从头读 |
| `esUrl` | `ES_URL` | `http://localhost:9200` | 字符串 | ES 基址（不带结尾斜杠） |
| `esUsername` | `ES_USERNAME` | 空串 | 字符串 | 空则不带认证头 |
| `esPassword` | `ES_PASSWORD` | 空串 | 字符串 | |
| `indexPrefix` | `ES_INDEX_PREFIX` | `mylog-logs` | 字符串 | 索引名前缀 |
| `batchSize` | `BATCH_SIZE` | `500` | `Integer.parseInt` | 批量条数 & `MAX_POLL_RECORDS` |
| `flushIntervalMs` | `FLUSH_INTERVAL_MS` | `2000` | `Integer.parseInt` | 时间触发刷写 |
| `pollTimeoutMs` | `POLL_TIMEOUT_MS` | `1000` | `Integer.parseInt` | `consumer.poll` 超时 |
| `esTimeoutSeconds` | `ES_TIMEOUT_SECONDS` | `15` | `Integer.parseInt` | ES 请求超时 |
| `retryBackoffMs` | `RETRY_BACKOFF_MS` | `2000` | `Integer.parseInt` | 写失败后等待 |

## 2. 由配置派生的 Consumer 参数

```java
ENABLE_AUTO_COMMIT_CONFIG       = "false"
MAX_POLL_RECORDS_CONFIG         = batchSize
MAX_POLL_INTERVAL_MS_CONFIG     = 300_000   // 硬编码 5 分钟
KEY/VALUE_DESERIALIZER          = StringDeserializer
```

## 3. 陷阱

- 数字类变量走 `Integer.parseInt`，**非法值会直接抛 `NumberFormatException` 导致进程起不来**，没有友好提示。
- `MAX_POLL_INTERVAL_MS=300000` 是硬编码；若 `BATCH_SIZE` 很大且 ES 很慢，单批写入耗时超过 5 分钟会触发再均衡。
- `ES_URL` 结尾是否带 `/` 由 `EsBulkWriter.stripTrailingSlash` 兜底，但 README 仍建议不带。
- 环境变量在**每次启动时**读取一次，运行期修改不生效。

## 4. 待人工确认

- 是否需要支持配置文件/命令行（当前仅 env），以及是否需要密码从 secret 注入。
```

### specs/spec-es-bulk-indexing.md

```markdown
---
title: EsBulkWriter 与 ES _bulk 写入规格
status: draft
layer: spec
sources:
  - src/main/java/com/example/mylog/consumer/EsBulkWriter.java
  - es/logs-index-template.json
  - src/test/java/com/example/mylog/consumer/EsBulkWriterTest.java
updated: 2026-12-16
---

# EsBulkWriter 与 ES `_bulk` 写入规格

`EsBulkWriter implements AutoCloseable`，用 JDK `java.net.http.HttpClient` 直连 ES REST，**不引入 ES 官方客户端**。

## 1. 构造与连接

| 入参 | 说明 |
| --- | --- |
| `endpoint` | ES 基址，构造时去掉结尾 `/`（`stripTrailingSlash`） |
| `indexPrefix` | 索引前缀，默认 `mylog-logs` |
| `username` / `password` | 用户名非空时才加 `Authorization: Basic <base64(user:pass)>` |
| `requestTimeout` | 单次请求超时（消费端取 `ES_TIMEOUT_SECONDS`，默认 15s） |

`HttpClient` 的 `connectTimeout` 硬编码为 5s。

## 2. 请求

```
POST <endpoint>/_bulk?refresh=false
Content-Type: application/x-ndjson
[Authorization: Basic ...]
```

body 为每条文档两行：

```
{"index":{"_index":"<prefix>-yyyy.MM.dd"}}\n
<文档 JSON>\n
```

`_index` 由 `indexFor` 决定，规则见 `spec-log-event-schema.md` §4。

## 3. 响应处理

| ES 返回 | 行为 |
| --- | --- |
| HTTP 200 且 `errors=false` | `Result(total, 0)` |
| HTTP 200 且 `errors=true` | 逐 item 看 `status >= 300` 计 `failed`，打印前 3 条 `reason`；返回 `Result(total, failed)` |
| HTTP 非 200 | 抛 `IOException`，消息内含响应片段（截断 500 字符）→ 由调用方回退重试 |

`Result` 是 record：`total`、`failed`，`success()` 等价于 `failed == 0`。

## 4. ES 索引模板（`es/logs-index-template.json`）

- `index_patterns: ["mylog-logs-*"]`
- settings：`number_of_shards=3`、`number_of_replicas=0`、`refresh_interval=5s`
- 显式映射：`@timestamp(date)`、`level/logger/thread/app/host/exception_class/kafka_topic(keyword)`、
  `message(text)`、`stack_trace(text, index:false)`、`mdc(object, dynamic:true)`、
  `kafka_partition(integer)`、`kafka_offset(long)`
- `dynamic: true`：未显式声明的字段（例如 `parse_error`）会被自动推断类型

`index_patterns` 位于 body 顶层、`template` 下含 `settings`/`mappings`，与 ES 8.x
composable template API（`PUT /_index_template/<name>`）的 body 结构**一致**。
`updated` 字段未设置；CI 或其他环境是否复用了这份模板，本仓库无证据。

## 5. 单元测试覆盖（`EsBulkWriterTest`）

用 JDK `com.sun.net.httpserver.HttpServer` 打桩，无需真实 ES：

| 用例 | 断言点 |
| --- | --- |
| `按文档时间生成按天索引并输出NDJSON` | 4 行（2 action + 2 source）、`mylog-logs-2026.12.09`、无时间戳走当天 |
| `配置用户名时携带Basic认证头` | `Authorization` 以 `Basic ` 开头 |
| `部分文档失败时返回失败条数` | `total=2, failed=1, success()=false` |
| `HTTP非200时抛出异常以便回退重试` | 500 → `IOException` |

**未覆盖**：重试逻辑、offset 回退、索引名 `-`/`.` 混用（见 §6）。

## 6. 观察到的实现细节（供 review）

1. `indexFor` 的 fallback 用 `LocalDate.now()` 直接拼接，得到 `mylog-logs-2026-12-16`（连字符），
   而正常路径得到 `mylog-logs-2026.12.09`（点）。两者都匹配 `mylog-logs-*` 模板，但会在 ES 中产生两种命名风格。
2. `parseResult` 中 `item.path("index").isMissingNode() ? item.elements().next() : ...` 分支用于兼容其他 action 类型。
3. `close()` 为空实现（`HttpClient` 无需关闭）——实现 `AutoCloseable` 仅为了 try-with-resources 便利。
4. 部分失败（`errors=true`）**不重试**，直接计数返回，调用方仍会 `commitSync`。

## 7. 待人工确认

- §6.1 的 fallback 索引命名风格不一致是否判定为缺陷并修复。
```

### specs/spec-kafka-log-appender.md

```markdown
---
title: KafkaLogAppender（log4j2 插件）规格
status: draft
layer: spec
sources:
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
  - src/main/resources/log4j2.xml
updated: 2026-12-16
---

# KafkaLogAppender 规格

`@Plugin(name="KafkaLogAppender", category=Node.CATEGORY, elementType=Appender.ELEMENT_TYPE)`
继承 `AbstractAppender`，在 `log4j2.xml` 中直接以 `<KafkaLogAppender .../>` 使用。

## 1. 插件参数

| 属性 | 类型 | 默认值 | 缺省回退（代码） |
| --- | --- | --- | --- |
| `name` | String | 无 | **必填**；缺失时打印 stderr 并返回 `null`（appender 不生效） |
| `bootstrapServers` | String | 无 | 环境变量 `KAFKA_BOOTSTRAP` → `localhost:9092` |
| `topic` | String | 无 | 环境变量 `KAFKA_TOPIC` → `app-logs` |
| `app` | String | 无 | 环境变量 `APP_NAME` → `mylog-app` |
| `lingerMs` | int | `20` | — |
| `batchSizeBytes` | int | `16384` | — |
| `Filter` | Filter | 无 | 透传给 `AbstractAppender` |

`log4j2.xml` 实际写法用 `${env:KAFKA_BOOTSTRAP:-localhost:9092}` 形式，并在 `app` 上给 `mylog-producer`。
**配置层默认值与代码层默认值不同**，见 `learnings/lessons/lesson-001-app-name-default-mismatch.md`。

## 2. KafkaProducer 参数（`start()` 内硬编码）

| 参数 | 值 | 理由（代码注释/可推断） |
| --- | --- | --- |
| `key.serializer` / `value.serializer` | `StringSerializer` | JSON 字符串 |
| `acks` | `1` | 日志场景优先可用性，不追求全副本确认 |
| `linger.ms` | `lingerMs`（默认 20） | 客户端攒批 |
| `batch.size` | `batchSizeBytes`（默认 16384） | |
| `compression.type` | `gzip` | 省带宽 |
| `max.block.ms` | `5000` | broker 不可用时最多阻塞 5s 后降级 |
| `request.timeout.ms` | `5000` | |
| `delivery.timeout.ms` | `10000` | |

> 这些值**不可通过配置覆盖**（写死在代码里），改需改代码。

## 3. 消息构造

```java
p.send(new ProducerRecord<>(topic, event.getLoggerName(), json), callback)
```

- key = logger 名 → 同一 logger 的日志固定落到同一分区，**牺牲了分区均衡**（见 lesson-003）。
- value = `toJson(event)` 的结果。
- 回调只打印失败信息到 stderr，**不做重试、不抛异常**。

## 4. 可用性行为

- `append()` 全程 try/catch，任何异常只 `System.err.println`，**绝不向业务线程抛出**。
- `stop()`：置空 producer 引用 → `flush()` → `close(Duration.ofSeconds(5))`。
- `host` 在构造时解析一次，失败降级为 `unknown-host`。

## 5. 生命周期注意

`LogProducerApp` 末尾调用 `LogManager.shutdown()` 以触发 appender `stop()` 完成 flush。
未调用时，JVM 退出可能丢失 linger 中未发出的批次。

## 6. 待人工确认

- `enable.auto.commit` 无关（生产端）；但生产端是否需要幂等 `enable.idempotence=true`？当前为 `acks=1`，不幂等。
- 是否要为 appender 增加本地磁盘缓冲作为 Kafka 不可用时的兜底（README 已提示「生产环境建议」）。
```

### specs/spec-log-event-schema.md

```markdown
---
title: 日志文档字段规格（ES 中的一条日志长什么样）
status: draft
layer: spec
sources:
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
  - es/logs-index-template.json
updated: 2026-12-16
---

# 日志文档字段规格

一条日志在链路中经历两次加工：**采样端构造**（`KafkaLogAppender.toJson`），
**消费端补充**（`LogConsumerToEs.toDoc`）。ES 中最终文档字段如下。

## 1. 采样端写入的字段

| 字段 | 类型 | 来源 | 说明 |
| --- | --- | --- | --- |
| `@timestamp` | date (ISO-8601 UTC) | `Instant.ofEpochMilli(event.getTimeMillis()).toString()` | ES 模板映射为 `date` |
| `level` | keyword | `event.getLevel().name()` | `INFO` / `WARN` / `ERROR` … |
| `logger` | keyword | `event.getLoggerName()` | 同时被用作 Kafka **消息 key** |
| `thread` | keyword | `event.getThreadName()` | |
| `app` | keyword | appender 的 `app` 参数（env `APP_NAME`） | 见 lesson-001 默认值不一致 |
| `host` | keyword | `InetAddress.getLocalHost().getHostName()`，失败为 `unknown-host` | |
| `message` | text | `getFormattedMessage()`，null 时为空串 | 已做 `{}` 占位符替换 |
| `mdc` | object(dynamic) | `event.getContextData().toMap()`，**为空时不写入该字段** | 对应 `ThreadContext` |
| `exception_class` | keyword | `thrown.getClass().getName()`，仅异常日志 | |
| `stack_trace` | text（`index: false`） | `printStackTrace` 全量 | 不参与检索但可返回 |

## 2. 消费端补充的字段

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `kafka_topic` | keyword | 来自 `ConsumerRecord.topic()` |
| `kafka_partition` | integer | 来自 `record.partition()` |
| `kafka_offset` | long | 来自 `record.offset()` |

使用 `putIfAbsent` 语义：若原始 JSON 已含同名字段则**不覆盖**（`LogConsumerToEs.toDoc`）。

## 3. 非法 JSON 消息的降级文档

当 Kafka value 不是合法 JSON，消费端不丢消息，而是落一条降级文档（`LogConsumerToEs.toDoc` 的 catch 分支）：

```json
{
  "@timestamp": "<当前 UTC 时间>",
  "level": "UNKNOWN",
  "message": "<原始字符串>",
  "parse_error": true,
  "kafka_topic": "...", "kafka_partition": 0, "kafka_offset": 0
}
```

**注意**：`parse_error` 在 `es/logs-index-template.json` 中**未显式映射**，依赖 `dynamic: true` 自动推断。

## 4. 索引路由

`EsBulkWriter.indexFor`：

1. 取 `doc.get("@timestamp")`，若是字符串且长度 ≥ 10；
2. 取前 10 字符，必须匹配 `\d{4}-\d{2}-\d{2}`；
3. 命中 → `"<prefix>-" + date.replace('-', '.')`，例如 `mylog-logs-2026.12.09`；
4. 否则 → 当天 UTC 日期 `<prefix>-<LocalDate.now(UTC)>`（注意此处**未**做 `-`→`.` 替换，实际输出仍是 `2026-12-16` 形式，导致索引名与模板 `mylog-logs-*` 仍匹配，但命名风格不一致）。

> 第 4 点的命名风格差异是**代码实读结论**，是否属于缺陷请人工判定。

## 5. 待人工确认

- `mdc` 嵌套对象是否为 `object` 还是应做 `flattened`（当前 dynamic object，字段爆炸风险）。
- 是否需要 `traceId` 提升为顶层 keyword 以便按 trace 检索。
```

