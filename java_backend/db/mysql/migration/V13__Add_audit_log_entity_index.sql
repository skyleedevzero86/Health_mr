-- =====================================================================================
-- 조회 기록 대상별 색인 추가
-- 프로젝트: Health_mr
-- 설명: 어떤 환자 정보를 누가 열었는지 대상별로 찾는 조회를 빠르게 한다
-- =====================================================================================

-- =====================================================================================
-- 1. 색인 idx_audit_log_entity_created 추가
-- 설명: 대상 종류와 번호로 찾고 최근 순으로 정렬할 때 쓴다
--       이미 같은 이름의 색인이 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

SET @idx_exists = (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'audit_log'
      AND index_name = 'idx_audit_log_entity_created'
);

SET @ddl = IF(
    @idx_exists = 0,
    'CREATE INDEX idx_audit_log_entity_created ON audit_log (entity_type, entity_id, created_at)',
    'SELECT ''색인 idx_audit_log_entity_created 이 이미 있어 넘어갑니다'' AS message'
);

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================================
-- 결과 확인
-- 설명: 만들어진 색인을 보여 준다
-- =====================================================================================

SELECT index_name, GROUP_CONCAT(column_name ORDER BY seq_in_index) AS columns_in_index
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'audit_log'
  AND index_name IN ('idx_audit_log_entity_created')
GROUP BY index_name;
