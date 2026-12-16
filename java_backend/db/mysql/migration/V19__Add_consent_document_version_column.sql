-- =====================================================================================
-- 전자동의서 확정 문서 버전 칸 추가
-- 프로젝트: Health_mr
-- 설명: 동의서가 가리키는 문서의 버전 번호를 함께 저장한다 정정이 겹쳐도 올바른 문서를 읽기 위해서이다
-- =====================================================================================

-- =====================================================================================
-- 1. 문서 버전 칸 추가
-- 설명: 이미 칸이 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

SET @column_exists = (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'consent_instances' AND column_name = 'document_version'
);
SET @ddl = IF(@column_exists = 0,
    'ALTER TABLE consent_instances ADD COLUMN document_version INT NULL COMMENT ''확정 문서 버전 번호''',
    'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
