#!/usr/bin/env python3
"""v1.50.0 (H8): are two APKs the same build, the signature aside?

A reproducible build gives the same bytes for the same source. Two APKs signed with different keys
(a release key and a debug key), or even twice with the same key, still differ in their signature
block, so this compares what is inside: every entry's name and bytes, except the v1 signature
files in ``META-INF/``. The v2 and v3 signatures sit in a block outside the entries and are never
read.

Usage::

    python3 tools/apk_diff.py first.apk second.apk          # exit 0 when the same, 1 when not
    python3 tools/apk_diff.py first.apk second.apk --summary "$GITHUB_STEP_SUMMARY"

The report names every entry that differs or is only in one of the two, so a difference points at
its cause (a time stamp in a resource, an unordered list in generated code, a path of the machine).
"""

from __future__ import annotations

import argparse
import hashlib
import re
import sys
import zipfile

# v1 (JAR) signature files: the manifest of digests and the signature blocks
SIGNATURE = re.compile(r"^META-INF/([^/]+\.(SF|RSA|DSA|EC)|MANIFEST\.MF)$", re.IGNORECASE)


def contents(path: str) -> dict[str, str]:
    """Entry name to the SHA-256 of its bytes, signature files left out."""
    with zipfile.ZipFile(path) as apk:
        return {
            info.filename: hashlib.sha256(apk.read(info)).hexdigest()
            for info in apk.infolist()
            if not info.is_dir() and not SIGNATURE.match(info.filename)
        }


def compare(first: dict[str, str], second: dict[str, str]) -> list[str]:
    """One line per difference, sorted; empty when the two are the same build."""
    lines = []
    for name in sorted(first.keys() | second.keys()):
        if name not in second:
            lines.append(f"only in the first: {name}")
        elif name not in first:
            lines.append(f"only in the second: {name}")
        elif first[name] != second[name]:
            lines.append(f"differs: {name}")
    return lines


def report(first: str, second: str, differences: list[str], entries: int) -> str:
    if not differences:
        same = f"The same: all {entries} entries match, the signature aside."
        return f"## Reproducible build\n\n{same}\n"
    shown = differences[:50]
    more = len(differences) - len(shown)
    lines = [
        "## Reproducible build",
        "",
        f"**Not the same:** {len(differences)} of {entries} entries differ between "
        f"`{first}` and `{second}`.",
        "",
        *[f"- {line}" for line in shown],
    ]
    if more:
        lines.append(f"- and {more} more")
    return "\n".join(lines) + "\n"


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("first")
    parser.add_argument("second")
    parser.add_argument("--summary", help="also append the report to this file (the job summary)")
    args = parser.parse_args(argv)
    a, b = contents(args.first), contents(args.second)
    differences = compare(a, b)
    text = report(args.first, args.second, differences, len(a.keys() | b.keys()))
    sys.stdout.write(text)
    if args.summary:
        with open(args.summary, "a", encoding="utf-8") as f:
            f.write(text)
    return 1 if differences else 0


if __name__ == "__main__":
    sys.exit(main())
