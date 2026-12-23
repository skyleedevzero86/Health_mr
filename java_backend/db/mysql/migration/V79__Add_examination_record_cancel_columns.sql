-- 검사 기록은 지우지 않고 취소 표시만 남긴다
-- 검사 결과와 검사 일지와 혈액형 기록에 취소 시각과 취소한 사람과 취소 사유를 더한다
-- 이미 있는 칸은 건너뛰므로 여러 번 실행해도 된다

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'examination_result' AND column_name = 'cancelled_at');
SET @statement := IF(@column_count = 0, 'ALTER TABLE examination_result ADD COLUMN cancelled_at DATETIME(6) NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'examination_result' AND column_name = 'cancelled_by');
SET @statement := IF(@column_count = 0, 'ALTER TABLE examination_result ADD COLUMN cancelled_by BIGINT NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'examination_result' AND column_name = 'cancel_reason');
SET @statement := IF(@column_count = 0, 'ALTER TABLE examination_result ADD COLUMN cancel_reason VARCHAR(200) NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'examination_journal' AND column_name = 'cancelled_at');
SET @statement := IF(@column_count = 0, 'ALTER TABLE examination_journal ADD COLUMN cancelled_at DATETIME(6) NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'examination_journal' AND column_name = 'cancelled_by');
SET @statement := IF(@column_count = 0, 'ALTER TABLE examination_journal ADD COLUMN cancelled_by BIGINT NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'examination_journal' AND column_name = 'cancel_reason');
SET @statement := IF(@column_count = 0, 'ALTER TABLE examination_journal ADD COLUMN cancel_reason VARCHAR(200) NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'blood_bank' AND column_name = 'cancelled_at');
SET @statement := IF(@column_count = 0, 'ALTER TABLE blood_bank ADD COLUMN cancelled_at DATETIME(6) NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'blood_bank' AND column_name = 'cancelled_by');
SET @statement := IF(@column_count = 0, 'ALTER TABLE blood_bank ADD COLUMN cancelled_by BIGINT NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

SET @column_count := (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'blood_bank' AND column_name = 'cancel_reason');
SET @statement := IF(@column_count = 0, 'ALTER TABLE blood_bank ADD COLUMN cancel_reason VARCHAR(200) NULL', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
