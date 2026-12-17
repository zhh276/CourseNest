package com.coursenest.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 内容贡献模块的鉴权与基本流程测试（成员B）。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ContentControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ObjectMapper objectMapper;

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM ai_citations");
        jdbcTemplate.update("DELETE FROM ai_messages");
        jdbcTemplate.update("DELETE FROM ai_conversations");
        jdbcTemplate.update("DELETE FROM document_chunks");
        jdbcTemplate.update("DELETE FROM repository_files");
        jdbcTemplate.update("DELETE FROM repository_contents");
        jdbcTemplate.update("DELETE FROM audit_logs");
        jdbcTemplate.update("DELETE FROM course_repositories");
        jdbcTemplate.update("DELETE FROM users");
    }

    @Test
    void contributorCreatesNoteInPublicRepository() throws Exception {
        MockHttpSession owner = registerAndLogin("c_owner");
        long repoId = createRepository(owner, "公开课程", "PUB101", "PUBLIC");
        MockHttpSession contributor = registerAndLogin("c_student2");

        long contentId = createNote(contributor, repoId, "知识点一", "文献检索的三种方法");

        mockMvc.perform(get("/api/repositories/{r}/contents/{c}", repoId, contentId)
                        .session(contributor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("知识点一"))
                .andExpect(jsonPath("$.data.authorUsername").value("c_student2"));
    }

    @Test
    void privateRepositoryContentHiddenFromOtherUsersAndAdmin() throws Exception {
        MockHttpSession owner = registerAndLogin("c_owner");
        long repoId = createRepository(owner, "私密课程", "PRIV101", "PRIVATE");
        createNote(owner, repoId, "私密笔记", "仅所有者可见");
        MockHttpSession other = registerAndLogin("c_student2");

        mockMvc.perform(get("/api/repositories/{r}/contents", repoId).session(other))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/repositories/{r}/contents/notes", repoId)
                        .session(other).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"越权笔记","bodyText":"尝试写入私密仓库"}
                                """))
                .andExpect(status().isNotFound());

        insertUser("c_admin", "ADMIN");
        MockHttpSession admin = login("c_admin", "Password123");
        mockMvc.perform(get("/api/repositories/{r}/contents", repoId).session(admin))
                .andExpect(status().isNotFound());
    }

    @Test
    void onlyAuthorCanEditOwnContribution() throws Exception {
        MockHttpSession owner = registerAndLogin("c_owner");
        long repoId = createRepository(owner, "公开课程", "PUB102", "PUBLIC");
        MockHttpSession author = registerAndLogin("c_student2");
        long contentId = createNote(author, repoId, "原文", "作者本人编辑");
        MockHttpSession other = registerAndLogin("c_student3");

        mockMvc.perform(patch("/api/repositories/{r}/contents/{c}", repoId, contentId)
                        .session(other).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"篡改","bodyText":"他人试图修改"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void contributorCannotDeleteButOwnerCan() throws Exception {
        MockHttpSession owner = registerAndLogin("c_owner");
        long repoId = createRepository(owner, "公开课程", "PUB103", "PUBLIC");
        MockHttpSession author = registerAndLogin("c_student2");
        long contentId = createNote(author, repoId, "待删除笔记", "贡献者不能删除");

        mockMvc.perform(delete("/api/repositories/{r}/contents/{c}", repoId, contentId)
                        .session(author).with(csrf()))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/repositories/{r}/contents/{c}", repoId, contentId)
                        .session(owner).with(csrf()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/repositories/{r}/contents", repoId).session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));
    }

    @Test
    void noteCanBeCreatedInPrivateRepositoryByOwnerOnly() throws Exception {
        MockHttpSession owner = registerAndLogin("c_owner");
        long repoId = createRepository(owner, "私密课程", "PRIV102", "PRIVATE");

        mockMvc.perform(post("/api/repositories/{r}/contents/notes", repoId)
                        .session(owner).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"私有笔记","bodyText":"所有者写入成功"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contentType").value("NOTE"));
    }

    // ------------------------------------------------------------ helpers

    private MockHttpSession registerAndLogin(String username) throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"Password123","confirmPassword":"Password123"}
                                """.formatted(username)))
                .andExpect(status().isOk());
        return login(username, "Password123");
    }

    private MockHttpSession login(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"%s"}
                                """.formatted(username, password)))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private void insertUser(String username, String role) {
        jdbcTemplate.update(
                "INSERT INTO users(username, password_hash, global_role, status) VALUES (?,?,?,?)",
                username, passwordEncoder.encode("Password123"), role, "ACTIVE");
    }

    private long createRepository(MockHttpSession session, String name, String courseCode,
                                  String visibility) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/repositories")
                        .session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","courseCode":"%s","description":"","visibility":"%s"}
                                """.formatted(name, courseCode, visibility)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        return body.path("data").path("id").asLong();
    }

    private long createNote(MockHttpSession session, long repoId, String title, String bodyText)
            throws Exception {
        MvcResult result = mockMvc.perform(
                        post("/api/repositories/{r}/contents/notes", repoId)
                                .session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"title":"%s","bodyText":"%s"}
                                        """.formatted(title, bodyText)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        return body.path("data").path("id").asLong();
    }
}
