from __future__ import annotations

import http.client
import json
import os
import threading
import time
from email.utils import parsedate_to_datetime
from pathlib import Path
from urllib.parse import urlsplit

from dotenv import dotenv_values

WEBHOOK_KEY = "DISCORD_WEBHOOK_URL"
SETTINGS_FILE = Path(__file__).resolve().parents[1] / ".env"
DISCORD_HOSTS = ("discord.com", "discordapp.com")
LOCAL_HOSTS = ("127.0.0.1", "localhost", "host.docker.internal")

SENT = "SENT"
FAILED = "FAILED"
UNCONFIRMED = "UNCONFIRMED"
OFF = "OFF"

ATTEMPTS = 3
ATTEMPT_SECONDS = 3.0
TOTAL_SECONDS = 10.0
WAITS = (0.5, 1.5)
RETRY = "RETRY"


def load_setting(key: str) -> str | None:
    value = os.environ.get(key)
    if value is None:
        value = dotenv_values(SETTINGS_FILE).get(key)
    return value.strip() if value and value.strip() else None


def load_webhook() -> str | None:
    return load_setting(WEBHOOK_KEY)


def allowed(webhook: str) -> bool:
    if any(character <= " " or character == "\x7f" for character in webhook):
        return False
    try:
        parts = urlsplit(webhook)
        parts.port
    except ValueError:
        return False
    if parts.username or parts.password or parts.fragment or not parts.path.startswith("/api/webhooks/"):
        return False
    if parts.scheme == "https":
        return parts.hostname in DISCORD_HOSTS and parts.port in (None, 443)
    return parts.scheme == "http" and parts.hostname in LOCAL_HOSTS


def wait_time(header: str | None) -> float | None:
    if not header:
        return None
    try:
        return max(0.0, float(header))
    except ValueError:
        pass
    try:
        return max(0.0, parsedate_to_datetime(header).timestamp() - time.time())
    except (TypeError, ValueError):
        return None


def post_once(webhook: str, body: bytes, seconds: float) -> tuple[str, float | None]:
    parts = urlsplit(webhook)
    kind = http.client.HTTPSConnection if parts.scheme == "https" else http.client.HTTPConnection
    connection = kind(parts.hostname, parts.port, timeout=seconds)
    path = parts.path + (f"?{parts.query}" if parts.query else "")
    try:
        try:
            connection.connect()
        except OSError:
            return RETRY, None
        try:
            headers = {"Content-Type": "application/json", "User-Agent": "pipeline-alert/1.0"}
            connection.request("POST", path, body, headers)
            response = connection.getresponse()
        except (OSError, http.client.HTTPException):
            return UNCONFIRMED, None
        if 200 <= response.status < 300:
            return SENT, None
        if response.status == 429 or response.status >= 500:
            return RETRY, wait_time(response.getheader("Retry-After"))
        return FAILED, None
    finally:
        connection.close()


def deliver(webhook: str, body: bytes, outcome: dict, deadline: float) -> None:
    for attempt in range(ATTEMPTS):
        left = deadline - time.monotonic()
        if left <= 0:
            return
        outcome.update(status=UNCONFIRMED, attempts=attempt + 1)
        status, asked = post_once(webhook, body, min(ATTEMPT_SECONDS, left))
        outcome["status"] = FAILED if status == RETRY else status
        if status != RETRY or attempt + 1 == ATTEMPTS:
            return
        pause = WAITS[attempt] if asked is None else asked
        if time.monotonic() + pause >= deadline:
            return
        time.sleep(pause)


def send(payload: dict) -> tuple[str, int]:
    webhook = load_webhook()
    if webhook is None:
        return OFF, 0
    if not allowed(webhook):
        return FAILED, 0
    return send_to(webhook, payload)


def send_to(webhook: str, payload: dict) -> tuple[str, int]:
    outcome = {"status": FAILED, "attempts": 0}
    body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    deadline = time.monotonic() + TOTAL_SECONDS
    worker = threading.Thread(target=run_quietly, args=(webhook, body, outcome, deadline), daemon=True)
    worker.start()
    worker.join(TOTAL_SECONDS + 0.5)
    final = dict(outcome)
    return final["status"], final["attempts"]


def run_quietly(webhook: str, body: bytes, outcome: dict, deadline: float) -> None:
    try:
        deliver(webhook, body, outcome, deadline)
    except Exception:
        outcome["status"] = FAILED
