-- 직원별 마지막 근태를 빨리 찾도록 색인을 더한다
-- 저장된 근태 기록은 바뀌지 않는다
-- 같은 이름의 색인이 이미 있으면 넘어간다

SET @idx_exists = (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'attendance'
      AND index_name = 'idx_attendance_latest'
);

SET @ddl = IF(
    @idx_exists = 0,
    'CREATE INDEX idx_attendance_latest ON attendance (intt_cd, user_id, attendance_type, attendance_time)',
    'SELECT ''색인 idx_attendance_latest 가 이미 있어 넘어갑니다'' AS message'
);

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
