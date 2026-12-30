DROP TABLE IF EXISTS ai_citations;
DROP TABLE IF EXISTS ai_messages;
DROP TABLE IF EXISTS ai_conversations;
DROP TABLE IF EXISTS document_chunks;
DROP TABLE IF EXISTS audit_logs;
DROP TABLE IF EXISTS repository_files;
DROP TABLE IF EXISTS repository_contents;
DROP TABLE IF EXISTS learning_records;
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

CREATE TABLE learning_records (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    repository_id BIGINT NOT NULL,
    knowledge_point VARCHAR(128) NOT NULL,
    question TEXT NOT NULL,
    reason VARCHAR(1000),
    reviewed BOOLEAN NOT NULL DEFAULT FALSE,
    reviewed_at TIMESTAMP DEFAULT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_learning_records_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT fk_learning_records_repository FOREIGN KEY (repository_id) REFERENCES course_repositories(id)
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

CREATE TABLE repository_contents (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    repository_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    content_type VARCHAR(20) NOT NULL,
    title VARCHAR(255) NOT NULL,
    body_text LONGVARCHAR,
    parse_status VARCHAR(20),
    deleted_at TIMESTAMP DEFAULT NULL,
    deleted_by BIGINT DEFAULT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_contents_repository FOREIGN KEY (repository_id) REFERENCES course_repositories(id),
    CONSTRAINT fk_contents_author FOREIGN KEY (author_id) REFERENCES users(id),
    CONSTRAINT fk_contents_deleted_by FOREIGN KEY (deleted_by) REFERENCES users(id)
);

CREATE TABLE repository_files (
    content_id BIGINT PRIMARY KEY,
    storage_path VARCHAR(512) NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    mime_type VARCHAR(100),
    file_size BIGINT NOT NULL,
    CONSTRAINT fk_files_content FOREIGN KEY (content_id) REFERENCES repository_contents(id)
);

CREATE TABLE document_chunks (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    content_id BIGINT NOT NULL,
    location_label VARCHAR(255),
    text_content LONGVARCHAR NOT NULL,
    embedding LONGVARCHAR,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_chunks_content FOREIGN KEY (content_id) REFERENCES repository_contents(id)
);

CREATE TABLE ai_conversations (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    repository_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    title VARCHAR(255),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_conversations_repository FOREIGN KEY (repository_id) REFERENCES course_repositories(id),
    CONSTRAINT fk_conversations_user FOREIGN KEY (user_id) REFERENCES users(id)
);

CREATE TABLE ai_messages (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    conversation_id BIGINT NOT NULL,
    role VARCHAR(20) NOT NULL,
    content LONGVARCHAR NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_messages_conversation FOREIGN KEY (conversation_id) REFERENCES ai_conversations(id)
);

CREATE TABLE ai_citations (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    message_id BIGINT NOT NULL,
    chunk_id BIGINT NOT NULL,
    CONSTRAINT fk_citations_message FOREIGN KEY (message_id) REFERENCES ai_messages(id),
    CONSTRAINT fk_citations_chunk FOREIGN KEY (chunk_id) REFERENCES document_chunks(id),
    CONSTRAINT uk_citations_message_chunk UNIQUE (message_id, chunk_id)
);
