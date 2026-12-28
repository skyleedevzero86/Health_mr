from __future__ import annotations

from dataclasses import dataclass, replace

from common.statistics_tables import StatisticsTable

PAYMENT_BASIS = "billed-by-created-date.received-by-transaction-date.v1"
RESULT_TABLE = "analytics_payment_result"
RESULT_COLUMNS = ("basis", "read_at", "result_no", "full_read_at")


@dataclass(frozen=True)
class PaymentResult:
    read_at: int
    result_no: int
    full_read_at: int


def latest_result(client) -> PaymentResult | None:
    rows = client.query(
        f"SELECT read_at, result_no, full_read_at FROM {RESULT_TABLE} WHERE basis = %(basis)s "
        "ORDER BY read_at DESC, result_no DESC LIMIT 1",
        parameters={"basis": PAYMENT_BASIS},
    ).result_rows
    return PaymentResult(*(int(value) for value in rows[0])) if rows else None


def result_name(table_name: str, result_no: int) -> str:
    return f"{table_name}_r{int(result_no)}"


def at_result(table: StatisticsTable, result_no: int) -> StatisticsTable:
    name = result_name(table.name, result_no)
    return replace(
        table,
        name=name,
        counted=tuple(replace(count, stored=count.stored.replace(table.name, name)) for count in table.counted),
    )
