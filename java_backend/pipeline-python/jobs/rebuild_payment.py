from __future__ import annotations

import argparse
import json
import sys
from contextlib import contextmanager
from dataclasses import dataclass
from datetime import date, datetime, timedelta
from pathlib import Path
from uuid import uuid4

PROJECT_ROOT = Path(__file__).resolve().parents[1]
if str(PROJECT_ROOT) not in sys.path:
    sys.path.append(str(PROJECT_ROOT))

from sqlalchemy import text

from common.config import load_settings
from common.db_clickhouse import create_clickhouse_client, insert_rows
from common.db_mysql import create_mysql_engine
from common.job_report import BUSY, LOAD, classify, write_report
from common.logger import get_logger
from common.metrics import JobMetrics
from common.payment_result import (
    PAYMENT_BASIS,
    RESULT_TABLE,
    ROLLED_BACK,
    PaymentResult,
    at_result,
    latest_result,
    result_name,
)
from common.statistics_tables import FIRST_DAY, LAST_DAY
from jobs.extract_treatment_daily import load_patient_key_secret
from jobs.load_clickhouse import drop_partition_if_exists, record_job_execution
from jobs.sync_statistics import (
    JOB_NAME,
    KOREA,
    ONE_DAY,
    PAYMENT_TABLES,
    SOURCE_CLOCK,
    Outcome,
    all_days,
    different_days,
    first_line,
    payment_totals_match,
    prepare_payment,
    publish_payment,
    read_source,
    read_stored,
    require_same_name,
)

PLAN_JOB = "rebuild_payment_plan"
MONTH_JOB = "rebuild_payment_month"
SWITCH_JOB = "rebuild_payment_switch"
ROLLBACK_JOB = "rebuild_payment_rollback"
SUCCESS = "SUCCESS"
READY = "READY"
MONTH_WAIT_SECONDS = 300

class Busy(RuntimeError):
    pass


@dataclass(frozen=True)
class Plan:
    result_no: int
    read_at: int
    months: tuple[str, ...]

    def as_text(self) -> str:
        return json.dumps({"rebuild": self.result_no, "read_at": self.read_at, "months": self.months})


def month_range(month: str) -> tuple[date, date]:
    first = date.fromisoformat(f"{month}-01")
    return first, (first + timedelta(days=31)).replace(day=1) - ONE_DAY


def keep(client, metrics: JobMetrics, status: str, note: dict | str, loaded: int = 0) -> None:
    metrics.mark_success(loaded)
    metrics.status = status
    record_job_execution(client, str(uuid4()), metrics, note if isinstance(note, str) else json.dumps(note))


def kept(client, job_name: str, status: str, result_no: int | None = None) -> list[dict]:
    chosen = "" if result_no is None else "AND JSONExtractUInt(input_file, 'rebuild') = %(result_no)s "
    rows = client.query(
        "SELECT input_file FROM etl_job_execution WHERE job_name = %(job_name)s AND status = %(status)s "
        f"{chosen}ORDER BY JSONExtractUInt(input_file, 'read_at'), started_at",
        parameters={"job_name": job_name, "status": status, "result_no": result_no},
    ).result_rows
    return [json.loads(row[0]) for row in rows]


def published(client) -> set[tuple[int, int]]:
    rows = client.query(
        f"SELECT read_at, result_no FROM {RESULT_TABLE} WHERE basis = %(basis)s", parameters={"basis": PAYMENT_BASIS}
    ).result_rows
    return {(int(row[0]), int(row[1])) for row in rows}


def load_plan(client, result_no: int) -> Plan:
    found = kept(client, PLAN_JOB, SUCCESS, result_no)
    if not found:
        raise RuntimeError(f"준비 기록이 없는 재계산입니다: {result_no}")
    return Plan(result_no, found[-1]["read_at"], tuple(found[-1]["months"]))


def finished_months(client, result_no: int) -> set[str]:
    return {note["month"] for note in kept(client, MONTH_JOB, SUCCESS, result_no)}


def switches(client, result_no: int | None = None) -> list[dict]:
    shown = published(client)
    return [note for note in kept(client, SWITCH_JOB, READY, result_no) if (note["read_at"], note["to"]) in shown]


def last_rollback(client) -> int:
    row = client.query(
        f"SELECT max(read_at) FROM {RESULT_TABLE} WHERE basis = %(basis)s AND full_read_at = {ROLLED_BACK}",
        parameters={"basis": PAYMENT_BASIS},
    ).first_row
    return int(row[0] or 0)


def clock(connection) -> int:
    return int(connection.execute(text(SOURCE_CLOCK)).scalar())


@contextmanager
def one_at_a_time(connection, name: str, seconds: int):
    lock = {"name": name[:64]}
    locked = connection.execute(text("SELECT GET_LOCK(:name, :seconds)"), {**lock, "seconds": seconds}).scalar()
    if locked != 1:
        raise Busy("앞의 작업이 끝나지 않아 멈춥니다" if locked == 0 else "잠금을 얻다가 오류가 났습니다")
    try:
        yield lock
    finally:
        connection.execute(text("SELECT RELEASE_LOCK(:name)"), lock)


@contextmanager
def one_moment(connection):
    connection.execute(text("SET SESSION TRANSACTION ISOLATION LEVEL REPEATABLE READ"))
    connection.execute(text("START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY"))
    try:
        yield
    finally:
        connection.execute(text("ROLLBACK"))


def everything_matches(connection, client, result_no: int) -> bool:
    if not payment_totals_match(connection, client, result_no):
        return False
    for original in PAYMENT_TABLES:
        table = at_result(original, result_no)
        source = read_source(connection, table, FIRST_DAY, LAST_DAY, "")
        if different_days(table, source, read_stored(client, table, FIRST_DAY, LAST_DAY)):
            return False
    return True


def plan(connection, client, today: str) -> Plan:
    metrics = JobMetrics(job_name=PLAN_JOB, target_date=today)
    read_at = clock(connection)
    days = all_days(connection, client, PAYMENT_TABLES, stored=False)
    made = Plan(clock(connection), read_at, tuple(sorted({day.strftime("%Y-%m") for day in days})))
    for table in PAYMENT_TABLES:
        client.command(
            f"CREATE TABLE {result_name(table.name, made.result_no)} AS {table.name} "
            "ENGINE = MergeTree PARTITION BY toYYYYMM(metric_date) ORDER BY (intt_cd, metric_date)"
        )
    keep(client, metrics, SUCCESS, made.as_text())
    return made


def rebuild_month(connection, client, secret: str, result_no: int, month: str) -> int | None:
    chosen = load_plan(client, result_no)
    if month not in chosen.months:
        raise RuntimeError(f"이 재계산에 없는 달입니다: {month}")
    first, last = month_range(month)
    with one_at_a_time(connection, f"rebuild:{result_no}:{month}", MONTH_WAIT_SECONDS):
        if month in finished_months(client, result_no):
            return None
        if result_no in {number for _, number in published(client)}:
            raise RuntimeError("이미 화면에 보인 결과라 고치지 않습니다")
        metrics = JobMetrics(job_name=MONTH_JOB, target_date=first.isoformat())
        loaded = 0
        with one_moment(connection):
            for original in PAYMENT_TABLES:
                table = at_result(original, result_no)
                source = read_source(connection, table, first, last, secret)
                drop_partition_if_exists(client, table.name, first.strftime("%Y%m"))
                rows = [{column: row[column] for column in table.columns} for day in source.values() for row in day]
                insert_rows(client, table.name, rows)
                if different_days(table, source, read_stored(client, table, first, last)):
                    raise RuntimeError(f"넣은 값이 원본과 다릅니다: {month}")
                loaded += len(rows)
        metrics.source_count = loaded
        keep(client, metrics, SUCCESS, {"rebuild": result_no, "month": month}, loaded)
        return loaded


def switch(connection, client, secret: str, result_no: int, lock: dict, outcome: Outcome, today: str) -> dict:
    done = switches(client, result_no)
    if done and last_rollback(client) > done[-1]["read_at"]:
        raise RuntimeError("전환한 뒤 되돌린 재계산이라 다시 전환하지 않습니다. 새로 준비하세요")
    if done:
        return {**done[-1], "again": True}
    chosen = load_plan(client, result_no)
    if last_rollback(client) > chosen.read_at:
        raise RuntimeError("준비한 뒤에 되돌리기가 있었습니다. 계산을 확인하고 새로 준비하세요")
    missing = sorted(set(chosen.months) - finished_months(client, result_no))
    if missing:
        raise RuntimeError(f"끝나지 않은 달이 있어 전환하지 않습니다: {', '.join(missing)}")
    metrics = JobMetrics(job_name=SWITCH_JOB, target_date=today)
    read_at = clock(connection)
    latest = latest_result(client)
    if latest and read_at <= latest.read_at:
        raise RuntimeError("원본을 읽은 때가 이미 공개한 결과보다 늦지 않아 전환하지 않습니다")
    base = PaymentResult(chosen.read_at, result_no, chosen.read_at)
    with one_moment(connection):
        result = prepare_payment(connection, client, secret, read_at, base, False, everything_matches, outcome)
    note = {"rebuild": result_no, "from": latest.result_no if latest else 0, "to": result.result_no, "read_at": read_at}
    keep(client, metrics, READY, note)
    publish_payment(connection, client, lock, result)
    metrics.source_count = outcome.source_count
    keep(client, metrics, SUCCESS, note, outcome.loaded_count)
    return note


def rollback(connection, client, target: int | None, lock: dict, today: str) -> dict:
    latest = latest_result(client)
    if latest is None:
        raise RuntimeError("공개한 결과가 없어 되돌릴 수 없습니다")
    if target is None and latest.rolled_back:
        return {"from": latest.result_no, "to": latest.result_no, "again": True}
    if target is None:
        done = switches(client)
        if not done or not done[-1]["from"] or last_rollback(client) > done[-1]["read_at"]:
            raise RuntimeError("되돌릴 전환이 없습니다. 되돌릴 결과를 알면 --to 로 고르세요")
        if latest.full_read_at > done[-1]["read_at"]:
            raise RuntimeError(f"전환한 뒤에 전체를 다시 센 결과가 있습니다. 그래도 되돌리려면 --to {done[-1]['from']}")
        target = done[-1]["from"]
    if target == latest.result_no:
        return {"from": target, "to": target, "again": True}
    if target not in {number for _, number in published(client)}:
        raise RuntimeError(f"화면에 보인 적이 없는 결과로는 되돌리지 않습니다: {target}")
    closed = connection.execute(
        text("SELECT COUNT(*) FROM statistics_result_cleanup WHERE result_no = :target"), {"target": target}
    ).scalar()
    if closed:
        raise RuntimeError(f"닫힌 결과라 되돌리지 않습니다: {target}")
    for table in PAYMENT_TABLES:
        client.query(f"SELECT count() FROM {result_name(table.name, target)}")
    metrics = JobMetrics(job_name=ROLLBACK_JOB, target_date=today)
    read_at = clock(connection)
    if read_at <= latest.read_at:
        raise RuntimeError("지금 시각이 이미 공개한 결과보다 늦지 않아 되돌리지 않습니다")
    publish_payment(connection, client, lock, PaymentResult(read_at, target, ROLLED_BACK))
    note = {"from": latest.result_no, "to": target, "read_at": read_at}
    keep(client, metrics, SUCCESS, note)
    return note


def status(client) -> list[str]:
    latest = latest_result(client)
    held = "되돌린 상태. 정해진 적재는 멈춤" if latest and latest.rolled_back else "보통"
    lines = [f"화면이 보는 결과={latest.result_no if latest else '없음'}, 상태={held}"]
    switched = {note["rebuild"]: note for note in switches(client)}
    for note in kept(client, PLAN_JOB, SUCCESS)[-5:]:
        number = note["rebuild"]
        done = switched.get(number)
        state = f"전환함 {done['from']} 에서 {done['to']}" if done else "전환 안 함"
        lines.append(f"재계산={number}, 끝난 달={len(finished_months(client, number))}/{len(note['months'])}, {state}")
    return lines


def act(args, connection, client, logger) -> None:
    today = datetime.now(KOREA).date().isoformat()
    sync_lock = f"{JOB_NAME}:{args.target_database}"
    if args.command == "status":
        for line in status(client):
            logger.info(line)
    elif args.command == "plan":
        made = load_plan(client, args.result) if args.result else plan(connection, client, today)
        done = finished_months(client, made.result_no)
        left = [month for month in made.months if month not in done]
        logger.info("재계산 준비 끝: 재계산=%s, 달=%s개, 남은 달=%s개", made.result_no, len(made.months), len(left))
        months = [{"REBUILD_RESULT": str(made.result_no), "REBUILD_MONTH": month} for month in left]
        print(json.dumps(months), flush=True)
    elif args.command == "month":
        loaded = rebuild_month(connection, client, load_patient_key_secret(), args.result, args.month)
        write_report(source_count=loaded or 0, loaded_count=loaded or 0)
        if loaded is None:
            logger.info("이미 끝난 달이라 건너뜀: %s", args.month)
        else:
            logger.info("한 달 재계산 끝: %s, 집계=%s줄", args.month, loaded)
    else:
        with one_at_a_time(connection, sync_lock, args.wait_seconds) as lock:
            if args.command == "switch":
                outcome = Outcome(full=False)
                note = switch(connection, client, load_patient_key_secret(), args.result, lock, outcome, today)
                outcome.write()
                logger.info("그동안 바뀌어 다시 센 날짜=%s", outcome.changed_days)
            else:
                note = rollback(connection, client, args.to, lock, today)
        again = "이미 끝난 일이라 그대로 둠" if note.get("again") else "끝"
        name = "전환" if args.command == "switch" else "되돌리기"
        logger.info("%s %s: 앞 결과=%s, 지금 결과=%s", name, again, note["from"], note["to"])


def parse() -> argparse.Namespace:
    common = argparse.ArgumentParser(add_help=False)
    common.add_argument("--source-database", required=True, help="읽을 MySQL 데이터베이스 이름")
    common.add_argument("--target-database", required=True, help="쓸 ClickHouse 데이터베이스 이름")
    common.add_argument("--wait-seconds", type=int, default=300, help="앞의 적재가 끝나기를 기다릴 시간")
    parser = argparse.ArgumentParser(description="수납 통계를 달마다 다시 계산하고 대조가 맞으면 한 번에 전환합니다.")
    commands = parser.add_subparsers(dest="command", required=True)
    ready = commands.add_parser("plan", parents=[common], help="새 결과 표를 만들고 계산할 달을 정합니다")
    ready.add_argument("--result", type=int, help="이어서 할 재계산 번호. 새 표를 만들지 않고 남은 달만 알려 줍니다")
    month = commands.add_parser("month", parents=[common], help="한 달을 계산합니다")
    month.add_argument("--result", type=int, required=True)
    month.add_argument("--month", required=True, help="YYYY-MM")
    change = commands.add_parser("switch", parents=[common], help="바뀐 날짜를 맞추고 화면이 보는 결과를 바꿉니다")
    change.add_argument("--result", type=int, required=True)
    back = commands.add_parser("rollback", parents=[common], help="앞 결과로 되돌립니다")
    back.add_argument("--to", type=int, help="되돌릴 결과 번호. 비우면 마지막 전환의 앞 결과")
    commands.add_parser("status", parents=[common], help="지금 상태를 보여 줍니다")
    return parser.parse_args()


def main() -> int:
    args = parse()
    settings = load_settings()
    require_same_name("설정된 원본", args.source_database, settings.mysql.database)
    require_same_name("설정된 적재 대상", args.target_database, settings.clickhouse.database)
    logger = get_logger("rebuild_payment", settings)
    try:
        client = create_clickhouse_client(settings)
        require_same_name("접속한 적재 대상", args.target_database, client.query("SELECT currentDatabase()").first_row[0])
        with create_mysql_engine(settings).connect() as connection:
            require_same_name("접속한 원본", args.source_database, connection.execute(text("SELECT DATABASE()")).scalar())
            act(args, connection, client, logger)
    except Exception as error:
        write_report(BUSY if isinstance(error, Busy) else classify(error, LOAD))
        logger.error("수납 통계 재계산 실패: 단계=%s, %s", args.command, first_line(error))
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
