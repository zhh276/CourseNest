USE `coursenest`;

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
