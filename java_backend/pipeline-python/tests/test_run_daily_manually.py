import re
import sys
import types
from datetime import datetime, timezone
from pathlib import Path

import pytest

from jobs import run_daily_manually
from jobs.run_daily_manually import STEPS, build_commands, run_steps, yesterday

DAG_FILE = Path(__file__).resolve().parents[2] / "app" / "airflow" / "dags" / "emr_daily_etl.py"


def follow_runs(monkeypatch, failing=None):
    called = []

    def run(command, env, check):
        called.append(Path(command[1]).name)
        return types.SimpleNamespace(returncode=1 if called[-1] == failing else 0)

    monkeypatch.setattr(run_daily_manually.subprocess, "run", run)
    return called


def test_한국_시각으로_어제를_고른다():
    # given
    before_nine_in_utc = datetime(2026, 12, 28, 16, 0, tzinfo=timezone.utc)

    # when
    picked = yesterday(before_nine_in_utc)

    # then
    assert picked == "2026-12-28"


def test_중간에_실패하면_다음_단계를_돌리지_않는다(monkeypatch):
    # given
    called = follow_runs(monkeypatch, failing="extract_read_audit_daily.py")

    # when
    code = run_steps(build_commands("원본", "대상", "2026-12-28", False), STEPS[0], {})

    # then
    assert code == 1
    assert called == ["sync_statistics.py"] * 3 + ["extract_read_audit_daily.py"]


def test_고른_단계부터_이어서_끝까지_돌린다(monkeypatch):
    # given
    called = follow_runs(monkeypatch)

    # when
    code = run_steps(build_commands("원본", "대상", "2026-12-28", False), "load_read_audit_daily", {})

    # then
    assert code == 0
    assert called == ["load_clickhouse.py", "validate_data.py"]


def test_데이터베이스를_적지_않으면_시작하지_않는다(monkeypatch):
    # given
    called = follow_runs(monkeypatch)
    monkeypatch.setattr(sys, "argv", ["manual"])

    # when
    with pytest.raises(SystemExit) as stopped:
        run_daily_manually.main()

    # then
    assert stopped.value.code == 2
    assert called == []


@pytest.mark.skipif(not DAG_FILE.exists(), reason="DAG 파일이 없는 환경")
def test_수동_실행의_단계는_Airflow_의_단계와_같다():
    # given
    source = DAG_FILE.read_text(encoding="utf-8")

    # when
    tasks = re.findall(r'run_(?:sync|job)\(\s*"([a-z_]+)"', source)

    # then
    assert sorted(tasks) == sorted(STEPS)
