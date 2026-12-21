-- =====================================================================================
-- 중복 금지 걸기
-- 프로젝트: Health_mr
-- 설명: 현재 코드가 기대하는 중복 금지 가운데 예전 DB 와 L5 표에 없는 것을 건다
--       같은 이름이 이미 있으면 넘어간다
--       이미 중복된 줄이 있으면 중복 금지 추가가 실패해서 이 파일도 멈춘다 그때는 중복 줄을 사람이 먼저 확인한다
--       기존 줄은 지우거나 고치지 않는다
-- =====================================================================================

-- 1. board_like UK4mlrb4fl1gy2ceeapelkgeqmr
SET @idx_exists = (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'board_like' AND index_name = 'UK4mlrb4fl1gy2ceeapelkgeqmr');
SET @ddl = IF(@idx_exists = 0, 'ALTER TABLE `board_like` ADD CONSTRAINT `UK4mlrb4fl1gy2ceeapelkgeqmr` UNIQUE (board_id, user_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2. board_view UK50oibx5esnlobqdepg81bmgmh
SET @idx_exists = (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'board_view' AND index_name = 'UK50oibx5esnlobqdepg81bmgmh');
SET @ddl = IF(@idx_exists = 0, 'ALTER TABLE `board_view` ADD CONSTRAINT `UK50oibx5esnlobqdepg81bmgmh` UNIQUE (board_id, user_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3. check_in uk_checkin_patient_day_dept
SET @idx_exists = (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'check_in' AND index_name = 'uk_checkin_patient_day_dept');
SET @ddl = IF(@idx_exists = 0, 'ALTER TABLE `check_in` ADD CONSTRAINT `uk_checkin_patient_day_dept` UNIQUE (patient_no, checkin_day, department_id, dup_slot)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 4. disability UKev4jfwp00uck7rf03n9lhlois
SET @idx_exists = (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'disability' AND index_name = 'UKev4jfwp00uck7rf03n9lhlois');
SET @ddl = IF(@idx_exists = 0, 'ALTER TABLE `disability` ADD CONSTRAINT `UKev4jfwp00uck7rf03n9lhlois` UNIQUE (patient_no)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 5. equipment_integration UKt4kyo5c2xssyde9v25e0qgur1
SET @idx_exists = (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'equipment_integration' AND index_name = 'UKt4kyo5c2xssyde9v25e0qgur1');
SET @ddl = IF(@idx_exists = 0, 'ALTER TABLE `equipment_integration` ADD CONSTRAINT `UKt4kyo5c2xssyde9v25e0qgur1` UNIQUE (equipment_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 6. holiday UKiisa3bs26eq2s7u0w4banjopt
SET @idx_exists = (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'holiday' AND index_name = 'UKiisa3bs26eq2s7u0w4banjopt');
SET @ddl = IF(@idx_exists = 0, 'ALTER TABLE `holiday` ADD CONSTRAINT `UKiisa3bs26eq2s7u0w4banjopt` UNIQUE (holiday_date)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 7. payment UKpnmu5jywov1b5r3qo2nnsj6jb
SET @idx_exists = (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'payment' AND index_name = 'UKpnmu5jywov1b5r3qo2nnsj6jb');
SET @ddl = IF(@idx_exists = 0, 'ALTER TABLE `payment` ADD CONSTRAINT `UKpnmu5jywov1b5r3qo2nnsj6jb` UNIQUE (treatment_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 8. treatments UKeermxfdrqp5ncf2qmpmvxmheo
SET @idx_exists = (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'treatments' AND index_name = 'UKeermxfdrqp5ncf2qmpmvxmheo');
SET @ddl = IF(@idx_exists = 0, 'ALTER TABLE `treatments` ADD CONSTRAINT `UKeermxfdrqp5ncf2qmpmvxmheo` UNIQUE (check_in_id)', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
