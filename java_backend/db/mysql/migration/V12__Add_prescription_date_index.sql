-- =====================================================================================
-- 처방 날짜 색인 추가
-- 프로젝트: Health_mr
-- 설명: 날짜로 처방을 찾는 조회가 표 전체를 읽지 않게 한다
-- =====================================================================================

-- =====================================================================================
-- 1. 색인 idx_prescription_prescription_date 추가
-- 설명: 처방 날짜 범위로 찾을 때 쓴다
--       이미 같은 이름의 색인이 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

SET @idx_exists = (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'prescription'
      AND index_name = 'idx_prescription_prescription_date'
);

SET @ddl = IF(
    @idx_exists = 0,
    'CREATE INDEX idx_prescription_prescription_date ON prescription (prescription_date)',
    'SELECT ''색인 idx_prescription_prescription_date 이 이미 있어 넘어갑니다'' AS message'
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
  AND table_name = 'prescription'
  AND index_name IN ('idx_prescription_prescription_date')
GROUP BY index_name;
