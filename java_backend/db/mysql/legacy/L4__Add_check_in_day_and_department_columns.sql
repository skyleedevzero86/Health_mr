-- =====================================================================================
-- 접수 표에 하루 기준 칸과 진료과 칸 추가
-- 프로젝트: Health_mr
-- 설명: 지금 코드는 같은 환자가 같은 날 같은 진료과에 두 번 접수되지 않게 하루 기준 칸을 쓴다
--       예전 DB 에는 이 세 칸이 없다 없으면 더하고 있으면 넘어간다
--       하루 기준 칸은 비어 있는 줄만 접수 시각의 날짜로 채운다 이미 값이 있으면 건드리지 않는다
--       기존 줄의 중복 순번과 진료과 칸은 비워 둔다 그래서 기존 줄에는 하루 한 번 접수 규칙이 걸리지 않는다
--       기존 접수는 모두 지난 날짜라 새 접수와 겹치지 않는다
-- =====================================================================================

-- 1. checkin_day 칸
SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'check_in' AND column_name = 'checkin_day');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE check_in ADD COLUMN checkin_day DATE NULL COMMENT ''접수 날짜''', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2. dup_slot 칸
SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'check_in' AND column_name = 'dup_slot');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE check_in ADD COLUMN dup_slot INT NULL COMMENT ''같은 날 중복 순번''', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 3. department_id 칸
SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'check_in' AND column_name = 'department_id');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE check_in ADD COLUMN department_id BIGINT NULL COMMENT ''진료과 번호''', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 4. 하루 기준 칸 채우기
UPDATE check_in SET checkin_day = DATE(check_in_date) WHERE checkin_day IS NULL AND check_in_date IS NOT NULL;
