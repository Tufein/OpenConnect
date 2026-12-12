"""M2 PR-B: the own server as an encrypted relay for OCSYNC envelopes and OCSLOT slots.

Deterministic envelopes and slots are sealed here with the PR-A vector helpers
(tests/unit/test_sync_envelope_vectors.py): fixed seeds and nonces, nothing to
commit as binaries. The server side under test never opens a payload — the
canary test proves the plaintext marker never reaches the stored bytes.
"""

import base64
from pathlib import Path

import pytest

from openconnect.services.sync_relay import SLOT_BYTES
from tests.unit.test_sync_envelope_vectors import (
    ENVELOPE_SENDER_ID,
    MESSAGE_ID,
    PAIRING_SEED,
    RECIPIENT_ED_SEED,
    RECIPIENT_ID,
    RECIPIENT_X_PRIV,
    SIGNER_SEED,
    WORKSPACE_KEY_ENVELOPE,
    WORKSPACE_KEY_SLOT,
    ed_public,
    seal_envelope,
    sender_id,
    wrap_slot,
    x_public,
)

TOKEN = "a-phone-token-of-thirty-two-chars"
WORKSPACE = "00112233445566778899aabbccddeeff"
OTHER_WORKSPACE = "ffeeddccbbaa99887766554433221100"
WRONG_TOKEN = "wrong-token-wrong-token-wrong"
CANARY = b"CANARY-PLAINTEXT-MARKER-9f27sync"
UNKNOWN_SEED = bytes(range(0x40, 0x60))


@pytest.fixture
def relay_app(make_app):
    return make_app(phone_token=TOKEN)


def auth(**extra):
    headers = {"Authorization": f"Bearer {TOKEN}", "X-Workspace-Id": WORKSPACE}
    headers.update(extra)
    return headers


def make_envelope(
    *,
    epoch=1,
    message_id=MESSAGE_ID,
    plain=b"hello cercis sync envelope",
    seed=SIGNER_SEED,
    nonce=bytes(range(0x50, 0x5C)),
    wrap_nonce=bytes(range(0x60, 0x6C)),
    message_key=bytes(range(0x70, 0x90)),
):
    return seal_envelope(
        plain, WORKSPACE_KEY_ENVELOPE, seed, epoch, message_id, message_key, nonce, wrap_nonce
    )


def make_slot(
    *,
    epoch=1,
    pairing_seed=PAIRING_SEED,
    ephemeral=bytes(range(0xE0, 0x100)),
    wrap_nonce=bytes(range(0x05, 0x11)),
):
    return wrap_slot(
        WORKSPACE_KEY_SLOT,
        epoch,
        ed_public(RECIPIENT_ED_SEED),
        x_public(RECIPIENT_X_PRIV),
        pairing_seed,
        ephemeral,
        wrap_nonce,
    )


def register(app, seed=SIGNER_SEED, token=TOKEN, workspace=WORKSPACE, epoch=1):
    pub = ed_public(seed)
    return app.client.put(
        "/api/sync/senders",
        json={
            "sender_id": sender_id(pub).hex(),
            "pubkey_b64": base64.b64encode(pub).decode(),
            "epoch": epoch,
        },
        headers={"Authorization": f"Bearer {token}", "X-Workspace-Id": workspace},
    )


def post_envelope(app, data, token=TOKEN, workspace=WORKSPACE):
    return app.client.post(
        "/api/sync/envelopes",
        content=data,
        headers={
            "Authorization": f"Bearer {token}",
            "X-Workspace-Id": workspace,
            "Content-Type": "application/octet-stream",
        },
    )


def put_slot(app, data, token=TOKEN, workspace=WORKSPACE):
    return app.client.put(
        "/api/sync/slots",
        content=data,
        headers={
            "Authorization": f"Bearer {token}",
            "X-Workspace-Id": workspace,
            "Content-Type": "application/octet-stream",
        },
    )


# ------------------------------------------------------------------ auth and workspace


def test_all_relay_endpoints_are_off_until_a_token_is_set(app):
    assert register(app).status_code == 404
    assert post_envelope(app, make_envelope()).status_code == 404
    assert (
        app.client.get(
            "/api/sync/envelopes",
            headers={"Authorization": "Bearer x", "X-Workspace-Id": WORKSPACE},
        ).status_code
        == 404
    )
    assert put_slot(app, make_slot()).status_code == 404
    assert (
        app.client.get(
            "/api/sync/slots",
            params={"epoch": 1},
            headers={"Authorization": "Bearer x", "X-Workspace-Id": WORKSPACE},
        ).status_code
        == 404
    )


@pytest.mark.parametrize(
    "call",
    [
        lambda a: register(a, token=WRONG_TOKEN),
        lambda a: post_envelope(a, make_envelope(), token=WRONG_TOKEN),
        lambda a: put_slot(a, make_slot(), token=WRONG_TOKEN),
        lambda a: a.client.get(
            "/api/sync/envelopes",
            headers={"Authorization": f"Bearer {WRONG_TOKEN}", "X-Workspace-Id": WORKSPACE},
        ),
        lambda a: a.client.get(
            "/api/sync/slots",
            params={"epoch": 1},
            headers={"Authorization": f"Bearer {WRONG_TOKEN}", "X-Workspace-Id": WORKSPACE},
        ),
    ],
)
def test_a_wrong_token_is_refused_with_a_bearer_challenge(relay_app, call):
    response = call(relay_app)
    assert response.status_code == 401
    assert response.headers["www-authenticate"] == "Bearer"


def test_a_missing_token_is_refused(relay_app):
    response = relay_app.client.get("/api/sync/envelopes", headers={"X-Workspace-Id": WORKSPACE})
    assert response.status_code == 401
    assert response.headers["www-authenticate"] == "Bearer"


def test_the_relay_passes_the_login_with_its_own_token_but_nothing_else(make_app):
    locked = make_app(phone_token=TOKEN, password="a server password")
    assert register(locked).status_code == 201
    assert post_envelope(locked, make_envelope()).status_code == 201
    # The bearer still gates: a wrong token is the route's 401, not the login's.
    assert post_envelope(locked, make_envelope(), token=WRONG_TOKEN).status_code == 401
    # Everything else stays login-gated: other /api paths, lookalikes of the
    # relay prefix, and the existing Garmin sync at exactly /api/sync.
    assert locked.client.get("/api/activities").status_code == 401
    assert locked.client.get("/api/sync-other").status_code == 401
    assert locked.client.post("/api/sync").status_code == 401


@pytest.mark.parametrize("workspace", [None, "", "xyz", "00" * 15, "00" * 17, "g" * 32])
def test_a_missing_or_malformed_workspace_header_is_422(relay_app, workspace):
    headers = {"Authorization": f"Bearer {TOKEN}"}
    if workspace is not None:
        headers["X-Workspace-Id"] = workspace
    assert (
        relay_app.client.post(
            "/api/sync/envelopes", content=make_envelope(), headers=headers
        ).status_code
        == 422
    )
    assert relay_app.client.get("/api/sync/envelopes", headers=headers).status_code == 422


# ------------------------------------------------------------------ sender registration


def test_sender_registration_new_same_then_conflicting_pubkey(relay_app):
    assert register(relay_app).status_code == 201
    assert register(relay_app).status_code == 200
    other_pub = base64.b64encode(ed_public(bytes(range(0x20, 0x40)))).decode()
    conflict = relay_app.client.put(
        "/api/sync/senders",
        json={"sender_id": ENVELOPE_SENDER_ID, "pubkey_b64": other_pub, "epoch": 1},
        headers=auth(),
    )
    assert conflict.status_code == 409


@pytest.mark.parametrize(
    "payload",
    [
        {"sender_id": "xyz", "pubkey_b64": base64.b64encode(bytes(32)).decode(), "epoch": 1},
        {
            "sender_id": ENVELOPE_SENDER_ID,
            "pubkey_b64": base64.b64encode(bytes(31)).decode(),
            "epoch": 1,
        },
        {"sender_id": ENVELOPE_SENDER_ID, "pubkey_b64": "not base64!!", "epoch": 1},
        {
            "sender_id": ENVELOPE_SENDER_ID,
            "pubkey_b64": base64.b64encode(bytes(32)).decode(),
            "epoch": 0,
        },
        {"sender_id": ENVELOPE_SENDER_ID, "pubkey_b64": base64.b64encode(bytes(32)).decode()},
        {
            "sender_id": ENVELOPE_SENDER_ID,
            "pubkey_b64": base64.b64encode(bytes(32)).decode(),
            "epoch": "1",
        },
    ],
)
def test_a_malformed_sender_registration_is_422(relay_app, payload):
    response = relay_app.client.put("/api/sync/senders", json=payload, headers=auth())
    assert response.status_code == 422


def test_sender_registration_with_a_non_json_body_is_422(relay_app):
    response = relay_app.client.put("/api/sync/senders", content=b"hello", headers=auth())
    assert response.status_code == 422


# ------------------------------------------------------------------ envelopes


def test_an_envelope_is_stored_and_pulled_back_by_cursor(relay_app):
    register(relay_app)
    first = post_envelope(relay_app, make_envelope())
    assert first.status_code == 201 and first.json() == {"seq": 1}
    second_id = bytes(range(0xB0, 0xC0))
    second = post_envelope(relay_app, make_envelope(message_id=second_id))
    assert second.status_code == 201 and second.json() == {"seq": 2}

    page = relay_app.client.get(
        "/api/sync/envelopes", params={"after": 0, "limit": 1}, headers=auth()
    )
    assert page.status_code == 200
    body = page.json()
    assert body["next_after"] == 1 and len(body["items"]) == 1
    item = body["items"][0]
    assert item["epoch"] == 1 and item["sender_id"] == ENVELOPE_SENDER_ID
    assert item["message_id"] == MESSAGE_ID.hex()
    assert base64.b64decode(item["envelope_b64"]) == make_envelope()

    rest = relay_app.client.get("/api/sync/envelopes", params={"after": 1}, headers=auth())
    assert [i["seq"] for i in rest.json()["items"]] == [2]
    assert rest.json()["items"][0]["message_id"] == second_id.hex()
    empty = relay_app.client.get("/api/sync/envelopes", params={"after": 2}, headers=auth())
    assert empty.json() == {"items": [], "next_after": 2}


@pytest.mark.parametrize(
    "params", [{"after": -1}, {"after": "x"}, {"limit": 0}, {"limit": 1001}, {"limit": "x"}]
)
def test_a_bad_pull_cursor_is_422(relay_app, params):
    assert (
        relay_app.client.get("/api/sync/envelopes", params=params, headers=auth()).status_code
        == 422
    )


def test_a_duplicate_message_id_is_a_successful_noop(relay_app):
    """First bytes win: dedupe is on message_id, whatever a retry carries."""
    register(relay_app)
    first = make_envelope()
    assert post_envelope(relay_app, first).json() == {"seq": 1}
    again = post_envelope(relay_app, first)
    assert again.status_code == 200 and again.json() == {"duplicate": True, "seq": 1}

    different_body = make_envelope(
        plain=b"a different payload under the same message id",
        nonce=bytes(range(0x5C, 0x68)),
        wrap_nonce=bytes(range(0x6C, 0x78)),
        message_key=bytes(range(0x90, 0xB0)),
    )
    assert post_envelope(relay_app, different_body).status_code == 200
    pulled = relay_app.client.get("/api/sync/envelopes", headers=auth()).json()["items"]
    assert len(pulled) == 1
    assert base64.b64decode(pulled[0]["envelope_b64"]) == first


@pytest.mark.parametrize(
    "mutate",
    [
        lambda env: env[:100],  # truncated below 198 bytes
        lambda env: b"XXXXXX" + env[6:],  # bad magic
        lambda env: env[:6] + bytes([2]) + env[7:],  # version != 1
        lambda env: env[:7] + bytes([9]) + env[8:],  # suite != 1
        lambda env: env[:56] + (57).to_bytes(2, "big") + env[58:],  # header_len != 58
    ],
)
def test_a_malformed_envelope_header_is_422(relay_app, mutate):
    register(relay_app)
    assert post_envelope(relay_app, mutate(make_envelope())).status_code == 422


def test_an_envelope_with_epoch_zero_is_422(relay_app):
    register(relay_app)
    assert post_envelope(relay_app, make_envelope(epoch=0)).status_code == 422


def test_a_bad_signature_is_422_and_stores_nothing(relay_app):
    register(relay_app)
    tampered = bytearray(make_envelope())
    tampered[130] ^= 0x01
    assert post_envelope(relay_app, bytes(tampered)).status_code == 422
    assert relay_app.client.get("/api/sync/envelopes", headers=auth()).json()["items"] == []


def test_an_unknown_sender_is_403(relay_app):
    assert post_envelope(relay_app, make_envelope(seed=UNKNOWN_SEED)).status_code == 403


def test_an_epoch_rollback_is_422(relay_app):
    register(relay_app)
    assert post_envelope(relay_app, make_envelope(epoch=2)).status_code == 201
    older = make_envelope(epoch=1, message_id=bytes(range(0xD0, 0xE0)))
    assert post_envelope(relay_app, older).status_code == 422


def test_a_slot_epoch_also_raises_the_rollback_bar(relay_app):
    register(relay_app)
    register(relay_app, seed=PAIRING_SEED)
    assert put_slot(relay_app, make_slot(epoch=3)).status_code == 201
    assert post_envelope(relay_app, make_envelope(epoch=2)).status_code == 422
    assert post_envelope(relay_app, make_envelope(epoch=3)).status_code == 201


def test_workspaces_do_not_see_each_other(relay_app):
    register(relay_app)
    register(relay_app, workspace=OTHER_WORKSPACE)
    assert post_envelope(relay_app, make_envelope()).status_code == 201
    assert post_envelope(relay_app, make_envelope(), workspace=OTHER_WORKSPACE).status_code == 201
    other = relay_app.client.get(
        "/api/sync/envelopes",
        headers={"Authorization": f"Bearer {TOKEN}", "X-Workspace-Id": OTHER_WORKSPACE},
    )
    assert [i["seq"] for i in other.json()["items"]] == [2]


def test_an_envelope_over_the_limit_is_413(relay_app, monkeypatch):
    import openconnect.web.routes_api as routes

    monkeypatch.setattr(routes, "SYNC_MAX_BODY_BYTES", 100)
    register(relay_app)
    assert post_envelope(relay_app, make_envelope()).status_code == 413


# ------------------------------------------------------------------ slots


def test_a_slot_roundtrips(relay_app):
    register(relay_app, seed=PAIRING_SEED)
    slot = make_slot()
    assert put_slot(relay_app, slot).status_code == 201
    got = relay_app.client.get("/api/sync/slots", params={"epoch": 1}, headers=auth())
    assert got.status_code == 200
    items = got.json()["items"]
    assert len(items) == 1
    assert items[0]["recipient_id"] == RECIPIENT_ID and items[0]["epoch"] == 1
    assert base64.b64decode(items[0]["slot_b64"]) == slot


def test_an_identical_slot_is_200_and_a_different_one_is_409(relay_app):
    register(relay_app, seed=PAIRING_SEED)
    slot = make_slot()
    assert put_slot(relay_app, slot).status_code == 201
    assert put_slot(relay_app, slot).status_code == 200
    other = make_slot(ephemeral=bytes(range(0x30, 0x50)), wrap_nonce=bytes(range(0x50, 0x5C)))
    assert put_slot(relay_app, other).status_code == 409
    got = relay_app.client.get("/api/sync/slots", params={"epoch": 1}, headers=auth())
    assert base64.b64decode(got.json()["items"][0]["slot_b64"]) == slot


@pytest.mark.parametrize(
    "mutate",
    [
        lambda slot: slot[: SLOT_BYTES - 1],
        lambda slot: slot + b"\x00",
        lambda slot: b"XXXXXX" + slot[6:],
        lambda slot: slot[:6] + bytes([2]) + slot[7:],
        lambda slot: slot[:7] + bytes([9]) + slot[8:],
    ],
)
def test_a_malformed_slot_is_422(relay_app, mutate):
    register(relay_app, seed=PAIRING_SEED)
    assert put_slot(relay_app, mutate(make_slot())).status_code == 422


def test_a_slot_with_epoch_zero_is_422(relay_app):
    register(relay_app, seed=PAIRING_SEED)
    assert put_slot(relay_app, make_slot(epoch=0)).status_code == 422


def test_a_bad_slot_signature_is_422_and_an_unknown_signer_is_403(relay_app):
    register(relay_app, seed=PAIRING_SEED)
    tampered = bytearray(make_slot())
    tampered[130] ^= 0x01
    assert put_slot(relay_app, bytes(tampered)).status_code == 422
    assert put_slot(relay_app, make_slot(pairing_seed=UNKNOWN_SEED)).status_code == 403


def test_slots_are_filtered_by_exact_epoch_and_epoch_is_required(relay_app):
    register(relay_app, seed=PAIRING_SEED)
    put_slot(relay_app, make_slot(epoch=1))
    put_slot(relay_app, make_slot(epoch=2))
    one = relay_app.client.get("/api/sync/slots", params={"epoch": 1}, headers=auth()).json()
    two = relay_app.client.get("/api/sync/slots", params={"epoch": 2}, headers=auth()).json()
    assert [i["epoch"] for i in one["items"]] == [1]
    assert [i["epoch"] for i in two["items"]] == [2]
    assert relay_app.client.get("/api/sync/slots", headers=auth()).status_code == 422
    assert (
        relay_app.client.get("/api/sync/slots", params={"epoch": 0}, headers=auth()).status_code
        == 422
    )
    assert (
        relay_app.client.get("/api/sync/slots", params={"epoch": "x"}, headers=auth()).status_code
        == 422
    )


# ------------------------------------------------------------------ the relay stays blind


def test_the_plaintext_canary_never_reaches_the_database(tmp_path, make_app):
    db_path = tmp_path / "relay.db"
    file_app = make_app(phone_token=TOKEN, db_path=str(db_path))
    register(file_app)
    envelope = make_envelope(plain=CANARY)
    assert post_envelope(file_app, envelope).status_code == 201
    stored = db_path.read_bytes()
    assert b"OCSYNC" in stored  # the opaque blob really is in this file
    assert CANARY not in stored


def test_the_relay_service_has_no_decryption_path():
    service = (
        Path(__file__).resolve().parents[2] / "src" / "openconnect" / "services" / "sync_relay.py"
    ).read_text()
    assert "AESGCM" not in service
    assert "decrypt" not in service.lower()
    assert "Ed25519PublicKey.from_public_bytes" in service
