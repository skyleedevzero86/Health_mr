-- =============================================================================
-- coverage: 이미 쓰는 데이터베이스에 급여 구분을 적용했는지 적는 칸을 더한다
-- -----
-- 목적
-- - 전액본인부담과 비급여 진료비를 환자가 모두 내게 계산한 수납과 그 전에 계산한 수납을 구별한다
-- 주의
-- - up1 부터 up9 를 마친 데이터베이스에서 실행한다
-- - 새 데이터베이스에는 이 파일 대신 ms10 을 실행한다
-- - 먼저 백업하고 서버를 멈춘 뒤 실행하고 첫 오류에서 멈춘다
-- - 새 서버는 이 칸이 있어야 수납을 읽으므로 서버를 바꾸기 전에 실행한다
-- - 이미 있던 수납의 금액과 상태는 바꾸지 않는다
-- - 되돌릴 때는 db rollback mysql 폴더의 down10 을 실행한다
-- =============================================================================

-- ---
-- add_payment_coverage_applied_column: 급여 구분을 적용했는지 적는 칸을 더한다
-- ---
-- 더한 날짜 2027-01-02
-- 먼저 up4 의 급여 구분 칸이 있어야 한다
-- 이미 있던 수납은 모두 0 으로 남아 구분 없이 계산한 옛 수납으로 다룬다
-- 칸이 있으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'payment' AND column_name = 'coverage_applied') = 0,
    'ALTER TABLE payment ADD COLUMN coverage_applied BIT(1) NOT NULL DEFAULT b''0'' COMMENT ''1 은 급여 구분에 맞춰 계산함 0 은 구분 없이 계산한 옛 수납''', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
