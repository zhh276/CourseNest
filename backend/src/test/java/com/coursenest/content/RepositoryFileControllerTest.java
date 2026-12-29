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
    @DisplayName("重新解析刷新切块，软删除保留历史切块但禁止下载")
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
        )).isGreaterThan(0);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT deleted_at IS NOT NULL FROM repository_contents WHERE id = ?",
                Boolean.class,
                contentId
        )).isTrue();
        mockMvc.perform(get(
                        "/api/repositories/{repositoryId}/contents/{contentId}/download",
                        repositoryId,
                        contentId
                ).session(owner))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONTENT_NOT_FOUND"));
    }

    @Test
    @DisplayName("已被AI引用的内容仍可软删除且不会破坏引用记录")
    void deletingCitedContentDoesNotBreakCitationForeignKey() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(
                owner,
                "公开课程",
                "FILE109",
                "PUBLIC"
        );
        long contentId = uploadDocx(
                owner,
                repositoryId,
                "已引用资料.docx",
                createDocx("牛顿第二定律", "合外力等于质量乘加速度。")
        );
        long chunkId = jdbcTemplate.queryForObject(
                "SELECT MIN(id) FROM document_chunks WHERE content_id = ?",
                Long.class,
                contentId
        );
        long userId = jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE username = 'owner01'",
                Long.class
        );
        jdbcTemplate.update(
                """
                INSERT INTO ai_conversations(repository_id, user_id, title)
                VALUES (?, ?, '历史引用')
                """,
                repositoryId,
                userId
        );
        long conversationId = jdbcTemplate.queryForObject(
                "SELECT MAX(id) FROM ai_conversations WHERE repository_id = ?",
                Long.class,
                repositoryId
        );
        jdbcTemplate.update(
                """
                INSERT INTO ai_messages(conversation_id, role, content)
                VALUES (?, 'ASSISTANT', '依据资料回答')
                """,
                conversationId
        );
        long messageId = jdbcTemplate.queryForObject(
                "SELECT MAX(id) FROM ai_messages WHERE conversation_id = ?",
                Long.class,
                conversationId
        );
        jdbcTemplate.update(
                "INSERT INTO ai_citations(message_id, chunk_id) VALUES (?, ?)",
                messageId,
                chunkId
        );

        mockMvc.perform(delete("/api/contents/{id}", contentId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk());

        assertThat(jdbcTemplate.queryForObject(
                "SELECT deleted_at IS NOT NULL FROM repository_contents WHERE id = ?",
                Boolean.class,
                contentId
        )).isTrue();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM document_chunks WHERE content_id = ?",
                Long.class,
                contentId
        )).isGreaterThan(0);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_citations WHERE message_id = ? AND chunk_id = ?",
                Long.class,
                messageId,
                chunkId
        )).isEqualTo(1);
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
        mockMvc.perform(get("/api/repositories/{id}/contents", repositoryId)
                        .session(owner)
                        .param("contentType", "FILE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));
    }

    @Test
    @DisplayName("批量上传允许 10 个文件，超过 10 个时整批拒绝")
    void batchUploadEnforcesTenFileBoundary() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(
                owner,
                "公开课程",
                "FILE105",
                "PUBLIC"
        );

        var acceptedBatch = multipart(
                "/api/repositories/{id}/contents/files/batch",
                repositoryId
        );
        for (int index = 0; index < 10; index++) {
            acceptedBatch.file(new MockMultipartFile(
                    "files",
                    "资料-" + index + ".txt",
                    MediaType.TEXT_PLAIN_VALUE,
                    new byte[]{1}
            ));
        }
        mockMvc.perform(acceptedBatch.session(owner).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(10)))
                .andExpect(jsonPath("$.data[0].index").value(0))
                .andExpect(jsonPath("$.data[0].ok").value(true))
                .andExpect(jsonPath("$.data[0].data.parseStatus").value("FAILED"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM repository_contents "
                        + "WHERE repository_id = ? AND deleted_at IS NULL",
                Long.class,
                repositoryId
        )).isEqualTo(10);

        var rejectedBatch = multipart(
                "/api/repositories/{id}/contents/files/batch",
                repositoryId
        );
        for (int index = 0; index < 11; index++) {
            rejectedBatch.file(new MockMultipartFile(
                    "files",
                    "超限-" + index + ".txt",
                    MediaType.TEXT_PLAIN_VALUE,
                    new byte[]{1}
            ));
        }
        mockMvc.perform(rejectedBatch.session(owner).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TOO_MANY_FILES"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM repository_contents "
                        + "WHERE repository_id = ? AND deleted_at IS NULL",
                Long.class,
                repositoryId
        )).isEqualTo(10);
    }

    @Test
    @DisplayName("批量上传中损坏文件解析失败，但不阻塞其他文件")
    void batchUploadIsolatesSingleFileParseFailure() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(
                owner,
                "公开课程",
                "FILE107",
                "PUBLIC"
        );
        byte[] validDocx = createDocx("批量处理", "有效文件仍应解析成功。");

        mockMvc.perform(multipart(
                        "/api/repositories/{id}/contents/files/batch",
                        repositoryId
                )
                        .file(new MockMultipartFile(
                                "files",
                                "损坏.pdf",
                                MediaType.APPLICATION_PDF_VALUE,
                                "not-a-pdf".getBytes()
                        ))
                        .file(new MockMultipartFile(
                                "files",
                                "正常讲义.docx",
                                MediaType.APPLICATION_OCTET_STREAM_VALUE,
                                validDocx
                        ))
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].ok").value(true))
                .andExpect(jsonPath("$.data[0].data.parseStatus").value("FAILED"))
                .andExpect(jsonPath("$.data[1].ok").value(true))
                .andExpect(jsonPath("$.data[1].data.parseStatus").value("SUCCESS"));
    }

    @Test
    @DisplayName("单仓库文件总量允许恰好 500MB，超过 1 字节即拒绝")
    void repositoryStorageLimitUsesExactBoundary() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(
                owner,
                "容量课程",
                "FILE106",
                "PUBLIC"
        );
        insertExistingFileUsage(
                repositoryId,
                "owner01",
                RepositoryFileService.MAX_REPOSITORY_SIZE - 1
        );

        mockMvc.perform(multipart(
                        "/api/repositories/{id}/contents/files",
                        repositoryId
                )
                        .file(new MockMultipartFile(
                                "file",
                                "最后一个字节.txt",
                                MediaType.TEXT_PLAIN_VALUE,
                                new byte[]{1}
                        ))
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk());

        mockMvc.perform(multipart(
                        "/api/repositories/{id}/contents/files",
                        repositoryId
                )
                        .file(new MockMultipartFile(
                                "file",
                                "超出一个字节.txt",
                                MediaType.TEXT_PLAIN_VALUE,
                                new byte[]{1}
                        ))
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code")
                        .value("REPOSITORY_STORAGE_LIMIT_EXCEEDED"));
    }

    @Test
    @DisplayName("多章节多段落DOCX上传不会因引用位置过长而失败")
    void multiChapterDocxDoesNotExceedLocationLabelLength() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(
                owner,
                "软件工程导论",
                "FILE108",
                "PUBLIC"
        );
        byte[] bytes = createManyParagraphDocx();

        long contentId = uploadDocx(
                owner,
                repositoryId,
                "软件工程导论复习资料.docx",
                bytes
        );

        assertThat(jdbcTemplate.queryForObject(
                "SELECT parse_status FROM repository_contents WHERE id = ?",
                String.class,
                contentId
        )).isEqualTo("SUCCESS");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT MAX(CHAR_LENGTH(location_label)) "
                        + "FROM document_chunks WHERE content_id = ?",
                Long.class,
                contentId
        )).isLessThanOrEqualTo(255L);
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

    private void insertExistingFileUsage(
            long repositoryId,
            String username,
            long fileSize
    ) {
        Long authorId = jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE username = ?",
                Long.class,
                username
        );
        jdbcTemplate.update(
                """
                INSERT INTO repository_contents(
                    repository_id,
                    author_id,
                    content_type,
                    title,
                    parse_status
                ) VALUES (?, ?, 'FILE', '容量基准文件', 'SUCCESS')
                """,
                repositoryId,
                authorId
        );
        Long contentId = jdbcTemplate.queryForObject(
                "SELECT MAX(id) FROM repository_contents WHERE repository_id = ?",
                Long.class,
                repositoryId
        );
        jdbcTemplate.update(
                """
                INSERT INTO repository_files(
                    content_id,
                    storage_path,
                    original_name,
                    mime_type,
                    file_size
                ) VALUES (?, 'capacity-baseline.bin', '容量基准文件.txt',
                          'text/plain', ?)
                """,
                contentId,
                fileSize
        );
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

    private byte[] createManyParagraphDocx() throws Exception {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            for (int index = 1; index <= 500; index++) {
                document.createParagraph().createRun()
                        .setText("软件工程知识点说明第" + index + "条。");
            }
            document.write(output);
            return output.toByteArray();
        }
    }
}
