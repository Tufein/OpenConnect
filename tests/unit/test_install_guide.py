"""The install guide's Obtainium instructions must match what the release workflow really publishes.

v1.27.0 (I6): a link that opens Obtainium with the repository already filled in, and the filter
that keeps the Python files out. If the APK is ever named differently, or the repository moves,
this fails instead of the guide quietly sending a stranger to the wrong file.
"""

import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
GUIDE = (ROOT / "docs" / "INSTALL.md").read_text(encoding="utf-8")
WORKFLOW = (ROOT / ".github" / "workflows" / "release.yml").read_text(encoding="utf-8")

REPO = "https://github.com/Tufein/OpenConnect"
VERSION = re.search(r'^version = "([^"]+)"', (ROOT / "pyproject.toml").read_text(), re.M).group(1)

# The files a release really has: the APK and its checksum, the two Python packages, the bill of
# materials (v1.32.0) and the server images for amd64 and arm64 with their checksums (v1.38.0).
ASSETS = [
    f"openconnect-v{VERSION}.apk",
    f"openconnect-v{VERSION}.apk.sha256",
    f"openconnect-{VERSION}-py3-none-any.whl",
    f"openconnect-{VERSION}.tar.gz",
    f"openconnect-v{VERSION}.cdx.json",
    f"openconnect-server-v{VERSION}-amd64.tar.gz",
    f"openconnect-server-v{VERSION}-amd64.tar.gz.sha256",
    f"openconnect-server-v{VERSION}-arm64.tar.gz",
    f"openconnect-server-v{VERSION}-arm64.tar.gz.sha256",
]


def _filter() -> re.Pattern:
    found = re.search(r"Filter APKs by regular expression\*\s+to `([^`]+)`", GUIDE)
    assert found, "the guide should tell Obtainium users which regular expression to set"
    return re.compile(found.group(1))


def test_the_guide_has_a_link_that_opens_obtainium_with_the_repository():
    assert f"obtainium://add/{REPO}" in GUIDE


def test_the_link_points_at_the_repository_the_rest_of_the_guide_uses():
    # The plain address stays next to the link, for anyone who cannot tap it.
    assert GUIDE.count(REPO) >= 2
    for url in re.findall(r"obtainium://add/(\S+?)[)`\s]", GUIDE):
        assert url == REPO


def test_the_filter_keeps_the_apk_and_drops_everything_else():
    pattern = _filter()
    kept = [name for name in ASSETS if pattern.search(name)]
    assert kept == [f"openconnect-v{VERSION}.apk"]


def test_the_release_workflow_still_names_the_apk_the_way_the_guide_expects():
    assert "apk/openconnect-${TAG}.apk" in WORKFLOW, "the guide's filter was written for this name"
    assert _filter().search("openconnect-v1.0.0.apk")


def test_the_guide_says_pre_releases_stay_off_and_that_it_is_untried():
    assert "pre-releases off" in GUIDE
    assert "not tried by this project" in GUIDE
