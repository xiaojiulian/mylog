---
title: 消费端配置项规格（环境变量）
status: verified
layer: spec
sources:
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
  - README.md
updated: 2026-12-16
verified-at: 2026-12-16
verified-by: human-review-gate
---

# 消费端配置项规格

全部来自 `LogConsumerToEs.Config.fromEnv()`，**只读环境变量**，无配置文件、无命令行参数。
`env()` 的实现：值为 null 或 blank 时回退默认值，否则 `trim()`。

## 1. 配置表

| 常量字段 | 环境变量 | 默认值 | 解析方式 | 用途 |
| --- | --- | --- | --- | --- |
| `bootstrapServers` | `KAFKA_BOOTSTRAP` | `localhost:9092` | 字符串 | Kafka 地址 |
| `topic` | `KAFKA_TOPIC` | `app-logs` | 字符串 | 订阅 topic |
| `groupId` | `KAFKA_GROUP` | `mylog-es-sink` | 字符串 | 消费组 |
| `autoOffsetReset` | `KAFKA_AUTO_OFFSET_RESET` | `earliest` | 字符串 | 无提交位点时从头读 |
| `esUrl` | `ES_URL` | `http://localhost:9200` | 字符串 | ES 基址（不带结尾斜杠） |
| `esUsername` | `ES_USERNAME` | 空串 | 字符串 | 空则不带认证头 |
| `esPassword` | `ES_PASSWORD` | 空串 | 字符串 | |
| `indexPrefix` | `ES_INDEX_PREFIX` | `mylog-logs` | 字符串 | 索引名前缀 |
| `batchSize` | `BATCH_SIZE` | `500` | `Integer.parseInt` | 批量条数 & `MAX_POLL_RECORDS` |
| `flushIntervalMs` | `FLUSH_INTERVAL_MS` | `2000` | `Integer.parseInt` | 时间触发刷写 |
| `pollTimeoutMs` | `POLL_TIMEOUT_MS` | `1000` | `Integer.parseInt` | `consumer.poll` 超时 |
| `esTimeoutSeconds` | `ES_TIMEOUT_SECONDS` | `15` | `Integer.parseInt` | ES 请求超时 |
| `retryBackoffMs` | `RETRY_BACKOFF_MS` | `2000` | `Integer.parseInt` | 写失败后等待 |

## 2. 由配置派生的 Consumer 参数

```java
ENABLE_AUTO_COMMIT_CONFIG       = "false"
MAX_POLL_RECORDS_CONFIG         = batchSize
MAX_POLL_INTERVAL_MS_CONFIG     = 300_000   // 硬编码 5 分钟
KEY/VALUE_DESERIALIZER          = StringDeserializer
```

## 3. 陷阱

- 数字类变量走 `Integer.parseInt`，**非法值会直接抛 `NumberFormatException` 导致进程起不来**，没有友好提示。
- `MAX_POLL_INTERVAL_MS=300000` 是硬编码；若 `BATCH_SIZE` 很大且 ES 很慢，单批写入耗时超过 5 分钟会触发再均衡。
- `ES_URL` 结尾是否带 `/` 由 `EsBulkWriter.stripTrailingSlash` 兜底，但 README 仍建议不带。
- 环境变量在**每次启动时**读取一次，运行期修改不生效。

## 4. 待人工确认

- 是否需要支持配置文件/命令行（当前仅 env），以及是否需要密码从 secret 注入。
