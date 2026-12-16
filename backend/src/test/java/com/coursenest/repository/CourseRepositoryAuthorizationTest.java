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
class CourseRepositoryAuthorizationTest {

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
    @DisplayName("匿名用户访问写接口返回401")
    void anonymousWriteRequestsReturnUnauthorized() throws Exception {
        mockMvc.perform(post("/api/repositories")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson("仓库", "ANON101", "PUBLIC")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/repositories/{id}", Long.MAX_VALUE)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("仓库", "", "PUBLIC")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/api/repositories/{id}/course-code", Long.MAX_VALUE)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("ANON102")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/repositories/{id}", Long.MAX_VALUE)
                        .with(csrf()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("缺少CSRF的写请求被拒绝")
    void authenticatedWriteWithoutCsrfIsRejected() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");

        mockMvc.perform(post("/api/repositories")
                        .session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson("仓库", "CSRF101", "PUBLIC")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("私密仓库与不存在仓库返回相同错误")
    void privateAndMissingRepositoriesHaveSameError() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long privateId = createRepository(owner, "私密仓库", "PRIVATE101", "PRIVATE");
        MockHttpSession student = registerAndLogin("student01");

        MvcResult privateResult = mockMvc.perform(get("/api/repositories/{id}", privateId)
                        .session(student))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"))
                .andReturn();
        MvcResult missingResult = mockMvc.perform(get("/api/repositories/{id}", Long.MAX_VALUE)
                        .session(student))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"))
                .andReturn();

        assertSameError(privateResult, missingResult);
    }

    @Test
    @DisplayName("普通学生只能读取公开仓库")
    void studentCanOnlyReadPublicRepository() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long publicId = createRepository(owner, "公开仓库", "PUBLIC201", "PUBLIC");
        long privateId = createRepository(owner, "私密仓库", "PRIVATE201", "PRIVATE");
        MockHttpSession student = registerAndLogin("student01");

        mockMvc.perform(get("/api/repositories/{id}", publicId).session(student))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/repositories/{id}", privateId).session(student))
                .andExpect(status().isNotFound());

        mockMvc.perform(put("/api/repositories/{id}", publicId)
                        .session(student)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("越权修改", "", "PUBLIC")))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/repositories/{id}/course-code", publicId)
                        .session(student)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("PUBLIC202")))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/repositories/{id}", publicId)
                        .session(student)
                        .with(csrf()))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/repositories/{id}", privateId)
                        .session(student)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("越权修改", "", "PRIVATE")))
                .andExpect(status().isNotFound());
        mockMvc.perform(patch("/api/repositories/{id}/course-code", privateId)
                        .session(student)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("PRIVATE202")))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/repositories/{id}", privateId)
                        .session(student)
                        .with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("管理员只能治理公开仓库")
    void adminCanOnlyGovernPublicRepository() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long publicToUpdateCode = createRepository(owner, "公开仓库一", "ADMIN101", "PUBLIC");
        long publicToDelete = createRepository(owner, "公开仓库二", "ADMIN102", "PUBLIC");
        long privateId = createRepository(owner, "私密仓库", "ADMIN103", "PRIVATE");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(get("/api/repositories/{id}", publicToUpdateCode).session(admin))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/repositories/{id}", publicToUpdateCode)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("管理员修改", "", "PRIVATE")))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/repositories/{id}/course-code", publicToUpdateCode)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("ADMIN104")))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/repositories/{id}", publicToDelete)
                        .session(admin)
                        .with(csrf()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/repositories/{id}", privateId).session(admin))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/api/repositories/{id}", privateId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("管理员修改", "", "PRIVATE")))
                .andExpect(status().isNotFound());
        mockMvc.perform(patch("/api/repositories/{id}/course-code", privateId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("ADMIN105")))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/repositories/{id}", privateId)
                        .session(admin)
                        .with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("公开转私密后原贡献者和管理员立即失去权限")
    void publicToPrivateImmediatelyRevokesPermissions() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开仓库", "SWITCH101", "PUBLIC");
        MockHttpSession student = registerAndLogin("student01");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(get("/api/repositories/{id}", repositoryId).session(student))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("私密仓库", "", "PRIVATE")))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/repositories").session(student))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));
        mockMvc.perform(get("/api/repositories/{id}", repositoryId).session(student))
                .andExpect(status().isNotFound());
        mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                        .session(student)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("SWITCH102")))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/repositories/{id}", repositoryId)
                        .session(student)
                        .with(csrf()))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/repositories/{id}", repositoryId).session(admin))
                .andExpect(status().isNotFound());
        mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("SWITCH103")))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/repositories/{id}", repositoryId)
                        .session(admin)
                        .with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("请求体不能修改受保护字段")
    void requestBodyCannotModifyProtectedFields() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "原名称", "PROTECT101", "PUBLIC");
        long ownerId = jdbcTemplate.queryForObject(
                "SELECT owner_id FROM course_repositories WHERE id = ?",
                Long.class,
                repositoryId
        );

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "id": 999999,
                                  "ownerId": 999999,
                                  "courseCode": "HACK101",
                                  "name": "新名称",
                                  "description": "新简介",
                                  "visibility": "PRIVATE"
                                }
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "id": 888888,
                                  "ownerId": 888888,
                                  "name": "篡改名称",
                                  "visibility": "PUBLIC",
                                  "courseCode": "PROTECT102"
                                }
                                """))
                .andExpect(status().isOk());

        Map<String, Object> stored = jdbcTemplate.queryForMap(
                """
                SELECT id, owner_id, course_code, name, description, visibility
                FROM course_repositories
                WHERE id = ?
                """,
                repositoryId
        );
        assertThat(((Number) stored.get("id")).longValue()).isEqualTo(repositoryId);
        assertThat(((Number) stored.get("owner_id")).longValue()).isEqualTo(ownerId);
        assertThat(stored.get("course_code")).isEqualTo("PROTECT102");
        assertThat(stored.get("name")).isEqualTo("新名称");
        assertThat(stored.get("description")).isEqualTo("新简介");
        assertThat(stored.get("visibility")).isEqualTo("PRIVATE");
    }

    private void assertSameError(MvcResult first, MvcResult second) throws Exception {
        JsonNode firstBody = objectMapper.readTree(first.getResponse().getContentAsString());
        JsonNode secondBody = objectMapper.readTree(second.getResponse().getContentAsString());
        assertThat(firstBody.path("code")).isEqualTo(secondBody.path("code"));
        assertThat(firstBody.path("message")).isEqualTo(secondBody.path("message"));
        assertThat(firstBody.path("data")).isEqualTo(secondBody.path("data"));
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
                        .content(createJson(name, courseCode, visibility)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        return body.path("data").path("id").asLong();
    }

    private static String createJson(String name, String courseCode, String visibility) {
        return """
                {
                  "name": "%s",
                  "courseCode": "%s",
                  "description": "",
                  "visibility": "%s"
                }
                """.formatted(name, courseCode, visibility);
    }

    private static String updateJson(String name, String description, String visibility) {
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
}
