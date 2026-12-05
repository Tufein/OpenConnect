"""The emulator smoke test fails a release whose cold start is slower than its budget.

The walk ran `am start -W` from the start but threw its output away, so a release could become
seconds slower to start without anyone noticing. Since v2.2.0 it stops the app, starts it a few
times, writes every TotalTime and WaitTime to `startup.txt` in the run's artifact and fails over
one documented budget. One constant holds the number; this test keeps the docs and the script
together, like tests/unit/test_apk_size.py does for the APK budget.
"""

import importlib.util
import re
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "android" / "scripts" / "emulator_smoke.py"
spec = importlib.util.spec_from_file_location("emulator_smoke", SCRIPT)
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)

START_OUTPUT = """Starting: Intent { cmp=nl.tufein.openconnect/.MainActivity }
Status: ok
LaunchState: COLD
Activity: nl.tufein.openconnect/.MainActivity
TotalTime: 4321
WaitTime: 4400
"""


def test_the_budget_is_loose_enough_for_a_shared_runner():
    # The JVM cold-start budget is 30 s (PERFORMANCE.md); this one runs on a software-GPU
    # emulator, so it is a ceiling that catches a start that became seconds slower, not a tight
    # benchmark.
    assert smoke.STARTUP_BUDGET_MS == 20_000
    assert smoke.STARTUP_RUNS >= 2


def test_it_reads_total_and_wait_time_from_am_start_w():
    assert smoke.parse_start(START_OUTPUT) == (4321, 4400)


def test_a_wait_time_that_is_not_reported_is_not_an_error():
    assert smoke.parse_start("Status: ok\nTotalTime: 900\n") == (900, None)


def test_output_without_a_total_time_is_not_read():
    assert smoke.parse_start("Status: ok\n") is None


def test_the_fastest_start_is_judged():
    assert smoke.best_start([(3000, 3100), (2000, 2100), (2500, 2600)]) == (2000, 2100)


def test_the_report_says_which_start_was_judged():
    report = smoke.startup_report([(3000, 3100), (2000, 2100)], smoke.STARTUP_BUDGET_MS)
    text = "\n".join(report)
    assert "start 1: TotalTime 3000 ms" in text
    assert "Judged: TotalTime 2000 ms" in text
    assert "within budget" in text


def test_the_report_marks_a_start_over_the_budget():
    text = "\n".join(smoke.startup_report([(25_000, 25_100)], smoke.STARTUP_BUDGET_MS))
    assert "OVER BUDGET" in text


def test_the_docs_state_the_same_budget_as_the_script():
    docs = (ROOT / "docs" / "PERFORMANCE.md").read_text()
    seconds = smoke.STARTUP_BUDGET_MS // 1000
    assert re.search(rf"\|\s*{seconds} s\s*\|", docs), (
        f"docs/PERFORMANCE.md must state the {seconds} s startup budget"
    )
    assert "startup.txt" in docs, "docs/PERFORMANCE.md must name the artifact the walk writes"


def test_the_walk_writes_and_checks_the_startup_report():
    text = SCRIPT.read_text()
    assert "check_startup(run, out)" in text
    assert 'os.path.join(out, "startup.txt")' in text
    assert "STARTUP_BUDGET_MS" in text


@pytest.mark.parametrize("workflow", ["emulator.yml", "release.yml"])
def test_the_walks_that_measure_the_start_keep_the_artifact_directory(workflow):
    # The smoke script writes startup.txt into the directory it is given; both workflows upload
    # that directory as an artifact on every outcome. release.yml calls the same walk before a
    # release is published.
    text = (ROOT / ".github" / "workflows" / workflow).read_text()
    assert "emulator_smoke.py" in text
    assert "smoke-out" in text
