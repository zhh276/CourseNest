DROP TABLE IF EXISTS audit_logs;
DROP TABLE IF EXISTS course_repositories;
DROP TABLE IF EXISTS users;

CREATE TABLE users (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(15) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    global_role VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE course_repositories (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    course_code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    description VARCHAR(1000),
    visibility VARCHAR(20) NOT NULL,
    deleted_at TIMESTAMP DEFAULT NULL,
    deleted_by BIGINT DEFAULT NULL,
    active_course_code_key VARCHAR(64) GENERATED ALWAYS AS (
        CASE WHEN deleted_at IS NULL THEN UPPER(TRIM(course_code)) ELSE NULL END
    ),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_repositories_owner FOREIGN KEY (owner_id) REFERENCES users(id),
    CONSTRAINT fk_repositories_deleted_by FOREIGN KEY (deleted_by) REFERENCES users(id),
    CONSTRAINT uk_repositories_active_course_code_key UNIQUE (active_course_code_key)
);

CREATE TABLE audit_logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    repository_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    action VARCHAR(40) NOT NULL,
    target_type VARCHAR(30) NOT NULL,
    target_id BIGINT NOT NULL,
    target_name VARCHAR(128),
    target_course_code VARCHAR(64),
    before_data LONGVARCHAR,
    after_data LONGVARCHAR,
    result VARCHAR(20) NOT NULL DEFAULT 'SUCCESS',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_audit_repository FOREIGN KEY (repository_id) REFERENCES course_repositories(id),
    CONSTRAINT fk_audit_actor FOREIGN KEY (actor_id) REFERENCES users(id)
);
