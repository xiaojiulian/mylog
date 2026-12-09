package com.example.mylog.consumer;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 消费端:把一批文档按 NDJSON 协议批量写入 Elasticsearch(_bulk),使用 JDK 自带
 * HttpClient,不额外引入 ES 客户端。
 *
 * <p>索引按天滚动:{@code <prefix>-yyyy.MM.dd},日期取文档里的 {@code @timestamp}
 * (UTC),缺失时取当天。建议在 ES 上给该 alias 配置 index template,见
 * {@code es/logs-index-template.json}。</p>
 */
public final class EsBulkWriter implements AutoCloseable {

    /** 一次批量写入的结果。failed 为 ES 返回的失败条目数。 */
    public record Result(int total, int failed) {
        public boolean success() {
            return failed == 0;
        }
    }

    private static final Logger log = LoggerFactory.getLogger(EsBulkWriter.class);
    private static final int MAX_ERROR_LOGS = 3;

    private final HttpClient http;
    private final String endpoint;
    private final String authHeader;
    private final String indexPrefix;
    private final Duration requestTimeout;
    private final ObjectMapper mapper = new ObjectMapper();

    public EsBulkWriter(String endpoint, String indexPrefix, String username, String password,
                        Duration requestTimeout) {
        this.endpoint = stripTrailingSlash(endpoint);
        this.indexPrefix = indexPrefix;
        this.requestTimeout = requestTimeout;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        this.authHeader = (username == null || username.isBlank())
                ? null
                : "Basic " + Base64.getEncoder().encodeToString(
                        (username + ":" + (password == null ? "" : password))
                                .getBytes(StandardCharsets.UTF_8));
    }

    public Result bulk(List<Map<String, Object>> docs) throws IOException, InterruptedException {
        if (docs.isEmpty()) {
            return new Result(0, 0);
        }
        String body = buildBulkBody(docs);
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(endpoint + "/_bulk?refresh=false"))
                .timeout(requestTimeout)
                .header("Content-Type", "application/x-ndjson")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        if (authHeader != null) {
            builder.header("Authorization", authHeader);
        }

        HttpResponse<String> response = http.send(builder.build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

        if (response.statusCode() != 200) {
            throw new IOException("ES _bulk 返回 HTTP " + response.statusCode()
                    + "，响应片段: " + truncate(response.body(), 500));
        }
        return parseResult(response.body(), docs.size());
    }

    private String buildBulkBody(List<Map<String, Object>> docs) throws IOException {
        String fallbackIndex = indexPrefix + "-" + LocalDate.now(ZoneOffset.UTC);
        StringBuilder sb = new StringBuilder(docs.size() * 256);
        for (Map<String, Object> doc : docs) {
            sb.append("{\"index\":{\"_index\":\"").append(indexFor(doc, fallbackIndex)).append("\"}}\n");
            sb.append(mapper.writeValueAsString(doc)).append('\n');
        }
        return sb.toString();
    }

    private String indexFor(Map<String, Object> doc, String fallbackIndex) {
        Object timestamp = doc.get("@timestamp");
        if (timestamp instanceof String ts && ts.length() >= 10) {
            String date = ts.substring(0, 10);
            if (date.matches("\\d{4}-\\d{2}-\\d{2}")) {
                return indexPrefix + "-" + date.replace('-', '.');
            }
        }
        return fallbackIndex;
    }

    private Result parseResult(String body, int total) throws IOException {
        JsonNode root = mapper.readTree(body);
        if (!root.path("errors").asBoolean(false)) {
            return new Result(total, 0);
        }
        int failed = 0;
        List<String> firstErrors = new ArrayList<>();
        for (JsonNode item : root.path("items")) {
            JsonNode op = item.path("index").isMissingNode() ? item.elements().next() : item.path("index");
            int status = op.path("status").asInt(200);
            if (status >= 300) {
                failed++;
                if (firstErrors.size() < MAX_ERROR_LOGS) {
                    firstErrors.add("status=" + status + " reason="
                            + op.path("error").path("reason").asText(truncate(op.toString(), 200)));
                }
            }
        }
        if (failed > 0) {
            log.warn("ES 批量写入部分失败: {}/{} 条，示例: {}", failed, total, firstErrors);
        }
        return new Result(total, failed);
    }

    @Override
    public void close() {
        // HttpClient 无需显式关闭
    }

    private static String stripTrailingSlash(String value) {
        String trimmed = value.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max) + "...";
    }
}
