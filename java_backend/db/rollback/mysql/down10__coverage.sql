-- =============================================================================
-- coverage: 급여 구분을 적용했는지 적는 칸을 지워 전으로 되돌린다
-- -----
-- 목적
-- - ms10 이나 up10 으로 더한 칸 하나만 지운다
-- 주의
-- - 되돌려야 할 때만 서버를 멈춘 뒤 실행하고 앞 버전 서버로 함께 되돌린다
-- - 첫 오류에서 멈추는 방식으로 실행하고 오류가 나면 뒤의 문장을 이어서 실행하지 않는다
-- - 칸을 지우면 어느 수납이 새 기준으로 계산됐는지 알 수 없게 된다
-- - 뒤에 up10 을 다시 실행해도 그때까지의 수납은 모두 옛 수납으로 남고 급여가 아닌 진료비가 있는 완납은 다시 계산하지 않는다
-- - 새 기준으로 계산한 수납이나 급여 구분을 기다리는 기록이 있으면 지우지 않고 오류로 멈춘다
-- - 그때는 먼저 payment 와 payment_recalculation_issue 를 백업하고 담당자의 승인을 받는다
-- - 승인받은 뒤에는 같은 접속에서 SET @payment_coverage_saved := 1 을 먼저 실행하고 이 파일을 실행한다
-- - 앞 버전 서버는 급여 구분을 기다리는 사유를 읽지 못하므로 그 사유를 계산 기준 모름으로 바꾼다
-- - 수납의 금액과 상태는 바꾸지 않는다
-- =============================================================================

-- ---
-- drop_payment_coverage_applied_column: 급여 구분을 적용했는지 적는 칸을 지운다
-- ---
-- 더한 날짜 2027-01-02
-- 남은 기록이 있고 백업했다는 표시가 없으면 없는 표를 읽게 해 오류로 멈춘다
-- 칸이 없으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @column_exists := (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'payment' AND column_name = 'coverage_applied');
SET @statement := IF(@column_exists > 0, 'SELECT COUNT(*) INTO @coverage_payments FROM payment WHERE coverage_applied = b''1''', 'SELECT 0 INTO @coverage_payments');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
SET @coverage_waits := (SELECT COUNT(*) FROM payment_recalculation_issue WHERE reason = 'COVERAGE_UNKNOWN');
SET @statement := IF(@coverage_payments + @coverage_waits > 0 AND COALESCE(@payment_coverage_saved, 0) <> 1,
    'SELECT 1 FROM stopped_because_coverage_records_remain', 'UPDATE payment_recalculation_issue SET reason = ''BASIS_UNKNOWN'' WHERE reason = ''COVERAGE_UNKNOWN''');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
SET @statement := IF(@column_exists = 0, 'SELECT 1', 'ALTER TABLE payment DROP COLUMN coverage_applied');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
