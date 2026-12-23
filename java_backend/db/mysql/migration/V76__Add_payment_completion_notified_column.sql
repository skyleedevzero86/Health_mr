-- 수납 완료 안내를 보낸 시각을 남기는 칸을 더한다

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'payment' AND column_name = 'completion_notified_at');
SET @statement := IF(@column_count = 0, 'ALTER TABLE payment ADD COLUMN completion_notified_at DATETIME(6) NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
