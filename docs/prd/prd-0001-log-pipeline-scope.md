---
title: PRD-0001 日志采集链路（简版）的范围与目标
status: verified
layer: prd
sources:
  - README.md
  - pom.xml
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
updated: 2026-12-16
verified-at: 2026-12-16
verified-by: human-review-gate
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
