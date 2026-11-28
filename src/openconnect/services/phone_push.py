"""The phone writes to your own server (v1.31.0, J3).

``POST /api/phone/push`` takes the app's open format (see :mod:`openconnect.formats.open_format`),
optionally gzip-compressed, and stores it with these rules:

- **An activity with the same id** is the phone's own copy, so the phone's version replaces the
  server's (a rename or a merge on the phone comes through).
- **An activity with another id that starts within 90 seconds** of one already here is the same
  training from another source (the server's own Garmin sync, an archive). It is never overwritten
  or doubled, exactly like ``openconnect import``.
- **A day** takes the phone's values for what the phone knows and keeps what only the server has
  (Garmin's HRV status, VO2max, blood pressure).
- **A night** is replaced by the phone's.

Nothing is deleted: an activity deleted on the phone stays on the server.
"""

from __future__ import annotations

import gzip
import io
import json
import zlib
from dataclasses import dataclass
from datetime import timedelta
from typing import Protocol

from openconnect.domain import Activity, DailySummary, SleepSummary
from openconnect.formats.open_format import OpenData, OpenFormatError, read_open_format
from openconnect.services.archive import NEAR_SECONDS

MAX_BODY_BYTES = 25 * 1024 * 1024
MAX_UNPACKED_BYTES = 200 * 1024 * 1024


class PushStore(Protocol):
    def get_activity(self, activity_id: str, include_track: bool = True) -> Activity | None: ...

    def list_activities(self, *args, **kwargs) -> list[Activity]: ...

    def upsert_activity(self, a: Activity) -> None: ...

    def get_daily(self, day) -> DailySummary | None: ...

    def upsert_daily(self, d: DailySummary) -> None: ...

    def upsert_sleep(self, s: SleepSummary) -> None: ...


class PushTooLarge(OpenFormatError):
    """The body, or what it unpacks to, is over the limit."""


@dataclass
class PushReport:
    new: int = 0
    updated: int = 0
    already_there: int = 0
    days: int = 0
    nights: int = 0

    def as_dict(self) -> dict:
        return {
            "activities": {
                "new": self.new,
                "updated": self.updated,
                "already_there": self.already_there,
            },
            "days": self.days,
            "nights": self.nights,
        }


def decode_body(raw: bytes, content_encoding: str | None) -> dict:
    """The JSON object in ``raw``, unpacked first when the phone sent it with gzip."""
    data = raw
    if (content_encoding or "").strip().lower() == "gzip" or raw[:2] == b"\x1f\x8b":
        try:
            with gzip.GzipFile(fileobj=io.BytesIO(raw)) as f:
                data = f.read(MAX_UNPACKED_BYTES + 1)
        except (OSError, EOFError, zlib.error) as exc:
            raise OpenFormatError("the body says gzip but is not") from exc
        if len(data) > MAX_UNPACKED_BYTES:
            raise PushTooLarge(f"unpacked the body is over {MAX_UNPACKED_BYTES // 2**20} MB")
    try:
        return json.loads(data)
    except (UnicodeDecodeError, ValueError) as exc:
        raise OpenFormatError("the body is not JSON") from exc


def _near_other(repo: PushStore, a: Activity) -> bool:
    near = repo.list_activities(
        start=a.start_time - timedelta(seconds=NEAR_SECONDS),
        end=a.start_time + timedelta(seconds=NEAR_SECONDS + 1),
        limit=5,
    )
    return any(other.id != a.id for other in near)


def apply_push(data: OpenData, repo: PushStore) -> PushReport:
    report = PushReport()
    for a in data.activities:
        if repo.get_activity(a.id, include_track=False) is not None:
            repo.upsert_activity(a)
            report.updated += 1
        elif _near_other(repo, a):
            report.already_there += 1
        else:
            repo.upsert_activity(a)
            report.new += 1
    for values in data.days:
        existing = repo.get_daily(values.day.date)
        # The validated values, not the raw JSON ones, so the stored day has the right types.
        known = {name: getattr(values.day, name) for name in values.known}
        day = existing.model_copy(update=known) if existing else values.day
        repo.upsert_daily(day)
        report.days += 1
    for night in data.nights:
        repo.upsert_sleep(night)
        report.nights += 1
    return report


def push(raw: bytes, content_encoding: str | None, repo: PushStore) -> PushReport:
    """Decodes, checks the whole file, then stores it. A damaged record stores nothing."""
    return apply_push(read_open_format(decode_body(raw, content_encoding)), repo)
