package com.coursenest.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.coursenest.content.FileStorageService;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AiQuestionControllerTest {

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
    void clearDatabaseAndUploadedFiles() {
        List<String> storagePaths = jdbcTemplate.queryForList(
                "SELECT storage_path FROM repository_files",
                String.class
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
    @DisplayName("问答复用授权片段、会话归属和引用落库服务")
    void askMessagesAndCitationsUseExistingAuthorizationAndConversationServices()
            throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        MockHttpSession contributor = registerAndLogin("student01");
        long repositoryId = createRepository(owner, "公开课程", "AI201", "PUBLIC");
        uploadDocx(
                owner,
                repositoryId,
                "力学讲义.docx",
                "牛顿第二定律是什么",
                "牛顿第二定律是什么：力等于质量乘加速度。"
        );
        long conversationId = createConversation(
                contributor,
                repositoryId,
                "课程问答"
        );

        MvcResult ask = mockMvc.perform(post(
                        "/api/repositories/{repositoryId}/ai/conversations/{conversationId}/ask",
                        repositoryId,
                        conversationId
                ).session(contributor)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "question": "牛顿第二定律是什么"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.covered").value(true))
                .andExpect(jsonPath("$.data.answer").value(
                        org.hamcrest.Matchers.containsString("根据当前仓库资料")
                ))
                .andExpect(jsonPath("$.data.citations", hasSize(1)))
                .andExpect(jsonPath("$.data.citations[0].fileName")
                        .value("力学讲义.docx"))
                .andReturn();
        JsonNode askData = objectMapper
                .readTree(ask.getResponse().getContentAsString())
                .path("data");
        long messageId = askData.path("messageId").asLong();

        mockMvc.perform(get(
                        "/api/repositories/{repositoryId}/ai/conversations/{conversationId}/messages",
                        repositoryId,
                        conversationId
                ).session(contributor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].role").value("USER"))
                .andExpect(jsonPath("$.data[1].role").value("ASSISTANT"))
                .andExpect(jsonPath("$.data[1].citations", hasSize(1)));
        mockMvc.perform(get(
                        "/api/repositories/{repositoryId}/ai/messages/{messageId}/citations",
                        repositoryId,
                        messageId
                ).session(contributor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].uploader").value("owner01"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_messages WHERE conversation_id = ?",
                Long.class,
                conversationId
        )).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_citations WHERE message_id = ?",
                Long.class,
                messageId
        )).isEqualTo(1);
    }

    @Test
    @DisplayName("未覆盖问题、非会话本人和转私密后均遵守现有边界")
    void uncoveredAndIsolationBoundariesArePreserved() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        MockHttpSession contributor = registerAndLogin("student01");
        long repositoryId = createRepository(owner, "公开课程", "AI202", "PUBLIC");
        uploadDocx(
                owner,
                repositoryId,
                "力学讲义.docx",
                "牛顿第二定律是什么",
                "牛顿第二定律是什么：力等于质量乘加速度。"
        );
        long conversationId = createConversation(
                contributor,
                repositoryId,
                "个人会话"
        );

        mockMvc.perform(post(
                        "/api/repositories/{repositoryId}/ai/conversations/{conversationId}/ask",
                        repositoryId,
                        conversationId
                ).session(contributor)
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

        mockMvc.perform(post(
                        "/api/repositories/{repositoryId}/ai/conversations/{conversationId}/ask",
                        repositoryId,
                        conversationId
                ).session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "question": "牛顿第二定律是什么"
                                }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONVERSATION_NOT_FOUND"));

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "公开课程",
                                  "description": "",
                                  "visibility": "PRIVATE"
                                }
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(post(
                        "/api/repositories/{repositoryId}/ai/conversations/{conversationId}/ask",
                        repositoryId,
                        conversationId
                ).session(contributor)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "question": "牛顿第二定律是什么"
                                }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONVERSATION_NOT_FOUND"));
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
            String heading,
            String paragraph
    ) throws Exception {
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
            long repositoryId,
            String title
    ) throws Exception {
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
        return objectMapper
                .readTree(result.getResponse().getContentAsString())
                .path("data")
                .path("id")
                .asLong();
    }
}
