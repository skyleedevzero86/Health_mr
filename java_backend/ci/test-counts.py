import glob
import os
import sys
import xml.etree.ElementTree as ET

REQUIRED_MYSQL = (
    "MySqlConcurrencyIntegrationTest",
    "CertificateFeeParkingMySqlConcurrencyTest",
    "MigrationV53ToV62DirectMySqlTest",
)


def read_reports(root):
    rows = []
    pattern = os.path.join(root, "*", "build", "test-results", "*", "TEST-*.xml")
    for path in sorted(glob.glob(pattern)):
        suite = ET.parse(path).getroot()
        module = path.replace("\\", "/").split("/")[-5]
        tests = int(suite.get("tests", 0))
        failed = int(suite.get("failures", 0))
        errors = int(suite.get("errors", 0))
        skipped = int(suite.get("skipped", 0))
        rows.append({
            "module": module,
            "name": suite.get("name", "").split(".")[-1],
            "tests": tests,
            "passed": tests - failed - errors - skipped,
            "failed": failed,
            "errors": errors,
            "skipped": skipped,
        })
    return rows


def main():
    root = sys.argv[1] if len(sys.argv) > 1 else "."
    rows = read_reports(root)
    lines = ["| 모듈 | 실행 | 통과 | 실패 | 오류 | 건너뜀 |", "|---|---|---|---|---|---|"]
    modules = sorted({r["module"] for r in rows})
    for module in modules:
        part = [r for r in rows if r["module"] == module]
        lines.append("| %s | %d | %d | %d | %d | %d |" % (
            module, sum(r["tests"] for r in part), sum(r["passed"] for r in part),
            sum(r["failed"] for r in part), sum(r["errors"] for r in part), sum(r["skipped"] for r in part)))
    skipped_required = [r for r in rows if r["name"] in REQUIRED_MYSQL and r["skipped"] > 0]
    missing_required = [n for n in REQUIRED_MYSQL if not any(r["name"] == n for r in rows)]
    failed_required = [r for r in rows if r["name"] in REQUIRED_MYSQL and (r["failed"] + r["errors"]) > 0]
    lines.append("")
    lines.append("건너뜀은 통과로 세지 않는다. 통과는 실행 건수에서 실패 오류 건너뜀을 뺀 값이다.")
    lines.append("")
    lines.append("| 필수 MySQL 시험 | 상태 | 실행 | 통과 | 실패 | 오류 | 건너뜀 |")
    lines.append("|---|---|---|---|---|---|---|")
    for name in REQUIRED_MYSQL:
        part = [r for r in rows if r["name"] == name]
        if not part:
            lines.append("| %s | 미실행 | 0 | 0 | 0 | 0 | 0 |" % name)
            continue
        r = part[0]
        if r["failed"] + r["errors"] > 0:
            state = "실패"
        elif r["skipped"] > 0:
            state = "건너뜀"
        else:
            state = "실행 통과"
        lines.append("| %s | %s | %d | %d | %d | %d | %d |" % (
            name, state, r["tests"], r["passed"], r["failed"], r["errors"], r["skipped"]))
    text = "\n".join(lines)
    print(text)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as out:
            out.write(text + "\n")
    for r in skipped_required:
        print("::warning::필수 MySQL 시험이 건너뜀으로 집계됨 %s %d건" % (r["name"], r["skipped"]))
    for name in missing_required:
        print("::warning::필수 MySQL 시험이 실행되지 않음 %s" % name)
    if os.environ.get("HM_REQUIRE_NO_SKIP") == "true" and (skipped_required or missing_required or failed_required):
        sys.exit(1)


main()
