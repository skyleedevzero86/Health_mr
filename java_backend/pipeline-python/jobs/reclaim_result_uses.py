from __future__ import annotations

import argparse
import contextlib
import ctypes
import getpass
import json
import os
import platform
import socket
import sys
import time
from dataclasses import asdict, dataclass, field
from datetime import datetime, timedelta, timezone
from pathlib import Path

from sqlalchemy import bindparam, text
from sqlalchemy.exc import SQLAlchemyError

PROJECT_ROOT = Path(__file__).resolve().parents[1]
if str(PROJECT_ROOT) not in sys.path:
    sys.path.append(str(PROJECT_ROOT))

from common.config import BASE_DIR, load_settings
from common.db_clickhouse import create_clickhouse_client
from common.db_mysql import create_mysql_engine
from common.logger import get_logger
from jobs.close_payment_result import GATE_WAIT_SECONDS, REFUSED, ROW_WAIT_SECONDS, first_cause, open_gate
from jobs.rebuild_payment import one_at_a_time
from jobs.sync_statistics import HOLDS_LOCK, JOB_NAME, first_line, require_same_name

DONE_BY = "reclaim_result_uses"
SETTLE_SECONDS = 60
GATE_PAUSE_SECONDS = 0.02
MOST_AT_ONCE = 500
LOWEST_PROCESS = 300
WINDOWS_GONE = 87
SYNCHRONIZE = 0x00100000
ENDED = 0
CAN_RECLAIM = "회수할 수 있음"
STILL_RUNNING = "앱의 프로세스 번호가 살아 있음"
QUERY_LEFT = "끝난 것을 확인하지 못한 조회가 있음"
CHANGED = "확인한 뒤 표시가 바뀜"
GATE_TIMEOUT = "정리 문을 기다리다 시간이 지남"
NOT_FOUND = "남은 표시가 없는 앱 실행 번호"
MORE_LEFT = "한 번에 지울 수를 넘어 남음. 다시 실행해야 함"
UNKNOWN = "지우다가 끊겨 지워졌는지 모름. 번호 없이 실행해 다시 확인"

FIELDS = "use_id, result_no, app_run, host, process_id, state, sent_count, started_at"
ALL_MARKS = f"SELECT {FIELDS} FROM statistics_result_use ORDER BY started_at, use_id"
COUNT_OF_APP = "SELECT COUNT(*) FROM statistics_result_use WHERE app_run = :app_run"
LOCK_MARKS = text(f"SELECT {FIELDS} FROM statistics_result_use WHERE use_id IN :ids FOR UPDATE").bindparams(
    bindparam("ids", expanding=True)
)
DELETE_MARKS = text("DELETE FROM statistics_result_use WHERE use_id IN :ids").bindparams(bindparam("ids", expanding=True))
RUNNING = "SELECT DISTINCT substring(query_id, 1, 36) FROM system.processes WHERE substring(query_id, 1, 36) IN %(ids)s"
LOGGED = (
    "SELECT substring(query_id, 1, 36) AS use_id, uniqExactIf(query_id, type = 'QueryStart') AS started, "
    "uniqExactIf(query_id, type != 'QueryStart') AS ended, "
    "length(arrayFilter(number -> NOT has(groupUniqArrayIf(query_id, type != 'QueryStart'), number), "
    "groupUniqArrayIf(query_id, type = 'QueryStart'))) AS unfinished "
    "FROM system.query_log WHERE event_date >= %(since)s AND substring(query_id, 1, 36) IN %(ids)s GROUP BY use_id"
)


@dataclass(frozen=True)
class Mark:
    use_id: str
    result_no: int
    app_run: str
    host: str
    process_id: int
    state: str
    sent_count: int
    started_at: datetime


@dataclass
class App:
    app_run: str
    host: str
    process_id: int
    marks: list[Mark] = field(repr=False)
    total: int = 0
    reason: str = ""
    queries: dict[str, str] = field(default_factory=dict, repr=False)
    removed: int = 0

    def summary(self) -> dict:
        kept = {"app_run": self.app_run, "host": self.host, "process_id": self.process_id, "marks": self.total}
        results = len({mark.result_no for mark in self.marks})
        return {**kept, "results": results, "removed": self.removed, "reason": self.reason}


def unseen_place() -> str:
    if "microsoft" in platform.release().lower():
        return "WSL 안에서는 Windows 에서 돈 앱이 보이지 않아 실행하지 않습니다"
    if Path("/.dockerenv").exists() or Path("/run/.containerenv").exists():
        return "컨테이너 안에서는 밖에서 돈 앱이 보이지 않아 실행하지 않습니다"
    return ""


def process_exists(number: int) -> bool:
    if os.name != "nt":
        try:
            os.kill(number, 0)
        except ProcessLookupError:
            return False
        except PermissionError:
            return True
        return True
    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel.OpenProcess.restype = ctypes.c_void_p
    kernel.OpenProcess.argtypes = (ctypes.c_uint32, ctypes.c_int, ctypes.c_uint32)
    kernel.WaitForSingleObject.argtypes = (ctypes.c_void_p, ctypes.c_uint32)
    kernel.CloseHandle.argtypes = (ctypes.c_void_p,)
    handle = kernel.OpenProcess(SYNCHRONIZE, 0, number)
    if not handle:
        return ctypes.get_last_error() != WINDOWS_GONE
    try:
        return kernel.WaitForSingleObject(handle, 0) != ENDED
    finally:
        kernel.CloseHandle(handle)


def app_reason(app: App) -> str:
    if len({(mark.host, mark.process_id) for mark in app.marks}) != 1:
        return "한 앱의 표시에 적힌 컴퓨터나 프로세스 번호가 서로 다름"
    if not app.host or app.host.casefold() != socket.gethostname().casefold():
        return "다른 컴퓨터에서 돈 앱. 그 컴퓨터에서 확인해야 함"
    if app.process_id < LOWEST_PROCESS:
        return "컨테이너에서 돈 앱일 수 있어 끝났는지 확인할 수 없음"
    return STILL_RUNNING if process_exists(app.process_id) else ""


def read_apps(connection) -> list[App]:
    groups: dict[str, list[Mark]] = {}
    for row in connection.execute(text(ALL_MARKS)).all():
        mark = Mark(row[0], int(row[1]), row[2], row[3], int(row[4]), row[5], int(row[6]), row[7])
        groups.setdefault(mark.app_run, []).append(mark)
    apps = [App(run, marks[0].host, marks[0].process_id, marks, len(marks)) for run, marks in groups.items()]
    for app in apps:
        app.reason = app_reason(app)
        app.marks = app.marks[:MOST_AT_ONCE]
    return apps


def check_queries(client, app: App) -> None:
    ids = tuple(mark.use_id for mark in app.marks)
    since = (min(mark.started_at for mark in app.marks) - timedelta(days=1)).date()
    client.command("SYSTEM FLUSH LOGS")
    logged = {row[0]: row[1:] for row in client.query(LOGGED, parameters={"ids": ids, "since": since}).result_rows}
    running = {row[0] for row in client.query(RUNNING, parameters={"ids": ids}).result_rows}
    for number in ids:
        started, ended, left = logged.get(number, (0, 0, 0))
        if number in running:
            app.queries[number] = "도는 중"
        elif left:
            app.queries[number] = f"시작 {started} 가운데 끝난 기록 없음 {left}"
        else:
            app.queries[number] = f"끝난 조회 {ended}" if ended else "닿은 기록 없음"
    if running or any(row[2] for row in logged.values()):
        app.reason = QUERY_LEFT


def remove(connection, lock: dict, app: App, before_commit) -> str:
    began = time.monotonic()
    while True:
        connection.execute(text("START TRANSACTION"))
        try:
            if open_gate(connection):
                reason = delete_marks(connection, lock, app)
                if not reason:
                    before_commit()
                connection.execute(text("ROLLBACK" if reason else "COMMIT"))
                return reason
        except BaseException:
            with contextlib.suppress(SQLAlchemyError):
                connection.execute(text("ROLLBACK"))
            raise
        connection.execute(text("ROLLBACK"))
        if time.monotonic() - began >= GATE_WAIT_SECONDS:
            return GATE_TIMEOUT
        time.sleep(GATE_PAUSE_SECONDS)


def delete_marks(connection, lock: dict, app: App) -> str:
    if connection.execute(text(HOLDS_LOCK), lock).scalar() != 1:
        raise RuntimeError("적재 잠금을 잃어 회수하지 않습니다")
    ids = [mark.use_id for mark in app.marks]
    now = {tuple(row) for row in connection.execute(LOCK_MARKS, {"ids": ids}).all()}
    count = connection.execute(text(COUNT_OF_APP), {"app_run": app.app_run}).scalar()
    if now != {tuple(asdict(mark).values()) for mark in app.marks} or count != app.total:
        return CHANGED
    if connection.execute(DELETE_MARKS, {"ids": ids}).rowcount != len(ids):
        return CHANGED
    return ""


def write_evidence(path: Path, app: App, seen_at: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    line = {
        "app_run": app.app_run,
        "host": app.host,
        "process_id": app.process_id,
        "app_ended_seen_at": seen_at,
        "written_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "done_by": getpass.getuser(),
        "marks": [{**asdict(mark), "query": app.queries[mark.use_id]} for mark in app.marks],
    }
    append(path, line)


def append(path: Path, line: dict) -> None:
    with path.open("a", encoding="utf-8") as file:
        file.write(json.dumps(line, ensure_ascii=False, default=str) + "\n")
        file.flush()
        os.fsync(file.fileno())


def reclaim(connection, client, lock_name: str, chosen: list[str], path: Path, wait_seconds: int, tell=lambda app: None) -> list[App]:
    apps = {app.app_run: app for app in read_apps(connection)}
    connection.rollback()
    picked = [apps.get(run) or App(run, "", 0, [], reason=NOT_FOUND) for run in dict.fromkeys(chosen)]
    going = [app for app in picked if not app.reason]
    if not going:
        return picked
    seen_at = datetime.now(timezone.utc).isoformat(timespec="seconds")
    time.sleep(SETTLE_SECONDS)
    connection.execute(text("SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED"))
    connection.execute(text("SET SESSION innodb_lock_wait_timeout = :seconds"), {"seconds": ROW_WAIT_SECONDS})
    connection.execute(text("SET SESSION lock_wait_timeout = :seconds"), {"seconds": ROW_WAIT_SECONDS})
    with one_at_a_time(connection, lock_name, wait_seconds) as lock:
        for app in going:
            app.reason = app_reason(app)
            if not app.reason:
                check_queries(client, app)
            if app.reason:
                continue
            try:
                app.reason = remove(connection, lock, app, lambda: write_evidence(path, app, seen_at))
            except Exception:
                app.reason = UNKNOWN
                tell(app)
                raise
            if not app.reason:
                app.removed = len(app.marks)
                app.reason = MORE_LEFT if app.removed < app.total else ""
                append(path, {"app_run": app.app_run, "removed": app.removed})
    return picked


def look(connection, client) -> list[App]:
    apps = read_apps(connection)
    connection.rollback()
    for app in apps:
        if not app.reason:
            check_queries(client, app)
        app.reason = app.reason or CAN_RECLAIM
    return apps


def parse() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="끝난 앱이 남긴 수납 통계 사용 중 표시를 보여 주고 번호를 적은 앱의 표시만 지웁니다. 결과 표는 지우지 않습니다."
    )
    parser.add_argument("--source-database", required=True, help="MySQL 데이터베이스 이름")
    parser.add_argument("--target-database", required=True, help="ClickHouse 데이터베이스 이름")
    parser.add_argument("--app-run", nargs="+", help="표시를 지울 앱 실행 번호. 적지 않으면 보여 주기만 합니다")
    parser.add_argument(
        "--started-on-this-system",
        action="store_true",
        help="앱을 WSL 이나 컨테이너가 아니라 이 명령과 같은 운영체제에서 직접 띄웠음을 사람이 확인했습니다. 지울 때 꼭 필요합니다",
    )
    parser.add_argument("--wait-seconds", type=int, default=30, help="앞의 적재가 끝나기를 기다릴 시간")
    args = parser.parse_args()
    if args.app_run and not args.started_on_this_system:
        parser.error("WSL 이나 컨테이너에서 띄운 앱은 살아 있어도 끝난 것처럼 보입니다. 아니라면 --started-on-this-system 을 함께 적으세요")
    return args


def main() -> int:
    args = parse()
    settings = load_settings()
    require_same_name("설정된 원본", args.source_database, settings.mysql.database)
    require_same_name("설정된 적재 대상", args.target_database, settings.clickhouse.database)
    logger = get_logger(DONE_BY, settings)
    stop = unseen_place()
    if stop:
        logger.error(stop)
        return 1
    moment = datetime.now().strftime("%Y%m%d-%H%M%S")
    path = (BASE_DIR / os.getenv("PIPELINE_LOG_DIR", "./logs")).resolve() / "reclaimed-uses" / f"{moment}-{os.getpid()}.jsonl"

    def tell(app: App) -> None:
        logger.info("앱=%s, 표시=%s, 지움=%s, %s", app.app_run, app.total, app.removed, app.reason)

    try:
        client = create_clickhouse_client(settings)
        require_same_name("접속한 적재 대상", args.target_database, client.query("SELECT currentDatabase()").first_row[0])
        with create_mysql_engine(settings).connect() as connection:
            require_same_name("접속한 원본", args.source_database, connection.execute(text("SELECT DATABASE()")).scalar())
            if args.app_run:
                name = f"{JOB_NAME}:{args.target_database}"
                apps = reclaim(connection, client, name, args.app_run, path, args.wait_seconds, tell)
            else:
                apps = look(connection, client)
    except Exception as error:
        logger.error("표시를 회수하지 못했습니다: %s, 처음 원인=%s", first_line(error), first_line(first_cause(error)))
        if path.exists():
            logger.error("이번 실행이 남긴 기록: %s", path)
        return 1
    for app in apps:
        tell(app)
    if path.exists():
        logger.info("지운 표시와 증거: %s", path)
    print(json.dumps([app.summary() for app in apps], ensure_ascii=False), flush=True)
    return REFUSED if args.app_run and any(app.reason for app in apps) else 0


if __name__ == "__main__":
    sys.exit(main())
