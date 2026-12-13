from __future__ import annotations


def find_read_audit_mismatches(mysql_row: dict, clickhouse_row: dict) -> list[str]:
    mismatches = []
    for key in ("read_count", "user_count"):
        mysql_val = int(mysql_row.get(key) or 0)
        ch_val = int(clickhouse_row.get(key) or 0)
        if mysql_val != ch_val:
            mismatches.append(f"  read_audit.{key}: MySQL={mysql_val}, ClickHouse={ch_val}")
    return mismatches
