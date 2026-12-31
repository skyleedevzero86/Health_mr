import hashlib
import logging
import re
import sys
import types
from collections import Counter
from dataclasses import replace
from datetime import date, datetime, timedelta, timezone
from pathlib import Path

import pytest

if "clickhouse_connect" not in sys.modules:
    try:
        import clickhouse_connect  # noqa: F401
    except ModuleNotFoundError:
        sys.modules["clickhouse_connect"] = types.ModuleType("clickhouse_connect")

from common.db_mysql import create_mysql_engine
from common.metrics import JobMetrics
from common.payment_result import PAYMENT_BASIS, RESULT_TABLE, PaymentResult
from common.statistics_tables import CATEGORY, DOCTOR_WORK, FIRST_DAY, LAST_DAY, RECEIPT, TASK, VISIT
from jobs import extract_payment_daily, extract_treatment_daily, sync_statistics, validate_data
from jobs.load_clickhouse import patient_digest, record_job_execution
from jobs.sync_statistics import (
    KOREA,
    PAYMENT,
    PAYMENT_TABLES,
    TABLES,
    Outcome,
    all_days,
    counted_days,
    different_days,
    drop_leftovers,
    first_line,
    group_days,
    needs_full,
    normalize,
    older_days,
    read_labels,
    read_last_success,
    record_success,
    replace_days,
    require_same_name,
    row_key,
    run,
    sync_table,
    build_payment_table,
    payment_totals_match,
    sync_payment,
    synchronize,
)

SQL_FOLDER = Path(__file__).resolve().parents[1] / "sql" / "clickhouse"


class RecordingClient:
    def __init__(self):
        self.commands = []
        self.inserted = []

    def command(self, sql, settings=None):
        self.commands.append(" ".join(sql.split()))

    def insert(self, table, data, column_names, settings=None):
        self.inserted.append((table, [dict(zip(column_names, row)) for row in data], settings))

    def query(self, sql, parameters=None):
        return types.SimpleNamespace(result_rows=[], first_row=["health_mr_stats_test"])


class MemoryClient:
    def __init__(self, *rows):
        self.tables = {TASK.name: list(rows)}
        self.broken_at = None

    def command(self, sql, settings=None):
        if self.broken_at and self.broken_at in sql:
            raise RuntimeError("끊김")
        words = sql.split()
        if words[0] == "CREATE":
            self.tables[words[2]] = []
        elif words[0] == "DROP":
            self.tables.pop(words[-1], None)
        else:
            day = date.fromisoformat(words[5].strip("'"))
            kept = [row for row in self.tables[words[2]] if row["metric_date"] != day]
            filled = self.tables[words[-1]] if words[3] == "REPLACE" else []
            self.tables[words[2]] = kept + [row for row in filled if row["metric_date"] == day]

    def insert(self, table, data, column_names, settings=None):
        self.tables[table] += [dict(zip(column_names, row)) for row in data]

    def query(self, sql, parameters):
        rows = [row for row in self.tables[TASK.name] if parameters["first"] <= row["metric_date"] <= parameters["last"]]
        return types.SimpleNamespace(result_rows=[row_key(TASK, row) for row in rows])


class RecordingConnection:
    def __init__(self, lock=1):
        self.executed = []
        self.answers = {"SELECT DATABASE()": "health_mr_payment_test", "SELECT GET_LOCK(:name, :seconds)": lock}
        self.answers[sync_statistics.SOURCE_CLOCK] = 1

    def __enter__(self):
        return self

    def __exit__(self, *error):
        return False

    def execute(self, statement, params=None):
        self.executed.append(str(statement))
        return types.SimpleNamespace(scalar=lambda: self.answers.get(str(statement)))


def fail_with(error):
    def fail(*args, **kwargs):
        raise error if isinstance(error, Exception) else RuntimeError(error)

    return fail


def follow_sync(monkeypatch, last_success=None, last_full=None):
    calls = []
    successes = {"sync_statistics": (last_success, "원본"), "sync_statistics_all": (last_full, "이름표")}
    monkeypatch.setattr(sync_statistics, "read_labels", lambda connection, secret: "이름표")
    monkeypatch.setattr(sync_statistics, "read_last_success", lambda client, job_name: successes[job_name])
    monkeypatch.setattr(
        sync_statistics,
        "sync_table",
        lambda connection, client, table, first, last, secret, outcome: calls.append((table.name, first, last)),
    )
    return calls


def korea(text):
    return datetime.fromisoformat(text).replace(tzinfo=KOREA)


def task_row(day, amount=1, institution="T001"):
    return {
        "metric_date": day,
        "intt_cd": institution,
        "event": "CREATED",
        "task_type": "CALL",
        "status": "OPEN",
        "assignee_id": 0,
        "assignee_name": "",
        "amount": amount,
    }


def stored(*rows):
    days = {}
    for row in rows:
        days.setdefault(row["metric_date"], Counter())[row_key(TASK, row)] += 1
    return days


def test_요청한_데이터베이스와_다르면_시작하지_않는다():
    # given
    requested, actual = "health_mr_payment_test", "health_mr"

    # when
    with pytest.raises(SystemExit) as stopped:
        require_same_name("설정된 원본", requested, actual)

    # then
    assert "시작하지 않습니다" in str(stopped.value)


def test_요청한_데이터베이스와_같으면_그대로_진행한다():
    # given
    name = "health_mr_payment_test"

    # when
    result = require_same_name("설정된 원본", name, name)

    # then
    assert result is None


@pytest.mark.parametrize("wrong", ["source", "target"])
def test_설정된_데이터베이스가_요청과_다르면_접속도_하지_않는다(monkeypatch, wrong):
    # given
    settings = types.SimpleNamespace(
        mysql=types.SimpleNamespace(database="health_mr" if wrong == "source" else "health_mr_payment_test"),
        clickhouse=types.SimpleNamespace(database="emr_analytics" if wrong == "target" else "health_mr_stats_test"),
    )
    opened = []
    monkeypatch.setattr(sync_statistics, "load_settings", lambda: settings)
    monkeypatch.setattr(sync_statistics, "create_mysql_engine", lambda value: opened.append("mysql"))
    monkeypatch.setattr(sync_statistics, "create_clickhouse_client", lambda value: opened.append("clickhouse"))
    monkeypatch.setattr(
        sys,
        "argv",
        ["sync", "--source-database", "health_mr_payment_test", "--target-database", "health_mr_stats_test"],
    )

    # when
    with pytest.raises(SystemExit):
        sync_statistics.main()

    # then
    assert opened == []


def test_원본과_적재_대상을_적지_않으면_실행되지_않는다(monkeypatch):
    # given
    monkeypatch.setattr(sys, "argv", ["sync"])

    # when
    with pytest.raises(SystemExit) as stopped:
        sync_statistics.main()

    # then
    assert stopped.value.code == 2


@pytest.mark.parametrize(
    ("last_full", "labels", "expected"),
    [
        (None, "가", True),
        ("2026-12-27T03:00:10", "가", False),
        ("2026-12-27T02:59:00", "가", True),
        ("2026-12-26T03:00:10", "가", True),
        ("2026-12-27T03:00:10", "나", True),
    ],
)
def test_첫_적재와_새벽_세시_뒤와_이름표가_바뀐_때에_전체를_대조한다(last_full, labels, expected):
    # given
    now = korea("2026-12-27T14:30:00")
    last = korea(last_full) if last_full else None

    # when
    result = needs_full(last, "가", now, labels)

    # then
    assert result is expected


def test_새벽_세시_전에는_어제_새벽의_전체_대조로_충분하다():
    # given
    now = korea("2026-12-27T02:30:00")
    last = korea("2026-12-26T03:00:10")

    # when
    result = needs_full(last, "가", now, "가")

    # then
    assert result is False


def test_이어진_날짜는_묶고_멀리_떨어진_날짜와_긴_기간은_나눈다():
    # given
    near = [date(2026, 1, 1), date(2026, 1, 3), date(2026, 1, 3), date(2026, 3, 1)]
    long = [date(2025, 1, 1) + timedelta(days=index) for index in range(401)]

    # when
    near_groups = group_days(near)
    long_groups = group_days(long)

    # then
    assert near_groups == [(date(2026, 1, 1), date(2026, 1, 3)), (date(2026, 3, 1), date(2026, 3, 1))]
    assert long_groups == [(long[0], long[399]), (long[400], long[400])]


def test_값이_다르거나_한쪽에만_있는_날짜만_고른다():
    # given
    same, changed, added, removed = (date(2026, 12, day) for day in (1, 2, 3, 4))
    source = {same: [task_row(same)], changed: [task_row(changed, 2)], added: [task_row(added)]}
    already = stored(task_row(same), task_row(changed, 1), task_row(removed))

    # when
    days = different_days(TASK, source, already)

    # then
    assert days == [changed, added, removed]


def test_병원이_다르면_건수가_같아도_다른_자료로_본다():
    # given
    day = date(2026, 12, 1)

    # when
    days = different_days(TASK, {day: [task_row(day, institution="T001")]}, stored(task_row(day, institution="T002")))

    # then
    assert days == [day]


def test_달라진_날짜는_임시_표에서_바꾸고_없어진_날짜는_지운다():
    # given
    client = RecordingClient()
    kept, removed = date(2026, 12, 2), date(2026, 12, 4)

    # when
    loaded = replace_days(client, TASK, [kept, removed], {kept: [task_row(kept, 3)]})

    # then
    temporary = client.inserted[0][0]
    assert loaded == 1
    assert client.inserted[0][1] == [task_row(kept, 3)]
    assert client.inserted[0][2] == {"max_partitions_per_insert_block": 0}
    assert client.commands == [
        f"CREATE TABLE {temporary} AS analytics_task_daily",
        f"ALTER TABLE analytics_task_daily REPLACE PARTITION '2026-12-02' FROM {temporary}",
        "ALTER TABLE analytics_task_daily DROP PARTITION '2026-12-04'",
        f"DROP TABLE IF EXISTS {temporary}",
    ]


def test_넣다가_실패해도_임시_표는_남기지_않고_원래_표는_건드리지_않는다():
    # given
    client = RecordingClient()
    client.insert = lambda **kwargs: (_ for _ in ()).throw(RuntimeError("끊김"))
    day = date(2026, 12, 2)

    # when
    with pytest.raises(RuntimeError):
        replace_days(client, TASK, [day], {day: [task_row(day)]})

    # then
    assert client.commands[-1].startswith("DROP TABLE IF EXISTS analytics_task_daily_sync_")
    assert not any("PARTITION" in command for command in client.commands)


def test_임시_표를_지우다_또_실패해도_처음_오류를_알린다():
    # given
    client = RecordingClient()
    client.insert = fail_with("메모리 부족")
    client.command = lambda sql, settings=None: fail_with("연결 끊김")() if sql.startswith("DROP") else None
    day = date(2026, 12, 2)

    # when
    with pytest.raises(RuntimeError) as failed:
        replace_days(client, TASK, [day], {day: [task_row(day)]})

    # then
    assert str(failed.value) == "메모리 부족"


def test_날짜를_바꾸다_끊겨도_다시_돌리면_원본과_같아진다(monkeypatch):
    # given
    emptied, changed = date(2026, 12, 2), date(2026, 12, 4)
    client = MemoryClient(task_row(emptied, 1), task_row(changed, 2))
    monkeypatch.setattr(sync_statistics, "read_source", lambda *args: {changed: [task_row(changed, 3)]})
    client.broken_at = f"PARTITION '{changed}'"

    # when
    with pytest.raises(RuntimeError):
        sync_table(None, client, TASK, emptied, changed, "비밀", Outcome(full=False))
    halfway = client.tables[TASK.name]
    client.broken_at = None
    outcome = Outcome(full=False)
    sync_table(None, client, TASK, emptied, changed, "비밀", outcome)

    # then
    assert halfway == [task_row(changed, 2)]
    assert client.tables == {TASK.name: [task_row(changed, 3)]}
    assert outcome.changed_days == 1


def test_중간에_꺼져서_남은_임시_표는_다음_실행이_지운다():
    # given
    client = RecordingClient()
    leftover = f"analytics_task_daily_sync_{'0' * 32}"
    client.query = lambda sql: types.SimpleNamespace(result_rows=[(leftover,)])

    # when
    drop_leftovers(client)

    # then
    assert client.commands == [f"DROP TABLE IF EXISTS {leftover}"]


def test_전체_대조는_최근_날짜부터_거꾸로_맞춘다(monkeypatch):
    # given
    calls = follow_sync(monkeypatch)
    old, recent = date(2024, 2, 29), date(2026, 12, 27)
    monkeypatch.setattr(sync_statistics, "all_days", lambda connection, client, tables: {old, recent})

    # when
    connection = types.SimpleNamespace(execute=lambda statement: types.SimpleNamespace(scalar=lambda: 2))
    outcome, _ = synchronize(connection, None, "비밀", korea("2026-12-27T14:30:00"), False)

    # then
    assert outcome.full is True
    assert outcome.undated == 2
    assert calls == [(table.name, day, day) for day in (recent, old) for table in TABLES]


def test_매분_적재는_최근_31일과_그동안_바뀐_지난_날짜만_다시_센다(monkeypatch):
    # given
    last_success = korea("2026-12-27T14:29:00")
    calls = follow_sync(monkeypatch, last_success, korea("2026-12-27T03:00:10"))
    recent, changed = date(2026, 11, 27), date(2025, 7, 14)
    asked = set()

    def older_days(connection, client, table, since, before):
        asked.add((since, before))
        return {changed} if table is VISIT else set()

    monkeypatch.setattr(sync_statistics, "older_days", older_days)

    # when
    outcome, _ = synchronize(None, None, "비밀", korea("2026-12-27T14:30:00"), False)

    # then
    assert outcome.full is False
    assert asked == {(last_success - timedelta(minutes=10), recent)}
    assert calls == [
        call
        for table in TABLES
        for call in [(table.name, recent, LAST_DAY)] + ([(table.name, changed, changed)] if table is VISIT else [])
    ]


def test_지난_날짜는_한국_시각으로_견주고_최근_31일은_뺀다():
    # given
    changed, recent = date(2025, 7, 14), date(2026, 11, 27)
    asked = []

    def execute(statement, params):
        asked.append(params)
        return [(changed,), (recent,), (date(1969, 12, 31),), (None,)]

    connection = types.SimpleNamespace(execute=execute)

    # when
    days = older_days(connection, None, VISIT, datetime(2026, 12, 27, 5, 20, tzinfo=timezone.utc), recent)

    # then
    assert days == {changed}
    assert asked == [{"since": datetime(2026, 12, 27, 14, 20), "recent": recent}] * len(VISIT.touched)


def test_전체_대조는_저장소에만_남은_날짜와_날짜를_모르는_건수를_모으는_날도_본다():
    # given
    kept, vanished = date(2026, 12, 27), date(2025, 7, 14)
    connection = types.SimpleNamespace(execute=lambda statement, params: [(kept,), (None,)])
    client = types.SimpleNamespace(query=lambda sql: types.SimpleNamespace(result_rows=[(vanished,)]))

    # when
    days = all_days(connection, client, PAYMENT_TABLES)

    # then
    assert days == {kept, vanished, FIRST_DAY}


@pytest.mark.parametrize(
    ("row", "expected"),
    [
        ((0, ""), (None, "")),
        ((1798349940, "이름표"), (datetime(2026, 12, 27, 5, 39, tzinfo=timezone.utc), "이름표")),
    ],
)
def test_성공_기록이_없으면_마지막_성공을_비워_두고_있으면_시각과_이름표를_읽는다(row, expected):
    # given
    client = types.SimpleNamespace(query=lambda sql, parameters: types.SimpleNamespace(first_row=row))

    # when
    last = read_last_success(client, "sync_statistics")

    # then
    assert last == expected


def test_날짜별_건수가_원본과_다르면_그_날짜를_다시_센다():
    # given
    paid, same = date(2025, 7, 14), date(2025, 7, 15)
    connection = types.SimpleNamespace(execute=lambda statement, params: [(paid, "T001", 2), (same, "T001", 2)])
    already = types.SimpleNamespace(result_rows=[(paid, "T001", 1), (same, "T001", 2)])
    client = types.SimpleNamespace(query=lambda sql, parameters: already)

    # when
    days = counted_days(connection, client, CATEGORY.counted[0], date(2026, 11, 27))

    # then
    assert days == {paid}


def test_적재가_실패하면_실패_기록만_남기고_성공으로_적지_않는다(monkeypatch):
    # given
    client, connection = RecordingClient(), RecordingConnection()
    monkeypatch.setattr(sync_statistics, "synchronize", fail_with("없는 칸"))

    # when
    code = run(connection, client, "비밀", "원본", False, logging.getLogger("시험"), {})

    # then
    assert code == 1
    assert [(table, rows[0].get("status")) for table, rows, _ in client.inserted] == [
        ("etl_job_execution", "FAILED"),
        ("etl_job_error", None),
    ]
    assert client.inserted[1][1][0]["error_message"] == "RuntimeError: 없는 칸"
    assert connection.executed[-1] == "ROLLBACK"


@pytest.mark.parametrize(("options", "expected"), (([], 0), (["--busy-exit-code", "99"], 99)))
def test_앞의_적재가_돌고_있으면_읽지도_쓰지도_않고_정한_끝값으로_끝난다(monkeypatch, options, expected):
    # given
    client, connection = RecordingClient(), RecordingConnection(lock=0)
    settings = types.SimpleNamespace(
        mysql=types.SimpleNamespace(database="health_mr_payment_test"),
        clickhouse=types.SimpleNamespace(database="health_mr_stats_test"),
    )
    monkeypatch.setenv("ANALYTICS_PATIENT_KEY_SECRET", "비밀")
    monkeypatch.setattr(sync_statistics, "load_settings", lambda: settings)
    monkeypatch.setattr(sync_statistics, "get_logger", lambda name, value: logging.getLogger("시험"))
    monkeypatch.setattr(sync_statistics, "create_clickhouse_client", lambda value: client)
    monkeypatch.setattr(
        sync_statistics, "create_mysql_engine", lambda value: types.SimpleNamespace(connect=lambda: connection)
    )
    monkeypatch.setattr(
        sys,
        "argv",
        ["sync", "--source-database", "health_mr_payment_test", "--target-database", "health_mr_stats_test", *options],
    )

    # when
    code = sync_statistics.main()

    # then
    assert code == expected
    assert connection.executed == ["SELECT DATABASE()", "SELECT GET_LOCK(:name, :seconds)"]
    assert client.commands == [] and client.inserted == []


def start_main(monkeypatch, connection, client, *options):
    settings = types.SimpleNamespace(
        mysql=types.SimpleNamespace(database="health_mr_payment_test"),
        clickhouse=types.SimpleNamespace(database="health_mr_stats_test"),
    )
    monkeypatch.setenv("ANALYTICS_PATIENT_KEY_SECRET", "비밀")
    monkeypatch.setattr(sync_statistics, "load_settings", lambda: settings)
    monkeypatch.setattr(sync_statistics, "get_logger", lambda name, value: logging.getLogger("시험"))
    monkeypatch.setattr(sync_statistics, "create_clickhouse_client", lambda value: client)
    monkeypatch.setattr(
        sync_statistics, "create_mysql_engine", lambda value: types.SimpleNamespace(connect=lambda: connection)
    )
    names = ["--source-database", "health_mr_payment_test", "--target-database", "health_mr_stats_test"]
    monkeypatch.setattr(sys, "argv", ["sync", *names, *options])
    return sync_statistics.main()


@pytest.mark.parametrize(
    ("options", "job_name"), (([], "sync_statistics"), (["--part", "payment"], "sync_payment_statistics"))
)
def test_잠금을_얻다가_오류가_나면_바쁜_것으로_넘기지_않고_그_작업의_실패로_남긴다(monkeypatch, options, job_name):
    # given
    client = RecordingClient()

    # when
    code = start_main(monkeypatch, RecordingConnection(lock=None), client, "--busy-exit-code", "99", *options)

    # then
    assert code == 1
    assert (client.inserted[0][1][0]["job_name"], client.inserted[0][1][0]["status"]) == (job_name, "FAILED")


@pytest.mark.parametrize(("options", "parts"), (([], ("clinical", "payment")), (["--part", "clinical"], ("clinical",))))
def test_고른_부분과_기다릴_시간을_그대로_넘긴다(monkeypatch, options, parts):
    # given
    connection, seen, waited = RecordingConnection(), [], []
    execute = connection.execute
    connection.execute = lambda statement, params=None: waited.append((params or {}).get("seconds")) or execute(statement)
    monkeypatch.setattr(sync_statistics, "run", lambda *args: seen.append(args[-1]) or 0)

    # when
    code = start_main(monkeypatch, connection, RecordingClient(), "--wait-seconds", "300", *options)

    # then
    assert code == 0
    assert seen == [parts]
    assert 300 in waited


def test_청구_통계의_날짜는_수납_등록_시각으로만_정한다():
    # given
    [query] = PAYMENT.queries

    # when
    dated = PAYMENT.days

    # then
    assert dated == (("payment", "created_date"),)
    assert "DATE(p.created_date)" in query and "payment_date" not in query


def test_세는_조회문이_바뀌면_이름표가_달라져_전체를_대조한다(monkeypatch):
    # given
    monkeypatch.setattr(sync_statistics, "read_rows", lambda connection, query: [])
    before = read_labels(None, "비밀")
    changed = replace(TASK, queries=(TASK.queries[0] + " ", *TASK.queries[1:]))

    # when
    same = read_labels(None, "비밀")
    monkeypatch.setattr(sync_statistics, "TABLES", (*TABLES[:-1], changed))
    after = read_labels(None, "비밀")

    # then
    assert same == before
    assert after != before


@pytest.mark.parametrize(("undated", "warnings"), [(0, 0), (3, 1)])
def test_등록_시각이_없는_수납은_빠진_건수를_알린다(monkeypatch, caplog, undated, warnings):
    # given
    outcome = Outcome(full=True, undated=undated)
    monkeypatch.setattr(sync_statistics, "synchronize", lambda *args: (outcome, "이름표"))
    monkeypatch.setattr(sync_statistics, "sync_payment", lambda *args: PaymentResult(2, 1, 2))

    # when
    with caplog.at_level(logging.WARNING):
        code = run(RecordingConnection(), RecordingClient(), "비밀", "원본", False, logging.getLogger("시험"), {})

    # then
    assert code == 0
    assert sum("등록 시각이 없는 수납 3건" in record.message for record in caplog.records) == warnings


def test_비밀번호에_주소에_쓰는_기호가_있어도_그대로_접속한다():
    # given
    mysql = types.SimpleNamespace(username="계정", password="가@나:다/라", host="127.0.0.1", port=3306, database="원본")

    # when
    url = create_mysql_engine(types.SimpleNamespace(mysql=mysql)).url

    # then
    assert (url.password, url.host, url.port, url.database) == ("가@나:다/라", "127.0.0.1", 3306, "원본")
    assert url.query["charset"] == "utf8mb4"


def test_숫자_칸은_정수로_바꾸고_퇴근_전은_빈_값으로_둔다():
    # given
    row = {
        "metric_date": "2026-12-27",
        "intt_cd": "T001",
        "doctor_id": "7",
        "doctor_name": "김하늘",
        "first_started": 10,
        "last_started": 20,
        "finished": None,
    }

    # when
    result = normalize(DOCTOR_WORK, row)

    # then
    assert row_key(DOCTOR_WORK, result) == (date(2026, 12, 27), "T001", 7, "김하늘", 10, 20, None)


def test_전체_대조가_끝나면_전체_기록과_이번_기록이_함께_남는다():
    # given
    client = RecordingClient()
    metrics = JobMetrics(job_name="sync_statistics", target_date="2026-12-27")

    # when
    record_success(client, metrics, Outcome(full=True, source_count=5, loaded_count=3), "원본", "이름표")
    record_success(client, metrics, Outcome(full=False), "원본", "이름표")

    # then
    rows = [row for _, inserted, _ in client.inserted for row in inserted]
    assert [(row["job_name"], row["status"], row["input_file"]) for row in rows] == [
        ("sync_statistics_all", "SUCCESS", "이름표"),
        ("sync_statistics", "SUCCESS", "원본"),
        ("sync_statistics", "SUCCESS", "원본"),
    ]


def test_실행_시각은_시간대를_붙여_넣어_어느_컴퓨터에서_돌려도_같다():
    # given
    client = RecordingClient()
    metrics = JobMetrics(job_name="load_payment_daily", target_date="2026-12-27")
    metrics.mark_success(1)

    # when
    record_job_execution(client, "id", metrics, "파일")

    # then
    row = client.inserted[0][1][0]
    assert row["started_at"].tzinfo == timezone.utc
    assert row["finished_at"].tzinfo == timezone.utc


def test_환자_키가_바뀌면_대조용_값도_바뀌고_순서와_겹침은_상관없다():
    # given
    first, second = ["가", "나"], ["가", "다"]

    # when
    digests = patient_digest(first), patient_digest(["나", "가", "가"]), patient_digest(second), patient_digest([])

    # then
    assert digests[0] == digests[1]
    assert digests[0] != digests[2]
    assert digests[3] == ""


def test_오류는_첫_줄만_짧게_남긴다():
    # given
    error = RuntimeError("연결 거절\n[SQL: SELECT 1]")

    # when
    message = first_line(error)

    # then
    assert message == "RuntimeError: 연결 거절"


@pytest.mark.parametrize("table", (*TABLES, *PAYMENT_TABLES), ids=lambda table: table.name)
def test_모든_통계는_병원_코드를_담고_표_정의의_칸과_이름이_같다(table):
    # given
    definition = (SQL_FOLDER / f"{table.name}.sql").read_text(encoding="utf-8")

    # when
    columns = re.findall(r"^\s{4}([a-z_]+) (?:Date|UInt|String|LowCard|Nullable)", definition, re.M)

    # then
    assert "intt_cd" in table.columns
    assert set(table.columns) <= set(columns)
    assert set(columns) - set(table.columns) <= {"unique_patient_state"}


@pytest.mark.parametrize("table", (VISIT, CATEGORY, DOCTOR_WORK, TASK, RECEIPT), ids=lambda table: table.name)
def test_새_통계_표에는_환자를_가리키는_칸이_없다(table):
    # given
    forbidden = ("patient", "tel", "birth", "address")

    # when
    found = [column for column in table.columns if any(word in column for word in forbidden)]

    # then
    assert found == []


@pytest.mark.parametrize("query", (extract_payment_daily.EXTRACT_SQL, extract_treatment_daily.EXTRACT_SQL, extract_treatment_daily.PATIENT_KEY_SQL))
def test_옛_추출문은_실제_표와_칸_이름을_쓰고_날짜를_범위로_고른다(query):
    # given
    wrong = ("Payment`", "createdDate", ":target_date")

    # when
    found = [word for word in wrong if word in query]

    # then
    assert found == []
    assert ":start" in query and ":end" in query


def test_빈_데이터베이스에서도_표를_만든_뒤에_칸을_더한다():
    # given
    names = sorted(path.name for path in SQL_FOLDER.glob("*.sql"))

    # when
    altering = [name for name in names if "ALTER TABLE" in (SQL_FOLDER / name).read_text(encoding="utf-8")]

    # then
    assert altering == names[-len(altering):]


def test_수납_거래는_직원이_처리한_기록만_금액으로_세고_짐작해_채운_옛_기록은_건수로만_알린다():
    # given
    collected, zero_paid, undated = RECEIPT.queries

    # when
    recorded = "t.actor_id IS NOT NULL"

    # then
    assert recorded in collected and recorded in validate_data.MYSQL_RECEIPT_SQL
    assert f"NOT ({recorded})" in undated
    assert "payment_date" not in collected and "SUM" not in undated.upper() and "SUM" not in zero_paid.upper()


def test_영원_완납은_완료_시각의_날짜로만_세고_없으면_날짜를_대신_채우지_않는다():
    # given
    zero_paid = RECEIPT.queries[1]

    # when
    selected = zero_paid.split("FROM payment p")[0]

    # then
    assert "DATE(p.approval_date) AS metric_date" in selected
    assert "COALESCE(p.approval_date" not in zero_paid
    assert "created_date" not in "".join(RECEIPT.queries[1:])


def billed_row(day, unpaid=0, institution="T001", status="PARTIAL"):
    return dict(zip(PAYMENT.columns, (day, institution, status, 1, 5_000, unpaid)))


def receipt_row(day, amount=1_000, institution="T001", event="COLLECT", method="CARD", hour=9):
    return dict(zip(RECEIPT.columns, (day, hour, institution, event, method, 1, amount)))


OLD = date(2025, 7, 14)


def compared(monkeypatch, source, stored, full=False):
    asked = []

    def inside(rows, first, last):
        return [row for row in rows if first <= row["metric_date"] <= last]

    def original(table):
        return PAYMENT if table.name.startswith(PAYMENT.name) else RECEIPT

    def read_source(connection, table, first, last, secret):
        asked.append((original(table).name, first, last))
        days = {}
        for row in inside(source.get(original(table).name, []), first, last):
            days.setdefault(row["metric_date"], []).append(row)
        return days

    def read_stored(client, table, first, last):
        days = {}
        for row in inside(stored.get(original(table).name, []), first, last):
            days.setdefault(row["metric_date"], Counter())[row_key(table, row)] += 1
        return days

    monkeypatch.setattr(sync_statistics, "read_source", read_source)
    monkeypatch.setattr(sync_statistics, "read_stored", read_stored)
    base = PaymentResult(READ_AT, 7, READ_AT)
    return sync_statistics.payment_changes(None, None, base, full, "비밀", Outcome(full=full)), asked


@pytest.mark.parametrize(
    ("table", "source", "stored"),
    [
        (PAYMENT, [billed_row(OLD, 1_100)], [billed_row(OLD, 1_000)]),
        (PAYMENT, [billed_row(OLD, status="PARTIAL")], [billed_row(OLD, status="UNPAID")]),
        (
            PAYMENT,
            [billed_row(OLD, 1_100, "T001"), billed_row(OLD, 900, "T002")],
            [billed_row(OLD, 1_000, "T001"), billed_row(OLD, 1_000, "T002")],
        ),
        (RECEIPT, [receipt_row(OLD, method="CASH")], [receipt_row(OLD, method="CARD")]),
        (RECEIPT, [receipt_row(OLD, hour=20)], [receipt_row(OLD, hour=9)]),
        (RECEIPT, [receipt_row(OLD, 0, event="ZERO_PAID", method="")], []),
        (RECEIPT, [], [receipt_row(OLD, 0, event="ZERO_PAID", method="")]),
    ],
    ids=("남은_돈", "상태", "병원끼리_상쇄", "결제_수단", "거래_시간", "영원_완납", "영원_완납이_풀림"),
)
@pytest.mark.parametrize("full", (False, True))
def test_수정_시각과_건수에_안_드러나는_지난_변경도_평소와_전체_적재가_찾는다(monkeypatch, table, source, stored, full):
    # given
    rows = {day["metric_date"]: [] for day in stored} | {day["metric_date"]: source for day in source}

    # when
    changes, _ = compared(monkeypatch, {table.name: source}, {table.name: stored}, full)

    # then
    assert changes == {PAYMENT.name: {}, RECEIPT.name: {}} | {table.name: rows}


def test_평소_적재와_전체_대조는_날짜를_모르는_하루만_빼고_같은_구간을_한_번에_읽는다(monkeypatch):
    # given
    usual, whole = compared(monkeypatch, {}, {})[1], compared(monkeypatch, {}, {}, True)[1]

    # when
    begins = {name: first for name, first, _ in usual}

    # then
    assert whole == [(PAYMENT.name, FIRST_DAY, LAST_DAY), (RECEIPT.name, FIRST_DAY, LAST_DAY)]
    assert begins == {PAYMENT.name: FIRST_DAY, RECEIPT.name: FIRST_DAY + timedelta(days=1)}
    assert [last for _, _, last in usual] == [LAST_DAY, LAST_DAY]


def test_집계가_모두_같으면_다시_쓸_날짜가_없다(monkeypatch):
    # given
    same = {PAYMENT.name: [billed_row(OLD, 1_000)], RECEIPT.name: [receipt_row(OLD)]}

    # when
    changes, _ = compared(monkeypatch, same, same)

    # then
    assert changes == {PAYMENT.name: {}, RECEIPT.name: {}}


@pytest.mark.parametrize("full", (False, True))
def test_날짜를_모르는_건수는_전체_대조_때만_견준다(monkeypatch, full):
    # given
    missing = {RECEIPT.name: [receipt_row(FIRST_DAY, 0, event="RECORD_MISSING", method="", hour=0)]}

    # when
    changes, asked = compared(monkeypatch, missing, {}, full)

    # then
    assert bool(changes[RECEIPT.name]) == full
    assert any(name == RECEIPT.name and first == FIRST_DAY for name, first, _ in asked) == full


READ_AT = 1798349460000000


def payment_connection(holds=1):
    answers = {sync_statistics.SOURCE_CLOCK: READ_AT + 5, sync_statistics.HOLDS_LOCK: holds}
    return types.SimpleNamespace(execute=lambda sql, params=None: types.SimpleNamespace(scalar=lambda: answers[str(sql)]))


def follow_payment(monkeypatch, base, changes, matches=(True,)):
    built, ranges, answers = [], [], list(matches)

    def payment_changes(connection, client, base, whole, *args):
        ranges.append(whole)
        return {table.name: dict(changes) for table in PAYMENT_TABLES}

    monkeypatch.setattr(sync_statistics, "latest_result", lambda client: base)
    monkeypatch.setattr(sync_statistics, "payment_changes", payment_changes)
    monkeypatch.setattr(
        sync_statistics, "build_payment_table", lambda client, table, number, *args: built.append((table.name, number))
    )
    monkeypatch.setattr(sync_statistics, "payment_totals_match", lambda *args: answers.pop(0))
    return built, ranges


def publish(client, connection, read_at=READ_AT, full=False):
    now = datetime(2026, 12, 27, 5, 31, tzinfo=timezone.utc)
    return sync_payment(connection, client, "비밀", now, read_at, full, {"name": "잠금"}, Outcome(full=False))


@pytest.mark.parametrize("read_at", (READ_AT - 1, READ_AT))
def test_원본을_읽은_때가_이미_공개한_결과보다_늦지_않으면_아무것도_만들지_않는다(monkeypatch, read_at):
    # given
    client = RecordingClient()
    built, ranges = follow_payment(monkeypatch, PaymentResult(READ_AT, 7, READ_AT), {date(2026, 12, 27): [{}]})

    # when
    with pytest.raises(RuntimeError, match="늦지 않아"):
        publish(client, payment_connection(), read_at)

    # then
    assert (built, ranges, client.inserted) == ([], [], [])


@pytest.mark.parametrize(
    ("holds", "matches", "message"), [(0, (True,), "잠금을 잃어"), (1, (False, False), "합계가 원본과 달라")]
)
def test_잠금을_잃었거나_합계가_다르면_두_표를_다_만들었어도_공개하지_않는다(monkeypatch, holds, matches, message):
    # given
    client = RecordingClient()
    base = PaymentResult(READ_AT - 60_000_000, 7, READ_AT - 60_000_000)
    built, _ = follow_payment(monkeypatch, base, {date(2026, 12, 27): [{}]}, matches)

    # when
    with pytest.raises(RuntimeError, match=message):
        publish(client, payment_connection(holds))

    # then
    assert {name for name, _ in built} == {table.name for table in PAYMENT_TABLES}
    assert client.inserted == []


@pytest.mark.parametrize(("changes", "number"), [({}, 7), ({date(2026, 12, 27): [{}]}, READ_AT + 5)])
def test_바뀐_것이_없으면_앞_번호를_다시_쓰고_있으면_새_번호로_한_줄만_공개한다(monkeypatch, changes, number):
    # given
    client = RecordingClient()
    base = PaymentResult(READ_AT - 60_000_000, 7, READ_AT - 60_000_000)
    built, _ = follow_payment(monkeypatch, base, changes)

    # when
    publish(client, payment_connection())

    # then
    assert built == ([(table.name, number) for table in PAYMENT_TABLES] if changes else [])
    [(table, rows, _)] = client.inserted
    assert table == RESULT_TABLE
    assert rows == [
        {"basis": PAYMENT_BASIS, "read_at": READ_AT, "result_no": number, "full_read_at": base.full_read_at}
    ]


def test_최근_날짜만_맞춘_합계가_원본과_다르면_전체를_다시_맞춘다(monkeypatch):
    # given
    client = RecordingClient()
    base = PaymentResult(READ_AT - 60_000_000, 7, READ_AT - 60_000_000)
    _, ranges = follow_payment(monkeypatch, base, {}, (False, True))

    # when
    result = publish(client, payment_connection())

    # then
    assert ranges == [False, True]
    assert result.full_read_at == READ_AT


def test_수납을_세는_조회문을_바꾸면_기준_이름도_바꿔야_하고_앱도_같은_이름을_쓴다():
    # given
    queries = "\n".join(query for table in PAYMENT_TABLES for query in table.queries)
    repository = "ClickHousePaymentStatisticsRepository.java"
    [source] = (SQL_FOLDER.parents[2] / "emr-finance" / "src" / "main").rglob(repository)

    # when
    digest = hashlib.sha256(" ".join(queries.split()).encode("utf-8")).hexdigest()[:16]

    # then
    assert (PAYMENT_BASIS, digest) == ("billed-by-created-date.received-by-transaction-date.v1", "d0f8a4e3ece93295")
    assert f'BASIS = "{PAYMENT_BASIS}"' in source.read_text(encoding="utf-8")


def test_수납_공개가_실패해도_다른_통계의_성공_기록은_그대로_남고_수납만_실패로_적는다(monkeypatch):
    # given
    client = RecordingClient()
    monkeypatch.setattr(sync_statistics, "synchronize", lambda *args: (Outcome(full=True), "이름표"))
    monkeypatch.setattr(sync_statistics, "sync_payment", fail_with("늦지 않음"))

    # when
    code = run(RecordingConnection(), client, "비밀", "원본", False, logging.getLogger("시험"), {})

    # then
    assert code == 1
    rows = [row for table, inserted, _ in client.inserted if table == "etl_job_execution" for row in inserted]
    assert [(row["job_name"], row["status"]) for row in rows] == [
        ("sync_statistics_all", "SUCCESS"),
        ("sync_statistics", "SUCCESS"),
        ("sync_payment_statistics", "FAILED"),
    ]


@pytest.mark.parametrize(
    ("part", "called", "recorded"),
    (
        ("clinical", ["진료"], ["sync_statistics"]),
        ("payment", ["수납"], []),
    ),
)
def test_한_부분만_고르면_다른_부분은_읽지도_기록하지도_않는다(monkeypatch, part, called, recorded):
    # given
    client, seen = RecordingClient(), []
    monkeypatch.setattr(
        sync_statistics, "synchronize", lambda *args: seen.append("진료") or (Outcome(full=False), "이름표")
    )
    monkeypatch.setattr(
        sync_statistics, "sync_payment", lambda *args: seen.append("수납") or PaymentResult(READ_AT, 7, READ_AT)
    )

    # when
    code = run(RecordingConnection(), client, "비밀", "원본", False, logging.getLogger("시험"), {}, (part,))

    # then
    assert code == 0
    assert seen == called
    assert [row["job_name"] for _, rows, _ in client.inserted for row in rows] == recorded


def test_수납만_돌리다_실패하면_수납_작업_이름으로_실패를_적는다(monkeypatch):
    # given
    client = RecordingClient()
    monkeypatch.setattr(sync_statistics, "sync_payment", fail_with("없는 칸"))

    # when
    code = run(RecordingConnection(), client, "비밀", "원본", False, logging.getLogger("시험"), {}, ("payment",))

    # then
    assert code == 1
    assert client.inserted[0][1][0]["job_name"] == "sync_payment_statistics"
    assert client.inserted[0][1][0]["status"] == "FAILED"


@pytest.mark.parametrize("full", (True, False))
@pytest.mark.parametrize(("changes", "number"), [({}, 7), ({date(2025, 7, 14): [{}]}, READ_AT + 5)])
def test_전체를_다시_만들라고_해도_모든_줄이_같으면_새_표를_만들지_않는다(monkeypatch, full, changes, number):
    # given
    base = PaymentResult(READ_AT - 60_000_000, 7, READ_AT - 60_000_000)
    built, ranges = follow_payment(monkeypatch, base, changes)

    # when
    result = publish(RecordingClient(), payment_connection(), full=full)

    # then
    assert ranges == [full]
    assert built == ([(table.name, number) for table in PAYMENT_TABLES] if changes else [])
    assert (result.result_no, result.full_read_at) == (number, READ_AT if full else base.full_read_at)


def test_모든_줄이_같아도_합계가_원본과_다르면_공개하지_않는다(monkeypatch):
    # given
    client = RecordingClient()
    base = PaymentResult(READ_AT - 60_000_000, 7, READ_AT - 60_000_000)
    built, _ = follow_payment(monkeypatch, base, {}, (False,))

    # when
    with pytest.raises(RuntimeError, match="합계가 원본과 달라"):
        publish(client, payment_connection(), full=True)

    # then
    assert (built, client.inserted) == ([], [])


@pytest.mark.parametrize("broken", [table.name for table in PAYMENT_TABLES])
@pytest.mark.parametrize("code", (16, 32, 33, 40, 47, 60, 107, 117, 226, 228, 246, 271))
def test_앞_결과의_두_표_가운데_하나라도_없거나_망가졌으면_원본만으로_새로_만든다(monkeypatch, broken, code):
    # given
    built, seen, asked = full_with_failing_table(monkeypatch, broken, f"received ClickHouse error code {code}")

    # when
    result = publish(asked, payment_connection(), full=True)

    # then
    assert result.result_no == READ_AT + 5
    assert seen == [(None, True)]
    assert built == [(table.name, READ_AT + 5) for table in PAYMENT_TABLES]


@pytest.mark.parametrize("message", ("error code 209", "error code 210", "error code 241", "error code 516", "연결 끊김"))
def test_잠깐의_서버_오류면_앞_결과가_망가진_것으로_보지_않고_표를_만들지_않은_채_멈춘다(monkeypatch, message):
    # given
    client_table = PAYMENT_TABLES[-1].name
    built, seen, asked = full_with_failing_table(monkeypatch, client_table, message)

    # when
    with pytest.raises(RuntimeError, match=message):
        publish(asked, payment_connection(), full=True)

    # then
    assert (built, seen, asked.inserted) == ([], [], [])


def test_앞_결과를_확인할_때_두_표의_모든_칸을_읽는다():
    # given
    asked = []
    client = types.SimpleNamespace(query=asked.append)
    base = PaymentResult(READ_AT, 7, READ_AT)

    # when
    result = sync_statistics.readable_result(client, base)

    # then
    assert result == base
    assert asked == [
        f"SELECT sum(cityHash64({', '.join(table.columns)})) FROM {table.name}_r7" for table in PAYMENT_TABLES
    ]


def full_with_failing_table(monkeypatch, broken, message):
    built, _ = follow_payment(monkeypatch, PaymentResult(READ_AT - 60_000_000, 7, READ_AT - 60_000_000), {})
    client, seen = RecordingClient(), []

    def query(sql, parameters=None):
        if sql.endswith(f" {broken}_r7"):
            raise RuntimeError(message)
        return types.SimpleNamespace(result_rows=[])

    def payment_changes(connection, client, base, whole, *args):
        seen.append((base, whole))
        return {table.name: {} for table in PAYMENT_TABLES}

    client.query = query
    monkeypatch.setattr(sync_statistics, "payment_changes", payment_changes)
    return built, seen, client


class AnsweringClient(RecordingClient):
    def __init__(self, stored, sums=((3, 9), (3, 9))):
        super().__init__()
        self.stored, self.sums = stored, list(sums)

    def command(self, sql, parameters=None):
        self.commands.append((" ".join(sql.split()), parameters))

    def query(self, sql, parameters=None):
        if "cityHash64" in sql:
            return types.SimpleNamespace(first_row=self.sums.pop(0))
        return types.SimpleNamespace(result_rows=self.stored)


PAID_DAY = date(2026, 12, 27)
PAID_ROW = dict(
    metric_date=PAID_DAY, intt_cd="T001", payment_status="PAID", payment_count=1, total_amount=30000, unpaid_amount=0
)


def test_새_표에는_안_바뀐_날짜만_옮기고_바뀐_날짜는_원본으로_넣는다():
    # given
    client = AnsweringClient([tuple(PAID_ROW[column] for column in PAYMENT.columns)])

    # when
    build_payment_table(client, PAYMENT, 8, PaymentResult(1, 7, 1), {PAID_DAY: [PAID_ROW], date(2026, 12, 26): []})

    # then
    [created, copied] = client.commands
    assert created[0].startswith("CREATE TABLE analytics_payment_daily_r8 AS analytics_payment_daily ")
    assert "FROM analytics_payment_daily_r7 WHERE metric_date NOT IN" in copied[0]
    assert copied[1] == {"days": (date(2026, 12, 26), PAID_DAY)}
    assert client.inserted == [("analytics_payment_daily_r8", [PAID_ROW], None)]


@pytest.mark.parametrize(
    ("amount", "sums", "message"), [(29999, ((3, 9), (3, 9)), "원본과 달라"), (30000, ((3, 9), (3, 8)), "앞 결과를 옮긴")]
)
def test_새로_넣은_값이나_옮긴_값이_다르면_멈춘다(amount, sums, message):
    # given
    stored = dict(PAID_ROW, total_amount=amount)
    client = AnsweringClient([tuple(stored[column] for column in PAYMENT.columns)], sums)

    # when
    # then
    with pytest.raises(RuntimeError, match=message):
        build_payment_table(client, PAYMENT, 8, PaymentResult(1, 7, 1), {PAID_DAY: [PAID_ROW]})


@pytest.mark.parametrize(("refunded", "matches"), [(1000, True), (999, False)])
def test_청구와_받은_돈과_돌려준_돈의_합계가_모두_같아야_맞은_것이다(refunded, matches):
    # given
    billed, moved = [("BILLED", 2, 60000)], [("COLLECT", 1, 6000), ("REFUND", 1, 1000)]
    connection = types.SimpleNamespace(execute=lambda sql, params: billed if "FROM payment p" in str(sql) else moved)
    kept = [("COLLECT", 1, 6000), ("REFUND", 1, refunded)]
    client = types.SimpleNamespace(
        query=lambda sql: types.SimpleNamespace(result_rows=billed if "payment_daily_r8" in sql else kept)
    )

    # when
    result = payment_totals_match(connection, client, 8)

    # then
    assert result is matches
