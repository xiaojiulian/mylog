---
title: KafkaLogAppender（log4j2 插件）规格
status: verified
layer: spec
sources:
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
  - src/main/resources/log4j2.xml
updated: 2026-12-16
verified-at: 2026-12-16
verified-by: human-review-gate
---

# KafkaLogAppender 规格

`@Plugin(name="KafkaLogAppender", category=Node.CATEGORY, elementType=Appender.ELEMENT_TYPE)`
继承 `AbstractAppender`，在 `log4j2.xml` 中直接以 `<KafkaLogAppender .../>` 使用。

## 1. 插件参数

| 属性 | 类型 | 默认值 | 缺省回退（代码） |
| --- | --- | --- | --- |
| `name` | String | 无 | **必填**；缺失时打印 stderr 并返回 `null`（appender 不生效） |
| `bootstrapServers` | String | 无 | 环境变量 `KAFKA_BOOTSTRAP` → `localhost:9092` |
| `topic` | String | 无 | 环境变量 `KAFKA_TOPIC` → `app-logs` |
| `app` | String | 无 | 环境变量 `APP_NAME` → `mylog-app` |
| `lingerMs` | int | `20` | — |
| `batchSizeBytes` | int | `16384` | — |
| `Filter` | Filter | 无 | 透传给 `AbstractAppender` |

`log4j2.xml` 实际写法用 `${env:KAFKA_BOOTSTRAP:-localhost:9092}` 形式，并在 `app` 上给 `mylog-producer`。
**配置层默认值与代码层默认值不同**，见 `learnings/lessons/lesson-001-app-name-default-mismatch.md`。

## 2. KafkaProducer 参数（`start()` 内硬编码）

| 参数 | 值 | 理由（代码注释/可推断） |
| --- | --- | --- |
| `key.serializer` / `value.serializer` | `StringSerializer` | JSON 字符串 |
| `acks` | `1` | 日志场景优先可用性，不追求全副本确认 |
| `linger.ms` | `lingerMs`（默认 20） | 客户端攒批 |
| `batch.size` | `batchSizeBytes`（默认 16384） | |
| `compression.type` | `gzip` | 省带宽 |
| `max.block.ms` | `5000` | broker 不可用时最多阻塞 5s 后降级 |
| `request.timeout.ms` | `5000` | |
| `delivery.timeout.ms` | `10000` | |

> 这些值**不可通过配置覆盖**（写死在代码里），改需改代码。

## 3. 消息构造

```java
p.send(new ProducerRecord<>(topic, event.getLoggerName(), json), callback)
```

- key = logger 名 → 同一 logger 的日志固定落到同一分区，**牺牲了分区均衡**（见 lesson-003）。
- value = `toJson(event)` 的结果。
- 回调只打印失败信息到 stderr，**不做重试、不抛异常**。

## 4. 可用性行为

- `append()` 全程 try/catch，任何异常只 `System.err.println`，**绝不向业务线程抛出**。
- `stop()`：置空 producer 引用 → `flush()` → `close(Duration.ofSeconds(5))`。
- `host` 在构造时解析一次，失败降级为 `unknown-host`。

## 5. 生命周期注意

`LogProducerApp` 末尾调用 `LogManager.shutdown()` 以触发 appender `stop()` 完成 flush。
未调用时，JVM 退出可能丢失 linger 中未发出的批次。

## 6. 待人工确认

- `enable.auto.commit` 无关（生产端）；但生产端是否需要幂等 `enable.idempotence=true`？当前为 `acks=1`，不幂等。
- 是否要为 appender 增加本地磁盘缓冲作为 Kafka 不可用时的兜底（README 已提示「生产环境建议」）。
