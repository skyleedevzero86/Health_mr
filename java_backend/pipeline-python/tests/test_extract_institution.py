import json
import sys
import types

if "clickhouse_connect" not in sys.modules:
    try:
        import clickhouse_connect  # noqa: F401
    except ModuleNotFoundError:
        sys.modules["clickhouse_connect"] = types.ModuleType("clickhouse_connect")

from jobs.extract_treatment_daily import build_export_rows
from jobs.load_clickhouse import load_json_rows


def test_기관이_다르면_같은_날짜와_진료과도_따로_묶는다():
    aggregate = [
        {"intt_cd": "T001", "metric_date": "2026-12-20", "department_name": "내과", "patient_count": 1, "treatment_count": 1, "total_medical_fee": 100},
        {"intt_cd": "T002", "metric_date": "2026-12-20", "department_name": "내과", "patient_count": 1, "treatment_count": 1, "total_medical_fee": 200},
    ]
    patients = [
        {"intt_cd": "T001", "metric_date": "2026-12-20", "department_name": "내과", "source_key": 1},
        {"intt_cd": "T002", "metric_date": "2026-12-20", "department_name": "내과", "source_key": 1},
    ]

    rows = build_export_rows(aggregate, patients, "secret")

    assert [r["intt_cd"] for r in rows] == ["T001", "T002"]
    assert len(rows[0]["patient_key_hashes"]) == 1
    assert len(rows[1]["patient_key_hashes"]) == 1


def test_기관_코드가_없으면_빈_값으로_내보내_어느_기관_통계에도_잡히지_않는다():
    aggregate = [{"intt_cd": None, "metric_date": "2026-12-20", "department_name": "내과", "patient_count": 1, "treatment_count": 1, "total_medical_fee": 0}]

    rows = build_export_rows(aggregate, [], "secret")

    assert rows[0]["intt_cd"] == ""


def test_적재_입력에서_기관_코드가_빠진_행도_빈_값으로_채운다(tmp_path):
    path = tmp_path / "in.json"
    path.write_text(json.dumps([{"metric_date": "2026-12-20", "payment_status": "PAID", "payment_count": 1}]), encoding="utf-8")

    rows = load_json_rows(path)

    assert rows[0]["intt_cd"] == ""


def test_읽기_감사_행에는_기관_코드를_붙이지_않는다(tmp_path):
    path = tmp_path / "in.json"
    path.write_text(json.dumps([{"metric_date": "2026-12-20", "user_id": 1, "read_count": 2}]), encoding="utf-8")

    rows = load_json_rows(path)

    assert "intt_cd" not in rows[0]
