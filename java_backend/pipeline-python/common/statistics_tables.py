from __future__ import annotations

from collections.abc import Mapping
from dataclasses import dataclass, field
from datetime import date

FIRST_DAY = date(1970, 1, 1)
LAST_DAY = date(2149, 6, 6)

VISIT_QUERY = """
SELECT
    DATE(v.received_at) AS metric_date,
    HOUR(v.received_at) AS metric_hour,
    v.intt_cd AS intt_cd,
    v.department_name AS department_name,
    v.doctor_id AS doctor_id,
    v.doctor_name AS doctor_name,
    COUNT(*) AS received,
    COALESCE(SUM(v.cancelled = 0 AND v.treatment_status = 'COMPLETED'), 0) AS completed,
    COALESCE(SUM(v.cancelled), 0) AS cancelled,
    COALESCE(SUM(IF(v.cancelled = 0 AND v.wait_time >= 0, v.wait_time, 0)), 0) AS wait_seconds,
    COALESCE(SUM(v.cancelled = 0 AND v.wait_time >= 0), 0) AS waited,
    COALESCE(SUM(IF(v.cancelled = 0 AND v.treatment_time >= 0, v.treatment_time, 0)), 0) AS treatment_seconds,
    COALESCE(SUM(v.cancelled = 0 AND v.treatment_time >= 0), 0) AS treated
FROM (
    SELECT
        c.check_in_date AS received_at,
        COALESCE(c.intt_cd, '') AS intt_cd,
        COALESCE(cd.department_name, td.department_name, t.treatment_dept, '미지정') AS department_name,
        COALESCE(tu.id, IF(cu.role = 'DOCTOR', cu.id, NULL), 0) AS doctor_id,
        COALESCE(tu.name, IF(cu.role = 'DOCTOR', cu.name, NULL), '담당의 없음') AS doctor_name,
        IF(c.check_in_status = 'CANCELLED' OR COALESCE(t.treatment_status, '') = 'CANCELLED', 1, 0) AS cancelled,
        COALESCE(t.treatment_status, '') AS treatment_status,
        TIMESTAMPDIFF(SECOND, c.check_in_date, t.treatment_start_time) AS wait_time,
        TIMESTAMPDIFF(SECOND, t.treatment_start_time, t.treatment_end_time) AS treatment_time
    FROM check_in c
    LEFT JOIN treatments t ON t.check_in_id = c.check_in_id AND t.intt_cd = c.intt_cd
    LEFT JOIN department cd ON cd.id = c.department_id
    LEFT JOIN department td ON td.id = t.department_id
    LEFT JOIN user cu ON cu.id = c.user_id
    LEFT JOIN user tu ON tu.id = t.treatment_doc
    WHERE c.check_in_date >= :start
      AND c.check_in_date < :end
) v
GROUP BY metric_date, metric_hour, intt_cd, department_name, doctor_id, doctor_name
"""

CATEGORY_QUERY = """
SELECT
    DATE({time}) AS metric_date,
    HOUR({time}) AS metric_hour,
    COALESCE(s.intt_cd, '') AS intt_cd,
    '{category}' AS category,
    {type} AS type,
    {state} AS state,
    COUNT(*) AS amount
FROM {source}
WHERE {time} >= :start
  AND {time} < :end
GROUP BY DATE({time}), HOUR({time}), COALESCE(s.intt_cd, ''), {type}, {state}
"""

CATEGORY_QUERIES = (
    CATEGORY_QUERY.format(
        category="TREATMENT_TYPE",
        time="s.treatment_date",
        type="s.treatment_type",
        state="s.treatment_status",
        source="treatments s",
    ),
    CATEGORY_QUERY.format(
        category="RESERVATION",
        time="s.reservation_datetime",
        type="s.reservation_status",
        state="IF(s.reservation_change_datetime IS NULL, '', 'CHANGED')",
        source="reservation s",
    ),
    CATEGORY_QUERY.format(
        category="EXAMINATION",
        time="s.created_date",
        type="x.examination_type",
        state="IF(s.cancelled_at IS NULL, '', 'CANCELLED')",
        source="examination_result s JOIN examination x ON x.examination_id = s.examination_id",
    ),
    CATEGORY_QUERY.format(
        category="PRESCRIPTION",
        time="s.prescription_date",
        type="s.prescription_status",
        state="''",
        source="prescription s",
    ),
)

DOCTOR_WORK_QUERY = """
SELECT
    w.metric_date AS metric_date,
    w.intt_cd AS intt_cd,
    w.user_id AS doctor_id,
    w.name AS doctor_name,
    TIMESTAMPDIFF(SECOND, '1970-01-01 09:00:00', w.first_started) AS first_started,
    TIMESTAMPDIFF(SECOND, '1970-01-01 09:00:00', w.last_started) AS last_started,
    TIMESTAMPDIFF(SECOND, '1970-01-01 09:00:00', (
        SELECT MIN(o.attendance_time)
        FROM attendance o
        WHERE o.user_id = w.user_id
          AND o.intt_cd = w.intt_cd
          AND o.attendance_type = 'CHECK_OUT'
          AND o.attendance_time >= w.last_started
          AND o.attendance_time < DATE_ADD(w.last_started, INTERVAL 24 HOUR)
    )) AS finished
FROM (
    SELECT
        DATE(a.attendance_time) AS metric_date,
        a.intt_cd AS intt_cd,
        a.user_id AS user_id,
        u.name AS name,
        MIN(a.attendance_time) AS first_started,
        MAX(a.attendance_time) AS last_started
    FROM attendance a
    JOIN user u ON u.id = a.user_id AND u.role = 'DOCTOR'
    WHERE a.attendance_type = 'CHECK_IN'
      AND a.intt_cd IS NOT NULL
      AND a.attendance_time >= :start
      AND a.attendance_time < :end
    GROUP BY DATE(a.attendance_time), a.intt_cd, a.user_id, u.name
) w
"""

TASK_QUERY = """
SELECT
    DATE(v.counted_at) AS metric_date,
    v.intt_cd AS intt_cd,
    v.event AS event,
    v.task_type AS task_type,
    v.status AS status,
    COALESCE(v.assignee_user_id, 0) AS assignee_id,
    COALESCE(n.name, '') AS assignee_name,
    COUNT(*) AS amount
FROM (
    SELECT w.created_at AS counted_at, w.intt_cd, 'CREATED' AS event, w.task_type, w.status, w.assignee_user_id
    FROM work_task w
    WHERE w.created_at >= :start AND w.created_at < :end
    UNION ALL
    SELECT w.completed_at, w.intt_cd, 'COMPLETED', w.task_type, w.status, w.assignee_user_id
    FROM work_task w
    WHERE w.completed_at >= :start AND w.completed_at < :end
) v
LEFT JOIN (
    SELECT DISTINCT i.institution_code, u.id, u.name
    FROM user u
    JOIN user_institution ui ON ui.user_id = u.id
    JOIN institution i ON i.institution_id = ui.institution_id
    WHERE u.account_status = 'ACTIVE'
) n ON n.institution_code COLLATE utf8mb4_bin = v.intt_cd AND n.id = v.assignee_user_id
GROUP BY metric_date, v.intt_cd, v.event, v.task_type, v.status, assignee_id, assignee_name
"""

RECORDED = "t.actor_id IS NOT NULL"

RECEIPT_QUERY = f"""
SELECT
    DATE(t.created_at) AS metric_date,
    HOUR(t.created_at) AS metric_hour,
    COALESCE(t.intt_cd, p.intt_cd, '') AS intt_cd,
    t.transaction_type AS event,
    COALESCE(t.payment_method, '') AS payment_method,
    COUNT(*) AS transaction_count,
    CAST(SUM(t.amount) AS UNSIGNED) AS amount
FROM payment_transaction t
LEFT JOIN payment p ON p.payment_id = t.payment_id
WHERE t.created_at >= :start
  AND t.created_at < :end
  AND {RECORDED}
GROUP BY DATE(t.created_at), HOUR(t.created_at), COALESCE(t.intt_cd, p.intt_cd, ''), t.transaction_type,
    COALESCE(t.payment_method, '')
"""

ZERO_PAID = (
    "p.payment_status = 'PAID' AND p.payment_self_pay = 0 AND COALESCE(p.payment_current_money, 0) = 0 "
    "AND COALESCE(p.refund_amount, 0) = 0"
)
WITHOUT_RECORD = "NOT EXISTS (SELECT 1 FROM payment_transaction t WHERE t.payment_id = p.payment_id)"
WITH_GUESS = f"EXISTS (SELECT 1 FROM payment_transaction t WHERE t.payment_id = p.payment_id AND NOT ({RECORDED}))"

ZERO_PAID_QUERY = f"""
SELECT
    DATE(p.approval_date) AS metric_date,
    HOUR(p.approval_date) AS metric_hour,
    COALESCE(p.intt_cd, '') AS intt_cd,
    'ZERO_PAID' AS event,
    '' AS payment_method,
    COUNT(*) AS transaction_count,
    0 AS amount
FROM payment p
WHERE p.payment_date >= DATE_SUB(:start, INTERVAL 1 DAY)
  AND p.approval_date >= :start
  AND p.approval_date < :end
  AND {ZERO_PAID}
  AND {WITHOUT_RECORD}
GROUP BY DATE(p.approval_date), HOUR(p.approval_date), COALESCE(p.intt_cd, '')
"""

UNDATED_RECEIPT_QUERY = f"""
SELECT
    DATE '1970-01-01' AS metric_date,
    0 AS metric_hour,
    v.intt_cd AS intt_cd,
    v.event AS event,
    '' AS payment_method,
    COUNT(*) AS transaction_count,
    0 AS amount
FROM (
    SELECT
        COALESCE(p.intt_cd, '') AS intt_cd,
        CASE
            WHEN NOT COALESCE({ZERO_PAID}, FALSE) THEN 'RECORD_MISSING'
            WHEN p.approval_date IS NULL THEN 'ZERO_PAID_UNDATED'
        END AS event
    FROM payment p
    WHERE DATE '1970-01-01' >= :start
      AND DATE '1970-01-01' < :end
      AND (p.payment_status IN ('PAID', 'PARTIAL', 'REFUNDED') OR p.payment_current_money > 0 OR p.refund_amount > 0)
      AND ({WITHOUT_RECORD} OR {WITH_GUESS})
) v
WHERE v.event IS NOT NULL
GROUP BY v.intt_cd, v.event
"""

LABEL_QUERIES = (
    "SELECT 'DEPARTMENT' AS kind, d.id AS code, d.department_name AS label FROM department d",
    "SELECT 'EXAMINATION' AS kind, x.examination_id AS code, x.examination_type AS label FROM examination x",
    "SELECT 'USER' AS kind, u.id AS code, CONCAT(IF(u.role = 'DOCTOR', 'DOCTOR ', ''), u.name) AS label FROM user u",
    "SELECT DISTINCT 'MEMBER' AS kind, u.id AS code, i.institution_code AS label FROM user u "
    "JOIN user_institution ui ON ui.user_id = u.id JOIN institution i ON i.institution_id = ui.institution_id "
    "WHERE u.account_status = 'ACTIVE'",
)


@dataclass(frozen=True)
class DayCount:
    source: str
    stored: str


@dataclass(frozen=True)
class StatisticsTable:
    name: str
    columns: tuple[str, ...]
    numbers: frozenset[str]
    queries: tuple[str, ...]
    days: tuple[tuple[str, str], ...]
    touched: tuple[str, ...]
    counted: tuple[DayCount, ...] = ()
    stored: Mapping[str, str] = field(default_factory=dict)
    undated: bool = False


VISIT = StatisticsTable(
    name="analytics_visit_hourly",
    columns=(
        "metric_date",
        "metric_hour",
        "intt_cd",
        "department_name",
        "doctor_id",
        "doctor_name",
        "received",
        "completed",
        "cancelled",
        "wait_seconds",
        "waited",
        "treatment_seconds",
        "treated",
    ),
    numbers=frozenset(
        {
            "metric_hour",
            "doctor_id",
            "received",
            "completed",
            "cancelled",
            "wait_seconds",
            "waited",
            "treatment_seconds",
            "treated",
        }
    ),
    queries=(VISIT_QUERY,),
    days=(("check_in", "check_in_date"),),
    touched=(
        "SELECT DISTINCT DATE(c.check_in_date) FROM check_in c "
        "WHERE c.last_modified_date >= :since AND c.check_in_date < :recent",
        "SELECT DISTINCT DATE(c.check_in_date) FROM treatments t JOIN check_in c ON c.check_in_id = t.check_in_id "
        "WHERE t.last_modified_date >= :since AND c.check_in_date < :recent",
    ),
)

CATEGORY = StatisticsTable(
    name="analytics_category_hourly",
    columns=("metric_date", "metric_hour", "intt_cd", "category", "type", "state", "amount"),
    numbers=frozenset({"metric_hour", "amount"}),
    queries=CATEGORY_QUERIES,
    days=(
        ("treatments", "treatment_date"),
        ("reservation", "reservation_datetime"),
        ("examination_result", "created_date"),
        ("prescription", "prescription_date"),
    ),
    touched=(
        "SELECT DISTINCT DATE(s.treatment_date) FROM treatments s "
        "WHERE s.last_modified_date >= :since AND s.treatment_date < :recent",
        "SELECT DISTINCT DATE(s.reservation_datetime) FROM reservation s "
        "WHERE s.last_modified_date >= :since AND s.reservation_datetime < :recent",
        "SELECT DISTINCT DATE(s.created_date) FROM examination_result s "
        "WHERE (s.last_modified_date >= :since OR s.cancelled_at >= :since) AND s.created_date < :recent",
        "SELECT DISTINCT DATE(s.prescription_date) FROM prescription s "
        "WHERE s.last_modified_date >= :since AND s.prescription_date < :recent",
    ),
    counted=(
        DayCount(
            source=(
                "SELECT DATE(s.reservation_datetime), COALESCE(s.intt_cd, ''), COUNT(*) FROM reservation s "
                "WHERE s.reservation_datetime >= :first AND s.reservation_datetime < :recent "
                "GROUP BY DATE(s.reservation_datetime), COALESCE(s.intt_cd, '')"
            ),
            stored=(
                "SELECT metric_date, intt_cd, sum(amount) FROM analytics_category_hourly "
                "WHERE category = 'RESERVATION' AND metric_date < %(recent)s GROUP BY metric_date, intt_cd"
            ),
        ),
    ),
)

DOCTOR_WORK = StatisticsTable(
    name="analytics_doctor_work_daily",
    columns=("metric_date", "intt_cd", "doctor_id", "doctor_name", "first_started", "last_started", "finished"),
    numbers=frozenset({"doctor_id", "first_started", "last_started", "finished"}),
    queries=(DOCTOR_WORK_QUERY,),
    days=(("attendance", "attendance_time"),),
    touched=(
        "SELECT DISTINCT DATE(a.attendance_time) FROM attendance a "
        "WHERE a.last_modified_date >= :since AND a.attendance_time < :recent",
        "SELECT DISTINCT DATE(DATE_SUB(a.attendance_time, INTERVAL 1 DAY)) FROM attendance a "
        "WHERE a.last_modified_date >= :since AND a.attendance_type = 'CHECK_OUT' "
        "AND a.attendance_time < DATE_ADD(:recent, INTERVAL 1 DAY)",
    ),
    stored={
        "first_started": "toUnixTimestamp(first_started)",
        "last_started": "toUnixTimestamp(last_started)",
        "finished": "toUnixTimestamp(finished)",
    },
)

TASK = StatisticsTable(
    name="analytics_task_daily",
    columns=("metric_date", "intt_cd", "event", "task_type", "status", "assignee_id", "assignee_name", "amount"),
    numbers=frozenset({"assignee_id", "amount"}),
    queries=(TASK_QUERY,),
    days=(("work_task", "created_at"), ("work_task", "completed_at")),
    touched=(
        "SELECT DISTINCT DATE(w.created_at) FROM work_task w "
        "WHERE w.updated_at >= :since AND w.created_at < :recent",
        "SELECT DISTINCT DATE(w.completed_at) FROM work_task w "
        "WHERE w.updated_at >= :since AND w.completed_at < :recent",
    ),
)

RECEIPT = StatisticsTable(
    name="analytics_payment_transaction_hourly",
    columns=("metric_date", "metric_hour", "intt_cd", "event", "payment_method", "transaction_count", "amount"),
    numbers=frozenset({"metric_hour", "transaction_count", "amount"}),
    queries=(RECEIPT_QUERY, ZERO_PAID_QUERY, UNDATED_RECEIPT_QUERY),
    days=(("payment_transaction", "created_at"), ("payment", "approval_date")),
    touched=(
        "SELECT DISTINCT DATE(p.approval_date) FROM payment p "
        "WHERE p.last_modified_date >= :since AND p.approval_date < :recent",
    ),
    counted=(
        DayCount(
            source=(
                "SELECT DATE(t.created_at), 'ALL', COUNT(*) FROM payment_transaction t "
                f"WHERE t.created_at >= :first AND t.created_at < :recent AND {RECORDED} GROUP BY DATE(t.created_at)"
            ),
            stored=(
                "SELECT metric_date, 'ALL', sum(transaction_count) FROM analytics_payment_transaction_hourly "
                "WHERE event IN ('COLLECT', 'REFUND') AND metric_date < %(recent)s GROUP BY metric_date"
            ),
        ),
    ),
    undated=True,
)
