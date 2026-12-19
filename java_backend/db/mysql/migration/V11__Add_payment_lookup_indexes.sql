-- =====================================================================================
-- 수납 조회용 색인 추가
-- 프로젝트: Health_mr
-- 설명: 날짜나 상태로 수납을 찾는 조회가 표 전체를 읽지 않게 한다
-- =====================================================================================

-- =====================================================================================
-- 1. 색인 idx_payment_payment_date 추가
-- 설명: 날짜 범위로 수납을 찾을 때 쓴다
--       이미 같은 이름의 색인이 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

SET @idx_exists = (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'payment'
      AND index_name = 'idx_payment_payment_date'
);

SET @ddl = IF(
    @idx_exists = 0,
    'CREATE INDEX idx_payment_payment_date ON payment (payment_date)',
    'SELECT ''색인 idx_payment_payment_date 이 이미 있어 넘어갑니다'' AS message'
);

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================================
-- 2. 색인 idx_payment_status_date 추가
-- 설명: 상태와 날짜로 미납 수납을 찾을 때 쓴다
--       이미 같은 이름의 색인이 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

SET @idx_exists = (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'payment'
      AND index_name = 'idx_payment_status_date'
);

SET @ddl = IF(
    @idx_exists = 0,
    'CREATE INDEX idx_payment_status_date ON payment (payment_status, payment_date)',
    'SELECT ''색인 idx_payment_status_date 이 이미 있어 넘어갑니다'' AS message'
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
  AND table_name = 'payment'
  AND index_name IN ('idx_payment_payment_date','idx_payment_status_date')
GROUP BY index_name;
