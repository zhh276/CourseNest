package com.coursenest.ai;

import com.coursenest.content.FileStorageService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AiLlmIntegrationTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final AtomicInteger CALL_COUNT = new AtomicInteger();
    private static volatile String stubAnswer =
            "根据资料，牛顿第二定律指出合外力等于质量乘加速度 [1]。";
    private static volatile int stubStatus = 200;
    private static volatile String lastUserPrompt = "";
    private static HttpServer server;

    static {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/chat/completions", exchange -> {
                CALL_COUNT.incrementAndGet();
                byte[] requestBody = exchange.getRequestBody().readAllBytes();
                try {
                    JsonNode body = MAPPER.readTree(
                            new String(requestBody, StandardCharsets.UTF_8)
                    );
                    lastUserPrompt = body.path("messages").get(1)
                            .path("content").asText("");
                } catch (Exception ignored) {
                    // 测试响应只依赖调用次数和固定回答。
                }
                String payload = stubStatus == 200
                        ? "{\"choices\":[{\"message\":{\"content\":"
                        + MAPPER.writeValueAsString(stubAnswer) + "}}]}"
                        : "{\"error\":{\"message\":\"service unavailable\"}}";
                byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set(
                        "Content-Type",
                        "application/json; charset=utf-8"
                );
                exchange.sendResponseHeaders(stubStatus, bytes.length);
                try (var output = exchange.getResponseBody()) {
                    output.write(bytes);
                }
            });
            server.start();
        } catch (IOException exception) {
            throw new IllegalStateException("启动模型模拟服务失败", exception);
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
        List<String> paths = jdbcTemplate.queryForList(
                "SELECT storage_path FROM repository_files",
                String.class
        );
        paths.forEach(storageService::deleteQuietly);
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
    @DisplayName("真实模型只保存回答实际引用的资料片段")
    void persistsOnlyCitedHits() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "物理课程", "PHY401", "PUBLIC");
        uploadDocx(
                owner,
                repositoryId,
                "力学讲义一.docx",
                "牛顿第二定律指出合外力等于质量乘加速度。"
        );
        uploadDocx(
                owner,
                repositoryId,
                "力学讲义二.docx",
                "牛顿第二定律也可以写成加速度等于合外力除以质量。"
        );
        long conversationId = createConversation(owner, repositoryId);

        MvcResult result = mockMvc.perform(ask(
                        owner,
                        repositoryId,
                        conversationId,
                        "牛顿第二定律是什么"
                ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.covered").value(true))
                .andExpect(jsonPath("$.data.answer").value(stubAnswer))
                .andExpect(jsonPath("$.data.citations", hasSize(1)))
                .andReturn();

        long messageId = objectMapper
                .readTree(result.getResponse().getContentAsString())
                .path("data")
                .path("messageId")
                .asLong();
        assertThat(CALL_COUNT.get()).isEqualTo(1);
        assertThat(lastUserPrompt)
                .contains("牛顿第二定律是什么")
                .contains("力学讲义一.docx")
                .contains("力学讲义二.docx");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_citations WHERE message_id = ?",
                Long.class,
                messageId
        )).isEqualTo(1);
    }

    @Test
    @DisplayName("未覆盖问题不调用模型，模型判定不足时不带引用")
    void uncoveredQuestionsDoNotUseCitations() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "物理课程", "PHY402", "PUBLIC");
        uploadDocx(owner, repositoryId, "力学讲义.docx",
                "牛顿第二定律指出合外力等于质量乘加速度。");
        long conversationId = createConversation(owner, repositoryId);

        mockMvc.perform(ask(owner, repositoryId, conversationId, "火星大气主要成分"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.covered").value(false))
                .andExpect(jsonPath("$.data.answer").value("当前资料未涉及"))
                .andExpect(jsonPath("$.data.citations", hasSize(0)));
        assertThat(CALL_COUNT.get()).isZero();

        stubAnswer = "当前资料未涉及";
        mockMvc.perform(ask(owner, repositoryId, conversationId, "牛顿第二定律是什么"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.covered").value(false))
                .andExpect(jsonPath("$.data.citations", hasSize(0)));
        assertThat(CALL_COUNT.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("模型返回无有效引用时回退到抽取式回答")
    void fallsBackWhenModelDoesNotCiteValidChunks() throws Exception {
        stubAnswer = "模型没有按要求给出任何引用。";
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "物理课程", "PHY403", "PUBLIC");
        uploadDocx(owner, repositoryId, "力学讲义.docx",
                "牛顿第二定律指出合外力等于质量乘加速度。");
        long conversationId = createConversation(owner, repositoryId);

        mockMvc.perform(ask(owner, repositoryId, conversationId, "牛顿第二定律是什么"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.covered").value(true))
                .andExpect(jsonPath("$.data.answer", containsString("根据当前仓库资料")))
                .andExpect(jsonPath("$.data.citations", hasSize(1)));
        assertThat(CALL_COUNT.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("模型服务故障时重试后回退抽取出处")
    void fallsBackOnModelFailure() throws Exception {
        stubStatus = 503;
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "物理课程", "PHY404", "PUBLIC");
        uploadDocx(owner, repositoryId, "力学讲义.docx",
                "牛顿第二定律指出合外力等于质量乘加速度。");
        long conversationId = createConversation(owner, repositoryId);

        mockMvc.perform(ask(owner, repositoryId, conversationId, "牛顿第二定律是什么"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.covered").value(true))
                .andExpect(jsonPath("$.data.answer", containsString("根据当前仓库资料")))
                .andExpect(jsonPath("$.data.citations", hasSize(1)));
        assertThat(CALL_COUNT.get()).isEqualTo(2);
    }

    @Test
    @DisplayName("带文件名引用的问句优先命中正文答案块而不是目录块")
    void ranksAnswerChunkBeforeTableOfContents() throws Exception {
        stubAnswer = "传统软件过程模型包括瀑布模型、快速原型模型、RAD 模型和演化模型 [1]。";
        MockHttpSession owner = registerAndLogin("owner02");
        long repositoryId = createRepository(owner, "软件工程", "SE201", "PUBLIC");
        String toc = "1.1.2 典型例证（OS/360、火星火箭、联盟一号） 1.1.3 软件危机的表现（7 条） "
                + "1.1.4 产生软件危机的原因（客观/主观） 1.1.5 消除软件危机的途径 1.1.2 软件工程 "
                + "1.1.2.1 其他定义（NATO / IEEE） 1.1.2.2 软件工程发展的五个阶段 "
                + "1.1.2.3 Boehm 七条基本原理 1.1.2.4 三要素：方法 / 工具 / 过程 "
                + "1.1.2.5 传统方法学 vs 面向对象方法学 1.1.3 软件生命周期（三时期七阶段表） "
                + "1.1.4 软件过程 1.4.2 传统过程模型 1.4.2 软件过程模型概述 ";
        toc = toc.repeat(3);
        String body = "软件过程是为了获得高质量软件所需要完成的一系列活动任务的框架，它规定了完成各项任务的工作步骤；"
                + "定义了运用方法的顺序、应交付的文档资料、为保证软件质量和协调变化所需的管理措施，"
                + "以及标志各阶段任务完成的里程碑。1.4.2 传统软件过程模型 典型的过程模型："
                + "瀑布模型、快速原型模型、RAD 模型，以及演化模型（增量模型、螺旋模型）。"
                + "瀑布模型（Waterfall Model）1970 年由 W. Royce 提出，是最早的软件开发模型。";
        uploadDocxParagraphs(owner, repositoryId, "软件工程导论_期末开卷复习资料.docx", List.of(toc, body));
        long conversationId = createConversation(owner, repositoryId);

        MvcResult result = mockMvc.perform(ask(
                        owner,
                        repositoryId,
                        conversationId,
                        "关于「软件工程导论_期末开卷复习资料_第1-10章.docx」，传统软件过程模型有哪些"
                ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.covered").value(true))
                .andExpect(jsonPath("$.data.answer", containsString("瀑布模型")))
                .andReturn();

        int first = lastUserPrompt.indexOf("[1] ");
        assertThat(first).isGreaterThanOrEqualTo(0);
        int second = lastUserPrompt.indexOf("[2] ", first + 1);
        String firstChunk = lastUserPrompt.substring(
                first, second > first ? second : lastUserPrompt.length());
        assertThat(firstChunk)
                .contains("传统软件过程模型")
                .contains("瀑布模型")
                .doesNotContain("OS/360");
    }

    private org.springframework.test.web.servlet.RequestBuilder ask(
            MockHttpSession session,
            long repositoryId,
            long conversationId,
            String question
    ) {
        return post(
                "/api/repositories/{repositoryId}/ai/conversations/{conversationId}/ask",
                repositoryId,
                conversationId
        )
                .session(session)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "question": "%s"
                        }
                        """.formatted(question));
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

    private long createRepository(
            MockHttpSession session,
            String name,
            String courseCode,
            String visibility
    ) throws Exception {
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
                                """.formatted(name, courseCode, visibility)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper
                .readTree(result.getResponse().getContentAsString())
                .path("data")
                .path("id")
                .asLong();
    }

    private void uploadDocx(
            MockHttpSession session,
            long repositoryId,
            String fileName,
            String text
    ) throws Exception {
        byte[] bytes;
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            document.createParagraph().createRun().setText(text);
            document.write(output);
            bytes = output.toByteArray();
        }
        mockMvc.perform(multipart("/api/repositories/{id}/contents/files", repositoryId)
                        .file(new MockMultipartFile(
                                "file",
                                fileName,
                                MediaType.APPLICATION_OCTET_STREAM_VALUE,
                                bytes
                        ))
                        .session(session)
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.parseStatus").value("SUCCESS"));
    }

    private void uploadDocxParagraphs(
            MockHttpSession session,
            long repositoryId,
            String fileName,
            List<String> paragraphs
    ) throws Exception {
        byte[] bytes;
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            for (String paragraph : paragraphs) {
                document.createParagraph().createRun().setText(paragraph);
            }
            document.write(output);
            bytes = output.toByteArray();
        }
        mockMvc.perform(multipart("/api/repositories/{id}/contents/files", repositoryId)
                        .file(new MockMultipartFile(
                                "file",
                                fileName,
                                MediaType.APPLICATION_OCTET_STREAM_VALUE,
                                bytes
                        ))
                        .session(session)
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.parseStatus").value("SUCCESS"));
    }

    private long createConversation(
            MockHttpSession session,
            long repositoryId
    ) throws Exception {
        MvcResult result = mockMvc.perform(
                        post("/api/repositories/{id}/ai/conversations", repositoryId)
                                .session(session)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "title": "课程问答"
                                        }
                                        """))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper
                .readTree(result.getResponse().getContentAsString())
                .path("data")
                .path("id")
                .asLong();
    }
}
