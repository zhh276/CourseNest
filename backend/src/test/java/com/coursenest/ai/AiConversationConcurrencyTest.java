package com.coursenest.ai;

import com.coursenest.ai.dto.AiConversationResponse;
import com.coursenest.ai.dto.CreateAiConversationRequest;
import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.repository.CourseRepositoryAccessService;
import com.coursenest.repository.CourseRepositoryService;
import com.coursenest.repository.dto.RepositoryResponse;
import com.coursenest.repository.dto.UpdateRepositoryRequest;
import com.coursenest.user.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class AiConversationConcurrencyTest {

    @Autowired
    private AiConversationService conversationService;

    @Autowired
    private CourseRepositoryService repositoryService;

    @Autowired
    private CourseRepositoryAccessService repositoryAccessService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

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
    @DisplayName("公开转私密锁阻止原贡献者并发写入AI消息")
    void visibilityChangeBlocksConcurrentAiMessageWrite() throws Exception {
        TestUser owner = insertUser("owner01", "STUDENT");
        TestUser contributor = insertUser("student01", "STUDENT");
        long repositoryId = insertRepository(owner.id(), "AI-LOCK-1");
        AiConversationResponse conversation = conversationService.createConversation(
                repositoryId,
                new CreateAiConversationRequest("并发会话"),
                contributor.user()
        );
        CountDownLatch lockAcquired = new CountDownLatch(1);
        CountDownLatch releaseOwner = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<RepositoryResponse> ownerFuture = executor.submit(() ->
                    new TransactionTemplate(transactionManager).execute(status -> {
                        repositoryAccessService.requireOwnerForUpdate(
                                repositoryId,
                                owner.user()
                        );
                        lockAcquired.countDown();
                        await(releaseOwner);
                        return repositoryService.update(
                                repositoryId,
                                new UpdateRepositoryRequest("课程", "", "PRIVATE"),
                                owner.user()
                        );
                    })
            );
            assertThat(lockAcquired.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Void> contributorFuture = executor.submit(() -> {
                conversationService.appendUserMessage(
                        conversation.id(),
                        "越权写入的问题",
                        contributor.user()
                );
                return null;
            });
            releaseOwner.countDown();

            assertThat(ownerFuture.get(5, TimeUnit.SECONDS).visibility()).isEqualTo("PRIVATE");
            assertApiFailure(
                    contributorFuture,
                    HttpStatus.NOT_FOUND,
                    "CONVERSATION_NOT_FOUND"
            );
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM ai_messages WHERE conversation_id = ?",
                    Long.class,
                    conversation.id()
            )).isZero();
        } finally {
            releaseOwner.countDown();
            executor.shutdownNow();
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

    private TestUser insertUser(String username, String role) {
        jdbcTemplate.update(
                """
                INSERT INTO users(username, password_hash, global_role, status)
                VALUES (?, ?, ?, ?)
                """,
                username,
                "not-used-in-ai-concurrency-test",
                role,
                "ACTIVE"
        );
        long id = jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE username = ?",
                Long.class,
                username
        );
        User user = new User();
        user.setId(id);
        user.setUsername(username);
        user.setPasswordHash("not-used-in-ai-concurrency-test");
        user.setGlobalRole(role);
        user.setStatus("ACTIVE");
        return new TestUser(id, new AuthenticatedUser(user));
    }

    private long insertRepository(long ownerId, String courseCode) {
        jdbcTemplate.update(
                """
                INSERT INTO course_repositories(owner_id, course_code, name, visibility)
                VALUES (?, ?, ?, 'PUBLIC')
                """,
                ownerId,
                courseCode,
                "AI并发仓库-" + courseCode
        );
        return jdbcTemplate.queryForObject(
                "SELECT id FROM course_repositories WHERE course_code = ?",
                Long.class,
                courseCode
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
}
