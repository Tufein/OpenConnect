"""v1.50.0 (H8): the APK comparison behind the reproducible-build check.

The APKs here are small zips made in the test: what matters is which entries count, not Android.
"""

import importlib.util
import sys
import zipfile
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parents[2]


def _tool():
    spec = importlib.util.spec_from_file_location("apk_diff_tool", ROOT / "tools" / "apk_diff.py")
    module = importlib.util.module_from_spec(spec)
    sys.modules["apk_diff_tool"] = module
    spec.loader.exec_module(module)
    return module


def _apk(path: Path, entries: dict[str, bytes]) -> str:
    with zipfile.ZipFile(path, "w") as z:
        for name, data in entries.items():
            z.writestr(name, data)
    return str(path)


BASE = {"classes.dex": b"dex", "AndroidManifest.xml": b"manifest", "res/a.xml": b"a"}


def test_the_same_entries_with_other_signatures_are_the_same_build(tmp_path):
    tool = _tool()
    a = _apk(tmp_path / "a.apk", {**BASE, "META-INF/CERT.RSA": b"key 1", "META-INF/CERT.SF": b"1"})
    other = {"META-INF/DEBUG.RSA": b"key 2", "META-INF/MANIFEST.MF": b"x"}
    b = _apk(tmp_path / "b.apk", {**BASE, **other})
    assert tool.compare(tool.contents(a), tool.contents(b)) == []
    assert tool.main([a, b]) == 0


def test_a_changed_missing_or_extra_entry_is_named(tmp_path):
    tool = _tool()
    a = _apk(tmp_path / "a.apk", BASE)
    b = _apk(tmp_path / "b.apk", {**BASE, "classes.dex": b"other", "res/b.xml": b"b"})
    c = _apk(tmp_path / "c.apk", {k: v for k, v in BASE.items() if k != "res/a.xml"})
    assert tool.compare(tool.contents(a), tool.contents(b)) == [
        "differs: classes.dex",
        "only in the second: res/b.xml",
    ]
    assert tool.compare(tool.contents(a), tool.contents(c)) == ["only in the first: res/a.xml"]


def test_other_meta_inf_files_still_count(tmp_path):
    tool = _tool()
    # a library version file is part of the build, not of the signature
    a = _apk(tmp_path / "a.apk", {**BASE, "META-INF/kotlin.version": b"2.4"})
    b = _apk(tmp_path / "b.apk", {**BASE, "META-INF/kotlin.version": b"2.5"})
    assert tool.compare(tool.contents(a), tool.contents(b)) == ["differs: META-INF/kotlin.version"]


def test_the_report_goes_to_the_summary_and_the_exit_code_says_it(tmp_path, capsys):
    tool = _tool()
    a = _apk(tmp_path / "a.apk", BASE)
    b = _apk(tmp_path / "b.apk", {**BASE, "classes.dex": b"other"})
    summary = tmp_path / "summary.md"
    assert tool.main([a, b, "--summary", str(summary)]) == 1
    text = summary.read_text(encoding="utf-8")
    assert "**Not the same:** 1 of 3 entries differ" in text and "- differs: classes.dex" in text
    assert "Not the same" in capsys.readouterr().out
    assert "The same: all 3 entries match" in tool.report("a", "a", [], 3)


def test_the_nightly_workflow_builds_twice_in_two_places_and_compares():
    nightly = yaml.safe_load((ROOT / ".github" / "workflows" / "nightly.yml").read_text())
    steps = nightly["jobs"]["reproducible"]["steps"]
    runs = "\n".join(s.get("run", "") for s in steps)
    assert runs.count("assembleGithubRelease") == 2, "two builds"
    assert "second" in runs, "the second build is in another directory"
    assert "tools/apk_diff.py" in runs
