"""v1.32.0 (H7): every release carries a bill of materials (CycloneDX 1.5): APK and server.

The tool reads Gradle's dependency tree and the server's installed packages; these tests pin how it
reads both, what it refuses to publish, and that the release and the pull-request check use it.
"""

import importlib.util
import json
import sys
from importlib import metadata
from pathlib import Path

import pytest
import yaml

ROOT = Path(__file__).resolve().parents[2]

TREE = """\
------------------------------------------------------------
Project ':app'
------------------------------------------------------------

githubReleaseRuntimeClasspath - Runtime classpath of '/githubRelease'.
+--- org.jetbrains.kotlin:kotlin-stdlib:2.4.21
|    \\--- org.jetbrains:annotations:13.0 -> 23.0.0
+--- project ':core'
|    +--- org.jetbrains.kotlin:kotlin-stdlib:2.4.21 (*)
|    \\--- org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0
+--- androidx.compose:compose-bom:2026.11.01
|    +--- androidx.compose.ui:ui:1.13.0 (c)
|    \\--- androidx.compose.runtime:runtime:1.13.0 (c)
+--- androidx.compose.ui:ui -> 1.13.0
|    \\--- androidx.annotation:annotation:1.9.1 (n)
\\--- androidx.core:core-ktx:{strictly 1.17.0} -> 1.17.0

(c) - A dependency constraint, not a dependency.
"""


def _tool():
    spec = importlib.util.spec_from_file_location("sbom_tool", ROOT / "tools" / "sbom.py")
    module = importlib.util.module_from_spec(spec)
    sys.modules["sbom_tool"] = module  # a dataclass looks its module up while it is defined
    spec.loader.exec_module(module)
    return module


def test_gradle_libraries_are_read_once_each_with_the_resolved_version():
    purls = [c.purl for c in _tool().gradle_components(TREE)]
    assert purls == sorted(purls)
    assert purls == [
        "pkg:maven/androidx.compose.ui/ui@1.13.0",
        "pkg:maven/androidx.compose/compose-bom@2026.11.01",
        "pkg:maven/androidx.core/core-ktx@1.17.0",
        "pkg:maven/org.jetbrains.kotlin/kotlin-stdlib@2.4.21",
        "pkg:maven/org.jetbrains.kotlinx/kotlinx-serialization-json@1.13.0",
        "pkg:maven/org.jetbrains/annotations@23.0.0",
    ], "constraints (c), unresolved (n) and the project itself are not libraries"


def test_a_library_gradle_could_not_resolve_stops_the_release():
    sbom = _tool()
    with pytest.raises(sbom.SbomError, match="com.example:gone:1.0"):
        sbom.gradle_components("+--- com.example:gone:1.0 FAILED\n")


class _Dist:
    def __init__(self, name, version, requires):
        self.metadata = {"Name": name}
        self.version = version
        self.requires = requires


class _Dists:
    """An installed environment in memory, shaped like importlib.metadata."""

    def __init__(self, *dists):
        self._by_name = {d.metadata["Name"].lower().replace("_", "-"): d for d in dists}

    def distribution(self, name):
        try:
            return self._by_name[name.lower().replace("_", "-")]
        except KeyError:
            raise metadata.PackageNotFoundError(name) from None


def test_server_packages_follow_requested_extras_and_leave_the_dev_extra_out():
    dists = _Dists(
        _Dist(
            "openconnect",
            "1.32.0",
            ["uvicorn[standard]>=0.30", "Pydantic>=2", 'pytest>=8; extra == "dev"'],
        ),
        _Dist(
            "uvicorn",
            "0.54.0",
            ["click>=7", 'uvloop>=0.15; extra == "standard"', 'h2; extra == "http2"'],
        ),
        _Dist("uvloop", "0.23.0", []),
        _Dist("h2", "4.0.0", []),
        _Dist("click", "8.5.0", []),
        _Dist("pydantic", "2.13.5", ["pydantic_core==2.46.5", 'winonly; sys_platform == "win32"']),
        _Dist("pydantic_core", "2.46.5", []),
        _Dist("pytest", "9.0.0", []),
    )
    purls = [c.purl for c in _tool().python_components("openconnect", dists)]
    assert purls == [
        "pkg:pypi/click@8.5.0",
        "pkg:pypi/pydantic-core@2.46.5",
        "pkg:pypi/pydantic@2.13.5",
        "pkg:pypi/uvicorn@0.54.0",
        "pkg:pypi/uvloop@0.23.0",
    ], "uvicorn[standard] brings uvloop; not h2 (not asked for), pytest (dev) or what is missing"


def test_the_document_is_cyclonedx_and_the_same_for_the_same_input():
    sbom = _tool()
    components = sbom.gradle_components(TREE)
    first, second = sbom.build("v1.32.0", components), sbom.build("v1.32.0", components)
    assert first == second, "no clock time and a serial number from the input"
    assert first["bomFormat"] == "CycloneDX" and first["specVersion"] == "1.5"
    assert first["serialNumber"].startswith("urn:uuid:")
    assert first["serialNumber"] != sbom.build("v1.32.1", components)["serialNumber"]
    app = first["metadata"]["component"]
    assert app["version"] == "1.32.0" and app["purl"] == "pkg:github/Tufein/OpenConnect@v1.32.0"
    assert app["licenses"] == [{"license": {"id": "AGPL-3.0-or-later"}}]
    stdlib = next(c for c in first["components"] if c["name"] == "kotlin-stdlib")
    assert stdlib == {
        "type": "library",
        "bom-ref": "pkg:maven/org.jetbrains.kotlin/kotlin-stdlib@2.4.21",
        "name": "kotlin-stdlib",
        "version": "2.4.21",
        "group": "org.jetbrains.kotlin",
        "purl": "pkg:maven/org.jetbrains.kotlin/kotlin-stdlib@2.4.21",
    }


def test_the_check_refuses_what_is_not_fit_to_publish():
    sbom = _tool()
    maven = [sbom.Component("maven", "g", f"lib{i}", "1.0") for i in range(25)]
    pypi = [sbom.Component("pypi", "", "fastapi", "0.165.0")]
    assert sbom.check(sbom.build("v1", maven + pypi)) == []
    assert sbom.check(sbom.build("v1", maven), server=False) == [], "a PR has only the app"
    assert "no package of the server (pkg:pypi)" in sbom.check(sbom.build("v1", maven))
    assert any("only 2 components" in p for p in sbom.check(sbom.build("v1", maven[:1] + pypi)))
    doubled = sbom.build("v1", maven + pypi)
    doubled["components"].append(doubled["components"][0])
    assert "a component listed twice" in sbom.check(doubled)
    assert "not a CycloneDX 1.5 document" in sbom.check({"bomFormat": "SPDX"})


def test_the_command_line_writes_and_checks_a_file(tmp_path, capsys):
    sbom = _tool()
    tree = tmp_path / "deps.txt"
    tree.write_text(TREE + "".join(f"+--- g:lib{i}:1.0\n" for i in range(20)))
    out = tmp_path / "app.cdx.json"
    args = ["--app-only", "--tag", "v1.32.0", "--gradle", str(tree), "--out", str(out)]
    assert sbom.main(args) == 0
    assert len(json.loads(out.read_text())["components"]) == 26
    assert sbom.main(["--app-only", "--check", str(out)]) == 0
    assert sbom.main(["--check", str(out)]) == 1, "a release needs the server's half too"
    assert "no package of the server" in capsys.readouterr().err


def _steps(workflow: str, job: str) -> list[dict]:
    data = yaml.safe_load((ROOT / ".github" / "workflows" / workflow).read_text())
    return data["jobs"][job]["steps"]


def test_the_release_publishes_a_checked_bill_of_materials_next_to_the_apk():
    android = " ".join(str(s.get("run", "")) for s in _steps("release.yml", "android"))
    assert ":app:dependencies --configuration githubReleaseRuntimeClasspath" in android
    assert "../deps/android-dependencies.txt" in android, "not in apk/, which the emulator walks"
    release = _steps("release.yml", "release")
    names = [s.get("name") or s.get("uses") for s in release]
    write = names.index("Write the software bill of materials")
    assert write < names.index("Publish the GitHub release")
    run = release[write]["run"]
    assert '--out "apk/openconnect-${TAG}.cdx.json"' in run, "apk/* is what the release uploads"
    assert '--check "apk/openconnect-${TAG}.cdx.json"' in run
    assert "--app-only" not in run


def test_pull_requests_check_that_the_bill_of_materials_can_be_written():
    # v2.5.0 (B1): the Android workflow is split into parallel jobs; the SBOM check
    # travels with the assemble job that builds the APKs.
    run = " ".join(str(s.get("run", "")) for s in _steps("android.yml", "assemble"))
    assert "tools/sbom.py --app-only" in run and "--check" in run
    triggers = yaml.safe_load((ROOT / ".github" / "workflows" / "android.yml").read_text())[True]
    assert "tools/sbom.py" in triggers["pull_request"]["paths"]
