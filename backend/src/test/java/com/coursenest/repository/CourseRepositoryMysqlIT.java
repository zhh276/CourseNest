package com.coursenest.repository;

import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.repository.dto.RepositoryResponse;
import com.coursenest.repository.dto.UpdateCourseCodeRequest;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
