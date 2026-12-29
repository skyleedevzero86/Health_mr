from __future__ import annotations

from datetime import timedelta

import pendulum
from airflow.operators.bash import BashOperator

from common.airflow_alerts import REPORT_TEMPLATE, callbacks
from common.job_report import REPORT_PATH

PIPELINE_ROOT = "/opt/pipeline"
SOURCE_DATABASE = "health_mr_airflow_test"
TARGET_DATABASE = "health_mr_airflow_test"
SETTINGS_FILE_KEYS = ("MYSQL_USERNAME", "MYSQL_PASSWORD", "ANALYTICS_PATIENT_KEY_SECRET")

AUTO_RUN = False
REBUILD_AT_ONCE = 2
KOREA = pendulum.timezone("Asia/Seoul")
FIRST_RUN = pendulum.datetime(2026, 12, 1, tz=KOREA)
BUSY = 99
ALERTS = callbacks(
    "시험 DB" if SOURCE_DATABASE.endswith("_test") else "업무 DB", f"{SOURCE_DATABASE}>{TARGET_DATABASE}"
)


def every(cron: str) -> str | None:
    return cron if AUTO_RUN else None


def job_command(script: str, arguments: str) -> str:
    hidden = " ".join(f"-u {name}" for name in SETTINGS_FILE_KEYS)
    databases = f"MYSQL_DATABASE={SOURCE_DATABASE} CLICKHOUSE_DATABASE={TARGET_DATABASE} {REPORT_PATH}='{REPORT_TEMPLATE}'"
    return f"exec env {hidden} {databases} python {PIPELINE_ROOT}/jobs/{script} {arguments}".rstrip()


def run_job(task_id: str, script: str, arguments: str = "", **options) -> BashOperator:
    return BashOperator(
        task_id=task_id,
        bash_command=job_command(script, arguments),
        cwd=PIPELINE_ROOT,
        skip_on_exit_code=BUSY,
        **options,
    )


def run_sync(task_id: str, arguments: str, **options) -> BashOperator:
    databases = f"--source-database {SOURCE_DATABASE} --target-database {TARGET_DATABASE}"
    options.setdefault("execution_timeout", timedelta(minutes=20))
    return run_job(task_id, "sync_statistics.py", f"{databases} {arguments}", **options)


def rebuild_arguments(command: str) -> str:
    name, _, rest = command.partition(" ")
    return f"{name} --source-database {SOURCE_DATABASE} --target-database {TARGET_DATABASE} {rest}".rstrip()


def run_rebuild(task_id: str, command: str, **options) -> BashOperator:
    options.setdefault("execution_timeout", timedelta(minutes=20))
    return run_job(task_id, "rebuild_payment.py", rebuild_arguments(command), **options)


def run_rebuild_months(task_id: str, **options):
    return BashOperator.partial(
        task_id=task_id,
        bash_command=job_command(
            "rebuild_payment.py", rebuild_arguments('month --result "$REBUILD_RESULT" --month "$REBUILD_MONTH"')
        ),
        cwd=PIPELINE_ROOT,
        append_env=True,
        execution_timeout=timedelta(minutes=20),
        **options,
    )
