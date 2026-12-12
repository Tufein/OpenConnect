"""M1: docs/SYNC-PROTOCOL.md cannot drift from the frozen v1 envelope unnoticed.

The protocol page is PROPOSED design, not implemented code, so this test pins
the page itself in the style of test_coach_contract.py: the envelope fields,
offsets and sizes are frozen and must be contiguous and sum to the 58-byte
header and the 198-byte overhead, version 1 and suite 1 are pinned with their
refuse-before-decrypt rules, requirements R1-R9 are each exactly one row with
a guard, the fail-closed refusal list is frozen, and the existing anchors the
design cites (OCENC in BackupCrypto.kt / OPEN-FORMAT.md, the plaintext
/phone/push) must still be alive in the code and docs. M2 will add the real
envelope implementation tests; M1 only freezes the spec.
"""

import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PROTOCOL = ROOT / "docs" / "SYNC-PROTOCOL.md"
CORE = (
    ROOT / "android" / "core" / "src" / "main" / "kotlin" / "nl" / "tufein" / "openconnect" / "core"
)
APP_DATA = (
    ROOT / "android" / "app" / "src" / "main" / "kotlin" / "nl" / "tufein" / "openconnect" / "data"
)

# Frozen Envelope v1 layout: (field, offset, size). The signature sits at the
# variable end (118 + n); the ciphertext size is n + 16 (payload plus tag).
EXPECTED_ENVELOPE = [
    ("magic", "0", "6"),
    ("version", "6", "1"),
    ("suite", "7", "1"),
    ("key_epoch", "8", "4"),
    ("message_id", "12", "16"),
    ("sender_id", "28", "16"),
    ("nonce", "44", "12"),
    ("header_len", "56", "2"),
    ("wrap_nonce", "58", "12"),
    ("wrapped_message_key", "70", "48"),
    ("ciphertext+tag", "118", "n+16"),
    ("signature", "118+n", "64"),
]

EXPECTED_REQUIREMENTS = {
    "R1": "end-to-end confidentiality",
    "R2": "sender authentication before decryption",
    "R3": "anti-replay",
    "R4": "revocation with rotation",
    "R5": "recovery without an operator",
    "R6": "fail-closed",
    "R7": "no keys in relay requests",
    "R8": "payload is open format v1",
    "R9": "metadata leak is named",
}

# The exact pinned sentence: the existing push is unchanged and is not E2E.
PHONE_PUSH_PIN = "existing /phone/push unchanged and is not E2E"

REFUSALS = [
    "unknown version",
    "unknown suite",
    "truncated",
    "bad signature",
    "rollback epoch",
    "revoked sender",
    "wrong key",
]


def _normalized(text: str) -> str:
    return " ".join(text.split())


def _section(text: str, heading: str) -> str:
    """Text from a heading line up to (not including) the next heading of any level."""
    lines = text.splitlines()
    start = next(i for i, line in enumerate(lines) if line.startswith(heading))
    end = next(
        (i for i in range(start + 1, len(lines)) if re.match(r"^#{2,3} ", lines[i])),
        len(lines),
    )
    return "\n".join(lines[start:end])


def _envelope_rows() -> list[tuple[str, str, str, str]]:
    section = _section(PROTOCOL.read_text(encoding="utf-8"), "## Envelope v1")
    rows = []
    for line in section.splitlines():
        match = re.match(r"^\|\s*`([^`]+)`\s*\|\s*([^|]+?)\s*\|\s*([^|]+?)\s*\|\s*(.*)\|\s*$", line)
        if match:
            rows.append(tuple(part.strip() for part in match.groups()))
    return rows


def _code_paths(text: str) -> list[str]:
    """Every .kt/.py path named in the page: markdown link targets and backticked paths."""
    linked = re.findall(r"\]\(([^)\s]+\.(?:kt|py))\)", text)
    backticked = re.findall(r"`([^`]+\.(?:kt|py))`", text)
    return linked + backticked


def _exists(named: str) -> bool:
    # A path in the doc is relative to docs/ (../android/...), to the repo root
    # (tests/...), or a bare filename; resolve all three against the tree.
    cleaned = named.split("#")[0]
    if "..." in cleaned:
        suffix = cleaned.split("...", 1)[1].lstrip("/")
        return any(ROOT.glob(f"**/{suffix}"))
    if "/" not in cleaned:
        return any(ROOT.glob(f"**/{cleaned}"))
    return (ROOT / "docs" / cleaned).exists() or (ROOT / cleaned).exists()


def test_envelope_fields_offsets_and_sizes_are_frozen_and_contiguous():
    rows = _envelope_rows()
    assert [(name, offset, size) for name, offset, size, _ in rows] == EXPECTED_ENVELOPE
    offsets = [int(offset) for _, offset, _, _ in rows[:10]]
    sizes = [int(size) for _, _, size, _ in rows[:10]]
    following = [int(offset) for _, offset, _, _ in rows[1:11]]
    for offset, size, next_offset in zip(offsets, sizes, following, strict=True):
        assert offset + size == next_offset, f"gap or overlap after offset {offset}"


def test_header_sums_to_58_and_total_overhead_is_198_bytes():
    rows = {name: (offset, size, meaning) for name, offset, size, meaning in _envelope_rows()}
    header_size = sum(
        int(rows[name][1])
        for name in (
            "magic",
            "version",
            "suite",
            "key_epoch",
            "message_id",
            "sender_id",
            "nonce",
            "header_len",
        )
    )
    assert header_size == 58
    assert "= 58" in rows["header_len"][2]
    ciphertext_at = int(rows["ciphertext+tag"][0])
    tag_size = int(rows["ciphertext+tag"][1].split("+")[1])
    signature_size = int(rows["signature"][1])
    assert ciphertext_at + tag_size + signature_size == 198
    text = _normalized(PROTOCOL.read_text(encoding="utf-8"))
    assert "198 bytes plus the plaintext" in text


def test_version_and_suite_are_pinned_at_1_and_refused_before_decryption():
    rows = {name: meaning for name, _, _, meaning in _envelope_rows()}
    assert "= 1" in rows["version"]
    assert "= 1" in rows["suite"]
    for algorithm in ("AES-256-GCM", "X25519/HKDF-SHA256", "Ed25519"):
        assert algorithm in rows["suite"], algorithm
    assert "SHA-256(sender Ed25519 public key)[0:16]" in rows["sender_id"]
    assert "bytes 0\u201370" in rows["wrapped_message_key"]
    assert "bytes 0\u2013118" in rows["ciphertext+tag"]
    text = _normalized(PROTOCOL.read_text(encoding="utf-8"))
    assert text.count("rejected before decryption") >= 2
    assert "Verify the Ed25519 signature first, then decrypt" in text


def test_status_is_proposed_and_existing_phone_push_is_not_e2e():
    text = _normalized(PROTOCOL.read_text(encoding="utf-8"))
    assert "PROPOSED v1, not implemented" in text
    assert PHONE_PUSH_PIN in text
    assert "single-person workspace with QR pairing" in text
    assert "[EXISTING]" in text and "[DESIGN]" in text


def test_requirements_r1_to_r9_are_exactly_one_row_each_with_a_guard():
    text = PROTOCOL.read_text(encoding="utf-8")
    assert "| Guarded later by |" in text
    rows = re.findall(r"^\|\s*(R\d)\s*\|(.*)\|\s*$", text, re.M)
    assert [rid for rid, _ in rows] == list(EXPECTED_REQUIREMENTS)
    for rid, row in rows:
        requirement, _, guard = row.partition("|")
        assert EXPECTED_REQUIREMENTS[rid] in requirement.lower(), rid
        assert guard.strip(), f"{rid} has an empty guard column"
        assert re.search(r"\bM[234]\b", guard), f"{rid} guard names no later milestone: {guard!r}"
    r3 = dict(rows)["R3"].lower()
    assert "anti-rollback" in r3 and "message_id" in r3


def test_the_refusal_list_is_frozen_in_the_refusals_section():
    section = _section(PROTOCOL.read_text(encoding="utf-8"), "### Refusals")
    for phrase in REFUSALS:
        assert phrase in section, f"refusal missing from the list: {phrase}"


def test_existing_anchors_are_alive_in_code_and_docs():
    backup_crypto = (CORE / "BackupCrypto.kt").read_text(encoding="utf-8")
    assert "AES/GCM/NoPadding" in backup_crypto
    assert "MAX_ITERATIONS" in backup_crypto and "600_000" in backup_crypto
    assert "OCENC" in (ROOT / "docs" / "OPEN-FORMAT.md").read_text(encoding="utf-8")
    keystore = (APP_DATA / "KeystoreSecretCipher.kt").read_text(encoding="utf-8")
    assert "AES/GCM/NoPadding" in keystore
    phone_push = (ROOT / "src" / "openconnect" / "services" / "phone_push.py").read_text(
        encoding="utf-8"
    )
    assert "def push" in phone_push and "gzip" in phone_push


def test_every_code_path_named_in_the_protocol_exists():
    text = PROTOCOL.read_text(encoding="utf-8")
    paths = _code_paths(text)
    assert paths, "the protocol names no code paths"
    missing = [named for named in paths if not _exists(named)]
    assert missing == [], f"code paths in SYNC-PROTOCOL.md that do not exist: {missing}"


def test_key_model_pairing_recovery_and_forward_only_revocation_are_stated():
    text = _normalized(PROTOCOL.read_text(encoding="utf-8"))
    for phrase in (
        "workspace key per epoch",
        "Per-device slot",
        "Pairing via QR",
        "The server never mediates trust",
        "forward-only",
        "128 bits of entropy",
        "no operator reset",
    ):
        assert phrase in text, phrase


def test_the_roadmap_m1_klaar_line_points_at_this_spec_without_a_version_claim():
    # v2.9.0 bump: M1 moved from the track-M table row to the "**Klaar:** M1 ..."
    # paragraph (the spec itself is still PROPOSED, not implemented), so this
    # guard follows the row to its new home instead of pinning the old table.
    roadmap = (ROOT / "docs" / "ROADMAP.md").read_text(encoding="utf-8")
    assert not [line for line in roadmap.splitlines() if line.startswith("| M1 |")]
    start = roadmap.index("**Klaar:** M1 (protocol en dreigingsmodel")
    segment = roadmap[start : roadmap.index("\n\n| # |", start)]
    assert "](SYNC-PROTOCOL.md)" in segment
    assert "PROPOSED" in segment
    assert "\u2705" not in segment


# M2 PR-A (additive): the slot layout, the HKDF transcript and the provider note frozen below.
# The envelope pins above are untouched; these pin the new sections so nothing drifts.
EXPECTED_SLOT = [
    ("magic", "0", "6"),
    ("version", "6", "1"),
    ("suite", "7", "1"),
    ("key_epoch", "8", "4"),
    ("recipient_id", "12", "16"),
    ("sender_id", "28", "16"),
    ("recipient_x25519_pub", "44", "32"),
    ("ephemeral_x25519_pub", "76", "32"),
    ("wrap_nonce", "108", "12"),
    ("wrapped_workspace_key", "120", "48"),
    ("signature", "168", "64"),
]


def _slot_rows() -> list[tuple[str, str, str, str]]:
    section = _section(PROTOCOL.read_text(encoding="utf-8"), "## Slot v1")
    rows = []
    for line in section.splitlines():
        match = re.match(r"^\|\s*`([^`]+)`\s*\|\s*([^|]+?)\s*\|\s*([^|]+?)\s*\|\s*(.*)\|\s*$", line)
        if match:
            rows.append(tuple(part.strip() for part in match.groups()))
    return rows


def test_slot_fields_offsets_and_sizes_are_frozen_contiguous_and_sum_to_232():
    rows = _slot_rows()
    assert [(name, offset, size) for name, offset, size, _ in rows] == EXPECTED_SLOT
    offsets = [int(offset) for _, offset, _, _ in rows]
    sizes = [int(size) for _, _, size, _ in rows]
    for offset, size, next_offset in zip(offsets, sizes, offsets[1:] + [232], strict=True):
        assert offset + size == next_offset, f"gap or overlap after offset {offset}"
    assert sum(sizes) == 232
    meanings = {name: meaning for name, _, _, meaning in rows}
    assert "= 1" in meanings["version"] and "= 1" in meanings["suite"]
    assert "bytes 0\u2013120" in meanings["wrapped_workspace_key"]
    assert "SHA-256(recipient Ed25519 public key)[0:16]" in meanings["recipient_id"]
    assert "SHA-256(pairing Ed25519 public key)[0:16]" in meanings["sender_id"]
    text = _normalized(PROTOCOL.read_text(encoding="utf-8"))
    assert "a slot is exactly 232 bytes" in text
    assert "genesis is epoch 1" in text


def test_the_hkdf_transcript_for_the_slot_wrap_is_pinned():
    text = _normalized(PROTOCOL.read_text(encoding="utf-8"))
    for phrase in (
        "OCSYNC1-slot-wrap-v1",
        "PRK = HMAC-SHA256(salt, IKM)",
        "salt = ephemeral_x25519_pub",
        "IKM = X25519(ephemeral_priv, recipient_x_pub)",
        "T(1) = HMAC-SHA256(PRK, info || 0x01)",
        "BE32(key_epoch)",
        "an all-zero agreement is refused before HKDF and before any unwrap",
    ):
        assert phrase in text, phrase


def test_the_provider_note_and_spike_gate_result_are_pinned():
    text = _normalized(PROTOCOL.read_text(encoding="utf-8"))
    for phrase in (
        "SyncCurveOps",
        "BouncyCastle lightweight",
        "org.bouncycastle:bcprov-jdk18on:1.87",
        "No JCE provider is registered",
        "hand-rolled on `HmacSHA256`",
        "7,281,023",
        "7,258,967",
        "headroom 1,107,585",
        "headroom 1,129,641",
    ):
        assert phrase in text, phrase
    # The additive M2 PR-A status note names the core files and the vector test.
    for phrase in (
        "M2 PR-A (additive note) implements the core crypto only",
        "test_sync_envelope_vectors.py",
    ):
        assert phrase in text, phrase


# M2 PR-B (additive): the relay section pins the endpoints and the duplicate
# decision so the server behaviour cannot drift from the page unnoticed.
def test_the_relay_section_pins_endpoints_duplicate_200_and_the_bootstrap_warning():
    text = _normalized(PROTOCOL.read_text(encoding="utf-8"))
    for phrase in (
        "PUT /api/sync/senders",
        "POST /api/sync/envelopes",
        "GET /api/sync/envelopes",
        "PUT /api/sync/slots",
        "GET /api/sync/slots",
        "X-Workspace-Id",
        "Duplicate delivery is a 200, not a 409",
        "duplicate: true",
        "Dedupe is on `message_id` alone",
        "defence-in-depth / DoS filter (unknown senders are refused",
        "not trust",
        "Retention and quota are consciously out of scope",
        "validated and then ignored",
        "highest epoch seen for the workspace in **both** envelopes and slots",
    ):
        assert phrase in text, phrase
    service = (ROOT / "src" / "openconnect" / "services" / "sync_relay.py").read_text(
        encoding="utf-8"
    )
    assert "Ed25519PublicKey.from_public_bytes" in service
    assert "AESGCM" not in service and "decrypt" not in service.lower()


# M2 PR-C1 (additive): the payload/conflict section pins the engine rules so the
# conflict tuple, the stamp clamp and the poison-cursor decision cannot drift.
def test_m2_c1_payload_and_engine_rules_are_pinned():
    text = _normalized(PROTOCOL.read_text(encoding="utf-8"))
    for phrase in (
        "Record set v1 is activities only",
        "one record per envelope",
        '"activities":[]',
        '"deleted":true',
        "equals the envelope's `sender_id`",
        "Backup.restore` is never called on a sync payload",
        "(stamp_ms, sender_id, message_id)",
        "lexicographically with unsigned bytes",
        "There is no field-level merging",
        "stamp = max(nowMs, lastStamp + 1)",
        "the cursor advances past a refused envelope",
        "poll-diff",
        "SHA-256 of `activityJson`",
        "the failed record's hash is **not** recorded",
        "sync is not enabled anywhere by this change",
        "atomic in one database transaction is PR-C2's schema work",
    ):
        assert phrase in text, phrase
    sync_dir = CORE / "sync"
    payload = (sync_dir / "SyncPayload.kt").read_text(encoding="utf-8")
    assert "KIND_ACTIVITY" in payload and "ConflictKey" in payload
    assert "activityHashHex" in payload
    engine = (sync_dir / "SyncEngine.kt").read_text(encoding="utf-8")
    for symbol in (
        "SyncTransport",
        "SyncStateStore",
        "SyncKeys",
        "SyncEngine",
        "InMemorySyncStore",
    ):
        assert symbol in engine, symbol
    assert "Backup.restore" not in engine


# M2 PR-C3 (additive): the daily/sleep kinds section pins identities, the
# no-tombstones rule and whole-record LWW so they cannot drift from the C1 pins above.
def test_m2_c3_daily_and_sleep_kinds_are_pinned():
    full = PROTOCOL.read_text(encoding="utf-8")
    text = _normalized(full)
    section = _section(full, "## Kinds in v1 (M2 PR-C3)")
    section_text = _normalized(section)
    for phrase in (
        "Kinds in v1 (M2 PR-C3)",
        "SyncPayload.KIND_DAILY",
        "SyncPayload.KIND_SLEEP",
        "SyncPayload.KIND_ACTIVITY",
        "Identity is the date",
        "DailySummary.date",
        "SleepSummary.date",
        "Daily and sleep have no tombstones",
        '"deleted":true',
        "refused fail-closed",
        "never sends a daily/sleep tombstone",
        "Whole-record last-writer-wins",
        "no field-level merging",
        "explicitly **not** copied here",
        "merges a pushed day's known fields onto the server's existing day",
        "Poll-diff over all records",
        "upsertDaily",
        "upsertSleep",
        "remain outside record set v1",
    ):
        assert phrase in text, phrase
    for phrase in (
        "Identity is the date",
        "no tombstones",
        "Whole-record last-writer-wins",
        "Poll-diff over all records",
    ):
        assert phrase in section_text, phrase
    sync_dir = CORE / "sync"
    payload = (sync_dir / "SyncPayload.kt").read_text(encoding="utf-8")
    for symbol in (
        "KIND_DAILY",
        "KIND_SLEEP",
        "encodeDaily",
        "encodeSleep",
        "dailyHashHex",
        "sleepHashHex",
    ):
        assert symbol in payload, symbol
    engine = (sync_dir / "SyncEngine.kt").read_text(encoding="utf-8")
    for symbol in (
        "upsertDaily",
        "upsertSleep",
        "listDaily",
        "listSleep",
        "encodeDaily",
        "encodeSleep",
    ):
        assert symbol in engine, symbol
    assert "Backup.restore" not in engine


# M2 PR-D1 (additive): the pairing-code, recovery-slot and flow sections frozen
# above pin the new formats before the core code that produces them lands.
EXPECTED_RECOVERY_SLOT = [
    ("magic", "0", "6"),
    ("version", "6", "1"),
    ("suite", "7", "1"),
    ("key_epoch", "8", "4"),
    ("signer_id", "12", "16"),
    ("salt", "28", "16"),
    ("wrap_nonce", "44", "12"),
    ("wrapped_workspace_key", "56", "48"),
    ("signature", "104", "64"),
]

EXPECTED_PAIRING_CODE_FIELDS = [
    "v",
    "relayBase",
    "senderEdPub",
    "fingerprint",
    "nonce",
    "recipientXPub",
    "ephemeralXPub",
]


def _recovery_slot_rows() -> list[tuple[str, str, str, str]]:
    section = _section(PROTOCOL.read_text(encoding="utf-8"), "## Recovery slot v1")
    rows = []
    for line in section.splitlines():
        match = re.match(r"^\|\s*`([^`]+)`\s*\|\s*([^|]+?)\s*\|\s*([^|]+?)\s*\|\s*(.*)\|\s*$", line)
        if match:
            rows.append(tuple(part.strip() for part in match.groups()))
    return rows


def test_m2_d1_pairing_code_format_is_pinned():
    full = PROTOCOL.read_text(encoding="utf-8")
    section = _section(full, "## Pairing code v1")
    rows = []
    for line in section.splitlines():
        match = re.match(r"^\|\s*`([^`]+)`\s*\|([^|]+)\|([^|]+)\|\s*$", line)
        if match:
            rows.append(match.group(1))
    assert rows == EXPECTED_PAIRING_CODE_FIELDS
    text = _normalized(full)
    for phrase in (
        "base64url encoding without padding of the compact",
        "64 lowercase hex characters",
        "base64url without padding, 16 bytes decoded",
        "base64url without padding, 32 bytes decoded",
        "fingerprint mismatch",
        "wrong recipient",
        "no slot for pairing",
        "bad slot signature",
        "never against the server",
        "registry",
        "4096 characters",
        "exactly these fields",
        "no missing and no extra field",
        "carries no workspace key and no private key",
        "createPairingSlot",
        "M2 PR-D1 (additive note) implements pairing, revocation and recovery in core, no UI",
    ):
        assert phrase in text, phrase
    sync_dir = CORE / "sync"
    pairing = (sync_dir / "SyncPairing.kt").read_text(encoding="utf-8")
    for symbol in (
        "object SyncPairing",
        "PairingOffer",
        "createPairingOffer",
        "parsePairingCode",
        "acceptPairing",
        "rotateEpoch",
        "CODE_VERSION",
    ):
        assert symbol in pairing, symbol
    recovery = (sync_dir / "SyncRecoverySlot.kt").read_text(encoding="utf-8")
    for symbol in (
        "object SyncRecoverySlot",
        "wrapRecovery",
        "unwrapRecovery",
        "OCSYNC1-recovery-wrap-v1",
    ):
        assert symbol in recovery, symbol


def test_m2_d1_recovery_slot_layout_is_frozen_contiguous_and_sums_to_168():
    rows = _recovery_slot_rows()
    assert [(name, offset, size) for name, offset, size, _ in rows] == EXPECTED_RECOVERY_SLOT
    meanings = {name: meaning for name, _, _, meaning in rows}
    offsets = [int(offset) for _, offset, _, _ in rows]
    sizes = [int(size) for _, _, size, _ in rows]
    for offset, size, next_offset in zip(offsets, sizes, offsets[1:] + [168], strict=True):
        assert offset + size == next_offset, f"gap or overlap after offset {offset}"
    assert sum(sizes) == 168
    assert "= 1" in meanings["version"] and "= 1" in meanings["suite"]
    assert '"OCREC1"' in meanings["magic"]
    assert "bytes 0\u201356" in meanings["wrapped_workspace_key"]
    assert "SHA-256(signer Ed25519 public key)[0:16]" in meanings["signer_id"]
    text = _normalized(PROTOCOL.read_text(encoding="utf-8"))
    assert "a recovery slot is exactly 168" in text
    for phrase in (
        "OCSYNC1-recovery-wrap-v1",
        "device that makes it, with that device's Ed25519 seed",
        "already knows",
        "unknown signer is refused before the signature",
        "signature **before**",
        "at least 128 bits of entropy",
        "32 lowercase hex characters",
        "exactly 32",
        "never travel to the relay",
        "no operator reset",
    ):
        assert phrase in text, phrase


def test_m2_d1_pairing_revocation_recovery_flows_are_pinned():
    full = PROTOCOL.read_text(encoding="utf-8")
    section = _section(full, "## Pairing, revocation and recovery flows")
    section_text = _normalized(section)
    for phrase in (
        "fresh ephemeral X25519 pair and a 16-byte nonce",
        "same flow, the live pairing object wraps",
        "probing epochs",
        "at most 64 epochs",
        "shared out of band before",
        "never the server registry",
        "per epoch in the vault",
        "epoch+1",
        "its own ephemeral",
        "per slot",
        "Forward-only, honestly",
        "an epoch≤revocation envelope still opens",
        "an epoch+1 envelope does not",
        "shown once (D2)",
        "A wrong code fails the GCM tag",
        "a tampered",
        "fails the signature",
    ):
        assert phrase in section_text, phrase
