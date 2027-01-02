-- =============================================================================
-- statistics: 이미 쓰는 데이터베이스에 통계 적재용 색인을 더한다
-- -----
-- 목적
-- - 1분마다 도는 통계 적재가 표 전체를 읽지 않고 바뀐 날짜와 최근 자료만 읽게 한다
-- 주의
-- - up1 부터 up10 을 마친 데이터베이스에서 실행한다
-- - 새 데이터베이스에는 이 파일 대신 ms11 을 실행한다
-- - 먼저 백업하고 서버를 멈춘 뒤 실행하고 첫 오류에서 멈춘다
-- - 되돌릴 때는 db rollback mysql 폴더의 down11 을 실행한다
-- =============================================================================

-- ---
-- add_check_in_last_modified_date_index: 바뀐 접수를 찾는 색인을 만든다
-- ---
-- 더한 날짜 2027-01-02
-- 먼저 up10 까지 끝나 있어야 한다
-- 색인만 더하고 저장된 값은 바꾸지 않는다
-- 표를 다시 만들지 않는 방식으로만 실행하고 그럴 수 없으면 오류로 멈춘다
-- 끝나지 않은 작업이 표를 쓰고 있으면 기다리므로 서버를 멈춘 뒤 실행한다
-- 같은 이름의 색인이 있으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'check_in'
    AND index_name = 'idx_check_in_last_modified_date') = 0,
    'ALTER TABLE check_in ADD INDEX idx_check_in_last_modified_date (last_modified_date), ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- add_check_in_check_in_date_index: 접수 시각 색인을 만든다
-- ---
-- 더한 날짜 2027-01-02
-- 먼저 up10 까지 끝나 있어야 한다
-- 색인만 더하고 저장된 값은 바꾸지 않는다
-- 표를 다시 만들지 않는 방식으로만 실행하고 그럴 수 없으면 오류로 멈춘다
-- 끝나지 않은 작업이 표를 쓰고 있으면 기다리므로 서버를 멈춘 뒤 실행한다
-- 같은 이름의 색인이 있으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'check_in'
    AND index_name = 'idx_check_in_check_in_date') = 0,
    'ALTER TABLE check_in ADD INDEX idx_check_in_check_in_date (check_in_date), ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- add_treatments_last_modified_date_index: 바뀐 진료를 찾는 색인을 만든다
-- ---
-- 더한 날짜 2027-01-02
-- 먼저 up10 까지 끝나 있어야 한다
-- 색인만 더하고 저장된 값은 바꾸지 않는다
-- 표를 다시 만들지 않는 방식으로만 실행하고 그럴 수 없으면 오류로 멈춘다
-- 끝나지 않은 작업이 표를 쓰고 있으면 기다리므로 서버를 멈춘 뒤 실행한다
-- 같은 이름의 색인이 있으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'treatments'
    AND index_name = 'idx_treatments_last_modified_date') = 0,
    'ALTER TABLE treatments ADD INDEX idx_treatments_last_modified_date (last_modified_date), ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- add_treatments_treatment_date_index: 진료 시각 색인을 만든다
-- ---
-- 더한 날짜 2027-01-02
-- 먼저 up10 까지 끝나 있어야 한다
-- 색인만 더하고 저장된 값은 바꾸지 않는다
-- 표를 다시 만들지 않는 방식으로만 실행하고 그럴 수 없으면 오류로 멈춘다
-- 끝나지 않은 작업이 표를 쓰고 있으면 기다리므로 서버를 멈춘 뒤 실행한다
-- 같은 이름의 색인이 있으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'treatments'
    AND index_name = 'idx_treatments_treatment_date') = 0,
    'ALTER TABLE treatments ADD INDEX idx_treatments_treatment_date (treatment_date), ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- add_reservation_last_modified_date_index: 바뀐 예약을 찾는 색인을 만든다
-- ---
-- 더한 날짜 2027-01-02
-- 먼저 up10 까지 끝나 있어야 한다
-- 색인만 더하고 저장된 값은 바꾸지 않는다
-- 표를 다시 만들지 않는 방식으로만 실행하고 그럴 수 없으면 오류로 멈춘다
-- 끝나지 않은 작업이 표를 쓰고 있으면 기다리므로 서버를 멈춘 뒤 실행한다
-- 같은 이름의 색인이 있으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'reservation'
    AND index_name = 'idx_reservation_last_modified_date') = 0,
    'ALTER TABLE reservation ADD INDEX idx_reservation_last_modified_date (last_modified_date), ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- add_prescription_last_modified_date_index: 바뀐 처방을 찾는 색인을 만든다
-- ---
-- 더한 날짜 2027-01-02
-- 먼저 up10 까지 끝나 있어야 한다
-- 색인만 더하고 저장된 값은 바꾸지 않는다
-- 표를 다시 만들지 않는 방식으로만 실행하고 그럴 수 없으면 오류로 멈춘다
-- 끝나지 않은 작업이 표를 쓰고 있으면 기다리므로 서버를 멈춘 뒤 실행한다
-- 같은 이름의 색인이 있으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'prescription'
    AND index_name = 'idx_prescription_last_modified_date') = 0,
    'ALTER TABLE prescription ADD INDEX idx_prescription_last_modified_date (last_modified_date), ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- add_examination_result_last_modified_date_index: 바뀐 검사 결과를 찾는 색인을 만든다
-- ---
-- 더한 날짜 2027-01-02
-- 먼저 up10 까지 끝나 있어야 한다
-- 색인만 더하고 저장된 값은 바꾸지 않는다
-- 표를 다시 만들지 않는 방식으로만 실행하고 그럴 수 없으면 오류로 멈춘다
-- 끝나지 않은 작업이 표를 쓰고 있으면 기다리므로 서버를 멈춘 뒤 실행한다
-- 같은 이름의 색인이 있으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'examination_result'
    AND index_name = 'idx_examination_result_last_modified_date') = 0,
    'ALTER TABLE examination_result ADD INDEX idx_examination_result_last_modified_date (last_modified_date), ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- add_examination_result_cancelled_at_index: 취소한 검사 결과를 찾는 색인을 만든다
-- ---
-- 더한 날짜 2027-01-02
-- 먼저 up10 까지 끝나 있어야 한다
-- 색인만 더하고 저장된 값은 바꾸지 않는다
-- 표를 다시 만들지 않는 방식으로만 실행하고 그럴 수 없으면 오류로 멈춘다
-- 끝나지 않은 작업이 표를 쓰고 있으면 기다리므로 서버를 멈춘 뒤 실행한다
-- 같은 이름의 색인이 있으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'examination_result'
    AND index_name = 'idx_examination_result_cancelled_at') = 0,
    'ALTER TABLE examination_result ADD INDEX idx_examination_result_cancelled_at (cancelled_at), ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- add_payment_last_modified_date_index: 바뀐 수납을 찾는 색인을 만든다
-- ---
-- 더한 날짜 2027-01-02
-- 먼저 up10 까지 끝나 있어야 한다
-- 색인만 더하고 저장된 값은 바꾸지 않는다
-- 표를 다시 만들지 않는 방식으로만 실행하고 그럴 수 없으면 오류로 멈춘다
-- 끝나지 않은 작업이 표를 쓰고 있으면 기다리므로 서버를 멈춘 뒤 실행한다
-- 같은 이름의 색인이 있으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'payment'
    AND index_name = 'idx_payment_last_modified_date') = 0,
    'ALTER TABLE payment ADD INDEX idx_payment_last_modified_date (last_modified_date), ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
