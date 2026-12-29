from __future__ import annotations

from datetime import timedelta

from airflow import DAG
from airflow.models.param import Param

from common.airflow_alerts import target_date
from pipeline_target import ALERTS, FIRST_RUN, every, run_job, run_sync

TARGET_DATE = "--target-date {{ target_date(params, dag_run, data_interval_end, logical_date) }}"
FULL = "{{ '--full' if params.full else '' }}"
WAIT = "--wait-seconds 300 --busy-exit-code 1"

with DAG(
    dag_id="emr_daily_etl",
    default_args={
        "owner": "emr",
        "depends_on_past": False,
        "retries": 2,
        "retry_delay": timedelta(seconds=30),
        **ALERTS["task"],
    },
    description="매일 새벽 통계 반영과 조회 기록 적재와 전날 자료의 병원별 대조",
    schedule=every("0 4 * * *"),
    start_date=FIRST_RUN,
    catchup=False,
    max_active_runs=1,
    **ALERTS["dag"],
    params={
        "target_date": Param(
            None, type=["null", "string"], format="date", pattern=r"^\d{4}-\d{2}-\d{2}$", title="대조할 날짜"
        ),
        "full": Param(False, type="boolean", title="전체 기간을 다시 대조"),
    },
    user_defined_macros={"target_date": target_date},
    tags=["emr", "etl", "clickhouse"],
) as dag:
    check_connection = run_sync("check_connection", "--check-only")
    load_clinical = run_sync("load_clinical_statistics", f"--part clinical {WAIT} {FULL}")
    load_payment = run_sync("load_payment_statistics", f"--part payment {WAIT} {FULL}")
    extract_read_audit = run_job("extract_read_audit_daily", "extract_read_audit_daily.py", TARGET_DATE)
    load_read_audit = run_job(
        "load_read_audit_daily", "load_clickhouse.py", f"--dataset read_audit_daily {TARGET_DATE}"
    )
    validate = run_job("validate_data", "validate_data.py", TARGET_DATE)

    check_connection >> load_clinical >> load_payment >> validate
    check_connection >> extract_read_audit >> load_read_audit >> validate
