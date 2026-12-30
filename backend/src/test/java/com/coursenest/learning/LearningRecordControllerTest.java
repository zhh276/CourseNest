package com.coursenest.learning;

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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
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
class LearningRecordControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    @AfterEach
    void clearDatabase() {
        jdbcTemplate.update("DELETE FROM learning_records");
        jdbcTemplate.update("DELETE FROM audit_logs");
        jdbcTemplate.update("DELETE FROM course_repositories");
        jdbcTemplate.update("DELETE FROM users");
    }

    @Test
    @DisplayName("学生可创建、筛选错题并查看个人统计")
    void studentCreatesFiltersAndSummarizesRecords() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "高等数学", "LR101", "PUBLIC");

        long firstId = createRecord(owner, repositoryId, "洛必达法则", "什么时候不能直接使用？", "");
        long secondId = createRecord(owner, repositoryId, "矩阵秩", "行变换为什么不改变秩？", "概念不熟");
        updateReviewed(owner, secondId, true);

        mockMvc.perform(get("/api/learning-records")
                        .session(owner)
                        .param("repositoryId", String.valueOf(repositoryId))
                        .param("knowledgePoint", "洛必达法则")
                        .param("reviewed", "false")
                        .param("page", "1")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records", hasSize(1)))
                .andExpect(jsonPath("$.data.records[0].id").value(firstId))
                .andExpect(jsonPath("$.data.records[0].repositoryName").value("高等数学"))
                .andExpect(jsonPath("$.data.records[0].reviewed").value(false))
                .andExpect(jsonPath("$.data.summary.total").value(2))
                .andExpect(jsonPath("$.data.summary.unreviewed").value(1))
                .andExpect(jsonPath("$.data.summary.reviewed").value(1))
                .andExpect(jsonPath("$.data.summary.knowledgePointCount").value(2))
                .andExpect(jsonPath("$.data.summary.knowledgePoints", hasSize(2)));

        mockMvc.perform(get("/api/learning-records")
                        .session(owner)
                        .param("reviewed", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].id").value(secondId))
                .andExpect(jsonPath("$.data.records[0].reviewedAt", notNullValue()));
    }

    @Test
    @DisplayName("学生可修改、切换复盘状态并删除自己的记录")
    void studentUpdatesReviewsAndDeletesRecord() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "线性代数", "LR102", "PUBLIC");
        long recordId = createRecord(owner, repositoryId, "矩阵秩", "原问题", "");

        mockMvc.perform(put("/api/learning-records/{id}", recordId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "knowledgePoint": "初等变换",
                                  "question": "修改后的问题",
                                  "reason": "补充错因"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.knowledgePoint").value("初等变换"))
                .andExpect(jsonPath("$.data.question").value("修改后的问题"))
                .andExpect(jsonPath("$.data.reason").value("补充错因"));

        updateReviewed(owner, recordId, true);
        mockMvc.perform(patch("/api/learning-records/{id}/reviewed", recordId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reviewed": false
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reviewed").value(false))
                .andExpect(jsonPath("$.data.reviewedAt").doesNotExist());

        mockMvc.perform(delete("/api/learning-records/{id}", recordId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/learning-records").session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
        mockMvc.perform(delete("/api/learning-records/{id}", recordId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LEARNING_RECORD_NOT_FOUND"));
    }

    @Test
    @DisplayName("学习记录严格按用户隔离且不能绑定无权访问的私密仓库")
    void recordsAreUserIsolatedAndProtectedByRepositoryAccess() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        MockHttpSession other = registerAndLogin("student01");
        long publicId = createRepository(owner, "公开课程", "LR103", "PUBLIC");
        long privateId = createRepository(owner, "私密课程", "LR104", "PRIVATE");
        long recordId = createRecord(owner, publicId, "极限", "私密吗？", "");

        mockMvc.perform(get("/api/learning-records").session(other))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
        mockMvc.perform(put("/api/learning-records/{id}", recordId)
                        .session(other)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "knowledgePoint": "越权",
                                  "question": "越权修改",
                                  "reason": ""
                                }
                                """))
                .andExpect(status().isNotFound());
        mockMvc.perform(patch("/api/learning-records/{id}/reviewed", recordId)
                        .session(other)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reviewed": true
                                }
                                """))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/learning-records/{id}", recordId)
                        .session(other)
                        .with(csrf()))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/learning-records")
                        .session(other)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recordJson(privateId, "越权", "私密仓库题目", "")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPOSITORY_NOT_FOUND"));
    }

    @Test
    @DisplayName("学习记录接口校验登录、CSRF 和分页输入")
    void learningRecordEndpointsValidateAuthCsrfAndParameters() throws Exception {
        MockHttpSession owner = registerAndLogin("owner01");
        long repositoryId = createRepository(owner, "公开课程", "LR105", "PUBLIC");

        mockMvc.perform(get("/api/learning-records"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/learning-records")
                        .session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recordJson(repositoryId, "极限", "题目", "")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/learning-records")
                        .session(owner)
                        .param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(post("/api/learning-records")
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recordJson(repositoryId, "", "题目", "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    private long createRecord(
            MockHttpSession session,
            long repositoryId,
            String knowledgePoint,
            String question,
            String reason
    ) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/learning-records")
                        .session(session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(recordJson(
                                repositoryId,
                                knowledgePoint,
                                question,
                                reason
                        )))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = objectMapper.readTree(
                result.getResponse().getContentAsString()
        );
        return body.path("data").path("id").asLong();
    }

    private void updateReviewed(
            MockHttpSession session,
            long recordId,
            boolean reviewed
    ) throws Exception {
        mockMvc.perform(patch("/api/learning-records/{id}/reviewed", recordId)
                        .session(session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reviewed": %s
                                }
                                """.formatted(reviewed)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reviewed").value(reviewed));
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
        JsonNode body = objectMapper.readTree(
                result.getResponse().getContentAsString()
        );
        return body.path("data").path("id").asLong();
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

    private String recordJson(
            long repositoryId,
            String knowledgePoint,
            String question,
            String reason
    ) {
        return """
                {
                  "repositoryId": %d,
                  "knowledgePoint": "%s",
                  "question": "%s",
                  "reason": "%s"
                }
                """.formatted(repositoryId, knowledgePoint, question, reason);
    }
}
