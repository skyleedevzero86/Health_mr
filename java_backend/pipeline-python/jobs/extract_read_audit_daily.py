from __future__ import annotations

import argparse
import json
import sys
from datetime import date, timedelta
from pathlib import Path

PROJECT_ROOT = Path(__file__).resolve().parents[1]
if str(PROJECT_ROOT) not in sys.path:
    sys.path.append(str(PROJECT_ROOT))

from common.config import load_settings
from common.db_mysql import create_mysql_engine, fetch_rows
from common.job_report import EXTRACT, reports_failure, write_report
from common.logger import get_logger


EXTRACT_SQL = """
SELECT
    DATE(created_at) AS metric_date,
    user_id,
    entity_type,
    CAST(COUNT(*) AS UNSIGNED) AS read_count,
    CAST(COUNT(DISTINCT entity_id) AS UNSIGNED) AS unique_target_count
FROM audit_log
WHERE action_type = 'READ'
  AND DATE(created_at) = :target_date
GROUP BY DATE(created_at), user_id, entity_type
ORDER BY user_id, entity_type
"""


def default_target_date() -> str:
    return (date.today() - timedelta(days=1)).isoformat()


def build_export_rows(aggregate_rows: list[dict]) -> list[dict]:
    return [
        {
            "metric_date": str(row["metric_date"])[:10],
            "user_id": int(row["user_id"]),
            "entity_type": row["entity_type"],
            "read_count": int(row["read_count"] or 0),
            "unique_target_count": int(row["unique_target_count"] or 0),
        }
        for row in aggregate_rows
    ]


def save_payload(output_file: Path, rows: list[dict]) -> None:
    output_file.parent.mkdir(parents=True, exist_ok=True)
    output_file.write_text(json.dumps(rows, ensure_ascii=False, indent=2, default=str), encoding="utf-8")


@reports_failure(EXTRACT)
def main() -> None:
    parser = argparse.ArgumentParser(description="MySQL에서 일별 조회 기록 집계를 추출합니다.")
    parser.add_argument("--target-date", default=default_target_date(), help="대상 날짜(YYYY-MM-DD)")
    args = parser.parse_args()

    settings = load_settings()
    logger = get_logger("extract_read_audit_daily", settings)
    engine = create_mysql_engine(settings)

    logger.info("조회 기록 집계 추출 시작: %s", args.target_date)
    aggregate_rows = fetch_rows(engine, EXTRACT_SQL, {"target_date": args.target_date})
    rows = build_export_rows(aggregate_rows)

    output_file = settings.data_dir / "exports" / f"read_audit_daily_{args.target_date}.json"
    save_payload(output_file, rows)

    write_report(source_count=len(rows))
    logger.info("추출 완료: 건수=%s, 출력파일=%s", len(rows), output_file)


if __name__ == "__main__":
    main()
