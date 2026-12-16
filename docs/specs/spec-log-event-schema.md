---
title: 日志文档字段规格（ES 中的一条日志长什么样）
status: verified
layer: spec
sources:
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
  - es/logs-index-template.json
updated: 2026-12-16
verified-at: 2026-12-16
verified-by: human-review-gate
---

# 日志文档字段规格

一条日志在链路中经历两次加工：**采样端构造**（`KafkaLogAppender.toJson`），
**消费端补充**（`LogConsumerToEs.toDoc`）。ES 中最终文档字段如下。

## 1. 采样端写入的字段

| 字段 | 类型 | 来源 | 说明 |
| --- | --- | --- | --- |
| `@timestamp` | date (ISO-8601 UTC) | `Instant.ofEpochMilli(event.getTimeMillis()).toString()` | ES 模板映射为 `date` |
| `level` | keyword | `event.getLevel().name()` | `INFO` / `WARN` / `ERROR` … |
| `logger` | keyword | `event.getLoggerName()` | 同时被用作 Kafka **消息 key** |
| `thread` | keyword | `event.getThreadName()` | |
| `app` | keyword | appender 的 `app` 参数（env `APP_NAME`） | 见 lesson-001 默认值不一致 |
| `host` | keyword | `InetAddress.getLocalHost().getHostName()`，失败为 `unknown-host` | |
| `message` | text | `getFormattedMessage()`，null 时为空串 | 已做 `{}` 占位符替换 |
| `mdc` | object(dynamic) | `event.getContextData().toMap()`，**为空时不写入该字段** | 对应 `ThreadContext` |
| `exception_class` | keyword | `thrown.getClass().getName()`，仅异常日志 | |
| `stack_trace` | text（`index: false`） | `printStackTrace` 全量 | 不参与检索但可返回 |

## 2. 消费端补充的字段

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `kafka_topic` | keyword | 来自 `ConsumerRecord.topic()` |
| `kafka_partition` | integer | 来自 `record.partition()` |
| `kafka_offset` | long | 来自 `record.offset()` |

使用 `putIfAbsent` 语义：若原始 JSON 已含同名字段则**不覆盖**（`LogConsumerToEs.toDoc`）。

## 3. 非法 JSON 消息的降级文档

当 Kafka value 不是合法 JSON，消费端不丢消息，而是落一条降级文档（`LogConsumerToEs.toDoc` 的 catch 分支）：

```json
{
  "@timestamp": "<当前 UTC 时间>",
  "level": "UNKNOWN",
  "message": "<原始字符串>",
  "parse_error": true,
  "kafka_topic": "...", "kafka_partition": 0, "kafka_offset": 0
}
```

**注意**：`parse_error` 在 `es/logs-index-template.json` 中**未显式映射**，依赖 `dynamic: true` 自动推断。

## 4. 索引路由

`EsBulkWriter.indexFor`：

1. 取 `doc.get("@timestamp")`，若是字符串且长度 ≥ 10；
2. 取前 10 字符，必须匹配 `\d{4}-\d{2}-\d{2}`；
3. 命中 → `"<prefix>-" + date.replace('-', '.')`，例如 `mylog-logs-2026.12.09`；
4. 否则 → 当天 UTC 日期 `<prefix>-<LocalDate.now(UTC)>`（注意此处**未**做 `-`→`.` 替换，实际输出仍是 `2026-12-16` 形式，导致索引名与模板 `mylog-logs-*` 仍匹配，但命名风格不一致）。

> 第 4 点的命名风格差异是**代码实读结论**，是否属于缺陷请人工判定。

## 5. 待人工确认

- `mdc` 嵌套对象是否为 `object` 还是应做 `flattened`（当前 dynamic object，字段爆炸风险）。
- 是否需要 `traceId` 提升为顶层 keyword 以便按 trace 检索。
