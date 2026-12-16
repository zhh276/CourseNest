package com.coursenest.repository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class CourseRepositorySchemaTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    @AfterEach
    void clearDatabase() {
        jdbcTemplate.update("DELETE FROM audit_logs");
        jdbcTemplate.update("DELETE FROM course_repositories");
        jdbcTemplate.update("DELETE FROM users");
    }

    @Test
    void softDeletingRepositoryReleasesCourseCodeWithoutRemovingHistory() {
        long ownerId = insertUser("student01");
        long deleterId = insertUser("admin01");

        jdbcTemplate.update(
                """
                INSERT INTO course_repositories(owner_id, course_code, name, visibility)
                VALUES (?, ?, ?, ?)
                """,
                ownerId,
                "CS101",
                "旧仓库",
                "PUBLIC"
        );

        jdbcTemplate.update(
                """
                UPDATE course_repositories
                SET deleted_at = CURRENT_TIMESTAMP, deleted_by = ?
                WHERE course_code = ?
                """,
                deleterId,
                "CS101"
        );

        assertThat(jdbcTemplate.queryForObject(
                "SELECT course_code FROM course_repositories WHERE name = '旧仓库'",
                String.class
        )).isEqualTo("CS101");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT active_course_code_key FROM course_repositories WHERE name = '旧仓库'",
                String.class
        )).isNull();

        jdbcTemplate.update(
                """
                INSERT INTO course_repositories(owner_id, course_code, name, visibility)
                VALUES (?, ?, ?, ?)
                """,
                ownerId,
                "cs101",
                "新仓库",
                "PRIVATE"
        );

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM course_repositories",
                Long.class
        )).isEqualTo(2L);
    }

    @Test
    void activeCourseCodeRemainsUniqueIgnoringCaseAndWhitespace() {
        long ownerId = insertUser("student01");
        jdbcTemplate.update(
                """
                INSERT INTO course_repositories(owner_id, course_code, name, visibility)
                VALUES (?, ?, ?, ?)
                """,
                ownerId,
                "CS101",
                "仓库一",
                "PUBLIC"
        );

        assertThatThrownBy(() -> jdbcTemplate.update(
                """
                INSERT INTO course_repositories(owner_id, course_code, name, visibility)
                VALUES (?, ?, ?, ?)
                """,
                ownerId,
                " cs101 ",
                "仓库二",
                "PRIVATE"
        )).isInstanceOf(DuplicateKeyException.class);
    }

    private long insertUser(String username) {
        jdbcTemplate.update(
                """
                INSERT INTO users(username, password_hash, global_role, status)
                VALUES (?, ?, ?, ?)
                """,
                username,
                "not-used-in-schema-test",
                "STUDENT",
                "ACTIVE"
        );
        return jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE username = ?",
                Long.class,
                username
        );
    }
}
