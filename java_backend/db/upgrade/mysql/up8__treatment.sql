-- =============================================================================
-- treatment: 이미 쓰는 데이터베이스에 진료의 취소 사유 칸과 고친 번호 칸을 더한다
-- -----
-- 목적
-- - 진료를 취소해도 적어 둔 소견이 지워지지 않게 사유를 따로 적는다
-- - 먼저 연 화면의 소견이 그사이 저장된 소견을 덮지 못하게 한다
-- 주의
-- - up1 부터 up7 을 마친 데이터베이스에서 실행한다
-- - 새 데이터베이스에는 이 파일 대신 ms8 을 실행한다
-- - 먼저 백업하고 서버를 멈춘 뒤 실행하고 첫 오류에서 멈춘다
-- - 새 서버는 이 칸이 있어야 켜지므로 서버를 바꾸기 전에 실행한다
-- - 전에 취소한 진료는 사유가 소견 칸에 남아 있고 이 파일은 그 값을 옮기지 않는다
-- - 되돌릴 때는 db rollback mysql 폴더의 down8 을 실행한다
-- =============================================================================

-- ---
-- add_treatment_cancel_reason: 진료 취소 사유 칸을 더한다
-- ---
-- 더한 날짜 2027-01-02
-- 먼저 up7 까지 끝나 있어야 한다
-- 빈 칸만 더하고 저장된 값은 바꾸지 않는다
-- 같은 이름의 칸이 있으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'treatments'
    AND column_name = 'cancel_reason') = 0,
    'ALTER TABLE treatments ADD COLUMN cancel_reason VARCHAR(200) NULL COMMENT ''진료 취소 사유''', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- add_treatment_revision_no: 진료를 고친 번호 칸을 더한다
-- ---
-- 더한 날짜 2027-01-02
-- 먼저 add_treatment_cancel_reason 이 끝나 있어야 한다
-- 전에 저장한 진료는 모두 0 번에서 시작하고 다른 값은 바꾸지 않는다
-- 같은 이름의 칸이 있으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'treatments'
    AND column_name = 'revision_no') = 0,
    'ALTER TABLE treatments ADD COLUMN revision_no INT NOT NULL DEFAULT 0 COMMENT ''진료를 고칠 때마다 하나씩 느는 번호''', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
