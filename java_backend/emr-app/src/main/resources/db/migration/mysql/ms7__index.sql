-- =============================================================================
-- index: 병원과 시각으로 찾는 색인
-- -----
-- 목적
-- - 진료와 예약 목록을 병원별로 시각 순서대로 빨리 읽게 한다
-- 대상
-- - MySQL
-- 주의
-- - 새 데이터베이스에서 ms6 다음에 한 번만 실행한다
-- - 이미 쓰는 데이터베이스에는 이 파일 대신 up7 을 실행한다
-- - 되돌릴 때는 db rollback mysql 폴더의 down7 을 실행한다
-- =============================================================================

-- ---
-- treatments_institution_date: 병원별 진료 시각 색인
-- ---
CREATE INDEX idx_treatments_institution_date ON treatments (intt_cd, treatment_date);

-- ---
-- reservation_institution_date: 병원별 예약 시각 색인
-- ---
CREATE INDEX idx_reservation_institution_date ON reservation (intt_cd, reservation_datetime);
