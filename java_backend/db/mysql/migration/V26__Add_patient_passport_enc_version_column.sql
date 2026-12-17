-- =====================================================================================
-- 환자 여권번호 암호화 형식 열 추가
-- 프로젝트: Health_mr
-- 설명: 여권번호가 암호화되었는지 구분하는 열이다
--       비어 있으면 아직 암호화하지 않은 값이고 1이면 현재 암호화 형식이다
--       앱이 저장할 때 여권번호와 같은 문장에서 함께 채운다
--       이미 열이 있으면 아무것도 하지 않는다
-- =====================================================================================

SET @version_column = (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'patient' AND column_name = 'passport_enc_version'
);
SET @ddl = IF(@version_column = 1,
    'SELECT 1',
    'ALTER TABLE patient ADD COLUMN passport_enc_version TINYINT NULL COMMENT ''여권번호 암호화 형식 비어 있으면 평문 1이면 현재 형식'', ALGORITHM = INSTANT');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
