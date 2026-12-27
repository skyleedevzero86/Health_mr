CREATE TABLE IF NOT EXISTS analytics_treatment_daily
(
    metric_date Date,
    department_name String,
    patient_count UInt64,
    treatment_count UInt64,
    total_medical_fee UInt64,
    unique_patient_state AggregateFunction(uniqExact, String),
    intt_cd String DEFAULT '',
    -- 이 줄에 든 환자 키를 모두 묶어 만든 값이고 환자가 바뀌었는지 견줄 때만 쓴다
    patient_digest String DEFAULT ''
)
ENGINE = MergeTree
PARTITION BY metric_date
ORDER BY (metric_date, department_name);
