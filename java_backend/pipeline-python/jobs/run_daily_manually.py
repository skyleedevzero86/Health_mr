from __future__ import annotations

import argparse
import os
import subprocess
import sys
import time
from datetime import date, datetime, timedelta, timezone
from pathlib import Path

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


def run_steps(commands: dict[str, list[str]], first: str, environment: dict[str, str]) -> int:
    steps = STEPS[STEPS.index(first):]
    for number, step in enumerate(steps, start=1):
        script, *arguments = commands[step]
        print(f"[{number}/{len(steps)}] {step} 시작", flush=True)
        started = time.monotonic()
        code = subprocess.run([sys.executable, str(JOBS / script), *arguments], env=environment, check=False).returncode
        if code != 0:
            print(f"{step} 실패. 끝값 {code}. 원인을 고친 뒤 --from-step {step} 을 붙여 다시 실행하세요", flush=True)
            return 1
        print(f"[{number}/{len(steps)}] {step} 끝. {time.monotonic() - started:.1f}초", flush=True)
    print("모든 단계가 끝났습니다", flush=True)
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
    return run_steps(build_commands(args.source_database, args.target_database, target_date, args.full), args.from_step, environment)


if __name__ == "__main__":
    sys.exit(main())
