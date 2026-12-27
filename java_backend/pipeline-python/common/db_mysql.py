from __future__ import annotations

from datetime import date, timedelta
from typing import Any

from sqlalchemy import create_engine, text
from sqlalchemy.engine import URL, Connection, Engine

from common.config import PipelineSettings


def create_mysql_engine(settings: PipelineSettings) -> Engine:
    mysql = settings.mysql
    url = URL.create(
        "mysql+pymysql",
        username=mysql.username,
        password=mysql.password,
        host=mysql.host,
        port=mysql.port,
        database=mysql.database,
        query={"charset": "utf8mb4"},
    )
    return create_engine(url, pool_pre_ping=True)


def fetch_rows(engine: Engine, query: str, params: dict[str, Any] | None = None) -> list[dict[str, Any]]:
    with engine.connect() as connection:
        return read_rows(connection, query, params)


def read_rows(connection: Connection, query: str, params: dict[str, Any] | None = None) -> list[dict[str, Any]]:
    result = connection.execute(text(query), params or {})
    return [dict(row._mapping) for row in result]


def day_range(target_date: str) -> dict[str, date]:
    start = date.fromisoformat(str(target_date)[:10])
    return {"start": start, "end": start + timedelta(days=1)}
