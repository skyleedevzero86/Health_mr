import json
import os
import socket
import subprocess
import sys
import types
from datetime import datetime

import pytest

if "clickhouse_connect" not in sys.modules:
    try:
        import clickhouse_connect  # noqa: F401
    except ModuleNotFoundError:
        sys.modules["clickhouse_connect"] = types.ModuleType("clickhouse_connect")

from jobs import reclaim_result_uses as job

HERE = socket.gethostname()
STARTED = datetime(2026, 12, 29, 13, 0, 0)


def mark(number, app="앱1", host=HERE, process=5000, state="USING"):
    return (f"표시{number}", 7, app, host, process, state, 0, STARTED)


class Source:
    def __init__(self, marks, later=None, gate=("기준",), holds=1, fail=None):
        self.marks = list(marks)
        self.later = later
        self.gate = gate
        self.holds = holds
        self.fail = fail
        self.executed = []

    def rollback(self):
        self.executed.append("되돌림")

    def execute(self, statement, params=None):
        sql = str(statement)
        self.executed.append(sql.split(" WHERE")[0])
        if self.fail and sql.startswith(self.fail):
            raise RuntimeError("끊김")
        if sql.startswith("SELECT GET_LOCK"):
            return types.SimpleNamespace(scalar=lambda: 1)
        if "IS_USED_LOCK" in sql:
            return types.SimpleNamespace(scalar=lambda: self.holds)
        if "statistics_cleanup_gate" in sql:
            return types.SimpleNamespace(all=lambda: list(self.gate))
        if sql == job.ALL_MARKS:
            return types.SimpleNamespace(all=lambda: list(self.marks))
        now = self.marks if self.later is None else self.later
        if "FOR UPDATE" in sql:
            return types.SimpleNamespace(all=lambda: [row for row in now if row[0] in params["ids"]])
        if sql.startswith("SELECT COUNT"):
            return types.SimpleNamespace(scalar=lambda: sum(row[2] == params["app_run"] for row in now))
        if sql.startswith("DELETE"):
            return types.SimpleNamespace(rowcount=len(params["ids"]))
        return types.SimpleNamespace(scalar=lambda: None)

    def deleted(self):
        return any(sql.startswith("DELETE") for sql in self.executed)

    def committed(self):
        return "COMMIT" in self.executed


class Store:
    def __init__(self, logged=(), running=()):
        self.logged = list(logged)
        self.running = [(number,) for number in running]

    def command(self, sql):
        assert sql == "SYSTEM FLUSH LOGS"

    def query(self, sql, parameters=None):
        return types.SimpleNamespace(result_rows=self.running if "system.processes" in sql else self.logged)


@pytest.fixture
def alive(monkeypatch):
    numbers = set()
    monkeypatch.setattr(job, "process_exists", lambda number: number in numbers)
    return numbers


@pytest.fixture
def slept(monkeypatch):
    waits = []
    monkeypatch.setattr(job.time, "sleep", waits.append)
    return waits


def run(source, store, tmp_path, *apps):
    path = tmp_path / "증거" / "기록.jsonl"
    return job.reclaim(source, store, "잠금", list(apps or ("앱1",)), path, 1), path


def test_앱이_끝나고_조회도_끝났으면_기록을_남기고_표시를_지운다(alive, slept, tmp_path):
    # given
    source = Source([mark(1), mark(2, state="ENDING"), mark(3, app="앱2")])

    # when
    (app,), path = run(source, Store([("표시1", 2, 2, 0)]), tmp_path)

    # then
    lines = [json.loads(line) for line in path.read_text(encoding="utf-8").splitlines()]
    assert (app.removed, app.reason) == (2, "")
    assert source.committed()
    assert slept == [job.SETTLE_SECONDS]
    assert [item["query"] for item in lines[0]["marks"]] == ["끝난 조회 2", "닿은 기록 없음"]
    assert lines[1] == {"app_run": "앱1", "removed": 2}


@pytest.mark.parametrize(
    "marks",
    [
        [mark(1, process=6000)],
        [mark(1, host="다른컴퓨터")],
        [mark(1, host="")],
        [mark(1, process=1)],
        [mark(1), mark(2, process=5001)],
    ],
    ids=["살아 있음", "다른 컴퓨터", "이름 없음", "컨테이너 번호", "섞인 번호"],
)
def test_앱이_끝난_것을_확인하지_못하면_지우지_않는다(marks, alive, slept, tmp_path):
    # given
    alive.add(6000)
    source = Source(marks)

    # when
    (app,), path = run(source, Store(), tmp_path)

    # then
    assert app.reason and not app.removed
    assert not source.deleted() and not path.exists()


@pytest.mark.parametrize(
    "store", [Store(running=["표시1"]), Store([("표시1", 2, 1, 1)])], ids=["도는 중", "끝난 기록 없음"]
)
def test_조회가_끝난_것을_확인하지_못하면_지우지_않는다(store, alive, slept, tmp_path):
    # given
    source = Source([mark(1)])

    # when
    (app,), path = run(source, store, tmp_path)

    # then
    assert app.reason == job.QUERY_LEFT
    assert not source.deleted() and not path.exists()


def test_기다리는_동안_같은_번호의_프로세스가_생기면_지우지_않는다(alive, monkeypatch, tmp_path):
    # given
    monkeypatch.setattr(job.time, "sleep", lambda _: alive.add(5000))
    source = Source([mark(1)])

    # when
    (app,), _ = run(source, Store(), tmp_path)

    # then
    assert app.reason == job.STILL_RUNNING
    assert not source.deleted()


@pytest.mark.parametrize(
    "later", [[], [mark(1, state="ENDING")], [mark(1), mark(2)]], ids=["사라짐", "상태가 바뀜", "새로 생김"]
)
def test_확인한_뒤_표시가_바뀌면_지우지_않는다(later, alive, slept, tmp_path):
    # given
    source = Source([mark(1)], later=later)

    # when
    (app,), path = run(source, Store(), tmp_path)

    # then
    assert app.reason == job.CHANGED
    assert not source.deleted() and not source.committed() and not path.exists()


def test_증거를_적지_못하면_되돌린다(alive, slept, monkeypatch, tmp_path):
    # given
    source = Source([mark(1)])
    monkeypatch.setattr(job, "write_evidence", lambda *_: (_ for _ in ()).throw(OSError("디스크")))

    # when
    with pytest.raises(OSError):
        run(source, Store(), tmp_path)

    # then
    assert "ROLLBACK" in source.executed and not source.committed()


def test_적재_잠금을_잃으면_지우지_않는다(alive, slept, tmp_path):
    # given
    source = Source([mark(1)], holds=0)

    # when
    with pytest.raises(RuntimeError):
        run(source, Store(), tmp_path)

    # then
    assert not source.deleted()


def test_번호를_적지_않으면_보여_주기만_한다(alive):
    # given
    source = Source([mark(1), mark(2, app="앱2", process=6000)])
    alive.add(6000)

    # when
    apps = job.look(source, Store())

    # then
    assert [app.reason for app in apps] == [job.CAN_RECLAIM, job.STILL_RUNNING]
    assert not source.deleted()


def test_없는_앱_번호는_기다리지_않고_알려_준다(alive, slept, tmp_path):
    # given
    source = Source([mark(1)])

    # when
    (app,), _ = run(source, Store(), tmp_path, "없는앱")

    # then
    assert app.reason == job.NOT_FOUND and slept == []


def test_지금_도는_프로세스는_살아_있다고_본다():
    # given
    number = os.getpid()

    # when
    found = job.process_exists(number)

    # then
    assert found


def test_끝난_프로세스는_끝났다고_본다():
    # given
    with subprocess.Popen([sys.executable, "-c", ""]) as child:
        child.wait()
    number = child.pid

    # when
    found = job.process_exists(number)

    # then
    assert not found


def test_정리_문을_얻지_못하면_지우지_않는다(alive, slept, monkeypatch, tmp_path):
    # given
    clock = iter(range(0, 1000, 2))
    monkeypatch.setattr(job.time, "monotonic", lambda: next(clock))
    monkeypatch.setattr(job, "open_gate", lambda connection: False)
    source = Source([mark(1)])

    # when
    (app,), path = run(source, Store(), tmp_path)

    # then
    assert app.reason == job.GATE_TIMEOUT
    assert not source.deleted() and not path.exists()


def test_한_번에_지울_수를_넘으면_남았다고_알려_준다(alive, slept, monkeypatch, tmp_path):
    # given
    monkeypatch.setattr(job, "MOST_AT_ONCE", 2)
    source = Source([mark(1), mark(2), mark(3)])

    # when
    (app,), _ = run(source, Store(), tmp_path)

    # then
    assert (app.removed, app.reason) == (2, job.MORE_LEFT)


def test_지우는_도중_끊기면_모른다고_알려_준다(alive, slept, tmp_path):
    # given
    told = []
    source = Source([mark(1)], fail="COMMIT")

    # when
    with pytest.raises(RuntimeError):
        job.reclaim(source, Store(), "잠금", ["앱1"], tmp_path / "기록.jsonl", 1, told.append)

    # then
    assert [app.reason for app in told] == [job.UNKNOWN]


@pytest.mark.parametrize("release", ["5.15.0-microsoft-standard-WSL2", "MICROSOFT"])
def test_WSL_안에서는_실행하지_않는다(release, monkeypatch):
    # given
    monkeypatch.setattr(job.platform, "release", lambda: release)

    # when
    reason = job.unseen_place()

    # then
    assert "WSL" in reason


def test_같은_운영체제에서_띄웠다고_확인하지_않으면_지우기를_거절한다(monkeypatch):
    # given
    monkeypatch.setattr(sys, "argv", ["회수", "--source-database", "원본", "--target-database", "대상", "--app-run", "앱1"])

    # when
    with pytest.raises(SystemExit) as stopped:
        job.parse()

    # then
    assert stopped.value.code == 2
