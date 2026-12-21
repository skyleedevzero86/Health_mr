-- 이미 만들어진 집계 표에 기관 코드 칸을 더하는 문장
-- 실행 전에 적재 작업이 기관 코드를 채우도록 고쳐졌는지 먼저 확인한다
-- 칸이 없을 때만 더한다
ALTER TABLE analytics_treatment_daily ADD COLUMN IF NOT EXISTS intt_cd String DEFAULT '';
ALTER TABLE analytics_payment_daily ADD COLUMN IF NOT EXISTS intt_cd String DEFAULT '';
