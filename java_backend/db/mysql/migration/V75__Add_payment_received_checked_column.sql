-- 받은 금액이 실제 처리로 확인된 수납인지 표시하는 칸을 더한다
-- 이미 있던 수납은 확인되지 않은 상태로 둔다

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'payment' AND column_name = 'received_checked');
SET @statement := IF(@column_count = 0, 'ALTER TABLE payment ADD COLUMN received_checked BIT(1) NOT NULL DEFAULT 0', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
