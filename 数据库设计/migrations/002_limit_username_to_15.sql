USE `coursenest`;

SET @username_length = (
  SELECT CHARACTER_MAXIMUM_LENGTH
  FROM information_schema.columns
  WHERE table_schema = DATABASE()
    AND table_name = 'users'
    AND column_name = 'username'
);

SET @alter_sql = IF(
  @username_length > 15,
  'ALTER TABLE `users` MODIFY COLUMN `username` VARCHAR(15) NOT NULL',
  'SELECT ''username length is already 15 or smaller'''
);

PREPARE statement_to_run FROM @alter_sql;
EXECUTE statement_to_run;
DEALLOCATE PREPARE statement_to_run;
