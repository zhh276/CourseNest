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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RepositoryContentAuditTest {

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
    @DisplayName("内容创建修改删除生成完整审计记录")
    void contentLifecycleWritesAuditRecords() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long ownerId = userId("owner01");
        long repositoryId = createRepository(owner, "公开课程", "AUD101", "PUBLIC");
        MockHttpSession author = registerAndLogin("author01");
        long authorId = userId("author01");

        long contentId = createContent(author, repositoryId, "旧标题", "旧正文");
        mockMvc.perform(put("/api/contents/{id}", contentId)
                        .session(author)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "新标题",
                                  "bodyText": "新正文"
                                }
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/contents/{id}", contentId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk());

        List<AuditRow> audits = contentAudits(contentId);
        assertThat(audits).extracting(AuditRow::action)
                .containsExactly("CREATE_CONTENT", "UPDATE_CONTENT", "DELETE_CONTENT");
        assertThat(audits).allSatisfy(audit -> {
            assertThat(audit.repositoryId()).isEqualTo(repositoryId);
            assertThat(audit.targetType()).isEqualTo("CONTENT");
            assertThat(audit.targetId()).isEqualTo(contentId);
            assertThat(audit.targetCourseCode()).isEqualTo("AUD101");
        });
        assertThat(audits).extracting(AuditRow::actorId)
                .containsExactly(authorId, authorId, ownerId);
        assertThat(audits.get(0).beforeData()).isNull();
        assertThat(audits.get(0).targetName()).isEqualTo("旧标题");

        JsonNode createAfter = objectMapper.readTree(audits.get(0).afterData());
        assertThat(createAfter.path("contentType").asText()).isEqualTo("NOTE");
        assertThat(createAfter.path("title").asText()).isEqualTo("旧标题");
        assertThat(createAfter.path("bodyText").asText()).isEqualTo("旧正文");

        JsonNode updateBefore = objectMapper.readTree(audits.get(1).beforeData());
        JsonNode updateAfter = objectMapper.readTree(audits.get(1).afterData());
        assertThat(updateBefore.path("title").asText()).isEqualTo("旧标题");
        assertThat(updateBefore.path("bodyText").asText()).isEqualTo("旧正文");
        assertThat(updateAfter.path("title").asText()).isEqualTo("新标题");
        assertThat(updateAfter.path("bodyText").asText()).isEqualTo("新正文");

        JsonNode deleteBefore = objectMapper.readTree(audits.get(2).beforeData());
        JsonNode deleteAfter = objectMapper.readTree(audits.get(2).afterData());
        assertThat(deleteBefore.path("deleted").asBoolean()).isFalse();
        assertThat(deleteAfter.path("deleted").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("重复提交相同内容和失败操作不新增内容审计")
    void noOpAndFailedOperationsDoNotAddContentAudit() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "AUD102", "PUBLIC");
        MockHttpSession author = registerAndLogin("author01");
        MockHttpSession other = registerAndLogin("other01");
        long contentId = createContent(author, repositoryId, "原标题", "原正文");

        mockMvc.perform(put("/api/contents/{id}", contentId)
                        .session(author)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "原标题",
                                  "bodyText": "原正文"
                                }
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/contents/{id}", contentId)
                        .session(other)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "越权修改",
                                  "bodyText": "不应成功"
                                }
                                """))
                .andExpect(status().isForbidden());

        assertThat(contentAudits(contentId)).hasSize(1);
    }

    @Test
    @DisplayName("管理员删除公开内容时记录管理员为操作人")
    void adminDeleteRecordsAdminAsActor() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "AUD103", "PUBLIC");
        MockHttpSession author = registerAndLogin("author01");
        long contentId = createContent(author, repositoryId, "违规内容", "正文");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");
        long adminId = userId("admin01");

        mockMvc.perform(delete("/api/contents/{id}", contentId)
                        .session(admin)
                        .with(csrf()))
                .andExpect(status().isOk());

        assertThat(contentAudits(contentId).getLast().actorId()).isEqualTo(adminId);
    }

    @Test
    @DisplayName("长标题审计快照截断目标名称但保留完整内容")
    void longTitleKeepsFullJsonAndTruncatedTargetName() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "AUD104", "PUBLIC");
        String longTitle = "长".repeat(200);

        long contentId = createContent(owner, repositoryId, longTitle, "正文");

        AuditRow audit = contentAudits(contentId).getFirst();
        assertThat(audit.targetName()).hasSize(128);
        assertThat(objectMapper.readTree(audit.afterData()).path("title").asText())
                .isEqualTo(longTitle);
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
            String title,
            String bodyText
    ) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/repositories/{id}/contents", repositoryId)
                        .session(session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "contentType": "NOTE",
                                  "title": "%s",
                                  "bodyText": "%s"
                                }
                                """.formatted(title, bodyText)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        return body.path("data").path("id").asLong();
    }

    private long userId(String username) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE username = ?",
                Long.class,
                username
        );
    }

    private List<AuditRow> contentAudits(long contentId) {
        return jdbcTemplate.query(
                """
                SELECT repository_id, actor_id, action, target_type, target_id,
                       target_name, target_course_code, before_data, after_data
                FROM audit_logs
                WHERE target_type = 'CONTENT' AND target_id = ?
                ORDER BY id
                """,
                (resultSet, rowNumber) -> new AuditRow(
                        resultSet.getLong("repository_id"),
                        resultSet.getLong("actor_id"),
                        resultSet.getString("action"),
                        resultSet.getString("target_type"),
                        resultSet.getLong("target_id"),
                        resultSet.getString("target_name"),
                        resultSet.getString("target_course_code"),
                        resultSet.getString("before_data"),
                        resultSet.getString("after_data")
                ),
                contentId
        );
    }

    private record AuditRow(
            long repositoryId,
            long actorId,
            String action,
            String targetType,
            long targetId,
            String targetName,
            String targetCourseCode,
            String beforeData,
            String afterData
    ) {
    }
}
