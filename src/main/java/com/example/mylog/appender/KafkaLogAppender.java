package com.example.mylog.appender;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Node;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.config.plugins.Plugin;
import org.apache.logging.log4j.core.config.plugins.PluginAttribute;
import org.apache.logging.log4j.core.config.plugins.PluginElement;
import org.apache.logging.log4j.core.config.plugins.PluginFactory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 采样端：把 log4j2 日志事件序列化成 JSON 后异步写入 Kafka。
 *
 * <p>在 log4j2.xml 中以 {@code <KafkaLogAppender/>} 使用，插件名
 * {@value #PLUGIN_NAME}。业务线程只做序列化和 {@code producer.send}，
 * 真正的网络发送由 KafkaProducer 后台 IO 线程完成；只有在 broker 不可用、
 * 需要等待元数据时才会阻塞到 {@code max.block.ms}，之后降级为打印 stderr。</p>
 */
@Plugin(name = KafkaLogAppender.PLUGIN_NAME, category = Node.CATEGORY,
        elementType = Appender.ELEMENT_TYPE, printObject = true)
public final class KafkaLogAppender extends AbstractAppender {

    static final String PLUGIN_NAME = "KafkaLogAppender";

    private final ObjectMapper mapper = new ObjectMapper();
    private final String bootstrapServers;
    private final String topic;
    private final String appName;
    private final String host;
    private final int lingerMs;
    private final int batchSizeBytes;

    private volatile KafkaProducer<String, String> producer;

    private KafkaLogAppender(String name, Filter filter, String bootstrapServers, String topic,
                             String appName, int lingerMs, int batchSizeBytes) {
        super(name, filter, null, true, Property.EMPTY_ARRAY);
        this.bootstrapServers = bootstrapServers;
        this.topic = topic;
        this.appName = appName;
        this.host = resolveHost();
        this.lingerMs = lingerMs;
        this.batchSizeBytes = batchSizeBytes;
    }

    @PluginFactory
    public static KafkaLogAppender createAppender(
            @PluginAttribute("name") String name,
            @PluginAttribute("bootstrapServers") String bootstrapServers,
            @PluginAttribute("topic") String topic,
            @PluginAttribute("app") String app,
            @PluginAttribute(value = "lingerMs", defaultInt = 20) int lingerMs,
            @PluginAttribute(value = "batchSizeBytes", defaultInt = 16384) int batchSizeBytes,
            @PluginElement("Filter") Filter filter) {
        if (name == null) {
            System.err.println("[KafkaLogAppender] 缺少 name 配置，appender 已忽略");
            return null;
        }
        return new KafkaLogAppender(
                name,
                filter,
                firstNonBlank(bootstrapServers, System.getenv("KAFKA_BOOTSTRAP"), "localhost:9092"),
                firstNonBlank(topic, System.getenv("KAFKA_TOPIC"), "app-logs"),
                firstNonBlank(app, System.getenv("APP_NAME"), "mylog-app"),
                lingerMs,
                batchSizeBytes);
    }

    @Override
    public void start() {
        Properties props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        // 日志场景优先可用性：acks=1 + 有限阻塞，Kafka 不可用时业务不被拖死
        props.put(ProducerConfig.ACKS_CONFIG, "1");
        props.put(ProducerConfig.LINGER_MS_CONFIG, lingerMs);
        props.put(ProducerConfig.BATCH_SIZE_CONFIG, batchSizeBytes);
        props.put(ProducerConfig.COMPRESSION_TYPE_CONFIG, "gzip");
        props.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 5_000);
        props.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 5_000);
        props.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 10_000);
        this.producer = new KafkaProducer<>(props);
        super.start();
    }

    @Override
    public void append(LogEvent event) {
        KafkaProducer<String, String> p = this.producer;
        if (p == null) {
            return;
        }
        try {
            String json = toJson(event);
            p.send(new ProducerRecord<>(topic, event.getLoggerName(), json), (metadata, ex) -> {
                if (ex != null) {
                    System.err.println("[KafkaLogAppender] 发送失败: " + ex.getMessage());
                }
            });
        } catch (Exception e) {
            // 采样失败不允许影响业务日志链路
            System.err.println("[KafkaLogAppender] 序列化/发送异常: " + e);
        }
    }

    @Override
    public boolean stop(long timeout, TimeUnit timeUnit) {
        setStopped();
        KafkaProducer<String, String> p = this.producer;
        this.producer = null;
        if (p != null) {
            try {
                p.flush();
            } catch (Exception e) {
                System.err.println("[KafkaLogAppender] flush 失败: " + e.getMessage());
            }
            p.close(Duration.ofSeconds(5));
        }
        return true;
    }

    private String toJson(LogEvent event) throws Exception {
        ObjectNode doc = mapper.createObjectNode();
        doc.put("@timestamp", Instant.ofEpochMilli(event.getTimeMillis()).toString());
        doc.put("level", event.getLevel().name());
        doc.put("logger", event.getLoggerName());
        doc.put("thread", event.getThreadName());
        doc.put("app", appName);
        doc.put("host", host);
        doc.put("message", event.getMessage() == null ? "" : event.getMessage().getFormattedMessage());

        if (event.getContextData() != null) {
            Map<String, String> context = event.getContextData().toMap();
            if (!context.isEmpty()) {
                ObjectNode mdc = doc.putObject("mdc");
                context.forEach(mdc::put);
            }
        }

        Throwable thrown = event.getThrown();
        if (thrown != null) {
            doc.put("exception_class", thrown.getClass().getName());
            doc.put("stack_trace", stackTrace(thrown));
        }
        return mapper.writeValueAsString(doc);
    }

    private static String stackTrace(Throwable thrown) {
        StringWriter buffer = new StringWriter();
        thrown.printStackTrace(new PrintWriter(buffer));
        return buffer.toString();
    }

    private static String resolveHost() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            return "unknown-host";
        }
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "";
    }
}
