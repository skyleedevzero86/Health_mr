-- =====================================================================================
-- 진료 호출 시각 칸 더하기
-- 프로젝트: Health_mr
-- 설명: 대기 중인 환자를 호출한 시각을 적는 칸을 진료 표에 더한다
--       비어 있으면 아직 호출하지 않은 진료다
--       이미 칸이 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

SET @column_exists = (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'treatments'
      AND COLUMN_NAME = 'called_at'
);

SET @add_column = IF(
    @column_exists = 0,
    'ALTER TABLE treatments ADD COLUMN called_at DATETIME(6) NULL COMMENT ''환자 호출 시각''',
    'SELECT 1'
);

PREPARE add_column_statement FROM @add_column;
EXECUTE add_column_statement;
DEALLOCATE PREPARE add_column_statement;
