-- =====================================================================================
-- 환자 주민번호 인덱스 값에 중복 금지 걸기
-- 프로젝트: Health_mr
-- 설명: 같은 주민번호의 환자가 두 번 저장되지 않도록 DB가 마지막에 막는다
--       실행 전에 같은 값이 두 줄 이상 있는지 먼저 확인한다 하나라도 있으면 이 파일은 실패한다
--       값이 비어 있는 줄은 이 제약이 막지 못한다
--       이미 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

-- =====================================================================================
-- 1. 중복 금지 인덱스 만들기
-- 설명: 표를 다시 만들어야 하는 경우에는 조용히 진행하지 않고 실행을 거부하도록 방식을 지정했다
-- =====================================================================================

SET @index_exists = (
    SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'patient' AND index_name = 'uk_patient_rrn_hmac'
);
SET @ddl = IF(@index_exists = 0,
    'ALTER TABLE patient ADD UNIQUE INDEX uk_patient_rrn_hmac (rrn_hmac), ALGORITHM = INPLACE, LOCK = NONE',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
