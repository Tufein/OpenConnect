"""v1.32.0 (H6): every action a workflow runs is pinned to a commit, with its version beside it.

A tag such as `@v7` can be moved by whoever controls the action's repository, and the release job
holds the signing key. A full commit SHA cannot be moved. Dependabot (`.github/dependabot.yml`,
ecosystem github-actions) still proposes updates, and it rewrites both the SHA and the comment.
"""

import re
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parents[2]
WORKFLOWS = sorted((ROOT / ".github" / "workflows").glob("*.y*ml"))
PINNED = re.compile(r"^\s*-?\s*uses:\s*[\w.-]+/[\w./-]+@[0-9a-f]{40} # v\d+(\.\d+){0,2}\s*$")


def _uses_lines():
    for path in WORKFLOWS:
        for number, line in enumerate(path.read_text().splitlines(), start=1):
            if re.match(r"^\s*-?\s*uses:", line):
                yield path.name, number, line


def test_there_are_workflows_to_check():
    assert len(WORKFLOWS) >= 5
    assert sum(1 for _ in _uses_lines()) >= 30


def test_every_action_is_pinned_to_a_full_commit_with_its_version():
    loose = [
        f"{name}:{number}: {line.strip()}"
        for name, number, line in _uses_lines()
        if not PINNED.match(line)
    ]
    assert loose == [], "pin to a 40-character SHA with '# vX.Y.Z' beside it:\n" + "\n".join(loose)


def test_one_action_is_pinned_to_one_commit_everywhere():
    seen: dict[str, set[str]] = {}
    for _, _, line in _uses_lines():
        action, rest = line.split("uses:", 1)[1].strip().split("@", 1)
        seen.setdefault(action, set()).add(rest)
    split = {action: refs for action, refs in seen.items() if len(refs) > 1}
    assert split == {}, "the same action at two commits: update them together"


def test_dependabot_keeps_the_pins_up_to_date():
    config = yaml.safe_load((ROOT / ".github" / "dependabot.yml").read_text())
    assert any(u.get("package-ecosystem") == "github-actions" for u in config["updates"])
