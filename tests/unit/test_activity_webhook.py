"""K4 (v1.31.0): a webhook to your own address when a new activity arrives, against a fake."""

import gzip
import hashlib
import hmac
import json
from concurrent.futures import Executor, Future
from datetime import UTC, datetime, timedelta
from pathlib import Path

import httpx
import pytest
from fastapi.testclient import TestClient

from openconnect.ai.provider import TemplateReportProvider
from openconnect.config import ConfigError, Settings
from openconnect.services.webhook import (
    EVENT,
    SIGNATURE_HEADER,
    ActivityWebhook,
    payload,
    sign,
)
from openconnect.storage.db import Database
from openconnect.storage.repository import Repository
from openconnect.web.app import create_app
from tests.factories import make_activity

NOW = datetime(2026, 11, 28, 12, 0, tzinfo=UTC)
URL = "https://hooks.example/openconnect"
SECRET = "webhook secret"
EXAMPLE = Path(__file__).resolve().parents[2] / "docs" / "examples" / "phone-push-v1.json"
TOKEN = "a-phone-token-of-thirty-two-chars"


class Inline(Executor):
    """Runs the background send at once, so a test sees it."""

    def submit(self, fn, /, *args, **kwargs):
        future: Future = Future()
        future.set_result(fn(*args, **kwargs))
        return future


class FakeReceiver:
    def __init__(self, status: int = 200, fail: bool = False):
        self.requests: list[httpx.Request] = []
        self.status = status
        self.fail = fail

    def __call__(self, request: httpx.Request) -> httpx.Response:
        self.requests.append(request)
        if self.fail:
            raise httpx.ConnectError("receiver is down")
        return httpx.Response(self.status)

    @property
    def bodies(self) -> list[dict]:
        return [json.loads(r.content) for r in self.requests]


def hook(receiver: FakeReceiver, secret: str | None = SECRET) -> ActivityWebhook:
    return ActivityWebhook(
        URL,
        secret,
        http=httpx.Client(transport=httpx.MockTransport(receiver)),
        clock=lambda: NOW,
        executor=Inline(),
    )


def recent(id="garmin:1", hours_ago=2, **kw):
    return make_activity(id=id, start=NOW - timedelta(hours=hours_ago), **kw)


def test_the_message_says_what_and_when_but_never_where():
    a = recent(name="Lunch run")
    message = payload(a)
    assert message["event"] == EVENT and message["version"] == 1
    inner = message["activity"]
    assert inner["id"] == "garmin:1" and inner["name"] == "Lunch run"
    assert inner["start_time"] == "2026-11-28T10:00:00Z"
    assert inner["sport"] == "running" and inner["distance_m"] > 0
    text = json.dumps(message)
    assert "track" not in text and "lat" not in text and "lon" not in text


def test_a_new_activity_is_posted_and_signed():
    receiver = FakeReceiver()
    h = hook(receiver)
    h.offer(recent())
    (request,) = receiver.requests
    assert str(request.url) == URL and request.method == "POST"
    assert request.headers["content-type"] == "application/json"
    assert request.headers["x-openconnect-event"] == EVENT
    expected = "sha256=" + hmac.new(SECRET.encode(), request.content, hashlib.sha256).hexdigest()
    assert request.headers[SIGNATURE_HEADER.lower()] == expected
    assert sign(request.content, SECRET) == expected


def test_without_a_secret_there_is_no_signature():
    receiver = FakeReceiver()
    hook(receiver, secret=None).offer(recent())
    assert SIGNATURE_HEADER.lower() not in receiver.requests[0].headers


def test_history_older_than_a_week_does_not_fire():
    receiver = FakeReceiver()
    h = hook(receiver)
    h.offer(recent(hours_ago=24 * 8))
    h.offer(recent(id="garmin:2", hours_ago=24 * 6))
    assert [b["activity"]["id"] for b in receiver.bodies] == ["garmin:2"]


@pytest.mark.parametrize("receiver", [FakeReceiver(status=500), FakeReceiver(fail=True)])
def test_a_receiver_that_is_down_never_raises(receiver):
    assert hook(receiver).send(recent()) is False


def test_the_repository_tells_only_about_activities_it_did_not_have(tmp_path):
    repo = Repository(Database(str(tmp_path / "oc.db")))
    told: list[str] = []
    repo.on_new_activity = lambda a: told.append(a.id)
    repo.upsert_activity(recent())
    repo.upsert_activity(recent(name="renamed"))  # the same id again: an update
    repo.upsert_activity(recent(id="garmin:2"))
    assert told == ["garmin:1", "garmin:2"]


def test_a_listener_that_breaks_never_fails_the_store(tmp_path):
    repo = Repository(Database(str(tmp_path / "oc.db")))

    def broken(_):
        raise RuntimeError("listener bug")

    repo.on_new_activity = broken
    repo.upsert_activity(recent())
    assert repo.get_activity("garmin:1") is not None


def test_the_server_fires_once_for_an_activity_the_phone_sent(tmp_path):
    receiver = FakeReceiver()
    app = create_app(
        Settings(
            base_url="http://testserver",
            db_path=tmp_path / "oc.db",
            phone_token=TOKEN,
            activity_webhook_url=URL,
            activity_webhook_secret=SECRET,
        ),
        clock=lambda: datetime(2026, 11, 28, 9, 0, tzinfo=UTC),
        provider=TemplateReportProvider(),
        webhook_http=httpx.Client(transport=httpx.MockTransport(receiver)),
    )
    app.state.ctx.webhook.executor = Inline()
    client = TestClient(app)
    data = gzip.compress(EXAMPLE.read_bytes())
    headers = {"Authorization": f"Bearer {TOKEN}", "Content-Encoding": "gzip"}
    assert client.post("/api/phone/push", content=data, headers=headers).status_code == 200
    assert client.post("/api/phone/push", content=data, headers=headers).status_code == 200
    assert [b["activity"]["id"] for b in receiver.bodies] == ["ble:2026-11-28T06:30:00Z"]


def test_the_webhook_address_must_be_http_or_https():
    with pytest.raises(ConfigError, match="WEBHOOK_URL"):
        Settings.from_env({"OPENCONNECT_ACTIVITY_WEBHOOK_URL": "ftp://example.org/x"})
    with pytest.raises(ConfigError):
        Settings.from_env({"OPENCONNECT_ACTIVITY_WEBHOOK_URL": "not a url"})
    ok = Settings.from_env(
        {"OPENCONNECT_ACTIVITY_WEBHOOK_URL": "http://homeassistant.local:8123/x"}
    )
    assert ok.activity_webhook_url == "http://homeassistant.local:8123/x"
