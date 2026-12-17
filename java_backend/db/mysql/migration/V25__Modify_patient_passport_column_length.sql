-- =====================================================================================
-- 환자 여권번호 열 길이 늘리기
-- 프로젝트: Health_mr
-- 설명: 여권번호를 암호문으로 저장하려면 열이 더 길어야 한다
--       입력은 지금처럼 50자까지만 받고 암호문은 최대 240자라서 500자로 넓힌다
--       길이를 바꾸면 표를 복사하므로 실행하는 동안 이 표에 쓰기가 막힌다
--       실행 전에 앱을 모두 내려야 하고 실행 시간은 실제 행 수로 미리 재야 한다
--       이미 500자 이상이면 아무것도 하지 않는다
--       열이 없으면 없는 표를 읽게 해서 멈춘다
-- =====================================================================================

SET @passport_length = (
    SELECT character_maximum_length FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'patient' AND column_name = 'patient_passport'
);
SET @ddl = IF(@passport_length IS NULL,
    'SELECT 1 FROM patient_passport_column_missing',
    IF(@passport_length >= 500,
        'SELECT 1',
        'ALTER TABLE patient MODIFY COLUMN patient_passport VARCHAR(500) NULL, ALGORITHM = COPY, LOCK = SHARED'));
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
