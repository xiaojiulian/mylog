---
title: ADR-0006 消费端日志走独立 slf4j 绑定以隔离回环
status: verified
layer: decision
sources:
  - pom.xml
  - src/main/resources/log4j2.xml
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
updated: 2026-12-16
verified-at: 2026-12-16
verified-by: human-review-gate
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
