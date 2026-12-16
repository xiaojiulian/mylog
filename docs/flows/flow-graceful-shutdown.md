---
title: 流程 · 消费端优雅停机
status: verified
layer: flow
sources:
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
  - src/main/java/com/example/mylog/producer/LogProducerApp.java
updated: 2026-12-16
verified-at: 2026-12-16
verified-by: human-review-gate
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
