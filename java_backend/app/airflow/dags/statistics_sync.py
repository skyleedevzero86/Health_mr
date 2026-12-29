from __future__ import annotations

from datetime import timedelta

from airflow import DAG

from pipeline_target import ALERTS, BUSY, FIRST_RUN, every, run_sync

with DAG(
    dag_id="statistics_sync",
    default_args={
        "owner": "emr",
        "depends_on_past": False,
        "retries": 1,
        "retry_delay": timedelta(seconds=10),
        **ALERTS["task"],
    },
    description="최근 31일과 바뀐 지난 날짜의 통계를 1분마다 ClickHouse 에 반영",
    schedule=every("* * * * *"),
    start_date=FIRST_RUN,
    catchup=False,
    max_active_runs=1,
    **ALERTS["dag"],
    tags=["emr", "statistics", "clickhouse"],
) as dag:
    check_connection = run_sync("check_connection", "--check-only")
    load_clinical = run_sync("load_clinical_statistics", f"--part clinical --busy-exit-code {BUSY}")
    load_payment = run_sync("load_payment_statistics", f"--part payment --busy-exit-code {BUSY}")

    check_connection >> load_clinical >> load_payment
