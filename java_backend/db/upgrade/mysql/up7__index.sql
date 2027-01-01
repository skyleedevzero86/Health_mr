-- =============================================================================
-- index: 이미 쓰는 데이터베이스에 병원과 시각 색인을 더한다
-- -----
-- 목적
-- - 진료와 예약 목록을 병원별로 시각 순서대로 빨리 읽게 한다
-- 주의
-- - up1 부터 up6 을 마친 데이터베이스에서 실행한다
-- - 새 데이터베이스에는 이 파일 대신 ms7 을 실행한다
-- - 먼저 백업하고 서버를 멈춘 뒤 실행하고 첫 오류에서 멈춘다
-- - 되돌릴 때는 db rollback mysql 폴더의 down7 을 실행한다
-- =============================================================================

-- ---
-- add_treatments_institution_date_index: 병원별 진료 시각 색인을 만든다
-- ---
-- 더한 날짜 2027-01-01
-- 먼저 up6 까지 끝나 있어야 한다
-- 색인만 더하고 저장된 값은 바꾸지 않는다
-- 표를 다시 만들지 않는 방식으로만 실행하고 그럴 수 없으면 오류로 멈춘다
-- 끝나지 않은 작업이 표를 쓰고 있으면 기다리므로 서버를 멈춘 뒤 실행한다
-- 같은 이름의 색인이 있으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'treatments'
    AND index_name = 'idx_treatments_institution_date') = 0,
    'ALTER TABLE treatments ADD INDEX idx_treatments_institution_date (intt_cd, treatment_date), ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- add_reservation_institution_date_index: 병원별 예약 시각 색인을 만든다
-- ---
-- 더한 날짜 2027-01-01
-- 먼저 up6 까지 끝나 있어야 한다
-- 색인만 더하고 저장된 값은 바꾸지 않는다
-- 표를 다시 만들지 않는 방식으로만 실행하고 그럴 수 없으면 오류로 멈춘다
-- 끝나지 않은 작업이 표를 쓰고 있으면 기다리므로 서버를 멈춘 뒤 실행한다
-- 같은 이름의 색인이 있으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'reservation'
    AND index_name = 'idx_reservation_institution_date') = 0,
    'ALTER TABLE reservation ADD INDEX idx_reservation_institution_date (intt_cd, reservation_datetime), ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
