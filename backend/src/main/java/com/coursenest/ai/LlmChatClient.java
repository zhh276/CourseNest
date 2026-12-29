package com.coursenest.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * 真实大模型调用客户端（OpenAI 兼容 Chat Completions 协议）。
 *
 * <p>API Key 只从环境变量读取；未配置 Key 时由问答服务回退到抽取式回答。</p>
 */
@Component
public class LlmChatClient {

    private static final Logger log = LoggerFactory.getLogger(LlmChatClient.class);

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final double temperature;
    private final int maxTokens;
    private final int maxRetries;
    private final long readTimeoutMs;

    public LlmChatClient(
            ObjectMapper objectMapper,
            @Value("${coursenest.ai.base-url:https://api.deepseek.com/v1}") String baseUrl,
            @Value("${coursenest.ai.api-key:}") String apiKey,
            @Value("${coursenest.ai.model:deepseek-chat}") String model,
            @Value("${coursenest.ai.temperature:0.2}") double temperature,
            @Value("${coursenest.ai.max-tokens:600}") int maxTokens,
            @Value("${coursenest.ai.connect-timeout-ms:3000}") long connectTimeoutMs,
            @Value("${coursenest.ai.read-timeout-ms:20000}") long readTimeoutMs,
            @Value("${coursenest.ai.max-retries:2}") int maxRetries
    ) {
        this.objectMapper = objectMapper;
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.model = model;
        this.temperature = temperature;
        this.maxTokens = Math.max(1, maxTokens);
        this.maxRetries = Math.max(0, maxRetries);
        this.readTimeoutMs = readTimeoutMs;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                .build();
        log.info("AI 模型客户端初始化：configured={}, baseUrl={}, model={}",
                isConfigured(), baseUrl, model);
    }

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank() && baseUrl != null && !baseUrl.isBlank();
    }

    public String model() {
        return model;
    }

    public String chat(String systemPrompt, String userPrompt) {
        if (!isConfigured()) {
            throw new LlmException(0, "未配置模型 API Key", false);
        }
        String url = trimTrailingSlash(baseUrl) + "/chat/completions";
        Map<String, Object> payload = Map.of(
                "model", model,
                "messages", List.of(
                        Map.of("role", "system", "content", systemPrompt),
                        Map.of("role", "user", "content", userPrompt)
                ),
                "temperature", temperature,
                "max_tokens", maxTokens,
                "stream", false
        );
        String body;
        try {
            body = objectMapper.writeValueAsString(payload);
        } catch (Exception exception) {
            throw new LlmException(0, "模型请求序列化失败", false);
        }

        LlmException last = null;
        int attempts = maxRetries + 1;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofMillis(readTimeoutMs))
                        .header("Authorization", "Bearer " + apiKey)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> response = httpClient.send(
                        request,
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
                );
                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    return parseContent(response.body());
                }
                boolean retryable = response.statusCode() == 429 || response.statusCode() >= 500;
                last = new LlmException(
                        response.statusCode(),
                        "模型服务返回 HTTP " + response.statusCode() + "："
                                + truncate(response.body(), 300),
                        retryable
                );
                if (!retryable) {
                    throw last;
                }
            } catch (LlmException exception) {
                if (!exception.retryable()) {
                    throw exception;
                }
                last = exception;
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new LlmException(0, "模型调用被中断", false);
            } catch (Exception exception) {
                last = new LlmException(
                        0,
                        exception.getClass().getSimpleName() + "："
                                + truncate(exception.getMessage(), 200),
                        true
                );
            }
            if (attempt < attempts) {
                backoff(attempt);
            }
        }
        throw last;
    }

    private String parseContent(String responseBody) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode choices = root.path("choices");
            if (!choices.isArray() || choices.isEmpty()) {
                throw new LlmException(200, "模型响应缺少 choices", false);
            }
            String content = choices.get(0).path("message").path("content").asText(null);
            if (content == null || content.isBlank()) {
                throw new LlmException(200, "模型响应内容为空", false);
            }
            return content.trim();
        } catch (LlmException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new LlmException(
                    200,
                    "模型响应解析失败：" + exception.getClass().getSimpleName(),
                    false
            );
        }
    }

    private static void backoff(int attempt) {
        try {
            Thread.sleep(250L * attempt);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private static String trimTrailingSlash(String value) {
        String result = value.trim();
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }

    public static class LlmException extends RuntimeException {
        private final int statusCode;
        private final boolean retryable;

        public LlmException(int statusCode, String message, boolean retryable) {
            super(message);
            this.statusCode = statusCode;
            this.retryable = retryable;
        }

        public int statusCode() {
            return statusCode;
        }

        public boolean retryable() {
            return retryable;
        }
    }
}
