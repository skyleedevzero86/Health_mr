from __future__ import annotations

import argparse
import json
import logging
import os
import subprocess
import sys
import tempfile
import time
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
from pathlib import Path

PROJECT_ROOT = Path(__file__).resolve().parents[1]
if str(PROJECT_ROOT) not in sys.path:
    sys.path.append(str(PROJECT_ROOT))

from common.alerts import AlertBook
from common.config import BASE_DIR
from common.job_report import REPORT_PATH, read_report
from jobs.run_daily_manually import JOBS, ManualAlerts, yesterday

PLAN = "plan_rebuild"
MONTH = "rebuild_month"
SWITCH = "switch_result"
ROLLBACK = "rollback_result"
MOST_WORKERS = 4


class Runner:
    def __init__(self, databases: list[str], environment: dict[str, str], alerts: ManualAlerts, reports: Path):
        self.databases = databases
        self.environment = environment
        self.alerts = alerts
        self.reports = reports
        self.began = time.monotonic()

    def call(self, name: str, command: str, *arguments: str) -> tuple[int, str]:
        full = [sys.executable, str(JOBS / "rebuild_payment.py"), command, *self.databases, *arguments]
        environment = {**self.environment, REPORT_PATH: str(self.reports / f"{name}.json")}
        done = subprocess.run(full, env=environment, check=False, stdout=subprocess.PIPE, encoding="utf-8")
        return done.returncode, done.stdout

    def step(self, step: str, command: str, *arguments: str) -> str | None:
        print(f"{step} 시작", flush=True)
        code, output = self.call(step, command, *arguments)
        if code:
            self.failed(step, step, code)
            return None
        return output

    def failed(self, step: str, name: str, code: int) -> None:
        self.alerts.failed(step, time.monotonic() - self.began, code, read_report(self.reports / f"{name}.json"), ())

    def months(self, items: list[dict], workers: int) -> bool:
        print(f"{MONTH} 시작. 남은 달 {len(items)}개를 {workers}개씩", flush=True)

        def one(item: dict) -> int:
            month = item["REBUILD_MONTH"]
            return self.call(f"{MONTH}-{month}", "month", "--result", item["REBUILD_RESULT"], "--month", month)[0]

        with ThreadPoolExecutor(workers) as pool:
            codes = list(pool.map(one, items))
        bad = [(item["REBUILD_MONTH"], code) for item, code in zip(items, codes) if code]
        if bad:
            print(f"끝나지 않은 달 {', '.join(month for month, _ in bad)}", flush=True)
            self.failed(MONTH, f"{MONTH}-{bad[0][0]}", bad[0][1])
        return not bad

    def rebuild(self, workers: int, result: int | None) -> int:
        steps = (MONTH, SWITCH) if result else (PLAN, MONTH, SWITCH)
        planned = self.step(PLAN, "plan", *(["--result", str(result)] if result else []))
        if planned is None:
            return 1
        items = json.loads(planned.strip().splitlines()[-1])
        if not items and not result:
            print("계산할 달이 없어 멈춥니다", flush=True)
            return 1
        number = str(result or items[0]["REBUILD_RESULT"])
        print(f"재계산 번호 {number}. 멈추면 --result {number} 를 붙여 이어서 하세요", flush=True)
        if not self.months(items, workers) or self.step(SWITCH, "switch", "--result", number) is None:
            return 1
        return self.finished(steps)

    def rollback(self, target: int | None) -> int:
        if self.step(ROLLBACK, "rollback", *(["--to", str(target)] if target else [])) is None:
            return 1
        return self.finished((ROLLBACK,))

    def finished(self, steps: tuple[str, ...]) -> int:
        print(f"모두 끝남. {time.monotonic() - self.began:.1f}초", flush=True)
        self.alerts.finished(steps, time.monotonic() - self.began, {})
        return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="Airflow 를 쓸 수 없을 때 수납 통계 재계산과 되돌리기를 직접 돌립니다.")
    parser.add_argument("--source-database", required=True, help="읽을 MySQL 데이터베이스 이름")
    parser.add_argument("--target-database", required=True, help="쓸 ClickHouse 데이터베이스 이름")
    parser.add_argument("--workers", type=int, choices=range(1, MOST_WORKERS + 1), default=2, help="함께 계산할 달의 수")
    parser.add_argument("--result", type=int, help="멈춘 재계산 번호. 끝난 달은 건너뜁니다")
    parser.add_argument("--rollback", action="store_true", help="마지막 전환을 앞 결과로 되돌립니다")
    parser.add_argument("--to", type=int, help="되돌릴 결과 번호")
    args = parser.parse_args()
    if args.to and not args.rollback:
        parser.error("--to 는 --rollback 과 함께 씁니다")
    if args.result and args.rollback:
        parser.error("--result 는 --rollback 과 함께 쓰지 않습니다. 되돌릴 결과는 --to 로 고르세요")

    now = datetime.now(timezone.utc)
    environment = {
        **os.environ,
        "MYSQL_DATABASE": args.source_database,
        "CLICKHOUSE_DATABASE": args.target_database,
        "PYTHONIOENCODING": "utf-8",
    }
    logging.basicConfig(level=logging.WARNING, format="%(message)s")
    book = AlertBook((BASE_DIR / os.getenv("PIPELINE_LOG_DIR", "./logs")).resolve() / "alerts")
    alerts = ManualAlerts(book, args.source_database, args.target_database, yesterday(now), now)
    databases = ["--source-database", args.source_database, "--target-database", args.target_database]
    with tempfile.TemporaryDirectory(prefix="pipeline-reports-") as reports:
        runner = Runner(databases, environment, alerts, Path(reports))
        return runner.rollback(args.to) if args.rollback else runner.rebuild(args.workers, args.result)


if __name__ == "__main__":
    sys.exit(main())
