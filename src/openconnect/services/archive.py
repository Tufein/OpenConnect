"""Import a whole export archive with the app's rules (J2, v1.30.0).

``openconnect import export.zip`` reads a Garmin Connect export, a Strava export or Cercis' own
*Export everything* ZIP and stores every activity in it, the way the phone app does
(``ArchiveImport.kt``):

- a ZIP, also a ZIP inside a ZIP (Garmin keeps the watch's FIT files in ``UploadedFiles_*.zip``),
  up to three deep;
- a gzip member (Strava writes ``activities/123.fit.gz``);
- FIT, GPX and TCX files, recognised by their content first and their name second.

**What is already there stays as it is.** An activity is already there when its id exists, or
when another activity (stored, or earlier in this archive) starts within ``NEAR_SECONDS`` of it:
ids differ between sources, start times do not. Those are never overwritten, so importing the
same archive twice adds nothing.

Everything else (CSV, JSON, photos, routes, a ``.ocbak`` backup) is skipped and counted. A broken
file is a failure with its name and a reason, and the rest carries on. The limits stop a ZIP
bomb: one file may not be larger than ``Limits.max_file_bytes`` after unpacking, and the walk
stops after ``max_total_bytes`` or ``max_entries``. Nothing is written to disk, so a member
called ``../../x`` is only a label.
"""

from __future__ import annotations

import gzip
import io
import zipfile
import zlib
from dataclasses import dataclass, field
from datetime import datetime, timedelta
from typing import IO, Protocol

from openconnect.domain import Activity
from openconnect.formats import FormatError, detect_format, import_activity

NEAR_SECONDS = 90
MAX_FAILURES_KEPT = 20
_UNPACK_ERRORS = (
    zipfile.BadZipFile,
    OSError,
    EOFError,
    zlib.error,
    RuntimeError,
    NotImplementedError,
)


class ActivityStore(Protocol):
    def get_activity(self, activity_id: str, include_track: bool = True) -> Activity | None: ...

    def list_activities(
        self,
        sport=None,
        start: datetime | None = None,
        end: datetime | None = None,
        limit: int = 50,
        offset: int = 0,
        include_track: bool = False,
    ) -> list[Activity]: ...

    def upsert_activity(self, a: Activity) -> None: ...


@dataclass(frozen=True)
class Limits:
    max_file_bytes: int = 25 * 1024 * 1024
    max_total_bytes: int = 16 * 1024 * 1024 * 1024
    max_entries: int = 500_000
    max_depth: int = 3


@dataclass
class ArchiveReport:
    entries: int = 0
    imported: int = 0
    already_there: int = 0
    skipped: int = 0
    failures: list[tuple[str, str]] = field(default_factory=list)
    failure_count: int = 0
    first: datetime | None = None
    last: datetime | None = None
    backup_inside: bool = False
    stopped: str | None = None

    def fail(self, name: str, reason: str) -> None:
        self.failure_count += 1
        if len(self.failures) < MAX_FAILURES_KEPT:
            self.failures.append((name, reason))

    def summary(self) -> str:
        lines = [
            f"files looked at: {self.entries}",
            f"new: {self.imported}",
            f"already there: {self.already_there}",
            f"skipped (not activities): {self.skipped}",
            f"failed: {self.failure_count}",
        ]
        if self.first and self.last:
            lines.append(f"period: {self.first.date()} to {self.last.date()}")
        if self.backup_inside:
            lines.append("a Cercis backup (.ocbak) was inside; restore it in the app")
        if self.stopped:
            lines.append(f"stopped: {self.stopped}")
        lines += [f"- {name}: {reason}" for name, reason in self.failures]
        return "\n".join(lines)


class _Stop(Exception):
    pass


def is_zip(data: bytes) -> bool:
    return len(data) >= 4 and data[:2] == b"PK" and data[2] in (3, 5) and data[3] in (4, 6)


class _Prefixed(io.RawIOBase):
    """A stream with the bytes that were already read put back in front."""

    def __init__(self, head: bytes, stream: IO[bytes]) -> None:
        self.head = head
        self.stream = stream

    def readable(self) -> bool:
        return True

    def readinto(self, buffer) -> int:
        if self.head:
            n = min(len(buffer), len(self.head))
            buffer[:n] = self.head[:n]
            self.head = self.head[n:]
            return n
        chunk = self.stream.read(len(buffer))
        buffer[: len(chunk)] = chunk
        return len(chunk)


class _Run:
    def __init__(self, repo: ActivityStore, limits: Limits) -> None:
        self.repo = repo
        self.limits = limits
        self.report = ArchiveReport()
        self.total = 0
        self.pending: list[float] = []  # start times (epoch seconds) this archive brought in

    def leaf(self) -> None:
        if self.report.entries >= self.limits.max_entries:
            raise _Stop("too many files")
        self.report.entries += 1

    def read(self, stream: IO[bytes], name: str) -> bytes | None:
        """At most ``max_file_bytes``; None (and a failure) when the file is larger."""
        data = stream.read(self.limits.max_file_bytes + 1)
        self.total += len(data)
        if self.total > self.limits.max_total_bytes:
            raise _Stop("too large")
        if len(data) > self.limits.max_file_bytes:
            megabytes = self.limits.max_file_bytes // (1024 * 1024)
            self.report.fail(name, f"larger than {megabytes} MB")
            return None
        return data

    def already_there(self, a: Activity) -> bool:
        if self.repo.get_activity(a.id, include_track=False) is not None:
            return True
        sec = a.start_time.timestamp()
        if any(abs(sec - other) <= NEAR_SECONDS for other in self.pending):
            return True
        near = self.repo.list_activities(
            start=a.start_time - timedelta(seconds=NEAR_SECONDS),
            end=a.start_time + timedelta(seconds=NEAR_SECONDS + 1),
            limit=1,
        )
        return bool(near)

    def walk_zip(self, source: IO[bytes], depth: int, label: str) -> None:
        if depth > self.limits.max_depth:
            self.report.fail(label, f"more than {self.limits.max_depth} ZIPs inside each other")
            return
        try:
            archive = zipfile.ZipFile(source)
        except (zipfile.BadZipFile, OSError) as exc:
            self.report.fail(label, f"not a readable ZIP ({exc})")
            return
        with archive:
            for info in archive.infolist():
                if info.is_dir():
                    continue
                try:
                    with archive.open(info) as member:
                        self.dispatch(member, info.filename, depth)
                except _Stop:
                    raise
                except _UNPACK_ERRORS as exc:
                    self.report.fail(info.filename, f"could not be unpacked ({exc})")

    def dispatch(self, stream: IO[bytes], name: str, depth: int, gzipped: bool = False) -> None:
        lower = name.lower()
        head = stream.read(4)
        # Buffered, so that read(n) gives n bytes unless the file ends; a raw read may give fewer.
        rest = io.BufferedReader(_Prefixed(head, stream))
        if is_zip(head):
            # A ZIP member can seek; one that came out of a gzip cannot, so that is read first.
            if not gzipped and stream.seekable():
                stream.seek(0)
                self.walk_zip(stream, depth + 1, name)
            else:
                self.walk_zip(io.BytesIO(rest.read()), depth + 1, name)
            return
        if lower.endswith(".ocbak"):
            self.leaf()
            self.report.backup_inside = True
            return
        if head[:2] == b"\x1f\x8b":
            if gzipped:
                # No export puts a gzip in a gzip; such a file is refused, not unpacked without end.
                self.leaf()
                self.report.fail(name, "a gzip inside a gzip")
                return
            inner_name = name[:-3] if lower.endswith(".gz") else name
            try:
                with gzip.GzipFile(fileobj=rest) as unpacked:
                    self.dispatch(unpacked, inner_name, depth, gzipped=True)
            except (OSError, EOFError, zlib.error) as exc:
                self.report.fail(name, f"broken gzip ({exc})")
            return
        self.leaf()
        data = self.read(rest, name)
        if data is None:
            return
        try:
            detect_format(data, name)
        except FormatError:
            self.report.skipped += 1
            return
        self.activity(data, name)

    def activity(self, data: bytes, name: str) -> None:
        try:
            a = import_activity(data, name.rsplit("/", 1)[-1])
        except FormatError as exc:
            self.report.fail(name, str(exc))
            return
        except Exception as exc:  # a parser bug must not end the import of ten years of training
            self.report.fail(name, f"not readable ({type(exc).__name__})")
            return
        if self.already_there(a):
            self.report.already_there += 1
            return
        self.repo.upsert_activity(a)
        self.pending.append(a.start_time.timestamp())
        r = self.report
        r.imported += 1
        r.first = a.start_time if r.first is None else min(r.first, a.start_time)
        r.last = a.start_time if r.last is None else max(r.last, a.start_time)


def import_archive(
    source: IO[bytes], repo: ActivityStore, limits: Limits | None = None
) -> ArchiveReport:
    """Walks the archive in ``source`` (a seekable binary file) and stores what is new."""
    run = _Run(repo, limits or Limits())
    try:
        run.walk_zip(source, 1, getattr(source, "name", "archive"))
    except _Stop as stop:
        run.report.stopped = str(stop)
    return run.report
