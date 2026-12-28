-- 수납 거래 시간별 집계
-- 실제로 받은 돈과 돌려준 돈을 거래한 날에 센다
-- 환자와 직원과 승인 번호는 담지 않는다
CREATE TABLE IF NOT EXISTS analytics_payment_transaction_hourly
(
    -- 거래한 날이고 날짜를 알 수 없는 건수는 1970년 1월 1일에 모은다
    metric_date Date,
    -- 거래한 시각의 시
    metric_hour UInt8,
    -- 병원 코드
    intt_cd String,
    -- 받음은 COLLECT 돌려줌은 REFUND 이고 0원 완납은 ZERO_PAID 와 ZERO_PAID_UNDATED 이고 거래 기록이 없거나 나중에 짐작해 채운 옛 수납은 RECORD_MISSING
    event LowCardinality(String),
    -- 결제 수단이고 모르면 빈 값
    payment_method LowCardinality(String),
    -- 건수
    transaction_count UInt64,
    -- 받거나 돌려준 금액이고 COLLECT 와 REFUND 가 아니면 0
    amount UInt64
)
ENGINE = MergeTree
PARTITION BY metric_date
ORDER BY (intt_cd, metric_date, metric_hour, event, payment_method);
