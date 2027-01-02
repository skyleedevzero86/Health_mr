-- =============================================================================
-- statistics: 통계 적재용 색인을 지워 전으로 되돌린다
-- -----
-- 목적
-- - ms11 이나 up11 로 더한 색인 아홉 개만 지운다
-- 주의
-- - 되돌려야 할 때만 서버를 멈춘 뒤 실행한다
-- - 앱과 통계 적재는 이 색인이 없어도 그대로 동작하고 느려지기만 한다
-- =============================================================================

-- ---
-- drop_payment_last_modified_date_index: 바뀐 수납을 찾는 색인을 지운다
-- ---
-- 더한 날짜 2027-01-02
-- 색인만 지우고 저장된 값은 바꾸지 않는다
-- 색인이 없으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'payment'
    AND index_name = 'idx_payment_last_modified_date') > 0,
    'ALTER TABLE payment DROP INDEX idx_payment_last_modified_date, ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- drop_examination_result_cancelled_at_index: 취소한 검사 결과를 찾는 색인을 지운다
-- ---
-- 더한 날짜 2027-01-02
-- 색인만 지우고 저장된 값은 바꾸지 않는다
-- 색인이 없으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'examination_result'
    AND index_name = 'idx_examination_result_cancelled_at') > 0,
    'ALTER TABLE examination_result DROP INDEX idx_examination_result_cancelled_at, ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- drop_examination_result_last_modified_date_index: 바뀐 검사 결과를 찾는 색인을 지운다
-- ---
-- 더한 날짜 2027-01-02
-- 색인만 지우고 저장된 값은 바꾸지 않는다
-- 색인이 없으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'examination_result'
    AND index_name = 'idx_examination_result_last_modified_date') > 0,
    'ALTER TABLE examination_result DROP INDEX idx_examination_result_last_modified_date, ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- drop_prescription_last_modified_date_index: 바뀐 처방을 찾는 색인을 지운다
-- ---
-- 더한 날짜 2027-01-02
-- 색인만 지우고 저장된 값은 바꾸지 않는다
-- 색인이 없으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'prescription'
    AND index_name = 'idx_prescription_last_modified_date') > 0,
    'ALTER TABLE prescription DROP INDEX idx_prescription_last_modified_date, ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- drop_reservation_last_modified_date_index: 바뀐 예약을 찾는 색인을 지운다
-- ---
-- 더한 날짜 2027-01-02
-- 색인만 지우고 저장된 값은 바꾸지 않는다
-- 색인이 없으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'reservation'
    AND index_name = 'idx_reservation_last_modified_date') > 0,
    'ALTER TABLE reservation DROP INDEX idx_reservation_last_modified_date, ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- drop_treatments_treatment_date_index: 진료 시각 색인을 지운다
-- ---
-- 더한 날짜 2027-01-02
-- 색인만 지우고 저장된 값은 바꾸지 않는다
-- 색인이 없으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'treatments'
    AND index_name = 'idx_treatments_treatment_date') > 0,
    'ALTER TABLE treatments DROP INDEX idx_treatments_treatment_date, ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- drop_treatments_last_modified_date_index: 바뀐 진료를 찾는 색인을 지운다
-- ---
-- 더한 날짜 2027-01-02
-- 색인만 지우고 저장된 값은 바꾸지 않는다
-- 색인이 없으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'treatments'
    AND index_name = 'idx_treatments_last_modified_date') > 0,
    'ALTER TABLE treatments DROP INDEX idx_treatments_last_modified_date, ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- drop_check_in_check_in_date_index: 접수 시각 색인을 지운다
-- ---
-- 더한 날짜 2027-01-02
-- 색인만 지우고 저장된 값은 바꾸지 않는다
-- 색인이 없으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'check_in'
    AND index_name = 'idx_check_in_check_in_date') > 0,
    'ALTER TABLE check_in DROP INDEX idx_check_in_check_in_date, ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- drop_check_in_last_modified_date_index: 바뀐 접수를 찾는 색인을 지운다
-- ---
-- 더한 날짜 2027-01-02
-- 색인만 지우고 저장된 값은 바꾸지 않는다
-- 색인이 없으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'check_in'
    AND index_name = 'idx_check_in_last_modified_date') > 0,
    'ALTER TABLE check_in DROP INDEX idx_check_in_last_modified_date, ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
