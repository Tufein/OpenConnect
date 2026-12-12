from __future__ import annotations

import contextlib
import json
import zlib
from collections.abc import Callable
from datetime import UTC, date, datetime, time, timedelta

from openconnect.domain import (
    Activity,
    BodyComposition,
    DailySummary,
    GeneratedReport,
    SleepSummary,
    Sport,
    TrackPoint,
)
from openconnect.storage.db import Database

_TRACK_FIELDS = ("time", "lat", "lon", "ele", "hr", "cadence", "power", "distance_m")


def _encode_track(track: list[TrackPoint]) -> bytes | None:
    if not track:
        return None
    rows = [
        [p.time.isoformat(), p.lat, p.lon, p.ele, p.hr, p.cadence, p.power, p.distance_m]
        for p in track
    ]
    return zlib.compress(json.dumps(rows, separators=(",", ":")).encode())


def _decode_track(blob: bytes | None) -> list[TrackPoint]:
    if not blob:
        return []
    rows = json.loads(zlib.decompress(blob))
    return [TrackPoint(**dict(zip(_TRACK_FIELDS, row, strict=True))) for row in rows]


def _activity_from_row(row, include_track: bool) -> Activity:
    return Activity(
        id=row["id"],
        source=row["source"],
        external_id=row["external_id"],
        name=row["name"],
        sport=Sport(row["sport"]),
        start_time=datetime.fromisoformat(row["start_time"]),
        duration_s=row["duration_s"],
        distance_m=row["distance_m"],
        elevation_gain_m=row["elevation_gain_m"],
        avg_hr=row["avg_hr"],
        max_hr=row["max_hr"],
        calories=row["calories"],
        device_name=row["device_name"],
        track=_decode_track(row["track"]) if include_track else [],
    )


_LIST_COLUMNS = (
    "id, source, external_id, name, sport, start_time, duration_s, distance_m, "
    "elevation_gain_m, avg_hr, max_hr, calories, device_name"
)


class Repository:
    def __init__(self, db: Database) -> None:
        self.db = db
        # v1.31.0 (K4): told about each activity that was not here before, after it is stored.
        self.on_new_activity: Callable[[Activity], None] | None = None

    # ---- activities

    def upsert_activity(self, a: Activity) -> None:
        with self.db.transaction() as conn:
            existed = (
                self.on_new_activity is not None
                and conn.execute("SELECT 1 FROM activities WHERE id = ?", (a.id,)).fetchone()
                is not None
            )
            conn.execute(
                """INSERT INTO activities (id, source, external_id, name, sport, start_time,
                       duration_s, distance_m, elevation_gain_m, avg_hr, max_hr, calories,
                       device_name, track)
                   VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                   ON CONFLICT(id) DO UPDATE SET
                       source=excluded.source, external_id=excluded.external_id,
                       name=excluded.name, sport=excluded.sport, start_time=excluded.start_time,
                       duration_s=excluded.duration_s, distance_m=excluded.distance_m,
                       elevation_gain_m=excluded.elevation_gain_m, avg_hr=excluded.avg_hr,
                       max_hr=excluded.max_hr, calories=excluded.calories,
                       device_name=excluded.device_name, track=excluded.track""",
                (
                    a.id, a.source, a.external_id, a.name, a.sport.value,
                    a.start_time.isoformat(), a.duration_s, a.distance_m, a.elevation_gain_m,
                    a.avg_hr, a.max_hr, a.calories, a.device_name, _encode_track(a.track),
                ),
            )  # fmt: skip
        if self.on_new_activity is not None and not existed:
            # A listener must never undo or fail a store.
            with contextlib.suppress(Exception):
                self.on_new_activity(a)

    def get_activity(self, activity_id: str, include_track: bool = True) -> Activity | None:
        with self.db.transaction() as conn:
            row = conn.execute("SELECT * FROM activities WHERE id = ?", (activity_id,)).fetchone()
        return _activity_from_row(row, include_track) if row else None

    @staticmethod
    def _filters(sport: Sport | None, start: datetime | None, end: datetime | None):
        clauses, params = [], []
        if sport:
            clauses.append("sport = ?")
            params.append(sport.value)
        if start:
            clauses.append("start_time >= ?")
            params.append(start.isoformat())
        if end:
            clauses.append("start_time < ?")
            params.append(end.isoformat())
        where = (" WHERE " + " AND ".join(clauses)) if clauses else ""
        return where, params

    def list_activities(
        self,
        sport: Sport | None = None,
        start: datetime | None = None,
        end: datetime | None = None,
        limit: int = 50,
        offset: int = 0,
        include_track: bool = False,
    ) -> list[Activity]:
        where, params = self._filters(sport, start, end)
        columns = "*" if include_track else _LIST_COLUMNS
        with self.db.transaction() as conn:
            rows = conn.execute(
                f"SELECT {columns} FROM activities{where} "
                "ORDER BY start_time DESC LIMIT ? OFFSET ?",
                [*params, limit, offset],
            ).fetchall()
        return [_activity_from_row(r, include_track) for r in rows]

    def count_activities(
        self,
        sport: Sport | None = None,
        start: datetime | None = None,
        end: datetime | None = None,
    ) -> int:
        where, params = self._filters(sport, start, end)
        with self.db.transaction() as conn:
            return conn.execute(f"SELECT COUNT(*) FROM activities{where}", params).fetchone()[0]

    def delete_activity(self, activity_id: str) -> bool:
        with self.db.transaction() as conn:
            cur = conn.execute("DELETE FROM activities WHERE id = ?", (activity_id,))
            return cur.rowcount > 0

    def list_devices(self) -> list[dict]:
        with self.db.transaction() as conn:
            rows = conn.execute(
                "SELECT device_name AS name, COUNT(*) AS activities, MAX(start_time) AS last_used "
                "FROM activities WHERE device_name IS NOT NULL AND device_name != '' "
                "GROUP BY device_name ORDER BY activities DESC, last_used DESC"
            ).fetchall()
        return [dict(r) for r in rows]

    # ---- daily health

    def upsert_daily(self, d: DailySummary) -> None:
        with self.db.transaction() as conn:
            conn.execute(
                "INSERT INTO daily_summaries (date, data) VALUES (?, ?) "
                "ON CONFLICT(date) DO UPDATE SET data = excluded.data",
                (d.date.isoformat(), d.model_dump_json()),
            )

    def get_daily(self, day: date) -> DailySummary | None:
        with self.db.transaction() as conn:
            row = conn.execute(
                "SELECT data FROM daily_summaries WHERE date = ?", (day.isoformat(),)
            ).fetchone()
        return DailySummary.model_validate_json(row["data"]) if row else None

    def list_daily(self, start: date, end: date) -> list[DailySummary]:
        """Inclusive date range, ascending."""
        with self.db.transaction() as conn:
            rows = conn.execute(
                "SELECT data FROM daily_summaries WHERE date >= ? AND date <= ? ORDER BY date",
                (start.isoformat(), end.isoformat()),
            ).fetchall()
        return [DailySummary.model_validate_json(r["data"]) for r in rows]

    def upsert_sleep(self, s: SleepSummary) -> None:
        with self.db.transaction() as conn:
            conn.execute(
                "INSERT INTO sleep_summaries (date, data) VALUES (?, ?) "
                "ON CONFLICT(date) DO UPDATE SET data = excluded.data",
                (s.date.isoformat(), s.model_dump_json()),
            )

    def list_sleep(self, start: date, end: date) -> list[SleepSummary]:
        with self.db.transaction() as conn:
            rows = conn.execute(
                "SELECT data FROM sleep_summaries WHERE date >= ? AND date <= ? ORDER BY date",
                (start.isoformat(), end.isoformat()),
            ).fetchall()
        return [SleepSummary.model_validate_json(r["data"]) for r in rows]

    # ---- body composition

    def upsert_body_composition(self, b: BodyComposition) -> None:
        with self.db.transaction() as conn:
            conn.execute(
                "INSERT INTO body_compositions (measured_at, data) VALUES (?, ?) "
                "ON CONFLICT(measured_at) DO UPDATE SET data = excluded.data",
                (b.measured_at.isoformat(), b.model_dump_json()),
            )

    def list_body_compositions(self, start: date, end: date) -> list[BodyComposition]:
        """Inclusive date range, oldest first."""
        lo = datetime.combine(start, time.min, UTC).isoformat()
        hi = datetime.combine(end + timedelta(days=1), time.min, UTC).isoformat()
        with self.db.transaction() as conn:
            rows = conn.execute(
                "SELECT data FROM body_compositions "
                "WHERE measured_at >= ? AND measured_at < ? ORDER BY measured_at",
                (lo, hi),
            ).fetchall()
        return [BodyComposition.model_validate_json(r["data"]) for r in rows]

    def latest_body_composition(self) -> BodyComposition | None:
        with self.db.transaction() as conn:
            row = conn.execute(
                "SELECT data FROM body_compositions ORDER BY measured_at DESC LIMIT 1"
            ).fetchone()
        return BodyComposition.model_validate_json(row["data"]) if row else None

    # ---- per-day time series

    def upsert_series(self, day: date, kind: str, values: dict[str, float]) -> None:
        with self.db.transaction() as conn:
            conn.execute(
                "INSERT INTO day_series (date, kind, data) VALUES (?, ?, ?) "
                "ON CONFLICT(date, kind) DO UPDATE SET data = excluded.data",
                (day.isoformat(), kind, json.dumps(values)),
            )

    def get_series(self, day: date) -> dict[str, dict[str, float]]:
        """Offset->value series for one day, keyed by kind."""
        with self.db.transaction() as conn:
            rows = conn.execute(
                "SELECT kind, data FROM day_series WHERE date = ? ORDER BY kind", (day.isoformat(),)
            ).fetchall()
        return {r["kind"]: json.loads(r["data"]) for r in rows}

    def latest_series_date(self) -> date | None:
        with self.db.transaction() as conn:
            row = conn.execute("SELECT MAX(date) AS day FROM day_series").fetchone()
        return date.fromisoformat(row["day"]) if row and row["day"] else None

    # ---- reports

    def save_report(self, report: GeneratedReport) -> GeneratedReport:
        with self.db.transaction() as conn:
            cur = conn.execute(
                "INSERT INTO reports "
                "(kind, subject, text, provider, model, facts_hash, created_at) "
                "VALUES (?,?,?,?,?,?,?)",
                (report.kind, report.subject, report.text, report.provider, report.model,
                 report.facts_hash, report.created_at.isoformat()),
            )  # fmt: skip
            return report.model_copy(update={"id": cur.lastrowid})

    def get_report(self, kind: str, subject: str) -> GeneratedReport | None:
        with self.db.transaction() as conn:
            row = conn.execute(
                "SELECT * FROM reports WHERE kind = ? AND subject = ? "
                "ORDER BY created_at DESC, id DESC LIMIT 1",
                (kind, subject),
            ).fetchone()
        if not row:
            return None
        return GeneratedReport(
            id=row["id"],
            kind=row["kind"],
            subject=row["subject"],
            text=row["text"],
            provider=row["provider"],
            model=row["model"],
            facts_hash=row["facts_hash"],
            created_at=datetime.fromisoformat(row["created_at"]),
        )

    # ---- tokens and key/value state

    def save_tokens(self, provider: str, tokens: dict) -> None:
        with self.db.transaction() as conn:
            conn.execute(
                "INSERT INTO oauth_tokens (provider, data) VALUES (?, ?) "
                "ON CONFLICT(provider) DO UPDATE SET data = excluded.data",
                (provider, json.dumps(tokens)),
            )

    def get_tokens(self, provider: str) -> dict | None:
        with self.db.transaction() as conn:
            row = conn.execute(
                "SELECT data FROM oauth_tokens WHERE provider = ?", (provider,)
            ).fetchone()
        return json.loads(row["data"]) if row else None

    def delete_tokens(self, provider: str) -> None:
        with self.db.transaction() as conn:
            conn.execute("DELETE FROM oauth_tokens WHERE provider = ?", (provider,))

    def get_state(self, key: str) -> str | None:
        with self.db.transaction() as conn:
            row = conn.execute("SELECT value FROM state WHERE key = ?", (key,)).fetchone()
        return row["value"] if row else None

    def set_state(self, key: str, value: str) -> None:
        with self.db.transaction() as conn:
            conn.execute(
                "INSERT INTO state (key, value) VALUES (?, ?) "
                "ON CONFLICT(key) DO UPDATE SET value = excluded.value",
                (key, value),
            )

    def delete_state(self, key: str) -> None:
        with self.db.transaction() as conn:
            conn.execute("DELETE FROM state WHERE key = ?", (key,))

    def state_with_prefix(self, prefix: str) -> dict[str, str]:
        """Every state entry whose key starts with [prefix] (a literal text, not a LIKE pattern)."""
        with self.db.transaction() as conn:
            rows = conn.execute(
                "SELECT key, value FROM state WHERE substr(key, 1, ?) = ?", (len(prefix), prefix)
            ).fetchall()
        return {row["key"]: row["value"] for row in rows}

    # ---- sync relay (M2 PR-B): opaque envelopes and slots, never opened here

    def sync_sender_pubkey(self, workspace_id: str, sender_id: str) -> bytes | None:
        with self.db.transaction() as conn:
            row = conn.execute(
                "SELECT pubkey FROM sync_senders WHERE workspace_id = ? AND sender_id = ?",
                (workspace_id, sender_id),
            ).fetchone()
        return bytes(row["pubkey"]) if row else None

    def register_sync_sender(self, workspace_id: str, sender_id: str, pubkey: bytes) -> str:
        """``created`` | ``same`` (idempotent) | ``different`` (never overwritten)."""
        with self.db.transaction() as conn:
            row = conn.execute(
                "SELECT pubkey FROM sync_senders WHERE workspace_id = ? AND sender_id = ?",
                (workspace_id, sender_id),
            ).fetchone()
            if row is not None:
                return "same" if bytes(row["pubkey"]) == pubkey else "different"
            conn.execute(
                "INSERT INTO sync_senders (workspace_id, sender_id, pubkey) VALUES (?, ?, ?)",
                (workspace_id, sender_id, pubkey),
            )
            return "created"

    def _sync_max_epoch(self, conn, workspace_id: str) -> int:
        row = conn.execute(
            "SELECT MAX(epoch) AS m FROM sync_envelopes WHERE workspace_id = ? "
            "UNION ALL "
            "SELECT MAX(epoch) AS m FROM sync_slots WHERE workspace_id = ?",
            (workspace_id, workspace_id),
        ).fetchall()
        return max((r["m"] or 0) for r in row)

    def store_sync_envelope(
        self,
        workspace_id: str,
        message_id: str,
        sender_id: str,
        epoch: int,
        envelope: bytes,
        received_at: str,
    ) -> tuple[str, int]:
        """Atomic rollback-then-duplicate-then-insert, in one transaction.

        Returns ``(created, seq)``, ``(duplicate, existing_seq)`` or
        ``(rollback, highest_epoch_seen)``. Dedupe is on ``message_id`` alone:
        the first stored bytes win, whatever a retry carries.
        """
        with self.db.transaction() as conn:
            highest = self._sync_max_epoch(conn, workspace_id)
            if epoch < highest:
                return "rollback", highest
            row = conn.execute(
                "SELECT seq FROM sync_envelopes WHERE workspace_id = ? AND message_id = ?",
                (workspace_id, message_id),
            ).fetchone()
            if row is not None:
                return "duplicate", row["seq"]
            cur = conn.execute(
                "INSERT INTO sync_envelopes "
                "(workspace_id, message_id, sender_id, epoch, envelope, received_at) "
                "VALUES (?, ?, ?, ?, ?, ?)",
                (workspace_id, message_id, sender_id, epoch, envelope, received_at),
            )
            return "created", cur.lastrowid

    def list_sync_envelopes(self, workspace_id: str, after: int, limit: int) -> list[dict]:
        with self.db.transaction() as conn:
            rows = conn.execute(
                "SELECT seq, epoch, sender_id, message_id, envelope FROM sync_envelopes "
                "WHERE workspace_id = ? AND seq > ? ORDER BY seq ASC LIMIT ?",
                (workspace_id, after, limit),
            ).fetchall()
        return [
            {
                "seq": r["seq"],
                "epoch": r["epoch"],
                "sender_id": r["sender_id"],
                "message_id": r["message_id"],
                "envelope": bytes(r["envelope"]),
            }
            for r in rows
        ]

    def store_sync_slot(
        self,
        workspace_id: str,
        recipient_id: str,
        epoch: int,
        sender_id: str,
        slot: bytes,
    ) -> str:
        """``created`` | ``same`` (idempotent) | ``different`` (never overwritten)."""
        with self.db.transaction() as conn:
            row = conn.execute(
                "SELECT slot FROM sync_slots "
                "WHERE workspace_id = ? AND recipient_id = ? AND epoch = ?",
                (workspace_id, recipient_id, epoch),
            ).fetchone()
            if row is not None:
                return "same" if bytes(row["slot"]) == slot else "different"
            conn.execute(
                "INSERT INTO sync_slots (workspace_id, recipient_id, epoch, sender_id, slot) "
                "VALUES (?, ?, ?, ?, ?)",
                (workspace_id, recipient_id, epoch, sender_id, slot),
            )
            return "created"

    def list_sync_slots(self, workspace_id: str, epoch: int) -> list[dict]:
        with self.db.transaction() as conn:
            rows = conn.execute(
                "SELECT recipient_id, epoch, slot FROM sync_slots "
                "WHERE workspace_id = ? AND epoch = ? ORDER BY recipient_id",
                (workspace_id, epoch),
            ).fetchall()
        return [
            {"recipient_id": r["recipient_id"], "epoch": r["epoch"], "slot": bytes(r["slot"])}
            for r in rows
        ]
