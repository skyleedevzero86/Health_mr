-- =====================================================================================
-- 환자 주민번호 인덱스 값에 중복 금지 걸기
-- 프로젝트: Health_mr
-- 설명: 같은 주민번호의 환자가 두 번 저장되지 않도록 DB가 마지막에 막는다
--       인덱스를 새로 만들 때 주민번호는 있는데 인덱스 값이 비어 있는 줄이 있으면 먼저 멈춘다
--       이 줄은 중복 금지로 막지 못하기 때문이다 이 경우 블라인드 인덱스 백필을 먼저 끝내고 다시 실행한다
--       같은 값이 두 줄 이상 있으면 인덱스 추가가 실패해서 이 파일도 실패한다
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
-- 2. 인덱스 값이 비어 있는 줄 확인
-- 설명: 인덱스를 새로 만들 때만 확인한다 이미 맞는 모양이면 다시 실행해도 멈추지 않는다
--       주민번호가 있는데 인덱스 값이 없는 줄이 하나라도 있으면 없는 표를 읽게 해서 멈춘다
--       오류 메시지에 나오는 표 이름이 백필이 먼저 필요하다는 뜻이다
-- =====================================================================================

SET @rows_without_hash = (
    SELECT COUNT(*) FROM patient
    WHERE rrn_hmac IS NULL AND patient_rrn IS NOT NULL AND patient_rrn <> ''
);
SET @hash_check = IF((@index_columns = 1 AND @index_matches = 1) OR @rows_without_hash = 0,
    'SELECT 1',
    'SELECT 1 FROM rrn_hmac_backfill_required_before_v24');
PREPARE stmt FROM @hash_check;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================================
-- 3. 중복 금지 인덱스 만들기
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
