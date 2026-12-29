from __future__ import annotations

import functools
import json
import os
import re
from pathlib import Path

REPORT_PATH = "PIPELINE_JOB_REPORT"

MYSQL_CONNECTION = "MYSQL_CONNECTION"
CLICKHOUSE_CONNECTION = "CLICKHOUSE_CONNECTION"
EXTRACT = "EXTRACT"
LOAD = "LOAD"
MISMATCH = "MISMATCH"
BUSY = "BUSY"
TIMEOUT = "TIMEOUT"
KILLED = "KILLED"
UNKNOWN = "UNKNOWN"
ERROR_TYPES = (MYSQL_CONNECTION, CLICKHOUSE_CONNECTION, EXTRACT, LOAD, MISMATCH, BUSY, TIMEOUT, KILLED, UNKNOWN)
COUNTS = ("source_count", "loaded_count", "checked_count", "mismatch_count")

MYSQL_CONNECTION_CODES = {1040, 1044, 1045, 1049, 1053, 2002, 2003, 2006, 2013}
CLICKHOUSE_CONNECTION_CODES = {81, 192, 193, 194, 209, 210, 516}


def classify(error: BaseException, otherwise: str) -> str:
    seen = set()
    current: BaseException | None = error
    while current is not None and id(current) not in seen:
        seen.add(id(current))
        found = connection_type(current)
        if found:
            return found
        current = getattr(current, "orig", None) or current.__cause__ or current.__context__
    return otherwise


def connection_type(error: BaseException) -> str | None:
    module = type(error).__module__
    if module.startswith("pymysql"):
        code = error.args[0] if error.args else None
        return MYSQL_CONNECTION if code in MYSQL_CONNECTION_CODES or code == 0 else None
    if module.startswith("clickhouse_connect"):
        found = re.search(r"\bcode:? (\d+)", str(error), re.IGNORECASE)
        lost = type(error).__name__ == "OperationalError" or (found and int(found.group(1)) in CLICKHOUSE_CONNECTION_CODES)
        return CLICKHOUSE_CONNECTION if lost else None
    return None


def reports_failure(otherwise: str):
    def wrap(job):
        @functools.wraps(job)
        def wrapped():
            try:
                return job()
            except Exception as error:
                write_report(classify(error, otherwise))
                raise

        return wrapped

    return wrap


def write_report(error_type: str | None = None, **counts: int) -> None:
    path = os.environ.get(REPORT_PATH)
    if not path:
        return
    try:
        target = Path(path)
        target.parent.mkdir(parents=True, exist_ok=True)
        kept = read_report(target)
        kept.update({name: int(value) for name, value in counts.items() if name in COUNTS})
        if error_type:
            kept["error_type"] = error_type
        target.write_text(json.dumps(kept), encoding="utf-8")
    except (OSError, ValueError, TypeError):
        return


def read_report(path: str | Path) -> dict:
    try:
        stored = json.loads(Path(path).read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return {}
    if not isinstance(stored, dict):
        return {}
    report = {name: stored[name] for name in COUNTS if isinstance(stored.get(name), int)}
    if stored.get("error_type") in ERROR_TYPES:
        report["error_type"] = stored["error_type"]
    return report
