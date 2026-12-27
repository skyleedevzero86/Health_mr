import logging
import re
import sys
import types
from collections import Counter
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
from common.statistics_tables import CATEGORY, DOCTOR_WORK, LAST_DAY, TASK, VISIT
from jobs import extract_payment_daily, extract_treatment_daily, sync_statistics
from jobs.load_clickhouse import patient_digest, record_job_execution
from jobs.sync_statistics import (
    KOREA,
    PAYMENT,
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
    read_last_success,
    record_success,
    replace_days,
    require_same_name,
    row_key,
    run,
    sync_table,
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
        self.answers = {"SELECT DATABASE()": "health_mr_payment_test", "SELECT GET_LOCK(:name, 0)": lock}

    def __enter__(self):
        return self

    def __exit__(self, *error):
        return False

    def execute(self, statement, params=None):
        self.executed.append(str(statement))
        return types.SimpleNamespace(scalar=lambda: self.answers.get(str(statement)))


def fail_with(message):
    def fail(*args, **kwargs):
        raise RuntimeError(message)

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
    monkeypatch.setattr(sync_statistics, "all_days", lambda connection, client: {old, recent})

    # when
    outcome, _ = synchronize(None, None, "비밀", korea("2026-12-27T14:30:00"), False)

    # then
    assert outcome.full is True
    assert calls == [(table.name, day, day) for day in (recent, old) for table in TABLES]


def test_매분_적재는_최근_31일과_그동안_바뀐_지난_날짜만_다시_센다(monkeypatch):
    # given
    last_success = korea("2026-12-27T14:29:00")
    calls = follow_sync(monkeypatch, last_success, korea("2026-12-27T03:00:10"))
    recent, changed = date(2026, 11, 27), date(2025, 7, 14)
    asked = set()

    def older_days(connection, client, table, since, before):
        asked.add((since, before))
        return {changed} if table is PAYMENT else set()

    monkeypatch.setattr(sync_statistics, "older_days", older_days)

    # when
    outcome, _ = synchronize(None, None, "비밀", korea("2026-12-27T14:30:00"), False)

    # then
    assert outcome.full is False
    assert asked == {(last_success - timedelta(minutes=10), recent)}
    assert calls == [(table.name, recent, LAST_DAY) for table in TABLES] + [(PAYMENT.name, changed, changed)]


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


def test_전체_대조는_원본에서_사라지고_저장소에만_남은_날짜도_본다():
    # given
    kept, vanished = date(2026, 12, 27), date(2025, 7, 14)
    connection = types.SimpleNamespace(execute=lambda statement, params: [(kept,), (None,)])
    client = types.SimpleNamespace(query=lambda sql: types.SimpleNamespace(result_rows=[(vanished,)]))

    # when
    days = all_days(connection, client)

    # then
    assert days == {kept, vanished}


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
    connection = types.SimpleNamespace(execute=lambda statement, params: [(paid, "PAID", 1), (same, "OPEN", 2)])
    already = types.SimpleNamespace(result_rows=[(paid, "OPEN", 1), (same, "OPEN", 2)])
    client = types.SimpleNamespace(query=lambda sql, parameters: already)

    # when
    days = counted_days(connection, client, PAYMENT.counted[0], date(2026, 11, 27))

    # then
    assert days == {paid}


def test_적재가_실패하면_실패_기록만_남기고_성공으로_적지_않는다(monkeypatch):
    # given
    client, connection = RecordingClient(), RecordingConnection()
    monkeypatch.setattr(sync_statistics, "synchronize", fail_with("없는 칸"))

    # when
    code = run(connection, client, "비밀", "원본", False, logging.getLogger("시험"))

    # then
    assert code == 1
    assert [(table, rows[0].get("status")) for table, rows, _ in client.inserted] == [
        ("etl_job_execution", "FAILED"),
        ("etl_job_error", None),
    ]
    assert client.inserted[1][1][0]["error_message"] == "RuntimeError: 없는 칸"
    assert connection.executed[-1] == "ROLLBACK"


def test_앞의_적재가_돌고_있으면_읽지도_쓰지도_않고_끝난다(monkeypatch):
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
        ["sync", "--source-database", "health_mr_payment_test", "--target-database", "health_mr_stats_test"],
    )

    # when
    code = sync_statistics.main()

    # then
    assert code == 0
    assert connection.executed == ["SELECT DATABASE()", "SELECT GET_LOCK(:name, 0)"]
    assert client.commands == [] and client.inserted == []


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


def test_전체_대조가_끝나면_전체_기록과_매분_기록을_함께_남긴다():
    # given
    client = RecordingClient()
    metrics = JobMetrics(job_name="sync_statistics", target_date="2026-12-27")

    # when
    record_success(client, metrics, Outcome(full=True, source_count=5, loaded_count=3), "원본", "이름표")

    # then
    rows = [row for _, inserted, _ in client.inserted for row in inserted]
    assert [(row["job_name"], row["status"], row["input_file"]) for row in rows] == [
        ("sync_statistics_all", "SUCCESS", "이름표"),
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


@pytest.mark.parametrize("table", TABLES, ids=lambda table: table.name)
def test_모든_통계는_병원_코드를_담고_표_정의의_칸과_이름이_같다(table):
    # given
    definition = (SQL_FOLDER / f"{table.name}.sql").read_text(encoding="utf-8")

    # when
    columns = re.findall(r"^\s{4}([a-z_]+) (?:Date|UInt|String|LowCard|Nullable)", definition, re.M)

    # then
    assert "intt_cd" in table.columns
    assert set(table.columns) <= set(columns)
    assert set(columns) - set(table.columns) <= {"unique_patient_state"}


@pytest.mark.parametrize("table", (VISIT, CATEGORY, DOCTOR_WORK, TASK), ids=lambda table: table.name)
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
