package com.coursenest.repository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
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
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CourseRepositoryCourseCodeControllerTest {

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
    @DisplayName("所有者修改公开仓库编号")
    void ownerUpdatesPublicRepositoryCourseCode() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开仓库", "CS101", "PUBLIC");

        mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson(" CS-102 ")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(repositoryId))
                .andExpect(jsonPath("$.data.courseCode").value("CS-102"))
                .andExpect(jsonPath("$.data.name").value("公开仓库"))
                .andExpect(jsonPath("$.data.visibility").value("PUBLIC"))
                .andExpect(jsonPath("$.data.ownerUsername").value("owner01"));

        assertThat(courseCodeOf(repositoryId)).isEqualTo("CS-102");
    }

    @Test
    @DisplayName("所有者修改私密仓库编号")
    void ownerUpdatesPrivateRepositoryCourseCode() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "私密仓库", "CS201", "PRIVATE");

        mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("CS202")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseCode").value("CS202"))
                .andExpect(jsonPath("$.data.visibility").value("PRIVATE"));

        assertThat(courseCodeOf(repositoryId)).isEqualTo("CS202");
    }

    @Test
    @DisplayName("管理员修改公开仓库编号")
    void adminUpdatesPublicRepositoryCourseCode() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开仓库", "CS301", "PUBLIC");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("CS302")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseCode").value("CS302"))
                .andExpect(jsonPath("$.data.ownerUsername").value("owner01"));

        assertThat(courseCodeOf(repositoryId)).isEqualTo("CS302");
    }

    @Test
    @DisplayName("普通学生不能修改公开仓库编号")
    void studentCannotUpdatePublicRepositoryCourseCode() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开仓库", "CS401", "PUBLIC");
        MockHttpSession student = registerAndLogin("student01");

        mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                        .session(student)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("CS402")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("管理员不能修改私密仓库编号")
    void adminCannotUpdatePrivateRepositoryCourseCode() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "私密仓库", "CS501", "PRIVATE");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("CS502")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
    }

    @Test
    @DisplayName("他人不能修改私密仓库编号")
    void otherStudentCannotUpdatePrivateRepositoryCourseCode() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "私密仓库", "CS601", "PRIVATE");
        MockHttpSession student = registerAndLogin("student01");

        mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                        .session(student)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("CS602")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
    }

    @Test
    @DisplayName("已删除或不存在仓库返回404")
    void deletedAndMissingRepositoryReturnNotFound() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "已删除仓库", "CS701", "PUBLIC");
        markDeleted(repositoryId);

        mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("CS702")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));

        mockMvc.perform(patch("/api/repositories/{id}/course-code", Long.MAX_VALUE)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("CS703")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
    }

    @Test
    @DisplayName("匿名用户不能修改课程编号")
    void anonymousCannotUpdateCourseCode() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开仓库", "CS801", "PUBLIC");

        mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("CS802")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("编号重复返回409")
    void duplicateActiveCourseCodeReturnsConflict() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        createRepository(owner, "仓库一", "CS901", "PUBLIC");
        long secondId = createRepository(owner, "仓库二", "CS902", "PRIVATE");

        mockMvc.perform(patch("/api/repositories/{id}/course-code", secondId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson(" cs901 ")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COURSE_CODE_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value("课程编号不可用"));

        assertThat(courseCodeOf(secondId)).isEqualTo("CS902");
    }

    @Test
    @DisplayName("可以保持自己的课程编号")
    void repositoryCanKeepItsOwnCourseCode() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开仓库", "CS1001", "PUBLIC");

        mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson(" cs1001 ")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseCode").value("cs1001"));

        assertThat(courseCodeOf(repositoryId)).isEqualTo("cs1001");
    }

    @Test
    @DisplayName("已删除仓库的编号可以重新使用")
    void deletedRepositoryCourseCodeCanBeReused() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long deletedId = createRepository(owner, "旧仓库", "CS1101", "PUBLIC");
        long activeId = createRepository(owner, "新仓库", "CS1102", "PRIVATE");
        markDeleted(deletedId);

        mockMvc.perform(patch("/api/repositories/{id}/course-code", activeId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(courseCodeJson("CS1101")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseCode").value("CS1101"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM course_repositories WHERE active_course_code_key = 'CS1101'",
                Long.class
        )).isEqualTo(1L);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidCourseCodeRequests")
    @DisplayName("非法课程编号返回400")
    void invalidCourseCodeReturnsBadRequest(String scenario, String requestBody) throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开仓库", "CS1201", "PUBLIC");

        mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @DisplayName("重复修改结果保持一致")
    void repeatedCourseCodeUpdateIsIdempotent() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开仓库", "CS1301", "PUBLIC");

        for (int attempt = 0; attempt < 2; attempt++) {
            mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                            .session(owner)
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(courseCodeJson("CS1302")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.courseCode").value("CS1302"));
        }

        assertThat(courseCodeOf(repositoryId)).isEqualTo("CS1302");
    }

    @Test
    @DisplayName("只能修改课程编号")
    void updateOnlyChangesCourseCode() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "原名称", "CS1401", "PUBLIC");
        Long ownerId = jdbcTemplate.queryForObject(
                "SELECT owner_id FROM course_repositories WHERE id = ?",
                Long.class,
                repositoryId
        );
        jdbcTemplate.update(
                "UPDATE course_repositories SET description = ? WHERE id = ?",
                "原简介",
                repositoryId
        );

        String requestBody = """
                {
                  "courseCode": "CS1402",
                  "id": 999999,
                  "ownerId": 999999,
                  "name": "篡改名称",
                  "description": "篡改简介",
                  "visibility": "PRIVATE"
                }
                """;
        mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(repositoryId))
                .andExpect(jsonPath("$.data.courseCode").value("CS1402"));

        Map<String, Object> stored = jdbcTemplate.queryForMap(
                """
                SELECT owner_id, name, description, visibility, course_code
                FROM course_repositories
                WHERE id = ?
                """,
                repositoryId
        );
        assertThat(stored.get("owner_id")).isEqualTo(ownerId);
        assertThat(stored.get("name")).isEqualTo("原名称");
        assertThat(stored.get("description")).isEqualTo("原简介");
        assertThat(stored.get("visibility")).isEqualTo("PUBLIC");
        assertThat(stored.get("course_code")).isEqualTo("CS1402");
    }

    static Stream<Arguments> invalidCourseCodeRequests() {
        return Stream.of(
                Arguments.of("课程编号为空", courseCodeJson("")),
                Arguments.of("课程编号全为空格", courseCodeJson("   ")),
                Arguments.of("课程编号过长", courseCodeJson("a".repeat(65))),
                Arguments.of("缺少课程编号", "{}")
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

    private void markDeleted(long repositoryId) {
        jdbcTemplate.update(
                """
                UPDATE course_repositories
                SET deleted_at = CURRENT_TIMESTAMP, deleted_by = owner_id
                WHERE id = ?
                """,
                repositoryId
        );
    }

    private String courseCodeOf(long repositoryId) {
        return jdbcTemplate.queryForObject(
                "SELECT course_code FROM course_repositories WHERE id = ?",
                String.class,
                repositoryId
        );
    }

    private static String courseCodeJson(String courseCode) {
        return """
                {
                  "courseCode": "%s"
                }
                """.formatted(courseCode);
    }
}
