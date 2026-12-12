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
    python3 tools/ci_health.py --file runs.json --flake-register android/app/build/flake-register.txt
        # also lists the screen tests that needed a second attempt in that run (v2.4.1, A12-rest;
        # FlakeRegisterRule in the Android tests writes one line per retry there)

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
class FlakeEntry:
    """One line of ``build/flake-register.txt``: a screen test whose first attempt failed and was run again."""

    timestamp: str  # UTC ISO-8601, as Instant.now() writes it
    test: str  # fully qualified name; the method can be a whole sentence, spaces included
    error: str  # first line of the first failure, capped (see FlakeRegisterRule.coreOf)


def parse_flake_register(text: str) -> list[FlakeEntry]:
    """Reads the register the Android screen tests write (``<time> | <test> | <error>`` per retry).

    Lines that are not shaped like that -- an old file, a half-written last line -- are skipped, not fatal:
    the register is a diagnostic next to a test run, never a reason for the health report itself to fail.
    """
    entries = []
    for line in text.splitlines():
        parts = [part.strip() for part in line.strip().split(" | ", 2)]
        if len(parts) != 3 or not all(parts):
            continue
        entries.append(FlakeEntry(timestamp=parts[0], test=parts[1], error=parts[2]))
    return entries


def flake_report(entries: list[FlakeEntry]) -> str:
    """The register as a report section: how many screen tests needed a second attempt, and which."""
    lines = [
        "## Flake register (`build/flake-register.txt`)",
        "",
        f"{len(entries)} screen test(s) needed a second attempt "
        "(goal: 0 open rows, see docs/FLAKES.md).",
        "",
    ]
    lines += [f"- {e.timestamp} | {e.test} | {e.error}" for e in entries]
    lines.append("")
    return "\n".join(lines)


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


def report(healths: list[Health], branch: str = "main", flakes: list[FlakeEntry] | None = None) -> str:
    if not healths:
        text = f"## CI on `{branch}`\n\nNo finished runs found.\n"
        return text + ("\n" + flake_report(flakes) if flakes is not None else "")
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
    text = "\n".join(lines)
    return text + (flake_report(flakes) if flakes is not None else "")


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
    parser.add_argument(
        "--flake-register",
        metavar="PATH",
        help="also list the screen tests that needed a second attempt (build/flake-register.txt)",
    )
    args = parser.parse_args(argv)
    if args.file:
        with open(args.file, encoding="utf-8") as f:
            answer = json.load(f)
    else:
        answer = fetch(args.repo, args.branch)
    flakes = None
    if args.flake_register:
        try:
            with open(args.flake_register, encoding="utf-8") as f:
                flakes = parse_flake_register(f.read())
        except FileNotFoundError:
            print(f"flake register not found: {args.flake_register}", file=sys.stderr)
            return 2
    healths = assess(answer, args.branch)
    sys.stdout.write(report(healths, args.branch, flakes))
    if args.strict and not (healths and all(h.three_green for h in healths)):
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
