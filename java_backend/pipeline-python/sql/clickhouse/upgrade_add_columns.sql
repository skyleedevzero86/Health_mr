-- 이미 만들어진 집계 표에 나중에 생긴 칸을 더하는 문장
-- 표를 만드는 파일이 모두 끝난 뒤에 실행되도록 이름이 가장 뒤에 온다
-- 칸이 없을 때만 더한다
ALTER TABLE analytics_treatment_daily ADD COLUMN IF NOT EXISTS intt_cd String DEFAULT '';
ALTER TABLE analytics_payment_daily ADD COLUMN IF NOT EXISTS intt_cd String DEFAULT '';
ALTER TABLE analytics_treatment_daily ADD COLUMN IF NOT EXISTS patient_digest String DEFAULT '';
