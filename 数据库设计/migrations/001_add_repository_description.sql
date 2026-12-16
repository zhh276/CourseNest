USE `coursenest`;

SET @column_exists = (
  SELECT COUNT(*)
  FROM information_schema.columns
  WHERE table_schema = DATABASE()
    AND table_name = 'course_repositories'
    AND column_name = 'description'
);

SET @alter_sql = IF(
  @column_exists = 0,
  'ALTER TABLE `course_repositories` ADD COLUMN `description` VARCHAR(1000) NULL AFTER `name`',
  'SELECT ''description column already exists'''
);

PREPARE statement_to_run FROM @alter_sql;
EXECUTE statement_to_run;
DEALLOCATE PREPARE statement_to_run;
