package com.coursenest.repository;

import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.repository.dto.RepositoryResponse;
import com.coursenest.repository.dto.UpdateCourseCodeRequest;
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
class CourseRepositoryConcurrencyTest {

    @Autowired
    private CourseRepositoryService repositoryService;

    @Autowired
    private CourseRepositoryAccessService accessService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    @AfterEach
    void clearDatabase() {
        jdbcTemplate.update("DELETE FROM audit_logs");
        jdbcTemplate.update("DELETE FROM course_repositories");
        jdbcTemplate.update("DELETE FROM users");
    }

    @Test
    @DisplayName("所有者切私密时阻止管理员并发改编号")
    void ownerLockBlocksAdminCourseCodeUpdateAfterVisibilityChange() throws Exception {
        TestUser owner = insertUser("owner01", "STUDENT");
        TestUser admin = insertUser("admin01", "ADMIN");
        long repositoryId = insertRepository(owner.id(), "CS101", "PUBLIC");
        CountDownLatch lockAcquired = new CountDownLatch(1);
        CountDownLatch releaseOwner = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<RepositoryResponse> ownerFuture = executor.submit(() ->
                    new TransactionTemplate(transactionManager).execute(status -> {
                        accessService.requireOwnerForUpdate(repositoryId, owner.user());
                        lockAcquired.countDown();
                        await(releaseOwner);
                        return repositoryService.update(
                                repositoryId,
                                new UpdateRepositoryRequest("公开仓库", "", "PRIVATE"),
                                owner.user()
                        );
                    })
            );
            assertThat(lockAcquired.await(5, TimeUnit.SECONDS)).isTrue();

            Future<RepositoryResponse> adminFuture = executor.submit(() ->
                    repositoryService.updateCourseCode(
                            repositoryId,
                            new UpdateCourseCodeRequest("CS999"),
                            admin.user()
                    )
            );
            releaseOwner.countDown();

            assertThat(ownerFuture.get(5, TimeUnit.SECONDS).visibility()).isEqualTo("PRIVATE");
            assertApiFailure(adminFuture, HttpStatus.NOT_FOUND, "REPOSITORY_NOT_FOUND");

            assertThat(jdbcTemplate.queryForObject(
                    "SELECT visibility FROM course_repositories WHERE id = ?",
                    String.class,
                    repositoryId
            )).isEqualTo("PRIVATE");
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT course_code FROM course_repositories WHERE id = ?",
                    String.class,
                    repositoryId
            )).isEqualTo("CS101");
            assertThat(auditCount(repositoryId, "CHANGE_VISIBILITY")).isEqualTo(1L);
            assertThat(auditCount(repositoryId, "CHANGE_COURSE_CODE")).isZero();
        } finally {
            releaseOwner.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("删除锁阻止管理员并发修改编号")
    void deleteLockBlocksConcurrentCourseCodeUpdate() throws Exception {
        TestUser owner = insertUser("owner01", "STUDENT");
        TestUser admin = insertUser("admin01", "ADMIN");
        long repositoryId = insertRepository(owner.id(), "CS201", "PUBLIC");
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
                            new UpdateCourseCodeRequest("CS299"),
                            admin.user()
                    )
            );
            releaseOwner.countDown();

            ownerFuture.get(5, TimeUnit.SECONDS);
            assertApiFailure(adminFuture, HttpStatus.NOT_FOUND, "REPOSITORY_NOT_FOUND");

            assertThat(jdbcTemplate.queryForObject(
                    "SELECT deleted_at FROM course_repositories WHERE id = ?",
                    Object.class,
                    repositoryId
            )).isNotNull();
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT course_code FROM course_repositories WHERE id = ?",
                    String.class,
                    repositoryId
            )).isEqualTo("CS201");
            assertThat(auditCount(repositoryId, "DELETE_REPOSITORY")).isEqualTo(1L);
            assertThat(auditCount(repositoryId, "CHANGE_COURSE_CODE")).isZero();
        } finally {
            releaseOwner.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("两个仓库并发修改为同一编号只有一个成功")
    void concurrentCourseCodeUpdateAllowsOnlyOneWinner() throws Exception {
        TestUser owner = insertUser("owner01", "STUDENT");
        long firstId = insertRepository(owner.id(), "CS301", "PUBLIC");
        long secondId = insertRepository(owner.id(), "CS302", "PUBLIC");
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<OperationOutcome> first = executor.submit(() -> {
                ready.countDown();
                await(start);
                return updateCourseCodeOutcome(firstId, "TARGET301", owner.user());
            });
            Future<OperationOutcome> second = executor.submit(() -> {
                ready.countDown();
                await(start);
                return updateCourseCodeOutcome(secondId, "TARGET301", owner.user());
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
                    WHERE active_course_code_key = 'TARGET301'
                    """,
                    Long.class
            )).isEqualTo(1L);
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("两个请求同时删除仓库只成功一次")
    void concurrentDeleteAllowsOnlyOneWinner() throws Exception {
        TestUser owner = insertUser("owner01", "STUDENT");
        long repositoryId = insertRepository(owner.id(), "CS401", "PUBLIC");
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

    private TestUser insertUser(String username, String role) {
        jdbcTemplate.update(
                """
                INSERT INTO users(username, password_hash, global_role, status)
                VALUES (?, ?, ?, ?)
                """,
                username,
                "not-used-in-concurrency-test",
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
        user.setPasswordHash("not-used-in-concurrency-test");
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
                "仓库-" + courseCode,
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
