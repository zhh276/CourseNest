package com.coursenest.repository;

import com.coursenest.ai.AiAuthorizationService;
import com.coursenest.ai.AiConversationService;
import com.coursenest.ai.dto.AiConversationDetailResponse;
import com.coursenest.ai.dto.AiConversationResponse;
import com.coursenest.ai.dto.AiMessageResponse;
import com.coursenest.ai.dto.CreateAiConversationRequest;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.repository.dto.RepositoryResponse;
import com.coursenest.repository.dto.UpdateCourseCodeRequest;
import com.coursenest.repository.dto.UpdateRepositoryRequest;
import com.coursenest.user.entity.User;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
@EnabledIfEnvironmentVariable(named = "MYSQL_IT", matches = "true")
class CourseRepositoryMysqlIT {

    private static final String TEST_PREFIX = "zzit";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CourseRepositoryService repositoryService;

    @Autowired
    private CourseRepositoryAccessService accessService;

    @Autowired
    private AiAuthorizationService aiAuthorizationService;

    @Autowired
    private AiConversationService aiConversationService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    @AfterEach
    void cleanupTestData() {
        String usernamePattern = TEST_PREFIX + "%";
        jdbcTemplate.update(
                """
                DELETE FROM audit_logs
                WHERE actor_id IN (
                    SELECT id FROM users WHERE username LIKE ?
                )
                OR repository_id IN (
                    SELECT repository.id
                    FROM course_repositories repository
                    JOIN users owner ON owner.id = repository.owner_id
                    WHERE owner.username LIKE ?
                )
                """,
                usernamePattern,
                usernamePattern
        );
        jdbcTemplate.update(
                """
                DELETE FROM ai_citations
                WHERE message_id IN (
                    SELECT message.id
                    FROM ai_messages message
                    JOIN ai_conversations conversation
                      ON conversation.id = message.conversation_id
                    WHERE conversation.repository_id IN (
                        SELECT repository.id
                        FROM course_repositories repository
                        JOIN users owner ON owner.id = repository.owner_id
                        WHERE owner.username LIKE ?
                    )
                    OR conversation.user_id IN (
                        SELECT id FROM users WHERE username LIKE ?
                    )
                )
                """,
                usernamePattern,
                usernamePattern
        );
        jdbcTemplate.update(
                """
                DELETE FROM ai_messages
                WHERE conversation_id IN (
                    SELECT conversation.id
                    FROM ai_conversations conversation
                    WHERE conversation.repository_id IN (
                        SELECT repository.id
                        FROM course_repositories repository
                        JOIN users owner ON owner.id = repository.owner_id
                        WHERE owner.username LIKE ?
                    )
                    OR conversation.user_id IN (
                        SELECT id FROM users WHERE username LIKE ?
                    )
                )
                """,
                usernamePattern,
                usernamePattern
        );
        jdbcTemplate.update(
                """
                DELETE FROM ai_conversations
                WHERE repository_id IN (
                    SELECT repository.id
                    FROM course_repositories repository
                    JOIN users owner ON owner.id = repository.owner_id
                    WHERE owner.username LIKE ?
                )
                OR user_id IN (
                    SELECT id FROM users WHERE username LIKE ?
                )
                """,
                usernamePattern,
                usernamePattern
        );
        jdbcTemplate.update(
                """
                DELETE FROM document_chunks
                WHERE content_id IN (
                    SELECT content.id
                    FROM repository_contents content
                    WHERE content.repository_id IN (
                        SELECT repository.id
                        FROM course_repositories repository
                        JOIN users owner ON owner.id = repository.owner_id
                        WHERE owner.username LIKE ?
                    )
                    OR content.author_id IN (
                        SELECT id FROM users WHERE username LIKE ?
                    )
                )
                """,
                usernamePattern,
                usernamePattern
        );
        jdbcTemplate.update(
                """
                DELETE FROM repository_contents
                WHERE repository_id IN (
                    SELECT repository.id
                    FROM course_repositories repository
                    JOIN users owner ON owner.id = repository.owner_id
                    WHERE owner.username LIKE ?
                )
                OR author_id IN (
                    SELECT id FROM users WHERE username LIKE ?
                )
                """,
                usernamePattern,
                usernamePattern
        );
        jdbcTemplate.update(
                """
                DELETE FROM course_repositories
                WHERE owner_id IN (
                    SELECT id FROM users WHERE username LIKE ?
                )
                """,
                usernamePattern
        );
        jdbcTemplate.update("DELETE FROM users WHERE username LIKE ?", usernamePattern);
    }

    @Test
    @DisplayName("真实MySQL完成AI会话引用隔离和可见性收回")
    void aiAuthorizationFlowUsesRealMysql() {
        TestUser owner = insertUser(TEST_PREFIX + "aiowner", "STUDENT");
        TestUser student = insertUser(TEST_PREFIX + "aistud", "STUDENT");
        long repositoryId = insertRepository(owner.id(), "ZZIT601", "PUBLIC");
        long otherRepositoryId = insertRepository(owner.id(), "ZZIT602", "PUBLIC");
        long chunkId = insertFileWithChunk(
                repositoryId,
                owner.id(),
                "真实讲义.pdf",
                "真实MySQL授权片段"
        );
        long foreignChunkId = insertFileWithChunk(
                otherRepositoryId,
                owner.id(),
                "其他讲义.pdf",
                "跨仓库片段"
        );

        AiConversationResponse conversation = aiConversationService.createConversation(
                repositoryId,
                new CreateAiConversationRequest("真实MySQL会话"),
                student.user()
        );
        AiMessageResponse question = aiConversationService.appendUserMessage(
                conversation.id(),
                "请解释知识点",
                student.user()
        );
        AiMessageResponse answer = aiConversationService.appendAssistantMessage(
                conversation.id(),
                "参考原文回答",
                List.of(chunkId),
                student.user()
        );
        assertThat(question.role()).isEqualTo("USER");
        assertThat(answer.citations()).extracting(citation -> citation.chunkId())
                .containsExactly(chunkId);

        assertThat(aiAuthorizationService.loadAuthorizedChunks(
                repositoryId,
                student.user()
        )).extracting(chunk -> chunk.getId())
                .contains(chunkId)
                .doesNotContain(foreignChunkId);
        assertThatThrownBy(() -> aiConversationService.appendAssistantMessage(
                conversation.id(),
                "越权引用回答",
                List.of(foreignChunkId),
                student.user()
        )).isInstanceOfSatisfying(ApiException.class, exception -> {
            assertThat(exception.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(exception.getCode()).isEqualTo("CHUNK_NOT_FOUND");
        });
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_messages WHERE conversation_id = ?",
                Long.class,
                conversation.id()
        )).isEqualTo(2L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_citations",
                Long.class
        )).isEqualTo(1L);

        AiConversationDetailResponse detail = aiConversationService.getConversationDetail(
                conversation.id(),
                student.user()
        );
        assertThat(detail.messages()).hasSize(2);
        assertThat(detail.messages().get(1).citations()).hasSize(1);

        repositoryService.update(
                repositoryId,
                new UpdateRepositoryRequest("真实课程", "", "PRIVATE"),
                owner.user()
        );
        assertThatThrownBy(() -> aiAuthorizationService.authorizeRepositoryCall(
                repositoryId,
                student.user()
        )).isInstanceOfSatisfying(ApiException.class, exception -> {
            assertThat(exception.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(exception.getCode()).isEqualTo("REPOSITORY_NOT_FOUND");
        });
        assertThatThrownBy(() -> aiConversationService.getConversationDetail(
                conversation.id(),
                student.user()
        )).isInstanceOfSatisfying(ApiException.class, exception -> {
            assertThat(exception.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(exception.getCode()).isEqualTo("CONVERSATION_NOT_FOUND");
        });
    }

    @Test
    @DisplayName("真实MySQL完成内容投稿修改删除和审计")
    void fullContentFlowUsesRealMysqlAndAudit() throws Exception {
        MockHttpSession owner = registerAndLogin(TEST_PREFIX + "cowner");
        long ownerId = userId(TEST_PREFIX + "cowner");
        long repositoryId = createRepository(owner, "内容联调仓库", "ZZIT501", "PUBLIC");
        MockHttpSession author = registerAndLogin(TEST_PREFIX + "cauthor");
        long authorId = userId(TEST_PREFIX + "cauthor");

        MvcResult createResult = mockMvc.perform(
                        post("/api/repositories/{id}/contents", repositoryId)
                                .session(author)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "contentType": "NOTE",
                                          "title": "真实MySQL笔记",
                                          "bodyText": "原始正文"
                                        }
                                        """))
                .andExpect(status().isOk())
                .andReturn();
        long contentId = objectMapper.readTree(
                createResult.getResponse().getContentAsString()
        ).path("data").path("id").asLong();

        mockMvc.perform(put("/api/contents/{id}", contentId)
                        .session(author)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "真实MySQL笔记更新",
                                  "bodyText": "更新正文"
                                }
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/contents/{id}", contentId)
                        .session(owner)
                        .with(csrf()))
                .andExpect(status().isOk());

        assertThat(jdbcTemplate.queryForObject(
                "SELECT deleted_by FROM repository_contents WHERE id = ?",
                Long.class,
                contentId
        )).isEqualTo(ownerId);
        assertThat(jdbcTemplate.queryForList(
                """
                SELECT action
                FROM audit_logs
                WHERE target_type = 'CONTENT' AND target_id = ?
                ORDER BY id
                """,
                String.class,
                contentId
        )).containsExactly("CREATE_CONTENT", "UPDATE_CONTENT", "DELETE_CONTENT");
        assertThat(jdbcTemplate.queryForList(
                """
                SELECT actor_id
                FROM audit_logs
                WHERE target_type = 'CONTENT' AND target_id = ?
                ORDER BY id
                """,
                Long.class,
                contentId
        )).containsExactly(authorId, authorId, ownerId);
    }

    @Test
    @DisplayName("真实MySQL完成仓库读写编号治理删除和审计")
    void fullRepositoryFlowUsesRealMysqlAndAudit() throws Exception {
        MockHttpSession owner = registerAndLogin(TEST_PREFIX + "owner");
        long ownerId = userId(TEST_PREFIX + "owner");
        long repositoryId = createRepository(owner, "真实仓库", "ZZIT101", "PUBLIC");

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "真实仓库更新",
                                  "description": "真实MySQL联调",
                                  "visibility": "PUBLIC"
                                }
                                """))
                .andExpect(status().isOk());

        insertAdmin(TEST_PREFIX + "admin");
        MockHttpSession admin = login(TEST_PREFIX + "admin");
        long adminId = userId(TEST_PREFIX + "admin");
        mockMvc.perform(patch("/api/repositories/{id}/course-code", repositoryId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "courseCode": "ZZIT102"
                                }
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/repositories/{id}", repositoryId)
                        .session(admin)
                        .with(csrf()))
                .andExpect(status().isOk());

        assertThat(jdbcTemplate.queryForObject(
                "SELECT deleted_by FROM course_repositories WHERE id = ?",
                Long.class,
                repositoryId
        )).isEqualTo(adminId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT course_code FROM course_repositories WHERE id = ?",
                String.class,
                repositoryId
        )).isEqualTo("ZZIT102");

        List<String> actions = jdbcTemplate.queryForList(
                """
                SELECT action
                FROM audit_logs
                WHERE repository_id = ?
                ORDER BY id
                """,
                String.class,
                repositoryId
        );
        assertThat(actions).containsExactly(
                "CREATE_REPOSITORY",
                "UPDATE_REPOSITORY",
                "CHANGE_COURSE_CODE",
                "DELETE_REPOSITORY"
        );
        assertThat(jdbcTemplate.queryForList(
                """
                SELECT actor_id
                FROM audit_logs
                WHERE repository_id = ?
                ORDER BY id
                """,
                Long.class,
                repositoryId
        )).containsExactly(ownerId, ownerId, adminId, adminId);

        mockMvc.perform(post("/api/repositories")
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "复用编号仓库",
                                  "courseCode": "ZZIT102",
                                  "description": "",
                                  "visibility": "PRIVATE"
                                }
                                """))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("真实MySQL完成公开仓库审计列表和所有者审计查询")
    void auditQueryUsesRealMysqlAndCurrentVisibility() throws Exception {
        MockHttpSession owner = registerAndLogin(TEST_PREFIX + "auditowner");
        long repositoryId = createRepository(owner, "真实公开审计仓库", "ZZIT103", "PUBLIC");
        createRepository(owner, "真实私密审计仓库", "ZZIT104", "PRIVATE");

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "真实公开审计仓库更新",
                                  "description": "",
                                  "visibility": "PUBLIC"
                                }
                                """))
                .andExpect(status().isOk());

        insertAdmin(TEST_PREFIX + "admin");
        MockHttpSession admin = login(TEST_PREFIX + "admin");
        mockMvc.perform(get("/api/admin/repositories/audits")
                        .session(admin)
                        .param("repositoryId", String.valueOf(repositoryId))
                        .param("page", "1")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.records[0].action").value("UPDATE_REPOSITORY"))
                .andExpect(jsonPath("$.data.records[0].beforeData.name")
                        .value("真实公开审计仓库"))
                .andExpect(jsonPath("$.data.records[0].afterData.name")
                        .value("真实公开审计仓库更新"));

        mockMvc.perform(put("/api/repositories/{id}", repositoryId)
                        .session(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "真实公开审计仓库更新",
                                  "description": "",
                                  "visibility": "PRIVATE"
                                }
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/repositories/audits")
                        .session(admin)
                        .param("repositoryId", String.valueOf(repositoryId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
        mockMvc.perform(get("/api/repositories/{id}/audits", repositoryId).session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.records[0].action").value("CHANGE_VISIBILITY"));
    }

    @Test
    @DisplayName("真实MySQL完成管理员公开课程列表和集中治理")
    void adminRepositoryGovernanceUsesRealMysql() throws Exception {
        MockHttpSession owner = registerAndLogin(TEST_PREFIX + "govowner");
        long publicId = createRepository(owner, "真实治理公开课程", "ZZIT701", "PUBLIC");
        long privateId = createRepository(owner, "真实治理私密课程", "ZZIT702", "PRIVATE");
        MvcResult contentResult = mockMvc.perform(
                        post("/api/repositories/{id}/contents", publicId)
                                .session(owner)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "contentType": "NOTE",
                                          "title": "真实治理笔记",
                                          "bodyText": "待治理内容"
                                        }
                                        """))
                .andExpect(status().isOk())
                .andReturn();
        long contentId = objectMapper
                .readTree(contentResult.getResponse().getContentAsString())
                .path("data")
                .path("id")
                .asLong();

        insertAdmin(TEST_PREFIX + "admin");
        MockHttpSession admin = login(TEST_PREFIX + "admin");

        mockMvc.perform(get("/api/admin/repositories")
                        .session(admin)
                        .param("keyword", "ZZIT701"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].ownerUsername")
                        .value(TEST_PREFIX + "govowner"))
                .andExpect(jsonPath("$.data.records[0].contentCount").value(1));
        mockMvc.perform(get("/api/admin/repositories/{id}", privateId).session(admin))
                .andExpect(status().isNotFound());

        mockMvc.perform(patch("/api/admin/repositories/{id}/name", publicId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "真实治理公开课程改名"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("真实治理公开课程改名"));
        mockMvc.perform(patch("/api/admin/repositories/{id}/course-code", publicId)
                        .session(admin)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "courseCode": "ZZIT703"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseCode").value("ZZIT703"));

        mockMvc.perform(get("/api/admin/repositories/{id}/contents", publicId)
                        .session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(contentId));
        mockMvc.perform(delete("/api/admin/contents/{id}", contentId)
                        .session(admin)
                        .with(csrf()))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/admin/repositories/{id}", publicId)
                        .session(admin)
                        .with(csrf()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/admin/repositories")
                        .session(admin)
                        .param("keyword", "ZZIT703"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
    }

    @Test
    @DisplayName("真实MySQL两个仓库并发修改为同一编号只有一个成功")
    void concurrentCourseCodeUpdateOnMysqlAllowsOnlyOneWinner() throws Exception {
        TestUser owner = insertUser(TEST_PREFIX + "owner", "STUDENT");
        long firstId = insertRepository(owner.id(), "ZZIT201", "PUBLIC");
        long secondId = insertRepository(owner.id(), "ZZIT202", "PUBLIC");
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<OperationOutcome> first = executor.submit(() -> {
                ready.countDown();
                await(start);
                return updateCourseCodeOutcome(firstId, "ZZIT-TARGET", owner.user());
            });
            Future<OperationOutcome> second = executor.submit(() -> {
                ready.countDown();
                await(start);
                return updateCourseCodeOutcome(secondId, "ZZIT-TARGET", owner.user());
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<OperationOutcome> outcomes = List.of(
                    first.get(10, TimeUnit.SECONDS),
                    second.get(10, TimeUnit.SECONDS)
            );
            assertThat(outcomes).filteredOn(OperationOutcome::success).hasSize(1);
            assertThat(outcomes).filteredOn(outcome -> !outcome.success())
                    .singleElement()
                    .satisfies(outcome -> {
                        assertThat(outcome.status()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(outcome.code()).isEqualTo("COURSE_CODE_UNAVAILABLE");
                    });
            assertThat(jdbcTemplate.queryForObject(
                    """
                    SELECT COUNT(*)
                    FROM course_repositories
                    WHERE active_course_code_key = 'ZZIT-TARGET'
                    """,
                    Long.class
            )).isEqualTo(1L);
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("真实MySQL删除锁阻止并发修改编号")
    void deleteLockBlocksConcurrentCourseCodeUpdateOnMysql() throws Exception {
        TestUser owner = insertUser(TEST_PREFIX + "owner", "STUDENT");
        TestUser admin = insertUser(TEST_PREFIX + "admin", "ADMIN");
        long repositoryId = insertRepository(owner.id(), "ZZIT301", "PUBLIC");
        CountDownLatch lockAcquired = new CountDownLatch(1);
        CountDownLatch releaseOwner = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<Void> ownerFuture = executor.submit(() ->
                    new TransactionTemplate(transactionManager).execute(status -> {
                        accessService.requireRepositoryDeleteForUpdate(repositoryId, owner.user());
                        lockAcquired.countDown();
                        await(releaseOwner);
                        repositoryService.delete(repositoryId, owner.user());
                        return null;
                    })
            );
            assertThat(lockAcquired.await(5, TimeUnit.SECONDS)).isTrue();

            Future<RepositoryResponse> adminFuture = executor.submit(() ->
                    repositoryService.updateCourseCode(
                            repositoryId,
                            new UpdateCourseCodeRequest("ZZIT302"),
                            admin.user()
                    )
            );
            releaseOwner.countDown();

            ownerFuture.get(5, TimeUnit.SECONDS);
            assertApiFailure(adminFuture, HttpStatus.NOT_FOUND, "REPOSITORY_NOT_FOUND");
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT course_code FROM course_repositories WHERE id = ?",
                    String.class,
                    repositoryId
            )).isEqualTo("ZZIT301");
            assertThat(auditCount(repositoryId, "DELETE_REPOSITORY")).isEqualTo(1L);
            assertThat(auditCount(repositoryId, "CHANGE_COURSE_CODE")).isZero();
        } finally {
            releaseOwner.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("真实MySQL并发删除只成功一次")
    void concurrentDeleteOnMysqlAllowsOnlyOneWinner() throws Exception {
        TestUser owner = insertUser(TEST_PREFIX + "owner", "STUDENT");
        long repositoryId = insertRepository(owner.id(), "ZZIT401", "PUBLIC");
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<OperationOutcome> first = executor.submit(() -> {
                ready.countDown();
                await(start);
                return deleteOutcome(repositoryId, owner.user());
            });
            Future<OperationOutcome> second = executor.submit(() -> {
                ready.countDown();
                await(start);
                return deleteOutcome(repositoryId, owner.user());
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<OperationOutcome> outcomes = List.of(
                    first.get(10, TimeUnit.SECONDS),
                    second.get(10, TimeUnit.SECONDS)
            );
            assertThat(outcomes).filteredOn(OperationOutcome::success).hasSize(1);
            assertThat(outcomes).filteredOn(outcome -> !outcome.success())
                    .singleElement()
                    .satisfies(outcome -> {
                        assertThat(outcome.status()).isEqualTo(HttpStatus.NOT_FOUND);
                        assertThat(outcome.code()).isEqualTo("REPOSITORY_NOT_FOUND");
                    });
            assertThat(auditCount(repositoryId, "DELETE_REPOSITORY")).isEqualTo(1L);
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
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

    private TestUser insertUser(String username, String role) {
        jdbcTemplate.update(
                """
                INSERT INTO users(username, password_hash, global_role, status)
                VALUES (?, ?, ?, ?)
                """,
                username,
                "not-used-in-mysql-it",
                role,
                "ACTIVE"
        );
        long id = userId(username);
        User user = new User();
        user.setId(id);
        user.setUsername(username);
        user.setPasswordHash("not-used-in-mysql-it");
        user.setGlobalRole(role);
        user.setStatus("ACTIVE");
        return new TestUser(id, new AuthenticatedUser(user));
    }

    private long insertRepository(long ownerId, String courseCode, String visibility) {
        jdbcTemplate.update(
                """
                INSERT INTO course_repositories(owner_id, course_code, name, visibility)
                VALUES (?, ?, ?, ?)
                """,
                ownerId,
                courseCode,
                "真实MySQL并发仓库-" + courseCode,
                visibility
        );
        return jdbcTemplate.queryForObject(
                "SELECT id FROM course_repositories WHERE active_course_code_key = ?",
                Long.class,
                courseCode.toUpperCase()
        );
    }

    private long insertFileWithChunk(
            long repositoryId,
            long authorId,
            String title,
            String textContent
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
        long contentId = jdbcTemplate.queryForObject(
                """
                SELECT id
                FROM repository_contents
                WHERE repository_id = ? AND title = ?
                """,
                Long.class,
                repositoryId,
                title
        );
        jdbcTemplate.update(
                """
                INSERT INTO document_chunks(content_id, location_label, text_content)
                VALUES (?, '第 1 页', ?)
                """,
                contentId,
                textContent
        );
        return jdbcTemplate.queryForObject(
                "SELECT id FROM document_chunks WHERE content_id = ?",
                Long.class,
                contentId
        );
    }

    private OperationOutcome updateCourseCodeOutcome(
            long repositoryId,
            String courseCode,
            AuthenticatedUser user
    ) {
        try {
            repositoryService.updateCourseCode(
                    repositoryId,
                    new UpdateCourseCodeRequest(courseCode),
                    user
            );
            return new OperationOutcome(true, null, null);
        } catch (ApiException exception) {
            return new OperationOutcome(false, exception.getStatus(), exception.getCode());
        }
    }

    private OperationOutcome deleteOutcome(long repositoryId, AuthenticatedUser user) {
        try {
            repositoryService.delete(repositoryId, user);
            return new OperationOutcome(true, null, null);
        } catch (ApiException exception) {
            return new OperationOutcome(false, exception.getStatus(), exception.getCode());
        }
    }

    private void assertApiFailure(
            Future<?> future,
            HttpStatus expectedStatus,
            String expectedCode
    ) throws Exception {
        assertThatThrownBy(() -> future.get(5, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .satisfies(exception -> {
                    Throwable cause = exception.getCause();
                    assertThat(cause).isInstanceOf(ApiException.class);
                    ApiException apiException = (ApiException) cause;
                    assertThat(apiException.getStatus()).isEqualTo(expectedStatus);
                    assertThat(apiException.getCode()).isEqualTo(expectedCode);
                });
    }

    private long auditCount(long repositoryId, String action) {
        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM audit_logs
                WHERE repository_id = ? AND action = ?
                """,
                Long.class,
                repositoryId,
                action
        );
    }

    private void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("等待并发协调超时");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("并发测试被中断", exception);
        }
    }

    private record TestUser(long id, AuthenticatedUser user) {
    }

    private record OperationOutcome(boolean success, HttpStatus status, String code) {
    }
}
