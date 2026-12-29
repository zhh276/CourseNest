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

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminRepositoryControllerTest {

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
    @DisplayName("管理员分页查询仅公开仓库并返回所有者、内容数和更新时间")
    void adminListsOnlyPublicRepositoriesWithContentCount() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        MockHttpSession contributor = registerAndLogin("student01");
        long firstId = createRepository(owner, "高等数学", "ADM101", "PUBLIC");
        long secondId = createRepository(owner, "线性代数", "ADM102", "PUBLIC");
        createRepository(owner, "私密课程", "ADM103", "PRIVATE");
        createContent(contributor, firstId, "NOTE", "笔记一");
        createContent(contributor, firstId, "QUESTION", "问题一");
        setRepositoryUpdatedAt(firstId, LocalDateTime.of(2026, 12, 22, 10, 0));
        setRepositoryUpdatedAt(secondId, LocalDateTime.of(2026, 12, 22, 11, 0));
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(get("/api/admin/repositories")
                        .session(admin)
                        .param("page", "1")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.records", hasSize(1)))
                .andExpect(jsonPath("$.data.records[0].id").value(secondId))
                .andExpect(jsonPath("$.data.records[0].courseCode").value("ADM102"))
                .andExpect(jsonPath("$.data.records[0].ownerUsername").value("owner01"))
                .andExpect(jsonPath("$.data.records[0].visibility").value("PUBLIC"))
                .andExpect(jsonPath("$.data.records[0].contentCount").value(0))
                .andExpect(jsonPath("$.data.records[0].updatedAt")
                        .value("2026-12-22T11:00:00"));

        mockMvc.perform(get("/api/admin/repositories")
                        .session(admin)
                        .param("keyword", "ADM101"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].name").value("高等数学"))
                .andExpect(jsonPath("$.data.records[0].contentCount").value(2));
    }

    @Test
    @DisplayName("管理员列表支持按名称和所有者搜索并立即排除转私密仓库")
    void adminListSearchesAndExcludesRepositoryAfterPublicToPrivate() throws Exception {
        MockHttpSession ownerA = registerAndLogin("ownerA");
        MockHttpSession ownerB = registerAndLogin("ownerB");
        long repositoryId = createRepository(ownerA, "离散数学", "ADM104", "PUBLIC");
        createRepository(ownerB, "大学物理", "ADM105", "PUBLIC");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(get("/api/admin/repositories")
                        .session(admin)
                        .param("keyword", "ownerA"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].id").value(repositoryId));
        mockMvc.perform(get("/api/admin/repositories")
                        .session(admin)
                        .param("keyword", "大学物理"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].courseCode").value("ADM105"));

        updateOwnerRepository(ownerA, repositoryId, "离散数学", "PRIVATE");

        mockMvc.perform(get("/api/admin/repositories").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].courseCode").value("ADM105"));
    }

    @Test
    @DisplayName("管理员可查看公开仓库治理详情且私密或删除仓库返回404")
    void adminDetailOnlyReturnsActivePublicRepository() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long publicId = createRepository(owner, "公开课程", "ADM106", "PUBLIC");
        long privateId = createRepository(owner, "私密课程", "ADM107", "PRIVATE");
        createContent(owner, publicId, "NOTE", "公开笔记");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(get("/api/admin/repositories/{id}", publicId).session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(publicId))
                .andExpect(jsonPath("$.data.ownerUsername").value("owner01"))
                .andExpect(jsonPath("$.data.contentCount").value(1));
        mockMvc.perform(get("/api/admin/repositories/{id}", privateId).session(admin))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));

        mockMvc.perform(delete("/api/admin/repositories/{id}", publicId)
                        .session(admin)
                        .with(csrf()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/admin/repositories/{id}", publicId).session(admin))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
    }

    @Test
    @DisplayName("管理员治理接口拒绝匿名和学生访问")
    void adminGovernanceEndpointsRequireAdmin() throws Exception {
        MockHttpSession student = registerAndLogin("student01");

        mockMvc.perform(get("/api/admin/repositories"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/repositories").session(student))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/repositories/{id}", 1L).session(student))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/admin/repositories/{id}/name", 1L)
                        .session(student)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "越权改名"
                                }
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/admin/repositories/{id}/course-code", 1L)
                        .session(student)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "courseCode": "HACK101"
                                }
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/admin/repositories/{id}", 1L)
                        .session(student)
                        .with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/repositories/batch")
                        .session(student)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "repositories": [
                                    {
                                      "courseCode": "HACK101",
                                      "name": "越权批量创建",
                                      "description": ""
                                    }
                                  ]
                                }
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/admin/contents/{id}", 1L)
                        .session(student)
                        .with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("管理员可修改公开仓库名称并写入管理员审计")
    void adminUpdatesPublicRepositoryNameAndWritesAudit() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "旧名称", "ADM108", "PUBLIC");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");
        long adminId = userId("admin01");

        mockMvc.perform(patch("/api/admin/repositories/{id}/name", repositoryId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "管理员修改名称"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("管理员修改名称"))
                .andExpect(jsonPath("$.data.visibility").value("PUBLIC"));

        assertThat(lastAuditRepositoryAction(repositoryId))
                .isEqualTo("UPDATE_REPOSITORY");
        assertThat(lastAuditActor(repositoryId)).isEqualTo(adminId);

        mockMvc.perform(patch("/api/admin/repositories/{id}/name", repositoryId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "管理员修改名称"
                                }
                                """))
                .andExpect(status().isOk());
        assertThat(repositoryAuditCount(repositoryId, "UPDATE_REPOSITORY"))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("管理员可集中修改公开仓库编号且私密仓库返回404")
    void adminUpdatesPublicRepositoryCourseCode() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long publicId = createRepository(owner, "公开课程", "ADM109", "PUBLIC");
        long privateId = createRepository(owner, "私密课程", "ADM110", "PRIVATE");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(patch("/api/admin/repositories/{id}/course-code", publicId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "courseCode": "ADM909"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseCode").value("ADM909"));
        assertThat(lastAuditRepositoryAction(publicId))
                .isEqualTo("CHANGE_COURSE_CODE");

        mockMvc.perform(patch("/api/admin/repositories/{id}/course-code", privateId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "courseCode": "ADM910"
                                }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
    }

    @Test
    @DisplayName("管理员可集中查看公开内容并通过治理接口软删除")
    void adminListsAndDeletesPublicContent() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        MockHttpSession contributor = registerAndLogin("student01");
        long publicId = createRepository(owner, "公开课程", "ADM111", "PUBLIC");
        long privateId = createRepository(owner, "私密课程", "ADM112", "PRIVATE");
        long noteId = createContent(contributor, publicId, "NOTE", "待治理笔记");
        createContent(contributor, publicId, "QUESTION", "保留问题");
        long privateContentId = createContent(owner, privateId, "NOTE", "私密笔记");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");
        long adminId = userId("admin01");

        mockMvc.perform(get("/api/admin/repositories/{id}/contents", publicId)
                        .session(admin)
                        .param("contentType", "NOTE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].id").value(noteId));
        mockMvc.perform(get("/api/admin/repositories/{id}/contents", privateId)
                        .session(admin))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/admin/contents/{id}", noteId)
                        .session(admin)
                        .with(csrf()))
                .andExpect(status().isOk());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT deleted_by FROM repository_contents WHERE id = ?",
                Long.class,
                noteId
        )).isEqualTo(adminId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT target_name FROM audit_logs WHERE target_type = 'CONTENT' "
                        + "AND target_id = ? AND action = 'DELETE_CONTENT'",
                String.class,
                noteId
        )).isEqualTo("待治理笔记");

        mockMvc.perform(delete("/api/admin/contents/{id}", privateContentId)
                        .session(admin)
                        .with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONTENT_NOT_FOUND"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT deleted_at IS NULL FROM repository_contents WHERE id = ?",
                Boolean.class,
                privateContentId
        )).isTrue();
    }

    @Test
    @DisplayName("管理员删除公开仓库后列表立即排除且编号释放")
    void adminDeletesPublicRepository() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "待删除课程", "ADM113", "PUBLIC");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(delete("/api/admin/repositories/{id}", repositoryId)
                        .session(admin)
                        .with(csrf()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/admin/repositories").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));

        mockMvc.perform(post("/api/repositories")
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "复用编号课程",
                                  "courseCode": "ADM113",
                                  "description": "",
                                  "visibility": "PUBLIC"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseCode").value("ADM113"));
    }

    @Test
    @DisplayName("管理员可批量创建公开仓库并逐条写入审计")
    void adminBatchCreatesPublicRepositories() throws Exception {
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");
        long adminId = userId("admin01");

        mockMvc.perform(post("/api/admin/repositories/batch")
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "repositories": [
                                    {
                                      "courseCode": "BATCH101",
                                      "name": "批量课程一",
                                      "description": "课程简介一"
                                    },
                                    {
                                      "courseCode": "BATCH102",
                                      "name": "批量课程二",
                                      "description": ""
                                    }
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].courseCode").value("BATCH101"))
                .andExpect(jsonPath("$.data[0].ownerUsername").value("admin01"))
                .andExpect(jsonPath("$.data[0].visibility").value("PUBLIC"))
                .andExpect(jsonPath("$.data[1].courseCode").value("BATCH102"))
                .andExpect(jsonPath("$.data[1].visibility").value("PUBLIC"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM course_repositories "
                        + "WHERE course_code IN ('BATCH101', 'BATCH102') AND owner_id = ?",
                Long.class,
                adminId
        )).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_logs "
                        + "WHERE action = 'CREATE_REPOSITORY' AND actor_id = ?",
                Long.class,
                adminId
        )).isEqualTo(2);
    }

    @Test
    @DisplayName("管理员批量创建遇到编号冲突时整批回滚")
    void adminBatchCreateRollsBackWhenAnyCourseCodeConflicts() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        createRepository(owner, "已存在课程", "BATCH201", "PUBLIC");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");
        long adminId = userId("admin01");

        mockMvc.perform(post("/api/admin/repositories/batch")
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "repositories": [
                                    {
                                      "courseCode": "BATCH202",
                                      "name": "应被回滚的课程",
                                      "description": ""
                                    },
                                    {
                                      "courseCode": " batch201 ",
                                      "name": "编号冲突课程",
                                      "description": ""
                                    }
                                  ]
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COURSE_CODE_UNAVAILABLE"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM course_repositories WHERE course_code = 'BATCH202'",
                Long.class
        )).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_logs WHERE actor_id = ?",
                Long.class,
                adminId
        )).isZero();
    }

    @Test
    @DisplayName("管理员公开课程接口拒绝非法分页、关键词和名称")
    void adminRepositoryRejectsInvalidParameters() throws Exception {
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "ADM114", "PUBLIC");

        for (String query : List.of(
                "page=0",
                "size=101",
                "page=abc",
                "keyword=" + "a".repeat(129)
        )) {
            mockMvc.perform(get("/api/admin/repositories?" + query).session(admin))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }

        mockMvc.perform(patch("/api/admin/repositories/{id}/name", repositoryId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": ""
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(patch("/api/admin/repositories/{id}/name", repositoryId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s"
                                }
                                """.formatted("长".repeat(129))))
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

    private long createContent(
            MockHttpSession session,
            long repositoryId,
            String contentType,
            String title
    ) throws Exception {
        MvcResult result = mockMvc.perform(
                        post("/api/repositories/{id}/contents", repositoryId)
                                .session(session)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "contentType": "%s",
                                          "title": "%s",
                                          "bodyText": "测试正文"
                                        }
                                        """.formatted(contentType, title)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        return body.path("data").path("id").asLong();
    }

    private void updateOwnerRepository(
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

    private void setRepositoryUpdatedAt(long repositoryId, LocalDateTime updatedAt) {
        jdbcTemplate.update(
                "UPDATE course_repositories SET updated_at = ? WHERE id = ?",
                Timestamp.valueOf(updatedAt),
                repositoryId
        );
    }

    private long userId(String username) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE username = ?",
                Long.class,
                username
        );
    }

    private String lastAuditRepositoryAction(long repositoryId) {
        return jdbcTemplate.queryForObject(
                "SELECT action FROM audit_logs WHERE repository_id = ? "
                        + "ORDER BY id DESC LIMIT 1",
                String.class,
                repositoryId
        );
    }

    private long lastAuditActor(long repositoryId) {
        return jdbcTemplate.queryForObject(
                "SELECT actor_id FROM audit_logs WHERE repository_id = ? "
                        + "ORDER BY id DESC LIMIT 1",
                Long.class,
                repositoryId
        );
    }

    private long repositoryAuditCount(long repositoryId, String action) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_logs WHERE repository_id = ? AND action = ?",
                Long.class,
                repositoryId,
                action
        );
    }
}
