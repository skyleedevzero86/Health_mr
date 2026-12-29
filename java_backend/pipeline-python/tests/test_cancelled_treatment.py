import sqlite3
import sys
import types

import pytest

if "clickhouse_connect" not in sys.modules:
    try:
        import clickhouse_connect  # noqa: F401
    except ModuleNotFoundError:
        sys.modules["clickhouse_connect"] = types.ModuleType("clickhouse_connect")

from jobs.extract_treatment_daily import EXTRACT_SQL, PATIENT_KEY_SQL
from jobs.validate_data import MYSQL_TREATMENT_SQL

DAY = {"start": "2026-12-10", "end": "2026-12-11"}


@pytest.fixture
def hospital():
    connection = sqlite3.connect(":memory:")
    connection.row_factory = sqlite3.Row
    connection.executescript(
        """
        CREATE TABLE department (id INTEGER, department_name TEXT);
        CREATE TABLE treatments (treatment_id INTEGER, intt_cd TEXT, treatment_date TEXT, department_id INTEGER,
                                 treatment_dept TEXT, patient_no INTEGER, treatment_status TEXT);
        CREATE TABLE payment (treatment_id INTEGER, payment_status TEXT, payment_total_amount INTEGER);
        INSERT INTO department VALUES (1, '내과'), (2, '외과');
        """
    )
    yield connection
    connection.close()


def visit(connection, number, patient, status, amount, payment="PAID", institution="T001", department=1):
    connection.execute(
        "INSERT INTO treatments VALUES (?, ?, '2026-12-10 09:00:00', ?, NULL, ?, ?)",
        (number, institution, department, patient, status),
    )
    connection.execute("INSERT INTO payment VALUES (?, ?, ?)", (number, payment, amount))


def counted(connection):
    rows = connection.execute(EXTRACT_SQL, DAY).fetchall()
    return [
        (r["intt_cd"], r["department_name"], r["patient_count"], r["treatment_count"], r["total_medical_fee"]) for r in rows
    ]


def test_취소된_진료는_건수와_환자_수와_진료비에서_빠지고_나머지_상태는_모두_남는다(hospital):
    # given
    for number, status in enumerate(("PENDING", "IN_PROGRESS", "COMPLETED", "CANCELLED"), start=1):
        visit(hospital, number, number, status, 10_000)

    # when
    result = counted(hospital)

    # then
    assert result == [("T001", "내과", 3, 3, 30_000)]


def test_같은_환자의_진료_가운데_하나만_취소되면_환자는_남고_취소된_건수와_금액만_빠진다(hospital):
    # given
    visit(hospital, 1, 7, "COMPLETED", 10_000)
    visit(hospital, 2, 7, "CANCELLED", 20_000, "REFUNDED")
    visit(hospital, 3, 8, "CANCELLED", 40_000, "CANCELLED")

    # when
    patients = [row["source_key"] for row in hospital.execute(PATIENT_KEY_SQL, DAY)]

    # then
    assert counted(hospital) == [("T001", "내과", 1, 1, 10_000)]
    assert patients == [7]


def test_환불되거나_수납만_취소된_진료는_진료가_취소되지_않았으므로_그대로_센다(hospital):
    # given
    visit(hospital, 1, 1, "COMPLETED", 10_000, "REFUNDED")
    visit(hospital, 2, 2, "COMPLETED", 20_000, "CANCELLED")

    # when
    result = counted(hospital)

    # then
    assert result == [("T001", "내과", 2, 2, 30_000)]


def test_한_병원의_취소는_다른_병원의_숫자를_바꾸지_않고_모두_취소된_날은_자료가_없다(hospital):
    # given
    visit(hospital, 1, 1, "CANCELLED", 10_000)
    visit(hospital, 2, 1, "COMPLETED", 20_000, institution="T002")

    # when
    result = counted(hospital)

    # then
    assert result == [("T002", "내과", 1, 1, 20_000)]


@pytest.mark.parametrize("institution", ("T001", "T002", "T003"))
def test_원본_대조도_적재와_같은_규칙으로_센다(hospital, institution):
    # given
    visit(hospital, 1, 1, "COMPLETED", 10_000)
    visit(hospital, 2, 1, "COMPLETED", 20_000, department=2)
    visit(hospital, 3, 2, "CANCELLED", 40_000)
    visit(hospital, 4, 1, "PENDING", 80_000, institution="T002")
    loaded = [row for row in counted(hospital) if row[0] == institution]
    patients = {row["source_key"] for row in hospital.execute(PATIENT_KEY_SQL, DAY) if row["intt_cd"] == institution}

    # when
    checked = tuple(hospital.execute(MYSQL_TREATMENT_SQL, {**DAY, "intt_cd": institution}).fetchone())

    # then
    assert checked == (sum(r[3] for r in loaded), sum(r[2] for r in loaded), len(patients), sum(r[4] for r in loaded))


@pytest.mark.parametrize(
    "broken",
    (
        EXTRACT_SQL.replace("AND t.treatment_status <> 'CANCELLED'", ""),
        EXTRACT_SQL.replace("<> 'CANCELLED'", "= 'COMPLETED'"),
    ),
    ids=("취소까지_센_집계", "진행_중을_빠뜨린_집계"),
)
def test_집계_조회문이_잘못되면_원본_대조와_숫자가_달라진다(hospital, broken):
    # given
    visit(hospital, 1, 1, "COMPLETED", 10_000)
    visit(hospital, 2, 2, "IN_PROGRESS", 20_000)
    visit(hospital, 3, 3, "CANCELLED", 40_000)
    wrong = hospital.execute(broken, DAY).fetchone()

    # when
    checked = hospital.execute(MYSQL_TREATMENT_SQL, {**DAY, "intt_cd": "T001"}).fetchone()

    # then
    assert (checked["total_count"], checked["total_fee"]) == (2, 30_000)
    assert wrong["treatment_count"] != checked["total_count"]
    assert wrong["total_medical_fee"] != checked["total_fee"]
