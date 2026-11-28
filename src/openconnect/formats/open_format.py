"""The app's open format (docs/OPEN-FORMAT.md) as the server reads it (v1.31.0, J3).

The phone sends its new activities, days and nights in exactly the file layout it writes for a
backup: ``{"format": "openconnect-backup", "version": 1, "createdAt": ..., "activities": [...],
"daily": [...], "sleep": [...]}``. Only those three lists are read here; the others (body, water,
samples, rings, what the person wrote) stay on the phone. Unknown keys are ignored, so a newer app
that adds a field still works with this server. A newer *version* is refused, because then a key
may have changed meaning.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from datetime import datetime
from typing import Any

from pydantic import ValidationError

from openconnect.domain import Activity, DailySummary, SleepSummary, Sport, TrackPoint

FORMAT = "openconnect-backup"
VERSION = 1

# The app's key for each daily value, and the server's field for it.
DAILY_FIELDS = {
    "steps": "steps",
    "stepsGoal": "steps_goal",
    "distanceM": "distance_m",
    "activeKcal": "active_kcal",
    "floorsClimbed": "floors_climbed",
    "moderateIntensityMin": "moderate_intensity_min",
    "vigorousIntensityMin": "vigorous_intensity_min",
    "restingHr": "resting_hr",
    "minHr": "min_hr",
    "maxHr": "max_hr",
    "avgStress": "avg_stress",
    "maxStress": "max_stress",
    "bodyBatteryHigh": "body_battery_high",
    "bodyBatteryLow": "body_battery_low",
    "hrvMs": "hrv_last_night_ms",
    "spo2Avg": "spo2_avg_pct",
    "spo2Min": "spo2_min_pct",
    "respirationAvg": "respiration_avg_brpm",
}

SLEEP_FIELDS = {
    "durationS": "duration_s",
    "deepS": "deep_s",
    "lightS": "light_s",
    "remS": "rem_s",
    "awakeS": "awake_s",
    "score": "score",
}

_SPORTS = {s.value for s in Sport}


class OpenFormatError(ValueError):
    """The file is not the app's open format, or a record in it is damaged."""


@dataclass
class DayValues:
    """One day from the phone: only the values it knows, so the server keeps what only it has."""

    day: DailySummary
    known: dict[str, Any] = field(default_factory=dict)


@dataclass
class OpenData:
    created_at: datetime
    activities: list[Activity] = field(default_factory=list)
    days: list[DayValues] = field(default_factory=list)
    nights: list[SleepSummary] = field(default_factory=list)


def _list(root: dict, key: str) -> list:
    value = root.get(key)
    if value is None:
        return []
    if not isinstance(value, list):
        raise OpenFormatError(f"'{key}' must be a list")
    return value


def _point(row: Any) -> TrackPoint:
    if not isinstance(row, list) or not row:
        raise OpenFormatError("a track point must be a list starting with its time")
    values = (list(row) + [None] * 8)[:8]
    t, lat, lon, ele, hr, cadence, power, distance = values
    return TrackPoint(
        time=t,
        lat=lat,
        lon=lon,
        ele=ele,
        hr=None if hr is None else round(hr),
        cadence=None if cadence is None else round(cadence),
        power=None if power is None else round(power),
        distance_m=distance,
    )


def _activity(o: Any) -> Activity:
    if not isinstance(o, dict):
        raise OpenFormatError("an activity must be an object")
    sport = o.get("sport") or "other"
    return Activity(
        id=o["id"],
        source=o.get("source") or "phone",
        external_id=o.get("externalId"),
        name=o.get("name") or "",
        sport=Sport(sport) if sport in _SPORTS else Sport.OTHER,
        start_time=o["startTime"],
        duration_s=o.get("durationS") or 0.0,
        distance_m=o.get("distanceM") or 0.0,
        elevation_gain_m=o.get("elevationGainM") or 0.0,
        avg_hr=o.get("avgHr"),
        max_hr=o.get("maxHr"),
        calories=o.get("calories"),
        device_name=o.get("deviceName"),
        track=[_point(p) for p in o.get("track") or []],
    )


def _day(o: Any) -> DayValues:
    if not isinstance(o, dict):
        raise OpenFormatError("a day must be an object")
    known = {name: o[key] for key, name in DAILY_FIELDS.items() if o.get(key) is not None}
    return DayValues(day=DailySummary(date=o["date"], **known), known=known)


def _night(o: Any) -> SleepSummary:
    if not isinstance(o, dict):
        raise OpenFormatError("a night must be an object")
    values = {name: o[key] for key, name in SLEEP_FIELDS.items() if o.get(key) is not None}
    return SleepSummary(date=o["date"], **values)


def read_open_format(root: Any) -> OpenData:
    """Reads and checks the whole file first, so a damaged record means nothing is stored."""
    if not isinstance(root, dict) or root.get("format") != FORMAT:
        raise OpenFormatError("this is not the app's open format")
    version = root.get("version")
    if not isinstance(version, int):
        raise OpenFormatError("the file has no version")
    if version > VERSION:
        raise OpenFormatError(
            f"the file is version {version}; this server reads up to version {VERSION}, "
            "update the server"
        )
    try:
        created = datetime.fromisoformat(str(root.get("createdAt")).replace("Z", "+00:00"))
    except ValueError as exc:
        raise OpenFormatError("the file has no readable date") from exc
    out = OpenData(created_at=created)
    for key, read, target in (
        ("activities", _activity, out.activities),
        ("daily", _day, out.days),
        ("sleep", _night, out.nights),
    ):
        for i, record in enumerate(_list(root, key)):
            try:
                target.append(read(record))
            except OpenFormatError as exc:
                raise OpenFormatError(f"{key}[{i}]: {exc}") from exc
            except (KeyError, TypeError, ValueError, ValidationError) as exc:
                raise OpenFormatError(f"{key}[{i}] is damaged ({type(exc).__name__})") from exc
    return out
