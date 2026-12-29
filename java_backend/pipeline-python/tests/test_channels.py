import json
import logging
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import pytest

from common import channels, discord, telegram

TOKEN = "123456789:" + "a" * 35
PAYLOAD = {"embeds": [{"title": "🔴 배치 단계 최종 실패", "fields": [{"name": "DAG", "value": "emr_<daily>_etl"}]}]}


@pytest.fixture
def server(monkeypatch):
    class Handler(BaseHTTPRequestHandler):
        def do_POST(self):
            body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
            self.server.received[self.path] = body
            self.send_response(self.server.answers["telegram" if self.path.startswith("/bot") else "discord"])
            self.end_headers()

        def log_message(self, *args):
            return

    found = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    found.received, found.answers = {}, {"discord": 204, "telegram": 200}
    threading.Thread(target=found.serve_forever, daemon=True).start()
    address = f"http://127.0.0.1:{found.server_port}"
    monkeypatch.setattr(telegram, "SERVER", address)
    monkeypatch.setenv(discord.WEBHOOK_KEY, f"{address}/api/webhooks/1/a")
    monkeypatch.setenv(telegram.TOKEN_KEY, TOKEN)
    monkeypatch.setenv(telegram.CHAT_KEY, "-1001234")
    yield found
    found.shutdown()
    found.server_close()


def test_두_곳에_같은_내용을_한_번씩_보낸다(server):
    # given
    paths = {"/api/webhooks/1/a", f"/bot{TOKEN}/sendMessage"}

    # when
    result = channels.send(PAYLOAD)

    # then
    assert result == ("SENT", 1)
    assert set(server.received) == paths
    message = server.received[f"/bot{TOKEN}/sendMessage"]
    assert message["chat_id"] == "-1001234"
    assert message["text"] == "🔴 배치 단계 최종 실패\n\nDAG: emr_<daily>_etl"


@pytest.mark.parametrize(
    ("discord_answer", "telegram_answer", "expected"),
    ((204, 401, "SENT"), (404, 200, "SENT"), (404, 401, "FAILED")),
)
def test_한_곳이_거절해도_다른_곳에_닿으면_보낸_것으로_본다(server, caplog, discord_answer, telegram_answer, expected):
    # given
    server.answers.update(discord=discord_answer, telegram=telegram_answer)

    # when
    with caplog.at_level(logging.DEBUG):
        status, _ = channels.send(PAYLOAD)

    # then
    assert status == expected
    assert len(server.received) == 2
    assert "결과=FAILED" in caplog.text
    assert TOKEN not in caplog.text


def test_한_곳에서_오류가_나도_다른_곳에는_보낸다(server, monkeypatch, caplog):
    # given
    def broken(payload):
        raise RuntimeError(TOKEN)

    monkeypatch.setattr(telegram, "send", broken)

    # when
    result = channels.send(PAYLOAD)

    # then
    assert result == ("SENT", 1)
    assert TOKEN not in caplog.text


@pytest.mark.parametrize(("status", "expected"), ((discord.UNCONFIRMED, "UNCONFIRMED"), (discord.OFF, "FAILED")))
def test_도착을_모르는_곳이_있으면_실패보다_먼저_남긴다(monkeypatch, status, expected):
    # given
    monkeypatch.setattr(discord, "send", lambda payload: (status, 1))
    monkeypatch.setattr(telegram, "send", lambda payload: (discord.FAILED, 3))

    # when
    result = channels.send(PAYLOAD)

    # then
    assert result == (expected, 3)


def test_텔레그램_값이_없으면_Discord_로만_보낸다(server, monkeypatch):
    # given
    monkeypatch.setenv(telegram.TOKEN_KEY, "")
    monkeypatch.setenv(telegram.CHAT_KEY, "")

    # when
    result = channels.send(PAYLOAD)

    # then
    assert result == ("SENT", 1)
    assert list(server.received) == ["/api/webhooks/1/a"]


def test_두_곳_모두_값이_없으면_꺼짐으로_남긴다():
    # given
    payload = PAYLOAD

    # when
    result = channels.send(payload)

    # then
    assert result == ("OFF", 0)


@pytest.mark.parametrize(
    ("token", "chat"),
    ((TOKEN, ""), ("", "1234"), ("잘못된 값", "1234"), (TOKEN + "/../x", "1234"), (TOKEN, "대화방 이름")),
)
def test_텔레그램_값이_하나만_있거나_모양이_다르면_보내지_않는다(monkeypatch, token, chat):
    # given
    monkeypatch.setenv(telegram.TOKEN_KEY, token)
    monkeypatch.setenv(telegram.CHAT_KEY, chat)
    monkeypatch.setattr(discord, "post_once", lambda *args: pytest.fail("보내면 안 됨"))

    # when
    result = telegram.send(PAYLOAD)

    # then
    assert result == ("FAILED", 0)
