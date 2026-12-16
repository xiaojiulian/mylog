---
title: ADR-0004 索引按天滚动且日期取文档 @timestamp（UTC）
status: verified
layer: decision
sources:
  - src/main/java/com/example/mylog/consumer/EsBulkWriter.java
  - es/logs-index-template.json
updated: 2026-12-16
verified-at: 2026-12-16
verified-by: human-review-gate
---

# ADR-0004 · 索引按天滚动且日期取文档 `@timestamp`（UTC）

## 状态

draft

## 背景

日志量随时间增长，需要可滚动、可删除、可隔离的索引策略。

## 决策

`EsBulkWriter.indexFor`：

- 索引名 `<ES_INDEX_PREFIX>-yyyy.MM.dd`，默认前缀 `mylog-logs`；
- 日期取**文档自身的 `@timestamp`** 前 10 字符（UTC，ISO-8601），而非消费时的服务器时间；
- 无合法时间戳时退化为**当天 UTC**。

配套 `es/logs-index-template.json` 以 `mylog-logs-*` 为 pattern。

## 依据

- 用文档时间而非消费时间：避免消费滞后时日志落错日期桶（例如 23:59 产生的日志在 00:01 被消费）。
- UTF/UTC：`@timestamp` 由 `Instant` 生成，天然 UTC，避免时区漂移。

## 权衡

| | 文档时间（已选） | 消费时间 |
| --- | --- | --- |
| 迟到消息 | 落到正确日期 | 落错桶 |
| 与 ES ILM 配合 | 良好（按事件时间滚动） | 偏差 |
| 乱序回填 | 会在已滚动的旧索引上写入 | 简单 |

## 后果

- **正面**：历史补数（replay 旧 offset）会写回历史索引，语义正确。
- **负面**：
  1. fallback 分支用 `LocalDate.now(UTC)` 直接拼接得到 `mylog-logs-2026-12-16`（连字符），
     与主分支 `mylog-logs-2026.12.09`（点）**命名风格不一致**（详见 `spec-es-bulk-indexing.md` §6）。
     虽然仍匹配模板，但会让运维按日期查找索引时困惑。
  2. 按天索引数量随天数线性增长，**当前未配置 ILM**（README 明确「未包含索引生命周期」），
     需要人工清理，否则长期会耗尽集群分片数。

## 待确认

- fallback 命名是否应统一为点分隔（疑似 bug）。
- 是否需要上线 ILM 或至少一个清理 runbook（当前 runbook 未覆盖删除）。
