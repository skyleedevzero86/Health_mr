-- 의사 근무 일별 집계
-- 출근한 날마다 의사별로 첫 출근과 마지막 출근과 퇴근 시각을 적는다
CREATE TABLE IF NOT EXISTS analytics_doctor_work_daily
(
    -- 출근한 날짜
    metric_date Date,
    -- 병원 코드
    intt_cd String,
    -- 의사 번호
    doctor_id UInt64,
    -- 의사 이름
    doctor_name String,
    -- 그날 첫 출근 시각
    first_started DateTime('Asia/Seoul'),
    -- 그날 마지막 출근 시각
    last_started DateTime('Asia/Seoul'),
    -- 마지막 출근 뒤 하루 안에 처음 퇴근한 시각이고 퇴근 전이면 비어 있다
    finished Nullable(DateTime('Asia/Seoul'))
)
ENGINE = MergeTree
PARTITION BY metric_date
ORDER BY (intt_cd, metric_date, doctor_id);
