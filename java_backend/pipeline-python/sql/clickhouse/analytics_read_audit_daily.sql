-- 조회 기록 일별 집계
-- 직원과 대상 종류별로 하루 조회 건수를 모은다
-- 환자 번호와 대상 값은 담지 않는다
CREATE TABLE IF NOT EXISTS analytics_read_audit_daily
(
    -- 집계 기준 일자
    metric_date Date,
    -- 조회한 직원 번호
    user_id UInt64,
    -- 조회 대상 종류
    entity_type String,
    -- 하루 조회 건수
    read_count UInt64,
    -- 하루 동안 서로 다른 대상 수
    unique_target_count UInt64
)
ENGINE = MergeTree
PARTITION BY metric_date
ORDER BY (metric_date, user_id, entity_type);
