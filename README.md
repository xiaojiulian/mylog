# mylog

日志采集链路简版实现，用于验证「业务日志 → Kafka → Elasticsearch」的最小闭环。

```
业务应用 ── log4j2 ──> KafkaLogAppender ──> Kafka(topic: app-logs) ──> LogConsumerToEs ──> ES(_bulk)
                        采样端(producer)                                    消费端(consumer)
```

- 采样端：自定义 log4j2 Appender，把日志事件序列化为 JSON 后交给 KafkaProducer 异步发送，正常情况下业务线程不阻塞（broker 不可用时会阻塞到 `max.block.ms`，默认 5s）。
- 消费端：Kafka Consumer 攒批（按条数或时间触发），通过 ES `_bulk` 写 NDJSON，成功后才提交 offset。
- 不依赖 ES 官方客户端，消费端用 JDK 自带 `HttpClient` 调 REST 接口。

## 目录结构

```
.
├── pom.xml
├── docker-compose.yml                       # 本地 Kafka + ES 单机环境
├── es/logs-index-template.json              # ES 索引模板（按天滚动）
└── src/main
    ├── java/com/example/mylog
    │   ├── appender/KafkaLogAppender.java   # 采样端核心：log4j2 插件
    │   ├── producer/LogProducerApp.java     # 采样端示例业务
    │   └── consumer/
    │       ├── LogConsumerToEs.java         # 消费端主循环
    │       └── EsBulkWriter.java            # ES _bulk 批量写入
    └── resources/log4j2.xml
```

## 快速开始

### 1. 起本地 Kafka 与 ES

```bash
docker compose up -d
# 等 ES 就绪
curl -s http://localhost:9200/_cluster/health?pretty
```

### 2. 建索引模板

```bash
curl -s -XPUT "http://localhost:9200/_index_template/mylog-logs" \
  -H "Content-Type: application/json" \
  -d @es/logs-index-template.json
```

### 3. 编译

```bash
mvn -q -DskipTests package
```

产物：`target/classes` + `target/lib/*`（依赖已复制到 lib）。

### 4. 启动消费端

```bash
java -cp "target/classes:target/lib/*" com.example.mylog.consumer.LogConsumerToEs
```

### 5. 启动采样端

```bash
java -cp "target/classes:target/lib/*" -Dcount=50 com.example.mylog.producer.LogProducerApp
# 或 mvn -q exec:java -Dexec.mainClass=com.example.mylog.producer.LogProducerApp
```

### 6. 校验

```bash
curl -s "http://localhost:9200/mylog-logs-*/_search?pretty&size=2"
```

## 配置项

### 采样端（log4j2.xml / 环境变量）

| 项 | 环境变量 | 默认值 | 说明 |
| --- | --- | --- | --- |
| bootstrapServers | `KAFKA_BOOTSTRAP` | `localhost:9092` | Kafka 地址 |
| topic | `KAFKA_TOPIC` | `app-logs` | 目标 topic |
| app | `APP_NAME` | `mylog-producer` | 写入文档的 `app` 字段 |
| lingerMs | — | `20` | 客户端攒批等待 |
| batchSizeBytes | — | `16384` | 单批字节上限 |

### 消费端（环境变量）

| 项 | 环境变量 | 默认值 | 说明 |
| --- | --- | --- | --- |
| Kafka 地址 | `KAFKA_BOOTSTRAP` | `localhost:9092` | — |
| topic | `KAFKA_TOPIC` | `app-logs` | — |
| 消费组 | `KAFKA_GROUP` | `mylog-es-sink` | — |
| 起始位点 | `KAFKA_AUTO_OFFSET_RESET` | `earliest` | 无提交位点时从头读 |
| ES 地址 | `ES_URL` | `http://localhost:9200` | 不带结尾斜杠 |
| ES 用户名/密码 | `ES_USERNAME` / `ES_PASSWORD` | 空 | 空则不带认证头 |
| 索引前缀 | `ES_INDEX_PREFIX` | `mylog-logs` | 实际索引 `<prefix>-yyyy.MM.dd` |
| 批量条数 | `BATCH_SIZE` | `500` | 达到即写 |
| 批量间隔 | `FLUSH_INTERVAL_MS` | `2000` | 超时即写 |
| 拉取超时 | `POLL_TIMEOUT_MS` | `1000` | — |
| ES 请求超时 | `ES_TIMEOUT_SECONDS` | `15` | — |
| 失败重试间隔 | `RETRY_BACKOFF_MS` | `2000` | 写失败后回退等待 |

## 日志文档结构

```json
{
  "@timestamp": "2026-12-09T11:20:01.234Z",
  "level": "INFO",
  "logger": "com.example.mylog.producer.LogProducerApp",
  "thread": "main",
  "app": "mylog-producer",
  "host": "app-01",
  "message": "订单创建成功 orderId=10001 amount=99.9",
  "mdc": { "traceId": "trace-000001" },
  "exception_class": "java.lang.IllegalStateException",
  "stack_trace": "java.lang.IllegalStateException: ...",
  "kafka_topic": "app-logs",
  "kafka_partition": 1,
  "kafka_offset": 42
}
```

## 设计取舍（简版范围）

- **采样可用性优先**：`acks=1`、`max.block.ms=5s`；Kafka 不可用时日志会被丢弃并打印到 stderr，业务请求不会失败（仅可能在元数据拉取阶段最多阻塞 5s）。生产环境建议加本地磁盘缓冲或双写兜底。
- **至少一次语义**：`enable.auto.commit=false`，`_bulk` 成功后 `commitSync`；写失败会 `seek` 回本批起点重试，可能产生少量重复文档，日志场景可接受（需要精确一次时应基于业务 ID 做 `_id` 幂等）。
- **部分失败处理**：ES 返回 `errors=true` 时统计失败条数并打印前 3 条原因，当前版本不单独重试失败条目，后续可加死信 topic。
- **未包含**：多实例消费者再均衡调优、背压、压缩与索引生命周期（ILM）、监控指标、鉴权 TLS 细节。
