package com.coursenest.ai;

import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.user.entity.User;
import com.coursenest.user.mapper.UserMapper;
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
class AiAuthorizationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private AiConversationService conversationService;

    @BeforeEach
    @AfterEach
    void clearDatabase() {
        jdbcTemplate.update("DELETE FROM ai_citations");
        jdbcTemplate.update("DELETE FROM ai_messages");
        jdbcTemplate.update("DELETE FROM ai_conversations");
        jdbcTemplate.update("DELETE FROM document_chunks");
        jdbcTemplate.update("DELETE FROM audit_logs");
        jdbcTemplate.update("DELETE FROM repository_contents");
        jdbcTemplate.update("DELETE FROM course_repositories");
        jdbcTemplate.update("DELETE FROM users");
    }

    @Test
    @DisplayName("未登录用户不能调用AI鉴权和会话接口")
    void anonymousUserCannotUseAiEndpoints() throws Exception {
        mockMvc.perform(get("/api/repositories/1/ai/authorization"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/repositories/1/ai/conversations")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/ai/conversations/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("公开仓库允许登录用户调用AI并只能查看自己的会话")
    void publicRepositoryAllowsCurrentUserConversationsOnly() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "AI101", "PUBLIC");
        MockHttpSession student = registerAndLogin("student01");
        long studentId = userId("student01");
        MockHttpSession other = registerAndLogin("student02");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(get("/api/repositories/{id}/ai/authorization", repositoryId)
                        .session(student))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.repositoryId").value(repositoryId))
                .andExpect(jsonPath("$.data.visibility").value("PUBLIC"))
                .andExpect(jsonPath("$.data.retrievalScope")
                        .value("CURRENT_REPOSITORY_ONLY"));

        long studentConversationId = createConversation(
                student,
                repositoryId,
                "  学生问题  "
        );
        long otherConversationId = createConversation(other, repositoryId, "其他用户问题");

        mockMvc.perform(get("/api/repositories/{id}/ai/conversations", repositoryId)
                        .session(student))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].id").value(studentConversationId))
                .andExpect(jsonPath("$.data[0].userId").value(studentId))
                .andExpect(jsonPath("$.data[0].title").value("学生问题"));

        mockMvc.perform(get("/api/ai/conversations/{id}", studentConversationId)
                        .session(student))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(studentConversationId))
                .andExpect(jsonPath("$.data.messages", hasSize(0)));

        for (MockHttpSession unauthorized : new MockHttpSession[]{other, owner, admin}) {
            mockMvc.perform(get("/api/ai/conversations/{id}", studentConversationId)
                            .session(unauthorized))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("CONVERSATION_NOT_FOUND"));
        }
        mockMvc.perform(get("/api/ai/conversations/{id}", otherConversationId).session(other))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("私密仓库AI能力和会话仅所有者可用")
    void privateRepositoryAiIsOwnerOnly() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "私密课程", "AI102", "PRIVATE");
        long conversationId = createConversation(owner, repositoryId, "所有者会话");
        MockHttpSession student = registerAndLogin("student01");
        insertAdmin("admin01");
        MockHttpSession admin = login("admin01");

        mockMvc.perform(get("/api/repositories/{id}/ai/authorization", repositoryId)
                        .session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.visibility").value("PRIVATE"));
        mockMvc.perform(get("/api/ai/conversations/{id}", conversationId).session(owner))
                .andExpect(status().isOk());

        for (MockHttpSession outsider : new MockHttpSession[]{student, admin}) {
            mockMvc.perform(get("/api/repositories/{id}/ai/authorization", repositoryId)
                            .session(outsider))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
            mockMvc.perform(get("/api/repositories/{id}/ai/conversations", repositoryId)
                            .session(outsider))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
            mockMvc.perform(post("/api/repositories/{id}/ai/conversations", repositoryId)
                            .session(outsider)
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
            mockMvc.perform(get("/api/ai/conversations/{id}", conversationId)
                            .session(outsider))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("CONVERSATION_NOT_FOUND"));
        }
    }

    @Test
    @DisplayName("公开仓库转私密后原贡献者立即失去AI权限和旧会话")
    void publicToPrivateRevokesAiAccessImmediately() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "AI103", "PUBLIC");
        MockHttpSession contributor = registerAndLogin("student01");
        long conversationId = createConversation(
                contributor,
                repositoryId,
                "贡献者会话"
        );

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "公开课程",
                                  "description": "",
                                  "visibility": "PRIVATE"
                                }
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/repositories/{id}/ai/authorization", repositoryId)
                        .session(contributor))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
        mockMvc.perform(get("/api/repositories/{id}/ai/conversations", repositoryId)
                        .session(contributor))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
        mockMvc.perform(get("/api/ai/conversations/{id}", conversationId)
                        .session(contributor))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONVERSATION_NOT_FOUND"));

        mockMvc.perform(get("/api/repositories/{id}/ai/authorization", repositoryId)
                        .session(owner))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/ai/conversations/{id}", conversationId).session(owner))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONVERSATION_NOT_FOUND"));
    }

    @Test
    @DisplayName("仓库软删除后AI鉴权和旧会话均不可访问")
    void deletedRepositoryBlocksAiAccess() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "AI104", "PUBLIC");
        long conversationId = createConversation(owner, repositoryId, "待保留会话");

        mockMvc.perform(delete("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/repositories/{id}/ai/authorization", repositoryId)
                        .session(owner))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
        mockMvc.perform(get("/api/ai/conversations/{id}", conversationId).session(owner))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONVERSATION_NOT_FOUND"));
    }

    @Test
    @DisplayName("创建会话需要CSRF且标题长度受限")
    void createConversationRequiresCsrfAndValidTitle() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "AI105", "PUBLIC");

        mockMvc.perform(post("/api/repositories/{id}/ai/conversations", repositoryId)
                        .session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/repositories/{id}/ai/conversations", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "%s"
                                }
                                """.formatted("长".repeat(256))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @DisplayName("会话详情返回消息和当前仓库引用")
    void conversationDetailReturnsMessagesAndCitations() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "AI106", "PUBLIC");
        long ownerId = userId("owner01");
        long fileContentId = insertFileContent(repositoryId, ownerId, "讲义.pdf");
        long chunkId = insertChunk(fileContentId, "第 3 页", "这是授权片段");
        long conversationId = createConversation(owner, repositoryId, "课程问答");
        AuthenticatedUser ownerUser = authenticatedUser("owner01");

        conversationService.appendUserMessage(
                conversationId,
                "这个知识点怎么理解？",
                ownerUser
        );
        conversationService.appendAssistantMessage(
                conversationId,
                "请结合原文理解。",
                List.of(chunkId),
                ownerUser
        );

        mockMvc.perform(get("/api/ai/conversations/{id}", conversationId).session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messages", hasSize(2)))
                .andExpect(jsonPath("$.data.messages[0].role").value("USER"))
                .andExpect(jsonPath("$.data.messages[0].citations", hasSize(0)))
                .andExpect(jsonPath("$.data.messages[1].role").value("ASSISTANT"))
                .andExpect(jsonPath("$.data.messages[1].citations", hasSize(1)))
                .andExpect(jsonPath("$.data.messages[1].citations[0].chunkId")
                        .value(chunkId))
                .andExpect(jsonPath("$.data.messages[1].citations[0].contentId")
                        .value(fileContentId))
                .andExpect(jsonPath("$.data.messages[1].citations[0].locationLabel")
                        .value("第 3 页"));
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

    private long createConversation(
            MockHttpSession session,
            long repositoryId,
            String title
    ) throws Exception {
        MvcResult result = mockMvc.perform(
                        post("/api/repositories/{id}/ai/conversations", repositoryId)
                                .session(session)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "title": "%s"
                                        }
                                        """.formatted(title)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        return body.path("data").path("id").asLong();
    }

    private long insertFileContent(
            long repositoryId,
            long authorId,
            String title
    ) {
        jdbcTemplate.update(
                """
                INSERT INTO repository_contents(
                    repository_id, author_id, content_type, title, body_text, parse_status
                )
                VALUES (?, ?, 'FILE', ?, NULL, 'SUCCESS')
                """,
                repositoryId,
                authorId,
                title
        );
        return jdbcTemplate.queryForObject(
                "SELECT id FROM repository_contents WHERE repository_id = ? AND title = ?",
                Long.class,
                repositoryId,
                title
        );
    }

    private long insertChunk(long contentId, String locationLabel, String textContent) {
        jdbcTemplate.update(
                """
                INSERT INTO document_chunks(content_id, location_label, text_content)
                VALUES (?, ?, ?)
                """,
                contentId,
                locationLabel,
                textContent
        );
        return jdbcTemplate.queryForObject(
                "SELECT id FROM document_chunks WHERE content_id = ?",
                Long.class,
                contentId
        );
    }

    private long userId(String username) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE username = ?",
                Long.class,
                username
        );
    }

    private AuthenticatedUser authenticatedUser(String username) {
        User user = userMapper.selectOne(
                com.baomidou.mybatisplus.core.toolkit.Wrappers.<User>lambdaQuery()
                        .eq(User::getUsername, username)
        );
        return new AuthenticatedUser(user);
    }
}
