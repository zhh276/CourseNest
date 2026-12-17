package com.coursenest.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.sql.PreparedStatement;
import java.sql.Statement;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** AI 问答的仓库隔离、未覆盖提示与引用出处测试（成员B）。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AiControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbcTemplate;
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
    void answerCitesOriginalTextAndPosition() throws Exception {
        MockHttpSession owner = registerAndLogin("a_owner");
        long repoId = createRepository(owner, "公开课程", "PUB101", "PUBLIC");
        long authorId = userIdOf("a_owner");
        insertChunkedContent(repoId, authorId, "知识点文档",
                "贝叶斯公式用于计算后验概率，是关键考点。", "第 3 页");

        long conversationId = createConversation(owner, repoId);
        MvcResult result = mockMvc.perform(post(
                        "/api/repositories/{r}/ai/conversations/{c}/ask", repoId, conversationId)
                        .session(owner).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"贝叶斯公式\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.covered").value(true))
                .andExpect(jsonPath("$.data.citations.length()").value(1))
                .andExpect(jsonPath("$.data.citations[0].fileName").value("知识点文档"))
                .andExpect(jsonPath("$.data.citations[0].uploader").value("a_owner"))
                .andExpect(jsonPath("$.data.citations[0].position").value("第 3 页"))
                .andReturn();

        JsonNode answer = objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
        long messageId = answer.path("messageId").asLong();
        mockMvc.perform(get("/api/repositories/{r}/ai/messages/{m}/citations", repoId, messageId)
                        .session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
    }

    @Test
    void uncoveredQuestionReturnsFixedMessageWithoutCitation() throws Exception {
        MockHttpSession owner = registerAndLogin("a_owner");
        long repoId = createRepository(owner, "公开课程", "PUB102", "PUBLIC");
        // 只有内容没有切块，检索不到任何原文
        insertContent(repoId, userIdOf("a_owner"), "课程笔记", "行列式的性质");
        long conversationId = createConversation(owner, repoId);

        mockMvc.perform(post("/api/repositories/{r}/ai/conversations/{c}/ask", repoId, conversationId)
                        .session(owner).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"量子纠缠的实验验证\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.covered").value(false))
                .andExpect(jsonPath("$.data.answer").value("当前资料未涉及"))
                .andExpect(jsonPath("$.data.citations.length()").value(0));
    }

    @Test
    void aiRetrievalNeverCrossesRepositoryBoundary() throws Exception {
        MockHttpSession owner = registerAndLogin("a_owner");
        long repoA = createRepository(owner, "课程A", "AI_A", "PUBLIC");
        long repoB = createRepository(owner, "课程B", "AI_B", "PUBLIC");

        // 只在仓库 A 放入可检索内容
        insertChunkedContent(repoA, userIdOf("a_owner"), "仓库A资料",
                "核反应堆依靠链式反应释放原子能。", "第 1 页");
        long conversationInB = createConversation(owner, repoB);

        // 在仓库 B 提问仓库 A 的专有内容，必须判定为未覆盖
        mockMvc.perform(post("/api/repositories/{r}/ai/conversations/{c}/ask", repoB, conversationInB)
                        .session(owner).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"核反应堆\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.covered").value(false))
                .andExpect(jsonPath("$.data.answer").value("当前资料未涉及"));
    }

    @Test
    void otherUserCannotAskInPrivateRepository() throws Exception {
        MockHttpSession owner = registerAndLogin("a_owner");
        long repoId = createRepository(owner, "私密课程", "PRIV101", "PRIVATE");
        MockHttpSession other = registerAndLogin("a_student2");

        mockMvc.perform(post("/api/repositories/{r}/ai/conversations", repoId)
                        .session(other).with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    void conversationIsPrivateToItsOwner() throws Exception {
        MockHttpSession owner = registerAndLogin("a_owner");
        long repoId = createRepository(owner, "公开课程", "PUB103", "PUBLIC");
        long conversationId = createConversation(owner, repoId);
        MockHttpSession other = registerAndLogin("a_student2");

        mockMvc.perform(get("/api/repositories/{r}/ai/conversations/{c}/messages", repoId, conversationId)
                        .session(other))
                .andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------ helpers

    private MockHttpSession registerAndLogin(String username) throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"Password123","confirmPassword":"Password123"}
                                """.formatted(username)))
                .andExpect(status().isOk());
        return login(username);
    }

    private MockHttpSession login(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private long userIdOf(String username) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE username = ?", Long.class, username);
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

    private long createConversation(MockHttpSession session, long repoId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/repositories/{r}/ai/conversations", repoId)
                        .session(session).with(csrf()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        return body.path("data").path("id").asLong();
    }

    private long insertContent(long repoId, long authorId, String title, String bodyText) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO repository_contents(repository_id, author_id, content_type, title, body_text, parse_status) "
                            + "VALUES (?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, repoId);
            ps.setLong(2, authorId);
            ps.setString(3, "NOTE");
            ps.setString(4, title);
            ps.setString(5, bodyText);
            ps.setString(6, null);
            return ps;
        }, keyHolder);
        return ((Number) keyHolder.getKeyList().get(0).get("ID")).longValue();
    }

    private void insertChunkedContent(long repoId, long authorId, String title, String text,
                                      String location) {
        long contentId = insertContent(repoId, authorId, title, text);
        jdbcTemplate.update(
                "UPDATE repository_contents SET parse_status = 'SUCCESS' WHERE id = ?", contentId);
        jdbcTemplate.update(
                "INSERT INTO document_chunks(content_id, location_label, text_content) VALUES (?,?,?)",
                contentId, location, text);
    }
}
