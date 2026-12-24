-- =====================================================================================
-- 접수의 예약 번호가 실제 예약만 가리키게 하기
-- 프로젝트: Health_mr
-- 설명: 없는 예약 번호가 접수에 적히지 않도록 접수 표와 예약 표를 묶는다
--       접수가 가리키는 예약은 지울 수 없다
--       이미 묶여 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

SET @key_exists = (
    SELECT COUNT(*)
    FROM information_schema.TABLE_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE()
      AND TABLE_NAME = 'check_in'
      AND CONSTRAINT_NAME = 'fk_check_in_reservation'
);

SET @add_key = IF(
    @key_exists = 0,
    'ALTER TABLE check_in ADD CONSTRAINT fk_check_in_reservation FOREIGN KEY (reservation_id) REFERENCES reservation (reservation_id)',
    'SELECT 1'
);

PREPARE add_key_statement FROM @add_key;
EXECUTE add_key_statement;
DEALLOCATE PREPARE add_key_statement;
