"""J3 (v1.31.0): the phone writes to your own server, in the app's open format.

``docs/examples/phone-push-v1.json`` is written by the app's own code (``HomeServerTest`` in the
Android core checks it byte for byte), so these tests read exactly what a phone sends.
"""

import copy
import gzip
import json
from datetime import UTC, datetime, timedelta
from pathlib import Path

import pytest

from openconnect.config import ConfigError, Settings
from openconnect.domain import DailySummary
from openconnect.formats.open_format import OpenFormatError, read_open_format
from tests.factories import make_activity

EXAMPLE = Path(__file__).resolve().parents[2] / "docs" / "examples" / "phone-push-v1.json"
TOKEN = "a-phone-token-of-thirty-two-chars"
START = datetime(2026, 11, 28, 6, 30, tzinfo=UTC)


def example() -> dict:
    return json.loads(EXAMPLE.read_text())


def body(doc: dict) -> bytes:
    return gzip.compress(json.dumps(doc).encode())


def push(app, doc=None, token=TOKEN, gzip_it=True, **headers):
    data = body(doc or example()) if gzip_it else json.dumps(doc or example()).encode()
    sent = {"Authorization": f"Bearer {token}", "Content-Type": "application/json"}
    if gzip_it:
        sent["Content-Encoding"] = "gzip"
    sent.update(headers)
    return app.client.post("/api/phone/push", content=data, headers=sent)


@pytest.fixture
def phone_app(make_app):
    return make_app(phone_token=TOKEN)


# ------------------------------------------------------------------ the file the app writes


def test_the_example_the_app_writes_reads_into_the_servers_models():
    data = read_open_format(example())
    run = data.activities[0]
    assert run.id == "ble:2026-11-28T06:30:00Z" and run.name == "Morning run"
    assert run.sport.value == "running" and run.start_time == START
    assert run.avg_hr == 142 and run.device_name == "fenix 8" and len(run.track) == 3
    assert run.track[1].lat == 52.0909 and run.track[1].cadence == 86
    assert run.track[2].lat is None and run.track[2].hr == 151 and run.track[2].distance_m == 60.5
    day = data.days[0].day
    assert day.steps == 8421 and day.hrv_last_night_ms == 61 and day.spo2_avg_pct == 96
    assert day.respiration_avg_brpm == 14.5 and day.body_battery_high == 91
    night = data.nights[0]
    assert night.duration_s == 26100 and night.score == 84


def test_a_newer_version_or_another_format_is_refused():
    newer = example() | {"version": 2}
    with pytest.raises(OpenFormatError, match="version 2"):
        read_open_format(newer)
    with pytest.raises(OpenFormatError, match="not the app's open format"):
        read_open_format({"format": "something-else", "version": 1})
    with pytest.raises(OpenFormatError):
        read_open_format([1, 2, 3])


def test_unknown_keys_and_an_unknown_sport_are_taken_calmly():
    doc = example() | {"futureField": {"x": 1}}
    doc["activities"][0]["sport"] = "padel"
    doc["activities"][0]["newKey"] = 5
    data = read_open_format(doc)
    assert data.activities[0].sport.value == "other"


def test_a_damaged_record_names_where_it_is():
    doc = example()
    del doc["activities"][0]["startTime"]
    with pytest.raises(OpenFormatError, match=r"activities\[0\]"):
        read_open_format(doc)


# ------------------------------------------------------------------ the endpoint


def test_the_push_is_off_until_a_token_is_set(app):
    assert push(app).status_code == 404


def test_a_wrong_or_missing_token_is_refused(phone_app):
    assert push(phone_app, token="wrong-token-wrong-token-wrong").status_code == 401
    response = phone_app.client.post("/api/phone/push", content=body(example()))
    assert response.status_code == 401
    assert response.headers["www-authenticate"] == "Bearer"
    assert phone_app.ctx.repo.count_activities() == 0


def test_the_phones_file_is_stored_and_the_answer_counts_it(phone_app):
    response = push(phone_app)
    assert response.status_code == 200, response.text
    assert response.json() == {
        "activities": {"new": 1, "updated": 0, "already_there": 0},
        "days": 1,
        "nights": 1,
    }
    repo = phone_app.ctx.repo
    stored = repo.get_activity("ble:2026-11-28T06:30:00Z")
    assert stored.name == "Morning run" and len(stored.track) == 3
    assert repo.get_daily(START.date()).steps == 8421
    assert repo.list_sleep(START.date(), START.date())[0].score == 84


def test_plain_json_works_too(phone_app):
    assert push(phone_app, gzip_it=False).status_code == 200
    assert phone_app.ctx.repo.count_activities() == 1


def test_sending_it_again_updates_the_same_activity_instead_of_doubling_it(phone_app):
    push(phone_app)
    renamed = example()
    renamed["activities"][0]["name"] = "Renamed on the phone"
    response = push(phone_app, renamed)
    assert response.json()["activities"] == {"new": 0, "updated": 1, "already_there": 0}
    repo = phone_app.ctx.repo
    assert repo.count_activities() == 1
    assert repo.get_activity("ble:2026-11-28T06:30:00Z").name == "Renamed on the phone"


def test_the_same_training_from_another_source_is_never_overwritten(phone_app):
    repo = phone_app.ctx.repo
    mine = make_activity(id="garmin:99", start=START + timedelta(seconds=40), name="From Garmin")
    repo.upsert_activity(mine)
    response = push(phone_app)
    assert response.json()["activities"] == {"new": 0, "updated": 0, "already_there": 1}
    assert repo.count_activities() == 1
    assert repo.get_activity("garmin:99").name == "From Garmin"


def test_a_day_keeps_what_only_the_server_knows(phone_app):
    repo = phone_app.ctx.repo
    repo.upsert_daily(
        DailySummary(
            date=START.date(), steps=100, vo2max=52.0, hrv_status="BALANCED", resting_hr=50
        )
    )
    push(phone_app)
    day = repo.get_daily(START.date())
    assert day.steps == 8421 and day.resting_hr == 48  # the phone's values
    assert day.vo2max == 52.0 and day.hrv_status == "BALANCED"  # the server's own


def test_a_damaged_file_stores_nothing(phone_app):
    doc = example()
    doc["activities"].append(copy.deepcopy(doc["activities"][0]) | {"id": "x", "startTime": "no"})
    response = push(phone_app, doc)
    assert response.status_code == 400 and "activities[1]" in response.json()["detail"]
    assert phone_app.ctx.repo.count_activities() == 0
    assert phone_app.ctx.repo.get_daily(START.date()) is None


def test_a_body_that_says_gzip_but_is_not_or_is_not_json_is_refused(phone_app):
    bad = phone_app.client.post(
        "/api/phone/push",
        content=b"\x1f\x8b\x08\x00 not gzip",
        headers={"Authorization": f"Bearer {TOKEN}", "Content-Encoding": "gzip"},
    )
    assert bad.status_code == 400
    text = phone_app.client.post(
        "/api/phone/push", content=b"hello", headers={"Authorization": f"Bearer {TOKEN}"}
    )
    assert text.status_code == 400


def test_a_body_over_the_limit_is_refused_before_it_is_read(phone_app, monkeypatch):
    import openconnect.web.routes_api as routes

    monkeypatch.setattr(routes, "MAX_BODY_BYTES", 100)
    assert push(phone_app).status_code == 413


def test_a_gzip_bomb_is_refused(phone_app, monkeypatch):
    import openconnect.services.phone_push as phone_push

    monkeypatch.setattr(phone_push, "MAX_UNPACKED_BYTES", 1000)
    padded = example() | {"padding": "x" * 5000}
    assert push(phone_app, padded).status_code == 413


def test_the_push_passes_the_login_with_its_own_token(make_app):
    locked = make_app(phone_token=TOKEN, password="a server password")
    assert locked.client.get("/api/activities").status_code == 401
    assert push(locked).status_code == 200
    assert push(locked, token="wrong-token-wrong-token-wrong").status_code == 401


def test_a_short_phone_token_is_a_configuration_error():
    with pytest.raises(ConfigError, match="at least 24"):
        Settings.from_env({"OPENCONNECT_PHONE_TOKEN": "short"})
    assert Settings.from_env({"OPENCONNECT_PHONE_TOKEN": TOKEN}).phone_token == TOKEN
