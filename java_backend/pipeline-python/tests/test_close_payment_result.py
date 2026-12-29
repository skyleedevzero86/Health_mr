import json
import logging
import sys
import types
from contextlib import contextmanager, nullcontext

import pytest

if "clickhouse_connect" not in sys.modules:
    try:
        import clickhouse_connect  # noqa: F401
    except ModuleNotFoundError:
        sys.modules["clickhouse_connect"] = types.ModuleType("clickhouse_connect")

from sqlalchemy.exc import OperationalError, SQLAlchemyError

from jobs import close_payment_result
from jobs.close_payment_result import (
    GATE_TIMEOUT,
    KEEP_SECONDS,
    REFUSED,
    Answer,
    Shown,
    close_one,
    close_results,
    first_cause,
    judge,
)
from jobs.rebuild_payment import Busy

LOCK = {"name": "잠금"}
NOW = 10_000


class Source:
    def __init__(self, closed=0, used=0, holds=1, gate=("기준",), busy=0, broken=None, all_closed=(), all_used=()):
        self.executed = []
        self.lists = {close_payment_result.ALL_CLOSED: [(n,) for n in all_closed], close_payment_result.ALL_USED: list(all_used)}
        self.answers = {"statistics_result_cleanup WHERE": closed, "statistics_result_use": used, "IS_USED_LOCK": holds}
        self.gate = gate
        self.busy = busy
        self.broken = broken

    def execute(self, statement, params=None):
        sql = str(statement)
        self.executed.append(sql)
        if self.broken and self.broken in sql:
            raise RuntimeError("끊김")
        if "statistics_cleanup_gate" in sql:
            if self.busy:
                self.busy -= 1
                raise OperationalError(sql, params, types.SimpleNamespace(args=(close_payment_result.GATE_IS_HELD, "잡힘")))
            return types.SimpleNamespace(all=lambda: list(self.gate))
        if sql in self.lists:
            return types.SimpleNamespace(all=lambda: self.lists[sql])
        found = [value for part, value in self.answers.items() if part in sql]
        return types.SimpleNamespace(scalar=lambda: found[0] if found else None)

    def wrote(self):
        return [sql for sql in self.executed if sql.startswith("INSERT")]


def quick(monkeypatch):
    clock = iter(range(0, 1_000))
    monkeypatch.setattr(close_payment_result.time, "sleep", lambda _: None)
    monkeypatch.setattr(close_payment_result.time, "monotonic", lambda: next(clock) / 10)


@pytest.mark.parametrize(("passed", "allowed"), [(0, False), (KEEP_SECONDS, False), (KEEP_SECONDS + 1, True), (-5, False)])
def test_다음_결과를_공개한_지_60초가_지나야_닫을_수_있다(passed, allowed):
    # given
    shown = [Shown(1, 100), Shown(2, NOW - passed), Shown(3, NOW), Shown(4, NOW)]

    # when
    reasons = judge(shown, NOW, 0)

    # then
    assert (reasons[1] == "") == allowed


def test_화면이_보는_결과와_바로_앞_결과와_전환의_앞_결과는_오래돼도_닫지_않는다():
    # given
    shown = [Shown(number, number) for number in (1, 2, 3, 4)]

    # when
    reasons = judge(shown, NOW, 1)

    # then
    assert [number for number, reason in reasons.items() if not reason] == [2]


def test_되돌리기로_다시_보인_결과는_다시_바뀐_때부터_60초를_센다():
    # given
    shown = [Shown(1, 100), Shown(2, 200), Shown(1, NOW - 90), Shown(3, NOW - 30), Shown(4, NOW - 20)]

    # when
    early, late = judge(shown, NOW, 0), judge(shown, NOW + 31, 0)

    # then
    assert early[1] and not early[2]
    assert not late[1]


def test_바뀐_것이_없어_같은_번호를_다시_적은_줄은_새_결과로_보지_않는다():
    # given
    shown = [Shown(1, 100), Shown(2, 200), Shown(2, 300), Shown(3, 400), Shown(3, 500)]

    # when
    reasons = judge(shown, NOW, 0)

    # then
    assert [bool(reasons[number]) for number in (1, 2, 3)] == [False, True, True]


@pytest.mark.parametrize(
    ("source", "reason"), [(Source(used=2), "사용 중 표시 2개가 남음"), (Source(closed=1), "이미 닫힘")]
)
def test_사용_중이거나_이미_닫힌_번호는_적지_않고_문을_놓는다(source, reason):
    # given
    number = 7

    # when
    answer = close_one(source, LOCK, number, {})

    # then
    assert (answer.closed, answer.reason, source.wrote()) == (False, reason, [])
    assert source.executed[-1] == "ROLLBACK"


def test_문을_잡은_뒤에만_사용_중_표시를_보고_닫는다():
    # given
    source = Source()

    # when
    answer = close_one(source, LOCK, 7, {})

    # then
    order = [next(i for i, sql in enumerate(source.executed) if part in sql) for part in ("gate", "IS_USED_LOCK", "result_use", "INSERT", "COMMIT")]
    assert answer.closed and order == sorted(order)


def test_문이_잡혀_있으면_기다렸다가_닫고_오래_잡혀_있으면_닫지_않는다(monkeypatch):
    # given
    quick(monkeypatch)
    short, long = Source(busy=3), Source(busy=1_000)

    # when
    after, never = close_one(short, LOCK, 7, {}), close_one(long, LOCK, 7, {})

    # then
    assert after.closed and not never.closed
    assert never.reason == "정리 문을 기다리다 시간이 지남" and long.wrote() == []


@pytest.mark.parametrize("source", [Source(holds=0), Source(gate=()), Source(broken="INSERT")])
def test_적재_잠금을_잃거나_문이_없거나_저장이_끊기면_되돌리고_멈춘다(source):
    # given
    number = 7

    # when
    with pytest.raises(RuntimeError):
        close_one(source, LOCK, number, {})

    # then
    assert source.executed[-1] == "ROLLBACK" and "COMMIT" not in source.executed


class Client:
    def __init__(self, results, switched=None):
        self.results = results
        self.switched = switched
        self.asked = []

    def query(self, sql, parameters=None):
        if "FROM system.tables" in sql:
            self.asked.append(parameters["names"])
            return types.SimpleNamespace(result_rows=[(name, f"표-{name}") for name in parameters["names"]])
        if "FROM etl_job_execution" in sql:
            note = {"from": self.switched, "to": self.results[-1][0], "read_at": 1}
            return types.SimpleNamespace(result_rows=[(json.dumps(note),)] if self.switched else [])
        if "published_at" in sql:
            return types.SimpleNamespace(result_rows=[(number, at, NOW) for number, at in self.results])
        return types.SimpleNamespace(result_rows=[(1, self.results[-1][0])])


def test_공개한_적이_없는_번호와_마지막_전환의_앞_번호는_닫지_않는다():
    # given
    client = Client([(1, 100), (2, 200), (3, 300), (4, 400)], switched=1)
    source = Source()

    # when
    answers = close_results(source, client, LOCK, [1, 2, 9])

    # then
    assert [(answer.result_no, answer.closed, answer.reason) for answer in answers] == [
        (1, False, "되돌릴 때 쓸 결과"),
        (2, True, ""),
        (9, False, "공개한 적이 없는 결과"),
    ]


def test_판단만_볼_때는_쓰지_않고_닫힌_번호와_사용_중인_번호를_구별한다():
    # given
    client = Client([(number, number) for number in range(1, 7)])
    source = Source(all_closed=(1,), all_used=((2, 3),))

    # when
    answers = close_results(source, client, LOCK, None, look_only=True)

    # then
    assert [answer.reason for answer in answers[:3]] == ["이미 닫힘", "사용 중 표시 3개가 남음", "닫을 수 있음"]
    assert source.wrote() == [] and not any("FOR UPDATE" in sql for sql in source.executed)


def test_옛_번호가_많이_쌓여도_닫힌_것은_건너뛰고_정한_수만큼만_닫는다():
    # given
    client = Client([(number, number) for number in range(1, 5_003)])
    source = Source(all_closed=range(1, 4_001))
    told = []

    # when
    answers = close_results(source, client, LOCK, None, limit=600, tell=told.append)

    # then
    assert [answer.result_no for answer in answers if answer.closed] == list(range(4_001, 4_601))
    assert sum("FOR UPDATE" in sql for sql in source.executed) == 600
    assert max(len(names) for names in client.asked) <= close_payment_result.NAMES_AT_ONCE
    assert told == answers


def test_중간에_끊겨도_앞에서_닫은_번호와_멈춘_번호를_알린다(monkeypatch):
    # given
    client = Client([(1, 100), (2, 200), (3, 300), (4, 400)])
    told = []
    source = Source()
    real = close_payment_result.close_one

    def second_breaks(connection, lock, number, ids):
        if number == 2:
            raise RuntimeError("끊김")
        return real(connection, lock, number, ids)

    monkeypatch.setattr(close_payment_result, "close_one", second_breaks)

    # when
    with pytest.raises(RuntimeError, match="끊김"):
        close_results(source, client, LOCK, None, tell=told.append)

    # then
    assert [(answer.result_no, answer.closed) for answer in told] == [(1, True), (2, False)]
    assert told[-1].reason == close_payment_result.UNKNOWN


def test_뒤처리가_또_실패해도_처음_까닭을_찾는다():
    # given
    try:
        try:
            raise ValueError("처음")
        finally:
            raise RuntimeError("뒤처리")
    except RuntimeError as error:
        last = error

    # when
    cause = first_cause(last)

    # then
    assert str(cause) == "처음"


def run_main(monkeypatch, arguments, closing, busy=None, release_breaks=False):
    names = types.SimpleNamespace(database="시험")
    held = []

    @contextmanager
    def one_at_a_time(connection, name, seconds):
        held.append(name)
        if busy:
            raise busy
        try:
            yield LOCK
        finally:
            if release_breaks:
                raise RuntimeError("잠금 해제 실패")

    connection = types.SimpleNamespace(execute=lambda *_: types.SimpleNamespace(scalar=lambda: "시험"))
    engine = types.SimpleNamespace(connect=lambda: nullcontext(connection))
    client = types.SimpleNamespace(query=lambda *_: types.SimpleNamespace(first_row=("시험",)))
    monkeypatch.setattr(close_payment_result, "load_settings", lambda: types.SimpleNamespace(mysql=names, clickhouse=names))
    monkeypatch.setattr(close_payment_result, "get_logger", lambda *_: logging.getLogger("시험"))
    monkeypatch.setattr(close_payment_result, "create_clickhouse_client", lambda _: client)
    monkeypatch.setattr(close_payment_result, "create_mysql_engine", lambda _: engine)
    monkeypatch.setattr(close_payment_result, "one_at_a_time", one_at_a_time)
    monkeypatch.setattr(close_payment_result, "close_results", closing)
    monkeypatch.setattr(sys, "argv", ["x", "--source-database", "시험", "--target-database", "시험", *arguments])
    return held


@pytest.mark.parametrize(
    ("arguments", "answers", "code"),
    [
        (["--result", "1"], [Answer(1, True)], 0),
        (["--result", "1"], [Answer(1, reason="이미 닫힘")], REFUSED),
        (["--result", "1", "--look-only"], [Answer(1, reason="이미 닫힘")], 0),
        (["--all-old"], [Answer(1, reason="이미 닫힘"), Answer(2, True)], 0),
        (["--all-old"], [Answer(1, reason=GATE_TIMEOUT)], REFUSED),
        (["--all-old"], Busy("앞의 작업"), 1),
    ],
)
def test_명령의_끝값은_닫음과_거절과_실패를_구별한다(monkeypatch, arguments, answers, code):
    # given
    held = run_main(monkeypatch, arguments, lambda *_: answers, answers if isinstance(answers, Exception) else None)

    # when
    result = close_payment_result.main()

    # then
    assert (result, held) == (code, ["sync_statistics:시험"])


def test_문이_계속_잡혀_있으면_남은_번호를_시도하지_않는다(monkeypatch):
    # given
    quick(monkeypatch)
    client = Client([(number, number) for number in range(1, 7)])
    source = Source(busy=1_000)

    # when
    answers = close_results(source, client, LOCK, None)

    # then
    assert [answer.reason for answer in answers[:4]] == [GATE_TIMEOUT] + [close_payment_result.NEXT_TIME] * 3
    assert source.wrote() == []


def test_되돌리기도_끊기면_처음_까닭을_그대로_올린다():
    # given
    source = Source(broken="INSERT")
    real = source.execute

    def execute(statement, params=None):
        if str(statement) == "ROLLBACK":
            raise SQLAlchemyError("뒤처리")
        return real(statement, params)

    source.execute = execute

    # when
    with pytest.raises(RuntimeError) as caught:
        close_one(source, LOCK, 7, {})

    # then
    assert str(caught.value) == "끊김"


@pytest.mark.parametrize("limit", ["0", "-1"])
def test_한_번에_닫는_수는_1보다_작을_수_없다(monkeypatch, limit):
    # given
    monkeypatch.setattr(sys, "argv", ["x", "--source-database", "가", "--target-database", "나", "--all-old", "--limit", limit])

    # when
    with pytest.raises(SystemExit) as caught:
        close_payment_result.parse()

    # then
    assert caught.value.code == 2


def test_잠금_해제까지_실패해도_멈춘_번호와_처음_까닭이_기록에_남는다(monkeypatch, caplog):
    # given
    def closing(connection, client, lock, chosen, look_only, limit, tell):
        try:
            raise ValueError("접속 끊김")
        except ValueError:
            tell(Answer(7, reason=close_payment_result.UNKNOWN))
            raise

    run_main(monkeypatch, ["--all-old"], closing, release_breaks=True)

    # when
    with caplog.at_level(logging.INFO):
        code = close_payment_result.main()

    # then
    assert code == 1
    assert f"7 {close_payment_result.UNKNOWN}" in caplog.text and "처음 원인=ValueError: 접속 끊김" in caplog.text


def test_미리_보기와_문_대기는_남은_수에_들어가고_문_대기는_번호도_기록한다(monkeypatch, caplog):
    # given
    answers = [Answer(1, reason=close_payment_result.CAN_CLOSE), Answer(2, reason=GATE_TIMEOUT), Answer(3, reason="이미 닫힘")]

    def closing(connection, client, lock, chosen, look_only, limit, tell):
        for answer in answers:
            tell(answer)
        return answers

    run_main(monkeypatch, ["--all-old", "--look-only"], closing)

    # when
    with caplog.at_level(logging.INFO):
        code = close_payment_result.main()

    # then
    assert code == 0
    assert "닫을 수 있는데 남은 수=2" in caplog.text and f"2 {GATE_TIMEOUT}" in caplog.text
