-- =============================================================================
-- exchange: 받은 환자 정보를 사람이 확인하는 표를 지워 전으로 되돌린다
-- -----
-- 목적
-- - ms9 나 up9 로 더한 표 하나만 지운다
-- 주의
-- - 되돌려야 할 때만 서버를 멈춘 뒤 실행한다
-- - 이 표를 쓰는 서버는 표를 지운 뒤 켜지지 않으므로 앞 버전 서버로 함께 되돌린다
-- - 표를 지우면 누가 언제 이름을 확인했는지와 바꾸기 전 이름이 사라진다
-- - 기록이 한 건이라도 있으면 지우지 않고 오류로 멈춘다
-- - 그때는 먼저 이 표를 백업하고 담당자의 승인을 받는다
-- - 승인받은 뒤에는 같은 접속에서 SET @hl7_patient_change_saved := 1 을 먼저 실행하고 이 파일을 실행한다
-- - 이미 바뀐 환자 이름은 되돌리지 않는다
-- =============================================================================

-- ---
-- drop_hl7_patient_change: 받은 환자 정보의 확인 기록 표를 지운다
-- ---
-- 더한 날짜 2027-01-02
-- 남은 기록이 있고 백업했다는 표시가 없으면 없는 표를 읽게 해 오류로 멈춘다
-- 표가 없으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @table_exists := (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'hl7_patient_change');
SET @statement := IF(@table_exists > 0, 'SELECT COUNT(*) INTO @patient_changes FROM hl7_patient_change', 'SELECT 0 INTO @patient_changes');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
SET @statement := IF(@table_exists = 0, 'SELECT 1', IF(@patient_changes > 0 AND COALESCE(@hl7_patient_change_saved, 0) <> 1,
    'SELECT 1 FROM stopped_because_patient_changes_remain', 'DROP TABLE hl7_patient_change'));
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
