"""v1.38.0 (J5): the server as a Docker image for a Raspberry Pi (arm64) next to amd64.

Every pull request builds and starts the image on an arm64 runner as well as on the usual one.
After a release is published, the release job starts `docker-images.yml`, which builds the image
natively on both architectures, starts it, and attaches it to the release as a `docker save`
archive with its checksum. No package registry: the release page stays the one place to download
from, and nothing new needs a token or a setting.
"""

import re
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parents[2]
WORKFLOWS = ROOT / ".github" / "workflows"
IMAGES = yaml.safe_load((WORKFLOWS / "docker-images.yml").read_text())
RELEASE = yaml.safe_load((WORKFLOWS / "release.yml").read_text())
CI = yaml.safe_load((WORKFLOWS / "ci.yml").read_text())


def _on(workflow: dict) -> dict:
    # PyYAML reads the key `on` as the boolean True.
    return workflow.get("on") or workflow.get(True)


def _script(job: dict) -> str:
    return "\n".join(str(step.get("run", "")) for step in job["steps"])


def test_the_image_workflow_runs_by_hand_or_from_the_release_with_a_tag():
    trigger = _on(IMAGES)
    assert set(trigger) == {"workflow_dispatch"}
    assert trigger["workflow_dispatch"]["inputs"]["tag"]["required"] is True
    assert IMAGES["permissions"] == {"contents": "write"}


def test_both_architectures_build_on_their_own_hardware():
    job = IMAGES["jobs"]["image"]
    matrix = job["strategy"]["matrix"]["include"]
    pairs = {(m["arch"], m["runner"]) for m in matrix}
    assert pairs == {("amd64", "ubuntu-latest"), ("arm64", "ubuntu-24.04-arm")}
    assert job["runs-on"] == "${{ matrix.runner }}"
    # One architecture failing must not cancel the other.
    assert job["strategy"]["fail-fast"] is False


def test_the_tag_is_checked_before_it_is_used_and_the_tagged_source_is_built():
    job = IMAGES["jobs"]["image"]
    # The input reaches the scripts as an environment variable only, never pasted into a script.
    assert IMAGES["env"]["TAG"] == "${{ inputs.tag }}"
    assert "${{ inputs" not in _script(job)
    checkouts = [s for s in job["steps"] if str(s.get("uses", "")).startswith("actions/checkout@")]
    checkout = checkouts[0]
    assert checkout["with"]["ref"] == "${{ steps.check.outputs.target }}"
    script = _script(job)
    first = job["steps"][0]["run"]
    # The tag must look like v1.2.3 before anything else happens.
    assert re.search(r'\[\[ ! "\$TAG" =~ \^v\[0-9\]', first)
    assert 'gh release view "$TAG"' in script, "only attach to a release that exists"
    assert "--json targetCommitish --jq .targetCommitish" in script
    assert 'echo "target=$target" >> "$GITHUB_OUTPUT"' in script


def test_the_image_is_started_on_its_architecture_and_attached_with_a_checksum():
    script = _script(IMAGES["jobs"]["image"])
    assert "docker build" in script
    # An amd64 image built on the arm64 runner would be a mistake.
    assert "{{.Architecture}}" in script and '"$ARCH"' in script
    assert "/healthz" in script
    assert "openconnect-server-${TAG}-${ARCH}.tar.gz" in script
    # The archive also carries :latest, which docker compose uses.
    assert "docker save" in script and "openconnect:latest" in script
    assert "sha256sum" in script
    # A re-run replaces the archive instead of failing.
    assert "gh release upload" in script and "--clobber" in script


def test_the_release_starts_the_image_workflow_after_publishing_without_risking_the_release():
    steps = RELEASE["jobs"]["release"]["steps"]
    names = [s.get("name", "") for s in steps]
    publish = names.index("Publish the GitHub release")
    images = next(i for i, s in enumerate(steps) if "docker-images.yml" in str(s.get("run", "")))
    assert images > publish
    # The APK is out already; a failed start only costs the images.
    assert steps[images].get("continue-on-error") is True
    assert "gh workflow run docker-images.yml" in steps[images]["run"]
    assert RELEASE["permissions"] == {"contents": "write", "actions": "write"}


def test_pull_requests_build_and_start_the_image_on_arm64_too():
    jobs = CI["jobs"]
    assert jobs["docker"]["runs-on"] == "ubuntu-latest", "the existing check keeps its name"
    arm = jobs["docker-arm64"]
    assert arm["runs-on"] == "ubuntu-24.04-arm"
    script = _script(arm)
    assert "docker build" in script and "/healthz" in script and "arm64" in script


def test_the_dockerfile_uses_a_base_image_made_for_both_architectures():
    dockerfile = (ROOT / "Dockerfile").read_text()
    base = re.search(r"^FROM (\S+)", dockerfile, re.M).group(1)
    # An official tag has amd64 and arm64; a pinned digest may be one architecture only.
    assert base.startswith("python:3.") and "@sha256" not in base
    assert "--platform" not in dockerfile
