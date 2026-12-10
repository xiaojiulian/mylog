package com.example.mylog.consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

/**
 * 用 JDK 内置 HttpServer 做桩，验证 _bulk 请求体格式、按天索引和失败计数，
 * 不依赖真实 Elasticsearch。
 */
class EsBulkWriterTest {

    private HttpServer server;
    private final AtomicReference<String> lastBody = new AtomicReference<>();
    private final AtomicReference<String> lastAuth = new AtomicReference<>();
    private volatile int responseStatus = 200;
    private volatile String responseBody = "{\"errors\":false,\"items\":[]}";

    @BeforeEach
    void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/_bulk", exchange -> {
            lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            lastAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(responseStatus, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopStub() {
        server.stop(0);
    }

    private static Map<String, Object> doc(String message) {
        Map<String, Object> doc = new HashMap<>();
        doc.put("message", message);
        return doc;
    }

    private String endpoint() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Test
    void 按文档时间生成按天索引并输出NDJSON() throws Exception {
        try (EsBulkWriter writer = new EsBulkWriter(endpoint(), "mylog-logs", null, null, Duration.ofSeconds(5))) {
            Map<String, Object> doc = new HashMap<>();
            doc.put("@timestamp", "2026-12-09T11:20:01.234Z");
            doc.put("message", "hello");
            Map<String, Object> noTsDoc = new HashMap<>();
            noTsDoc.put("message", "no timestamp");

            EsBulkWriter.Result result = writer.bulk(List.of(doc, noTsDoc));

            assertEquals(2, result.total());
            assertEquals(0, result.failed());
            assertTrue(result.success());

            String[] lines = lastBody.get().split("\n");
            assertEquals(4, lines.length, "两条文档应产生 2 个 action + 2 个 source");
            assertEquals("{\"index\":{\"_index\":\"mylog-logs-2026.12.09\"}}", lines[0]);
            assertTrue(lines[1].contains("\"message\":\"hello\""));
            assertTrue(lines[2].contains("_index"));
            assertTrue(lines[3].contains("no timestamp"));
        }
    }

    @Test
    void 配置用户名时携带Basic认证头() throws Exception {
        try (EsBulkWriter writer = new EsBulkWriter(endpoint(), "mylog-logs", "user", "pwd", Duration.ofSeconds(5))) {
            writer.bulk(List.of(doc("with auth")));
            assertTrue(lastAuth.get() != null && lastAuth.get().startsWith("Basic "));
        }
    }

    @Test
    void 部分文档失败时返回失败条数() throws Exception {
        responseBody = """
                {"errors":true,"items":[
                  {"index":{"status":201}},
                  {"index":{"status":400,"error":{"reason":"mapper_parsing_exception"}}}
                ]}""";
        try (EsBulkWriter writer = new EsBulkWriter(endpoint(), "mylog-logs", null, null, Duration.ofSeconds(5))) {
            EsBulkWriter.Result result = writer.bulk(List.of(doc("a"), doc("b")));
            assertEquals(2, result.total());
            assertEquals(1, result.failed());
            assertFalse(result.success());
        }
    }

    @Test
    void HTTP非200时抛出异常以便回退重试() {
        responseStatus = 500;
        responseBody = "{\"error\":\"boom\"}";
        try (EsBulkWriter writer = new EsBulkWriter(endpoint(), "mylog-logs", null, null, Duration.ofSeconds(5))) {
            assertThrows(IOException.class, () -> writer.bulk(List.of(doc("x"))));
        }
    }
}
