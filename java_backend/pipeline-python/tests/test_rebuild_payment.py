import copy
import json
import logging
import sys
import types
from collections import Counter
from datetime import date, datetime, timezone
from pathlib import Path

import pytest

if "clickhouse_connect" not in sys.modules:
    try:
        import clickhouse_connect  # noqa: F401
    except ModuleNotFoundError:
        sys.modules["clickhouse_connect"] = types.ModuleType("clickhouse_connect")

from common.alerts import AlertBook
from common.payment_result import RESULT_TABLE, ROLLED_BACK, PaymentResult, latest_result
from jobs import rebuild_payment, rebuild_payment_manually, sync_statistics
from jobs.rebuild_payment import (
    MONTH_JOB,
    PAYMENT_TABLES,
    PLAN_JOB,
    everything_matches,
    month_range,
    rebuild_month,
    rollback,
    status,
    switch,
)
from jobs.rebuild_payment_manually import Runner
from jobs.run_daily_manually import ManualAlerts
from jobs.sync_statistics import Outcome, row_key, sync_payment

OLD, NEW, NOW = 100, 200, 1_000
MONTHS = ("2026-11", "2026-12")
LOCK = {"name": "잠금"}


class Store:
    def __init__(self, months=MONTHS, done=MONTHS):
        self.results = [(10, OLD, 10)]
        self.history = [(PLAN_JOB, "SUCCESS", {"rebuild": NEW, "read_at": 50, "months": list(months)})]
        self.history += [(MONTH_JOB, "SUCCESS", {"rebuild": NEW, "month": month}) for month in done]
        self.commands = []
        self.rows = []
        self.broken = None

    def command(self, sql, parameters=None):
        self.commands.append(sql)

    def insert(self, table, data, column_names, settings=None):
        rows = [dict(zip(column_names, row)) for row in data]
        if table == RESULT_TABLE:
            if self.broken == "직전":
                raise KeyboardInterrupt
            self.results += [(row["read_at"], row["result_no"], row["full_read_at"]) for row in rows]
            if self.broken == "직후":
                raise KeyboardInterrupt
        elif table == "etl_job_execution":
            self.history += [(row["job_name"], row["status"], json.loads(row["input_file"])) for row in rows]
        else:
            self.rows += [(table, row) for row in rows]

    def query(self, sql, parameters=None):
        if "FROM etl_job_execution" in sql:
            wanted = parameters["result_no"]
            found = [
                note
                for job, state, note in self.history
                if (job, state) == (parameters["job_name"], parameters["status"]) and wanted in (None, note.get("rebuild"))
            ]
            return types.SimpleNamespace(result_rows=[(json.dumps(note),) for note in found])
        if "max(read_at)" in sql:
            return types.SimpleNamespace(first_row=(max([row[0] for row in self.results if row[2] == 0], default=0),))
        if "full_read_at FROM" in sql:
            return types.SimpleNamespace(result_rows=sorted(self.results, reverse=True)[:1])
        if RESULT_TABLE in sql:
            return types.SimpleNamespace(result_rows=[row[:2] for row in self.results])
        return types.SimpleNamespace(result_rows=[])


def source(now=NOW, closed=0, lock=1):
    def execute(statement, params=None):
        sql = str(statement)
        answer = closed if "statistics_result_cleanup" in sql else lock if "LOCK" in sql else now
        return types.SimpleNamespace(scalar=lambda: answer)

    return types.SimpleNamespace(execute=execute)


def ready(monkeypatch, number=NEW):
    seen = []

    def prepare(connection, client, secret, read_at, base, full, matches, outcome):
        seen.append((base, full, matches))
        return PaymentResult(read_at, number, base.full_read_at)

    monkeypatch.setattr(rebuild_payment, "prepare_payment", prepare)
    return seen


def change(store, now=NOW):
    return switch(source(now), store, "비밀", NEW, LOCK, Outcome(full=False), "2026-12-29")


def back(store, target=None, now=NOW + 100, closed=0):
    return rollback(source(now, closed), store, target, LOCK, "2026-12-29")


@pytest.mark.parametrize(
    ("month", "last"), [("2026-12", date(2026, 12, 31)), ("2028-02", date(2028, 2, 29)), ("1970-01", date(1970, 1, 31))]
)
def test_달의_첫날과_마지막_날을_고른다(month, last):
    # given
    first = date.fromisoformat(f"{month}-01")

    # when
    found = month_range(month)

    # then
    assert found == (first, last)


def test_끝나지_않은_달이_하나라도_있으면_전환하지_않는다(monkeypatch):
    # given
    store = Store(done=("2026-11",))
    seen = ready(monkeypatch)

    # when
    with pytest.raises(RuntimeError, match="2026-12"):
        change(store)

    # then
    assert (seen, store.results) == ([], [(10, OLD, 10)])


def test_전환은_읽기_시작한_때부터_바뀐_날짜를_다시_세고_한_줄만_더한다(monkeypatch):
    # given
    store = Store()
    seen = ready(monkeypatch, 201)

    # when
    note = change(store)

    # then
    assert seen == [(PaymentResult(50, NEW, 50), False, rebuild_payment.everything_matches)]
    assert store.results == [(10, OLD, 10), (NOW, 201, 50)]
    assert (note["from"], note["to"]) == (OLD, 201)


@pytest.mark.parametrize(("moment", "shown", "added"), [("직전", OLD, 1), ("직후", NEW, 0)])
def test_전환_줄을_넣기_직전과_직후에_꺼져도_다시_돌리면_줄은_하나다(monkeypatch, moment, shown, added):
    # given
    store = Store()
    ready(monkeypatch)
    store.broken = moment
    with pytest.raises(KeyboardInterrupt):
        change(store)
    after_crash = latest_result(store).result_no
    count = len(store.results)
    store.broken = None

    # when
    change(store, NOW + 10)

    # then
    assert after_crash == shown
    assert len(store.results) == count + added == 2
    assert latest_result(store).result_no == NEW


def test_되돌리면_앞_결과를_가리키고_다시_눌러도_그대로다(monkeypatch):
    # given
    store = Store()
    ready(monkeypatch)
    change(store)

    # when
    first, second = back(store), back(store, now=NOW + 200)

    # then
    assert latest_result(store) == PaymentResult(NOW + 100, OLD, ROLLED_BACK)
    assert (first["from"], first["to"]) == (NEW, OLD)
    assert second["again"] and len(store.results) == 3


def test_되돌린_재계산은_다시_전환하지_않고_되돌릴_곳도_저절로_고르지_않는다(monkeypatch):
    # given
    store = Store()
    ready(monkeypatch)
    change(store)
    back(store)
    store.results.append((NOW + 200, 300, NOW + 200))

    # when
    # then
    with pytest.raises(RuntimeError, match="새로 준비"):
        change(store, NOW + 300)
    with pytest.raises(RuntimeError, match="--to"):
        back(store, now=NOW + 300)


@pytest.mark.parametrize(
    ("target", "closed", "message"), [(999, 0, "보인 적이 없는"), (OLD, 1, "닫힌 결과")]
)
def test_보인_적이_없거나_닫힌_결과로는_되돌리지_않는다(monkeypatch, target, closed, message):
    # given
    store = Store()
    ready(monkeypatch)
    change(store)

    # when
    with pytest.raises(RuntimeError, match=message):
        back(store, target, closed=closed)

    # then
    assert latest_result(store).result_no == NEW


def test_되돌린_결과가_원본과_같으면_전체_적재가_표를_만들지_않고_같은_번호로_되돌림을_푼다(monkeypatch):
    # given
    store, built = Store(), []
    store.results.append((NOW, OLD, ROLLED_BACK))
    monkeypatch.setattr(sync_statistics, "payment_changes", lambda *args: {table.name: {} for table in PAYMENT_TABLES})
    monkeypatch.setattr(sync_statistics, "payment_totals_match", lambda *args: True)
    monkeypatch.setattr(sync_statistics, "build_payment_table", lambda *args: built.append(args))

    # when
    sync_payment(source(), store, "비밀", datetime.now(timezone.utc), NOW + 1, True, LOCK, Outcome(full=False))

    # then
    assert built == []
    assert latest_result(store) == PaymentResult(NOW + 1, OLD, NOW + 1)


@pytest.mark.parametrize("full", (True, False))
def test_되돌린_동안_정해진_적재는_멈추고_전체를_다시_세라고_할_때만_풀린다(monkeypatch, full):
    # given
    store = Store()
    store.results.append((NOW, OLD, ROLLED_BACK))
    given = []

    def prepare(connection, client, secret, read_at, base, whole, matches, outcome):
        given.append((base, whole))
        return PaymentResult(read_at, 300, read_at)

    monkeypatch.setattr(sync_statistics, "prepare_payment", prepare)
    arguments = (source(), store, "비밀", datetime.now(timezone.utc), NOW + 1, full, LOCK, Outcome(full=False))

    # when
    if full:
        sync_payment(*arguments)
    else:
        with pytest.raises(RuntimeError, match="되돌린"):
            sync_payment(*arguments)

    # then
    assert given == ([(PaymentResult(NOW, OLD, ROLLED_BACK), True)] if full else [])
    assert latest_result(store).rolled_back is not full


def month_store(monkeypatch, wrong=False, **options):
    store = Store(**options)
    day = date(2026, 12, 27)
    monkeypatch.setattr(
        rebuild_payment, "read_source", lambda connection, table, *args: {day: [dict.fromkeys(table.columns, 1)]}
    )
    monkeypatch.setattr(rebuild_payment, "read_stored", lambda *args: {})
    monkeypatch.setattr(rebuild_payment, "different_days", lambda *args: [day] if wrong else [])
    return store


def test_한_달은_그_달만_비우고_새로_넣은_뒤에_끝났다고_적는다(monkeypatch):
    # given
    store = month_store(monkeypatch, done=())

    # when
    loaded = rebuild_month(source(), store, "비밀", NEW, "2026-12")

    # then
    assert loaded == 2
    assert store.commands == [f"ALTER TABLE {table.name}_r{NEW} DROP PARTITION '202612'" for table in PAYMENT_TABLES]
    assert store.history[-1] == (MONTH_JOB, "SUCCESS", {"rebuild": NEW, "month": "2026-12"})


def test_끝난_달은_건너뛰고_값이_다르면_끝났다고_적지_않는다(monkeypatch):
    # given
    finished = month_store(monkeypatch)
    skipped = rebuild_month(source(), finished, "비밀", NEW, "2026-12")
    broken = month_store(monkeypatch, wrong=True, done=())

    # when
    with pytest.raises(RuntimeError, match="원본과 다릅니다"):
        rebuild_month(source(), broken, "비밀", NEW, "2026-12")

    # then
    assert (skipped, finished.commands) == (None, [])
    assert all(job != MONTH_JOB for job, _, _ in broken.history)


def test_화면에_보인_결과와_모르는_달은_고치지_않는다(monkeypatch):
    # given
    store = month_store(monkeypatch, done=())
    store.results.append((60, NEW, 60))

    # when
    # then
    with pytest.raises(RuntimeError, match="화면에 보인"):
        rebuild_month(source(), store, "비밀", NEW, "2026-12")
    with pytest.raises(RuntimeError, match="없는 달"):
        rebuild_month(source(), store, "비밀", NEW, "2025-01")
    assert store.commands == []


def test_앞의_작업이_같은_달을_잡고_있으면_멈춘다(monkeypatch):
    # given
    store = month_store(monkeypatch, done=())

    # when
    # then
    with pytest.raises(rebuild_payment.Busy):
        rebuild_month(source(lock=0), store, "비밀", NEW, "2026-12")
    assert store.commands == []


@pytest.mark.parametrize(("totals", "wrong", "same"), [(True, None, True), (False, None, False), (True, PAYMENT_TABLES[1].name, False)])
def test_합계와_날짜마다의_모든_줄이_같아야_맞은_것이다(monkeypatch, totals, wrong, same):
    # given
    monkeypatch.setattr(rebuild_payment, "payment_totals_match", lambda *args: totals)
    monkeypatch.setattr(rebuild_payment, "read_source", lambda *args: {})
    monkeypatch.setattr(rebuild_payment, "read_stored", lambda *args: {})
    monkeypatch.setattr(
        rebuild_payment, "different_days", lambda table, *args: [1] if wrong and table.name.startswith(wrong) else []
    )

    # when
    result = everything_matches(source(), Store(), NEW)

    # then
    assert result is same


def test_되돌리기_전에_준비한_다른_재계산도_전환하지_않는다(monkeypatch):
    # given
    store = Store()
    store.results += [(60, 150, 60), (70, OLD, ROLLED_BACK)]
    seen = ready(monkeypatch)

    # when
    with pytest.raises(RuntimeError, match="준비한 뒤에 되돌리기"):
        change(store)

    # then
    assert (seen, latest_result(store).rolled_back) == ([], True)


def test_전환한_뒤_전체를_다시_셌으면_되돌릴_곳을_직접_골라야_한다(monkeypatch):
    # given
    store = Store()
    ready(monkeypatch)
    change(store)
    store.results.append((NOW + 50, 300, NOW + 50))

    # when
    with pytest.raises(RuntimeError, match=f"--to {OLD}"):
        back(store)
    back(store, OLD)

    # then
    assert latest_result(store).result_no == OLD


@pytest.mark.parametrize("options", (["--to", "5"], ["--rollback", "--result", "5"]))
def test_수동_실행에_어긋난_인자를_함께_주면_시작하지_않는다(monkeypatch, options):
    # given
    names = ["--source-database", "원본", "--target-database", "대상"]
    monkeypatch.setattr(sys, "argv", ["rebuild_payment_manually.py", *names, *options])
    monkeypatch.setattr(rebuild_payment_manually, "Runner", None)

    # when
    # then
    with pytest.raises(SystemExit) as stopped:
        rebuild_payment_manually.main()
    assert stopped.value.code == 2


def test_상태에는_진행한_달과_되돌린_상태가_보인다():
    # given
    store = Store(done=("2026-11",))
    store.results.append((NOW, OLD, ROLLED_BACK))

    # when
    lines = status(store)

    # then
    assert "되돌린 상태" in lines[0]
    assert "끝난 달=1/2, 전환 안 함" in lines[1]


def planned(store, capsys, result=NEW):
    args = types.SimpleNamespace(command="plan", target_database="대상_test", result=result)
    rebuild_payment.act(args, source(), store, logging.getLogger("시험"))
    return [item["REBUILD_MONTH"] for item in json.loads(capsys.readouterr().out.strip().splitlines()[-1])]


@pytest.mark.parametrize(
    ("done", "left"), [((), ["2026-11", "2026-12"]), (("2026-11",), ["2026-12"]), (MONTHS, [])]
)
def test_이어서_할_때는_끝났다고_적힌_달을_빼고_남은_달만_알려_준다(capsys, done, left):
    # given
    store = Store(done=done)

    # when
    months = planned(store, capsys)

    # then
    assert months == left
    assert store.commands == []


def test_다른_재계산에서_끝난_달은_빼지_않는다(capsys):
    # given
    store = Store(done=())
    store.history += [(MONTH_JOB, "SUCCESS", {"rebuild": 199, "month": month}) for month in MONTHS]

    # when
    months = planned(store, capsys)

    # then
    assert months == list(MONTHS)


def test_실패한_기록만_있는_달은_다시_한다(capsys):
    # given
    store = Store(done=("2026-11",))
    store.history.append((MONTH_JOB, "FAILED", {"rebuild": NEW, "month": "2026-12"}))

    # when
    months = planned(store, capsys)

    # then
    assert months == ["2026-12"]


def test_처음_준비할_때는_1970년_자리까지_모든_달을_알려_준다(monkeypatch, capsys):
    # given
    store = Store(months=(), done=())
    days = {date(1970, 1, 1), date(2026, 11, 3), date(2026, 12, 27)}
    monkeypatch.setattr(rebuild_payment, "all_days", lambda *args, **options: days)

    # when
    months = planned(store, capsys, result=None)

    # then
    assert months == ["1970-01", "2026-11", "2026-12"]


@pytest.mark.parametrize(
    ("day", "row"),
    [(date(2026, 11, 3), "고친 금액"), (date(2026, 11, 4), "지난 날짜 추가"), (date(2024, 8, 1), "준비할 때 없던 달")],
)
def test_끝난_달을_건너뛰어도_흔적_없이_바뀐_원본을_줄마다_대조해_다시_넣는다(monkeypatch, capsys, day, row):
    # given
    store = Store()
    line = lambda table, value: dict.fromkeys(table.columns, value)
    original = {table.name: {date(2026, 11, 3): [line(table, "처음")]} for table in PAYMENT_TABLES}
    kept = {(table.name, NEW): copy.deepcopy(original[table.name]) for table in PAYMENT_TABLES}
    for table in PAYMENT_TABLES:
        original[table.name][day] = [line(table, row)]

    def key(table):
        name, _, number = table.name.partition("_r")
        return name, int(number or 0)

    def read_source(connection, table, first, last, secret):
        return {when: rows for when, rows in original[key(table)[0]].items() if first <= when <= last}

    def read_stored(client, table, first, last):
        found = kept.get(key(table), {}).items()
        return {when: Counter(row_key(table, item) for item in rows) for when, rows in found if first <= when <= last}

    def build(client, table, result_no, base, changed):
        kept[table.name, result_no] = {**kept[table.name, base.result_no], **changed}

    for module in (sync_statistics, rebuild_payment):
        monkeypatch.setattr(module, "read_source", read_source)
        monkeypatch.setattr(module, "read_stored", read_stored)
    monkeypatch.setattr(sync_statistics, "build_payment_table", build)
    monkeypatch.setattr(rebuild_payment, "payment_totals_match", lambda *args: True)

    # when
    left = planned(store, capsys)
    note = change(store)

    # then
    assert left == []
    assert note["to"] == latest_result(store).result_no == NOW
    assert all(kept[table.name, NOW] == original[table.name] for table in PAYMENT_TABLES)


def manual(monkeypatch, tmp_path, failing=(), left=MONTHS):
    called = []
    items = [{"REBUILD_RESULT": str(NEW), "REBUILD_MONTH": month} for month in left]

    def run(command, env, check, stdout, encoding):
        words = [Path(command[1]).name, *command[2:]]
        called.append(" ".join(words))
        bad = any(word in called[-1] for word in failing)
        return types.SimpleNamespace(returncode=1 if bad else 0, stdout=f"안내\n{json.dumps(items)}\n")

    monkeypatch.setattr(rebuild_payment_manually.subprocess, "run", run)
    book = AlertBook(tmp_path, lambda payload: ("SENT", 1))
    alerts = ManualAlerts(book, "원본_test", "대상_test", "2026-12-28", datetime.now(timezone.utc))
    return Runner([], {}, alerts, tmp_path), called


def test_수동_실행은_준비와_달과_전환을_차례로_돌린다(monkeypatch, tmp_path):
    # given
    runner, called = manual(monkeypatch, tmp_path)

    # when
    code = runner.rebuild(2, None)

    # then
    assert code == 0
    assert called[0] == "rebuild_payment.py plan"
    assert sorted(called[1:3]) == [f"rebuild_payment.py month --result {NEW} --month {month}" for month in MONTHS]
    assert called[3] == f"rebuild_payment.py switch --result {NEW}"


def test_수동_실행에서_한_달이_실패하면_다른_달은_끝내고_전환하지_않는다(monkeypatch, tmp_path, capsys):
    # given
    runner, called = manual(monkeypatch, tmp_path, failing=("2026-11",))

    # when
    code = runner.rebuild(1, NEW)

    # then
    assert code == 1
    assert called[0] == f"rebuild_payment.py plan --result {NEW}"
    assert any("2026-12" in line for line in called) and not any("switch" in line for line in called)
    assert "끝나지 않은 달 2026-11" in capsys.readouterr().out


@pytest.mark.parametrize(("left", "programs"), [(("2026-12",), 3), ((), 2)])
def test_이어서_할_때는_남은_달만_프로그램을_띄우고_전환은_꼭_한다(monkeypatch, tmp_path, left, programs):
    # given
    runner, called = manual(monkeypatch, tmp_path, left=left)

    # when
    code = runner.rebuild(4, NEW)

    # then
    assert code == 0
    assert len(called) == programs
    assert [line for line in called if " month " in line] == [
        f"rebuild_payment.py month --result {NEW} --month {month}" for month in left
    ]
    assert called[-1] == f"rebuild_payment.py switch --result {NEW}"


def test_처음_시작했는데_계산할_달이_없으면_전환하지_않는다(monkeypatch, tmp_path):
    # given
    runner, called = manual(monkeypatch, tmp_path, left=())

    # when
    code = runner.rebuild(2, None)

    # then
    assert code == 1
    assert called == ["rebuild_payment.py plan"]


def test_앱은_되돌린_줄의_시각이_아니라_그_결과를_읽은_때를_보여_준다():
    # given
    backend = Path(__file__).resolve().parents[2]
    [java] = (backend / "emr-clinical" / "src" / "main").rglob("StatisticsDatabase.java")

    # when
    found = java.read_text(encoding="utf-8")

    # then
    assert "maxIf(read_at, full_read_at > 0) OVER (PARTITION BY result_no)" in found
