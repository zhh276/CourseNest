package com.coursenest.content;

import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.content.dto.ContentResponse;
import com.coursenest.content.dto.CreateContentRequest;
import com.coursenest.content.dto.UpdateContentRequest;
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

import java.util.List;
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
class RepositoryContentConcurrencyTest {

    @Autowired
    private RepositoryContentService contentService;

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
        jdbcTemplate.update("DELETE FROM audit_logs");
        jdbcTemplate.update("DELETE FROM repository_contents");
        jdbcTemplate.update("DELETE FROM course_repositories");
        jdbcTemplate.update("DELETE FROM users");
    }

    @Test
    @DisplayName("公开转私密锁阻止原贡献者并发修改内容")
    void visibilityChangeBlocksConcurrentContentUpdate() throws Exception {
        TestUser owner = insertUser("owner01", "STUDENT");
        TestUser contributor = insertUser("student01", "STUDENT");
        long repositoryId = insertRepository(owner.id(), "CONTENT-LOCK-1", "PUBLIC");
        ContentResponse content = contentService.create(
                repositoryId,
                new CreateContentRequest("NOTE", "原始标题", "原始正文"),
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
                contentService.update(
                        content.id(),
                        new UpdateContentRequest("越权修改", "不应成功"),
                        contributor.user()
                );
                return null;
            });
            releaseOwner.countDown();

            assertThat(ownerFuture.get(5, TimeUnit.SECONDS).visibility()).isEqualTo("PRIVATE");
            assertApiFailure(
                    contributorFuture,
                    HttpStatus.NOT_FOUND,
                    "CONTENT_NOT_FOUND"
            );
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT title FROM repository_contents WHERE id = ?",
                    String.class,
                    content.id()
            )).isEqualTo("原始标题");
            assertThat(auditCount(repositoryId, "UPDATE_CONTENT")).isZero();
        } finally {
            releaseOwner.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("两个请求同时删除同一内容只成功一次")
    void concurrentContentDeleteAllowsOnlyOneWinner() throws Exception {
        TestUser owner = insertUser("owner01", "STUDENT");
        long repositoryId = insertRepository(owner.id(), "CONTENT-LOCK-2", "PUBLIC");
        ContentResponse content = contentService.create(
                repositoryId,
                new CreateContentRequest("QUESTION", "待删除问题", "问题正文"),
                owner.user()
        );
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<OperationOutcome> first = executor.submit(() -> {
                ready.countDown();
                await(start);
                return deleteOutcome(content.id(), owner.user());
            });
            Future<OperationOutcome> second = executor.submit(() -> {
                ready.countDown();
                await(start);
                return deleteOutcome(content.id(), owner.user());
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
                        assertThat(outcome.code()).isEqualTo("CONTENT_NOT_FOUND");
                    });
            assertThat(auditCount(repositoryId, "DELETE_CONTENT")).isEqualTo(1L);
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    private OperationOutcome deleteOutcome(long contentId, AuthenticatedUser user) {
        try {
            contentService.delete(contentId, user);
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

    private TestUser insertUser(String username, String role) {
        jdbcTemplate.update(
                """
                INSERT INTO users(username, password_hash, global_role, status)
                VALUES (?, ?, ?, ?)
                """,
                username,
                "not-used-in-content-concurrency-test",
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
        user.setPasswordHash("not-used-in-content-concurrency-test");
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
                "内容并发仓库-" + courseCode,
                visibility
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

    private record OperationOutcome(boolean success, HttpStatus status, String code) {
    }
}
