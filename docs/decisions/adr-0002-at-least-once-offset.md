---
title: ADR-0002 消费端采用至少一次语义（成功后提交 offset）
status: verified
layer: decision
sources:
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
  - README.md
updated: 2026-12-16
verified-at: 2026-12-16
verified-by: human-review-gate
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
