---
title: ADR-0001 采样用 log4j2 Appender 而非日志采集 Agent
status: verified
layer: decision
sources:
  - README.md
  - pom.xml
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
updated: 2026-12-16
verified-at: 2026-12-16
verified-by: human-review-gate
---

# ADR-0001 · 采样用 log4j2 Appender 而非日志采集 Agent

## 状态

draft（AI 从代码与 README 推断，未经决策人确认）

## 背景

需要把业务日志送进 Kafka。常见两条路：
1. 部署独立采集 Agent（Filebeat / Fluent Bit / Vector）读日志文件；
2. 在应用内用日志框架的 Appender 直接发送。

## 决策

选择 **方式 2**：自定义 log4j2 `@Plugin` 的 `KafkaLogAppender`，在 `log4j2.xml` 中声明启用。

## 依据（来自代码/README 的事实）

- 仓库只依赖 `log4j-core` / `log4j-api` / `kafka-clients`，未出现任何 Agent 配置或 sidecar。
- `KafkaLogAppender` 直接持有 `KafkaProducer`，`append()` 里 `send`。
- README 强调「业务代码完全不用感知 Kafka」。

## 权衡

| | Appender（已选） | Agent |
| --- | --- | --- |
| 接入成本 | 应用加依赖 + 改 log4j2.xml | 部署运维 |
| 结构化程度 | 高（直接构造 JSON、带 MDC） | 依赖日志格式解析 |
| 与进程生命周期 | 绑死（进程挂则采集停） | 解耦 |
| 阻塞风险 | 有（`max.block.ms=5s`） | 无 |
| 多语言支持 | 仅 Java log4j2 | 通用 |

## 后果

- **正面**：MDC / 异常堆栈天然结构化，无需正则解析日志行。
- **负面**：Kafka 不可用时会在元数据阶段阻塞业务最多 5s；应用需引入 Kafka 客户端依赖；
  非 log4j2 的应用（如 logback）无法直接复用。
- 缓解：README 建议生产环境增加本地磁盘缓冲或双写兜底（**尚未实现**）。

## 待确认

- 是否允许业务应用引入 Kafka 客户端依赖（有依赖治理的团队可能不允许）。
