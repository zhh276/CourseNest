package com.coursenest.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RepositoryContentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    @AfterEach
    void clearDatabase() {
        jdbcTemplate.update("DELETE FROM audit_logs");
        jdbcTemplate.update("DELETE FROM repository_contents");
        jdbcTemplate.update("DELETE FROM course_repositories");
        jdbcTemplate.update("DELETE FROM users");
    }

    @Test
    @DisplayName("未登录用户不能访问内容接口")
    void anonymousUserCannotAccessContent() throws Exception {
        mockMvc.perform(get("/api/repositories/1/contents"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/repositories/1/contents")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createContentJson("NOTE", "匿名笔记", "正文")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/contents/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("公开仓库允许登录用户投稿且作者取自会话")
    void contributorCreatesContentWithSessionAuthor() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "C101", "PUBLIC");
        MockHttpSession student = registerAndLogin("student01");
        long studentId = userId("student01");

        String request = """
                {
                  "contentType": "NOTE",
                  "title": "  第一章笔记  ",
                  "bodyText": "  核心知识点  ",
                  "authorId": 999999
                }
                """;
        mockMvc.perform(post("/api/repositories/{id}/contents", repositoryId)
                        .session(student)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.repositoryId").value(repositoryId))
                .andExpect(jsonPath("$.data.authorId").value(studentId))
                .andExpect(jsonPath("$.data.authorUsername").value("student01"))
                .andExpect(jsonPath("$.data.contentType").value("NOTE"))
                .andExpect(jsonPath("$.data.title").value("第一章笔记"))
                .andExpect(jsonPath("$.data.bodyText").value("核心知识点"))
                .andExpect(jsonPath("$.data.parseStatus").doesNotExist());

        assertThat(jdbcTemplate.queryForObject(
                "SELECT author_id FROM repository_contents WHERE repository_id = ?",
                Long.class,
                repositoryId
        )).isEqualTo(studentId);
    }

    @Test
    @DisplayName("管理员可以向公开仓库投稿但不能访问私密仓库")
    void adminCanContributeOnlyToPublicRepository() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long publicId = createRepository(owner, "公开课程", "C102", "PUBLIC");
        long privateId = createRepository(owner, "私密课程", "C103", "PRIVATE");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");
        long adminId = userId("admin01");

        mockMvc.perform(post("/api/repositories/{id}/contents", publicId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createContentJson("QUESTION", "管理员问题", "如何证明")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.authorId").value(adminId))
                .andExpect(jsonPath("$.data.authorUsername").value("admin01"));

        mockMvc.perform(post("/api/repositories/{id}/contents", privateId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createContentJson("NOTE", "越权笔记", "正文")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
        mockMvc.perform(get("/api/repositories/{id}/contents", privateId).session(admin))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
    }

    @Test
    @DisplayName("私密仓库内容仅所有者可读写")
    void privateRepositoryContentIsOwnerOnly() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "私密课程", "C104", "PRIVATE");
        long contentId = createContent(
                owner,
                repositoryId,
                "NOTE",
                "所有者笔记",
                "仅自己可见"
        );
        MockHttpSession student = registerAndLogin("student01");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(get("/api/repositories/{id}/contents", repositoryId).session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)));
        mockMvc.perform(get("/api/contents/{id}", contentId).session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("所有者笔记"));

        for (MockHttpSession outsider : new MockHttpSession[]{student, admin}) {
            mockMvc.perform(get("/api/repositories/{id}/contents", repositoryId).session(outsider))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
            mockMvc.perform(get("/api/contents/{id}", contentId).session(outsider))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("CONTENT_NOT_FOUND"));
            mockMvc.perform(put("/api/contents/{id}", contentId)
                            .session(outsider)
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(updateContentJson("越权修改", "正文")))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("CONTENT_NOT_FOUND"));
            mockMvc.perform(delete("/api/contents/{id}", contentId)
                            .session(outsider)
                            .with(csrf()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("CONTENT_NOT_FOUND"));
        }
    }

    @Test
    @DisplayName("只有作者可以修改内容")
    void onlyAuthorCanUpdateContent() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "C105", "PUBLIC");
        MockHttpSession author = registerAndLogin("author01");
        MockHttpSession other = registerAndLogin("other01");
        long contentId = createContent(author, repositoryId, "NOTE", "旧标题", "旧正文");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(put("/api/contents/{id}", contentId)
                        .session(author)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateContentJson("  新标题  ", "  新正文  ")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("新标题"))
                .andExpect(jsonPath("$.data.bodyText").value("新正文"))
                .andExpect(jsonPath("$.data.authorUsername").value("author01"));

        for (MockHttpSession user : new MockHttpSession[]{other, owner, admin}) {
            mockMvc.perform(put("/api/contents/{id}", contentId)
                            .session(user)
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(updateContentJson("他人修改", "不应成功")))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }

        assertThat(jdbcTemplate.queryForObject(
                "SELECT title FROM repository_contents WHERE id = ?",
                String.class,
                contentId
        )).isEqualTo("新标题");
    }

    @Test
    @DisplayName("普通贡献者不能删除公开仓库内容")
    void contributorCannotDeleteAnyPublicContent() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "C106", "PUBLIC");
        MockHttpSession author = registerAndLogin("author01");
        MockHttpSession other = registerAndLogin("other01");
        long ownContentId = createContent(author, repositoryId, "NOTE", "作者笔记", "正文");
        long otherContentId = createContent(owner, repositoryId, "NOTE", "他人笔记", "正文");

        mockMvc.perform(delete("/api/contents/{id}", ownContentId)
                        .session(author)
                        .with(csrf()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mockMvc.perform(delete("/api/contents/{id}", otherContentId)
                        .session(other)
                        .with(csrf()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM repository_contents WHERE deleted_at IS NULL",
                Long.class
        )).isEqualTo(2L);
    }

    @Test
    @DisplayName("仓库所有者和管理员可以删除公开仓库内容")
    void ownerAndAdminCanDeletePublicContent() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "C107", "PUBLIC");
        MockHttpSession author = registerAndLogin("author01");
        long firstId = createContent(author, repositoryId, "NOTE", "待删一", "正文");
        long secondId = createContent(author, repositoryId, "QUESTION", "待删二", "问题");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(delete("/api/contents/{id}", firstId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/contents/{id}", secondId)
                        .session(admin)
                        .with(csrf()))
                .andExpect(status().isOk());

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM repository_contents WHERE deleted_at IS NOT NULL",
                Long.class
        )).isEqualTo(2L);
    }

    @Test
    @DisplayName("软删除后旧入口失效且保留数据")
    void softDeletedContentDisappearsAndKeepsRow() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "C108", "PUBLIC");
        long ownerId = userId("owner01");
        long contentId = createContent(
                owner,
                repositoryId,
                "QUESTION",
                "待删除问题",
                "问题正文"
        );

        mockMvc.perform(delete("/api/contents/{id}", contentId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk());

        Map<String, Object> stored = jdbcTemplate.queryForMap(
                "SELECT deleted_at, deleted_by FROM repository_contents WHERE id = ?",
                contentId
        );
        assertThat(stored.get("deleted_at")).isNotNull();
        assertThat(((Number) stored.get("deleted_by")).longValue()).isEqualTo(ownerId);

        mockMvc.perform(get("/api/contents/{id}", contentId).session(owner))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONTENT_NOT_FOUND"));
        mockMvc.perform(delete("/api/contents/{id}", contentId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONTENT_NOT_FOUND"));
        mockMvc.perform(get("/api/repositories/{id}/contents", repositoryId).session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM repository_contents WHERE id = ?",
                Long.class,
                contentId
        )).isEqualTo(1L);
    }

    @Test
    @DisplayName("公开仓库转私密后原贡献者立即失去内容访问权")
    void publicToPrivateImmediatelyRevokesContentAccess() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "C109", "PUBLIC");
        MockHttpSession contributor = registerAndLogin("student01");
        long contentId = createContent(
                contributor,
                repositoryId,
                "NOTE",
                "贡献者笔记",
                "正文"
        );
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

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

        mockMvc.perform(get("/api/repositories/{id}/contents", repositoryId)
                        .session(contributor))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
        mockMvc.perform(get("/api/contents/{id}", contentId).session(contributor))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONTENT_NOT_FOUND"));
        mockMvc.perform(put("/api/contents/{id}", contentId)
                        .session(contributor)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateContentJson("旧贡献者修改", "正文")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONTENT_NOT_FOUND"));
        mockMvc.perform(get("/api/contents/{id}", contentId).session(admin))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONTENT_NOT_FOUND"));

        mockMvc.perform(get("/api/repositories/{id}/contents", repositoryId).session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)));
        mockMvc.perform(delete("/api/contents/{id}", contentId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("内容列表支持类型筛选并包含资料文件记录")
    void listSupportsTypeFilterAndReturnsFileRecords() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "C110", "PUBLIC");
        long ownerId = userId("owner01");
        createContent(owner, repositoryId, "NOTE", "笔记", "正文");
        createContent(owner, repositoryId, "QUESTION", "问题", "问题正文");
        long fileId = insertFileContent(repositoryId, ownerId, "课程讲义.pdf");

        mockMvc.perform(get("/api/repositories/{id}/contents", repositoryId)
                        .param("contentType", "NOTE")
                        .session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].contentType").value("NOTE"));
        mockMvc.perform(get("/api/repositories/{id}/contents", repositoryId)
                        .param("contentType", "QUESTION")
                        .session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].contentType").value("QUESTION"));
        mockMvc.perform(get("/api/repositories/{id}/contents", repositoryId)
                        .param("contentType", "FILE")
                        .session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].id").value(fileId))
                .andExpect(jsonPath("$.data[0].parseStatus").value("SUCCESS"));
        mockMvc.perform(get("/api/repositories/{id}/contents", repositoryId)
                        .param("contentType", "UNKNOWN")
                        .session(owner))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CONTENT_TYPE"));
    }

    @Test
    @DisplayName("作者可修改资料标题但不能通过内容接口修改解析正文")
    void fileTitleCanBeEditedWithoutChangingParsedBody() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "C111", "PUBLIC");
        long ownerId = userId("owner01");
        long fileId = insertFileContent(repositoryId, ownerId, "旧文件名.pdf");

        mockMvc.perform(put("/api/contents/{id}", fileId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateContentJson("新文件名.pdf", "")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("新文件名.pdf"))
                .andExpect(jsonPath("$.data.bodyText").value("已解析正文"))
                .andExpect(jsonPath("$.data.parseStatus").value("SUCCESS"));

        mockMvc.perform(put("/api/contents/{id}", fileId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateContentJson("新文件名.pdf", "伪造解析正文")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FILE_BODY_NOT_EDITABLE"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT body_text FROM repository_contents WHERE id = ?",
                String.class,
                fileId
        )).isEqualTo("已解析正文");
    }

    @Test
    @DisplayName("仓库软删除后其内容不可访问")
    void deletedRepositoryHidesContent() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "C112", "PUBLIC");
        long contentId = createContent(owner, repositoryId, "NOTE", "笔记", "正文");

        mockMvc.perform(delete("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/repositories/{id}/contents", repositoryId).session(owner))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
        mockMvc.perform(get("/api/contents/{id}", contentId).session(owner))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONTENT_NOT_FOUND"));
    }

    @Test
    @DisplayName("写操作缺少CSRF令牌时返回403")
    void writeOperationsRequireCsrf() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "C113", "PUBLIC");
        long contentId = createContent(owner, repositoryId, "NOTE", "笔记", "正文");

        mockMvc.perform(post("/api/repositories/{id}/contents", repositoryId)
                        .session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createContentJson("NOTE", "无令牌", "正文")))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/contents/{id}", contentId)
                        .session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateContentJson("无令牌修改", "正文")))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/contents/{id}", contentId).session(owner))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("内容参数不合法时返回400")
    void invalidContentRequestsReturnBadRequest() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "C114", "PUBLIC");
        long contentId = createContent(owner, repositoryId, "NOTE", "笔记", "正文");

        mockMvc.perform(post("/api/repositories/{id}/contents", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createContentJson("FILE", "非法文件", "正文")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(post("/api/repositories/{id}/contents", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createContentJson("NOTE", "", "正文")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(post("/api/repositories/{id}/contents", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createContentJson("NOTE", "a".repeat(256), "正文")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(put("/api/contents/{id}", contentId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateContentJson("", "正文")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @DisplayName("访问不存在的内容返回404")
    void missingContentReturnsNotFound() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");

        mockMvc.perform(get("/api/contents/{id}", Long.MAX_VALUE).session(owner))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONTENT_NOT_FOUND"));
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
        return login(username);
    }

    private MockHttpSession login(String username) throws Exception {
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

    private void insertAdmin(String username) {
        jdbcTemplate.update(
                "INSERT INTO users(username, password_hash, global_role, status) VALUES (?, ?, ?, ?)",
                username,
                passwordEncoder.encode("Password123"),
                "ADMIN",
                "ACTIVE"
        );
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
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        return body.path("data").path("id").asLong();
    }

    private long createContent(
            MockHttpSession session,
            long repositoryId,
            String contentType,
            String title,
            String bodyText
    ) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/repositories/{id}/contents", repositoryId)
                        .session(session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createContentJson(contentType, title, bodyText)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        return body.path("data").path("id").asLong();
    }

    private long insertFileContent(long repositoryId, long authorId, String title) {
        jdbcTemplate.update(
                """
                INSERT INTO repository_contents(
                    repository_id, author_id, content_type, title, body_text, parse_status
                )
                VALUES (?, ?, 'FILE', ?, ?, 'SUCCESS')
                """,
                repositoryId,
                authorId,
                title,
                "已解析正文"
        );
        return jdbcTemplate.queryForObject(
                "SELECT id FROM repository_contents WHERE repository_id = ? AND title = ?",
                Long.class,
                repositoryId,
                title
        );
    }

    private long userId(String username) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE username = ?",
                Long.class,
                username
        );
    }

    private static String createContentJson(String contentType, String title, String bodyText) {
        return """
                {
                  "contentType": "%s",
                  "title": "%s",
                  "bodyText": "%s"
                }
                """.formatted(contentType, title, bodyText);
    }

    private static String updateContentJson(String title, String bodyText) {
        return """
                {
                  "title": "%s",
                  "bodyText": "%s"
                }
                """.formatted(title, bodyText);
    }
}
