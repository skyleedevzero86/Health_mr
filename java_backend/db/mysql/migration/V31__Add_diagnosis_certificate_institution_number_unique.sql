-- =====================================================================================
-- 진단서 기관별 번호 유일 제약 더하기
-- 프로젝트: Health_mr
-- 설명: 같은 기관 안에서는 진단서 번호가 겹치지 않도록 기관 코드와 번호를 묶어 막는다
--       이미 있으면 아무것도 하지 않고 넘어간다 여러 번 실행해도 안전하다
--       기존 자료에 같은 기관 같은 번호가 있으면 실패하므로 먼저 사전 검증 파일로 확인한다
--       기관 코드가 비어 있는 줄은 이 제약으로 중복을 막지 못한다 사전 검증에서 따로 센다
--       단독 제약을 지우기 전에 이 제약을 먼저 확보한다
-- =====================================================================================

-- =====================================================================================
-- 1. 기관 코드와 번호를 묶은 유일 제약 더하기
-- =====================================================================================

SET @add_sql = (
    SELECT IF(
        EXISTS (SELECT 1 FROM information_schema.statistics
                WHERE table_schema = DATABASE()
                  AND table_name = 'diagnosis_certificate'
                  AND index_name = 'uk_diagnosis_certificate_institution_number'),
        'SELECT 1',
        'ALTER TABLE diagnosis_certificate ADD CONSTRAINT uk_diagnosis_certificate_institution_number UNIQUE (intt_cd, certificate_number)')
);

PREPARE add_stmt FROM @add_sql;
EXECUTE add_stmt;
DEALLOCATE PREPARE add_stmt;
