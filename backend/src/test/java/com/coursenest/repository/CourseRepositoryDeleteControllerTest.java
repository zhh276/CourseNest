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

import java.util.Map;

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
class CourseRepositoryDeleteControllerTest {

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
    @DisplayName("所有者软删除公开仓库")
    void ownerSoftDeletesPublicRepository() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开仓库", "CS101", "PUBLIC");
        long ownerId = userId("owner01");

        mockMvc.perform(delete("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"));

        Map<String, Object> stored = repositoryRow(repositoryId);
        assertThat(stored.get("course_code")).isEqualTo("CS101");
        assertThat(stored.get("deleted_at")).isNotNull();
        assertThat(((Number) stored.get("deleted_by")).longValue()).isEqualTo(ownerId);
        assertThat(stored.get("active_course_code_key")).isNull();

        mockMvc.perform(get("/api/repositories").session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));
        mockMvc.perform(get("/api/repositories/{id}", repositoryId).session(owner))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
        mockMvc.perform(delete("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
    }

    @Test
    @DisplayName("所有者软删除私密仓库")
    void ownerSoftDeletesPrivateRepository() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "私密仓库", "CS201", "PRIVATE");
        long ownerId = userId("owner01");

        mockMvc.perform(delete("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk());

        Map<String, Object> stored = repositoryRow(repositoryId);
        assertThat(stored.get("deleted_at")).isNotNull();
        assertThat(((Number) stored.get("deleted_by")).longValue()).isEqualTo(ownerId);
        assertThat(stored.get("active_course_code_key")).isNull();
    }

    @Test
    @DisplayName("管理员软删除公开仓库")
    void adminSoftDeletesPublicRepository() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开仓库", "CS301", "PUBLIC");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");
        long adminId = userId("admin01");

        mockMvc.perform(delete("/api/repositories/{id}", repositoryId)
                        .session(admin)
                        .with(csrf()))
                .andExpect(status().isOk());

        Map<String, Object> stored = repositoryRow(repositoryId);
        assertThat(stored.get("deleted_at")).isNotNull();
        assertThat(((Number) stored.get("deleted_by")).longValue()).isEqualTo(adminId);
        assertThat(stored.get("course_code")).isEqualTo("CS301");
    }

    @Test
    @DisplayName("普通学生不能删除公开仓库")
    void studentCannotDeletePublicRepository() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开仓库", "CS401", "PUBLIC");
        MockHttpSession student = registerAndLogin("student01");

        mockMvc.perform(delete("/api/repositories/{id}", repositoryId)
                        .session(student)
                        .with(csrf()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        assertThat(repositoryRow(repositoryId).get("deleted_at")).isNull();
    }

    @Test
    @DisplayName("管理员不能删除私密仓库")
    void adminCannotDeletePrivateRepository() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "私密仓库", "CS501", "PRIVATE");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(delete("/api/repositories/{id}", repositoryId)
                        .session(admin)
                        .with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));

        assertThat(repositoryRow(repositoryId).get("deleted_at")).isNull();
    }

    @Test
    @DisplayName("他人不能删除私密仓库")
    void otherStudentCannotDeletePrivateRepository() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "私密仓库", "CS601", "PRIVATE");
        MockHttpSession student = registerAndLogin("student01");

        mockMvc.perform(delete("/api/repositories/{id}", repositoryId)
                        .session(student)
                        .with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));

        assertThat(repositoryRow(repositoryId).get("deleted_at")).isNull();
    }

    @Test
    @DisplayName("匿名用户不能删除仓库")
    void anonymousCannotDeleteRepository() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开仓库", "CS701", "PUBLIC");

        mockMvc.perform(delete("/api/repositories/{id}", repositoryId)
                        .with(csrf()))
                .andExpect(status().isUnauthorized());

        assertThat(repositoryRow(repositoryId).get("deleted_at")).isNull();
    }

    @Test
    @DisplayName("删除后仓库编号可以重新使用")
    void deletedRepositoryCourseCodeCanBeReused() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "旧仓库", "CS801", "PUBLIC");

        mockMvc.perform(delete("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/repositories")
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "新仓库",
                                  "courseCode": "cs801",
                                  "description": "",
                                  "visibility": "PRIVATE"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseCode").value("cs801"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM course_repositories WHERE active_course_code_key = 'CS801'",
                Long.class
        )).isEqualTo(1L);
    }

    @Test
    @DisplayName("删除后旧入口全部拒绝访问")
    void allRepositoryEntryPointsRejectDeletedRepository() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "待删除仓库", "CS901", "PUBLIC");

        mockMvc.perform(delete("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/repositories").session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));
        mockMvc.perform(get("/api/repositories/{id}", repositoryId).session(owner))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "更新仓库",
                                  "description": "",
                                  "visibility": "PUBLIC"
                                }
                                """))
                .andExpect(status().isNotFound());
        mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "courseCode": "CS902"
                                }
                                """))
                .andExpect(status().isNotFound());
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

    private Map<String, Object> repositoryRow(long repositoryId) {
        return jdbcTemplate.queryForMap(
                """
                SELECT course_code, deleted_at, deleted_by, active_course_code_key
                FROM course_repositories
                WHERE id = ?
                """,
                repositoryId
        );
    }
}
