-- 업무 일별 집계
-- 업무를 만든 날과 끝낸 날을 따로 센다
CREATE TABLE IF NOT EXISTS analytics_task_daily
(
    -- 만든 날짜나 끝낸 날짜
    metric_date Date,
    -- 병원 코드
    intt_cd String,
    -- 만든 건수는 CREATED 이고 끝낸 건수는 COMPLETED
    event LowCardinality(String),
    -- 업무 종류
    task_type String,
    -- 지금 업무 상태
    status LowCardinality(String),
    -- 담당 직원 번호이고 담당자가 없으면 0
    assignee_id UInt64,
    -- 담당 직원 이름이고 이 병원에서 일하지 않으면 비어 있다
    assignee_name String,
    -- 건수
    amount UInt64
)
ENGINE = MergeTree
PARTITION BY metric_date
ORDER BY (intt_cd, metric_date, event, task_type, status, assignee_id);
