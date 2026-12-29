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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 成员B AI 精化的集成验证（多来源引用、引用质量、重新解析幂等）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AiRefinementIntegrationTest {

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
    @DisplayName("多份资料命中时回答展示多个来源，并带文件名与位置")
    void answerShowsMultipleSourcesWithFileNamesAndPositions() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        MockHttpSession student = registerAndLogin("student01");
        long repositoryId = createRepository(owner, "物理课程", "PHY301", "PUBLIC");

        uploadDocx(owner, repositoryId, "讲义A.docx", "热力学第一定律",
                "热力学第一定律说明系统内能变化等于吸收热量减去对外做功。");
        uploadDocx(owner, repositoryId, "习题B.docx", "热力学第一定律应用",
                "热力学第一定律在等容过程中不做体积功，吸收的热量全部转化为内能增量。");
        uploadDocx(student, repositoryId, "笔记C.docx", "热力学第一定律小结",
                "热力学第一定律是能量守恒定律在热现象中的表现形式。");

        long conversationId = createConversation(student, repositoryId, "课程问答");
        MvcResult result = mockMvc.perform(post(
                        "/api/repositories/{repositoryId}/ai/conversations/{conversationId}/ask",
                        repositoryId,
                        conversationId
                ).session(student)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "question": "热力学第一定律是什么"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.covered").value(true))
                .andExpect(jsonPath("$.data.citations", hasSize(3)))
                .andReturn();

        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
        Set<String> fileNames = new HashSet<>();
        for (JsonNode citation : data.path("citations")) {
            fileNames.add(citation.path("fileName").asText());
            assertThat(citation.path("uploader").asText()).isNotBlank();
            assertThat(citation.path("position").asText()).isNotBlank();
            assertThat(citation.path("quote").asText()).contains("热力学第一定律");
        }
        assertThat(fileNames).containsExactlyInAnyOrder("讲义A.docx", "习题B.docx", "笔记C.docx");

        String answer = data.path("answer").asText();
        assertThat(answer).contains("讲义A.docx", "习题B.docx", "笔记C.docx");
        assertThat(answer).contains("[1]", "[2]", "[3]");
    }

    @Test
    @DisplayName("重新解析不产生重复切块，引用链路仍可用")
    void reparseIsIdempotentAndPreservesRetrieval() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "物理课程", "PHY302", "PUBLIC");
        long contentId = uploadDocxAndReturnContentId(
                owner, repositoryId, "讲义.docx", "牛顿第二定律",
                "牛顿第二定律指出物体加速度与合外力成正比，与质量成反比。"
        );
        assertThat(chunkCountOf(contentId)).isEqualTo(1);

        mockMvc.perform(post(
                        "/api/repositories/{repositoryId}/contents/{contentId}/reparse",
                        repositoryId,
                        contentId
                ).session(owner)
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.parseStatus").value("SUCCESS"));

        assertThat(chunkCountOf(contentId)).isEqualTo(1);

        long conversationId = createConversation(owner, repositoryId, "复测");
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
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.covered").value(true))
                .andExpect(jsonPath("$.data.citations", hasSize(1)));
    }

    private long chunkCountOf(long contentId) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM document_chunks WHERE content_id = ?",
                Long.class,
                contentId
        );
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
        uploadDocxAndReturnContentId(session, repositoryId, fileName, heading, paragraph);
    }

    private long uploadDocxAndReturnContentId(MockHttpSession session, long repositoryId,
                                              String fileName, String heading, String paragraph)
            throws Exception {
        byte[] bytes;
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            document.createParagraph().createRun().setText(heading);
            document.createParagraph().createRun().setText(paragraph);
            document.write(output);
            bytes = output.toByteArray();
        }
        MvcResult result = mockMvc.perform(multipart("/api/repositories/{id}/contents/files", repositoryId)
                        .file(new MockMultipartFile(
                                "file", fileName, MediaType.APPLICATION_OCTET_STREAM_VALUE, bytes
                        ))
                        .session(session)
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.parseStatus").value("SUCCESS"))
                .andExpect(jsonPath("$.data.bodyText", org.hamcrest.Matchers.containsString(heading)))
                .andExpect(jsonPath("$.data.bodyText",
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.startsWith("抽取 "))))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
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
