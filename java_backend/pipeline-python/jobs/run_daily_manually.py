from __future__ import annotations

import argparse
import logging
import os
import subprocess
import sys
import tempfile
import time
from datetime import date, datetime, timedelta, timezone
from pathlib import Path

PROJECT_ROOT = Path(__file__).resolve().parents[1]
if str(PROJECT_ROOT) not in sys.path:
    sys.path.append(str(PROJECT_ROOT))

from common.alerts import MANUAL, AlertBook, Event, quietly, total_counts
from common.config import BASE_DIR
from common.job_report import COUNTS, KILLED, REPORT_PATH, UNKNOWN, read_report

JOBS = Path(__file__).resolve().parent
KOREA = timezone(timedelta(hours=9))
STEPS = (
    "check_connection",
    "load_clinical_statistics",
    "load_payment_statistics",
    "extract_read_audit_daily",
    "load_read_audit_daily",
    "validate_data",
)


def environment_name(database: str) -> str:
    return "시험 DB" if database.endswith("_test") else "업무 DB"


def yesterday(now: datetime) -> str:
    return (now.astimezone(KOREA).date() - timedelta(days=1)).isoformat()


def build_commands(source: str, target: str, target_date: str, full: bool) -> dict[str, list[str]]:
    sync = ["sync_statistics.py", "--source-database", source, "--target-database", target]
    load = ["--wait-seconds", "300", "--busy-exit-code", "1", *(["--full"] if full else [])]
    day = ["--target-date", target_date]
    return {
        "check_connection": [*sync, "--check-only"],
        "load_clinical_statistics": [*sync, "--part", "clinical", *load],
        "load_payment_statistics": [*sync, "--part", "payment", *load],
        "extract_read_audit_daily": ["extract_read_audit_daily.py", *day],
        "load_read_audit_daily": ["load_clickhouse.py", "--dataset", "read_audit_daily", *day],
        "validate_data": ["validate_data.py", *day],
    }


class ManualAlerts:
    def __init__(self, book: AlertBook, source: str, target: str, target_date: str, now: datetime):
        self.book = book
        self.environment = environment_name(source)
        self.place = f"{source}>{target}"
        self.target_date = target_date
        self.run_id = f"manual__{now.astimezone(KOREA).isoformat(timespec='seconds')}"

    def event(self, step: str, seconds: float, report: dict, **more) -> Event:
        return Event(
            scope=MANUAL,
            task=step,
            run_id=self.run_id,
            environment=self.environment,
            place=self.place,
            target_date=self.target_date,
            at=datetime.now(timezone.utc),
            seconds=seconds,
            **{name: report.get(name) for name in COUNTS},
            **more,
        )

    def failed(self, step: str, seconds: float, code: int, report: dict, later: tuple[str, ...]) -> None:
        kind = report.get("error_type") or (KILLED if code < 0 else UNKNOWN)
        self.tell(lambda: self.book.failed(self.event(step, seconds, report, error_type=kind, unfinished=frozenset(later))))

    def finished(self, steps: tuple[str, ...], seconds: float, report: dict) -> None:
        self.tell(lambda: self.book.recovered(self.event("", seconds, report, succeeded=frozenset(steps))))

    def tell(self, action) -> None:
        print(f"알림 처리 결과 {quietly(action)}", flush=True)


def run_steps(
    commands: dict[str, list[str]], first: str, environment: dict[str, str], alerts: ManualAlerts, reports: Path
) -> int:
    steps = STEPS[STEPS.index(first):]
    began = time.monotonic()
    finished: dict[str, dict] = {}
    for number, step in enumerate(steps, start=1):
        script, *arguments = commands[step]
        print(f"[{number}/{len(steps)}] {step} 시작", flush=True)
        started = time.monotonic()
        path = reports / f"{step}.json"
        command = [sys.executable, str(JOBS / script), *arguments]
        code = subprocess.run(command, env={**environment, REPORT_PATH: str(path)}, check=False).returncode
        report = read_report(path)
        if code != 0:
            print(f"{step} 실패. 끝값 {code}. 원인을 고친 뒤 --from-step {step} 을 붙여 다시 실행하세요", flush=True)
            alerts.failed(step, time.monotonic() - started, code, report, steps[number:])
            return 1
        print(f"[{number}/{len(steps)}] {step} 끝. {time.monotonic() - started:.1f}초", flush=True)
        finished[step] = report
    print("모든 단계가 끝났습니다", flush=True)
    alerts.finished(steps, time.monotonic() - began, total_counts(finished))
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="Airflow 를 쓸 수 없을 때 emr_daily_etl 과 같은 순서로 직접 돌립니다.")
    parser.add_argument("--source-database", required=True, help="읽을 MySQL 데이터베이스 이름")
    parser.add_argument("--target-database", required=True, help="쓸 ClickHouse 데이터베이스 이름")
    parser.add_argument("--target-date", type=date.fromisoformat, help="대조할 날짜. 비우면 한국 시각의 어제")
    parser.add_argument("--full", action="store_true", help="전체 기간을 다시 대조합니다")
    parser.add_argument("--from-step", choices=STEPS, default=STEPS[0], help="이 단계부터 이어서 돌립니다")
    args = parser.parse_args()

    target_date = args.target_date.isoformat() if args.target_date else yesterday(datetime.now(timezone.utc))
    environment = {
        **os.environ,
        "MYSQL_DATABASE": args.source_database,
        "CLICKHOUSE_DATABASE": args.target_database,
        "PYTHONIOENCODING": "utf-8",
    }
    print(f"원본={args.source_database}, 적재 대상={args.target_database}, 대조할 날짜={target_date}", flush=True)
    logging.basicConfig(level=logging.WARNING, format="%(message)s")
    commands = build_commands(args.source_database, args.target_database, target_date, args.full)
    book = AlertBook((BASE_DIR / os.getenv("PIPELINE_LOG_DIR", "./logs")).resolve() / "alerts")
    alerts = ManualAlerts(book, args.source_database, args.target_database, target_date, datetime.now(timezone.utc))
    with tempfile.TemporaryDirectory(prefix="pipeline-reports-") as reports:
        return run_steps(commands, args.from_step, environment, alerts, Path(reports))


if __name__ == "__main__":
    sys.exit(main())
