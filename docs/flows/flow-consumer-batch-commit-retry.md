---
title: 流程 · 消费端攒批 / 提交 / 回退重试
status: verified
layer: flow
sources:
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
updated: 2026-12-16
verified-at: 2026-12-16
verified-by: human-review-gate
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
