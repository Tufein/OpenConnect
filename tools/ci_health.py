#!/usr/bin/env python3
"""v1.48.0 (A11, A12): how healthy is CI on main?

Reads the latest workflow runs of a branch (the GitHub REST answer of
``GET /repos/{owner}/{repo}/actions/runs``) and says per workflow:

- **three times green** (A11): the last three finished runs all succeeded. The public-release
  gates G4 and P6 ask for exactly that, so the answer says whether they are within reach;
- **wobbly** (A12): runs that only went green on a second attempt (``run_attempt`` above 1).
  A re-run that turns red into green without a change is a flaky test, and the register in
  ``docs/FLAKES.md`` wants that number at zero.

Usage::

    python3 tools/ci_health.py --repo Tufein/OpenConnect   # asks GitHub (GITHUB_TOKEN if set)
    python3 tools/ci_health.py --file runs.json            # a saved answer, for tests and offline
    python3 tools/ci_health.py --file runs.json --strict   # exit 1 unless all three times green

The report is Markdown, so CI can put it in the job summary as it is. Nothing is written
anywhere else.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import urllib.request
from dataclasses import dataclass, field

GREEN = "success"
NEEDED = 3
# conclusions that say nothing about the code: a run someone stopped, or one GitHub skipped
IGNORED = {"cancelled", "skipped", "neutral", None}


@dataclass
class Health:
    name: str
    last: list[str] = field(default_factory=list)  # newest first, at most NEEDED
    wobbly: list[int] = field(default_factory=list)  # run numbers green only on a later attempt
    runs: int = 0

    @property
    def three_green(self) -> bool:
        return len(self.last) == NEEDED and all(c == GREEN for c in self.last)


def assess(answer: dict, branch: str = "main") -> list[Health]:
    """Per workflow, newest runs first, only finished runs of [branch] that say something."""
    by_name: dict[str, Health] = {}
    runs = sorted(
        answer.get("workflow_runs", []),
        key=lambda r: (r.get("created_at") or "", r.get("run_number") or 0),
        reverse=True,
    )
    for run in runs:
        if run.get("head_branch") != branch or run.get("status") != "completed":
            continue
        conclusion = run.get("conclusion")
        if conclusion in IGNORED:
            continue
        name = run.get("name") or run.get("path") or "?"
        health = by_name.setdefault(name, Health(name))
        health.runs += 1
        if len(health.last) < NEEDED:
            health.last.append(conclusion)
        if conclusion == GREEN and (run.get("run_attempt") or 1) > 1:
            health.wobbly.append(run.get("run_number") or 0)
    return sorted(by_name.values(), key=lambda h: h.name.lower())


def report(healths: list[Health], branch: str = "main") -> str:
    if not healths:
        return f"## CI on `{branch}`\n\nNo finished runs found.\n"
    lines = [
        f"## CI on `{branch}`",
        "",
        "| Workflow | Last three (newest first) | Three times green | Green only after a re-run |",
        "|---|---|---|---|",
    ]
    for h in healths:
        last = ", ".join(h.last) + (f" (only {len(h.last)})" if len(h.last) < NEEDED else "")
        wobbly = ", ".join(f"#{n}" for n in h.wobbly) or "none"
        lines.append(f"| {h.name} | {last} | {'yes' if h.three_green else 'no'} | {wobbly} |")
    green = sum(h.three_green for h in healths)
    wobbles = sum(len(h.wobbly) for h in healths)
    lines += [
        "",
        f"{green} of {len(healths)} workflows are three times green; "
        f"{wobbles} run(s) went green only after a re-run (goal: 0, see docs/FLAKES.md).",
        "",
    ]
    return "\n".join(lines)


def fetch(repo: str, branch: str) -> dict:
    url = f"https://api.github.com/repos/{repo}/actions/runs?branch={branch}&per_page=100"
    request = urllib.request.Request(url, headers={"Accept": "application/vnd.github+json"})
    token = os.environ.get("GITHUB_TOKEN")
    if token:
        request.add_header("Authorization", f"Bearer {token}")
    with urllib.request.urlopen(request, timeout=30) as response:  # noqa: S310 - a fixed https URL
        return json.load(response)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--file", help="a saved answer of the workflow runs API")
    source.add_argument("--repo", help="owner/name to ask GitHub about")
    parser.add_argument("--branch", default="main")
    parser.add_argument(
        "--strict", action="store_true", help="exit 1 unless all are three times green"
    )
    args = parser.parse_args(argv)
    if args.file:
        with open(args.file, encoding="utf-8") as f:
            answer = json.load(f)
    else:
        answer = fetch(args.repo, args.branch)
    healths = assess(answer, args.branch)
    sys.stdout.write(report(healths, args.branch))
    if args.strict and not (healths and all(h.three_green for h in healths)):
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
