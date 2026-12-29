package com.coursenest.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.coursenest.content.FileStorageService;
import com.sun.net.httpserver.HttpServer;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 真实大模型调用与问答链路的集成测试。
 *
 * <p>用本机 HTTP 服务模拟 DeepSeek 兼容端点，验证：命中资料时真实调用模型、
 * 引用仍来自检索结果、未覆盖不调用模型、模型判定资料不足时按契约归一化、
 * 模型服务故障时可回退抽取式回答。</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AiLlmIntegrationTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final AtomicInteger CALL_COUNT = new AtomicInteger();
    private static volatile String stubAnswer = "根据资料，牛顿第二定律指出合外力等于质量乘加速度 [1]。";
    private static volatile int stubStatus = 200;
    private static volatile String lastUserPrompt = "";
    private static HttpServer server;

    static {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/chat/completions", exchange -> {
                CALL_COUNT.incrementAndGet();
                byte[] req = exchange.getRequestBody().readAllBytes();
                try {
                    JsonNode body = MAPPER.readTree(new String(req, StandardCharsets.UTF_8));
                    lastUserPrompt = body.path("messages").get(1).path("content").asText("");
                } catch (Exception ignored) {
                    // 测试中只关心调用次数与回答结果
                }
                String payload = stubStatus == 200
                        ? "{\"choices\":[{\"message\":{\"content\":" + MAPPER.writeValueAsString(stubAnswer) + "}}]}"
                        : "{\"error\":{\"message\":\"service unavailable\"}}";
                byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
                exchange.sendResponseHeaders(stubStatus, bytes.length);
                try (var out = exchange.getResponseBody()) {
                    out.write(bytes);
                }
            });
            server.start();
        } catch (IOException exception) {
            throw new IllegalStateException("启动本机模型模拟服务失败", exception);
        }
    }

    @DynamicPropertySource
    static void configureModel(DynamicPropertyRegistry registry) {
        registry.add("coursenest.ai.base-url",
                () -> "http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
        registry.add("coursenest.ai.api-key", () -> "sk-local-stub");
        registry.add("coursenest.ai.model", () -> "deepseek-chat");
        registry.add("coursenest.ai.max-retries", () -> 1);
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private FileStorageService storageService;

    @BeforeEach
    @AfterEach
    void reset() {
        CALL_COUNT.set(0);
        stubAnswer = "根据资料，牛顿第二定律指出合外力等于质量乘加速度 [1]。";
        stubStatus = 200;
        lastUserPrompt = "";
        List<String> storagePaths = jdbcTemplate.queryForList(
                "SELECT storage_path FROM repository_files", String.class
        );
        storagePaths.forEach(storageService::deleteQuietly);
        jdbcTemplate.update("DELETE FROM ai_citations");
        jdbcTemplate.update("DELETE FROM ai_messages");
        jdbcTemplate.update("DELETE FROM ai_conversations");
        jdbcTemplate.update("DELETE FROM document_chunks");
        jdbcTemplate.update("DELETE FROM audit_logs");
        jdbcTemplate.update("DELETE FROM repository_files");
        jdbcTemplate.update("DELETE FROM repository_contents");
        jdbcTemplate.update("DELETE FROM course_repositories");
        jdbcTemplate.update("DELETE FROM users");
    }

    @Test
    @DisplayName("命中资料时调用真实大模型，且回答与引用契约不变")
    void callsRealModelAndKeepsGroundedCitations() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "物理课程", "PHY401", "PUBLIC");
        uploadDocx(owner, repositoryId, "力学讲义.docx", "牛顿第二定律",
                "牛顿第二定律指出物体加速度与合外力成正比，与质量成反比，公式为 F=ma。");
        long conversationId = createConversation(owner, repositoryId, "课程问答");

        MvcResult result = mockMvc.perform(post(
                        "/api/repositories/{repositoryId}/ai/conversations/{conversationId}/ask",
                        repositoryId, conversationId
                ).session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "question": "牛顿第二定律是什么"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.covered").value(true))
                .andExpect(jsonPath("$.data.citations", hasSize(1)))
                .andExpect(jsonPath("$.data.citations[0].fileName").value("力学讲义.docx"))
                .andExpect(jsonPath("$.data.citations[0].uploader").value("owner01"))
                .andExpect(jsonPath("$.data.citations[0].position").isNotEmpty())
                .andReturn();

        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
        assertThat(data.path("answer").asText()).isEqualTo(stubAnswer);
        assertThat(CALL_COUNT.get()).isEqualTo(1);
        assertThat(lastUserPrompt).contains("牛顿第二定律是什么", "力学讲义.docx", "[1]");
    }

    @Test
    @DisplayName("未覆盖问题不调用模型，直接返回固定文案")
    void doesNotCallModelWhenNotCovered() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "物理课程", "PHY402", "PUBLIC");
        uploadDocx(owner, repositoryId, "力学讲义.docx", "牛顿第二定律",
                "牛顿第二定律指出物体加速度与合外力成正比。");
        long conversationId = createConversation(owner, repositoryId, "课程问答");

        mockMvc.perform(post(
                        "/api/repositories/{repositoryId}/ai/conversations/{conversationId}/ask",
                        repositoryId, conversationId
                ).session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "question": "火星大气主要成分"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.covered").value(false))
                .andExpect(jsonPath("$.data.answer").value("当前资料未涉及"))
                .andExpect(jsonPath("$.data.citations", hasSize(0)));

        assertThat(CALL_COUNT.get()).isZero();
    }

    @Test
    @DisplayName("模型判定资料不足时按契约归一化，不带引用")
    void normalizesModelNotCoveredAnswer() throws Exception {
        stubAnswer = "当前资料未涉及";
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "物理课程", "PHY403", "PUBLIC");
        uploadDocx(owner, repositoryId, "力学讲义.docx", "牛顿第二定律",
                "牛顿第二定律指出物体加速度与合外力成正比。");
        long conversationId = createConversation(owner, repositoryId, "课程问答");

        mockMvc.perform(post(
                        "/api/repositories/{repositoryId}/ai/conversations/{conversationId}/ask",
                        repositoryId, conversationId
                ).session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "question": "牛顿第二定律是什么"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.covered").value(false))
                .andExpect(jsonPath("$.data.answer").value("当前资料未涉及"))
                .andExpect(jsonPath("$.data.citations", hasSize(0)));

        assertThat(CALL_COUNT.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("模型服务故障时回退抽取式回答，仍带出处")
    void fallsBackToExtractiveAnswerOnModelFailure() throws Exception {
        stubStatus = 503;
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "物理课程", "PHY404", "PUBLIC");
        uploadDocx(owner, repositoryId, "力学讲义.docx", "牛顿第二定律",
                "牛顿第二定律指出物体加速度与合外力成正比。");
        long conversationId = createConversation(owner, repositoryId, "课程问答");

        mockMvc.perform(post(
                        "/api/repositories/{repositoryId}/ai/conversations/{conversationId}/ask",
                        repositoryId, conversationId
                ).session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "question": "牛顿第二定律是什么"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.covered").value(true))
                .andExpect(jsonPath("$.data.answer")
                        .value(org.hamcrest.Matchers.containsString("根据当前仓库资料")))
                .andExpect(jsonPath("$.data.citations", hasSize(1)));

        assertThat(CALL_COUNT.get()).isEqualTo(2);
    }

    private MockHttpSession registerAndLogin(String username) throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "%s",
                                  "password": "Password123",
                                  "confirmPassword": "Password123"
                                }
                                """.formatted(username)))
                .andExpect(status().isOk());
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "%s",
                                  "password": "Password123"
                                }
                                """.formatted(username)))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private long createRepository(MockHttpSession session, String name, String code, String visibility)
            throws Exception {
        MvcResult result = mockMvc.perform(post("/api/repositories")
                        .session(session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s",
                                  "courseCode": "%s",
                                  "description": "",
                                  "visibility": "%s"
                                }
                                """.formatted(name, code, visibility)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
    }

    private void uploadDocx(MockHttpSession session, long repositoryId,
                            String fileName, String heading, String paragraph) throws Exception {
        byte[] bytes;
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            document.createParagraph().createRun().setText(heading);
            document.createParagraph().createRun().setText(paragraph);
            document.write(output);
            bytes = output.toByteArray();
        }
        mockMvc.perform(multipart("/api/repositories/{id}/contents/files", repositoryId)
                        .file(new MockMultipartFile(
                                "file", fileName, MediaType.APPLICATION_OCTET_STREAM_VALUE, bytes
                        ))
                        .session(session)
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.parseStatus").value("SUCCESS"));
    }

    private long createConversation(MockHttpSession session, long repositoryId, String title)
            throws Exception {
        MvcResult result = mockMvc.perform(
                        post("/api/repositories/{id}/ai/conversations", repositoryId)
                                .session(session)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "title": "%s"
                                        }
                                        """.formatted(title)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
    }
}
