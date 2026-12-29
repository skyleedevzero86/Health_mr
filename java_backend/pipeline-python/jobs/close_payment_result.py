from __future__ import annotations

import argparse
import contextlib
import json
import sys
import time
from collections.abc import Callable
from dataclasses import asdict, dataclass
from pathlib import Path

from sqlalchemy import text
from sqlalchemy.exc import OperationalError, SQLAlchemyError

PROJECT_ROOT = Path(__file__).resolve().parents[1]
if str(PROJECT_ROOT) not in sys.path:
    sys.path.append(str(PROJECT_ROOT))

from common.config import load_settings
from common.db_clickhouse import create_clickhouse_client
from common.db_mysql import create_mysql_engine
from common.logger import get_logger
from common.payment_result import PAYMENT_BASIS, RESULT_TABLE, result_name
from jobs.rebuild_payment import one_at_a_time, switches
from jobs.sync_statistics import HOLDS_LOCK, JOB_NAME, PAYMENT_TABLES, first_line, require_same_name

KEEP_SECONDS = 60
GATE_WAIT_SECONDS = 3
GATE_PAUSE_SECONDS = 0.02
ROW_WAIT_SECONDS = 1
GATE_IS_HELD = 3572
DONE_BY = "close_payment_result"
REFUSED = 3
MOST_AT_ONCE = 100
NAMES_AT_ONCE = 500
GATE_TIMEOUT = "정리 문을 기다리다 시간이 지남"
ALREADY_CLOSED = "이미 닫힘"
NEXT_TIME = "이번에 닫지 않고 남김"
CAN_CLOSE = "닫을 수 있음"
UNKNOWN = "닫다가 끊겨 닫혔는지 모름. --look-only 로 다시 확인"

OPEN_GATE = "SELECT basis FROM statistics_cleanup_gate WHERE basis = :basis FOR UPDATE NOWAIT"
ALL_CLOSED = "SELECT result_no FROM statistics_result_cleanup"
ALL_USED = "SELECT result_no, COUNT(*) FROM statistics_result_use GROUP BY result_no"
CLOSED = "SELECT COUNT(*) FROM statistics_result_cleanup WHERE result_no = :number"
USED = "SELECT COUNT(*) FROM statistics_result_use WHERE result_no = :number"
CLOSE = (
    "INSERT INTO statistics_result_cleanup (result_no, state, daily_uuid, transaction_uuid, closed_at, done_by) "
    "VALUES (:number, 'CLOSED', :daily, :transaction, NOW(6), :done_by)"
)


@dataclass(frozen=True)
class Shown:
    result_no: int
    published_at: int


@dataclass
class Answer:
    result_no: int
    closed: bool = False
    reason: str = ""
    gate_wait_ms: float = 0
    gate_held_ms: float = 0


def shown_results(client) -> tuple[list[Shown], int]:
    rows = client.query(
        f"SELECT result_no, toUnixTimestamp(published_at), toUnixTimestamp(now()) FROM {RESULT_TABLE} "
        "WHERE basis = %(basis)s ORDER BY read_at, result_no",
        parameters={"basis": PAYMENT_BASIS},
    ).result_rows
    return [Shown(int(row[0]), int(row[1])) for row in rows], max((int(row[2]) for row in rows), default=0)


def judge(shown: list[Shown], now: int, switched_from: int) -> dict[int, str]:
    last = {item.result_no: place for place, item in enumerate(shown)}
    newest = sorted(last, key=last.get, reverse=True)
    reasons = {}
    for order, number in enumerate(newest):
        if order == 0:
            reasons[number] = "화면이 보는 결과"
        elif order == 1 or number == switched_from:
            reasons[number] = "되돌릴 때 쓸 결과"
        elif now - shown[last[number] + 1].published_at <= KEEP_SECONDS:
            reasons[number] = f"다음 결과를 공개한 지 {KEEP_SECONDS}초가 지나지 않음"
        else:
            reasons[number] = ""
    return dict(reversed(reasons.items()))


def table_ids(client, numbers: list[int]) -> dict[str, str]:
    names = [result_name(table.name, number) for number in numbers for table in PAYMENT_TABLES]
    found = {}
    for start in range(0, len(names), NAMES_AT_ONCE):
        rows = client.query(
            "SELECT name, toString(uuid) FROM system.tables WHERE database = currentDatabase() AND name IN %(names)s",
            parameters={"names": tuple(names[start : start + NAMES_AT_ONCE])},
        ).result_rows
        found.update((row[0], row[1]) for row in rows)
    return found


def open_gate(connection) -> bool:
    try:
        found = connection.execute(text(OPEN_GATE), {"basis": PAYMENT_BASIS}).all()
    except OperationalError as error:
        if error.orig.args[0] != GATE_IS_HELD:
            raise
        return False
    if not found:
        raise RuntimeError("정리 문이 없어 닫지 않습니다")
    return True


def close_one(connection, lock: dict, number: int, ids: dict[str, str]) -> Answer:
    answer = Answer(number)
    began = time.monotonic()
    while True:
        connection.execute(text("START TRANSACTION"))
        try:
            opened = open_gate(connection)
            entered = time.monotonic()
            answer.gate_wait_ms = round((entered - began) * 1000, 1)
            if opened:
                answer.reason = write_closed(connection, lock, number, ids)
                connection.execute(text("ROLLBACK" if answer.reason else "COMMIT"))
                answer.closed = not answer.reason
                answer.gate_held_ms = round((time.monotonic() - entered) * 1000, 1)
                return answer
        except BaseException:
            with contextlib.suppress(SQLAlchemyError):
                connection.execute(text("ROLLBACK"))
            raise
        connection.execute(text("ROLLBACK"))
        if entered - began >= GATE_WAIT_SECONDS:
            answer.reason = GATE_TIMEOUT
            return answer
        time.sleep(GATE_PAUSE_SECONDS)


def used_reason(uses: int) -> str:
    return f"사용 중 표시 {uses}개가 남음"


def write_closed(connection, lock: dict, number: int, ids: dict[str, str]) -> str:
    if connection.execute(text(HOLDS_LOCK), lock).scalar() != 1:
        raise RuntimeError("적재 잠금을 잃어 닫지 않습니다")
    if connection.execute(text(CLOSED), {"number": number}).scalar():
        return ALREADY_CLOSED
    uses = connection.execute(text(USED), {"number": number}).scalar()
    if uses:
        return used_reason(uses)
    daily, transaction = (ids.get(result_name(table.name, number)) for table in PAYMENT_TABLES)
    connection.execute(
        text(CLOSE), {"number": number, "daily": daily, "transaction": transaction, "done_by": DONE_BY}
    )
    return ""


def why_not(connection, client) -> dict[int, str]:
    shown, now = shown_results(client)
    done = switches(client)
    reasons = judge(shown, now, int(done[-1]["from"]) if done else 0)
    used = {int(row[0]): int(row[1]) for row in connection.execute(text(ALL_USED)).all()}
    closed = {int(row[0]) for row in connection.execute(text(ALL_CLOSED)).all()}
    for number, reason in reasons.items():
        if number in closed:
            reasons[number] = ALREADY_CLOSED
        elif not reason and number in used:
            reasons[number] = used_reason(used[number])
    return reasons


def close_results(
    connection,
    client,
    lock: dict,
    chosen: list[int] | None,
    look_only: bool = False,
    limit: int = MOST_AT_ONCE,
    tell: Callable[[Answer], None] = lambda answer: None,
) -> list[Answer]:
    connection.execute(text("SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED"))
    connection.execute(text("SET SESSION innodb_lock_wait_timeout = :seconds"), {"seconds": ROW_WAIT_SECONDS})
    connection.execute(text("SET SESSION lock_wait_timeout = :seconds"), {"seconds": ROW_WAIT_SECONDS})
    reasons = why_not(connection, client)
    numbers = list(reasons) if chosen is None else list(dict.fromkeys(chosen))
    allowed = [number for number in numbers if reasons.get(number) == ""]
    if chosen is None:
        allowed = allowed[:limit]
    ids = {} if look_only else table_ids(client, allowed)
    going = set() if look_only else set(allowed)
    answers = []
    for number in numbers:
        reason = reasons.get(number, "공개한 적이 없는 결과")
        if number in going:
            try:
                answer = close_one(connection, lock, number, ids)
            except Exception:
                tell(Answer(number, reason=UNKNOWN))
                raise
            if answer.reason == GATE_TIMEOUT:
                going.clear()
        else:
            answer = Answer(number, reason=reason or (CAN_CLOSE if look_only else NEXT_TIME))
        tell(answer)
        answers.append(answer)
    return answers


def first_cause(error: BaseException) -> BaseException:
    while error.__context__ is not None:
        error = error.__context__
    return error


def parse() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="새 요청이 옛 수납 통계 결과를 고르지 못하게 닫습니다. 결과 표는 지우지 않습니다."
    )
    parser.add_argument("--source-database", required=True, help="MySQL 데이터베이스 이름")
    parser.add_argument("--target-database", required=True, help="ClickHouse 데이터베이스 이름")
    parser.add_argument("--wait-seconds", type=int, default=30, help="앞의 적재가 끝나기를 기다릴 시간")
    parser.add_argument("--look-only", action="store_true", help="닫지 않고 판단만 보여 줍니다")
    parser.add_argument("--limit", type=int, default=MOST_AT_ONCE, help="--all-old 로 한 번에 닫을 가장 많은 수")
    chosen = parser.add_mutually_exclusive_group(required=True)
    chosen.add_argument("--result", type=int, nargs="+", help="닫을 결과 번호")
    chosen.add_argument("--all-old", action="store_true", help="조건에 맞는 옛 결과를 모두 닫습니다")
    args = parser.parse_args()
    if args.limit < 1:
        parser.error("--limit 은 1 이상이어야 합니다")
    return args


def main() -> int:
    args = parse()
    settings = load_settings()
    require_same_name("설정된 원본", args.source_database, settings.mysql.database)
    require_same_name("설정된 적재 대상", args.target_database, settings.clickhouse.database)
    logger = get_logger(DONE_BY, settings)

    def tell(answer: Answer) -> None:
        if args.result or answer.closed or answer.reason in (GATE_TIMEOUT, UNKNOWN):
            logger.info("%s: %s %s", "닫음" if answer.closed else "닫지 않음", answer.result_no, answer.reason)

    try:
        client = create_clickhouse_client(settings)
        require_same_name("접속한 적재 대상", args.target_database, client.query("SELECT currentDatabase()").first_row[0])
        with create_mysql_engine(settings).connect() as connection:
            require_same_name("접속한 원본", args.source_database, connection.execute(text("SELECT DATABASE()")).scalar())
            with one_at_a_time(connection, f"{JOB_NAME}:{args.target_database}", args.wait_seconds) as lock:
                answers = close_results(connection, client, lock, args.result, args.look_only, args.limit, tell)
    except Exception as error:
        logger.error("결과 번호를 닫지 못했습니다: %s, 처음 원인=%s", first_line(error), first_line(first_cause(error)))
        return 1
    left = sum(answer.reason in (CAN_CLOSE, NEXT_TIME, GATE_TIMEOUT) for answer in answers)
    logger.info("닫은 수=%s, 닫을 수 있는데 남은 수=%s", sum(answer.closed for answer in answers), left)
    print(json.dumps([asdict(answer) for answer in answers], ensure_ascii=False), flush=True)
    refused = [answer for answer in answers if not answer.closed and (args.result or answer.reason == GATE_TIMEOUT)]
    return REFUSED if refused and not args.look_only else 0


if __name__ == "__main__":
    sys.exit(main())
