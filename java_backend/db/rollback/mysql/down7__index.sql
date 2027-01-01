-- =============================================================================
-- index: 병원과 시각 색인을 지워 전으로 되돌린다
-- -----
-- 목적
-- - ms7 이나 up7 로 더한 색인 두 개만 지운다
-- 주의
-- - 되돌려야 할 때만 서버를 멈춘 뒤 실행한다
-- - 앱은 이 색인이 없어도 그대로 동작한다
-- =============================================================================

-- ---
-- drop_reservation_institution_date_index: 병원별 예약 시각 색인을 지운다
-- ---
-- 더한 날짜 2027-01-01
-- 색인만 지우고 저장된 값은 바꾸지 않는다
-- 지우면 병원별 목록이 다시 표 전체를 읽는다
-- 색인이 없으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'reservation'
    AND index_name = 'idx_reservation_institution_date') > 0,
    'ALTER TABLE reservation DROP INDEX idx_reservation_institution_date, ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;

-- ---
-- drop_treatments_institution_date_index: 병원별 진료 시각 색인을 지운다
-- ---
-- 더한 날짜 2027-01-01
-- 색인만 지우고 저장된 값은 바꾸지 않는다
-- 지우면 병원별 목록이 다시 표 전체를 읽는다
-- 색인이 없으면 넘어가므로 여러 번 실행해도 결과가 같다
SET @statement := IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'treatments'
    AND index_name = 'idx_treatments_institution_date') > 0,
    'ALTER TABLE treatments DROP INDEX idx_treatments_institution_date, ALGORITHM=INPLACE, LOCK=NONE', 'SELECT 1');
PREPARE migration_statement FROM @statement;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
