import sys
from datetime import date
from pathlib import Path

sys.path.append(str(Path(__file__).resolve().parents[1] / "jobs"))
sys.path.append(str(Path(__file__).resolve().parents[1]))

from jobs.extract_read_audit_daily import EXTRACT_SQL, build_export_rows


def test_행을_내보내는_모양으로_바꾼다():
    # given
    aggregate_rows = [
        {"metric_date": date(2026, 12, 13), "user_id": 9, "entity_type": "Patient", "read_count": 3, "unique_target_count": 2},
    ]

    # when
    rows = build_export_rows(aggregate_rows)

    # then
    assert rows == [
        {"metric_date": "2026-12-13", "user_id": 9, "entity_type": "Patient", "read_count": 3, "unique_target_count": 2},
    ]


def test_빈_값은_0으로_바꾼다():
    # given
    aggregate_rows = [
        {"metric_date": "2026-12-13", "user_id": 9, "entity_type": "BloodBank", "read_count": None, "unique_target_count": None},
    ]

    # when
    rows = build_export_rows(aggregate_rows)

    # then
    assert rows[0]["read_count"] == 0
    assert rows[0]["unique_target_count"] == 0


def test_환자번호와_대상값은_내보내지_않는다():
    # given
    aggregate_rows = [
        {"metric_date": "2026-12-13", "user_id": 9, "entity_type": "Patient", "read_count": 1, "unique_target_count": 1, "entity_id": "1000002"},
    ]

    # when
    rows = build_export_rows(aggregate_rows)

    # then
    assert "entity_id" not in rows[0]
    assert "1000002" not in str(rows)


def test_조회_기록만_추출한다():
    # given
    sql = EXTRACT_SQL

    # when
    reads_only = "action_type = 'READ'" in sql

    # then
    assert reads_only
    assert "before_data" not in sql
    assert "after_data" not in sql
