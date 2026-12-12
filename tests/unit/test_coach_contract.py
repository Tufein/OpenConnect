"""F7: docs/COACH-CONTRACT.md and the coach code cannot drift apart unnoticed.

The contract page pins, per NoteSource, the source and upstream window of every
offline coach note. This test reads the enum straight out of OfflineCoach.kt and
checks it against the page: the values found must be exactly the seven expected
ones, each must be a row of the contract table, every code path the page names
must exist, and the AI-side bounds the page claims (the prompt's "Never invent"
rule and diagnose ban, the 12-week facts cap) must still be in the code.
"""

import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CONTRACT = ROOT / "docs" / "COACH-CONTRACT.md"
CORE = (
    ROOT / "android" / "core" / "src" / "main" / "kotlin" / "nl" / "tufein" / "openconnect" / "core"
)

EXPECTED_SOURCES = ["PLAN", "GOALS", "LOAD", "RAMP", "ADVICE", "STATUS", "WARNING"]


def _enum_values() -> list[str]:
    text = (CORE / "OfflineCoach.kt").read_text(encoding="utf-8")
    match = re.search(r"enum class NoteSource \{([^}]*)\}", text)
    assert match, "enum class NoteSource not found in OfflineCoach.kt"
    return [value.strip() for value in match.group(1).split(",") if value.strip()]


def _code_paths(text: str) -> list[str]:
    """Every .kt path named in the contract: markdown link targets and backticked paths."""
    linked = re.findall(r"\]\(([^)\s]+\.kt)\)", text)
    backticked = re.findall(r"`([^`]+\.kt)`", text)
    return linked + backticked


def _exists(named: str) -> bool:
    # A path in the doc is relative to docs/ (../android/...) or to the repo root, and may use the
    # "core/.../File.kt" shorthand of the other docs; resolve all three against the tree.
    cleaned = named.split("#")[0]
    if "..." in cleaned:
        suffix = cleaned.split("...", 1)[1].lstrip("/")
        return any(ROOT.glob(f"**/{suffix}"))
    return (ROOT / "docs" / cleaned).exists() or (ROOT / cleaned).exists()


def test_the_note_sources_in_code_are_exactly_the_contract_rows():
    assert _enum_values() == EXPECTED_SOURCES


def test_every_note_source_is_a_row_of_the_contract():
    text = CONTRACT.read_text(encoding="utf-8")
    for source in EXPECTED_SOURCES:
        assert re.search(rf"^\|\s*{source}\s*\|", text, re.M), (
            f"no contract row for {source} in COACH-CONTRACT.md"
        )


def test_every_code_path_named_in_the_contract_exists():
    text = CONTRACT.read_text(encoding="utf-8")
    paths = _code_paths(text)
    assert paths, "the contract names no code paths"
    missing = [named for named in paths if not _exists(named)]
    assert missing == [], f"code paths in COACH-CONTRACT.md that do not exist: {missing}"


def test_the_prompt_still_forbids_inventing_figures_and_diagnoses():
    prompts = (CORE / "reports" / "Prompts.kt").read_text(encoding="utf-8")
    assert "Never invent" in prompts
    assert "Do not diagnose" in prompts


def test_the_coach_facts_still_cap_the_plan_weeks_at_twelve():
    facts = (CORE / "reports" / "Facts.kt").read_text(encoding="utf-8")
    assert "COACH_PLAN_WEEKS = 12" in facts
