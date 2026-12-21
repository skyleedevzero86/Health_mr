-- =====================================================================================
-- 게시글 종료일 칸 더하기
-- 프로젝트: Health_mr
-- 설명: 공지가 언제까지 보여야 하는지 적는 종료일 칸을 게시글 표에 더한다
--       비어 있으면 종료일이 없는 글이다
--       이미 칸이 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

SET @column_exists = (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'board'
      AND COLUMN_NAME = 'end_date'
);

SET @add_column = IF(
    @column_exists = 0,
    'ALTER TABLE board ADD COLUMN end_date DATE NULL COMMENT ''공지 종료일''',
    'SELECT 1'
);

PREPARE add_column_statement FROM @add_column;
EXECUTE add_column_statement;
DEALLOCATE PREPARE add_column_statement;
