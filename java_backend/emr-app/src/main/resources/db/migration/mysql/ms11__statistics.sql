-- =============================================================================
-- statistics: 통계 적재가 바뀐 자료만 빨리 찾는 색인
-- -----
-- 목적
-- - 1분마다 도는 통계 적재가 표 전체를 읽지 않고 바뀐 날짜와 최근 자료만 읽게 한다
-- 대상
-- - MySQL
-- 주의
-- - 새 데이터베이스에서 ms10 다음에 한 번만 실행한다
-- - 이미 쓰는 데이터베이스에는 이 파일 대신 up11 을 실행한다
-- - 되돌릴 때는 db rollback mysql 폴더의 down11 을 실행한다
-- =============================================================================

-- ---
-- check_in_last_modified_date: 바뀐 접수를 찾는 색인
-- ---
CREATE INDEX idx_check_in_last_modified_date ON check_in (last_modified_date);

-- ---
-- check_in_check_in_date: 접수 시각 색인
-- ---
CREATE INDEX idx_check_in_check_in_date ON check_in (check_in_date);

-- ---
-- treatments_last_modified_date: 바뀐 진료를 찾는 색인
-- ---
CREATE INDEX idx_treatments_last_modified_date ON treatments (last_modified_date);

-- ---
-- treatments_treatment_date: 진료 시각 색인
-- ---
CREATE INDEX idx_treatments_treatment_date ON treatments (treatment_date);

-- ---
-- reservation_last_modified_date: 바뀐 예약을 찾는 색인
-- ---
CREATE INDEX idx_reservation_last_modified_date ON reservation (last_modified_date);

-- ---
-- prescription_last_modified_date: 바뀐 처방을 찾는 색인
-- ---
CREATE INDEX idx_prescription_last_modified_date ON prescription (last_modified_date);

-- ---
-- examination_result_last_modified_date: 바뀐 검사 결과를 찾는 색인
-- ---
CREATE INDEX idx_examination_result_last_modified_date ON examination_result (last_modified_date);

-- ---
-- examination_result_cancelled_at: 취소한 검사 결과를 찾는 색인
-- ---
CREATE INDEX idx_examination_result_cancelled_at ON examination_result (cancelled_at);

-- ---
-- payment_last_modified_date: 바뀐 수납을 찾는 색인
-- ---
CREATE INDEX idx_payment_last_modified_date ON payment (last_modified_date);
