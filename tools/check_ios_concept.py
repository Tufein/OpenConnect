"""Statische controle van het iOS-concept, zonder Xcode of Swift-toolchain.

Gebruik (vanuit de repo-root of de worktree-root):

    python3 tools/check_ios_concept.py

Controleert, en rapporteert per onderdeel met PASS-/FAIL-regels:
project.yml-paden, de Localizable.xcstrings-catalogus (JSON, EN/NL- en
DE/FR-sleutelsets, gebruikte Swift-keys), verboden imports/aanroepen in de
productcode, de diff-scope ten opzichte van origin/main (geen android/) en
de plist-bestanden. Exitcode 0 alleen als alles slaagt. Dit bewijst geen
compilatie; bouwen kan alleen op de Mac (zie docs/ios/MAC-CHECKLIST.md).

PyYAML is bewust geen dependency van de repo-tools: de project.yml-parse
hier is een simpele regel-regex op de vormen die project.yml echt gebruikt
(`- path:`, `INFOPLIST_FILE:` en een `excludes:`-lijst eronder). SDK-
verwijzingen zoals `- sdk: libsqlite3.tbd` zijn geen repo-paden en worden
daarom overgeslagen.
"""

from __future__ import annotations

import json
import plistlib
import re
import subprocess
from pathlib import Path

FORBIDDEN = ("HealthKit", "UserNotifications", "MusicKit", "URLSession")
LANGUAGES = ("en", "nl", "de", "fr")

_SOURCE_RE = re.compile(r"^\s*-\s*path:\s*(\S+)\s*$")
_INFOPLIST_RE = re.compile(r"^\s*INFOPLIST_FILE:\s*(\S+)\s*$")
_EXCLUDES_RE = re.compile(r"^(\s*)excludes:\s*$")
_LIST_ITEM_RE = re.compile(r"^(\s*)-\s*(\S+)\s*$")
_LOCALIZED_RE = re.compile(r'String\(localized:\s*"([^"]+)"')
_TEXT_RE = re.compile(r'\bText\("([^"]+)"\)')
_RETURN_RE = re.compile(r'\breturn\s+"([^"]+)"')
_SNAKE_KEY_RE = re.compile(r"^[a-z][a-z0-9]*(_[a-z0-9]+)+$")


def parse_project_paths(text: str) -> list[str]:
    """Repo-relatieve paden uit project.yml, in volgorde, zonder duplicaten.

    `excludes:`-items gelden relatief ten opzichte van het meest recente
    `- path:` erboven; `INFOPLIST_FILE:` is relatief ten opzichte van de
    projectmap zelf.
    """
    paths: list[str] = []
    current_source = ""
    excludes_indent: int | None = None
    for line in text.splitlines():
        source = _SOURCE_RE.match(line)
        if source:
            current_source = source.group(1).rstrip("/")
            paths.append(current_source)
            excludes_indent = None
            continue
        infolist = _INFOPLIST_RE.match(line)
        if infolist:
            paths.append(infolist.group(1))
            excludes_indent = None
            continue
        excludes = _EXCLUDES_RE.match(line)
        if excludes:
            excludes_indent = len(excludes.group(1))
            continue
        if excludes_indent is not None:
            item = _LIST_ITEM_RE.match(line)
            if item and len(item.group(1)) > excludes_indent:
                excluded = item.group(2)
                paths.append(f"{current_source}/{excluded}" if current_source else excluded)
                continue
            if line.strip():
                excludes_indent = None
    return list(dict.fromkeys(paths))


def missing_project_paths(base: Path, paths: list[str]) -> list[str]:
    """De paden uit `paths` die niet onder `base` bestaan."""
    return [path for path in paths if not (base / path).exists()]


def xcstrings_keysets(catalog: dict) -> dict[str, set[str]]:
    """Per taal de verzameling sleutels die een lokalisatie hebben."""
    strings = catalog.get("strings") if isinstance(catalog, dict) else None
    keysets: dict[str, set[str]] = {language: set() for language in LANGUAGES}
    if not isinstance(strings, dict):
        return keysets
    for key, entry in strings.items():
        if not isinstance(entry, dict):
            continue
        localizations = entry.get("localizations")
        if not isinstance(localizations, dict):
            continue
        for language in keysets:
            if language in localizations:
                keysets[language].add(key)
    return keysets


def xcstrings_problems(catalog: dict) -> list[str]:
    """Verschillen tussen de taal-sleutelsets; leeg betekent: alles gelijk."""
    if not isinstance(catalog, dict) or not isinstance(catalog.get("strings"), dict):
        return ["catalogus heeft geen 'strings'-object"]
    keysets = xcstrings_keysets(catalog)
    problems = []
    for language in ("nl", "de", "fr"):
        only_there = sorted(keysets[language] - keysets["en"])
        only_in_en = sorted(keysets["en"] - keysets[language])
        if only_there or only_in_en:
            problems.append(
                f"{language} wijkt af van en: alleen-{language}={only_there[:5]} "
                f"alleen-en={only_in_en[:5]}"
            )
    return problems


def _localization_key_returns(text: str) -> set[str]:
    """`return "..."`-waarden uit een `localizationKey`-propertyblok."""
    lines = text.splitlines()
    keys: set[str] = set()
    for index, line in enumerate(lines):
        if "var localizationKey" not in line:
            continue
        indent = len(line) - len(line.lstrip())
        for following in lines[index + 1 :]:
            if following.strip() == "}" and len(following) - len(following.lstrip()) == indent:
                break
            for match in _RETURN_RE.finditer(following):
                if _SNAKE_KEY_RE.fullmatch(match.group(1)):
                    keys.add(match.group(1))
        break
    return keys


def swift_localization_keys(text: str) -> set[str]:
    """Lokalisatiekeys uit Swift-brontekst.

    Herkent `String(localized: "…")`, een snake_case-literal in `Text("…")`
    (zoals `Text("tab_today")`; vrije tekst als `Text("English")` of een
    geïnterpoleerde string is geen key) en de returns van een
    `localizationKey`-property.
    """
    keys = set(_LOCALIZED_RE.findall(text))
    for literal in _TEXT_RE.findall(text):
        if _SNAKE_KEY_RE.fullmatch(literal):
            keys.add(literal)
    keys.update(_localization_key_returns(text))
    return keys


def missing_localization_keys(used: set[str], available: set[str]) -> list[str]:
    """Gebruikte keys die niet in de catalogus staan, gesorteerd."""
    return sorted(used - available)


def forbidden_hits(text: str) -> list[str]:
    """Welke verboden namen in `text` voorkomen (bewust een platte grep)."""
    return [word for word in FORBIDDEN if word in text]


def android_paths(paths) -> list[str]:
    """Paden uit een diff-lijst die onder android/ vallen."""
    return [path for path in paths if path == "android" or path.startswith("android/")]


def plist_problems(info, privacy) -> list[str]:
    """Controle op de geparste plist-dicts; leeg betekent: in orde."""
    problems = []
    if not isinstance(info, dict):
        problems.append("Info.plist is geen dict na het parsen")
    elif "NSBluetoothAlwaysUsageDescription" not in info:
        problems.append("NSBluetoothAlwaysUsageDescription ontbreekt in Info.plist")
    if not isinstance(privacy, dict):
        problems.append("PrivacyInfo.xcprivacy is geen dict na het parsen")
    return problems


def _print_result(name: str, problems: list[str], detail: str = "") -> bool:
    if problems:
        print(f"FAIL {name}" + (f": {detail}" if detail else ""))
        for problem in problems:
            print(f"  - {problem}")
        return False
    print(f"PASS {name}" + (f": {detail}" if detail else ""))
    return True


def _find_root() -> Path:
    script_root = Path(__file__).resolve().parents[1]
    if (script_root / "ios" / "Cercis" / "project.yml").exists():
        return script_root
    return Path.cwd()


def _git_diff_paths(root: Path) -> tuple[list[str], str]:
    result = subprocess.run(
        ["git", "diff", "--name-only", "origin/main...HEAD"],
        cwd=root,
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode != 0:
        return [], f"git diff faalde ({result.returncode}): {result.stderr.strip()}"
    return [line for line in result.stdout.splitlines() if line.strip()], ""


def main() -> int:
    root = _find_root()
    cercis_dir = root / "ios" / "Cercis"
    results: list[bool] = []

    # 1. Paden uit project.yml bestaan.
    project_yml = cercis_dir / "project.yml"
    if not project_yml.is_file():
        results.append(_print_result("project.yml-paden", [f"ontbreekt: {project_yml}"]))
        paths: list[str] = []
    else:
        paths = parse_project_paths(project_yml.read_text(encoding="utf-8"))
        missing = missing_project_paths(cercis_dir, paths)
        results.append(
            _print_result(
                "project.yml-paden",
                [f"ontbreekt: {path}" for path in missing],
                f"{len(paths)} paden gevonden, alle bestaan",
            )
        )

    # 2. Localizable.xcstrings: JSON, sleutelsets en gebruikte Swift-keys.
    catalog_path = cercis_dir / "Cercis" / "Resources" / "Localizable.xcstrings"
    catalog_keys: set[str] = set()
    try:
        catalog = json.loads(catalog_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as err:
        results.append(_print_result("Localizable.xcstrings", [f"niet te lezen als JSON: {err}"]))
    else:
        catalog_keys = set(catalog.get("strings", {})) if isinstance(catalog, dict) else set()
        results.append(
            _print_result(
                "Localizable.xcstrings",
                xcstrings_problems(catalog),
                f"{len(catalog_keys)} sleutels; en/nl identiek, de/fr zelfde sleutels",
            )
        )

    product_dir = cercis_dir / "Cercis"
    swift_files = sorted(product_dir.rglob("*.swift")) if product_dir.is_dir() else []
    used_keys: set[str] = set()
    forbidden: list[str] = []
    for swift_file in swift_files:
        text = swift_file.read_text(encoding="utf-8", errors="replace")
        used_keys.update(swift_localization_keys(text))
        relative = swift_file.relative_to(root)
        for line_number, line in enumerate(text.splitlines(), 1):
            for word in forbidden_hits(line):
                forbidden.append(f"{relative}:{line_number}: {word}")
    results.append(
        _print_result(
            "Swift-lokalisatiekeys",
            [
                f"niet in catalogus: {key}"
                for key in missing_localization_keys(used_keys, catalog_keys)
            ],
            f"{len(used_keys)} gebruikt, alle in de catalogus",
        )
    )
    results.append(
        _print_result(
            "verboden imports/aanroepen",
            forbidden,
            "geen HealthKit/UserNotifications/MusicKit/URLSession in "
            f"{len(swift_files)} productie-Swift-bestanden",
        )
    )

    # 3. Diff-scope: geen android/ ten opzichte van origin/main.
    diff_paths, diff_error = _git_diff_paths(root)
    if diff_error:
        results.append(_print_result("diff-scope", [diff_error]))
    else:
        results.append(
            _print_result(
                "diff-scope",
                [f"android-pad in diff: {path}" for path in android_paths(diff_paths)],
                f"{len(diff_paths)} bestanden t.o.v. origin/main...HEAD, geen android/",
            )
        )

    # 4. Plists parsen en de Bluetooth-usage-string eisen.
    info_path = product_dir / "Resources" / "Info.plist"
    privacy_path = product_dir / "Resources" / "PrivacyInfo.xcprivacy"
    try:
        with info_path.open("rb") as handle:
            info = plistlib.load(handle)
        with privacy_path.open("rb") as handle:
            privacy = plistlib.load(handle)
    except (OSError, plistlib.InvalidFileException) as err:
        results.append(_print_result("plist-bestanden", [f"parsefout: {err}"]))
    else:
        results.append(
            _print_result(
                "plist-bestanden",
                plist_problems(info, privacy),
                "Info.plist en PrivacyInfo.xcprivacy parsen; "
                "NSBluetoothAlwaysUsageDescription aanwezig",
            )
        )

    if all(results):
        print("check_ios_concept: OK")
        return 0
    print("check_ios_concept: FAIL")
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
