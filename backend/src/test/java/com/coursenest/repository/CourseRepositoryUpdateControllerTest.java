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
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CourseRepositoryUpdateControllerTest {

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
    @DisplayName("所有者更新仓库信息")
    void ownerUpdatesRepositoryFields() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(
                owner,
                "原始仓库",
                "CS101",
                "原始简介",
                "PUBLIC"
        );

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("  高等数学  ", "  新简介  ", "PRIVATE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(repositoryId))
                .andExpect(jsonPath("$.data.name").value("高等数学"))
                .andExpect(jsonPath("$.data.description").value("新简介"))
                .andExpect(jsonPath("$.data.visibility").value("PRIVATE"))
                .andExpect(jsonPath("$.data.courseCode").value("CS101"))
                .andExpect(jsonPath("$.data.ownerUsername").value("owner01"));

        Map<String, Object> stored = jdbcTemplate.queryForMap(
                """
                SELECT owner_id, course_code, name, description, visibility
                FROM course_repositories
                WHERE id = ?
                """,
                repositoryId
        );
        assertThat(stored.get("course_code")).isEqualTo("CS101");
        assertThat(stored.get("name")).isEqualTo("高等数学");
        assertThat(stored.get("description")).isEqualTo("新简介");
        assertThat(stored.get("visibility")).isEqualTo("PRIVATE");
    }

    @Test
    @DisplayName("所有者可以清空仓库简介")
    void ownerCanClearDescription() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(
                owner,
                "原始仓库",
                "CS102",
                "旧简介",
                "PUBLIC"
        );

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("仓库名称", "   ", "PUBLIC")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.description").doesNotExist());

        String description = jdbcTemplate.queryForObject(
                "SELECT description FROM course_repositories WHERE id = ?",
                String.class,
                repositoryId
        );
        assertThat(description).isNull();
    }

    @Test
    @DisplayName("公开仓库转私密后立即隔离")
    void publicRepositoryBecomesPrivateImmediately() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(
                owner,
                "公开仓库",
                "CS103",
                "",
                "PUBLIC"
        );
        MockHttpSession contributor = registerAndLogin("student01");

        mockMvc.perform(get("/api/repositories/{id}", repositoryId).session(contributor))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("私密仓库", "", "PRIVATE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.visibility").value("PRIVATE"));

        mockMvc.perform(get("/api/repositories").session(contributor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));
        mockMvc.perform(get("/api/repositories/{id}", repositoryId).session(contributor))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
        mockMvc.perform(get("/api/repositories/{id}", repositoryId).session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.visibility").value("PRIVATE"));
    }

    @Test
    @DisplayName("私密仓库转公开后允许他人读取")
    void privateRepositoryBecomesPublic() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(
                owner,
                "私密仓库",
                "CS104",
                "",
                "PRIVATE"
        );
        MockHttpSession student = registerAndLogin("student01");

        mockMvc.perform(get("/api/repositories/{id}", repositoryId).session(student))
                .andExpect(status().isNotFound());

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("公开仓库", "", "PUBLIC")))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/repositories/{id}", repositoryId).session(student))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.visibility").value("PUBLIC"));
        mockMvc.perform(get("/api/repositories").session(student))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].id").value(repositoryId));
    }

    @Test
    @DisplayName("普通用户不能修改公开仓库")
    void ordinaryUserCannotUpdatePublicRepository() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(
                owner,
                "公开仓库",
                "CS105",
                "",
                "PUBLIC"
        );
        MockHttpSession student = registerAndLogin("student01");

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(student)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("越权修改", "", "PUBLIC")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("管理员可以修改公开仓库名称但不能修改简介或可见性")
    void adminCanRenamePublicRepositoryOnly() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(
                owner,
                "公开仓库",
                "CS105A",
                "原简介",
                "PUBLIC"
        );
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("管理员修改名称", "原简介", "PUBLIC")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("管理员修改名称"))
                .andExpect(jsonPath("$.data.description").value("原简介"))
                .andExpect(jsonPath("$.data.visibility").value("PUBLIC"))
                .andExpect(jsonPath("$.data.ownerUsername").value("owner01"));

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("再次修改", "修改简介", "PUBLIC")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("再次修改", "原简介", "PRIVATE")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        Map<String, Object> stored = jdbcTemplate.queryForMap(
                "SELECT name, description, visibility FROM course_repositories WHERE id = ?",
                repositoryId
        );
        assertThat(stored.get("name")).isEqualTo("管理员修改名称");
        assertThat(stored.get("description")).isEqualTo("原简介");
        assertThat(stored.get("visibility")).isEqualTo("PUBLIC");
    }

    @Test
    @DisplayName("管理员和他人不能修改私密仓库")
    void nonOwnerCannotUpdatePrivateRepository() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(
                owner,
                "私密仓库",
                "CS106",
                "",
                "PRIVATE"
        );
        MockHttpSession student = registerAndLogin("student01");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(student)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("越权修改", "", "PRIVATE")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("管理员修改", "", "PRIVATE")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
    }

    @Test
    @DisplayName("已删除或不存在仓库返回404")
    void deletedAndMissingRepositoryReturnNotFound() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(
                owner,
                "已删除仓库",
                "CS107",
                "",
                "PUBLIC"
        );
        jdbcTemplate.update(
                """
                UPDATE course_repositories
                SET deleted_at = CURRENT_TIMESTAMP, deleted_by = owner_id
                WHERE id = ?
                """,
                repositoryId
        );

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("修改已删除仓库", "", "PUBLIC")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));

        mockMvc.perform(put("/api/repositories/{id}", Long.MAX_VALUE)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("修改不存在仓库", "", "PUBLIC")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
    }

    @Test
    @DisplayName("匿名用户不能修改仓库")
    void anonymousCannotUpdateRepository() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(
                owner,
                "公开仓库",
                "CS108",
                "",
                "PUBLIC"
        );

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("匿名修改", "", "PUBLIC")))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidUpdateRequests")
    @DisplayName("非法请求参数返回400")
    void invalidRequestReturnsBadRequest(String scenario, String requestBody) throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(
                owner,
                "公开仓库",
                "CS109",
                "",
                "PUBLIC"
        );

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @DisplayName("更新接口不能修改课程编号")
    void updateCannotChangeCourseCode() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(
                owner,
                "公开仓库",
                "CS110",
                "",
                "PUBLIC"
        );

        String requestBody = """
                {
                  "name": "更新后的仓库",
                  "description": "更新后的简介",
                  "visibility": "PRIVATE",
                  "courseCode": "HACK999"
                }
                """;
        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseCode").value("CS110"));

        String storedCourseCode = jdbcTemplate.queryForObject(
                "SELECT course_code FROM course_repositories WHERE id = ?",
                String.class,
                repositoryId
        );
        assertThat(storedCourseCode).isEqualTo("CS110");
    }

    @Test
    @DisplayName("重复更新结果保持一致")
    void repeatedUpdateIsIdempotent() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(
                owner,
                "公开仓库",
                "CS111",
                "",
                "PUBLIC"
        );
        String requestBody = updateJson("高等数学", "课程简介", "PRIVATE");

        for (int attempt = 0; attempt < 2; attempt++) {
            mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                            .session(owner)
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(requestBody))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.name").value("高等数学"))
                    .andExpect(jsonPath("$.data.description").value("课程简介"))
                    .andExpect(jsonPath("$.data.visibility").value("PRIVATE"));
        }

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM course_repositories WHERE id = ?",
                Long.class,
                repositoryId
        )).isEqualTo(1L);
    }

    static Stream<Arguments> invalidUpdateRequests() {
        return Stream.of(
                Arguments.of("名称为空", updateJson("", "", "PUBLIC")),
                Arguments.of("名称过长", updateJson("a".repeat(129), "", "PUBLIC")),
                Arguments.of("简介过长", updateJson("仓库", "a".repeat(1001), "PUBLIC")),
                Arguments.of("可见性非法", updateJson("仓库", "", "INTERNAL")),
                Arguments.of("缺少名称", """
                        {
                          "description": "",
                          "visibility": "PUBLIC"
                        }
                        """)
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
            String description,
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
                                  "description": "%s",
                                  "visibility": "%s"
                                }
                                """.formatted(name, courseCode, description, visibility)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        return body.path("data").path("id").asLong();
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
}
