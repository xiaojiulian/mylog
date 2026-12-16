---
title: Runbook · 本地一键起环境并跑通链路
status: verified
layer: runbook
sources:
  - README.md
  - docker-compose.yml
  - es/logs-index-template.json
  - pom.xml
updated: 2026-12-16
verified-at: 2026-12-16
verified-by: human-review-gate
---

# Runbook · 本地一键起环境并跑通链路

> 环境要求：Docker + Docker Compose、JDK 17、Maven 3.8+。
> **本文件依据 README 与配置文件编写，本次初始化环境内无 Java/Maven/Docker，命令未实际执行验证。**

## 步骤

### 1. 起 Kafka 与 ES

```bash
docker compose up -d
docker compose ps
# 等 ES 就绪（约 20-40s）
curl -s http://localhost:9200/_cluster/health?pretty
```

预期：`status` 为 `green` 或 `yellow`（单节点、`number_of_replicas=0` 时应为 `green`）。

镜像与端口（`docker-compose.yml`）：
- `bitnami/kafka:3.7`，宿主 `9092`，KRaft 模式，`NUM_PARTITIONS=3`，允许自动建 topic；
- `docker.elastic.co/elasticsearch/elasticsearch:8.13.4`，宿主 `9200`，`xpack.security.enabled=false`，堆 512m。

### 2. 建索引模板

```bash
curl -s -XPUT "http://localhost:9200/_index_template/mylog-logs" \
  -H "Content-Type: application/json" \
  -d @es/logs-index-template.json
```

预期返回 `{"acknowledged":true}`。

> ⚠️ 若返回 `mapper_parsing_exception` 或 `unknown field [template]`，说明 body 结构与
> `PUT _index_template` 期望不一致，需人工核对（见 `specs/spec-es-bulk-indexing.md` §4）。

### 3. 编译

```bash
mvn -q -DskipTests package
```

产物：`target/classes/`、`target/lib/*.jar`（`copy-dependencies` 在 package 阶段复制）。

只跑测试：

```bash
mvn -q test
```

### 4. 启动消费端（单独终端）

```bash
java -cp "target/classes:target/lib/*" com.example.mylog.consumer.LogConsumerToEs
```

启动日志应打印实际生效的 `bootstrap/topic/group/es/indexPrefix/batchSize/flushIntervalMs`。

### 5. 启动采样端（另一个终端）

```bash
java -cp "target/classes:target/lib/*" -Dcount=50 com.example.mylog.producer.LogProducerApp
# 或
mvn -q exec:java -Dexec.mainClass=com.example.mylog.producer.LogProducerApp
```

> `-Dcount` 是系统属性，`mvn exec:java` 下需 `-Dexec.args` 或 `MAVEN_OPTS` 传递，行为可能不同，请人工确认。

### 6. 校验

```bash
# 等 refresh_interval(5s) 后再查
sleep 6
curl -s "http://localhost:9200/mylog-logs-*/_search?pretty&size=2"
curl -s "http://localhost:9200/_cat/indices/mylog-logs-*?v"
```

预期：索引名形如 `mylog-logs-2026.12.16`，文档含 `kafka_offset` 等字段。

### 7. 停机

```bash
# 两个终端分别 Ctrl-C；消费端会先 flush 再关闭
docker compose down
# 需要清数据时
docker compose down -v
```

## 常见失败

| 现象 | 可能原因 | 处置 |
| --- | --- | --- |
| 采样端无任何输出 | 未配置 `KafkaLogAppender` 插件扫描路径 | 见 `lesson-002` |
| 消费端启动即报 `NumberFormatException` | 环境变量不是数字 | 检查 `BATCH_SIZE` 等 |
| `_search` 无结果 | 未等 refresh / 模板未建 / 消费端未启动 | 查 `_cat/indices`、消费端日志 |
| 索引名带连字符 | 文档缺 `@timestamp`，走了 fallback | 见 `spec-es-bulk-indexing.md` §6 |

## 相关

- `runbooks/runbook-es-write-troubleshooting.md`
