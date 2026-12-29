from __future__ import annotations

import json
from datetime import timedelta

from airflow import DAG
from airflow.models.param import Param

from pipeline_target import ALERTS, FIRST_RUN, REBUILD_AT_ONCE, run_rebuild, run_rebuild_months

DEFAULTS = {
    "owner": "emr",
    "depends_on_past": False,
    "retries": 2,
    "retry_delay": timedelta(seconds=10),
    **ALERTS["task"],
}
OPTIONS = {"schedule": None, "start_date": FIRST_RUN, "catchup": False, "max_active_runs": 1, "default_args": DEFAULTS}
NUMBER = "{{ ti.xcom_pull(task_ids='plan_rebuild')[0]['REBUILD_RESULT'] }}"

with DAG(
    dag_id="payment_rebuild",
    description="수납 통계를 달마다 다시 계산하고 원본과 맞을 때만 한 번에 전환",
    tags=["emr", "statistics", "backfill"],
    **OPTIONS,
    **ALERTS["dag"],
) as rebuild:
    planned = run_rebuild("plan_rebuild", "plan", output_processor=json.loads)
    months = run_rebuild_months(
        "rebuild_month", max_active_tis_per_dagrun=REBUILD_AT_ONCE, map_index_template="{{ task.env['REBUILD_MONTH'] }}"
    ).expand(env=planned.output)
    planned >> months >> run_rebuild("switch_result", f"switch --result {NUMBER}")

with DAG(
    dag_id="payment_rollback",
    description="수납 통계를 마지막 전환의 앞 결과로 되돌리기",
    params={"to": Param(None, type=["null", "integer"], title="되돌릴 결과 번호. 비우면 마지막 전환의 앞 결과")},
    tags=["emr", "statistics", "backfill"],
    **OPTIONS,
    **ALERTS["dag"],
) as back:
    run_rebuild("rollback_result", "rollback {{ '--to %d' % params.to if params.to else '' }}")
