from __future__ import annotations

import argparse
import sys
from datetime import date, timedelta
from pathlib import Path

PROJECT_ROOT = Path(__file__).resolve().parents[1]
if str(PROJECT_ROOT) not in sys.path:
    sys.path.append(str(PROJECT_ROOT))

from common.config import load_settings
from common.db_clickhouse import create_clickhouse_client
from common.db_mysql import create_mysql_engine, day_range, fetch_rows
from common.job_report import LOAD, MISMATCH, UNKNOWN, reports_failure, write_report
from common.logger import get_logger
from common.payment_result import PaymentResult, latest_result, result_name
from common.read_audit_validation import find_read_audit_mismatches

MYSQL_TREATMENT_SQL = """
SELECT
    CAST(COALESCE(SUM(v.every_count) - SUM(v.cancelled_count), 0) AS UNSIGNED) AS total_count,
    CAST(COUNT(CASE WHEN v.every_count > v.cancelled_count THEN v.patient_no END) AS UNSIGNED) AS visit_patient_count,
    CAST(COUNT(DISTINCT CASE WHEN v.every_count > v.cancelled_count THEN v.patient_no END) AS UNSIGNED) AS unique_patient_count,
    CAST(COALESCE(SUM(v.every_fee) - SUM(v.cancelled_fee), 0) AS UNSIGNED) AS total_fee
FROM (
    SELECT
        t.patient_no,
        COUNT(*) AS every_count,
        COUNT(CASE WHEN t.treatment_status = 'CANCELLED' THEN 1 END) AS cancelled_count,
        COALESCE(SUM(p.payment_total_amount), 0) AS every_fee,
        COALESCE(SUM(CASE WHEN t.treatment_status = 'CANCELLED' THEN p.payment_total_amount END), 0) AS cancelled_fee
    FROM treatments t
    LEFT JOIN department d ON d.id = t.department_id
    LEFT JOIN payment p ON p.treatment_id = t.treatment_id
    WHERE t.treatment_date >= :start
      AND t.treatment_date < :end
      AND t.intt_cd = :intt_cd
    GROUP BY COALESCE(d.department_name, t.treatment_dept, '미지정'), t.patient_no
) v
"""

MYSQL_PAYMENT_SQL = """
SELECT
    CAST(COUNT(*) AS UNSIGNED) AS payment_count,
    CAST(COALESCE(SUM(p.payment_total_amount), 0) AS UNSIGNED) AS total_amount,
    CAST(COALESCE(SUM(IF(p.payment_status IN ('UNPAID', 'PARTIAL'), p.payment_remain_money, 0)), 0) AS UNSIGNED) AS unpaid_amount
FROM payment p
WHERE p.created_date >= :start
  AND p.created_date < :end
  AND p.intt_cd = :intt_cd
"""

CLICKHOUSE_TREATMENT_SQL = """
SELECT
    sum(treatment_count) AS total_count,
    sum(patient_count) AS visit_patient_count,
    uniqExactMerge(unique_patient_state) AS unique_patient_count,
    sum(total_medical_fee) AS total_fee
FROM analytics_treatment_daily
WHERE metric_date = %(target_date)s
  AND intt_cd = %(intt_cd)s
"""

CLICKHOUSE_PAYMENT_SQL = """
SELECT
    sum(payment_count) AS payment_count,
    sum(total_amount) AS total_amount,
    sum(unpaid_amount) AS unpaid_amount
FROM analytics_payment_daily
WHERE metric_date = %(target_date)s
  AND intt_cd = %(intt_cd)s
"""


MYSQL_RECEIPT_SQL = """
SELECT
    CAST(COALESCE(SUM(t.transaction_type = 'COLLECT'), 0) AS UNSIGNED) AS received_count,
    CAST(COALESCE(SUM(IF(t.transaction_type = 'COLLECT', t.amount, 0)), 0) AS UNSIGNED) AS received_amount,
    CAST(COALESCE(SUM(t.transaction_type = 'REFUND'), 0) AS UNSIGNED) AS refunded_count,
    CAST(COALESCE(SUM(IF(t.transaction_type = 'REFUND', t.amount, 0)), 0) AS UNSIGNED) AS refunded_amount
FROM payment_transaction t
LEFT JOIN payment p ON p.payment_id = t.payment_id
WHERE t.created_at >= :start
  AND t.created_at < :end
  AND t.actor_id IS NOT NULL
  AND COALESCE(t.intt_cd, p.intt_cd) COLLATE utf8mb4_bin = :intt_cd
"""

CLICKHOUSE_RECEIPT_SQL = """
SELECT
    sumIf(transaction_count, event = 'COLLECT') AS received_count,
    sumIf(amount, event = 'COLLECT') AS received_amount,
    sumIf(transaction_count, event = 'REFUND') AS refunded_count,
    sumIf(amount, event = 'REFUND') AS refunded_amount
FROM analytics_payment_transaction_hourly
WHERE metric_date = %(target_date)s
  AND intt_cd = %(intt_cd)s
"""

UNBALANCED_RECEIPT_SQL = """
SELECT CAST(COUNT(*) AS UNSIGNED) AS unbalanced
FROM (
    SELECT p.payment_id
    FROM payment p
    JOIN payment_transaction t ON t.payment_id = p.payment_id
    WHERE p.intt_cd = :intt_cd
      AND p.payment_id IN (
          SELECT d.payment_id FROM payment_transaction d WHERE d.created_at >= :start AND d.created_at < :end
      )
    GROUP BY p.payment_id, p.payment_current_money
    HAVING SUM(IF(t.transaction_type = 'COLLECT', t.amount, -t.amount)) <> COALESCE(p.payment_current_money, 0)
) v
"""

MYSQL_READ_AUDIT_SQL = """
SELECT
    CAST(COUNT(*) AS UNSIGNED) AS read_count,
    CAST(COUNT(DISTINCT user_id) AS UNSIGNED) AS user_count
FROM audit_log
WHERE action_type = 'READ'
  AND DATE(created_at) = :target_date
"""

CLICKHOUSE_READ_AUDIT_SQL = """
SELECT
    sum(read_count) AS read_count,
    uniqExact(user_id) AS user_count
FROM analytics_read_audit_daily
WHERE metric_date = %(target_date)s
"""


MYSQL_INSTITUTION_SQL = """
SELECT t.intt_cd AS intt_cd FROM treatments t WHERE t.treatment_date >= :start AND t.treatment_date < :end
UNION
SELECT p.intt_cd FROM payment p WHERE p.created_date >= :start AND p.created_date < :end
UNION
SELECT COALESCE(r.intt_cd, q.intt_cd) COLLATE utf8mb4_bin FROM payment_transaction r LEFT JOIN payment q ON q.payment_id = r.payment_id
WHERE r.created_at >= :start AND r.created_at < :end AND r.actor_id IS NOT NULL
"""

CLICKHOUSE_INSTITUTION_SQL = """
SELECT intt_cd FROM analytics_treatment_daily WHERE metric_date = %(target_date)s
UNION DISTINCT
SELECT intt_cd FROM analytics_payment_daily WHERE metric_date = %(target_date)s
UNION DISTINCT
SELECT intt_cd FROM analytics_payment_transaction_hourly WHERE metric_date = %(target_date)s
"""


def default_target_date() -> str:
    return (date.today() - timedelta(days=1)).isoformat()


TREATMENT_KEYS = ("total_count", "visit_patient_count", "unique_patient_count", "total_fee")
PAYMENT_KEYS = ("payment_count", "total_amount", "unpaid_amount")
RECEIPT_KEYS = ("received_count", "received_amount", "refunded_count", "refunded_amount")


def at_payment_result(sql: str, result: PaymentResult) -> str:
    for name in ("analytics_payment_daily", "analytics_payment_transaction_hourly"):
        sql = sql.replace(name, result_name(name, result.result_no))
    return sql


def find_institutions(engine, ch_client, target_date: str, result: PaymentResult) -> tuple[list[str], bool]:
    found = {row["intt_cd"] or "" for row in fetch_rows(engine, MYSQL_INSTITUTION_SQL, day_range(target_date))}
    stored = ch_client.query(at_payment_result(CLICKHOUSE_INSTITUTION_SQL, result), parameters={"target_date": target_date})
    found.update(row[0] or "" for row in stored.result_rows)
    return sorted(found - {""}), "" in found


def find_institution_mismatches(
    engine, ch_client, target_date: str, institution: str, result: PaymentResult
) -> tuple[list[str], dict]:
    params = {"target_date": target_date, "intt_cd": institution}
    ranged = {**day_range(target_date), "intt_cd": institution}
    mysql_t = fetch_rows(engine, MYSQL_TREATMENT_SQL, ranged)[0]
    mysql_p = fetch_rows(engine, MYSQL_PAYMENT_SQL, ranged)[0]
    mysql_r = fetch_rows(engine, MYSQL_RECEIPT_SQL, ranged)[0]
    ch_t = dict(zip(TREATMENT_KEYS, ch_client.query(CLICKHOUSE_TREATMENT_SQL, parameters=params).first_row))
    ch_p = dict(zip(PAYMENT_KEYS, ch_client.query(at_payment_result(CLICKHOUSE_PAYMENT_SQL, result), parameters=params).first_row))
    ch_r = dict(zip(RECEIPT_KEYS, ch_client.query(at_payment_result(CLICKHOUSE_RECEIPT_SQL, result), parameters=params).first_row))
    mismatches = []
    unbalanced = int(fetch_rows(engine, UNBALANCED_RECEIPT_SQL, ranged)[0]["unbalanced"])
    if unbalanced:
        mismatches.append(f"  [{institution}] 거래 기록의 합과 수납에 적힌 받은 돈이 다른 수납: {unbalanced}건")
    for name, keys, source, stored in (
        ("treatment", TREATMENT_KEYS, mysql_t, ch_t),
        ("payment", PAYMENT_KEYS, mysql_p, ch_p),
        ("receipt", RECEIPT_KEYS, mysql_r, ch_r),
    ):
        for key in keys:
            mysql_val = int(source[key] or 0)
            ch_val = int(stored[key] or 0)
            if mysql_val != ch_val:
                mismatches.append(f"  [{institution}] {name}.{key}: MySQL={mysql_val}, ClickHouse={ch_val}")
    return mismatches, {**mysql_t, **mysql_p, **mysql_r}


@reports_failure(UNKNOWN)
def main() -> None:
    parser = argparse.ArgumentParser(description="MySQL-ClickHouse 데이터 정합성 검증")
    parser.add_argument("--target-date", default=default_target_date(), help="검증 대상 날짜(YYYY-MM-DD)")
    parser.add_argument("--institution", help="기관 코드. 비워 두면 그날 자료가 있는 모든 기관을 기관마다 검증한다")
    args = parser.parse_args()

    settings = load_settings()
    logger = get_logger("validate_data", settings)

    logger.info("데이터 정합성 검증 시작: %s", args.target_date)

    engine = create_mysql_engine(settings)
    ch_client = create_clickhouse_client(settings)

    result = latest_result(ch_client)
    if result is None:
        write_report(LOAD)
        logger.warning("공개된 수납 통계가 없어 대조하지 못했습니다")
        sys.exit(1)

    missing_code = False
    if args.institution:
        institutions = [args.institution]
    else:
        institutions, missing_code = find_institutions(engine, ch_client, args.target_date, result)
    if missing_code:
        logger.warning("기관 코드가 없는 자료가 있습니다. 어느 기관 통계에도 들어가지 않습니다: %s", args.target_date)

    mismatches = []
    for institution in institutions:
        found, totals = find_institution_mismatches(engine, ch_client, args.target_date, institution, result)
        mismatches.extend(found)
        logger.info(
            "기관별 대조: %s 기관=%s (진료=%s, 연환자=%s, 실환자=%s, 진료비=%s, 결제=%s, 결제액=%s, 미수=%s, 받은 돈=%s, 돌려준 돈=%s, 불일치=%s)",
            args.target_date,
            institution,
            totals["total_count"],
            totals["visit_patient_count"],
            totals["unique_patient_count"],
            totals["total_fee"],
            totals["payment_count"],
            totals["total_amount"],
            totals["unpaid_amount"],
            totals["received_amount"],
            totals["refunded_amount"],
            len(found),
        )

    mysql_r = fetch_rows(engine, MYSQL_READ_AUDIT_SQL, {"target_date": args.target_date})[0]
    ch_r_row = ch_client.query(CLICKHOUSE_READ_AUDIT_SQL, parameters={"target_date": args.target_date}).first_row
    mismatches.extend(find_read_audit_mismatches(mysql_r, {"read_count": ch_r_row[0], "user_count": ch_r_row[1]}))

    write_report(MISMATCH if mismatches else None, checked_count=len(institutions), mismatch_count=len(mismatches))
    if mismatches:
        logger.warning("정합성 불일치 발견 (%s):\n%s", args.target_date, "\n".join(mismatches))
        sys.exit(1)

    logger.info(
        "정합성 검증 통과: %s (기관=%s, 조회=%s)", args.target_date, len(institutions), mysql_r["read_count"]
    )


if __name__ == "__main__":
    main()
