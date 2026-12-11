"""The sync-log sources have one spelling, pinned on both sides.

The log itself lives only on the phone: ``SyncLog`` in the Android core module writes it as
text lines, and the Python server never mirrors that list (the entries only travel as plain
text in a diagnostics report). So there is no second implementation to keep in step; what this
test pins is the contract that must not silently change underneath stored logs and reports:
the exact source strings in ``SyncLog.kt``, read here the same way other tests read the
Android build file. v2.4.1 added ``garmin-ble-presence`` for the run Android scheduled because
the watch came near; renaming any of these would orphan lines already stored on phones.
"""

import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SYNCLOG = ROOT / "android/core/src/main/kotlin/nl/tufein/openconnect/core/SyncLog.kt"

EXPECTED = {
    "SOURCE_USB": "usb",
    "SOURCE_FOLDER": "folder",
    "SOURCE_BLE": "garmin-ble",
    "SOURCE_PRESENCE": "garmin-ble-presence",
    "SOURCE_ACCOUNT": "garmin-account",
    "SOURCE_OURA": "oura",
    "SOURCE_WHOOP": "whoop",
    "SOURCE_HUME": "hume",
    "SOURCE_HEALTH": "healthconnect",
    "SOURCE_ARCHIVE": "archive",
}


def _sources() -> dict[str, str]:
    text = SYNCLOG.read_text(encoding="utf-8")
    return dict(re.findall(r'const val (SOURCE_\w+) = "([^"]+)"', text))


def test_the_sync_log_sources_are_pinned_on_the_android_side():
    assert _sources() == EXPECTED


def test_the_presence_source_is_the_one_the_presence_run_logs():
    # The worker the presence event schedules logs SOURCE_PRESENCE (SyncLog.kt); the periodic
    # Bluetooth job logs SOURCE_BLE. The settings screen names both, so neither string is dead.
    settings = (
        ROOT / "android/app/src/main/kotlin/nl/tufein/openconnect/ui/SettingsScreen.kt"
    ).read_text(encoding="utf-8")
    assert "SyncLog.SOURCE_PRESENCE" in settings
    assert "SyncLog.SOURCE_BLE" in settings
