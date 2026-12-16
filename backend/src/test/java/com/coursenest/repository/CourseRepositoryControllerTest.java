package com.coursenest.repository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CourseRepositoryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void clearDatabase() {
        clearRepositoriesAndUsers();
    }

    @AfterEach
    void cleanUp() {
        clearRepositoriesAndUsers();
    }

    @Test
    void studentCreatesRepositoryAndBecomesOwner() throws Exception {
        MockHttpSession student = registerAndLogin("student01", "STUDENT");

        mockMvc.perform(post("/api/repositories")
                        .session(student)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createRepositoryJson("公开仓库", "CS101", "课程简介", "PUBLIC")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ownerUsername").value("student01"))
                .andExpect(jsonPath("$.data.courseCode").value("CS101"))
                .andExpect(jsonPath("$.data.visibility").value("PUBLIC"));

        Long ownerId = jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE username = 'student01'",
                Long.class
        );
        Long storedOwnerId = jdbcTemplate.queryForObject(
                "SELECT owner_id FROM course_repositories WHERE course_code = 'CS101'",
                Long.class
        );
        org.assertj.core.api.Assertions.assertThat(storedOwnerId).isEqualTo(ownerId);
    }

    @Test
    void duplicateCourseCodeIsUnavailableRegardlessOfCaseAndWhitespace() throws Exception {
        MockHttpSession student = registerAndLogin("student01", "STUDENT");

        createRepository(student, "课程一", "CS101", "PUBLIC");

        mockMvc.perform(post("/api/repositories")
                        .session(student)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createRepositoryJson("课程二", " cs101 ", "", "PRIVATE")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COURSE_CODE_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value("课程编号不可用"));
    }

    @Test
    void privateRepositoryIsHiddenFromOtherUsersAndAdmins() throws Exception {
        MockHttpSession owner = registerAndLogin("student01", "STUDENT");
        long privateId = createRepository(owner, "私密课程", "PRIVATE101", "PRIVATE");

        MockHttpSession student = registerAndLogin("student02", "STUDENT");
        mockMvc.perform(get("/api/repositories").session(student))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));
        mockMvc.perform(get("/api/repositories/{id}", privateId).session(student))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));

        insertUser("admin01", "ADMIN");
        MockHttpSession admin = login("admin01", "Password123");
        mockMvc.perform(get("/api/repositories/{id}", privateId).session(admin))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
    }

    @Test
    void publicRepositoryIsReadableByOtherStudentsAndAdmins() throws Exception {
        MockHttpSession owner = registerAndLogin("student01", "STUDENT");
        long publicId = createRepository(owner, "公开课程", "PUBLIC101", "PUBLIC");

        MockHttpSession student = registerAndLogin("student02", "STUDENT");
        mockMvc.perform(get("/api/repositories/{id}", publicId).session(student))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(publicId));

        insertUser("admin01", "ADMIN");
        MockHttpSession admin = login("admin01", "Password123");
        mockMvc.perform(get("/api/repositories/{id}", publicId).session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(publicId));
    }

    @Test
    void listContainsAccessibleRepositoriesAndSupportsSearch() throws Exception {
        MockHttpSession owner = registerAndLogin("student01", "STUDENT");
        createRepository(owner, "高等数学", "MATH101", "PUBLIC");
        createRepository(owner, "私有资料", "PRIVATE201", "PRIVATE");

        MockHttpSession other = registerAndLogin("student02", "STUDENT");
        mockMvc.perform(get("/api/repositories").session(other))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].courseCode").value("MATH101"));

        mockMvc.perform(get("/api/repositories")
                        .param("keyword", "MATH")
                        .session(other))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].name").value("高等数学"));
    }

    @Test
    void adminCannotCreateRepositoryAndAnonymousCannotList() throws Exception {
        mockMvc.perform(get("/api/repositories"))
                .andExpect(status().isUnauthorized());

        insertUser("admin01", "ADMIN");
        MockHttpSession admin = login("admin01", "Password123");
        mockMvc.perform(post("/api/repositories")
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createRepositoryJson("管理员仓库", "ADMIN101", "", "PUBLIC")))
                .andExpect(status().isForbidden());
    }

    @Test
    void deletedRepositoryIsExcludedAndItsCourseCodeCanBeReused() throws Exception {
        MockHttpSession owner = registerAndLogin("student01", "STUDENT");
        long repositoryId = createRepository(owner, "旧仓库", "CS101", "PUBLIC");
        Long ownerId = jdbcTemplate.queryForObject(
                "SELECT owner_id FROM course_repositories WHERE id = ?",
                Long.class,
                repositoryId
        );

        jdbcTemplate.update(
                """
                UPDATE course_repositories
                SET deleted_at = CURRENT_TIMESTAMP, deleted_by = ?
                WHERE id = ?
                """,
                ownerId,
                repositoryId
        );

        mockMvc.perform(get("/api/repositories").session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));
        mockMvc.perform(get("/api/repositories/{id}", repositoryId).session(owner))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));

        mockMvc.perform(post("/api/repositories")
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createRepositoryJson("新仓库", "cs101", "", "PRIVATE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseCode").value("cs101"));
    }

    private MockHttpSession registerAndLogin(String username, String role) throws Exception {
        if ("STUDENT".equals(role)) {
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
        }
        return login(username, "Password123");
    }

    private MockHttpSession login(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "%s",
                                  "password": "%s"
                                }
                                """.formatted(username, password)))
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
                        .content(createRepositoryJson(name, courseCode, "", visibility)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        return body.path("data").path("id").asLong();
    }

    private void insertUser(String username, String role) {
        jdbcTemplate.update(
                "INSERT INTO users(username, password_hash, global_role, status) VALUES (?, ?, ?, ?)",
                username,
                passwordEncoder.encode("Password123"),
                role,
                "ACTIVE"
        );
    }

    private String createRepositoryJson(
            String name,
            String courseCode,
            String description,
            String visibility
    ) {
        return """
                {
                  "name": "%s",
                  "courseCode": "%s",
                  "description": "%s",
                  "visibility": "%s"
                }
                """.formatted(name, courseCode, description, visibility);
    }

    private void clearRepositoriesAndUsers() {
        jdbcTemplate.update("DELETE FROM audit_logs");
        jdbcTemplate.update("DELETE FROM course_repositories");
        jdbcTemplate.update("DELETE FROM users");
    }
}
