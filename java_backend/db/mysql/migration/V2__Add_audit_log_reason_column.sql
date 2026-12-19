-- =====================================================================================
-- 환자 조회 기록에 조회 사유 칸 추가
-- 프로젝트: Health_mr
-- 설명: 누가 환자 정보를 열어 봤는지 남기는 기록표에 사유를 적는 칸을 더한다
-- =====================================================================================

-- =====================================================================================
-- 1. 조회 사유 칸 추가
-- 설명: 사유 입력은 선택이라 비워 둘 수 있다
--       글자 수는 200자까지이며 넘으면 화면에서 오류가 난다
--       이미 칸이 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

SET @col_exists = (
    SELECT COUNT(*)
    FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'audit_log'
      AND column_name = 'reason'
);

SET @ddl = IF(
    @col_exists = 0,
    'ALTER TABLE audit_log ADD COLUMN reason VARCHAR(200) NULL COMMENT ''조회 사유 선택 입력'' AFTER outcome',
    'SELECT ''조회 사유 칸이 이미 있어 넘어갑니다'' AS message'
);

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================================
-- 2. 결과 확인
-- 설명: 칸이 만들어졌는지 한 줄로 보여 준다
-- =====================================================================================

SELECT column_name, data_type, character_maximum_length, is_nullable, column_comment
FROM information_schema.columns
WHERE table_schema = DATABASE()
  AND table_name = 'audit_log'
  AND column_name = 'reason';
