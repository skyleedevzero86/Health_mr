-- 수납을 등록할 때 쓴 본인부담 비율과 계약 할인 비율을 남기는 칸을 더한다
-- 이미 있던 수납은 값을 채우지 않는다

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'payment' AND column_name = 'self_pay_rate');
SET @statement := IF(@column_count = 0, 'ALTER TABLE payment ADD COLUMN self_pay_rate DOUBLE NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'payment' AND column_name = 'contract_discount_rate');
SET @statement := IF(@column_count = 0, 'ALTER TABLE payment ADD COLUMN contract_discount_rate BIGINT NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
