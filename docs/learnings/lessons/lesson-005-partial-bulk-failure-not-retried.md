---
title: Lesson-005 _bulk 部分失败只计数、不重试，且照常提交 offset
status: verified
layer: learning
severity: high
sources:
  - src/main/java/com/example/mylog/consumer/EsBulkWriter.java
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
updated: 2026-12-16
verified-at: 2026-12-16
verified-by: human-review-gate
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
