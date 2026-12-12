"""N2: GOLDEN-DATASETS.md and GoldenDatasetsTest.kt cannot drift apart or from the N1 inventory.

The frozen 44-id inventory (analysis id -> file, entry point) is loaded from
test_analysis_contract.py. This test asserts that the golden core set and the deferred set in
docs/GOLDEN-DATASETS.md are disjoint, together equal exactly those 44 ids, and each id appears
exactly once in that document with a case name (core) or a reason (deferred) on its row. It also
asserts that the Kotlin `golden-id:` markers and the frozen GOLDEN_IDS list in
GoldenDatasetsTest.kt equal the document's core set in the same order. It pins no output number:
the Kotlin golden test does that.
"""

import importlib.util
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DOC = ROOT / "docs" / "GOLDEN-DATASETS.md"
KOTLIN_TEST = ROOT / "android/core/src/test/kotlin/nl/tufein/openconnect/core/GoldenDatasetsTest.kt"
CONTRACT_TEST = ROOT / "tests" / "unit" / "test_analysis_contract.py"

ROW_ID = re.compile(r"^\| `([^`]+)` \|", re.M)
MARKER = re.compile(r"// golden-id: ([a-z0-9-]+)")


def _expected_ids() -> list[str]:
    spec = importlib.util.spec_from_file_location("test_analysis_contract", CONTRACT_TEST)
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return list(module.EXPECTED)


def _section(text: str, heading: str) -> str:
    start = text.index(heading)
    rest = text[start + len(heading) :]
    next_heading = re.search(r"^## ", rest, re.M)
    return rest[: next_heading.start()] if next_heading else rest


def _table_rows(section: str) -> dict[str, str]:
    rows = {}
    for match in ROW_ID.finditer(section):
        line = section[match.start() : section.index("\n", match.start())]
        rows[match.group(1)] = line
    return rows


def _core_and_deferred() -> tuple[dict[str, str], dict[str, str]]:
    text = DOC.read_text(encoding="utf-8")
    core = _table_rows(_section(text, "## Core set (17)"))
    deferred = _table_rows(_section(text, "## Deferred (27)"))
    return core, deferred


def test_core_and_deferred_partition_the_frozen_n1_inventory():
    expected = _expected_ids()
    assert len(expected) == 44, f"frozen N1 inventory drifted: {len(expected)} ids"
    core, deferred = _core_and_deferred()
    assert len(core) == 17, f"core set must stay at 17 rows: {sorted(core)}"
    assert len(deferred) == 27, f"deferred set must stay at 27 rows: {sorted(deferred)}"
    assert set(core) & set(deferred) == set(), (
        f"ids classified twice: {sorted(set(core) & set(deferred))}"
    )
    assert set(core) | set(deferred) == set(expected), (
        f"golden classification and the frozen N1 inventory differ: "
        f"missing={sorted(set(expected) - set(core) - set(deferred))} "
        f"extra={sorted((set(core) | set(deferred)) - set(expected))}"
    )


def test_every_classified_id_appears_once_with_a_case_or_reason():
    text = DOC.read_text(encoding="utf-8")
    core, deferred = _core_and_deferred()
    for analysis in [*core, *deferred]:
        assert text.count(f"`{analysis}`") == 1, (
            f"{analysis}: must appear exactly once (backticked) in GOLDEN-DATASETS.md"
        )
    for analysis, line in core.items():
        cells = [cell.strip() for cell in line.strip().strip("|").split("|")]
        assert len(cells) == 4 and all(cells[1:]), (
            f"{analysis}: core row needs case names and pinned fields: {line}"
        )
    for analysis, line in deferred.items():
        cells = [cell.strip() for cell in line.strip().strip("|").split("|")]
        assert len(cells) == 3 and all(cells[1:]), (
            f"{analysis}: deferred row needs a category and a reason: {line}"
        )


def test_kotlin_markers_and_frozen_ids_match_the_document_core_set():
    core, _deferred = _core_and_deferred()
    kotlin = KOTLIN_TEST.read_text(encoding="utf-8")

    markers = MARKER.findall(kotlin)
    assert len(markers) == len(set(markers)), f"duplicate golden-id markers: {markers}"
    assert set(markers) == set(core), (
        f"Kotlin golden-id markers and the document core set differ: "
        f"markers-only={sorted(set(markers) - set(core))} "
        f"doc-only={sorted(set(core) - set(markers))}"
    )

    match = re.search(r"private val GOLDEN_IDS = listOf\((.*?)\)", kotlin, re.S)
    assert match, "GOLDEN_IDS list not found in GoldenDatasetsTest.kt"
    frozen = re.findall(r'"([^"]+)"', match.group(1))
    assert frozen == markers, f"GOLDEN_IDS and the golden-id markers differ: {frozen} vs {markers}"
    assert frozen == list(core), "GOLDEN_IDS order and the document core table order differ"
