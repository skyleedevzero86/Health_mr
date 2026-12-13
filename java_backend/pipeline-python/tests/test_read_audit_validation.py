import sys
from pathlib import Path

sys.path.append(str(Path(__file__).resolve().parents[1]))

from common.read_audit_validation import find_read_audit_mismatches


def test_건수와_직원수가_같으면_불일치가_없다():
    # given
    mysql_row = {"read_count": 4, "user_count": 2}
    clickhouse_row = {"read_count": 4, "user_count": 2}

    # when
    mismatches = find_read_audit_mismatches(mysql_row, clickhouse_row)

    # then
    assert mismatches == []


def test_건수가_다르면_불일치를_알려준다():
    # given
    mysql_row = {"read_count": 4, "user_count": 2}
    clickhouse_row = {"read_count": 3, "user_count": 2}

    # when
    mismatches = find_read_audit_mismatches(mysql_row, clickhouse_row)

    # then
    assert mismatches == ["  read_audit.read_count: MySQL=4, ClickHouse=3"]


def test_빈_값은_0으로_본다():
    # given
    mysql_row = {"read_count": None, "user_count": None}
    clickhouse_row = {"read_count": 0, "user_count": 0}

    # when
    mismatches = find_read_audit_mismatches(mysql_row, clickhouse_row)

    # then
    assert mismatches == []
