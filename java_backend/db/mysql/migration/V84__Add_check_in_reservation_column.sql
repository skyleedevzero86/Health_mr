-- =====================================================================================
-- 접수에 예약 번호 칸 더하기
-- 프로젝트: Health_mr
-- 설명: 접수가 어느 예약으로 온 것인지 적는 칸을 접수 표에 더한다
--       날짜와 진료과로 짐작하면 다른 예약이 완료될 수 있어서 번호를 직접 적는다
--       예약 없이 온 접수는 비워 둔다
--       이미 있는 접수는 짐작해서 채우지 않고 비워 둔다
--       취소하지 않은 접수는 예약 하나에 하나만 있을 수 있다
--       이미 칸이나 색인이 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

SET @column_exists = (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'check_in'
      AND COLUMN_NAME = 'reservation_id'
);

SET @add_column = IF(
    @column_exists = 0,
    'ALTER TABLE check_in ADD COLUMN reservation_id BIGINT NULL COMMENT ''예약 번호 예약 없이 온 접수는 비워 둔다''',
    'SELECT 1'
);

PREPARE add_column_statement FROM @add_column;
EXECUTE add_column_statement;
DEALLOCATE PREPARE add_column_statement;

SET @index_exists = (
    SELECT COUNT(*)
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'check_in'
      AND INDEX_NAME = 'uk_checkin_reservation'
);

SET @add_index = IF(
    @index_exists = 0,
    'ALTER TABLE check_in ADD UNIQUE KEY uk_checkin_reservation (reservation_id, dup_slot)',
    'SELECT 1'
);

PREPARE add_index_statement FROM @add_index;
EXECUTE add_index_statement;
DEALLOCATE PREPARE add_index_statement;
