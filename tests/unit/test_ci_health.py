"""v1.48.0 (A11, A12): the CI health script reads a saved answer of the workflow runs API.

The answer below is cut down from a real one of this repository (2026-11-29): the fields the script
reads, with the shapes GitHub gives (``run_attempt``, ``conclusion`` null while a run is busy).
"""

import importlib.util
import json
import sys
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parents[2]


def _tool():
    spec = importlib.util.spec_from_file_location("ci_health_tool", ROOT / "tools" / "ci_health.py")
    module = importlib.util.module_from_spec(spec)
    sys.modules["ci_health_tool"] = module  # a dataclass looks its module up while it is defined
    spec.loader.exec_module(module)
    return module


def _run(name, number, conclusion, attempt=1, branch="main", status="completed"):
    return {
        "name": name,
        "path": f".github/workflows/{name.lower()}.yml",
        "head_branch": branch,
        "status": status,
        "conclusion": conclusion,
        "run_number": number,
        "run_attempt": attempt,
        "created_at": f"2026-11-29T{number % 24:02d}:00:00Z",
    }


ANSWER = {
    "total_count": 12,
    "workflow_runs": [
        _run("Android", 9, None, status="in_progress"),  # busy: says nothing yet
        _run("Android", 8, "success", attempt=2),  # green only on the second try
        _run("Android", 7, "success"),
        _run("Android", 6, "failure"),
        _run("Android", 5, "success"),
        _run("CI", 8, "success"),
        _run("CI", 7, "cancelled"),  # someone stopped it: skipped
        _run("CI", 6, "success"),
        _run("CI", 5, "success"),
        _run("CI", 4, "failure"),
        _run("CI", 9, "failure", branch="claude/some-work"),  # another branch does not count
        _run("Release", 3, "success"),
    ],
}


def test_three_times_green_looks_at_the_last_three_finished_runs_of_main():
    by_name = {h.name: h for h in _tool().assess(ANSWER)}
    assert list(by_name) == ["Android", "CI", "Release"]
    assert by_name["Android"].last == ["success", "success", "failure"]
    assert not by_name["Android"].three_green
    # cancelled runs and other branches are skipped
    assert by_name["CI"].last == ["success", "success", "success"]
    assert by_name["CI"].three_green
    assert by_name["Release"].last == ["success"]
    assert not by_name["Release"].three_green, "one green run is not three"


def test_a_run_that_went_green_on_a_re_run_counts_as_wobbly():
    by_name = {h.name: h for h in _tool().assess(ANSWER)}
    assert by_name["Android"].wobbly == [8]
    assert by_name["CI"].wobbly == []


def test_the_report_is_a_markdown_table_with_a_conclusion():
    text = _tool().report(_tool().assess(ANSWER))
    assert "| Android | success, success, failure | no | #8 |" in text
    assert "| CI | success, success, success | yes | none |" in text
    assert "| Release | success (only 1) | no | none |" in text
    assert "1 of 3 workflows are three times green; 1 run(s) went green only after a re-run" in text
    assert "No finished runs" in _tool().report([])


def test_the_command_line_reads_a_file_and_strict_fails_unless_all_are_green(tmp_path, capsys):
    tool = _tool()
    path = tmp_path / "runs.json"
    path.write_text(json.dumps(ANSWER), encoding="utf-8")
    assert tool.main(["--file", str(path)]) == 0
    assert "## CI on `main`" in capsys.readouterr().out
    assert tool.main(["--file", str(path), "--strict"]) == 1
    green = {"workflow_runs": [_run("CI", n, "success") for n in (1, 2, 3)]}
    path.write_text(json.dumps(green), encoding="utf-8")
    assert tool.main(["--file", str(path), "--strict"]) == 0
    path.write_text(json.dumps({"workflow_runs": []}), encoding="utf-8")
    assert tool.main(["--file", str(path), "--strict"]) == 1, "no runs is not healthy"


def test_the_nightly_workflow_fuzzes_with_a_new_seed_and_reports_ci_health():
    nightly = yaml.safe_load((ROOT / ".github" / "workflows" / "nightly.yml").read_text())
    triggers = nightly[True]  # YAML reads the key "on" as true
    assert "schedule" in triggers and "workflow_dispatch" in triggers
    assert nightly["permissions"] == {"contents": "read", "actions": "read"}
    fuzz = "\n".join(s.get("run", "") for s in nightly["jobs"]["fuzz"]["steps"])
    assert "-Popenconnect.fuzz.seed=" in fuzz and "FuzzTest" in fuzz
    assert "GITHUB_STEP_SUMMARY" in fuzz, "the seed lands where a person sees it"
    health = "\n".join(s.get("run", "") for s in nightly["jobs"]["health"]["steps"])
    assert "tools/ci_health.py" in health


def test_the_flake_register_exists_and_the_release_smoke_retry_says_it_was_needed():
    register = (ROOT / "docs" / "FLAKES.md").read_text(encoding="utf-8")
    assert "| Test |" in register
    release = (ROOT / ".github" / "workflows" / "release.yml").read_text(encoding="utf-8")
    assert "::warning title=Wobbly test" in release
