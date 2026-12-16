---
title: mylog 项目地图（索引）
status: verified
layer: index
updated: 2026-12-16
owner: ai-project-doc-init
verified-at: 2026-12-16
verified-by: human-review-gate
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
