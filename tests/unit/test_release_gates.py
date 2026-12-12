"""The signed APK is walked on an emulator before a release is published, and that is a gate again.

v1.11.0, v1.12.0 and v1.13.0 were published with the emulator smoke red: it had been marked
`continue-on-error` after the emulator died on the runner several times in a row. A smoke that
cannot stop a release is not a test. The gate is back, with one honest allowance: if the emulator
itself is lost, the walk is tried once more on a fresh emulator. A crash of the app fails twice.
"""

import os
import subprocess
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parents[2]
WORKFLOW = yaml.safe_load((ROOT / ".github" / "workflows" / "release.yml").read_text())
JOBS = WORKFLOW["jobs"]
EMULATOR = yaml.safe_load((ROOT / ".github" / "workflows" / "emulator.yml").read_text())


def _needs(job: dict) -> list:
    needs = job.get("needs", [])
    return [needs] if isinstance(needs, str) else list(needs)


def test_the_release_job_waits_for_the_android_build_and_the_smoke():
    # detect is the source of the tag; android and smoke remain the gates.
    assert set(_needs(JOBS["release"])) == {"detect", "android", "smoke"}


def test_a_push_to_main_and_a_tag_push_trigger_the_release_workflow():
    on = WORKFLOW.get("on") or WORKFLOW.get(True)
    assert on["push"]["branches"] == ["main"]
    assert on["push"]["tags"] == ["v*"]
    assert on["workflow_dispatch"]["inputs"]["tag"]["required"] is True


def test_android_only_runs_when_detect_decided_to_release():
    assert "detect" in _needs(JOBS["android"])
    assert JOBS["android"]["if"] == "needs.detect.outputs.should_release == 'true'"


SIGNED_BUILD = (
    "./gradlew :core:test :app:testGithubDebugUnitTest "
    ":app:assembleGithubRelease --console=plain"
)


def _signed_build_steps():
    return [
        s for s in JOBS["android"]["steps"] if s.get("run", "").strip() == SIGNED_BUILD
    ]


def test_the_signed_release_build_is_tried_twice_at_most():
    # Mirrors the emulator walk below: the v2.5.0 release run failed once in this step while
    # the same code was green on the PR, on a push run and locally (a lost download or cache
    # entry on that runner), sending people to re-run the release by hand. One retry with the
    # same command and environment, and a second failure must still fail the job.
    assert not JOBS["android"].get("continue-on-error"), "the android job itself gates the release"
    steps = _signed_build_steps()
    assert len(steps) == 2, "one build and one retry"
    first, retry = steps
    assert first.get("continue-on-error") is True and first.get("id")
    assert not retry.get("continue-on-error"), "the second failure must fail the job"
    assert retry["if"].replace(" ", "") == f"steps.{first['id']}.outcome=='failure'"
    assert first["run"] == retry["run"], "the retry is the same build"
    assert first.get("working-directory") == retry.get("working-directory") == "android"
    assert first.get("env") == retry.get("env"), "the retry uses the same environment"
    warning = [
        s
        for s in JOBS["android"]["steps"]
        if "::warning title=Wobbly build::" in str(s.get("run", ""))
    ]
    assert len(warning) == 1 and warning[0]["if"] == f"steps.{first['id']}.outcome == 'failure'"


def test_both_emulator_walks_use_the_tag_detect_decided_on():
    for step in _walk_steps():
        script = step["with"]["script"]
        assert "${{ needs.detect.outputs.tag }}" in script
        assert "inputs.tag" not in script


def test_release_runs_are_serialised_and_never_cancelled_in_progress():
    assert WORKFLOW["concurrency"]["group"] == "release"
    assert WORKFLOW["concurrency"]["cancel-in-progress"] is False


def test_the_smoke_job_is_not_advisory():
    assert not JOBS["smoke"].get("continue-on-error"), "a job that may fail does not gate anything"


def _walk_steps():
    return [s for s in JOBS["smoke"]["steps"] if "emulator_smoke.py" in str(s.get("with", {}))]


def test_the_emulator_walks_the_signed_apk_twice_at_most():
    steps = _walk_steps()
    assert len(steps) == 2, "one walk and one retry on a fresh emulator"
    first, retry = steps
    assert first.get("continue-on-error") is True and first.get("id")
    assert not retry.get("continue-on-error"), "the second failure must fail the job"
    assert retry["if"].replace(" ", "") == f"steps.{first['id']}.outcome=='failure'"


def test_both_walks_use_the_same_emulator_and_keep_their_own_screenshots():
    first, retry = _walk_steps()
    for step in (first, retry):
        assert step["uses"].startswith("reactivecircus/android-emulator-runner@")
    assert {k: v for k, v in first["with"].items() if k != "script"} == {
        k: v for k, v in retry["with"].items() if k != "script"
    }
    assert first["with"]["script"] != retry["with"]["script"], "each walk writes to its own folder"


def test_the_screenshots_of_both_walks_are_kept_even_when_a_walk_fails():
    keep = [
        s
        for s in JOBS["smoke"]["steps"]
        if str(s.get("uses", "")).startswith("actions/upload-artifact@")
    ]
    assert keep and keep[-1]["if"] == "always()"
    assert (
        "smoke-out/" in keep[-1]["with"]["path"] and "smoke-out-retry/" in keep[-1]["with"]["path"]
    )


# Why the smoke was red from v1.11.0 on (measured 2026-11-25, emulator 37.3.10, API 34): the same
# published v1.13.0 APK, the same walk and the same runner image were tried on three renderers.
# With `-gpu swiftshader_indirect` the emulator process vanished at the first swipe on Home, every
# time, with no out-of-memory kill and no crash dump; with `swangle_indirect` and `guest` it walked
# the whole app. Published v1.10.0 still walks on swiftshader_indirect; v1.11.0 redrew the front
# page's photograph (gradients, a scaled photo, a drawn sun or moon): the likely trigger, unproven.
# The walk now uses swangle (ANGLE on SwiftShader's Vulkan), so the gate tests the app, not a dying
# GL translator in the emulator.
RENDERER = "-gpu swangle_indirect"


def _gpu(options: str) -> str:
    words = options.split()
    return " ".join(words[words.index("-gpu") : words.index("-gpu") + 2])


def test_the_release_walks_use_the_renderer_that_survives_the_front_page():
    for step in _walk_steps():
        assert _gpu(step["with"]["emulator-options"]) == RENDERER


def _emulator_walk_steps():
    return [
        s
        for s in EMULATOR["jobs"]["smoke"]["steps"]
        if "emulator_smoke.py" in str(s.get("with", {}))
    ]


def test_pull_requests_walk_the_app_on_the_same_renderer_as_a_release():
    steps = _emulator_walk_steps()
    assert steps, "emulator.yml walks the app"
    for step in steps:
        assert _gpu(step["with"].get("emulator-options", "")) == RENDERER


def test_pull_requests_walk_the_app_at_most_twice_on_a_fresh_emulator():
    # Mirrors the release gate above: the PR walk failed sporadically on a loaded runner or a lost
    # emulator while the same code passed elsewhere, sending people to re-run jobs by hand
    # (docs/FLAKES.md). One retry on a fresh emulator, and a second failure must still fail the job.
    steps = _emulator_walk_steps()
    assert len(steps) == 2, "one walk and one retry on a fresh emulator"
    first, retry = steps
    assert first.get("continue-on-error") is True and first.get("id")
    assert not retry.get("continue-on-error"), "the second failure must fail the job"
    assert retry["if"].replace(" ", "") == f"steps.{first['id']}.outcome=='failure'"
    assert {k: v for k, v in first["with"].items() if k != "script"} == {
        k: v for k, v in retry["with"].items() if k != "script"
    }, "the retry uses the same emulator as the first walk"
    assert first["with"]["script"] != retry["with"]["script"], "each walk writes to its own folder"
    keep = [
        s
        for s in EMULATOR["jobs"]["smoke"]["steps"]
        if str(s.get("uses", "")).startswith("actions/upload-artifact@")
    ]
    assert keep and keep[-1]["if"] == "always()"
    path = keep[-1]["with"]["path"]
    assert "smoke-out-" in path and "-retry/" in path, "keep the screenshots of both walks"


def test_2x_release_candidates_stay_draft():
    # Only 1.x is public until 2.0 is final: a 2.x candidate gets
    # --draft as well as --prerelease, so it never appears on the public
    # releases page.
    step = next(
        s for s in JOBS["release"]["steps"] if s.get("name") == "Publish the GitHub release"
    )
    script = step["run"]
    assert 'case "${TAG#v}" in 2.*-*) flags="$flags --draft" ;; esac' in script
    assert 'case "${TAG}" in *-*) flags="--prerelease" ;; esac' in script


def test_the_draft_case_actually_matches_a_2x_candidate():
    # The string assertions above are not enough: the first version used
    # "2.*-*" while every tag starts with "v", so rc.4 was published instead
    # of drafted. Run the workflow's own case lines with real tag spellings.
    step = next(
        s for s in JOBS["release"]["steps"] if s.get("name") == "Publish the GitHub release"
    )
    lines = [
        line.strip()
        for line in step["run"].splitlines()
        if line.strip().startswith("case ") and "flags" in line
    ]
    assert len(lines) == 2
    code = 'flags=""\n' + "\n".join(lines) + '\nprintf %s "$flags"'

    def flags(tag: str) -> str:
        env = os.environ.copy()
        env["TAG"] = tag
        return subprocess.run(
            ["sh", "-c", code], env=env, capture_output=True, text=True, check=True
        ).stdout

    assert flags("v2.0.0-rc.4") == "--prerelease --draft"
    assert flags("v1.71.0") == ""


def test_every_release_needs_its_changelog_entry():
    # A release without docs/releases/<tag>.md has no changelog. GitHub's
    # generated notes are not a substitute: they miss the install, check and
    # honest test sections.
    step = next(
        s for s in JOBS["release"]["steps"] if s.get("name") == "Publish the GitHub release"
    )
    script = step["run"]
    assert 'notes="docs/releases/${TAG}.md"' in script
    assert 'if [ ! -f "$notes" ]' in script
    assert "exit 1" in script
    assert "--generate-notes" not in script
    assert "CHANGELOG.md" in script
