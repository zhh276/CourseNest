package com.coursenest.repository;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CourseRepositoryAuditTest {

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
        jdbcTemplate.update("DELETE FROM course_repositories");
        jdbcTemplate.update("DELETE FROM users");
    }

    @Test
    @DisplayName("创建仓库生成审计记录")
    void creatingRepositoryWritesAuditRecord() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long ownerId = userId("owner01");
        long repositoryId = createRepository(owner, "公开仓库", "CS101", "PUBLIC");

        AuditRow audit = onlyAudit(repositoryId);
        assertThat(audit.action()).isEqualTo("CREATE_REPOSITORY");
        assertThat(audit.actorId()).isEqualTo(ownerId);
        assertThat(audit.targetType()).isEqualTo("REPOSITORY");
        assertThat(audit.targetId()).isEqualTo(repositoryId);
        assertThat(audit.targetName()).isEqualTo("公开仓库");
        assertThat(audit.targetCourseCode()).isEqualTo("CS101");
        assertThat(audit.beforeData()).isNull();
        assertThat(audit.result()).isEqualTo("SUCCESS");

        JsonNode after = objectMapper.readTree(audit.afterData());
        assertThat(after.path("name").asText()).isEqualTo("公开仓库");
        assertThat(after.path("description").isNull()).isTrue();
        assertThat(after.path("courseCode").asText()).isEqualTo("CS101");
        assertThat(after.path("visibility").asText()).isEqualTo("PUBLIC");
    }

    @Test
    @DisplayName("修改名称和简介生成审计记录")
    void updatingMetadataWritesBeforeAndAfterData() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "旧名称", "CS201", "PUBLIC");

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateRepositoryJson("新名称", "新简介", "PUBLIC")))
                .andExpect(status().isOk());

        List<AuditRow> audits = audits(repositoryId);
        assertThat(audits).extracting(AuditRow::action)
                .containsExactly("CREATE_REPOSITORY", "UPDATE_REPOSITORY");

        JsonNode before = objectMapper.readTree(audits.get(1).beforeData());
        JsonNode after = objectMapper.readTree(audits.get(1).afterData());
        assertThat(before.path("name").asText()).isEqualTo("旧名称");
        assertThat(before.path("description").isNull()).isTrue();
        assertThat(after.path("name").asText()).isEqualTo("新名称");
        assertThat(after.path("description").asText()).isEqualTo("新简介");
    }

    @Test
    @DisplayName("切换可见性生成审计记录")
    void changingVisibilityWritesAuditRecord() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开仓库", "CS301", "PUBLIC");

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateRepositoryJson("公开仓库", "", "PRIVATE")))
                .andExpect(status().isOk());

        List<AuditRow> audits = audits(repositoryId);
        assertThat(audits).extracting(AuditRow::action)
                .containsExactly("CREATE_REPOSITORY", "CHANGE_VISIBILITY");
        assertThat(objectMapper.readTree(audits.get(1).beforeData()).path("visibility").asText())
                .isEqualTo("PUBLIC");
        assertThat(objectMapper.readTree(audits.get(1).afterData()).path("visibility").asText())
                .isEqualTo("PRIVATE");
    }

    @Test
    @DisplayName("修改课程编号生成审计记录")
    void changingCourseCodeWritesAuditRecord() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开仓库", "CS401", "PUBLIC");

        mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("CS-402")))
                .andExpect(status().isOk());

        List<AuditRow> audits = audits(repositoryId);
        assertThat(audits).extracting(AuditRow::action)
                .containsExactly("CREATE_REPOSITORY", "CHANGE_COURSE_CODE");
        AuditRow audit = audits.get(1);
        assertThat(audit.targetCourseCode()).isEqualTo("CS-402");
        assertThat(objectMapper.readTree(audit.beforeData()).path("courseCode").asText())
                .isEqualTo("CS401");
        assertThat(objectMapper.readTree(audit.afterData()).path("courseCode").asText())
                .isEqualTo("CS-402");
    }

    @Test
    @DisplayName("删除仓库生成审计并保留历史")
    void deletingRepositoryWritesAuditAndKeepsHistory() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long ownerId = userId("owner01");
        long repositoryId = createRepository(owner, "待删除仓库", "CS501", "PUBLIC");

        mockMvc.perform(delete("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk());

        List<AuditRow> audits = audits(repositoryId);
        assertThat(audits).extracting(AuditRow::action)
                .containsExactly("CREATE_REPOSITORY", "DELETE_REPOSITORY");
        AuditRow audit = audits.get(1);
        assertThat(audit.actorId()).isEqualTo(ownerId);
        assertThat(audit.targetName()).isEqualTo("待删除仓库");
        assertThat(audit.targetCourseCode()).isEqualTo("CS501");
        assertThat(objectMapper.readTree(audit.beforeData()).path("deleted").asBoolean()).isFalse();
        assertThat(objectMapper.readTree(audit.afterData()).path("deleted").asBoolean()).isTrue();
        assertThat(audit.result()).isEqualTo("SUCCESS");
    }

    @Test
    @DisplayName("管理员删除公开仓库记录管理员为操作人")
    void adminDeleteRecordsAdminAsActor() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开仓库", "CS601", "PUBLIC");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");
        long adminId = userId("admin01");

        mockMvc.perform(delete("/api/repositories/{id}", repositoryId)
                        .session(admin)
                        .with(csrf()))
                .andExpect(status().isOk());

        AuditRow audit = audits(repositoryId).getLast();
        assertThat(audit.action()).isEqualTo("DELETE_REPOSITORY");
        assertThat(audit.actorId()).isEqualTo(adminId);
    }

    @Test
    @DisplayName("重复提交相同内容不新增审计")
    void repeatedNoOpUpdatesDoNotAddAuditRecords() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开仓库", "CS701", "PUBLIC");

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateRepositoryJson("公开仓库", "", "PUBLIC")))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("CS701")))
                .andExpect(status().isOk());

        assertThat(audits(repositoryId)).hasSize(1);
    }

    @Test
    @DisplayName("失败操作不生成审计")
    void failedOperationsDoNotAddAuditRecords() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long firstId = createRepository(owner, "仓库一", "CS801", "PUBLIC");
        long secondId = createRepository(owner, "仓库二", "CS802", "PUBLIC");
        MockHttpSession student = registerAndLogin("student01");

        mockMvc.perform(put("/api/repositories/{id}", firstId)
                        .session(student)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateRepositoryJson("越权修改", "", "PUBLIC")))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/repositories/{id}/course-code", secondId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("CS801")))
                .andExpect(status().isConflict());
        mockMvc.perform(put("/api/repositories/{id}", secondId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateRepositoryJson("", "", "PUBLIC")))
                .andExpect(status().isBadRequest());

        assertThat(audits(firstId)).hasSize(1);
        assertThat(audits(secondId)).hasSize(1);
    }

    @Test
    @DisplayName("审计快照不会随后续修改变化")
    void auditSnapshotsRemainStable() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "名称一", "CS901", "PUBLIC");

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateRepositoryJson("名称二", "", "PUBLIC")))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("CS902")))
                .andExpect(status().isOk());

        List<AuditRow> audits = audits(repositoryId);
        assertThat(audits.get(0).targetName()).isEqualTo("名称一");
        assertThat(audits.get(0).targetCourseCode()).isEqualTo("CS901");
        assertThat(audits.get(1).targetName()).isEqualTo("名称二");
        assertThat(audits.get(1).targetCourseCode()).isEqualTo("CS901");
        assertThat(audits.get(2).targetName()).isEqualTo("名称二");
        assertThat(audits.get(2).targetCourseCode()).isEqualTo("CS902");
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

    private long userId(String username) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE username = ?",
                Long.class,
                username
        );
    }

    private AuditRow onlyAudit(long repositoryId) {
        List<AuditRow> audits = audits(repositoryId);
        assertThat(audits).hasSize(1);
        return audits.getFirst();
    }

    private List<AuditRow> audits(long repositoryId) {
        return jdbcTemplate.query(
                """
                SELECT repository_id, actor_id, action, target_type, target_id,
                       target_name, target_course_code, before_data, after_data, result
                FROM audit_logs
                WHERE repository_id = ?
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
                        resultSet.getString("after_data"),
                        resultSet.getString("result")
                ),
                repositoryId
        );
    }

    private static String updateRepositoryJson(String name, String description, String visibility) {
        return """
                {
                  "name": "%s",
                  "description": "%s",
                  "visibility": "%s"
                }
                """.formatted(name, description, visibility);
    }

    private static String courseCodeJson(String courseCode) {
        return """
                {
                  "courseCode": "%s"
                }
                """.formatted(courseCode);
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
            String afterData,
            String result
    ) {
    }
}
