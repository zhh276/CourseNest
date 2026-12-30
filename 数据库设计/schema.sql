CREATE DATABASE IF NOT EXISTS `coursenest`
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_0900_ai_ci;

USE `coursenest`;

CREATE TABLE IF NOT EXISTS `users` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `username` VARCHAR(15) NOT NULL,
  `password_hash` VARCHAR(100) NOT NULL,
  `global_role` VARCHAR(20) NOT NULL DEFAULT 'STUDENT',
  `status` VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_users_username` (`username`),
  CONSTRAINT `chk_users_global_role`
    CHECK (`global_role` IN ('STUDENT', 'ADMIN')),
  CONSTRAINT `chk_users_status`
    CHECK (`status` IN ('ACTIVE', 'DISABLED'))
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS `course_repositories` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `owner_id` BIGINT UNSIGNED NOT NULL,
  `course_code` VARCHAR(64) NOT NULL,
  `name` VARCHAR(128) NOT NULL,
  `description` VARCHAR(1000) NULL,
  `visibility` VARCHAR(20) NOT NULL DEFAULT 'PRIVATE',
  `deleted_at` DATETIME NULL,
  `deleted_by` BIGINT UNSIGNED NULL,
  `active_course_code_key` VARCHAR(64)
    GENERATED ALWAYS AS (
      CASE
        WHEN `deleted_at` IS NULL THEN UPPER(TRIM(`course_code`))
        ELSE NULL
      END
    ) STORED,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_repositories_active_course_code_key` (`active_course_code_key`),
  KEY `idx_repositories_owner` (`owner_id`),
  KEY `idx_repositories_visibility` (`visibility`),
  KEY `idx_repositories_deleted_at` (`deleted_at`),
  CONSTRAINT `fk_repositories_owner`
    FOREIGN KEY (`owner_id`) REFERENCES `users` (`id`)
    ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT `fk_repositories_deleted_by`
    FOREIGN KEY (`deleted_by`) REFERENCES `users` (`id`)
    ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT `chk_repositories_visibility`
    CHECK (`visibility` IN ('PUBLIC', 'PRIVATE')),
  CONSTRAINT `chk_repositories_course_code_nonempty`
    CHECK (CHAR_LENGTH(TRIM(`course_code`)) > 0)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS `learning_records` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `repository_id` BIGINT UNSIGNED NOT NULL,
  `knowledge_point` VARCHAR(128) NOT NULL,
  `question` TEXT NOT NULL,
  `reason` VARCHAR(1000) NULL,
  `reviewed` BOOLEAN NOT NULL DEFAULT FALSE,
  `reviewed_at` DATETIME NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_learning_records_user_reviewed` (`user_id`, `reviewed`),
  KEY `idx_learning_records_user_repository` (`user_id`, `repository_id`),
  KEY `idx_learning_records_user_knowledge_point` (`user_id`, `knowledge_point`),
  CONSTRAINT `fk_learning_records_user`
    FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
    ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT `fk_learning_records_repository`
    FOREIGN KEY (`repository_id`) REFERENCES `course_repositories` (`id`)
    ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT `chk_learning_records_knowledge_point_nonempty`
    CHECK (CHAR_LENGTH(TRIM(`knowledge_point`)) > 0),
  CONSTRAINT `chk_learning_records_question_nonempty`
    CHECK (CHAR_LENGTH(TRIM(`question`)) > 0)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS `repository_contents` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `repository_id` BIGINT UNSIGNED NOT NULL,
  `author_id` BIGINT UNSIGNED NOT NULL,
  `content_type` VARCHAR(20) NOT NULL,
  `title` VARCHAR(255) NOT NULL,
  `body_text` LONGTEXT NULL,
  `parse_status` VARCHAR(20) NULL,
  `deleted_at` DATETIME NULL,
  `deleted_by` BIGINT UNSIGNED NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_contents_repository_status` (`repository_id`, `content_type`, `deleted_at`),
  KEY `idx_contents_author` (`author_id`),
  KEY `idx_contents_deleted_by` (`deleted_by`),
  CONSTRAINT `fk_contents_repository`
    FOREIGN KEY (`repository_id`) REFERENCES `course_repositories` (`id`)
    ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT `fk_contents_author`
    FOREIGN KEY (`author_id`) REFERENCES `users` (`id`)
    ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT `fk_contents_deleted_by`
    FOREIGN KEY (`deleted_by`) REFERENCES `users` (`id`)
    ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT `chk_contents_type`
    CHECK (`content_type` IN ('FILE', 'NOTE', 'QUESTION')),
  CONSTRAINT `chk_contents_parse_status`
    CHECK (
      (`content_type` = 'FILE'
        AND `parse_status` IS NOT NULL
        AND `parse_status` IN ('PENDING', 'PARSING', 'SUCCESS', 'FAILED'))
      OR
      (`content_type` IN ('NOTE', 'QUESTION')
        AND `parse_status` IS NULL)
    )
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS `repository_files` (
  `content_id` BIGINT UNSIGNED NOT NULL,
  `storage_path` VARCHAR(512) NOT NULL,
  `original_name` VARCHAR(255) NOT NULL,
  `mime_type` VARCHAR(100) NULL,
  `file_size` BIGINT UNSIGNED NOT NULL,
  PRIMARY KEY (`content_id`),
  CONSTRAINT `fk_files_content`
    FOREIGN KEY (`content_id`) REFERENCES `repository_contents` (`id`)
    ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT `chk_files_size`
    CHECK (`file_size` >= 0)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS `document_chunks` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `content_id` BIGINT UNSIGNED NOT NULL,
  `location_label` VARCHAR(255) NULL,
  `text_content` LONGTEXT NOT NULL,
  `embedding` JSON NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_chunks_content` (`content_id`),
  CONSTRAINT `fk_chunks_content`
    FOREIGN KEY (`content_id`) REFERENCES `repository_contents` (`id`)
    ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS `ai_conversations` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `repository_id` BIGINT UNSIGNED NOT NULL,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `title` VARCHAR(255) NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_conversations_repo_user` (`repository_id`, `user_id`),
  KEY `idx_conversations_user` (`user_id`),
  CONSTRAINT `fk_conversations_repository`
    FOREIGN KEY (`repository_id`) REFERENCES `course_repositories` (`id`)
    ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT `fk_conversations_user`
    FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
    ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS `ai_messages` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `conversation_id` BIGINT UNSIGNED NOT NULL,
  `role` VARCHAR(20) NOT NULL,
  `content` LONGTEXT NOT NULL,
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_messages_conversation` (`conversation_id`),
  CONSTRAINT `fk_messages_conversation`
    FOREIGN KEY (`conversation_id`) REFERENCES `ai_conversations` (`id`)
    ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT `chk_messages_role`
    CHECK (`role` IN ('USER', 'ASSISTANT'))
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS `ai_citations` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `message_id` BIGINT UNSIGNED NOT NULL,
  `chunk_id` BIGINT UNSIGNED NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_citations_message_chunk` (`message_id`, `chunk_id`),
  KEY `idx_citations_chunk` (`chunk_id`),
  CONSTRAINT `fk_citations_message`
    FOREIGN KEY (`message_id`) REFERENCES `ai_messages` (`id`)
    ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT `fk_citations_chunk`
    FOREIGN KEY (`chunk_id`) REFERENCES `document_chunks` (`id`)
    ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS `audit_logs` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `repository_id` BIGINT UNSIGNED NOT NULL,
  `actor_id` BIGINT UNSIGNED NOT NULL,
  `action` VARCHAR(40) NOT NULL,
  `target_type` VARCHAR(30) NOT NULL,
  `target_id` BIGINT UNSIGNED NOT NULL,
  `target_name` VARCHAR(128) NULL,
  `target_course_code` VARCHAR(64) NULL,
  `before_data` LONGTEXT NULL,
  `after_data` LONGTEXT NULL,
  `result` VARCHAR(20) NOT NULL DEFAULT 'SUCCESS',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_audit_repository_created` (`repository_id`, `created_at`),
  KEY `idx_audit_actor` (`actor_id`),
  KEY `idx_audit_action` (`action`),
  CONSTRAINT `fk_audit_repository`
    FOREIGN KEY (`repository_id`) REFERENCES `course_repositories` (`id`)
    ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT `fk_audit_actor`
    FOREIGN KEY (`actor_id`) REFERENCES `users` (`id`)
    ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB;
