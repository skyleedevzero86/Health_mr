-- =====================================================================================
-- 조회 기록 표에 결과 칸 추가
-- 프로젝트: Health_mr
-- 설명: 예전 DB 의 audit_log 에는 outcome 칸이 없다
--       정규 파일 V2 가 이 칸 뒤에 사유 칸을 넣으므로 V2 보다 먼저 실행한다
--       이미 칸이 있으면 넘어간다
-- =====================================================================================

SET @col_exists = (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'audit_log' AND column_name = 'outcome');
SET @ddl = IF(@col_exists = 0, 'ALTER TABLE audit_log ADD COLUMN outcome VARCHAR(20) NULL COMMENT ''처리 결과'' AFTER user_agent', 'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
