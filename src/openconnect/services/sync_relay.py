"""M2 PR-B: the own server as an encrypted relay for sync envelopes and slots.

The server stores opaque blobs only. It parses the frozen v1 headers
(docs/SYNC-PROTOCOL.md), checks that the named sender is registered, verifies
the Ed25519 signature with ``cryptography`` and enforces the epoch rules
server-side. It never opens the payload: there is deliberately no symmetric
seal or open operation anywhere in this module, so a reviewer can grep this
file and prove the relay stays blind. Sender registration is a
defence-in-depth / DoS filter, not trust: the first registration is only
bearer-gated, and real trust comes from the QR public keys paired on the
devices themselves (PR-D1).
"""

from __future__ import annotations

import base64
import binascii
import re
from dataclasses import dataclass

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey

ENVELOPE_MAGIC = b"OCSYNC"
SLOT_MAGIC = b"OCSLOT"
VERSION = 1
SUITE = 1
ENVELOPE_MIN_BYTES = 198
ENVELOPE_HEADER_LEN = 58
SLOT_BYTES = 232
SLOT_SIGNED_BYTES = 168

_WORKSPACE_ID_RE = re.compile(r"[0-9a-fA-F]{32}")
_SENDER_ID_RE = re.compile(r"[0-9a-fA-F]{32}")


class RelayError(Exception):
    """A relay refusal with the HTTP status the route must answer."""

    def __init__(self, status_code: int, detail: str) -> None:
        super().__init__(detail)
        self.status_code = status_code
        self.detail = detail


@dataclass(frozen=True)
class ParsedEnvelope:
    epoch: int
    message_id: bytes
    sender_id: bytes


@dataclass(frozen=True)
class ParsedSlot:
    epoch: int
    recipient_id: bytes
    sender_id: bytes


@dataclass(frozen=True)
class EnvelopeOutcome:
    seq: int
    duplicate: bool


def validate_workspace_id(value: str | None) -> str:
    """The workspace header is a client-generated 16-byte hex id (32 chars)."""
    if value is None or not _WORKSPACE_ID_RE.fullmatch(value):
        raise RelayError(422, "X-Workspace-Id must be a 32-character hex id")
    return value.lower()


def parse_envelope(data: bytes) -> ParsedEnvelope:
    if len(data) < ENVELOPE_MIN_BYTES:
        raise RelayError(422, "envelope is truncated")
    if data[:6] != ENVELOPE_MAGIC:
        raise RelayError(422, "envelope magic is not OCSYNC")
    if data[6] != VERSION:
        raise RelayError(422, "unknown envelope version")
    if data[7] != SUITE:
        raise RelayError(422, "unknown envelope suite")
    epoch = int.from_bytes(data[8:12], "big")
    if epoch < 1:
        raise RelayError(422, "envelope epoch must be at least 1")
    if int.from_bytes(data[56:58], "big") != ENVELOPE_HEADER_LEN:
        raise RelayError(422, "envelope header length is not 58")
    return ParsedEnvelope(epoch=epoch, message_id=data[12:28], sender_id=data[28:44])


def parse_slot(data: bytes) -> ParsedSlot:
    if len(data) != SLOT_BYTES:
        raise RelayError(422, "slot must be exactly 232 bytes")
    if data[:6] != SLOT_MAGIC:
        raise RelayError(422, "slot magic is not OCSLOT")
    if data[6] != VERSION:
        raise RelayError(422, "unknown slot version")
    if data[7] != SUITE:
        raise RelayError(422, "unknown slot suite")
    epoch = int.from_bytes(data[8:12], "big")
    if epoch < 1:
        raise RelayError(422, "slot epoch must be at least 1")
    return ParsedSlot(epoch=epoch, recipient_id=data[12:28], sender_id=data[28:44])


def verify_signature(pubkey: bytes, signed: bytes, signature: bytes) -> bool:
    try:
        Ed25519PublicKey.from_public_bytes(pubkey).verify(signature, signed)
    except (InvalidSignature, ValueError):
        return False
    return True


def validate_sender_registration(payload: object) -> tuple[str, bytes]:
    """Validate a PUT /senders body; the epoch is checked and then ignored.

    The planner schema for ``sync_senders`` has no epoch column (epochs live
    on envelopes and slots), so a valid epoch is accepted and not stored.
    """
    if not isinstance(payload, dict):
        raise RelayError(422, "sender registration must be a JSON object")
    sender_id = payload.get("sender_id")
    if not isinstance(sender_id, str) or not _SENDER_ID_RE.fullmatch(sender_id):
        raise RelayError(422, "sender_id must be a 32-character hex id")
    pubkey_b64 = payload.get("pubkey_b64")
    if not isinstance(pubkey_b64, str):
        raise RelayError(422, "pubkey_b64 must be a base64 string of 32 bytes")
    try:
        pubkey = base64.b64decode(pubkey_b64, validate=True)
    except (binascii.Error, ValueError) as exc:
        raise RelayError(422, "pubkey_b64 is not valid base64") from exc
    if len(pubkey) != 32:
        raise RelayError(422, "pubkey must be exactly 32 bytes")
    epoch = payload.get("epoch")
    if not isinstance(epoch, int) or isinstance(epoch, bool) or epoch < 1:
        raise RelayError(422, "epoch must be an integer of at least 1")
    return sender_id.lower(), pubkey


def accept_envelope(repo, workspace_id: str, data: bytes, received_at: str) -> EnvelopeOutcome:
    """Sender-known and signature checks, then the atomic store decides.

    The store method re-checks the epoch rollback rule and the message_id
    duplicate rule inside one transaction, in that order.
    """
    parsed = parse_envelope(data)
    sender_id = parsed.sender_id.hex()
    pubkey = repo.sync_sender_pubkey(workspace_id, sender_id)
    if pubkey is None:
        raise RelayError(403, "unknown sender")
    if not verify_signature(pubkey, data[:-64], data[-64:]):
        raise RelayError(422, "envelope signature does not verify")
    outcome, seq = repo.store_sync_envelope(
        workspace_id,
        parsed.message_id.hex(),
        sender_id,
        parsed.epoch,
        data,
        received_at,
    )
    if outcome == "rollback":
        raise RelayError(422, "epoch is below the highest epoch seen for this workspace")
    return EnvelopeOutcome(seq=seq, duplicate=outcome == "duplicate")


def accept_slot(repo, workspace_id: str, data: bytes) -> tuple[ParsedSlot, str]:
    """Layout, sender-known and signature checks, then the atomic store."""
    parsed = parse_slot(data)
    pubkey = repo.sync_sender_pubkey(workspace_id, parsed.sender_id.hex())
    if pubkey is None:
        raise RelayError(403, "unknown sender")
    if not verify_signature(pubkey, data[:SLOT_SIGNED_BYTES], data[SLOT_SIGNED_BYTES:]):
        raise RelayError(422, "slot signature does not verify")
    outcome = repo.store_sync_slot(
        workspace_id, parsed.recipient_id.hex(), parsed.epoch, parsed.sender_id.hex(), data
    )
    return parsed, outcome
