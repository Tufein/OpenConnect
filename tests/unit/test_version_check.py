"""The version check accepts the Python spelling and the tag spelling of a candidate."""

import importlib.util
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[2]


def _tool():
    spec = importlib.util.spec_from_file_location(
        "version_check_tool", ROOT / "tools" / "version_check.py"
    )
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def test_a_python_candidate_and_a_display_candidate_are_the_same():
    tool = _tool()
    assert tool.canonical("2.0.0rc1") == tool.canonical("2.0.0-rc.1") == "2.0.0-rc.1"


def test_alpha_beta_and_final_versions_are_normalised():
    tool = _tool()
    assert tool.canonical("2.0.0a2") == "2.0.0-alpha.2"
    assert tool.canonical("2.0.0b1") == "2.0.0-beta.1"
    assert tool.canonical("1.71.0") == "1.71.0"


def test_display_is_the_tag_spelling():
    assert _tool().display("2.0.0rc1") == "2.0.0-rc.1"


def test_an_unknown_spelling_is_rejected():
    with pytest.raises(ValueError, match="unsupported version"):
        _tool().canonical("two")
