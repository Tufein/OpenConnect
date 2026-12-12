from __future__ import annotations

import sqlite3
import threading
from collections.abc import Iterator
from contextlib import contextmanager
from pathlib import Path

SCHEMA = """
CREATE TABLE IF NOT EXISTS activities (
    id TEXT PRIMARY KEY,
    source TEXT NOT NULL,
    external_id TEXT,
    name TEXT NOT NULL,
    sport TEXT NOT NULL,
    start_time TEXT NOT NULL,
    duration_s REAL NOT NULL,
    distance_m REAL NOT NULL,
    elevation_gain_m REAL NOT NULL,
    avg_hr INTEGER,
    max_hr INTEGER,
    calories INTEGER,
    device_name TEXT,
    track BLOB
);
CREATE INDEX IF NOT EXISTS idx_activities_start ON activities (start_time DESC);
CREATE INDEX IF NOT EXISTS idx_activities_sport ON activities (sport);

CREATE TABLE IF NOT EXISTS daily_summaries (date TEXT PRIMARY KEY, data TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS sleep_summaries (date TEXT PRIMARY KEY, data TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS body_compositions (measured_at TEXT PRIMARY KEY, data TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS day_series (
    date TEXT NOT NULL,
    kind TEXT NOT NULL,
    data TEXT NOT NULL,
    PRIMARY KEY (date, kind)
);

CREATE TABLE IF NOT EXISTS reports (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    kind TEXT NOT NULL,
    subject TEXT NOT NULL,
    text TEXT NOT NULL,
    provider TEXT NOT NULL,
    model TEXT,
    facts_hash TEXT,
    created_at TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_reports_subject ON reports (kind, subject, created_at DESC);

CREATE TABLE IF NOT EXISTS oauth_tokens (provider TEXT PRIMARY KEY, data TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS state (key TEXT PRIMARY KEY, value TEXT NOT NULL);

CREATE TABLE IF NOT EXISTS sync_senders (
    workspace_id TEXT NOT NULL,
    sender_id TEXT NOT NULL,
    pubkey BLOB NOT NULL,
    PRIMARY KEY (workspace_id, sender_id)
);
CREATE TABLE IF NOT EXISTS sync_envelopes (
    seq INTEGER PRIMARY KEY AUTOINCREMENT,
    workspace_id TEXT NOT NULL,
    message_id TEXT NOT NULL,
    sender_id TEXT NOT NULL,
    epoch INTEGER NOT NULL,
    envelope BLOB NOT NULL,
    received_at TEXT NOT NULL,
    UNIQUE (workspace_id, message_id)
);
CREATE INDEX IF NOT EXISTS idx_sync_envelopes_workspace_seq
    ON sync_envelopes (workspace_id, seq);
CREATE TABLE IF NOT EXISTS sync_slots (
    workspace_id TEXT NOT NULL,
    recipient_id TEXT NOT NULL,
    epoch INTEGER NOT NULL,
    sender_id TEXT NOT NULL,
    slot BLOB NOT NULL,
    PRIMARY KEY (workspace_id, recipient_id, epoch)
);
"""


class Database:
    """A single shared SQLite connection guarded by a lock.

    OpenConnect is a single-user, self-hosted app, so one serialized connection is plenty and keeps
    ``:memory:`` databases usable from FastAPI's worker threads in tests.
    """

    def __init__(self, path: str | Path = ":memory:") -> None:
        if str(path) != ":memory:":
            Path(path).parent.mkdir(parents=True, exist_ok=True)
        self._conn = sqlite3.connect(str(path), check_same_thread=False)
        self._conn.row_factory = sqlite3.Row
        self._lock = threading.RLock()
        self.migrate()

    def migrate(self) -> None:
        with self.transaction() as conn:
            conn.executescript(SCHEMA)

    @contextmanager
    def transaction(self) -> Iterator[sqlite3.Connection]:
        with self._lock:
            try:
                yield self._conn
                self._conn.commit()
            except BaseException:
                self._conn.rollback()
                raise

    def close(self) -> None:
        with self._lock:
            self._conn.close()
