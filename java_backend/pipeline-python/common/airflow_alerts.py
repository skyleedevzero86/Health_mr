from __future__ import annotations

import logging
import os
import re
from datetime import datetime, timedelta, timezone
from pathlib import Path

from common.alerts import KOREA, WHOLE_RUN, AlertBook, Event, quietly, total_counts
from common.job_report import COUNTS, KILLED, TIMEOUT, UNKNOWN, read_report

logger = logging.getLogger("airflow.task")

DIRECTORY = Path(os.environ.get("AIRFLOW_HOME", "/opt/airflow")) / "logs" / "pipeline-alerts"
REPORT_TEMPLATE = (
    f"{DIRECTORY.as_posix()}/reports/{{{{ dag.dag_id }}}}/{{{{ dag_run.id }}}}/{{{{ task.task_id }}}}{{{{ '-%s' % ti.map_index if ti.map_index >= 0 else '' }}}}.{{{{ ti.try_number }}}}.json"
)
KILLED_CODES = (-9, -15, 137, 143)


def target_date(params, dag_run, data_interval_end, logical_date) -> str:
    chosen = params.get("target_date")
    if chosen:
        return str(chosen)
    moment = data_interval_end if dag_run.run_type == "scheduled" else logical_date
    return (moment.astimezone(KOREA).date() - timedelta(days=1)).isoformat()


def date_of(context: dict) -> str:
    return target_date(context["params"], context["dag_run"], context["data_interval_end"], context["logical_date"])


def report_name(instance) -> str:
    return instance.task_id if instance.map_index < 0 else f"{instance.task_id}-{instance.map_index}"


def report_path(dag_id: str, run_number: int, name: str, tried: int) -> Path:
    return DIRECTORY / "reports" / dag_id / str(run_number) / f"{name}.{tried}.json"


def error_type(report: dict, error) -> str:
    if report.get("error_type"):
        return report["error_type"]
    if type(error).__name__ in ("AirflowTaskTimeout", "TaskDeferralTimeout"):
        return TIMEOUT
    found = re.search(r"exit code (-?\d+)", str(error or ""))
    if found and int(found.group(1)) in KILLED_CODES:
        return KILLED
    return UNKNOWN


def task_event(context: dict, environment: str, place: str) -> Event:
    instance, run = context["task_instance"], context["dag_run"]
    tried = max(int(instance.try_number), 1)
    report = read_report(report_path(instance.dag_id, run.id, report_name(instance), tried))
    retries = int(instance.task.retries)
    earlier = max(int(instance.max_tries) - retries, 0)
    ended = instance.end_date or datetime.now(timezone.utc)
    seconds = (ended - instance.start_date).total_seconds() if instance.start_date else None
    return Event(
        scope=instance.dag_id,
        task=instance.task_id,
        run_id=run.run_id,
        environment=environment,
        place=place,
        target_date=date_of(context),
        at=ended,
        error_type=error_type(report, context.get("exception")),
        tried=max(tried - earlier, 1),
        allowed_tries=retries + 1,
        seconds=seconds,
        **{name: report.get(name) for name in COUNTS},
    )


def run_event(context: dict, environment: str, place: str) -> Event:
    run = context["dag_run"]
    instances = run.get_task_instances()
    reports = [
        read_report(report_path(run.dag_id, run.id, report_name(each), max(int(each.try_number), 1))) for each in instances
    ]
    totals = total_counts({report_name(each): report for each, report in zip(instances, reports)})
    failed = [report for each, report in zip(instances, reports) if str(each.state) == "failed"]
    kinds = {report.get("error_type", UNKNOWN) for report in failed}
    unsuccessful = {each.task_id for each in instances if str(each.state) != "success"}
    succeeded = {each.task_id for each in instances} - unsuccessful
    if instances and not unsuccessful:
        succeeded.add(WHOLE_RUN)
    ended = run.end_date or datetime.now(timezone.utc)
    reason = TIMEOUT if context.get("reason") == "timed_out" else None
    return Event(
        scope=run.dag_id,
        task=WHOLE_RUN,
        run_id=run.run_id,
        environment=environment,
        place=place,
        target_date=date_of(context),
        at=ended,
        error_type=reason or (kinds.pop() if len(kinds) == 1 else UNKNOWN),
        seconds=(ended - run.start_date).total_seconds() if run.start_date else None,
        succeeded=frozenset(succeeded),
        unfinished=frozenset(each.task_id for each in instances if str(each.state) not in ("success", "failed")),
        **totals,
    )


def callbacks(environment: str, place: str) -> dict:
    def tell(name: str, build, act) -> None:
        result = quietly(lambda: act(AlertBook(DIRECTORY), build()))
        logger.info("알림 처리: 종류=%s, 결과=%s", name, result)

    def task_retrying(context: dict) -> None:
        tell("재시도", lambda: task_event(context, environment, place), AlertBook.retrying)

    def task_failed(context: dict) -> None:
        tell("단계 최종 실패", lambda: task_event(context, environment, place), AlertBook.failed)

    def run_failed(context: dict) -> None:
        tell("실행 최종 실패", lambda: run_event(context, environment, place), AlertBook.failed)

    def run_succeeded(context: dict) -> None:
        tell("정상 종료", lambda: run_event(context, environment, place), AlertBook.recovered)

    return {
        "task": {"on_retry_callback": task_retrying, "on_failure_callback": task_failed},
        "dag": {"on_failure_callback": run_failed, "on_success_callback": run_succeeded},
    }
