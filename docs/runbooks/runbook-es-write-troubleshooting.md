---
title: Runbook · ES 写入异常排查
status: verified
layer: runbook
sources:
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
  - src/main/java/com/example/mylog/consumer/EsBulkWriter.java
updated: 2026-12-16
verified-at: 2026-12-16
verified-by: human-review-gate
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
