package com.example.mylog.consumer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.WakeupException;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 消费端:Kafka Consumer -> 攒批 -> ES 批量写入。
 *
 * <p>语义为至少一次:批量写入成功后才 commit offset;写入失败或超时则 seek 回本批
 * 起始位置重试,因此 ES 侧可能出现少量重复文档,生产环境应以 {@code _id} 幂等或
 * 接受重复(日志场景通常可以)。</p>
 *
 * <p>全部参数通过环境变量注入,见 {@link Config}。启动方式:
 * {@code java -cp "target/classes:target/lib/*" com.example.mylog.consumer.LogConsumerToEs}</p>
 */
public final class LogConsumerToEs {

    private static final Logger log = LoggerFactory.getLogger(LogConsumerToEs.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private LogConsumerToEs() {
    }

    public static void main(String[] args) {
        Config cfg = Config.fromEnv();
        log.info("启动消费端: bootstrap={} topic={} group={} es={} indexPrefix={} batchSize={} flushIntervalMs={}",
                cfg.bootstrapServers, cfg.topic, cfg.groupId, cfg.esUrl, cfg.indexPrefix,
                cfg.batchSize, cfg.flushIntervalMs);

        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, cfg.bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, cfg.groupId);
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, cfg.autoOffsetReset);
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
        props.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, cfg.batchSize);
        props.put(ConsumerConfig.MAX_POLL_INTERVAL_MS_CONFIG, 300_000);

        KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props);
        EsBulkWriter writer = new EsBulkWriter(cfg.esUrl, cfg.indexPrefix,
                cfg.esUsername, cfg.esPassword, Duration.ofSeconds(cfg.esTimeoutSeconds));

        // 优雅停机:poll 被 wakeup 打断后跳出循环,把缓冲的剩余数据写完再关闭
        Thread shutdownHook = new Thread(consumer::wakeup, "consumer-shutdown");
        Runtime.getRuntime().addShutdownHook(shutdownHook);

        List<ConsumerRecord<String, String>> buffer = new ArrayList<>(cfg.batchSize);
        long lastFlushAt = System.currentTimeMillis();
        long total = 0;
        long failed = 0;

        try {
            consumer.subscribe(List.of(cfg.topic));
            boolean running = true;
            while (running) {
                try {
                    ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(cfg.pollTimeoutMs));
                    if (!records.isEmpty()) {
                        records.forEach(buffer::add);
                    }
                } catch (WakeupException e) {
                    running = false;
                    continue;
                }

                long now = System.currentTimeMillis();
                boolean batchFull = buffer.size() >= cfg.batchSize;
                boolean timeout = !buffer.isEmpty() && now - lastFlushAt >= cfg.flushIntervalMs;
                if (batchFull || timeout) {
                    EsBulkWriter.Result result = flush(consumer, writer, buffer, cfg);
                    total += result.total();
                    failed += result.failed();
                    buffer.clear();
                    lastFlushAt = now;
                    log.info("已写入 {} 条(累计 {} 条,ES 失败 {} 条)",
                            result.total(), total, failed);
                }
            }
            if (!buffer.isEmpty()) {
                EsBulkWriter.Result result = flush(consumer, writer, buffer, cfg);
                total += result.total();
                failed += result.failed();
                log.info("停机前刷新 {} 条", result.total());
            }
            log.info("消费端退出: 共写入 {} 条,ES 失败 {} 条", total, failed);
        } finally {
            try {
                Runtime.getRuntime().removeShutdownHook(shutdownHook);
            } catch (IllegalStateException ignored) {
                // JVM 已在停机流程中
            }
            consumer.close(Duration.ofSeconds(10));
            writer.close();
        }
    }

    /**
     * 写一批:bulk 成功后提交 offset;失败则回退并等待重试。
     */
    private static EsBulkWriter.Result flush(KafkaConsumer<String, String> consumer,
                                             EsBulkWriter writer,
                                             List<ConsumerRecord<String, String>> buffer,
                                             Config cfg) {
        List<Map<String, Object>> docs = new ArrayList<>(buffer.size());
        for (ConsumerRecord<String, String> record : buffer) {
            docs.add(toDoc(record));
        }
        try {
            EsBulkWriter.Result result = writer.bulk(docs);
            // 即使个别文档失败也已尝试过,提交 offset 避免整批反复重试卡死
            consumer.commitSync(Duration.ofSeconds(10));
            return result;
        } catch (Exception e) {
            log.error("ES 批量写入失败,回退 offset 重试: {}", e.toString());
            seekBack(consumer, buffer);
            sleep(cfg.retryBackoffMs);
            return new EsBulkWriter.Result(0, 0);
        }
    }

    private static Map<String, Object> toDoc(ConsumerRecord<String, String> record) {
        try {
            Map<String, Object> parsed = MAPPER.readValue(record.value(), Map.class);
            // 补充 Kafka 元数据,便于排查
            Map<String, Object> doc = new HashMap<>(parsed);
            doc.putIfAbsent("kafka_topic", record.topic());
            doc.putIfAbsent("kafka_partition", record.partition());
            doc.putIfAbsent("kafka_offset", record.offset());
            return doc;
        } catch (Exception e) {
            log.warn("消息不是合法 JSON,按原文落库: partition={} offset={} error={}",
                    record.partition(), record.offset(), e.toString());
            Map<String, Object> doc = new HashMap<>();
            doc.put("@timestamp", java.time.Instant.now().toString());
            doc.put("level", "UNKNOWN");
            doc.put("message", record.value());
            doc.put("parse_error", true);
            doc.put("kafka_topic", record.topic());
            doc.put("kafka_partition", record.partition());
            doc.put("kafka_offset", record.offset());
            return doc;
        }
    }

    private static void seekBack(KafkaConsumer<String, String> consumer, List<ConsumerRecord<String, String>> buffer) {
        Map<TopicPartition, Long> startOffsets = new HashMap<>();
        for (ConsumerRecord<String, String> record : buffer) {
            TopicPartition tp = new TopicPartition(record.topic(), record.partition());
            startOffsets.merge(tp, record.offset(), Math::min);
        }
        startOffsets.forEach(consumer::seek);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 运行参数,全部可通过环境变量覆盖。
     */
    static final class Config {
        final String bootstrapServers;
        final String topic;
        final String groupId;
        final String autoOffsetReset;
        final String esUrl;
        final String esUsername;
        final String esPassword;
        final String indexPrefix;
        final int batchSize;
        final int flushIntervalMs;
        final int pollTimeoutMs;
        final int esTimeoutSeconds;
        final int retryBackoffMs;

        private Config(String bootstrapServers, String topic, String groupId, String autoOffsetReset,
                       String esUrl, String esUsername, String esPassword, String indexPrefix,
                       int batchSize, int flushIntervalMs, int pollTimeoutMs,
                       int esTimeoutSeconds, int retryBackoffMs) {
            this.bootstrapServers = bootstrapServers;
            this.topic = topic;
            this.groupId = groupId;
            this.autoOffsetReset = autoOffsetReset;
            this.esUrl = esUrl;
            this.esUsername = esUsername;
            this.esPassword = esPassword;
            this.indexPrefix = indexPrefix;
            this.batchSize = batchSize;
            this.flushIntervalMs = flushIntervalMs;
            this.pollTimeoutMs = pollTimeoutMs;
            this.esTimeoutSeconds = esTimeoutSeconds;
            this.retryBackoffMs = retryBackoffMs;
        }

        static Config fromEnv() {
            return new Config(
                    env("KAFKA_BOOTSTRAP", "localhost:9092"),
                    env("KAFKA_TOPIC", "app-logs"),
                    env("KAFKA_GROUP", "mylog-es-sink"),
                    env("KAFKA_AUTO_OFFSET_RESET", "earliest"),
                    env("ES_URL", "http://localhost:9200"),
                    env("ES_USERNAME", ""),
                    env("ES_PASSWORD", ""),
                    env("ES_INDEX_PREFIX", "mylog-logs"),
                    Integer.parseInt(env("BATCH_SIZE", "500")),
                    Integer.parseInt(env("FLUSH_INTERVAL_MS", "2000")),
                    Integer.parseInt(env("POLL_TIMEOUT_MS", "1000")),
                    Integer.parseInt(env("ES_TIMEOUT_SECONDS", "15")),
                    Integer.parseInt(env("RETRY_BACKOFF_MS", "2000")));
        }

        private static String env(String key, String defaultValue) {
            String value = System.getenv(key);
            return value == null || value.isBlank() ? defaultValue : value.trim();
        }
    }
}
