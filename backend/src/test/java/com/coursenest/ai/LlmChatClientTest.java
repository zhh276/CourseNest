package com.coursenest.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LlmChatClientTest {

    private HttpServer server;
    private String baseUrl;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AtomicInteger requestCount = new AtomicInteger();
    private final List<String> capturedAuth = new ArrayList<>();
    private final List<JsonNode> capturedBodies = new ArrayList<>();
    private final List<Integer> responseStatuses = new ArrayList<>();
    private volatile String responseBody =
            "{\"choices\":[{\"message\":{\"content\":\"依据资料回答 [1]\"}}]}";

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requestCount.incrementAndGet();
            capturedAuth.add(exchange.getRequestHeaders().getFirst("Authorization"));
            String body = new String(
                    exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8
            );
            try {
                capturedBodies.add(objectMapper.readTree(body));
            } catch (Exception exception) {
                capturedBodies.add(null);
            }
            int index = Math.min(Math.max(0, requestCount.get() - 1),
                    Math.max(0, responseStatuses.size() - 1));
            int status = responseStatuses.isEmpty() ? 200 : responseStatuses.get(index);
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(status, bytes.length);
            try (var output = exchange.getResponseBody()) {
                output.write(bytes);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/";
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("未配置API Key时不发起模型调用")
    void unconfiguredWhenKeyBlank() {
        assertThat(client("   ", 2).isConfigured()).isFalse();
        assertThat(client("sk-test", 2).isConfigured()).isTrue();
        assertThatThrownBy(() -> client("", 2).chat("system", "user"))
                .isInstanceOf(LlmChatClient.LlmException.class)
                .hasMessageContaining("未配置");
    }

    @Test
    @DisplayName("按OpenAI兼容协议发送请求并限制输出Token")
    void sendsOpenAiCompatibleRequestAndLimitsTokens() {
        String answer = client("sk-unit-test", 2).chat("系统约束", "问题内容");

        assertThat(answer).isEqualTo("依据资料回答 [1]");
        assertThat(requestCount.get()).isEqualTo(1);
        assertThat(capturedAuth.getFirst()).isEqualTo("Bearer sk-unit-test");
        JsonNode body = capturedBodies.getFirst();
        assertThat(body.path("messages").get(0).path("content").asText())
                .isEqualTo("系统约束");
        assertThat(body.path("max_tokens").asInt()).isEqualTo(600);
        assertThat(body.path("stream").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("429会重试，401立即失败")
    void retriesOnlyForRetryableStatuses() {
        responseStatuses.add(429);
        responseStatuses.add(200);
        assertThat(client("sk-unit-test", 2).chat("system", "user"))
                .isEqualTo("依据资料回答 [1]");
        assertThat(requestCount.get()).isEqualTo(2);

        requestCount.set(0);
        responseStatuses.clear();
        responseStatuses.add(401);
        assertThatThrownBy(() -> client("sk-invalid", 2).chat("system", "user"))
                .isInstanceOfSatisfying(
                        LlmChatClient.LlmException.class,
                        exception -> {
                            assertThat(exception.statusCode()).isEqualTo(401);
                            assertThat(exception.retryable()).isFalse();
                        }
                );
        assertThat(requestCount.get()).isEqualTo(1);
    }

    private LlmChatClient client(String apiKey, int maxRetries) {
        return new LlmChatClient(
                objectMapper,
                baseUrl,
                apiKey,
                "deepseek-chat",
                0.2,
                600,
                3000,
                5000,
                maxRetries
        );
    }
}
