package com.coursenest.repository;

import com.coursenest.auth.security.AuthenticatedUser;
import com.coursenest.common.exception.ApiException;
import com.coursenest.repository.entity.CourseRepository;
import com.coursenest.user.entity.User;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class CourseRepositoryAccessServiceTest {

    @Autowired
    private CourseRepositoryAccessService accessService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void clearDatabase() {
        jdbcTemplate.update("DELETE FROM audit_logs");
        jdbcTemplate.update("DELETE FROM course_repositories");
        jdbcTemplate.update("DELETE FROM users");
    }

    @Test
    void readablePublicRepositoryAllowsOtherUsersButDeletedRepositoryIsNotFound() {
        TestUser owner = insertUser("owner01", "STUDENT");
        TestUser student = insertUser("student01", "STUDENT");
        TestUser admin = insertUser("admin01", "ADMIN");
        long repositoryId = insertRepository(owner.id(), "PUBLIC101", "PUBLIC");

        assertThat(accessService.requireReadable(repositoryId, owner.id()).getId())
                .isEqualTo(repositoryId);
        assertThat(accessService.requireReadable(repositoryId, student.id()).getId())
                .isEqualTo(repositoryId);
        assertThat(accessService.requireReadable(repositoryId, admin.id()).getId())
                .isEqualTo(repositoryId);

        // 使用一条此前未被 MyBatis 会话查询过的仓库，避免测试事务的一级缓存干扰删后验证。
        long deletedRepositoryId = insertRepository(owner.id(), "DELETED102", "PUBLIC");
        markDeleted(deletedRepositoryId, admin.id());

        assertApiError(
                () -> accessService.requireReadable(deletedRepositoryId, owner.id()),
                HttpStatus.NOT_FOUND,
                "REPOSITORY_NOT_FOUND"
        );
    }

    @Test
    void readablePrivateRepositoryAllowsOnlyOwner() {
        TestUser owner = insertUser("owner01", "STUDENT");
        TestUser student = insertUser("student01", "STUDENT");
        TestUser admin = insertUser("admin01", "ADMIN");
        long repositoryId = insertRepository(owner.id(), "PRIVATE101", "PRIVATE");

        assertThat(accessService.requireReadable(repositoryId, owner.id()).getId())
                .isEqualTo(repositoryId);
        assertApiError(
                () -> accessService.requireReadable(repositoryId, student.id()),
                HttpStatus.NOT_FOUND,
                "REPOSITORY_NOT_FOUND"
        );
        assertApiError(
                () -> accessService.requireReadable(repositoryId, admin.id()),
                HttpStatus.NOT_FOUND,
                "REPOSITORY_NOT_FOUND"
        );
    }

    @Test
    void ownerOnlyOperationsAllowOwnerAndRejectAdminsAndOtherStudents() {
        TestUser owner = insertUser("owner01", "STUDENT");
        TestUser student = insertUser("student01", "STUDENT");
        TestUser admin = insertUser("admin01", "ADMIN");
        long publicId = insertRepository(owner.id(), "PUBLIC201", "PUBLIC");
        long privateId = insertRepository(owner.id(), "PRIVATE201", "PRIVATE");

        assertThat(accessService.requireOwner(publicId, owner.user()).getId())
                .isEqualTo(publicId);
        assertThat(accessService.requireOwner(privateId, owner.user()).getId())
                .isEqualTo(privateId);

        assertApiError(
                () -> accessService.requireOwner(publicId, student.user()),
                HttpStatus.FORBIDDEN,
                "FORBIDDEN"
        );
        assertApiError(
                () -> accessService.requireOwner(publicId, admin.user()),
                HttpStatus.FORBIDDEN,
                "FORBIDDEN"
        );
        assertApiError(
                () -> accessService.requireOwner(privateId, student.user()),
                HttpStatus.NOT_FOUND,
                "REPOSITORY_NOT_FOUND"
        );
        assertApiError(
                () -> accessService.requireOwner(privateId, admin.user()),
                HttpStatus.NOT_FOUND,
                "REPOSITORY_NOT_FOUND"
        );
    }

    @Test
    void courseCodeManagementAllowsOwnerAndAdminOnlyForPublicRepository() {
        TestUser owner = insertUser("owner01", "STUDENT");
        TestUser student = insertUser("student01", "STUDENT");
        TestUser admin = insertUser("admin01", "ADMIN");
        long publicId = insertRepository(owner.id(), "PUBLIC301", "PUBLIC");
        long privateId = insertRepository(owner.id(), "PRIVATE301", "PRIVATE");

        assertThat(accessService.requireCourseCodeManager(publicId, owner.user()).getId())
                .isEqualTo(publicId);
        assertThat(accessService.requireCourseCodeManager(publicId, admin.user()).getId())
                .isEqualTo(publicId);
        assertThat(accessService.requireCourseCodeManager(privateId, owner.user()).getId())
                .isEqualTo(privateId);

        assertApiError(
                () -> accessService.requireCourseCodeManager(publicId, student.user()),
                HttpStatus.FORBIDDEN,
                "FORBIDDEN"
        );
        assertApiError(
                () -> accessService.requireCourseCodeManager(privateId, admin.user()),
                HttpStatus.NOT_FOUND,
                "REPOSITORY_NOT_FOUND"
        );
    }

    @Test
    void repositoryDeleteAllowsOwnerAndAdminOnlyForPublicRepository() {
        TestUser owner = insertUser("owner01", "STUDENT");
        TestUser student = insertUser("student01", "STUDENT");
        TestUser admin = insertUser("admin01", "ADMIN");
        long publicId = insertRepository(owner.id(), "PUBLIC401", "PUBLIC");
        long privateId = insertRepository(owner.id(), "PRIVATE401", "PRIVATE");

        assertThat(accessService.requireRepositoryDelete(publicId, owner.user()).getId())
                .isEqualTo(publicId);
        assertThat(accessService.requireRepositoryDelete(publicId, admin.user()).getId())
                .isEqualTo(publicId);
        assertThat(accessService.requireRepositoryDelete(privateId, owner.user()).getId())
                .isEqualTo(privateId);

        assertApiError(
                () -> accessService.requireRepositoryDelete(publicId, student.user()),
                HttpStatus.FORBIDDEN,
                "FORBIDDEN"
        );
        assertApiError(
                () -> accessService.requireRepositoryDelete(privateId, admin.user()),
                HttpStatus.NOT_FOUND,
                "REPOSITORY_NOT_FOUND"
        );
    }

    @Test
    void deletedAndMissingRepositoriesAreNotFoundForAllActions() {
        TestUser owner = insertUser("owner01", "STUDENT");
        TestUser admin = insertUser("admin01", "ADMIN");
        long deletedId = insertRepository(owner.id(), "DELETED501", "PUBLIC");
        markDeleted(deletedId, admin.id());

        assertApiError(
                () -> accessService.requireOwner(deletedId, owner.user()),
                HttpStatus.NOT_FOUND,
                "REPOSITORY_NOT_FOUND"
        );
        assertApiError(
                () -> accessService.requireCourseCodeManager(deletedId, owner.user()),
                HttpStatus.NOT_FOUND,
                "REPOSITORY_NOT_FOUND"
        );
        assertApiError(
                () -> accessService.requireRepositoryDelete(deletedId, admin.user()),
                HttpStatus.NOT_FOUND,
                "REPOSITORY_NOT_FOUND"
        );
        assertApiError(
                () -> accessService.requireReadable(Long.MAX_VALUE, owner.id()),
                HttpStatus.NOT_FOUND,
                "REPOSITORY_NOT_FOUND"
        );
    }

    @Test
    void forUpdateMethodsApplyTheSameRulesInsideTransaction() {
        TestUser owner = insertUser("owner01", "STUDENT");
        TestUser student = insertUser("student01", "STUDENT");
        TestUser admin = insertUser("admin01", "ADMIN");
        long publicId = insertRepository(owner.id(), "LOCK601", "PUBLIC");
        long privateId = insertRepository(owner.id(), "LOCK602", "PRIVATE");

        assertThat(accessService.requireOwnerForUpdate(publicId, owner.user()).getId())
                .isEqualTo(publicId);
        assertThat(accessService.requireCourseCodeManagerForUpdate(publicId, admin.user()).getId())
                .isEqualTo(publicId);
        assertThat(accessService.requireNameManagerForUpdate(publicId, admin.user()).getId())
                .isEqualTo(publicId);
        assertThat(accessService.requireRepositoryDeleteForUpdate(publicId, admin.user()).getId())
                .isEqualTo(publicId);

        assertApiError(
                () -> accessService.requireOwnerForUpdate(privateId, admin.user()),
                HttpStatus.NOT_FOUND,
                "REPOSITORY_NOT_FOUND"
        );
        assertApiError(
                () -> accessService.requireCourseCodeManagerForUpdate(publicId, student.user()),
                HttpStatus.FORBIDDEN,
                "FORBIDDEN"
        );
        assertApiError(
                () -> accessService.requireNameManagerForUpdate(publicId, student.user()),
                HttpStatus.FORBIDDEN,
                "FORBIDDEN"
        );
        assertApiError(
                () -> accessService.requireNameManagerForUpdate(privateId, admin.user()),
                HttpStatus.NOT_FOUND,
                "REPOSITORY_NOT_FOUND"
        );
    }

    @Test
    void canReadReturnsFalseForDeletedRepository() {
        TestUser owner = insertUser("owner01", "STUDENT");
        long repositoryId = insertRepository(owner.id(), "READ701", "PUBLIC");

        CourseRepository repository = new CourseRepository();
        repository.setOwnerId(owner.id());
        repository.setVisibility("PUBLIC");
        assertThat(accessService.canRead(repository, owner.id())).isTrue();

        jdbcTemplate.update(
                """
                UPDATE course_repositories
                SET deleted_at = CURRENT_TIMESTAMP, deleted_by = ?
                WHERE id = ?
                """,
                owner.id(),
                repositoryId
        );
        repository.setDeletedAt(java.time.LocalDateTime.now());
        assertThat(accessService.canRead(repository, owner.id())).isFalse();
    }

    private TestUser insertUser(String username, String role) {
        jdbcTemplate.update(
                """
                INSERT INTO users(username, password_hash, global_role, status)
                VALUES (?, ?, ?, ?)
                """,
                username,
                "not-used-in-access-test",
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
        user.setPasswordHash("not-used-in-access-test");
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

    private void markDeleted(long repositoryId, long deletedBy) {
        jdbcTemplate.update(
                """
                UPDATE course_repositories
                SET deleted_at = CURRENT_TIMESTAMP, deleted_by = ?
                WHERE id = ?
                """,
                deletedBy,
                repositoryId
        );
    }

    private void assertApiError(
            ThrowingCallable action,
            HttpStatus expectedStatus,
            String expectedCode
    ) {
        assertThatThrownBy(action)
                .isInstanceOfSatisfying(ApiException.class, exception -> {
                    assertThat(exception.getStatus()).isEqualTo(expectedStatus);
                    assertThat(exception.getCode()).isEqualTo(expectedCode);
                });
    }

    private record TestUser(long id, AuthenticatedUser user) {
    }
}
