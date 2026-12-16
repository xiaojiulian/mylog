---
title: ADR-0005 采样端优先可用性而非投递保证
status: verified
layer: decision
sources:
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
  - README.md
updated: 2026-12-16
verified-at: 2026-12-16
verified-by: human-review-gate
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
