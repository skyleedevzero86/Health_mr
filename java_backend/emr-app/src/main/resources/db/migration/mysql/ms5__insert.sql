-- =============================================================================
-- insert: 기본 자료
-- -----
-- 목적
-- - 처음 한 번 필요한 자료를 한 파일에 모은다
-- 대상
-- - MySQL
-- 주의
-- - 새 데이터베이스는 setting create column comment insert select 순서로 실행한다
-- - 이미 반영된 데이터베이스에는 이 묶음을 다시 실행하지 않는다
-- - 구조가 바뀌면 번호를 붙인 새 파일을 만들지 않고 이 묶음 안에서 고친다
-- =============================================================================

-- ---
-- patient_number_counter: 환자 번호 카운터 시작값
-- 이 줄이 없으면 환자를 등록할 수 없다
-- ---
INSERT INTO patient_number_counter (counter_name, current_value, updated_at)
VALUES ('patient', 0, NOW(6));

-- ---
-- statistics_cleanup_gate: 수납 통계 정리 문의 시작값
-- 이 줄이 없으면 수납 통계를 조회할 수 없다
-- ---
INSERT INTO statistics_cleanup_gate (basis, auto_enabled, changed_at)
VALUES ('billed-by-created-date.received-by-transaction-date.v1', 0, NOW(6));
