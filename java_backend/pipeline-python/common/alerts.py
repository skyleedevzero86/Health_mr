from __future__ import annotations

import logging
import re
import sqlite3
from contextlib import closing
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
from pathlib import Path

from common import channels, discord
from common.job_report import (
    BUSY,
    CLICKHOUSE_CONNECTION,
    COUNTS,
    ERROR_TYPES,
    EXTRACT,
    KILLED,
    LOAD,
    MISMATCH,
    MYSQL_CONNECTION,
    TIMEOUT,
    UNKNOWN,
)

logger = logging.getLogger("pipeline_alerts")

PROJECT = "Health_mr"
KOREA = timezone(timedelta(hours=9))
WHOLE_RUN = ""
MANUAL = "run_daily_manually"
SENDING = "SENDING"
CLAIM_SECONDS = 60
LOCK_SECONDS = 5
UNCONFIRMED_SENDS = 2
NOT_RUN = "NOT_RUN"
LISTED = 5
DATED = ("extract_read_audit_daily", "load_read_audit_daily", "validate_data")
RED, GREEN = 0xD03B3B, 0x0CA30C

STAGES = {
    "check_connection": "접속 확인",
    "load_clinical_statistics": "진료 통계 적재",
    "load_payment_statistics": "수납 통계 적재",
    "extract_read_audit_daily": "조회 기록 추출",
    "load_read_audit_daily": "조회 기록 적재",
    "validate_data": "원본과 집계 대조",
    "plan_rebuild": "재계산 준비",
    "rebuild_month": "달마다 재계산",
    "switch_result": "새 결과로 전환",
    "rollback_result": "앞 결과로 되돌리기",
    WHOLE_RUN: "실행 전체",
}
ERRORS = {
    MYSQL_CONNECTION: "MySQL 연결 실패",
    CLICKHOUSE_CONNECTION: "ClickHouse 연결 실패",
    EXTRACT: "추출 실패",
    LOAD: "적재 실패",
    MISMATCH: "원본과 집계 불일치",
    BUSY: "앞의 적재가 끝나지 않음",
    TIMEOUT: "제한 시간 초과",
    KILLED: "프로그램 강제 종료",
    UNKNOWN: "분류하지 못한 오류",
}
RUN_ID = re.compile(r"(manual|scheduled|backfill)__\d{4}-\d{2}-\d{2}T[\d:.]+(\+\d{2}:\d{2}|Z)?")
NAME = re.compile(r"[A-Za-z0-9_]{1,80}")

SCHEMA = (
    """CREATE TABLE IF NOT EXISTS incident (
        id INTEGER PRIMARY KEY, scope TEXT NOT NULL, place TEXT NOT NULL, task TEXT NOT NULL,
        target_date TEXT NOT NULL, error_type TEXT NOT NULL, opened_at REAL NOT NULL, last_at REAL NOT NULL, occurrences INTEGER NOT NULL,
        alert TEXT NOT NULL, alert_at REAL NOT NULL, sends INTEGER NOT NULL,
        closed_at REAL, recovery TEXT, recovery_at REAL)""",
    "CREATE UNIQUE INDEX IF NOT EXISTS one_open ON incident (scope, place, task, target_date, error_type) WHERE closed_at IS NULL",
    """CREATE TABLE IF NOT EXISTS event (
        id INTEGER PRIMARY KEY, at REAL NOT NULL, kind TEXT NOT NULL, scope TEXT NOT NULL, task TEXT NOT NULL,
        error_type TEXT NOT NULL, run_id TEXT NOT NULL, tried INTEGER, delivery TEXT NOT NULL,
        attempts INTEGER NOT NULL, send_ms INTEGER NOT NULL)""",
)


@dataclass(frozen=True)
class Event:
    scope: str
    task: str
    run_id: str
    environment: str
    place: str
    at: datetime
    target_date: str = ""
    error_type: str = UNKNOWN
    tried: int | None = None
    allowed_tries: int | None = None
    source_count: int | None = None
    loaded_count: int | None = None
    checked_count: int | None = None
    mismatch_count: int | None = None
    seconds: float | None = None
    succeeded: frozenset[str] = field(default_factory=frozenset)
    unfinished: frozenset[str] = field(default_factory=frozenset)


def dated(event: Event) -> str:
    return event.target_date if event.task in DATED else ""


def total_counts(reports: dict[str, dict]) -> dict[str, int]:
    totals: dict[str, int] = {}
    for task, report in reports.items():
        for name in COUNTS:
            if name in report and not task.startswith("extract_"):
                totals[name] = totals.get(name, 0) + report[name]
    return totals


def safe_name(value: str) -> str:
    return value if NAME.fullmatch(value or "") else "확인할 수 없음"


def safe_run_id(value: str) -> str:
    return value if RUN_ID.fullmatch(value or "") else "직접 적은 실행 번호라 표시하지 않음"


def korean_time(value: datetime | float) -> str:
    moment = datetime.fromtimestamp(value, KOREA) if isinstance(value, (int, float)) else value.astimezone(KOREA)
    return moment.strftime("%Y-%m-%d %H:%M:%S KST")


def length(seconds: float | None) -> str:
    if seconds is None:
        return "확인할 수 없음"
    if seconds < 60:
        return f"{seconds:.1f}초"
    minutes, rest = divmod(int(seconds), 60)
    hours, minutes = divmod(minutes, 60)
    return f"{hours}시간 {minutes}분 {rest}초" if hours else f"{minutes}분 {rest}초"


def counts(event: Event) -> str:
    parts = (
        ("읽은 집계", event.source_count, "줄"),
        ("반영한 집계", event.loaded_count, "줄"),
        ("대조한 병원", event.checked_count, "곳"),
        ("어긋난 항목", event.mismatch_count, "개"),
    )
    return " / ".join(f"{name} {value:,}{unit}" for name, value, unit in parts if value is not None) or "남긴 건수 없음"


def payload(title: str, color: int, rows: list[tuple[str, str]], at: datetime) -> dict:
    return {
        "username": f"{PROJECT} 배치 알림",
        "allowed_mentions": {"parse": []},
        "embeds": [
            {
                "title": title,
                "color": color,
                "fields": [{"name": name, "value": value, "inline": True} for name, value in rows],
                "timestamp": at.astimezone(timezone.utc).isoformat(),
            }
        ],
    }


def heading(event: Event) -> list[tuple[str, str]]:
    task = "실행 전체" if event.task == WHOLE_RUN else safe_name(event.task)
    return [
        ("프로젝트", PROJECT),
        ("실행 환경", event.environment),
        ("DAG", safe_name(event.scope)),
        ("Task", task),
        ("실행 번호", safe_run_id(event.run_id)),
        ("발생 시각", korean_time(event.at)),
    ]


def failure_payload(event: Event) -> dict:
    tried = "자동 재시도 없음" if event.scope == MANUAL else "단계별 알림에 표시"
    if event.tried is not None and event.allowed_tries is not None:
        retried = max(event.tried - 1, 0)
        tried = f"{retried}번 재시도 뒤 최종 실패. 이번 {event.tried}번째"
    title = "🔴 DAG 실행 최종 실패" if event.task == WHOLE_RUN else "🔴 배치 단계 최종 실패"
    title = "🔴 비상용 수동 실행 실패" if event.scope == MANUAL else title
    rows = [
        *heading(event),
        ("실패 단계", STAGES.get(event.task, "확인할 수 없음")),
        ("오류 유형", ERRORS.get(event.error_type, ERRORS[UNKNOWN])),
        ("재시도", tried),
        ("처리 건수", counts(event)),
        ("소요 시간", length(event.seconds)),
        ("복구 여부", "복구 안 됨"),
    ]
    return payload(title, RED, rows, event.at)


def remaining(rows: list[sqlite3.Row]) -> str:
    left = sorted({(row["target_date"], DATED.index(row["task"])) for row in rows})
    named = [f"{day} {STAGES[DATED[step]]}" for day, step in left[:LISTED]]
    return " / ".join(named) + (f" 외 {len(left) - LISTED}건" if len(left) > LISTED else "")


def recovery_payload(event: Event, incidents: list[dict], left: list[sqlite3.Row]) -> dict:
    opened = min(row["opened_at"] for row in incidents)
    causes = [row for row in incidents if row["task"] != WHOLE_RUN] or incidents
    stages = dict.fromkeys(STAGES.get(row["task"], "확인할 수 없음") for row in causes)
    errors = dict.fromkeys(ERRORS.get(row["error_type"], ERRORS[UNKNOWN]) for row in causes)
    rows = [
        *heading(event),
        ("실패했던 단계", " / ".join(stages)),
        ("오류 유형", " / ".join(errors)),
        ("같은 장애 횟수", f"{max(row['occurrences'] for row in causes)}번"),
        ("처리 건수", counts(event)),
        ("소요 시간", length(event.seconds)),
        ("복구 여부", f"복구됨. 첫 알림부터 {length(event.at.timestamp() - opened)}"),
    ]
    if any(row["alert"] != discord.SENT for row in incidents):
        rows.append(("실패 알림", "보내지 못했거나 도착을 확인하지 못한 장애가 있음"))
    if left:
        rows.append(("다시 돌려야 할 것", remaining(left)))
    return payload("🟢 비상용 수동 실행 복구" if event.scope == MANUAL else "🟢 배치 정상 복구", GREEN, rows, event.at)


class AlertBook:
    def __init__(self, directory: str | Path, send=channels.send):
        self.path = Path(directory) / "alerts.db"
        self.send = send

    def connect(self) -> sqlite3.Connection:
        self.path.parent.mkdir(parents=True, exist_ok=True)
        connection = sqlite3.connect(self.path, timeout=LOCK_SECONDS, isolation_level=None)
        connection.row_factory = sqlite3.Row
        for statement in SCHEMA:
            connection.execute(statement)
        return connection

    def retrying(self, event: Event) -> None:
        with closing(self.connect()) as connection:
            self.note(connection, "RETRY", event, "NOT_SENT", 0, 0)

    def failed(self, event: Event) -> str:
        with closing(self.connect()) as connection:
            incident = self.claim_failure(connection, event)
            if incident is None:
                self.note(connection, "FAILURE", event, "DUPLICATE", 0, 0)
                return "DUPLICATE"
            status, attempts, spent = self.deliver(failure_payload(event))
            connection.execute("UPDATE incident SET alert = ? WHERE id = ?", (status, incident))
            self.note(connection, "FAILURE", event, status, attempts, spent)
            return status

    def recovered(self, event: Event) -> str:
        with closing(self.connect()) as connection:
            incidents = self.claim_recovery(connection, event)
            told = [row for row in incidents if row["recovery"] != discord.OFF]
            if not told:
                return "NOTHING"
            status, attempts, spent = self.deliver(recovery_payload(event, told, self.left_over(connection, event)))
            ids = [(status, row["id"]) for row in told]
            connection.executemany("UPDATE incident SET recovery = ? WHERE id = ?", ids)
            self.note(connection, "RECOVERY", event, status, attempts, spent)
            return status

    def deliver(self, message: dict) -> tuple[str, int, int]:
        started = datetime.now(timezone.utc)
        status, attempts = self.send(message)
        return status, attempts, int((datetime.now(timezone.utc) - started).total_seconds() * 1000)

    def claim_failure(self, connection: sqlite3.Connection, event: Event) -> int | None:
        at, now = event.at.timestamp(), datetime.now(timezone.utc).timestamp()
        key = (event.scope, event.place, event.task, dated(event), event.error_type)
        connection.execute("BEGIN IMMEDIATE")
        try:
            self.keep_unfinished(connection, event, now)
            row = connection.execute(
                "SELECT * FROM incident WHERE scope = ? AND place = ? AND task = ? AND target_date = ?"
                " AND error_type = ? AND closed_at IS NULL",
                key,
            ).fetchone()
            if row is None:
                cursor = connection.execute(
                    "INSERT INTO incident (scope, place, task, target_date, error_type, opened_at, last_at,"
                    " occurrences, alert, alert_at, sends) VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?, ?, 1)",
                    (*key, at, at, SENDING, now),
                )
                return cursor.lastrowid
            connection.execute(
                "UPDATE incident SET occurrences = occurrences + 1, last_at = MAX(last_at, ?) WHERE id = ?",
                (at, row["id"]),
            )
            busy = row["alert"] == SENDING and now - row["alert_at"] < CLAIM_SECONDS
            enough = row["alert"] == discord.UNCONFIRMED and row["sends"] >= UNCONFIRMED_SENDS
            if row["alert"] == discord.SENT or busy or enough:
                return None
            connection.execute(
                "UPDATE incident SET alert = ?, alert_at = ?, sends = sends + 1 WHERE id = ?", (SENDING, now, row["id"])
            )
            return row["id"]
        finally:
            connection.execute("COMMIT")

    def keep_unfinished(self, connection: sqlite3.Connection, event: Event, now: float) -> None:
        at = event.at.timestamp()
        connection.executemany(
            "INSERT OR IGNORE INTO incident (scope, place, task, target_date, error_type, opened_at, last_at,"
            " occurrences, alert, alert_at, sends) VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?, ?, 0)",
            [
                (event.scope, event.place, task, event.target_date, NOT_RUN, at, at, discord.OFF, now)
                for task in DATED
                if task in event.unfinished
            ],
        )

    def left_over(self, connection: sqlite3.Connection, event: Event) -> list[sqlite3.Row]:
        return connection.execute(
            "SELECT * FROM incident WHERE scope = ? AND place = ? AND target_date <> '' AND closed_at IS NULL",
            (event.scope, event.place),
        ).fetchall()

    def claim_recovery(self, connection: sqlite3.Connection, event: Event) -> list[dict]:
        at, now = event.at.timestamp(), datetime.now(timezone.utc).timestamp()
        connection.execute("BEGIN IMMEDIATE")
        try:
            rows = connection.execute(
                "SELECT * FROM incident WHERE scope = ? AND place = ? AND (closed_at IS NULL"
                " OR recovery = ? OR (recovery = ? AND recovery_at < ?))",
                (event.scope, event.place, discord.FAILED, SENDING, now - CLAIM_SECONDS),
            ).fetchall()
            rows = self.solved([dict(row) for row in rows], event)
            connection.executemany(
                "UPDATE incident SET closed_at = COALESCE(closed_at, ?), recovery = ?, recovery_at = ? WHERE id = ?",
                [(at, row["recovery"], now, row["id"]) for row in rows],
            )
            return rows
        finally:
            connection.execute("COMMIT")

    def solved(self, rows: list[dict], event: Event) -> list[dict]:
        at = event.at.timestamp()
        unsent = [row for row in rows if row["closed_at"] is not None]
        opened = [row for row in rows if row["closed_at"] is None]
        steps = [row for row in opened if row["task"] != WHOLE_RUN]
        done = [
            row
            for row in steps
            if row["task"] in event.succeeded
            and row["target_date"] in ("", event.target_date)
            and row["last_at"] <= at
        ]
        whole = [row for row in opened if row["task"] == WHOLE_RUN and row["last_at"] <= at]
        cleared = bool(done) and len(done) == len(steps)
        if not (cleared or WHOLE_RUN in event.succeeded):
            whole = []
        for row in [*unsent, *done, *whole]:
            row["recovery"] = discord.OFF if row["alert"] == discord.OFF else SENDING
        if not done and steps:
            for row in whole:
                row["recovery"] = discord.OFF
        return [*unsent, *done, *whole]

    def note(
        self, connection: sqlite3.Connection, kind: str, event: Event, delivery: str, attempts: int, spent: int
    ) -> None:
        connection.execute(
            "INSERT INTO event (at, kind, scope, task, error_type, run_id, tried, delivery, attempts, send_ms)"
            " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            (
                datetime.now(timezone.utc).timestamp(),
                kind,
                event.scope,
                event.task,
                event.error_type if event.error_type in ERROR_TYPES else UNKNOWN,
                safe_run_id(event.run_id),
                event.tried,
                delivery,
                attempts,
                spent,
            ),
        )


def quietly(action) -> str:
    try:
        return action() or "NOTED"
    except Exception as error:
        logger.warning("알림 처리를 끝내지 못했습니다. 배치 결과는 바뀌지 않습니다. 종류=%s", type(error).__name__)
        return "ERROR"
