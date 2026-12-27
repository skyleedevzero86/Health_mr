-- 유형별 시간별 집계
-- 진료와 예약과 검사와 처방을 유형과 상태별로 센다
-- 환자 이름과 환자 번호는 담지 않는다
CREATE TABLE IF NOT EXISTS analytics_category_hourly
(
    -- 기준이 되는 날짜
    metric_date Date,
    -- 기준이 되는 시각의 시
    metric_hour UInt8,
    -- 병원 코드
    intt_cd String,
    -- 통계 종류이고 TREATMENT_TYPE RESERVATION EXAMINATION PRESCRIPTION 가운데 하나
    category LowCardinality(String),
    -- 진료 유형이나 예약 상태나 검사 종류나 처방 상태
    type String,
    -- 진료는 진료 상태이고 취소한 검사는 CANCELLED 이고 날짜나 내용을 바꾼 예약은 CHANGED
    state LowCardinality(String),
    -- 건수
    amount UInt64
)
ENGINE = MergeTree
PARTITION BY metric_date
ORDER BY (intt_cd, category, metric_date, metric_hour, type, state);
