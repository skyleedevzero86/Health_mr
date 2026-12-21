-- =====================================================================================
-- 의료 문서 기관 코드 칸 더하기
-- 프로젝트: Health_mr
-- 설명: 문서가 어느 기관의 것인지 적는 칸을 의료 문서 표에 더한다
--       이 칸이 없으면 다른 기관 사람이 문서 번호만 알아도 읽을 수 있었다
--       칸은 비워 둔 채로 더하고 값은 다음 파일에서 채운다
--       이미 칸이나 색인이 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

SET @column_exists = (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'medical_documents'
      AND COLUMN_NAME = 'intt_cd'
);

SET @add_column = IF(
    @column_exists = 0,
    'ALTER TABLE medical_documents ADD COLUMN intt_cd VARCHAR(10) NULL COMMENT ''기관 코드 비어 있으면 기관을 알 수 없는 문서''',
    'SELECT 1'
);

PREPARE add_column_statement FROM @add_column;
EXECUTE add_column_statement;
DEALLOCATE PREPARE add_column_statement;

SET @index_exists = (
    SELECT COUNT(*)
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'medical_documents'
      AND INDEX_NAME = 'idx_medical_documents_institution'
);

SET @add_index = IF(
    @index_exists = 0,
    'ALTER TABLE medical_documents ADD KEY idx_medical_documents_institution (intt_cd, document_id)',
    'SELECT 1'
);

PREPARE add_index_statement FROM @add_index;
EXECUTE add_index_statement;
DEALLOCATE PREPARE add_index_statement;
