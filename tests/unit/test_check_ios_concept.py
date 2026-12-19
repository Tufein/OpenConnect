"""The iOS-concept checker flags broken catalogues, forbidden imports and android/ drift."""

import importlib.util
import plistlib
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[2]


def _tool():
    spec = importlib.util.spec_from_file_location(
        "check_ios_concept_tool", ROOT / "tools" / "check_ios_concept.py"
    )
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def _catalog(keys_by_language):
    strings = {}
    for key in {key for keys in keys_by_language.values() for key in keys}:
        strings[key] = {
            "localizations": {
                language: {"stringUnit": {"state": "translated", "value": key}}
                for language, keys in keys_by_language.items()
                if key in keys
            }
        }
    return {"sourceLanguage": "en", "strings": strings}


def test_project_paths_are_found_and_existing_paths_pass(tmp_path):
    tool = _tool()
    text = (
        "targets:\n"
        "  Cercis:\n"
        "    sources:\n"
        "      - path: Cercis\n"
        "        excludes:\n"
        "          - Resources/Info.plist\n"
        "    settings:\n"
        "      base:\n"
        "        INFOPLIST_FILE: Cercis/Resources/Info.plist\n"
        "    dependencies:\n"
        "      - sdk: libsqlite3.tbd\n"
        "  CercisTests:\n"
        "    sources:\n"
        "      - path: CercisTests\n"
    )
    paths = tool.parse_project_paths(text)
    assert paths == ["Cercis", "Cercis/Resources/Info.plist", "CercisTests"]
    (tmp_path / "Cercis" / "Resources").mkdir(parents=True)
    (tmp_path / "Cercis" / "Resources" / "Info.plist").write_text("<plist/>")
    (tmp_path / "CercisTests").mkdir()
    assert tool.missing_project_paths(tmp_path, paths) == []


def test_a_missing_project_path_is_reported(tmp_path):
    tool = _tool()
    (tmp_path / "Cercis").mkdir()
    assert tool.missing_project_paths(tmp_path, ["Cercis", "Verdwenen"]) == ["Verdwenen"]


def _package_manifest(excludes=("CercisApp.swift", "Resources/Info.plist", "Resources/Fonts"),
                      resources=("Resources/Localizable.xcstrings", "Resources/Assets.xcassets")):
    exclude_items = ",\n                ".join(f'"{item}"' for item in excludes)
    resource_items = ",\n                ".join(f'.process("{item}")' for item in resources)
    return (
        "// swift-tools-version: 5.9\n"
        "import PackageDescription\n"
        "let package = Package(\n"
        "    name: \"CercisKit\",\n"
        "    targets: [\n"
        "        .target(\n"
        "            name: \"CercisKit\",\n"
        "            path: \"Cercis/Cercis\",\n"
        "            exclude: [\n"
        f"                {exclude_items}\n"
        "            ],\n"
        "            resources: [\n"
        f"                {resource_items}\n"
        "            ]\n"
        "        ),\n"
        "        .testTarget(\n"
        "            name: \"CercisKitTests\",\n"
        "            dependencies: [\"CercisKit\"],\n"
        "            path: \"Cercis/CercisTests\",\n"
        "            resources: [.process(\"Fixtures\")]\n"
        "        ),\n"
        "    ]\n"
        ")\n"
    )


def test_package_paths_are_resolved_and_missing_paths_are_reported(tmp_path):
    tool = _tool()
    text = _package_manifest()
    paths = tool.package_paths(text)
    assert paths == [
        "Cercis/Cercis",
        "Cercis/Cercis/CercisApp.swift",
        "Cercis/Cercis/Resources/Info.plist",
        "Cercis/Cercis/Resources/Fonts",
        "Cercis/Cercis/Resources/Localizable.xcstrings",
        "Cercis/Cercis/Resources/Assets.xcassets",
        "Cercis/CercisTests",
        "Cercis/CercisTests/Fixtures",
    ]
    for relative in paths:
        target = tmp_path / relative
        if relative.endswith((".xcassets", "Fonts", "Fixtures")) or relative in {
            "Cercis/Cercis",
            "Cercis/CercisTests",
        }:
            target.mkdir(parents=True, exist_ok=True)
        else:
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text("")
    assert tool.missing_project_paths(tmp_path, paths) == []
    (tmp_path / "Cercis/Cercis/Resources/Assets.xcassets").rmdir()
    assert tool.missing_project_paths(tmp_path, paths) == [
        "Cercis/Cercis/Resources/Assets.xcassets"
    ]


def test_package_scope_requires_app_entry_and_infoplist_excluded():
    tool = _tool()
    assert tool.package_problems(_package_manifest()) == []

    without_infoplist = _package_manifest(excludes=("CercisApp.swift", "Resources/Fonts"))
    problems = tool.package_problems(without_infoplist)
    assert any("Resources/Info.plist" in problem and "exclude" in problem for problem in problems)

    info_as_resource = _package_manifest(
        excludes=("CercisApp.swift", "Resources/Fonts"),
        resources=(
            "Resources/Localizable.xcstrings",
            "Resources/Assets.xcassets",
            "Resources/Info.plist",
        ),
    )
    problems = tool.package_problems(info_as_resource)
    assert any("Resources/Info.plist" in problem and "resource" in problem for problem in problems)
    assert any("Resources/Info.plist" in problem and "exclude" in problem for problem in problems)

    app_not_excluded = _package_manifest(excludes=("Resources/Info.plist", "Resources/Fonts"))
    assert any("CercisApp.swift" in problem for problem in tool.package_problems(app_not_excluded))


def test_a_matching_catalogue_has_no_problems():
    tool = _tool()
    catalog = _catalog({lang: {"tab_today", "tab_watch"} for lang in ("en", "nl", "de", "fr")})
    assert tool.xcstrings_problems(catalog) == []
    assert tool.xcstrings_keysets(catalog)["nl"] == {"tab_today", "tab_watch"}


@pytest.mark.parametrize(
    "keys_by_language",
    [
        {
            "en": {"a_key", "b_key"},
            "nl": {"a_key"},
            "de": {"a_key", "b_key"},
            "fr": {"a_key", "b_key"},
        },
        {"en": {"a_key"}, "nl": {"a_key", "extra_key"}, "de": {"a_key"}, "fr": {"a_key"}},
        {"en": {"a_key"}, "nl": {"a_key"}, "de": {"a_key"}, "fr": set()},
    ],
)
def test_a_keyset_mismatch_between_languages_is_a_problem(keys_by_language):
    tool = _tool()
    problems = tool.xcstrings_problems(_catalog(keys_by_language))
    assert problems, keys_by_language


def test_swift_localization_keys_cover_the_used_patterns():
    tool = _tool()
    text = (
        'Text("tab_today")\n'
        'Text("English")\n'
        'let label = String(localized: "watch_find")\n'
        "var localizationKey: String {\n"
        "    switch self {\n"
        '    case .poweredOn: return "watch_bluetooth_on"\n'
        '    case .poweredOff: return "watch_bluetooth_powered_off"\n'
        "    }\n"
        "}\n"
        'let other = "not_a_localization_key"\n'
    )
    assert tool.swift_localization_keys(text) == {
        "tab_today",
        "watch_find",
        "watch_bluetooth_on",
        "watch_bluetooth_powered_off",
    }


def test_a_used_key_missing_from_the_catalogue_is_reported():
    tool = _tool()
    assert tool.missing_localization_keys({"tab_today", "gone_key"}, {"tab_today"}) == ["gone_key"]


def test_clean_swift_has_no_forbidden_hits(tmp_path):
    tool = _tool()
    page = tmp_path / "Clean.swift"
    page.write_text('import CoreBluetooth\nlet label = String(localized: "tab_today")\n')
    assert tool.forbidden_hits(page.read_text(encoding="utf-8")) == []


@pytest.mark.parametrize(
    "snippet,word",
    [
        ("import HealthKit", "HealthKit"),
        ("import UserNotifications", "UserNotifications"),
        ("import MusicKit", "MusicKit"),
        ("URLSession.shared.dataTask(with: url)", "URLSession"),
    ],
)
def test_a_forbidden_import_or_call_is_flagged(tmp_path, snippet, word):
    tool = _tool()
    page = tmp_path / "Bad.swift"
    page.write_text(snippet + "\n")
    assert tool.forbidden_hits(page.read_text(encoding="utf-8")) == [word]


def test_android_paths_are_found_in_an_injected_diff_list():
    tool = _tool()
    assert tool.android_paths(["ios/README.md", "docs/ios/STATUS.md"]) == []
    assert tool.android_paths(["ios/README.md", "android/app/build.gradle.kts"]) == [
        "android/app/build.gradle.kts"
    ]


def test_plist_problems_require_the_bluetooth_usage_description(tmp_path):
    tool = _tool()
    info_path = tmp_path / "Info.plist"
    privacy_path = tmp_path / "PrivacyInfo.xcprivacy"
    with info_path.open("wb") as handle:
        plistlib.dump({"NSBluetoothAlwaysUsageDescription": "Bluetooth"}, handle)
    with privacy_path.open("wb") as handle:
        plistlib.dump({"NSPrivacyTracking": False}, handle)
    with info_path.open("rb") as handle:
        info = plistlib.load(handle)
    with privacy_path.open("rb") as handle:
        privacy = plistlib.load(handle)
    assert tool.plist_problems(info, privacy) == []
    assert tool.plist_problems({}, privacy) == [
        "NSBluetoothAlwaysUsageDescription ontbreekt in Info.plist"
    ]
    assert tool.plist_problems(info, ["geen dict"]) != []
