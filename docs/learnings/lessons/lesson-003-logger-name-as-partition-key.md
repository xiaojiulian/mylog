---
title: Lesson-003 用 logger 名作 Kafka 消息 key 导致分区不均
status: verified
layer: learning
severity: medium
sources:
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
updated: 2026-12-16
verified-at: 2026-12-16
verified-by: human-review-gate
---

# Lesson-003 · 用 logger 名作 Kafka 消息 key 导致分区不均

## 事实

`KafkaLogAppender.append`：

```java
p.send(new ProducerRecord<>(topic, event.getLoggerName(), json), callback);
```

第二个参数是 **key**，值为 logger 全限定名。

## 后果

Kafka 默认分区器对 key 做 murmur2 哈希 → 同一 logger 的所有日志**固定落到同一分区**。

- 一个业务应用里 logger 数量有限（通常几十个），分区数只有 3，
  因此**分区分布取决于 logger 名的哈希，天然不均**。
- 若某 logger（例如 `com.example.mylog.producer.LogProducerApp`）日志量占比极高，
  其所在分区会成为热点，**消费端点并行度失效**（单分区只能被组内一个消费者消费）。
- 相反收益：同一 logger 的消息在分区内**保持顺序**。

## 权衡

| 需求 | 建议 key |
| --- | --- |
| 同 logger 顺序 | logger 名（当前） |
| 分区均衡 | `null` 或 `host`（几乎均匀） |
| 按 trace 顺序 | `traceId`（但会造成极端倾斜） |

日志场景通常**不需要严格顺序**，均衡更重要。示例中 3 分区 + 少量 logger，问题不明显，
但换成高吞吐应用会见效。

## 建议

若不需要顺序保证，改为 `p.send(new ProducerRecord<>(topic, null, json))` 或自定义分区器。
如需保留顺序语义，至少在 README 中写明这一取舍。

## 观察手段

```bash
kafka-run-class.sh kafka.tools.GetOffsetShell --bootstrap-server localhost:9092 --topic app-logs
```
比较各分区 offset 总量是否悬殊。
