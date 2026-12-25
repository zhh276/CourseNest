package com.coursenest.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RepositoryFileControllerTest {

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
    @DisplayName("上传DOCX后解析切块并支持列表和鉴权下载")
    void uploadsDocxAndDownloadsWithAuthorization() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "FILE101", "PUBLIC");
        byte[] bytes = createDocx("第一章 课程介绍", "这是文件解析测试正文。");
        long contentId = uploadDocx(owner, repositoryId, "课程讲义.docx", bytes);

        mockMvc.perform(get("/api/repositories/{id}/contents", repositoryId)
                        .session(owner)
                        .param("contentType", "FILE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].parseStatus").value("SUCCESS"))
                .andExpect(jsonPath("$.data[0].originalName").value("课程讲义.docx"))
                .andExpect(jsonPath("$.data[0].fileSize").value(bytes.length));

        MvcResult download = mockMvc.perform(get(
                        "/api/repositories/{repositoryId}/contents/{contentId}/download",
                        repositoryId,
                        contentId
                ).session(owner))
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Content-Disposition",
                        containsString("attachment")
                ))
                .andReturn();
        assertThat(download.getResponse().getContentAsByteArray()).isEqualTo(bytes);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM document_chunks WHERE content_id = ?",
                Long.class,
                contentId
        )).isGreaterThan(0);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT action FROM audit_logs WHERE target_id = ? AND target_type = 'CONTENT'",
                String.class,
                contentId
        )).isEqualTo("CREATE_CONTENT");
    }

    @Test
    @DisplayName("重新解析、删除内容会同步刷新和清理检索切块")
    void reparseAndDeleteMaintainChunks() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "FILE102", "PUBLIC");
        long contentId = uploadDocx(
                owner,
                repositoryId,
                "重新解析.docx",
                createDocx("重新解析", "正文内容。")
        );

        mockMvc.perform(post(
                        "/api/repositories/{repositoryId}/contents/{contentId}/reparse",
                        repositoryId,
                        contentId
                ).session(owner).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.parseStatus").value("SUCCESS"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_logs WHERE target_id = ? AND action = 'UPDATE_CONTENT'",
                Long.class,
                contentId
        )).isEqualTo(1);

        mockMvc.perform(delete("/api/contents/{id}", contentId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM document_chunks WHERE content_id = ?",
                Long.class,
                contentId
        )).isZero();
        mockMvc.perform(get(
                        "/api/repositories/{repositoryId}/contents/{contentId}/download",
                        repositoryId,
                        contentId
                ).session(owner))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONTENT_NOT_FOUND"));
    }

    @Test
    @DisplayName("转私密和非作者重解析受现有内容权限约束")
    void fileOperationsUseExistingPermissionBoundaries() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        MockHttpSession author = registerAndLogin("student01");
        MockHttpSession outsider = registerAndLogin("student02");
        long repositoryId = createRepository(owner, "公开课程", "FILE103", "PUBLIC");
        long contentId = uploadDocx(
                author,
                repositoryId,
                "公开资料.docx",
                createDocx("公开资料", "正文。")
        );

        mockMvc.perform(post(
                        "/api/repositories/{repositoryId}/contents/{contentId}/reparse",
                        repositoryId,
                        contentId
                ).session(outsider).with(csrf()))
                .andExpect(status().isForbidden());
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
        mockMvc.perform(get(
                        "/api/repositories/{repositoryId}/contents/{contentId}/download",
                        repositoryId,
                        contentId
                ).session(author))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
    }

    @Test
    @DisplayName("空文件返回400，未知格式上传后标记解析失败")
    void invalidAndUnsupportedFilesFollowContract() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "FILE104", "PUBLIC");

        mockMvc.perform(multipart("/api/repositories/{id}/contents/files", repositoryId)
                        .file(new MockMultipartFile(
                                "file",
                                "空文件.pdf",
                                MediaType.APPLICATION_PDF_VALUE,
                                new byte[0]
                        ))
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMPTY_FILE"));
        mockMvc.perform(multipart("/api/repositories/{id}/contents/files", repositoryId)
                        .file(new MockMultipartFile(
                                "file",
                                "说明.txt",
                                MediaType.TEXT_PLAIN_VALUE,
                                "unsupported".getBytes()
                        ))
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.parseStatus").value("FAILED"));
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

    private long uploadDocx(
            MockHttpSession session,
            long repositoryId,
            String name,
            byte[] bytes
    ) throws Exception {
        MvcResult result = mockMvc.perform(
                        multipart("/api/repositories/{id}/contents/files", repositoryId)
                                .file(new MockMultipartFile(
                                        "file",
                                        name,
                                        MediaType.APPLICATION_OCTET_STREAM_VALUE,
                                        bytes
                                ))
                                .session(session)
                                .with(csrf()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper
                .readTree(result.getResponse().getContentAsString())
                .path("data");
        return data.path("id").asLong();
    }

    private byte[] createDocx(String heading, String paragraph) throws Exception {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            document.createParagraph().createRun().setText(heading);
            document.createParagraph().createRun().setText(paragraph);
            document.write(output);
            return output.toByteArray();
        }
    }
}
