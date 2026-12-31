from __future__ import annotations

import argparse
import hashlib
import logging
import re
import sys
from collections import Counter, defaultdict
from collections.abc import Iterable
from dataclasses import dataclass, replace
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from uuid import uuid4

PROJECT_ROOT = Path(__file__).resolve().parents[1]
if str(PROJECT_ROOT) not in sys.path:
    sys.path.append(str(PROJECT_ROOT))

from sqlalchemy import text

from common.config import load_settings
from common.db_clickhouse import create_clickhouse_client, insert_rows
from common.db_mysql import create_mysql_engine, read_rows
from common.job_report import BUSY, LOAD, UNKNOWN, classify, write_report
from common.logger import get_logger
from common.metrics import JobMetrics
from common.payment_result import (
    PAYMENT_BASIS,
    RESULT_COLUMNS,
    RESULT_TABLE,
    PaymentResult,
    at_result,
    latest_result,
    result_name,
)
from common.statistics_tables import (
    CATEGORY,
    DOCTOR_WORK,
    FIRST_DAY,
    LABEL_QUERIES,
    LAST_DAY,
    RECEIPT,
    RECORDED,
    TASK,
    VISIT,
    DayCount,
    StatisticsTable,
)
from jobs import extract_payment_daily, extract_treatment_daily
from jobs.load_clickhouse import (
    ANY_PARTITION_COUNT,
    insert_treatment_unique_rows,
    patient_digest,
    record_job_error,
    record_job_execution,
)

JOB_NAME = "sync_statistics"
BROKEN_TABLE_CODES = frozenset({16, 32, 33, 40, 47, 60, 107, 117, 226, 228, 246, 271})
FULL_JOB_NAME = "sync_statistics_all"
PAYMENT_JOB_NAME = "sync_payment_statistics"
CLINICAL_PART = "clinical"
PAYMENT_PART = "payment"
PARTS = (CLINICAL_PART, PAYMENT_PART)
KOREA = timezone(timedelta(hours=9))
ONE_DAY = timedelta(days=1)
RECENT_DAYS = 31
SPAN_DAYS = 400
GAP_DAYS = 7
CLOCK_MARGIN = timedelta(minutes=10)
FULL_HOUR = 3
MESSAGE_LENGTH = 500

TREATMENT = StatisticsTable(
    name="analytics_treatment_daily",
    columns=(
        "metric_date",
        "intt_cd",
        "department_name",
        "patient_count",
        "treatment_count",
        "total_medical_fee",
        "patient_digest",
    ),
    numbers=frozenset({"patient_count", "treatment_count", "total_medical_fee"}),
    queries=(extract_treatment_daily.EXTRACT_SQL,),
    days=(("treatments", "treatment_date"),),
    touched=(
        "SELECT DISTINCT DATE(t.treatment_date) FROM treatments t "
        "WHERE t.last_modified_date >= :since AND t.treatment_date < :recent",
        "SELECT DISTINCT DATE(t.treatment_date) FROM payment p JOIN treatments t ON t.treatment_id = p.treatment_id "
        "WHERE (p.last_modified_date >= :since OR p.payment_date >= :since) AND t.treatment_date < :recent",
    ),
)

PAYMENT = StatisticsTable(
    name="analytics_payment_daily",
    columns=("metric_date", "intt_cd", "payment_status", "payment_count", "total_amount", "unpaid_amount"),
    numbers=frozenset({"payment_count", "total_amount", "unpaid_amount"}),
    queries=(extract_payment_daily.EXTRACT_SQL,),
    days=(("payment", "created_date"),),
)

UNDATED_PAYMENT = "SELECT COUNT(*) FROM payment p WHERE p.created_date IS NULL"

TABLES = (VISIT, CATEGORY, DOCTOR_WORK, TASK, TREATMENT)
PAYMENT_TABLES = (PAYMENT, RECEIPT)

SOURCE_CLOCK = "SELECT CAST(UNIX_TIMESTAMP(SYSDATE(6)) * 1000000 AS UNSIGNED)"
HOLDS_LOCK = "SELECT COALESCE(IS_USED_LOCK(:name) = CONNECTION_ID(), 0)"
PAYMENT_TOTALS = (
    (
        PAYMENT.name,
        "SELECT 'BILLED', COUNT(*), CAST(COALESCE(SUM(p.payment_total_amount), 0) AS UNSIGNED) FROM payment p "
        "WHERE p.created_date >= :first AND p.created_date < :end",
        "SELECT 'BILLED', sum(payment_count), sum(total_amount) FROM {name}",
    ),
    (
        RECEIPT.name,
        "SELECT t.transaction_type, COUNT(*), CAST(SUM(t.amount) AS UNSIGNED) FROM payment_transaction t "
        f"WHERE t.created_at >= :first AND t.created_at < :end AND {RECORDED} GROUP BY t.transaction_type",
        "SELECT event, sum(transaction_count), sum(amount) FROM {name} "
        "WHERE event IN ('COLLECT', 'REFUND') GROUP BY event",
    ),
)


@dataclass
class Outcome:
    full: bool
    source_count: int = 0
    loaded_count: int = 0
    changed_days: int = 0
    missing_code: int = 0
    undated: int = 0

    def write(self) -> None:
        write_report(source_count=self.source_count, loaded_count=self.loaded_count)


def require_same_name(kind: str, requested: str, actual: str) -> None:
    if requested != actual:
        raise SystemExit(f"{kind} 데이터베이스가 요청과 달라 시작하지 않습니다. 요청={requested}, 실제={actual}")


def first_line(error: BaseException) -> str:
    lines = str(error).strip().splitlines()
    return f"{type(error).__name__}: {lines[0] if lines else ''}"[:MESSAGE_LENGTH]


def latest_full_boundary(now: datetime) -> datetime:
    local = now.astimezone(KOREA)
    boundary = local.replace(hour=FULL_HOUR, minute=0, second=0, microsecond=0)
    return boundary if local >= boundary else boundary - ONE_DAY


def needs_full(last_full: datetime | None, last_labels: str, now: datetime, labels: str) -> bool:
    return last_full is None or last_full < latest_full_boundary(now) or last_labels != labels


def group_days(days: Iterable[date]) -> list[tuple[date, date]]:
    groups: list[tuple[date, date]] = []
    for day in sorted(set(days)):
        if groups and (day - groups[-1][1]).days <= GAP_DAYS and (day - groups[-1][0]).days < SPAN_DAYS:
            groups[-1] = (groups[-1][0], day)
        else:
            groups.append((day, day))
    return groups


def row_key(table: StatisticsTable, row: dict) -> tuple:
    return tuple(row[column] for column in table.columns)


def normalize(table: StatisticsTable, row: dict) -> dict:
    result = dict(row)
    metric_date = result["metric_date"]
    result["metric_date"] = date.fromisoformat(metric_date) if isinstance(metric_date, str) else metric_date
    for column in table.columns[1:]:
        value = result.get(column)
        if value is not None:
            result[column] = int(value) if column in table.numbers else str(value)
    return result


def different_days(
    table: StatisticsTable, source: dict[date, list[dict]], stored: dict[date, Counter]
) -> list[date]:
    days = sorted(source.keys() | stored.keys())
    return [day for day in days if Counter(row_key(table, row) for row in source.get(day, [])) != stored.get(day)]


def read_source(connection, table: StatisticsTable, first: date, last: date, secret: str) -> dict[date, list[dict]]:
    params = {"start": first, "end": last + ONE_DAY}
    rows = [row for query in table.queries for row in read_rows(connection, query, params)]
    if table is TREATMENT:
        patients = read_rows(connection, extract_treatment_daily.PATIENT_KEY_SQL, params)
        rows = extract_treatment_daily.build_export_rows(rows, patients, secret)
        for row in rows:
            row["patient_digest"] = patient_digest(row["patient_key_hashes"])
    days: dict[date, list[dict]] = defaultdict(list)
    for row in rows:
        converted = normalize(table, row)
        days[converted["metric_date"]].append(converted)
    return dict(days)


def read_stored(client, table: StatisticsTable, first: date, last: date) -> dict[date, Counter]:
    columns = ", ".join(table.stored.get(column, column) for column in table.columns)
    result = client.query(
        f"SELECT {columns} FROM {table.name} WHERE metric_date BETWEEN %(first)s AND %(last)s",
        parameters={"first": first, "last": last},
    )
    days: dict[date, Counter] = defaultdict(Counter)
    for row in result.result_rows:
        days[row[0]][tuple(row)] += 1
    return dict(days)


def drop_temporary(client, name: str) -> None:
    try:
        client.command(f"DROP TABLE IF EXISTS {name}")
    except Exception as error:
        logging.getLogger(JOB_NAME).warning("임시 표를 지우지 못해 다음 실행에서 지웁니다: %s", first_line(error))


def replace_days(client, table: StatisticsTable, days: list[date], source: dict[date, list[dict]]) -> int:
    rows = [row for day in days for row in source.get(day, [])]
    temporary = f"{table.name}_sync_{uuid4().hex}"
    try:
        if rows:
            client.command(f"CREATE TABLE {temporary} AS {table.name}")
            if table is TREATMENT:
                insert_treatment_unique_rows(client, temporary, rows)
            else:
                values = [{column: row[column] for column in table.columns} for row in rows]
                insert_rows(client, temporary, values, ANY_PARTITION_COUNT)
        for day in days:
            action = f"REPLACE PARTITION '{day}' FROM {temporary}" if day in source else f"DROP PARTITION '{day}'"
            client.command(f"ALTER TABLE {table.name} {action}")
        return len(rows)
    finally:
        drop_temporary(client, temporary)


def sync_table(connection, client, table: StatisticsTable, first: date, last: date, secret: str, outcome: Outcome) -> None:
    source = read_source(connection, table, first, last, secret)
    days = different_days(table, source, read_stored(client, table, first, last))
    outcome.source_count += sum(len(rows) for rows in source.values())
    outcome.missing_code += sum(1 for rows in source.values() for row in rows if row["intt_cd"] == "")
    if days:
        outcome.loaded_count += replace_days(client, table, days, source)
        outcome.changed_days += len(days)
    outcome.write()


def read_labels(connection, secret: str) -> str:
    rows = [row for query in LABEL_QUERIES for row in read_rows(connection, query)]
    lines = [f"{row['kind']} {row['code']} {row['label']}" for row in rows]
    lines.append(extract_treatment_daily.hash_patient_key("labels", secret))
    lines.extend(query for table in TABLES for query in table.queries)
    return hashlib.sha256("\n".join(sorted(lines)).encode("utf-8")).hexdigest()


def read_last_success(client, job_name: str) -> tuple[datetime | None, str]:
    row = client.query(
        "SELECT toUnixTimestamp(max(started_at)), argMax(input_file, started_at) FROM etl_job_execution "
        "WHERE job_name = %(job_name)s AND status = 'SUCCESS'",
        parameters={"job_name": job_name},
    ).first_row
    seconds = int(row[0] or 0)
    return (datetime.fromtimestamp(seconds, timezone.utc), row[1]) if seconds else (None, "")


def read_days(connection, query: str, params: dict) -> set[date]:
    return {row[0] for row in connection.execute(text(query), params) if row[0] is not None}


def all_days(connection, client, tables: tuple[StatisticsTable, ...], stored: bool = True) -> set[date]:
    params = {"first": FIRST_DAY, "end": LAST_DAY + ONE_DAY}
    days = {FIRST_DAY} if any(item.undated for item in tables) else set()
    for table, column in sorted({basis for item in tables for basis in item.days}):
        days |= read_days(
            connection, f"SELECT DISTINCT DATE({column}) FROM {table} WHERE {column} >= :first AND {column} < :end", params
        )
    for item in tables if stored else ():
        days |= {row[0] for row in client.query(f"SELECT DISTINCT metric_date FROM {item.name}").result_rows}
    return days


def counted_days(connection, client, count: DayCount, recent: date) -> set[date]:
    source = {
        (row[0], str(row[1])): int(row[2])
        for row in connection.execute(text(count.source), {"first": FIRST_DAY, "recent": recent})
    }
    stored = {
        (row[0], str(row[1])): int(row[2])
        for row in client.query(count.stored, parameters={"recent": recent}).result_rows
    }
    return {key[0] for key in source.keys() | stored.keys() if source.get(key, 0) != stored.get(key, 0)}


def older_days(connection, client, table: StatisticsTable, since: datetime, recent: date) -> set[date]:
    params = {"since": since.astimezone(KOREA).replace(tzinfo=None), "recent": recent}
    days: set[date] = set()
    for query in table.touched:
        days |= read_days(connection, query, params)
    for count in table.counted:
        days |= counted_days(connection, client, count, recent)
    return {day for day in days if FIRST_DAY <= day < recent}


def drop_leftovers(client) -> None:
    names = client.query(
        "SELECT name FROM system.tables WHERE database = currentDatabase() "
        "AND match(name, '^analytics_[a-z_]+_sync_[0-9a-f]{32}(_raw)?$')"
    ).result_rows
    for (name,) in names:
        client.command(f"DROP TABLE IF EXISTS {name}")


def synchronize(connection, client, secret: str, now: datetime, full_requested: bool) -> tuple[Outcome, str]:
    labels = read_labels(connection, secret)
    last_success, _ = read_last_success(client, JOB_NAME)
    last_full, last_labels = read_last_success(client, FULL_JOB_NAME)
    full = full_requested or last_success is None or needs_full(last_full, last_labels, now, labels)
    outcome = Outcome(full=full)
    if full:
        outcome.undated = connection.execute(text(UNDATED_PAYMENT)).scalar()
        for first, last in reversed(group_days(all_days(connection, client, TABLES))):
            for table in TABLES:
                sync_table(connection, client, table, first, last, secret, outcome)
        return outcome, labels
    recent = now.astimezone(KOREA).date() - timedelta(days=RECENT_DAYS - 1)
    for table in TABLES:
        sync_table(connection, client, table, recent, LAST_DAY, secret, outcome)
        for first, last in group_days(older_days(connection, client, table, last_success - CLOCK_MARGIN, recent)):
            sync_table(connection, client, table, first, last, secret, outcome)
    return outcome, labels


def payment_changes(
    connection, client, base: PaymentResult | None, full: bool, secret: str, outcome: Outcome
) -> dict[str, dict[date, list[dict]]]:
    changes: dict[str, dict[date, list[dict]]] = {}
    for original in PAYMENT_TABLES:
        table = at_result(original, base.result_no) if base else original
        first = FIRST_DAY + ONE_DAY if table.undated and not full else FIRST_DAY
        source = read_source(connection, table, first, LAST_DAY, secret)
        stored = read_stored(client, table, first, LAST_DAY) if base else {}
        outcome.source_count += sum(len(rows) for rows in source.values())
        outcome.missing_code += sum(1 for rows in source.values() for row in rows if row["intt_cd"] == "")
        outcome.write()
        changes[original.name] = {day: source.get(day, []) for day in different_days(table, source, stored)}
    return changes


def build_payment_table(
    client, table: StatisticsTable, result_no: int, base: PaymentResult | None, changed: dict[date, list[dict]]
) -> None:
    name = result_name(table.name, result_no)
    columns = ", ".join(table.columns)
    client.command(f"CREATE TABLE {name} AS {table.name} ENGINE = MergeTree ORDER BY (intt_cd, metric_date)")
    days = {"days": tuple(sorted(changed)) or (LAST_DAY,)}
    kept = f"SELECT count(), sum(cityHash64({columns})) FROM {{name}} WHERE metric_date NOT IN %(days)s"
    if base:
        previous = result_name(table.name, base.result_no)
        client.command(
            f"INSERT INTO {name} ({columns}) SELECT {columns} FROM {previous} WHERE metric_date NOT IN %(days)s",
            parameters=days,
        )
        copied, original = (client.query(kept.format(name=item), parameters=days).first_row for item in (name, previous))
        if tuple(copied) != tuple(original):
            raise RuntimeError(f"앞 결과를 옮긴 값이 달라 공개하지 않습니다: {name}")
    insert_rows(client, name, [{column: row[column] for column in table.columns} for rows in changed.values() for row in rows])
    if changed:
        stored = read_stored(client, replace(table, name=name), min(changed), max(changed))
        expected = {day: rows for day, rows in changed.items() if rows}
        if different_days(table, expected, {day: rows for day, rows in stored.items() if day in changed}):
            raise RuntimeError(f"새로 넣은 값이 원본과 달라 공개하지 않습니다: {name}")


def payment_totals_match(connection, client, result_no: int) -> bool:
    params = {"first": FIRST_DAY, "end": LAST_DAY + ONE_DAY}
    for table_name, source, stored in PAYMENT_TOTALS:
        expected = {row[0]: (int(row[1]), int(row[2])) for row in connection.execute(text(source), params)}
        rows = client.query(stored.format(name=result_name(table_name, result_no))).result_rows
        if expected != {row[0]: (int(row[1]), int(row[2])) for row in rows}:
            return False
    return True


def prepare_payment(
    connection, client, secret: str, read_at: int, base: PaymentResult | None, full: bool, matches, outcome: Outcome
) -> PaymentResult:
    for whole in (True,) if full else (False, True):
        changes = payment_changes(connection, client, base, whole, secret, outcome)
        result_no = base.result_no if base else 0
        if base is None or any(changes.values()):
            result_no = int(connection.execute(text(SOURCE_CLOCK)).scalar())
            for table in PAYMENT_TABLES:
                build_payment_table(client, table, result_no, base, changes[table.name])
        if matches(connection, client, result_no):
            break
    else:
        raise RuntimeError("수납 통계의 합계가 원본과 달라 공개하지 않습니다")
    outcome.loaded_count += sum(len(rows) for changed in changes.values() for rows in changed.values())
    outcome.changed_days += sum(len(changed) for changed in changes.values())
    return PaymentResult(read_at, result_no, read_at if whole else base.full_read_at)


def is_broken_table(error: Exception) -> bool:
    found = re.search(r"\bcode:? (\d+)", str(error), re.IGNORECASE)
    return found is not None and int(found.group(1)) in BROKEN_TABLE_CODES


def readable_result(client, latest: PaymentResult | None) -> PaymentResult | None:
    if latest is None:
        return None
    try:
        for table in PAYMENT_TABLES:
            columns = ", ".join(table.columns)
            client.query(f"SELECT sum(cityHash64({columns})) FROM {result_name(table.name, latest.result_no)}")
    except Exception as error:
        if not is_broken_table(error):
            raise
        logging.getLogger(JOB_NAME).warning("앞 결과를 읽지 못해 원본만으로 새로 만듭니다: %s", first_line(error))
        return None
    return latest


def publish_payment(connection, client, lock: dict, result: PaymentResult) -> None:
    if connection.execute(text(HOLDS_LOCK), lock).scalar() != 1:
        raise RuntimeError("적재 잠금을 잃어 수납 통계를 공개하지 않습니다")
    values = (PAYMENT_BASIS, result.read_at, result.result_no, result.full_read_at)
    insert_rows(client, RESULT_TABLE, [dict(zip(RESULT_COLUMNS, values))])


def sync_payment(
    connection, client, secret: str, now: datetime, read_at: int, full_requested: bool, lock: dict, outcome: Outcome
) -> PaymentResult:
    latest = latest_result(client)
    if latest and read_at <= latest.read_at:
        raise RuntimeError("원본을 읽은 때가 이미 공개한 결과보다 늦지 않아 공개하지 않습니다")
    if latest and latest.rolled_back and not full_requested:
        raise RuntimeError("되돌린 수납 통계를 보여 주는 중이라 공개하지 않습니다. 계산을 고친 뒤 --full 로 푸세요")
    base = readable_result(client, latest) if full_requested else latest
    boundary = latest_full_boundary(now).timestamp() * 1_000_000
    full = full_requested or base is None or base.full_read_at < boundary
    result = prepare_payment(connection, client, secret, read_at, base, full, payment_totals_match, outcome)
    publish_payment(connection, client, lock, result)
    outcome.write()
    return result


def record_success(client, metrics: JobMetrics, outcome: Outcome, source_database: str, labels: str) -> None:
    metrics.source_count = outcome.source_count
    metrics.mark_success(outcome.loaded_count)
    if outcome.full:
        metrics.job_name = FULL_JOB_NAME
        record_job_execution(client, str(uuid4()), metrics, labels)
        metrics.job_name = JOB_NAME
    record_job_execution(client, str(uuid4()), metrics, source_database)


def record_failure(client, metrics: JobMetrics, source_database: str, message: str) -> None:
    execution_id = str(uuid4())
    metrics.mark_failed(message)
    record_job_execution(client, execution_id, metrics, source_database)
    record_job_error(client, execution_id, metrics.job_name, source_database, message)


def report(outcome: Outcome, metrics: JobMetrics, logger) -> None:
    if outcome.missing_code:
        logger.warning("병원 코드가 없는 집계 %s줄은 어느 병원 통계에도 들어가지 않습니다", outcome.missing_code)
    if outcome.undated:
        logger.warning("등록 시각이 없는 수납 %s건은 청구 통계에 들어가지 않습니다", outcome.undated)
    logger.info(
        "통계 적재 완료: 범위=%s, 바꾼 날짜=%s, 읽은 집계=%s, 바꾼 집계=%s, 걸린 시간=%sms",
        "전체" if outcome.full else f"최근 {RECENT_DAYS}일과 바뀐 지난 날짜",
        outcome.changed_days,
        outcome.source_count,
        outcome.loaded_count,
        metrics.elapsed_ms(),
    )


def run_clinical(
    connection, client, secret: str, source_database: str, full_requested: bool, logger, metrics: JobMetrics
) -> None:
    outcome, labels = synchronize(connection, client, secret, metrics.started_at, full_requested)
    record_success(client, metrics, outcome, source_database, labels)
    report(outcome, metrics, logger)


def run_payment(
    connection, client, secret: str, read_at: int, full_requested: bool, logger, lock: dict, metrics: JobMetrics
) -> None:
    outcome = Outcome(full=False)
    published = sync_payment(connection, client, secret, metrics.started_at, read_at, full_requested, lock, outcome)
    logger.info(
        "수납 통계 공개: 결과 번호=%s, 바꾼 날짜=%s, 읽은 집계=%s, 바꾼 집계=%s",
        published.result_no,
        outcome.changed_days,
        outcome.source_count,
        outcome.loaded_count,
    )
    if outcome.missing_code:
        logger.warning("병원 코드가 없는 수납 집계 %s줄은 어느 병원 통계에도 들어가지 않습니다", outcome.missing_code)


def run(
    connection,
    client,
    secret: str,
    source_database: str,
    full_requested: bool,
    logger,
    lock: dict,
    parts: tuple[str, ...] = PARTS,
) -> int:
    target_date = datetime.now(KOREA).date().isoformat()
    metrics = JobMetrics(job_name=JOB_NAME if CLINICAL_PART in parts else PAYMENT_JOB_NAME, target_date=target_date)
    try:
        drop_leftovers(client)
        started_at = metrics.started_at = datetime.now(timezone.utc)
        connection.execute(text("SET SESSION TRANSACTION ISOLATION LEVEL REPEATABLE READ"))
        read_at = int(connection.execute(text(SOURCE_CLOCK)).scalar())
        connection.execute(text("START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY"))
        if CLINICAL_PART in parts:
            run_clinical(connection, client, secret, source_database, full_requested, logger, metrics)
        if PAYMENT_PART in parts:
            metrics = JobMetrics(job_name=PAYMENT_JOB_NAME, target_date=target_date, started_at=started_at)
            run_payment(connection, client, secret, read_at, full_requested, logger, lock, metrics)
    except Exception as error:
        write_report(classify(error, LOAD))
        message = first_line(error)
        logger.error("통계 적재 실패: 작업=%s, %s", metrics.job_name, message)
        try:
            record_failure(client, metrics, source_database, message)
        except Exception as record_error:
            logger.error("실패 기록을 남기지 못했습니다: %s", first_line(record_error))
        return 1
    finally:
        connection.execute(text("ROLLBACK"))
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="MySQL 원본에서 통계를 다시 세어 달라진 날짜만 ClickHouse 에 반영합니다.")
    parser.add_argument("--source-database", required=True, help="읽을 MySQL 데이터베이스 이름")
    parser.add_argument("--target-database", required=True, help="쓸 ClickHouse 데이터베이스 이름")
    parser.add_argument("--full", action="store_true", help="전체 기간을 다시 대조합니다")
    parser.add_argument("--part", choices=PARTS, help="한 부분만 적재합니다. 비워 두면 모두 적재합니다")
    parser.add_argument("--wait-seconds", type=int, default=0, help="앞의 적재가 끝나기를 기다릴 시간")
    parser.add_argument("--busy-exit-code", type=int, default=0, help="기다려도 앞의 적재가 안 끝났을 때의 끝값")
    parser.add_argument("--check-only", action="store_true", help="접속한 데이터베이스만 확인하고 끝냅니다")
    args = parser.parse_args()

    settings = load_settings()
    require_same_name("설정된 원본", args.source_database, settings.mysql.database)
    require_same_name("설정된 적재 대상", args.target_database, settings.clickhouse.database)
    secret = extract_treatment_daily.load_patient_key_secret()
    logger = get_logger(JOB_NAME, settings)
    client = None
    try:
        client = create_clickhouse_client(settings)
        require_same_name("접속한 적재 대상", args.target_database, client.query("SELECT currentDatabase()").first_row[0])
        with create_mysql_engine(settings).connect() as connection:
            require_same_name("접속한 원본", args.source_database, connection.execute(text("SELECT DATABASE()")).scalar())
            if args.check_only:
                logger.info("접속 확인: 원본=%s, 적재 대상=%s", args.source_database, args.target_database)
                return 0
            lock = {"name": f"{JOB_NAME}:{args.target_database}"[:64]}
            waiting = {**lock, "seconds": args.wait_seconds}
            locked = connection.execute(text("SELECT GET_LOCK(:name, :seconds)"), waiting).scalar()
            if locked is None:
                raise RuntimeError("적재 잠금을 얻다가 오류가 났습니다")
            if locked != 1:
                write_report(BUSY)
                logger.info("앞의 적재가 아직 끝나지 않아 이번 차례는 건너뜁니다")
                return args.busy_exit_code
            try:
                parts = (args.part,) if args.part else PARTS
                return run(connection, client, secret, args.source_database, args.full, logger, lock, parts)
            finally:
                connection.execute(text("SELECT RELEASE_LOCK(:name)"), lock)
    except Exception as error:
        write_report(classify(error, UNKNOWN))
        message = first_line(error)
        logger.error("통계 적재를 시작하지 못했습니다: %s", message)
        if client is not None:
            try:
                job_name = PAYMENT_JOB_NAME if args.part == PAYMENT_PART else JOB_NAME
                metrics = JobMetrics(job_name=job_name, target_date=datetime.now(KOREA).date().isoformat())
                record_failure(client, metrics, args.source_database, message)
            except Exception as record_error:
                logger.error("실패 기록을 남기지 못했습니다: %s", first_line(record_error))
        return 1


if __name__ == "__main__":
    sys.exit(main())
