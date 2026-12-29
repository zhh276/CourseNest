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

/**
 * 真实模型 HTTP 调用链路测试：用本机 HTTP 服务模拟 OpenAI 兼容端点，
 * 验证 Authorization、JSON 载荷、429 重试、401 不重试和响应解析。
 */
class LlmChatClientTest {

    private HttpServer server;
    private String baseUrl;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AtomicInteger requestCount = new AtomicInteger();
    private final List<String> capturedAuth = new ArrayList<>();
    private final List<String> capturedPaths = new ArrayList<>();
    private final List<JsonNode> capturedBodies = new ArrayList<>();
    private volatile String responseBody = "{\"choices\":[{\"message\":{\"content\":\"依据资料回答 [1]\"}}]}";
    private final List<Integer> responseStatuses = new ArrayList<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requestCount.incrementAndGet();
            capturedAuth.add(exchange.getRequestHeaders().getFirst("Authorization"));
            capturedPaths.add(exchange.getRequestURI().getPath());
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            try {
                capturedBodies.add(objectMapper.readTree(body));
            } catch (Exception exception) {
                capturedBodies.add(null);
            }
            int index = Math.min(requestCount.get() - 1, responseStatuses.size() - 1);
            int status = responseStatuses.isEmpty() ? 200 : responseStatuses.get(Math.max(0, index));
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(status, bytes.length);
            try (var out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/";
    }

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    private LlmChatClient client(String apiKey, int maxRetries) {
        return new LlmChatClient(
                objectMapper, baseUrl, apiKey, "deepseek-chat", 0.2,
                3000, 5000, maxRetries
        );
    }

    @Test
    @DisplayName("未配置 API Key 时不视为已配置")
    void unconfiguredWhenKeyBlank() {
        assertThat(client("   ", 2).isConfigured()).isFalse();
        assertThat(client("sk-test", 2).isConfigured()).isTrue();
        assertThatThrownBy(() -> client("", 2).chat("system", "user"))
                .isInstanceOf(LlmChatClient.LlmException.class)
                .hasMessageContaining("未配置");
    }

    @Test
    @DisplayName("按 OpenAI 兼容协议发送真实 HTTP 请求并解析回答")
    void sendsOpenAiCompatibleRequestAndParsesAnswer() {
        String answer = client("sk-unit-test", 2).chat("系统约束", "问题内容");

        assertThat(answer).isEqualTo("依据资料回答 [1]");
        assertThat(requestCount.get()).isEqualTo(1);
        assertThat(capturedAuth.get(0)).isEqualTo("Bearer sk-unit-test");
        assertThat(capturedPaths.get(0)).isEqualTo("/v1/chat/completions");
        JsonNode body = capturedBodies.get(0);
        assertThat(body.path("model").asText()).isEqualTo("deepseek-chat");
        assertThat(body.path("stream").asBoolean()).isFalse();
        assertThat(body.path("messages").get(0).path("role").asText()).isEqualTo("system");
        assertThat(body.path("messages").get(0).path("content").asText()).isEqualTo("系统约束");
        assertThat(body.path("messages").get(1).path("role").asText()).isEqualTo("user");
        assertThat(body.path("messages").get(1).path("content").asText()).isEqualTo("问题内容");
    }

    @Test
    @DisplayName("429 触发重试后在第二次成功")
    void retriesOn429() {
        responseStatuses.add(429);
        responseStatuses.add(200);

        String answer = client("sk-unit-test", 2).chat("system", "user");

        assertThat(answer).isEqualTo("依据资料回答 [1]");
        assertThat(requestCount.get()).isEqualTo(2);
    }

    @Test
    @DisplayName("401 认证失败立即失败，不重试")
    void doesNotRetryOn401() {
        responseStatuses.add(401);
        LlmChatClient client = client("sk-invalid", 2);

        assertThatThrownBy(() -> client.chat("system", "user"))
                .isInstanceOf(LlmChatClient.LlmException.class)
                .satisfies(e -> {
                    LlmChatClient.LlmException ex = (LlmChatClient.LlmException) e;
                    assertThat(ex.statusCode()).isEqualTo(401);
                    assertThat(ex.retryable()).isFalse();
                });
        assertThat(requestCount.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("响应缺少 choices 时抛出不可重试异常")
    void rejectsEmptyChoices() {
        responseBody = "{\"choices\":[]}";
        assertThatThrownBy(() -> client("sk-unit-test", 2).chat("system", "user"))
                .isInstanceOf(LlmChatClient.LlmException.class)
                .hasMessageContaining("choices");
    }
}
