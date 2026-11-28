"""A webhook to your own address when a new activity arrives (v1.31.0, K4).

Set ``OPENCONNECT_ACTIVITY_WEBHOOK_URL`` (and preferably ``OPENCONNECT_ACTIVITY_WEBHOOK_SECRET``)
and the server POSTs a small JSON message there each time an activity is stored that it did not
have, from the phone, a sync, an upload or ``openconnect import``:

    {"event": "activity.created", "version": 1, "activity": {"id": ..., "sport": ...,
     "name": ..., "start_time": ..., "duration_s": ..., "distance_m": ..., ...}}

With a secret the body is signed: ``X-OpenConnect-Signature: sha256=<hex HMAC-SHA256 of the
body>``, so the receiver (Home Assistant, n8n, a script) can check it came from this server.

Rules that keep it useful rather than noisy:

- Only activities that **started in the last seven days**. Ten years of history from an archive or
  a first sync are not "a new activity" for an automation, and must not fire ten thousand calls.
- Never GPS points or the track: the message says *that* you trained, not *where*.
- It is sent in the background with a short timeout and is tried once. A receiver that is down
  never slows a sync or makes it fail.
"""

from __future__ import annotations

import hashlib
import hmac
import json
import logging
from collections.abc import Callable
from concurrent.futures import Executor, ThreadPoolExecutor
from datetime import datetime, timedelta

import httpx

from openconnect.domain import Activity
from openconnect.services.sync import utcnow

log = logging.getLogger(__name__)

EVENT = "activity.created"
VERSION = 1
MAX_AGE = timedelta(days=7)
TIMEOUT_S = 10.0
SIGNATURE_HEADER = "X-OpenConnect-Signature"


def payload(activity: Activity) -> dict:
    a = activity
    return {
        "event": EVENT,
        "version": VERSION,
        "activity": {
            "id": a.id,
            "source": a.source,
            "sport": a.sport.value,
            "name": a.name,
            "start_time": a.start_time.isoformat().replace("+00:00", "Z"),
            "duration_s": round(a.duration_s, 1),
            "distance_m": round(a.distance_m, 1),
            "elevation_gain_m": round(a.elevation_gain_m, 1),
            "avg_hr": a.avg_hr,
            "max_hr": a.max_hr,
            "calories": a.calories,
            "device_name": a.device_name,
        },
    }


def sign(body: bytes, secret: str) -> str:
    return "sha256=" + hmac.new(secret.encode(), body, hashlib.sha256).hexdigest()


class ActivityWebhook:
    def __init__(
        self,
        url: str,
        secret: str | None = None,
        *,
        http: httpx.Client | None = None,
        clock: Callable[[], datetime] = utcnow,
        executor: Executor | None = None,
    ) -> None:
        self.url = url
        self.secret = secret
        self.http = http
        self.clock = clock
        self.executor = executor or ThreadPoolExecutor(max_workers=1, thread_name_prefix="webhook")

    def wanted(self, activity: Activity) -> bool:
        return self.clock() - activity.start_time <= MAX_AGE

    def offer(self, activity: Activity) -> None:
        """Called for every activity the server did not have; sends in the background if wanted."""
        if self.wanted(activity):
            self.executor.submit(self.send, activity)

    def send(self, activity: Activity) -> bool:
        """POSTs the message once. Never raises: a receiver that is down is only logged."""
        body = json.dumps(payload(activity), separators=(",", ":")).encode()
        headers = {
            "Content-Type": "application/json",
            "User-Agent": "OpenConnect-webhook",
            "X-OpenConnect-Event": EVENT,
        }
        if self.secret:
            headers[SIGNATURE_HEADER] = sign(body, self.secret)
        try:
            if self.http is not None:
                response = self.http.post(self.url, content=body, headers=headers)
            else:
                with httpx.Client(timeout=TIMEOUT_S, follow_redirects=False) as client:
                    response = client.post(self.url, content=body, headers=headers)
        except httpx.HTTPError as exc:
            log.warning("activity webhook failed: %s", type(exc).__name__)
            return False
        if response.status_code >= 300:
            log.warning("activity webhook answered HTTP %s", response.status_code)
            return False
        return True
