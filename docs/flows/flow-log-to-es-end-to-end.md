---
title: 流程 · 一条日志的端到端旅程
status: verified
layer: flow
sources:
  - src/main/java/com/example/mylog/producer/LogProducerApp.java
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
  - src/main/java/com/example/mylog/consumer/LogConsumerToEs.java
  - src/main/java/com/example/mylog/consumer/EsBulkWriter.java
updated: 2026-12-16
verified-at: 2026-12-16
verified-by: human-review-gate
---

# 流程 · 一条日志的端到端旅程

## 参与方

| 角色 | 实现 | 进程 |
| --- | --- | --- |
| 业务代码 | 任意 `Logger.info/warn/error` | 采样端 |
| 采集插件 | `KafkaLogAppender` | 采样端（同进程） |
| 消息队列 | Kafka topic `app-logs`（3 分区） | 独立 |
| 消费端 | 消费组 `mylog-es-sink` | 消费端 |
| 存储 | ES，索引 `mylog-logs-yyyy.MM.dd` | 独立 |

## 主路径（happy path）

1. 业务调用 `log.info("订单创建成功 orderId={} amount={}", id, amount)`。
2. log4j2 按 `log4j2.xml` 的 Root 配置，把事件同时交给 `Console` 和 `Kafka` 两个 appender。
3. `KafkaLogAppender.append` 被调用：
   - `toJson(event)` 构造文档：`@timestamp`、`level`、`logger`、`thread`、`app`、`host`、`message`、可选 `mdc`、可选 `exception_class`/`stack_trace`。
   - `producer.send(new ProducerRecord<>(topic, event.getLoggerName(), json))` → 立即返回，网络发送由后台 IO 线程完成。
   - 回调失败仅 stderr，不重试。
4. Kafka 按 **key=logger 名** 计算分区，消息带 offset。
5. `LogConsumerToEs` 主循环 `poll(1000ms)` 拉取，记录进本地 `buffer`。
6. 触发条件满足（`buffer.size() >= 500` 或距上次刷写 `>= 2000ms`）→ `flush`：
   - 每条记录 `MAPPER.readValue` 成 Map，补 `kafka_topic/kafka_partition/kafka_offset`。
   - `EsBulkWriter.bulk(docs)` 拼 NDJSON，`_index` 由 `@timestamp` 前 10 字符决定。
   - `POST /_bulk?refresh=false`。
7. HTTP 200 → `commitSync(10s)`，清空 buffer，累计计数并打日志。
8. 数据在 `refresh_interval=5s` 后对检索可见。

## 异常分支

| 场景 | 行为 | 后果 |
| --- | --- | --- |
| log4j 事件序列化失败 / `send` 抛异常 | `KafkaLogAppender.append` catch，stderr | 该条日志丢失，业务不受影响 |
| Kafka broker 不可用（元数据阶段） | `max.block.ms=5s` 后抛异常被 catch | 最长阻塞业务 5s，随后日志丢失 |
| Kafka broker 不可用（已发出） | `delivery.timeout.ms=10s` 后回调失败 | 日志丢失，不重试 |
| 消息不是合法 JSON | `toDoc` catch → 降级文档 `parse_error=true` | 不丢，落到当天索引 |
| ES 返回非 200 | `IOException` → `flush` catch → `seek` 回本批起点 + `sleep(2000ms)` → `Result(0,0)` | 整批重试，可能重复 |
| ES `errors=true` 部分失败 | 计数 + 打前 3 条原因 → 仍然 `commitSync` | 失败条目**永久丢弃** |
| `MAX_POLL_INTERVAL` 超时 | Kafka 触发再均衡 | 见 lesson-004 |

## 数据语义总结

- **至少一次**投递到 ES；重复窗口在「`_bulk` 成功但 `commitSync` 失败」与「`seek` 回退重试」两种情况。
- 生产端是**尽力而为**：丢了不重试。
- 因此端到端不等于「恰好一次」，日志场景可接受。

## 相关

- `flows/flow-consumer-batch-commit-retry.md`
- `flows/flow-graceful-shutdown.md`
- `decisions/adr-0002-at-least-once-offset.md`
