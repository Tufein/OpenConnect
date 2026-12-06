from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PROFILE = ROOT / "android/app/src/main/baselineProfiles/baseline-prof.txt"
PERFORMANCE = ROOT / "docs/PERFORMANCE.md"
ROADMAP = ROOT / "docs/ROADMAP.md"
WORKFLOW = ROOT / ".github/workflows/emulator.yml"
GITIGNORE = ROOT / "android/.gitignore"


def test_the_generated_profile_is_committed_for_both_flavors():
    assert PROFILE.is_file(), "commit the generated baseline profile at the shared path"
    lines = PROFILE.read_text(encoding="utf-8").splitlines()
    assert len(lines) > 1000, "an app-owned baseline profile has thousands of rules"
    assert all(line and line[0] in "LH" for line in lines[:20]), "unexpected profile grammar"
    assert any("androidx/activity" in line for line in lines[:200]), (
        "missing AndroidX startup rules"
    )


def test_documentation_and_workflow_name_the_shared_path():
    path = "app/src/main/baselineProfiles/baseline-prof.txt"
    performance = PERFORMANCE.read_text(encoding="utf-8")
    roadmap = ROADMAP.read_text(encoding="utf-8")
    workflow = WORKFLOW.read_text(encoding="utf-8")
    assert path in performance
    assert path in roadmap
    assert "app/src/main/baselineProfiles/baseline-prof.txt" in workflow
    assert "generated/baselineProfiles" in GITIGNORE.read_text(encoding="utf-8")


def test_generation_runs_from_the_android_directory():
    workflow = WORKFLOW.read_text(encoding="utf-8")
    assert "working-directory: android" in workflow
    assert "script: ./gradlew :app:generateGithubReleaseBaselineProfile" in workflow
    section = workflow.split("Generate the Baseline Profile", 1)[-1]
    section = section.split("Show the generated profile", 1)[0]
    assert "cd android" not in section


def test_the_app_consumes_the_profile_and_installer():
    gradle = (ROOT / "android/app/build.gradle.kts").read_text(encoding="utf-8")
    assert 'baselineProfile(project(":baselineprofile"))' in gradle
    assert "profileinstaller" in gradle
