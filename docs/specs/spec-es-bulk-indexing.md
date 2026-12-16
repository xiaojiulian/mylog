---
title: EsBulkWriter 与 ES _bulk 写入规格
status: verified
layer: spec
sources:
  - src/main/java/com/example/mylog/consumer/EsBulkWriter.java
  - es/logs-index-template.json
  - src/test/java/com/example/mylog/consumer/EsBulkWriterTest.java
updated: 2026-12-16
verified-at: 2026-12-16
verified-by: human-review-gate
---

# EsBulkWriter 与 ES `_bulk` 写入规格

`EsBulkWriter implements AutoCloseable`，用 JDK `java.net.http.HttpClient` 直连 ES REST，**不引入 ES 官方客户端**。

## 1. 构造与连接

| 入参 | 说明 |
| --- | --- |
| `endpoint` | ES 基址，构造时去掉结尾 `/`（`stripTrailingSlash`） |
| `indexPrefix` | 索引前缀，默认 `mylog-logs` |
| `username` / `password` | 用户名非空时才加 `Authorization: Basic <base64(user:pass)>` |
| `requestTimeout` | 单次请求超时（消费端取 `ES_TIMEOUT_SECONDS`，默认 15s） |

`HttpClient` 的 `connectTimeout` 硬编码为 5s。

## 2. 请求

```
POST <endpoint>/_bulk?refresh=false
Content-Type: application/x-ndjson
[Authorization: Basic ...]
```

body 为每条文档两行：

```
{"index":{"_index":"<prefix>-yyyy.MM.dd"}}\n
<文档 JSON>\n
```

`_index` 由 `indexFor` 决定，规则见 `spec-log-event-schema.md` §4。

## 3. 响应处理

| ES 返回 | 行为 |
| --- | --- |
| HTTP 200 且 `errors=false` | `Result(total, 0)` |
| HTTP 200 且 `errors=true` | 逐 item 看 `status >= 300` 计 `failed`，打印前 3 条 `reason`；返回 `Result(total, failed)` |
| HTTP 非 200 | 抛 `IOException`，消息内含响应片段（截断 500 字符）→ 由调用方回退重试 |

`Result` 是 record：`total`、`failed`，`success()` 等价于 `failed == 0`。

## 4. ES 索引模板（`es/logs-index-template.json`）

- `index_patterns: ["mylog-logs-*"]`
- settings：`number_of_shards=3`、`number_of_replicas=0`、`refresh_interval=5s`
- 显式映射：`@timestamp(date)`、`level/logger/thread/app/host/exception_class/kafka_topic(keyword)`、
  `message(text)`、`stack_trace(text, index:false)`、`mdc(object, dynamic:true)`、
  `kafka_partition(integer)`、`kafka_offset(long)`
- `dynamic: true`：未显式声明的字段（例如 `parse_error`）会被自动推断类型

`index_patterns` 位于 body 顶层、`template` 下含 `settings`/`mappings`，与 ES 8.x
composable template API（`PUT /_index_template/<name>`）的 body 结构**一致**。
`updated` 字段未设置；CI 或其他环境是否复用了这份模板，本仓库无证据。

## 5. 单元测试覆盖（`EsBulkWriterTest`）

用 JDK `com.sun.net.httpserver.HttpServer` 打桩，无需真实 ES：

| 用例 | 断言点 |
| --- | --- |
| `按文档时间生成按天索引并输出NDJSON` | 4 行（2 action + 2 source）、`mylog-logs-2026.12.09`、无时间戳走当天 |
| `配置用户名时携带Basic认证头` | `Authorization` 以 `Basic ` 开头 |
| `部分文档失败时返回失败条数` | `total=2, failed=1, success()=false` |
| `HTTP非200时抛出异常以便回退重试` | 500 → `IOException` |

**未覆盖**：重试逻辑、offset 回退、索引名 `-`/`.` 混用（见 §6）。

## 6. 观察到的实现细节（供 review）

1. `indexFor` 的 fallback 用 `LocalDate.now()` 直接拼接，得到 `mylog-logs-2026-12-16`（连字符），
   而正常路径得到 `mylog-logs-2026.12.09`（点）。两者都匹配 `mylog-logs-*` 模板，但会在 ES 中产生两种命名风格。
2. `parseResult` 中 `item.path("index").isMissingNode() ? item.elements().next() : ...` 分支用于兼容其他 action 类型。
3. `close()` 为空实现（`HttpClient` 无需关闭）——实现 `AutoCloseable` 仅为了 try-with-resources 便利。
4. 部分失败（`errors=true`）**不重试**，直接计数返回，调用方仍会 `commitSync`。

## 7. 待人工确认

- §6.1 的 fallback 索引命名风格不一致是否判定为缺陷并修复。
