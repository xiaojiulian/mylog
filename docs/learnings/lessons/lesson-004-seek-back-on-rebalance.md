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
