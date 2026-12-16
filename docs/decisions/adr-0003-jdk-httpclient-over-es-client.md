---
title: ADR-0003 消费端用 JDK HttpClient 而非 Elasticsearch 官方客户端
status: verified
layer: decision
sources:
  - src/main/java/com/example/mylog/consumer/EsBulkWriter.java
  - pom.xml
  - README.md
updated: 2026-12-16
verified-at: 2026-12-16
verified-by: human-review-gate
---

# ADR-0003 · 消费端用 JDK HttpClient 而非 ES 官方客户端

## 状态

draft

## 背景

向 ES 批量写入可用：
1. `elasticsearch-java` / `RestHighLevelClient`（官方客户端，含 `BulkRequest`）；
2. 直接构造 NDJSON 打 `_bulk` REST。

## 决策

选择 **2**：`java.net.http.HttpClient` + 手写 NDJSON。

## 依据

README：

> 不依赖 ES 官方客户端，消费端用 JDK 自带 `HttpClient` 调 REST 接口。

`pom.xml` 中确实无任何 `co.elastic.clients` 或 `org.elasticsearch` 依赖。

## 权衡

| | JDK HttpClient（已选） | 官方客户端 |
| --- | --- | --- |
| 依赖体积 | 0 新增（JDK 17 自带） | 数十 MB（含 Lucene 部分） |
| 版本耦合 | 无（REST 稳定） | 需与 ES 版本对齐 |
| 类型安全 | 无，手拼 JSON / 手解析响应 | 强类型 |
| 连接池/重试 | 需自建 | 内置 |
| 认证 | 只有 Basic（手写 base64） | API Key / TLS / Cloud |

## 后果

- **正面**：依赖极轻，ES 升级到 8.x/9.x 大概率不用改代码。
- **负面**：
  - `parseResult` 需手动遍历 `items[].index.status` 判断失败（已实现）。
  - 只支持 Basic 认证，不支持 ApiKey / TLS 双向认证。
  - 无内置重试/熔断，全部靠 `LogConsumerToEs.flush` 的 seek 重放。
  - `HttpClient` 连接超时（5s）与请求超时（`ES_TIMEOUT_SECONDS`）分离，需分别认知。

## 待确认

- 生产 ES 若启用 TLS 或 ApiKey，此方案需要扩展（当前代码不支持）。
