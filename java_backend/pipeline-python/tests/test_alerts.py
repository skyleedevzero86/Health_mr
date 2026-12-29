import json
import logging
import sqlite3
import threading
import time
import types
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import pymysql
import pytest
from clickhouse_connect.driver.exceptions import DatabaseError
from clickhouse_connect.driver.exceptions import OperationalError as ClickHouseLost
from sqlalchemy.exc import OperationalError

from common import airflow_alerts, discord
from common.alerts import WHOLE_RUN, AlertBook, Event, quietly
from common.job_report import (
    CLICKHOUSE_CONNECTION,
    KILLED,
    LOAD,
    MISMATCH,
    MYSQL_CONNECTION,
    REPORT_PATH,
    TIMEOUT,
    UNKNOWN,
    classify,
    read_report,
    write_report,
)

START = datetime(2026, 12, 29, 1, 0, tzinfo=timezone.utc)
SECRET_PATH = "/api/webhooks/1/secret-value"


def event(minute=0, task="load_payment_statistics", **more):
    values = {"run_id": "manual__2026-12-29T10:00:00+09:00", "environment": "시험 DB", "error_type": LOAD, "place": "원본>대상", "target_date": "2026-12-28", **more}
    return Event(scope="emr_daily_etl", task=task, at=START + timedelta(minutes=minute), **values)


def success(minute, *tasks, **more):
    return event(minute, WHOLE_RUN, succeeded=frozenset(tasks or ("load_payment_statistics", WHOLE_RUN)), **more)


class Channel:
    def __init__(self, *results):
        self.results = list(results)
        self.titles = []

    def __call__(self, payload):
        self.titles.append(payload["embeds"][0]["title"])
        return (self.results.pop(0) if self.results else discord.SENT), 1


@pytest.fixture
def server(monkeypatch):
    class Handler(BaseHTTPRequestHandler):
        def do_POST(self):
            body = self.rfile.read(int(self.headers["Content-Length"]))
            self.server.bodies.append(json.loads(body))
            status, headers, delay = self.server.answers.pop(0) if self.server.answers else (204, {}, 0)
            time.sleep(delay)
            if status is None:
                self.connection.close()
                return
            try:
                self.send_response(status)
                for name, value in headers.items():
                    self.send_header(name, value)
                self.end_headers()
            except OSError:
                return

        def log_message(self, *args):
            return

    found = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    found.bodies, found.answers = [], []
    threading.Thread(target=found.serve_forever, daemon=True).start()
    monkeypatch.setenv(discord.WEBHOOK_KEY, f"http://127.0.0.1:{found.server_port}{SECRET_PATH}")
    monkeypatch.setattr(discord, "WAITS", (0.01, 0.01))
    monkeypatch.setattr(discord, "ATTEMPT_SECONDS", 0.3)
    monkeypatch.setattr(discord, "TOTAL_SECONDS", 1.0)
    yield found
    found.shutdown()
    found.server_close()


def test_같은_장애는_한_번만_알리고_복구도_한_번만_알린다(tmp_path):
    # given
    channel = Channel()
    book = AlertBook(tmp_path, channel)

    # when
    results = [book.failed(event(minute)) for minute in range(3)]
    results += [book.recovered(success(minute)) for minute in (3, 4)]

    # then
    assert results == ["SENT", "DUPLICATE", "DUPLICATE", "SENT", "NOTHING"]
    assert channel.titles == ["🔴 배치 단계 최종 실패", "🟢 배치 정상 복구"]


def test_복구한_뒤에_다시_난_장애는_새로_알린다(tmp_path):
    # given
    book = AlertBook(tmp_path, Channel())
    book.failed(event(0))
    book.recovered(success(1))

    # when
    result = book.failed(event(2))

    # then
    assert result == "SENT"


def test_다른_단계나_다른_오류는_따로_알린다(tmp_path):
    # given
    book = AlertBook(tmp_path, Channel())
    book.failed(event(0))

    # when
    results = [book.failed(event(1, error_type=CLICKHOUSE_CONNECTION)), book.failed(event(1, "check_connection"))]

    # then
    assert results == ["SENT", "SENT"]


def test_다시_시도하는_동안에는_보내지_않고_기록만_남긴다(tmp_path):
    # given
    channel = Channel()
    book = AlertBook(tmp_path, channel)

    # when
    book.retrying(event(0, tried=1, allowed_tries=3))
    result = book.recovered(success(1))

    # then
    assert (channel.titles, result) == ([], "NOTHING")
    with sqlite3.connect(book.path) as stored:
        assert stored.execute("SELECT kind, delivery FROM event").fetchall() == [("RETRY", "NOT_SENT")]


@pytest.mark.parametrize("result", (discord.FAILED, discord.UNCONFIRMED, discord.OFF))
def test_도착을_확인하지_못한_장애는_같은_장애가_또_나면_다시_보낸다(tmp_path, result):
    # given
    channel = Channel(result)
    book = AlertBook(tmp_path, channel)

    # when
    results = [book.failed(event(minute)) for minute in range(3)]

    # then
    assert results == [result, "SENT", "DUPLICATE"]


@pytest.mark.parametrize(
    ("result", "again"),
    ((discord.FAILED, "SENT"), (discord.UNCONFIRMED, "NOTHING"), (discord.OFF, "NOTHING"))
)
def test_복구_알림은_확실히_실패했을_때만_다음_성공에서_다시_보낸다(tmp_path, result, again):
    # given
    book = AlertBook(tmp_path, Channel(discord.SENT, result))
    book.failed(event(0))

    # when
    results = [book.recovered(success(minute)) for minute in (1, 2, 3)]

    # then
    assert results == [result, again, "NOTHING"]


def test_다른_날짜가_성공해도_불일치가_풀린_것으로_보지_않는다(tmp_path):
    # given
    channel = Channel()
    book = AlertBook(tmp_path, channel)
    book.failed(event(0, "validate_data", error_type=MISMATCH))
    book.failed(event(0, WHOLE_RUN, error_type=MISMATCH))

    # when
    results = [
        book.recovered(success(1, "validate_data", WHOLE_RUN, target_date="2026-12-29")),
        book.recovered(success(2, "validate_data", WHOLE_RUN)),
        book.recovered(success(3, "validate_data", WHOLE_RUN)),
    ]

    # then
    assert results == ["NOTHING", "SENT", "NOTHING"]
    assert len(channel.titles) == 3


def test_풀리지_않은_어제의_불일치가_다음_날의_알림과_복구를_막지_않는다(tmp_path):
    # given
    book = AlertBook(tmp_path, Channel())
    book.failed(event(0, "validate_data", error_type=MISMATCH))
    book.failed(event(0, WHOLE_RUN, error_type=MISMATCH))
    everything = ("load_payment_statistics", "validate_data", WHOLE_RUN)

    # when
    results = [
        book.recovered(success(1, *everything, target_date="2026-12-29")),
        book.failed(event(2, target_date="2026-12-30")),
        book.failed(event(2, WHOLE_RUN, target_date="2026-12-30")),
        book.recovered(success(3, *everything, target_date="2026-12-31")),
        book.failed(event(4, target_date="2027-01-01")),
        book.failed(event(4, WHOLE_RUN, target_date="2027-01-01")),
    ]

    # then
    assert results == ["NOTHING", "SENT", "SENT", "SENT", "SENT", "SENT"]


def test_앞_단계가_실패해_돌지_못한_날짜는_복구_알림에_다시_돌릴_것으로_적는다(tmp_path):
    # given
    sent = []
    book = AlertBook(tmp_path, lambda payload: sent.append(payload) or (discord.SENT, 1))
    later = frozenset(("load_payment_statistics", "load_read_audit_daily", "validate_data"))
    book.failed(event(0, "check_connection", error_type=MYSQL_CONNECTION))
    book.failed(event(0, WHOLE_RUN, error_type=MYSQL_CONNECTION, unfinished=later))
    everything = ("check_connection", "load_read_audit_daily", "validate_data", WHOLE_RUN)

    # when
    results = [
        book.recovered(success(1, *everything, target_date="2026-12-29")),
        book.recovered(success(2, *everything)),
    ]

    # then
    last = sent[-1]["embeds"][0]["fields"][-1]
    assert results == ["SENT", "NOTHING"]
    assert (last["name"], last["value"]) == (
        "다시 돌려야 할 것",
        "2026-12-28 조회 기록 적재 / 2026-12-28 원본과 집계 대조",
    )
    with sqlite3.connect(book.path) as stored:
        assert stored.execute("SELECT COUNT(*) FROM incident WHERE closed_at IS NULL").fetchone() == (0,)


def test_날짜에_묶인_장애의_복구_전송이_실패하면_다른_날짜의_성공에서도_다시_보낸다(tmp_path):
    # given
    book = AlertBook(tmp_path, Channel(discord.SENT, discord.FAILED))
    book.failed(event(0, "validate_data", error_type=MISMATCH))
    book.recovered(success(1, "validate_data", WHOLE_RUN))

    # when
    result = book.recovered(success(2, "validate_data", WHOLE_RUN, target_date="2026-12-29"))

    # then
    assert result == "SENT"


def test_데이터베이스가_다르면_장애와_복구를_섞지_않는다(tmp_path):
    # given
    book = AlertBook(tmp_path, Channel())
    book.failed(event(0))

    # when
    results = [book.recovered(success(1, place="다른 원본>대상")), book.failed(event(2, place="다른 원본>대상"))]

    # then
    assert results == ["NOTHING", "SENT"]


def test_도착을_확인하지_못한_장애는_두_번까지만_보낸다(tmp_path):
    # given
    channel = Channel(*[discord.UNCONFIRMED] * 5)
    book = AlertBook(tmp_path, channel)

    # when
    results = [book.failed(event(minute)) for minute in range(4)]

    # then
    assert results == ["UNCONFIRMED", "UNCONFIRMED", "DUPLICATE", "DUPLICATE"]


def test_알린_적_없는_장애의_복구는_보내지_않고_전송에_실패한_장애는_그_사실을_적는다(tmp_path):
    # given
    sent = []
    answers = iter((discord.OFF, discord.FAILED, discord.SENT))
    book = AlertBook(tmp_path, lambda payload: sent.append(payload) or (next(answers), 1))

    # when
    book.failed(event(0))
    quiet = book.recovered(success(1))
    book.failed(event(2))
    told = book.recovered(success(3))

    # then
    assert (quiet, told) == ("NOTHING", "SENT")
    assert sent[-1]["embeds"][0]["fields"][-1]["name"] == "실패 알림"


def test_원인이_된_단계가_풀리면_나머지가_건너뛰어져도_한_번에_복구로_알린다(tmp_path):
    # given
    book = AlertBook(tmp_path, Channel())
    book.failed(event(0, "check_connection"))
    book.failed(event(0, WHOLE_RUN))

    # when
    results = [book.recovered(success(1, "check_connection")), book.recovered(success(2, "check_connection", WHOLE_RUN))]

    # then
    assert results == ["SENT", "NOTHING"]


def test_실패한_단계가_건너뛰어졌거나_더_늦은_장애가_있으면_복구로_보지_않는다(tmp_path):
    # given
    book = AlertBook(tmp_path, Channel())
    book.failed(event(5))

    # when
    results = [book.recovered(success(6, "check_connection")), book.recovered(success(4))]

    # then
    assert results == ["NOTHING", "NOTHING"]


def test_동시에_같은_장애를_알려도_한_번만_나간다(tmp_path):
    # given
    channel = Channel()
    AlertBook(tmp_path, channel).connect().close()

    # when
    with ThreadPoolExecutor(8) as pool:
        results = list(pool.map(lambda number: AlertBook(tmp_path, channel).failed(event(number)), range(8)))

    # then
    assert sorted(results) == ["DUPLICATE"] * 7 + ["SENT"]
    assert len(channel.titles) == 1


def test_알림에는_정한_항목만_들어가고_직접_적은_실행_번호는_가린다(server, tmp_path):
    # given
    found = event(
        0, run_id="홍길동 900101", tried=3, allowed_tries=3, source_count=1335, loaded_count=0, seconds=65.0
    )

    # when
    AlertBook(tmp_path).failed(found)

    # then
    fields = {field["name"]: field["value"] for field in server.bodies[0]["embeds"][0]["fields"]}
    assert fields == {
        "프로젝트": "Health_mr",
        "실행 환경": "시험 DB",
        "DAG": "emr_daily_etl",
        "Task": "load_payment_statistics",
        "실행 번호": "직접 적은 실행 번호라 표시하지 않음",
        "발생 시각": "2026-12-29 10:00:00 KST",
        "실패 단계": "수납 통계 적재",
        "오류 유형": "적재 실패",
        "재시도": "2번 재시도 뒤 최종 실패. 이번 3번째",
        "처리 건수": "읽은 집계 1,335줄 / 반영한 집계 0줄",
        "소요 시간": "1분 5초",
        "복구 여부": "복구 안 됨",
    }
    assert server.bodies[0]["allowed_mentions"] == {"parse": []}
    assert "홍길동".encode() not in (tmp_path / "alerts.db").read_bytes()


@pytest.mark.parametrize(
    ("answers", "expected", "received"),
    (
        ([], ("SENT", 1), 1),
        ([(500, {}, 0), (503, {}, 0)], ("SENT", 3), 3),
        ([(500, {}, 0)] * 3, ("FAILED", 3), 3),
        ([(429, {"Retry-After": "0.05"}, 0)], ("SENT", 2), 2),
        ([(429, {"Retry-After": "60"}, 0)], ("FAILED", 1), 1),
        ([(404, {}, 0)], ("FAILED", 1), 1),
        ([(302, {"Location": "http://127.0.0.1:1/"}, 0)], ("FAILED", 1), 1),
        ([(204, {}, 0.6)], ("UNCONFIRMED", 1), 1),
        ([(None, {}, 0)], ("UNCONFIRMED", 1), 1),
    ),
)
def test_응답에_따라_다시_보낼지_정한다(server, answers, expected, received):
    # given
    server.answers.extend(answers)

    # when
    started = time.monotonic()
    result = discord.send({"content": "확인"})

    # then
    assert result == expected
    assert len(server.bodies) == received
    assert time.monotonic() - started < 2


def test_접속이_안_되면_세_번까지만_보내_본다(server, monkeypatch):
    # given
    server.shutdown()
    server.server_close()
    monkeypatch.setattr(discord, "TOTAL_SECONDS", 10.0)

    # when
    result = discord.send({"content": "확인"})

    # then
    assert result == ("FAILED", 3)


@pytest.mark.parametrize(
    "address",
    (
        "https://example.com/api/webhooks/1/a",
        "https://discord.com.example.com/api/webhooks/1/a",
        "http://discord.com/api/webhooks/1/a",
        "https://user@discord.com/api/webhooks/1/a",
        "https://discord.com/other",
        "https://discord.com:bad/api/webhooks/1/a",
        "https://discord.com/api/webhooks/1/a\nb",
    ),
)
def test_정한_주소가_아니면_보내지_않는다(monkeypatch, address):
    # given
    monkeypatch.setenv(discord.WEBHOOK_KEY, address)
    monkeypatch.setattr(discord, "post_once", lambda *args: pytest.fail("보내면 안 됨"))

    # when
    result = discord.send({})

    # then
    assert result == ("FAILED", 0)


def test_주소가_없으면_보내지_않고_꺼짐으로_남긴다(monkeypatch, tmp_path):
    # given
    monkeypatch.delenv(discord.WEBHOOK_KEY, raising=False)
    monkeypatch.setattr(discord, "SETTINGS_FILE", tmp_path / "없음")

    # when
    result = discord.send({})

    # then
    assert result == ("OFF", 0)


def test_알림_처리가_깨져도_밖으로_오류를_내지_않고_주소를_남기지_않는다(monkeypatch, tmp_path, caplog):
    # given
    monkeypatch.setenv(discord.WEBHOOK_KEY, f"http://127.0.0.1:1{SECRET_PATH}")
    blocked = tmp_path / "파일"
    blocked.write_text("", encoding="utf-8")

    def broken(payload):
        raise RuntimeError(SECRET_PATH)

    # when
    with caplog.at_level(logging.DEBUG):
        results = [
            quietly(lambda: AlertBook(blocked).failed(event())),
            quietly(lambda: AlertBook(tmp_path, broken).failed(event())),
        ]

    # then
    assert results == ["ERROR", "ERROR"]
    assert "secret-value" not in caplog.text


@pytest.mark.parametrize(
    ("error", "expected"),
    (
        (OperationalError("SELECT 1", {}, pymysql.err.OperationalError(2003, "x")), MYSQL_CONNECTION),
        (OperationalError("SELECT 1", {}, pymysql.err.OperationalError(1205, "x")), LOAD),
        (ClickHouseLost("x"), CLICKHOUSE_CONNECTION),
        (DatabaseError("received ClickHouse error code 516\n"), CLICKHOUSE_CONNECTION),
        (DatabaseError("received ClickHouse error code 16\n"), LOAD),
        (RuntimeError("x"), LOAD),
    ),
)
def test_오류를_연결과_적재로_나눈다(error, expected):
    # given
    otherwise = LOAD

    # when
    found = classify(error, otherwise)

    # then
    assert found == expected


def test_결과_파일에는_정한_유형과_건수만_남는다(monkeypatch, tmp_path):
    # given
    path = tmp_path / "가" / "나.json"
    monkeypatch.setenv(REPORT_PATH, str(path))

    # when
    write_report(source_count=3, patient_no=7)
    write_report(MISMATCH, mismatch_count=2)

    # then
    assert read_report(path) == {"source_count": 3, "mismatch_count": 2, "error_type": MISMATCH}
    assert "patient" not in path.read_text(encoding="utf-8")


class AirflowTaskTimeout(Exception):
    pass


def task_instance(task_id, state, tried=1):
    return types.SimpleNamespace(
        dag_id="emr_daily_etl",
        task_id=task_id,
        state=state,
        try_number=tried,
        map_index=-1,
        max_tries=2 if tried < 4 else 5,
        task=types.SimpleNamespace(retries=2),
        start_date=START,
        end_date=START + timedelta(seconds=4),
    )


def airflow_context(*instances, exception=None):
    run = types.SimpleNamespace(
        id=7,
        dag_id="emr_daily_etl",
        run_id="manual__2026-12-29T10:00:00+09:00",
        run_type="manual",
        start_date=START,
        end_date=START + timedelta(seconds=9),
        get_task_instances=lambda: list(instances),
    )
    moments = {"data_interval_end": START, "logical_date": START, "params": {}}
    return {"dag_run": run, "task_instance": instances[0], "exception": exception, **moments}


@pytest.mark.parametrize(
    ("exception", "expected"),
    (
        (AirflowTaskTimeout("x"), TIMEOUT),
        (RuntimeError("Bash command failed. The command returned a non-zero exit code 137."), KILLED),
        (RuntimeError("Bash command failed. The command returned a non-zero exit code 1."), UNKNOWN),
    ),
)
def test_결과_파일이_없으면_멈춘_방식으로_유형을_정한다(monkeypatch, tmp_path, exception, expected):
    # given
    monkeypatch.setattr(airflow_alerts, "DIRECTORY", tmp_path)
    context = airflow_context(task_instance("load_payment_statistics", "failed", 3), exception=exception)

    # when
    found = airflow_alerts.task_event(context, "시험 DB", "원본>대상")

    # then
    assert (found.error_type, found.tried, found.allowed_tries, found.seconds) == (expected, 3, 3, 4.0)


def test_다시_실행한_뒤에는_재시도를_처음부터_센다(monkeypatch, tmp_path):
    # given
    monkeypatch.setattr(airflow_alerts, "DIRECTORY", tmp_path)
    context = airflow_context(task_instance("load_payment_statistics", "failed", 5))

    # when
    found = airflow_alerts.task_event(context, "시험 DB", "원본>대상")

    # then
    assert (found.tried, found.allowed_tries) == (2, 3)


@pytest.mark.parametrize(
    ("chosen", "kind", "expected"),
    ((None, "manual", "2026-12-27"), (None, "scheduled", "2026-12-28"), ("2026-12-01", "manual", "2026-12-01")),
)
def test_대조할_날짜는_한국_시각의_전날이고_고른_날짜가_먼저다(chosen, kind, expected):
    # given
    logical, end = datetime(2026, 12, 28, 14, 0, tzinfo=timezone.utc), datetime(2026, 12, 28, 19, 0, tzinfo=timezone.utc)

    # when
    found = airflow_alerts.target_date({"target_date": chosen}, types.SimpleNamespace(run_type=kind), end, logical)

    # then
    assert found == expected


def test_실행_실패부터_복구까지_Airflow_의_값으로_세_번만_알린다(monkeypatch, tmp_path, server):
    # given
    monkeypatch.setattr(airflow_alerts, "DIRECTORY", tmp_path)
    report = airflow_alerts.report_path("emr_daily_etl", 7, "load_payment_statistics", 3)
    monkeypatch.setenv(REPORT_PATH, str(report))
    write_report(LOAD, source_count=10, loaded_count=0)
    calls = airflow_alerts.callbacks("시험 DB", "원본>대상")
    failed = airflow_context(task_instance("load_payment_statistics", "failed", 3))
    passed = airflow_context(task_instance("load_payment_statistics", "success", 4))
    passed["dag_run"].end_date = START + timedelta(minutes=2)

    # when
    for _ in range(2):
        calls["task"]["on_failure_callback"](failed)
        calls["dag"]["on_failure_callback"](failed)
    calls["dag"]["on_success_callback"](passed)
    calls["dag"]["on_success_callback"](passed)

    # then
    titles = [body["embeds"][0]["title"] for body in server.bodies]
    assert titles == ["🔴 배치 단계 최종 실패", "🔴 DAG 실행 최종 실패", "🟢 배치 정상 복구"]
    kinds = [field["value"] for body in server.bodies for field in body["embeds"][0]["fields"] if field["name"] == "오류 유형"]
    assert kinds == ["적재 실패"] * 3


@pytest.mark.parametrize(("second", "whole", "month"), [("success", True, True), ("failed", False, False)])
def test_같은_단계가_여러_달로_나뉘면_모두_끝나야_끝난_것으로_보고_결과_파일도_따로_쓴다(second, whole, month):
    # given
    first, other = task_instance("rebuild_month", "success"), task_instance("rebuild_month", second)
    first.map_index, other.map_index = 0, 1

    # when
    event = airflow_alerts.run_event(airflow_context(first, other), "시험 DB", "원본>대상")

    # then
    assert ("" in event.succeeded, "rebuild_month" in event.succeeded) == (whole, month)
    assert [airflow_alerts.report_name(each) for each in (first, other)] == ["rebuild_month-0", "rebuild_month-1"]
