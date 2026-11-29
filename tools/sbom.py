"""A software bill of materials (CycloneDX 1.5 JSON) for one release (v1.32.0, H7).

It lists every library inside the APK and every package the server needs to run, each with its
exact version and a package URL, so anyone can check a release against a vulnerability database
without building it:

    python tools/sbom.py --tag v1.32.0 --gradle android-deps.txt --out openconnect-v1.32.0.cdx.json
    python tools/sbom.py --check openconnect-v1.32.0.cdx.json

``--gradle`` is the output of
``./gradlew -q :app:dependencies --configuration githubReleaseRuntimeClasspath``: what R8 can put
in the APK. The server's packages are read from the Python environment the release job installed
the server into: ``openconnect``'s own requirements and theirs, without the ``dev`` extra.

The file is the same for the same input: no clock time, and the serial number is derived from the
tag and the components, so two runs on one commit agree.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
import uuid
from dataclasses import dataclass
from importlib import metadata
from pathlib import Path

SPEC_VERSION = "1.5"
# group:name[:version][ -> resolved][ (*)|(c)|(n)], after the tree's "+--- " or "\--- ".
_LINE = re.compile(
    r"^[|\s\\+-]*?[+\\]--- (?P<coord>[^\s{]+(?:\{[^}]*\})?)(?: -> (?P<resolved>[^\s]+))?"
    r"(?: \((?P<mark>[*cn])\))?"
    r"(?P<failed> FAILED)?\s*$"
)
_REQ = re.compile(r"^\s*([A-Za-z0-9][A-Za-z0-9._-]*)\s*(?:\[([^\]]*)\])?")
_EXTRA_MARK = re.compile(r"""extra\s*==\s*['"]([^'"]+)['"]""")


class SbomError(ValueError):
    pass


@dataclass(frozen=True, order=True)
class Component:
    ecosystem: str  # "maven" or "pypi"
    group: str
    name: str
    version: str

    @property
    def purl(self) -> str:
        if self.ecosystem == "maven":
            return f"pkg:maven/{self.group}/{self.name}@{self.version}"
        return f"pkg:pypi/{_norm(self.name)}@{self.version}"

    def as_json(self) -> dict:
        out = {"type": "library", "bom-ref": self.purl, "name": self.name, "version": self.version}
        if self.group:
            out["group"] = self.group
        out["purl"] = self.purl
        return out


def gradle_components(tree: str) -> list[Component]:
    """The libraries Gradle resolved, once each.

    Constraints ``(c)``, entries Gradle did not resolve ``(n)`` and the project's own modules are
    skipped. A strict version (``{strictly 1.17.0}``) takes the version Gradle resolved it to.
    """
    found: set[Component] = set()
    for line in tree.splitlines():
        m = _LINE.match(line)
        if not m:
            continue
        if m["failed"]:
            raise SbomError(f"Gradle could not resolve: {m['coord']}")
        if m["mark"] in ("c", "n") or m["coord"] == "project":
            continue
        parts = m["coord"].split(":")
        if len(parts) < 2 or parts[0].startswith("project"):
            continue
        version = m["resolved"] or (parts[2] if len(parts) > 2 else None)
        if not version or version.startswith("{"):
            continue
        found.add(Component("maven", parts[0], parts[1], version))
    return sorted(found, key=lambda c: c.purl)


def _norm(name: str) -> str:
    return re.sub(r"[-_.]+", "-", name).lower()


def python_components(root: str = "openconnect", dists=metadata) -> list[Component]:
    """``root``'s run-time requirements and theirs, as installed.

    An extra is followed only where a requirement asks for it (``uvicorn[standard]`` brings uvloop
    and httptools), so ``root``'s own ``dev`` extra stays out. A requirement for another platform
    is not installed and so not listed.
    """
    seen: dict[str, Component] = {}
    done: set[tuple[str, frozenset[str]]] = set()
    todo: list[tuple[str, frozenset[str]]] = [(root, frozenset())]
    while todo:
        name, extras = todo.pop()
        if (_norm(name), extras) in done:
            continue
        done.add((_norm(name), extras))
        try:
            dist = dists.distribution(name)
        except metadata.PackageNotFoundError:
            continue
        if _norm(name) != _norm(root):
            real = dist.metadata["Name"]
            seen[_norm(real)] = Component("pypi", "", real, dist.version)
        for requirement in dist.requires or []:
            spec, _, marker = requirement.partition(";")
            wanted = set(_EXTRA_MARK.findall(marker))
            if wanted and not wanted & extras:
                continue
            m = _REQ.match(spec)
            if m:
                asked = frozenset(e.strip() for e in (m.group(2) or "").split(",") if e.strip())
                todo.append((m.group(1), asked))
    return sorted(seen.values(), key=lambda c: c.purl)


def build(tag: str, components: list[Component]) -> dict:
    version = tag.removeprefix("v")
    digest = hashlib.sha256("\n".join([tag, *(c.purl for c in components)]).encode()).hexdigest()
    return {
        "bomFormat": "CycloneDX",
        "specVersion": SPEC_VERSION,
        "serialNumber": f"urn:uuid:{uuid.UUID(digest[:32])}",
        "version": 1,
        "metadata": {
            "tools": {"components": [{"type": "application", "name": "tools/sbom.py"}]},
            "component": {
                "type": "application",
                "bom-ref": f"pkg:github/Tufein/OpenConnect@{tag}",
                "name": "Cercis (OpenConnect)",
                "version": version,
                "purl": f"pkg:github/Tufein/OpenConnect@{tag}",
                "licenses": [{"license": {"id": "AGPL-3.0-or-later"}}],
            },
        },
        "components": [c.as_json() for c in components],
    }


def check(bom: dict, minimum: int = 20, server: bool = True) -> list[str]:
    """What is wrong with a bill of materials; empty when it is fit to publish.

    ``server=False`` is the pull-request check, which has only the app's half (no server installed).
    """
    problems = []
    if bom.get("bomFormat") != "CycloneDX" or bom.get("specVersion") != SPEC_VERSION:
        problems.append("not a CycloneDX 1.5 document")
    components = bom.get("components") or []
    purls = [c.get("purl", "") for c in components]
    if len(components) < minimum:
        problems.append(f"only {len(components)} components, expected at least {minimum}")
    if not any(p.startswith("pkg:maven/") for p in purls):
        problems.append("no library of the app (pkg:maven)")
    if server and not any(p.startswith("pkg:pypi/") for p in purls):
        problems.append("no package of the server (pkg:pypi)")
    if any(not c.get("version") for c in components):
        problems.append("a component without a version")
    if len(set(purls)) != len(purls):
        problems.append("a component listed twice")
    return problems


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--tag")
    parser.add_argument("--gradle", type=Path, help="output of :app:dependencies")
    parser.add_argument("--out", type=Path)
    parser.add_argument("--check", type=Path, help="check a written file instead")
    parser.add_argument(
        "--app-only", action="store_true", help="leave the server out (the pull-request check)"
    )
    args = parser.parse_args(argv)
    if args.check:
        problems = check(json.loads(args.check.read_text()), server=not args.app_only)
        for p in problems:
            print(f"sbom: {p}", file=sys.stderr)
        if not problems:
            print(f"sbom: {args.check} is fit to publish")
        return 1 if problems else 0
    if not (args.tag and args.gradle and args.out):
        parser.error("--tag, --gradle and --out are needed (or --check)")
    try:
        components = gradle_components(args.gradle.read_text())
        if not args.app_only:
            components += python_components()
    except SbomError as exc:
        print(f"sbom: {exc}", file=sys.stderr)
        return 1
    bom = build(args.tag, components)
    args.out.write_text(json.dumps(bom, indent=2, sort_keys=False) + "\n")
    print(f"sbom: wrote {args.out} with {len(components)} components")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
