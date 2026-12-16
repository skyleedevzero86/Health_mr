-- =====================================================================================
-- 환자 주민번호 인덱스 값에 중복 금지 걸기
-- 프로젝트: Health_mr
-- 설명: 같은 주민번호의 환자가 두 번 저장되지 않도록 DB가 마지막에 막는다
--       실행 전에 같은 값이 두 줄 이상 있는지 먼저 확인한다 하나라도 있으면 이 파일은 실패한다
--       값이 비어 있는 줄은 이 제약이 막지 못한다
--       같은 이름의 인덱스가 이미 있고 모양이 맞으면 아무것도 하지 않고 넘어간다
--       같은 이름인데 모양이 다르면 넘어가지 않고 실패한다
-- =====================================================================================

-- =====================================================================================
-- 1. 같은 이름의 인덱스 모양 확인
-- 설명: 맞는 모양은 중복 금지이고 rrn_hmac 한 열만 첫 번째 자리에 앞부분 자르기 없이 들어 있는 것이다
-- =====================================================================================

SET @index_columns = (
    SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'patient' AND index_name = 'uk_patient_rrn_hmac'
);
SET @index_matches = (
    SELECT COUNT(*) FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'patient' AND index_name = 'uk_patient_rrn_hmac'
      AND non_unique = 0 AND column_name = 'rrn_hmac' AND seq_in_index = 1 AND sub_part IS NULL
);

-- =====================================================================================
-- 2. 중복 금지 인덱스 만들기
-- 설명: 없으면 만든다 맞는 모양이면 넘어간다
--       모양이 다르면 같은 이름으로 다시 만들려고 해서 이름 중복 오류로 멈춘다
--       표를 다시 만들어야 하는 경우에는 조용히 진행하지 않고 실행을 거부하도록 방식을 지정했다
-- =====================================================================================

SET @ddl = IF(@index_columns = 1 AND @index_matches = 1,
    'SELECT 1',
    'ALTER TABLE patient ADD UNIQUE INDEX uk_patient_rrn_hmac (rrn_hmac), ALGORITHM = INPLACE, LOCK = NONE');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
