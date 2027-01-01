import glob
import os
import re
import sys
import xml.etree.ElementTree as ET

TASKS = ("test", "test-1", "test-2", "test-3", "test-4", "performanceTest")
COUNTS = ("tests", "passed", "failed", "skipped")
REQUIRED_MYSQL = (
    "MySqlConcurrencyIntegrationTest",
    "CertificateFeeParkingMySqlConcurrencyTest",
    "MigrationV53ToV62DirectMySqlTest",
)
DIRECT_MYSQL = REQUIRED_MYSQL + (
    "FinancePermissionMySqlTest",
    "FinanceSchemaIndexMySqlTest",
    "CheckInReservationMigrationDirectMySqlTest",
    "DocumentInstitutionCheckSqlDirectMySqlTest",
    "ReservationInstitutionMySqlTest",
    "AssignmentReassignMySqlTest",
    "SurveyMySqlTest",
)
ALLOWED_SKIPS = {
    ("DurImportMySqlIntegrationTest", "실제 파일 전체를 가져와도 건수가 맞다 환경변수가 있을 때만 실행"),
    ("EncryptionCompatibilityFixtureTest",
     "호환 기준 자료 생성: 합성 키로 Hibernate 가 실제로 쓰는 변환기의 암호문과 블라인드 인덱스 HMAC 을 파일로 남긴다"),
}
TEST_MARK = re.compile(r"^\s*@(?:Test|ParameterizedTest|RepeatedTest|TestFactory|TestTemplate)\b", re.M)
ABSTRACT = r"^(?:public\s+)?abstract\s+(?:\w+\s+)*class\s+%s\b"


def module_of(path, root):
    return os.path.relpath(path, root).replace("\\", "/").split("/")[0]


def test_classes(root):
    found = {}
    pattern = os.path.join(root, "*", "src", "test", "java", "**", "*.java")
    for path in sorted(glob.glob(pattern, recursive=True)):
        name = os.path.basename(path)[:-len(".java")]
        with open(path, encoding="utf-8") as source:
            text = source.read()
        is_test = name.endswith(("Test", "Tests")) or TEST_MARK.search(text)
        if is_test and not re.search(ABSTRACT % name, text, re.M):
            found.setdefault(module_of(path, root), set()).add(name)
    return found


def read_reports(root):
    rows, broken = {}, []
    for task in TASKS:
        for path in sorted(glob.glob(os.path.join(root, "*", "build", "test-results", task, "TEST-*.xml"))):
            name = os.path.basename(path)[len("TEST-"):-len(".xml")].split(".")[-1].split("$")[0]
            key = (module_of(path, root), name)
            try:
                suite = ET.parse(path).getroot()
            except ET.ParseError:
                broken.append("%s %s" % key)
                continue
            row = rows.setdefault(key, {"tests": 0, "passed": 0, "failed": 0, "skipped": 0, "kinds": set(), "skips": []})
            tests, skipped = int(suite.get("tests", 0)), int(suite.get("skipped", 0))
            failed = int(suite.get("failures", 0)) + int(suite.get("errors", 0))
            for count, value in zip(COUNTS, (tests, tests - failed - skipped, failed, skipped)):
                row[count] += value
            for case in suite.iter("testcase"):
                row["kinds"].update(b.get("type", "").split(".")[-1] for b in case.findall("failure") + case.findall("error"))
                if case.find("skipped") is not None:
                    row["skips"].append(case.get("name"))
    return rows, broken


def state_of(row):
    if not row or not row["tests"]:
        return "미실행"
    if row["failed"]:
        return "실패"
    return "건너뜀" if row["skipped"] else "통과"


def find_problems(expected, rows, broken):
    problems = [] if expected else ["시험 코드가 있는 모듈을 찾지 못함"]
    denied = {}
    for (module, name), row in sorted(rows.items()):
        if row["failed"]:
            problems.append("실패 %d건. %s %s %s" % (row["failed"], module, name, " ".join(sorted(row["kinds"]))))
        count = sum((name, case) not in ALLOWED_SKIPS for case in row["skips"])
        if count:
            denied.setdefault(module, []).append((name, count))
    for name in DIRECT_MYSQL:
        state = state_of(row_of(rows, name))
        if state != "통과":
            kind = "필수" if name in REQUIRED_MYSQL else "직접 접속"
            problems.append("%s MySQL 시험 %s. %s" % (kind, state, name))
    for module, names in sorted(expected.items()):
        gone = sorted(n for n in names if state_of(rows.get((module, n))) == "미실행")
        if len(gone) == len(names):
            problems.append("%s 모듈은 시험 결과가 하나도 없음" % module)
        elif gone:
            problems.append("%s 모듈에서 결과가 없는 시험 %d개. %s" % (module, len(gone), " ".join(gone)))
    problems += ["읽지 못한 결과 파일. %s" % name for name in broken]
    for module, found in sorted(denied.items()):
        problems.append("%s 모듈에서 허용하지 않은 건너뜀 %d건. %s" % (
            module, sum(count for _, count in found), " ".join(name for name, _ in found)))
    return problems


def row_of(rows, name):
    return next((row for (_, found), row in sorted(rows.items()) if found == name), None)


def place():
    if os.environ.get("GITHUB_ACTIONS") == "true":
        return "GitHub Actions %s번 실행" % os.environ.get("GITHUB_RUN_NUMBER", "?")
    return "GitHub Actions 가 아닌 곳"


def main():
    root = sys.argv[1] if len(sys.argv) > 1 else "."
    expected = test_classes(root)
    rows, broken = read_reports(root)
    lines = ["센 곳. %s" % place(), "", "| 모듈 | 전체 | 통과 | 실패 | 건너뜀 |", "|---|---|---|---|---|"]
    for module in sorted(set(expected) | {found for found, _ in rows}) + ["합계"]:
        part = [row for (found, _), row in rows.items() if module in (found, "합계")]
        lines.append("| %s | %s |" % (module, " | ".join(str(sum(row[c] for row in part)) for c in COUNTS)))
    lines += ["", "건너뜀과 미실행은 통과로 세지 않는다.", "", "| 직접 접속 MySQL 시험 | 필수 | 상태 | 전체 | 통과 |", "|---|---|---|---|---|"]
    direct = [row_of(rows, name) or dict.fromkeys(COUNTS, 0) for name in DIRECT_MYSQL]
    for name, row in zip(DIRECT_MYSQL, direct):
        lines.append("| %s | %s | %s | %d | %d |" % (
            name, "예" if name in REQUIRED_MYSQL else "", state_of(row), row["tests"], row["passed"]))
    lines.append("| 합계 %d개 | | | %d | %d |" % (len(direct), sum(r["tests"] for r in direct), sum(r["passed"] for r in direct)))
    problems = find_problems(expected, rows, broken)
    lines += ["", "성공으로 끝낼 수 없는 이유 %d가지" % len(problems) if problems else "모든 시험의 결과가 있고 실패가 없다."]
    lines += ["- " + problem for problem in problems]
    text = "\n".join(lines)
    print(text)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as out:
            out.write(text + "\n")
    classes = ["| 앱 시험 | 상태 | 전체 | 통과 | 건너뜀 |"] + ["| %s | %s | %d | %d | %d |" % (
        name, state_of(row), row["tests"], row["passed"], row["skipped"])
        for (module, name), row in sorted(rows.items()) if module == "emr-app"]
    skips = ["건너뛴 시험"] + ["- %s %s" % (name, case) for (_, name), row in sorted(rows.items()) for case in row["skips"]]
    for block in (lines, classes, skips):
        print("::notice::" + "\n".join(block).replace("%", "%25").replace("\n", "%0A"))
    if problems:
        print("::error::" + "\n".join(problems).replace("%", "%25").replace("\n", "%0A"))
    return 1 if problems else 0


sys.exit(main())
