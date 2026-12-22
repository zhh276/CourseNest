package com.coursenest.audit;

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

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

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
class AuditQueryControllerTest {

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
    @DisplayName("管理员分页查询公开仓库审计并按时间倒序返回")
    void adminListsPublicAuditsWithPagination() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long ownerId = userId("owner01");
        long repositoryId = createRepository(owner, "旧名称", "AUD101", "PUBLIC");
        updateRepository(owner, repositoryId, "新名称", "PUBLIC");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(get("/api/admin/repositories/audits")
                        .session(admin)
                        .param("repositoryId", String.valueOf(repositoryId))
                        .param("page", "1")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(1))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.records", hasSize(1)))
                .andExpect(jsonPath("$.data.records[0].action").value("UPDATE_REPOSITORY"))
                .andExpect(jsonPath("$.data.records[0].actorId").value(ownerId))
                .andExpect(jsonPath("$.data.records[0].beforeData.name").value("旧名称"))
                .andExpect(jsonPath("$.data.records[0].afterData.name").value("新名称"));

        mockMvc.perform(get("/api/admin/repositories/audits")
                        .session(admin)
                        .param("repositoryId", String.valueOf(repositoryId))
                        .param("page", "2")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].action").value("CREATE_REPOSITORY"));
    }

    @Test
    @DisplayName("管理员可按动作、操作人、仓库和时间筛选审计")
    void adminFiltersAudits() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "旧名称", "AUD102", "PUBLIC");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");
        long adminId = userId("admin01");
        updateRepository(admin, repositoryId, "管理员改名", "PUBLIC");

        List<Long> auditIds = jdbcTemplate.queryForList(
                "SELECT id FROM audit_logs WHERE repository_id = ? ORDER BY id",
                Long.class,
                repositoryId
        );
        setAuditTime(auditIds.get(0), LocalDateTime.of(2026, 12, 22, 10, 0));
        setAuditTime(auditIds.get(1), LocalDateTime.of(2026, 12, 22, 11, 0));

        mockMvc.perform(get("/api/admin/repositories/audits")
                        .session(admin)
                        .param("repositoryId", String.valueOf(repositoryId))
                        .param("action", "UPDATE_REPOSITORY")
                        .param("operatorId", String.valueOf(adminId))
                        .param("startTime", "2026-12-22T10:30:00")
                        .param("endTime", "2026-12-22T11:30:00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records", hasSize(1)))
                .andExpect(jsonPath("$.data.records[0].actorId").value(adminId))
                .andExpect(jsonPath("$.data.records[0].action").value("UPDATE_REPOSITORY"));
    }

    @Test
    @DisplayName("管理员列表排除私密仓库且公开转私密后立即不可见")
    void adminCannotSeePrivateRepositoryAudits() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long privateRepositoryId = createRepository(owner, "私密仓库", "AUD103", "PRIVATE");
        long publicRepositoryId = createRepository(owner, "公开仓库", "AUD104", "PUBLIC");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(get("/api/admin/repositories/audits").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].repositoryId")
                        .value(publicRepositoryId));
        mockMvc.perform(get("/api/admin/repositories/audits")
                        .session(admin)
                        .param("repositoryId", String.valueOf(privateRepositoryId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.records", hasSize(0)));

        updateRepository(owner, publicRepositoryId, "公开仓库", "PRIVATE");

        mockMvc.perform(get("/api/admin/repositories/audits").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.records", hasSize(0)));
    }

    @Test
    @DisplayName("管理员列表排除已软删除仓库")
    void adminCannotSeeDeletedRepositoryAudits() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "待删除仓库", "AUD105", "PUBLIC");
        mockMvc.perform(delete("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk());
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(get("/api/admin/repositories/audits").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.records", hasSize(0)));
    }

    @Test
    @DisplayName("管理员审计列表拒绝匿名和学生访问")
    void adminAuditListRequiresAdmin() throws Exception {
        registerAndLogin("student01");
        MockHttpSession student = login("student01");

        mockMvc.perform(get("/api/admin/repositories/audits"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/repositories/audits").session(student))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("所有者可查询本人公开和私密仓库审计")
    void ownerListsOwnRepositoryAudits() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long publicId = createRepository(owner, "公开仓库", "AUD106", "PUBLIC");
        long privateId = createRepository(owner, "私密仓库", "AUD107", "PRIVATE");

        mockMvc.perform(get("/api/repositories/{id}/audits", publicId).session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].action").value("CREATE_REPOSITORY"));
        mockMvc.perform(get("/api/repositories/{id}/audits", privateId).session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].repositoryId").value(privateId));
    }

    @Test
    @DisplayName("所有者审计接口拒绝其他学生和管理员")
    void ownerAuditListIsOwnerOnly() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long publicId = createRepository(owner, "公开仓库", "AUD108", "PUBLIC");
        long privateId = createRepository(owner, "私密仓库", "AUD109", "PRIVATE");
        MockHttpSession student = registerAndLogin("student01");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        for (MockHttpSession outsider : new MockHttpSession[]{student, admin}) {
            mockMvc.perform(get("/api/repositories/{id}/audits", publicId)
                            .session(outsider))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/repositories/{id}/audits", privateId)
                            .session(outsider))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
        }
    }

    @Test
    @DisplayName("所有者审计接口拒绝匿名和已删除仓库")
    void ownerAuditListRejectsAnonymousAndDeletedRepository() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "待删除仓库", "AUD110", "PUBLIC");

        mockMvc.perform(get("/api/repositories/{id}/audits", repositoryId))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(delete("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/repositories/{id}/audits", repositoryId).session(owner))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
    }

    @Test
    @DisplayName("仓库审计列表包含该仓库的内容审计")
    void repositoryAuditListIncludesContentAudits() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        MockHttpSession contributor = registerAndLogin("student01");
        long repositoryId = createRepository(owner, "公开仓库", "AUD111", "PUBLIC");

        mockMvc.perform(post("/api/repositories/{id}/contents", repositoryId)
                        .session(contributor)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "contentType": "NOTE",
                                  "title": "课程笔记",
                                  "bodyText": "第一条笔记"
                                }
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/repositories/{id}/audits", repositoryId).session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.records[0].action").value("CREATE_CONTENT"))
                .andExpect(jsonPath("$.data.records[0].targetType").value("CONTENT"));
    }

    @Test
    @DisplayName("审计查询拒绝非法筛选和分页参数")
    void auditQueriesRejectInvalidParameters() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开仓库", "AUD112", "PUBLIC");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        for (String query : List.of(
                "page=0",
                "size=101",
                "action=UNKNOWN",
                "operatorId=0",
                "startTime=2026-12-22T12:00:00&endTime=2026-12-22T11:00:00",
                "page=abc",
                "startTime=not-a-time"
        )) {
            mockMvc.perform(get("/api/admin/repositories/audits?" + query).session(admin))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }

        mockMvc.perform(get("/api/repositories/{id}/audits", repositoryId)
                        .session(owner)
                        .param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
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

    private void updateRepository(
            MockHttpSession session,
            long repositoryId,
            String name,
            String visibility
    ) throws Exception {
        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s",
                                  "description": "",
                                  "visibility": "%s"
                                }
                                """.formatted(name, visibility)))
                .andExpect(status().isOk());
    }

    private void setAuditTime(long auditId, LocalDateTime createdAt) {
        jdbcTemplate.update(
                "UPDATE audit_logs SET created_at = ? WHERE id = ?",
                Timestamp.valueOf(createdAt),
                auditId
        );
    }

    private long userId(String username) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE username = ?",
                Long.class,
                username
        );
    }
}
