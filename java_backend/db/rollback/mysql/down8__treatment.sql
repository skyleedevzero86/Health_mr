-- =============================================================================
-- treatment: 진료의 취소 사유 칸과 고친 번호 칸을 지워 전으로 되돌린다
-- -----
-- 목적
-- - ms8 이나 up8 로 더한 칸 두 개만 지운다
-- 주의
-- - 되돌려야 할 때만 서버를 멈춘 뒤 실행한다
-- - 이 칸을 쓰는 서버는 칸을 지운 뒤 켜지지 않으므로 앞 버전 서버로 함께 되돌린다
-- - 취소 사유가 한 건이라도 있으면 지우지 않고 오류로 멈춘다
-- - 그때는 먼저 취소 사유를 백업하고 담당자의 승인을 받는다
-- - 승인받은 뒤에는 같은 접속에서 SET @cancel_reason_saved := 1 을 먼저 실행하고 이 파일을 실행한다
-- =============================================================================

-- ---
-- drop_treatment_cancel_reason: 진료 취소 사유 칸을 지운다
-- ---
-- 더한 날짜 2027-01-02
-- 남은 사유가 있고 백업했다는 표시가 없으면 없는 표를 읽게 해 오류로 멈춘다
-- 칸이 없으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @column_exists := (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'treatments'
    AND column_name = 'cancel_reason');
SET @statement := IF(@column_exists > 0, 'SELECT COUNT(cancel_reason) INTO @cancel_reasons FROM treatments', 'SELECT 0 INTO @cancel_reasons');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
SET @statement := IF(@column_exists = 0, 'SELECT 1', IF(@cancel_reasons > 0 AND COALESCE(@cancel_reason_saved, 0) <> 1,
    'SELECT 1 FROM stopped_because_cancel_reasons_remain', 'ALTER TABLE treatments DROP COLUMN cancel_reason'));
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- drop_treatment_revision_no: 진료를 고친 번호 칸을 지운다
-- ---
-- 더한 날짜 2027-01-02
-- 먼저 drop_treatment_cancel_reason 이 끝나 있어야 한다
-- 번호는 화면끼리 겹쳐 쓰는 것을 막는 데만 쓰므로 지워도 진료 내용은 그대로다
-- 칸이 없으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'treatments'
    AND column_name = 'revision_no') > 0, 'ALTER TABLE treatments DROP COLUMN revision_no', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
