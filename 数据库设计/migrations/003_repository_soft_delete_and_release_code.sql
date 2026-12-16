USE `coursenest`;

SET @deleted_at_exists = (
  SELECT COUNT(*)
  FROM information_schema.columns
  WHERE table_schema = DATABASE()
    AND table_name = 'course_repositories'
    AND column_name = 'deleted_at'
);

SET @alter_sql = IF(
  @deleted_at_exists = 0,
  'ALTER TABLE `course_repositories` ADD COLUMN `deleted_at` DATETIME NULL AFTER `visibility`',
  'SELECT ''deleted_at column already exists'''
);

PREPARE statement_to_run FROM @alter_sql;
EXECUTE statement_to_run;
DEALLOCATE PREPARE statement_to_run;

SET @deleted_by_exists = (
  SELECT COUNT(*)
  FROM information_schema.columns
  WHERE table_schema = DATABASE()
    AND table_name = 'course_repositories'
    AND column_name = 'deleted_by'
);

SET @alter_sql = IF(
  @deleted_by_exists = 0,
  'ALTER TABLE `course_repositories` ADD COLUMN `deleted_by` BIGINT UNSIGNED NULL AFTER `deleted_at`',
  'SELECT ''deleted_by column already exists'''
);

PREPARE statement_to_run FROM @alter_sql;
EXECUTE statement_to_run;
DEALLOCATE PREPARE statement_to_run;

SET @deleted_at_index_exists = (
  SELECT COUNT(*)
  FROM information_schema.statistics
  WHERE table_schema = DATABASE()
    AND table_name = 'course_repositories'
    AND index_name = 'idx_repositories_deleted_at'
);

SET @alter_sql = IF(
  @deleted_at_index_exists = 0,
  'ALTER TABLE `course_repositories` ADD KEY `idx_repositories_deleted_at` (`deleted_at`)',
  'SELECT ''idx_repositories_deleted_at index already exists'''
);

PREPARE statement_to_run FROM @alter_sql;
EXECUTE statement_to_run;
DEALLOCATE PREPARE statement_to_run;

SET @deleted_by_fk_exists = (
  SELECT COUNT(*)
  FROM information_schema.table_constraints
  WHERE constraint_schema = DATABASE()
    AND table_name = 'course_repositories'
    AND constraint_name = 'fk_repositories_deleted_by'
    AND constraint_type = 'FOREIGN KEY'
);

SET @alter_sql = IF(
  @deleted_by_fk_exists = 0,
  'ALTER TABLE `course_repositories` ADD CONSTRAINT `fk_repositories_deleted_by` FOREIGN KEY (`deleted_by`) REFERENCES `users` (`id`) ON UPDATE RESTRICT ON DELETE RESTRICT',
  'SELECT ''fk_repositories_deleted_by foreign key already exists'''
);

PREPARE statement_to_run FROM @alter_sql;
EXECUTE statement_to_run;
DEALLOCATE PREPARE statement_to_run;

SET @active_course_code_column_exists = (
  SELECT COUNT(*)
  FROM information_schema.columns
  WHERE table_schema = DATABASE()
    AND table_name = 'course_repositories'
    AND column_name = 'active_course_code_key'
);

SET @alter_sql = IF(
  @active_course_code_column_exists = 0,
  'ALTER TABLE `course_repositories` ADD COLUMN `active_course_code_key` VARCHAR(64) GENERATED ALWAYS AS (CASE WHEN `deleted_at` IS NULL THEN UPPER(TRIM(`course_code`)) ELSE NULL END) STORED AFTER `deleted_by`',
  'SELECT ''active_course_code_key column already exists'''
);

PREPARE statement_to_run FROM @alter_sql;
EXECUTE statement_to_run;
DEALLOCATE PREPARE statement_to_run;

SET @old_course_code_index_exists = (
  SELECT COUNT(*)
  FROM information_schema.statistics
  WHERE table_schema = DATABASE()
    AND table_name = 'course_repositories'
    AND index_name = 'uk_repositories_course_code_key'
);

SET @alter_sql = IF(
  @old_course_code_index_exists > 0,
  'ALTER TABLE `course_repositories` DROP INDEX `uk_repositories_course_code_key`',
  'SELECT ''uk_repositories_course_code_key index already removed'''
);

PREPARE statement_to_run FROM @alter_sql;
EXECUTE statement_to_run;
DEALLOCATE PREPARE statement_to_run;

SET @old_course_code_column_exists = (
  SELECT COUNT(*)
  FROM information_schema.columns
  WHERE table_schema = DATABASE()
    AND table_name = 'course_repositories'
    AND column_name = 'course_code_key'
);

SET @alter_sql = IF(
  @old_course_code_column_exists > 0,
  'ALTER TABLE `course_repositories` DROP COLUMN `course_code_key`',
  'SELECT ''course_code_key column already removed'''
);

PREPARE statement_to_run FROM @alter_sql;
EXECUTE statement_to_run;
DEALLOCATE PREPARE statement_to_run;

SET @active_course_code_index_exists = (
  SELECT COUNT(*)
  FROM information_schema.statistics
  WHERE table_schema = DATABASE()
    AND table_name = 'course_repositories'
    AND index_name = 'uk_repositories_active_course_code_key'
);

SET @alter_sql = IF(
  @active_course_code_index_exists = 0,
  'ALTER TABLE `course_repositories` ADD UNIQUE KEY `uk_repositories_active_course_code_key` (`active_course_code_key`)',
  'SELECT ''uk_repositories_active_course_code_key index already exists'''
);

PREPARE statement_to_run FROM @alter_sql;
EXECUTE statement_to_run;
DEALLOCATE PREPARE statement_to_run;
