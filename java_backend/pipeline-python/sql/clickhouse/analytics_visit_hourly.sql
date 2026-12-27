-- 접수 시간별 집계
-- 접수한 날짜와 시각마다 진료과와 의사별로 건수와 시간 합계를 모은다
-- 환자 이름과 환자 번호는 담지 않는다
CREATE TABLE IF NOT EXISTS analytics_visit_hourly
(
    -- 접수한 날짜
    metric_date Date,
    -- 접수한 시각의 시
    metric_hour UInt8,
    -- 병원 코드
    intt_cd String,
    -- 진료과 이름
    department_name String,
    -- 담당 의사 번호이고 담당의가 없으면 0
    doctor_id UInt64,
    -- 담당 의사 이름
    doctor_name String,
    -- 접수 건수
    received UInt64,
    -- 진료를 마친 건수
    completed UInt64,
    -- 취소한 건수
    cancelled UInt64,
    -- 접수부터 진료 시작까지 걸린 초를 더한 값
    wait_seconds UInt64,
    -- 대기 시간을 잴 수 있는 건수
    waited UInt64,
    -- 진료 시작부터 끝까지 걸린 초를 더한 값
    treatment_seconds UInt64,
    -- 진료 시간을 잴 수 있는 건수
    treated UInt64
)
ENGINE = MergeTree
PARTITION BY metric_date
ORDER BY (intt_cd, metric_date, metric_hour, department_name, doctor_id);
