"""A push to main releases v<version> when it does not exist yet, and only then."""

import importlib.util
import tomllib
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[2]


def _tool():
    spec = importlib.util.spec_from_file_location(
        "check_release_tag_tool", ROOT / "tools" / "check_release_tag.py"
    )
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def _never_exists(tag):
    raise AssertionError(f"exists must not be consulted here, got {tag}")


def test_a_manual_dispatch_releases_its_tag_without_checking_existence():
    tool = _tool()
    assert tool.decide("workflow_dispatch", "branch", "main", "v9.9.9", None, _never_exists) == (
        "v9.9.9",
        True,
    )


def test_a_manual_dispatch_without_a_tag_is_rejected_without_checking_existence():
    tool = _tool()
    with pytest.raises(ValueError, match="tag input"):
        tool.decide("workflow_dispatch", "branch", "main", "", None, _never_exists)


def test_a_tag_push_releases_its_tag_without_checking_existence():
    tool = _tool()
    assert tool.decide("push", "tag", "v1.2.3", "", None, _never_exists) == ("v1.2.3", True)


def test_a_push_to_main_releases_the_version_when_the_tag_does_not_exist_yet():
    tool = _tool()
    asked = []

    def exists(tag):
        asked.append(tag)
        return False

    assert tool.decide("push", "branch", "main", "", "2.4.1", exists) == ("v2.4.1", True)
    assert asked == ["v2.4.1"]


def test_a_push_to_main_skips_when_the_tag_or_release_exists():
    tool = _tool()
    asked = []

    def exists(tag):
        asked.append(tag)
        return True

    assert tool.decide("push", "branch", "main", "", "2.4.1", exists) == ("v2.4.1", False)
    assert asked == ["v2.4.1"]


def test_a_push_to_main_uses_the_display_spelling_of_a_candidate_version():
    tool = _tool()
    assert tool.decide("push", "branch", "main", "", "2.0.0rc1", lambda tag: False) == (
        "v2.0.0-rc.1",
        True,
    )


@pytest.mark.parametrize(
    "event_name, ref_type, ref_name",
    [
        ("pull_request", "branch", "main"),
        ("push", "branch", "feature/wip"),
        ("push", "unknown", "main"),
        ("schedule", "branch", "main"),
    ],
)
def test_other_events_are_rejected_without_checking_existence(event_name, ref_type, ref_name):
    tool = _tool()
    with pytest.raises(ValueError, match="unsupported release event"):
        tool.decide(event_name, ref_type, ref_name, "", "2.4.1", _never_exists)


class _Result:
    def __init__(self, returncode, stderr=""):
        self.returncode = returncode
        self.stderr = stderr


def _fake_run(results):
    calls = []

    def run(argv, **kwargs):
        calls.append(argv)
        return results[len(calls) - 1]

    return run, calls


def test_an_existing_tag_ref_needs_no_second_question():
    tool = _tool()
    run, calls = _fake_run([_Result(0)])
    assert tool.tag_or_release_exists("v2.4.1", "Tufein/OpenConnect", run=run) is True
    assert calls == [["gh", "api", "repos/Tufein/OpenConnect/git/ref/tags/v2.4.1"]]


def test_a_release_without_a_tag_ref_still_counts_as_existing():
    # A draft release candidate can exist before its tag ref does.
    tool = _tool()
    run, calls = _fake_run([_Result(1, "HTTP 404: Not Found"), _Result(0)])
    assert tool.tag_or_release_exists("v2.4.1", "Tufein/OpenConnect", run=run) is True
    assert calls == [
        ["gh", "api", "repos/Tufein/OpenConnect/git/ref/tags/v2.4.1"],
        ["gh", "api", "repos/Tufein/OpenConnect/releases/tags/v2.4.1"],
    ]


def test_two_404s_mean_the_release_does_not_exist_yet():
    tool = _tool()
    run, calls = _fake_run([_Result(1, "HTTP 404: Not Found"), _Result(1, "HTTP 404: Not Found")])
    assert tool.tag_or_release_exists("v2.4.1", "Tufein/OpenConnect", run=run) is False
    assert len(calls) == 2


def test_any_other_gh_failure_fails_closed():
    tool = _tool()
    run, _calls = _fake_run([_Result(1, "HTTP 500: Internal Server Error")])
    with pytest.raises(RuntimeError, match="500"):
        tool.tag_or_release_exists("v2.4.1", "Tufein/OpenConnect", run=run)


def test_main_on_a_push_to_main_writes_the_decision_to_github_output(monkeypatch, tmp_path):
    tool = _tool()
    output = tmp_path / "github_output"
    monkeypatch.setattr(tool, "tag_or_release_exists", lambda tag, repo: False)
    monkeypatch.setenv("EVENT_NAME", "push")
    monkeypatch.setenv("REF_TYPE", "branch")
    monkeypatch.setenv("REF_NAME", "main")
    monkeypatch.setenv("INPUT_TAG", "")
    monkeypatch.setenv("GITHUB_REPOSITORY", "Tufein/OpenConnect")
    monkeypatch.setenv("GITHUB_OUTPUT", str(output))

    assert tool.main() == 0

    text = output.read_text(encoding="utf-8")
    with open(ROOT / "pyproject.toml", "rb") as handle:
        version = tomllib.load(handle)["project"]["version"]
    assert f"tag=v{version}" in text
    assert "should_release=true" in text
