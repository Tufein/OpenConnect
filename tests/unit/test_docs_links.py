"""v1.49.0 (L2): every relative link in the documentation points at a file that exists.

The architecture page now links to six other pages; a renamed or removed page would leave readers
at a 404 on GitHub. Links inside code blocks are examples, not links, and are left alone.
"""

import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
LINK = re.compile(r"\]\(([^)\s]+)\)")
FENCE = re.compile(r"```.*?```", re.S)


def _pages() -> list[Path]:
    top = [ROOT / name for name in ("README.md", "CONTRIBUTING.md", "SECURITY.md")]
    return [p for p in top if p.exists()] + sorted((ROOT / "docs").glob("*.md"))


def _broken(page: Path) -> list[str]:
    text = FENCE.sub("", page.read_text(encoding="utf-8"))
    broken = []
    for target in LINK.findall(text):
        if re.match(r"[a-z]+:", target) or target.startswith("#"):
            continue  # a web address, a mail address or a place on the same page
        if not (page.parent / target.split("#")[0]).exists():
            broken.append(target)
    return broken


def test_every_relative_link_in_the_docs_points_at_a_file():
    broken = {str(p.relative_to(ROOT)): b for p in _pages() if (b := _broken(p))}
    assert broken == {}


def test_the_architecture_page_describes_the_app_and_links_its_neighbours():
    text = (ROOT / "docs" / "ARCHITECTURE.md").read_text(encoding="utf-8")
    assert "# The Android app" in text and "# The server" in text
    for page in ("BLUETOOTH.md", "SYNC.md", "OPEN-FORMAT.md", "PRIVACY.md", "FLAKES.md"):
        assert f"]({page})" in text, page
    assert "mutationTest" in text, "the test strategy names the mutation tests"


def test_a_broken_link_is_found(tmp_path):
    page = tmp_path / "page.md"
    page.write_text("[ok](page.md) [gone](missing.md) [web](https://x.example) ```[no](x.md)```")
    assert _broken(page) == ["missing.md"]


def test_the_roadmap_keeps_both_archives_and_the_seven_2_0_gates_reachable():
    """A roadmap rewrite may move work, but not lose where it came from or what 2.0 still asks."""
    roadmap = (ROOT / "docs" / "ROADMAP.md").read_text(encoding="utf-8")
    for archive in ("ROADMAP-2.0-ARCHIEF.md", "ROADMAP-HISTORIE.md"):
        assert f"]({archive})" in roadmap, archive
    for gate in ("P1", "P2", "P3", "P4", "P5", "P6", "P7"):
        assert f"**{gate} " in roadmap, gate
    archive = (ROOT / "docs" / "ROADMAP-2.0-ARCHIEF.md").read_text(encoding="utf-8")
    assert "Archief" in archive and "](ROADMAP.md)" in archive
