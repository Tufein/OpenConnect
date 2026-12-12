"""M2 PR-A: Python makes the sync envelope and slot goldens; Kotlin must agree byte for byte.

This is the vector leverancier for the OCSYNC envelope and the OCSLOT slot in
``android/core/.../core/sync/`` (docs/SYNC-PROTOCOL.md). With fixed seeds and fixed random draws it
seals one envelope and wraps two slots (a peer slot and a self slot) with ``cryptography``, and the
Kotlin tests (``SyncEnvelopeTest``, ``SyncSlotTest``) reseal the same bytes from the same fixed
inputs and open these goldens. ``cryptography`` was dev-only for these tests in PR-A; since M2 PR-B
it is also a runtime dependency (the server relay verifies signatures with it and never opens
payloads — see services/sync_relay.py).
"""

import hashlib

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric.ed25519 import (
    Ed25519PrivateKey,
    Ed25519PublicKey,
)
from cryptography.hazmat.primitives.asymmetric.x25519 import (
    X25519PrivateKey,
    X25519PublicKey,
)
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.hkdf import HKDF
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat

# Fixed vector inputs, shared with the Kotlin tests. Ranges of bytes keep every draw recognisable.
WORKSPACE_KEY_ENVELOPE = bytes(range(0x20, 0x40))
SIGNER_SEED = bytes(range(0x00, 0x20))
ENVELOPE_EPOCH = 1
MESSAGE_ID = bytes(range(0x40, 0x50))
MESSAGE_KEY = bytes(range(0x70, 0x90))
PAYLOAD_NONCE = bytes(range(0x50, 0x5C))
WRAP_NONCE_ENVELOPE = bytes(range(0x60, 0x6C))
PLAIN = b"hello cercis sync envelope"
ENVELOPE_SENDER_ID = "56475aa75463474c0285df5dbf2bcab7"
ENVELOPE_GOLDEN = (
    "4f4353594e43010100000001404142434445464748494a4b4c4d4e4f56475aa75463474c0285df5dbf2bcab75"
    "05152535455565758595a5b003a606162636465666768696a6b92e5dfd887a50d22813d1dc769370d06f2861981c5"
    "88de4e832e33e3035c3db25816b1b36494ac1901ad50c70cd5db2b9326be3b2a21d50e27795e12909fc0cc3140f3c"
    "3619e2384a7e9139ccf54c900c9b58fea97ea6291fd28147fb219d52c32f7048ba581f63814a8ae1a81e6cf78e0d9"
    "d42510528bf35b56d90bb976b7eed6ed899cbefdd7f69d84847f8aca2cf3e81f6559daf43208f60a"
)

WORKSPACE_KEY_SLOT = bytes(range(0x21, 0x41))
PAIRING_SEED = bytes(range(0x80, 0xA0))
RECIPIENT_ED_SEED = bytes(range(0xA0, 0xC0))
RECIPIENT_X_PRIV = bytes(range(0xC0, 0xE0))
EPHEMERAL_PRIV_PEER = bytes(range(0xE0, 0x100))
WRAP_NONCE_SLOT = bytes(range(0x05, 0x11))
EPHEMERAL_PRIV_SELF = bytes(range(0x30, 0x50))
WRAP_NONCE_SELF = bytes(range(0x50, 0x5C))
PAIRING_SENDER_ID = "519cae93e93ad011d785355894405ed8"
RECIPIENT_ID = "a18112b0b7b4225ff30527e0f7cf7a1e"
SLOT_PEER_GOLDEN = (
    "4f43534c4f54010100000001a18112b0b7b4225ff30527e0f7cf7a1e519cae93e93ad011d785355894405ed8"
    "dc2cca31e8e43bbd91dff7e475cca3347eb478107d5bd765aba4ae4a30c35d44736845d54e87de09d6bb114aa70"
    "42c50a4a015bd9901d1a0026f5956533a151905060708090a0b0c0d0e0f1076da0060c07612bb5b347d787e0fdf2"
    "1df1fb7fb368a8421f15e54275d285073e0fb61c0ce925c0cf9f27669c766285ea1fd17ed2915eab3fcffffdfd6"
    "016b6e19a49f814a29679b60999adecda4cba21e618e0fcf3859b1f2fe04334d926d1b9355e9d77beff960d7fca"
    "aa1a76c6d07"
)
SLOT_SELF_GOLDEN = (
    "4f43534c4f54010100000001a18112b0b7b4225ff30527e0f7cf7a1ea18112b0b7b4225ff30527e0f7cf7a1e"
    "dc2cca31e8e43bbd91dff7e475cca3347eb478107d5bd765aba4ae4a30c35d4434e42d4af5ef94a07a3a84201b8"
    "89d4cd1a743cb27b11b6a10438a8feb8e5847505152535455565758595a5bef131e12ec5e8ba23f15df9f3652ff"
    "f26af128e4c0f39a0efe28d638e05addcfd3847f40e8586b8b83c791ddeeebe9eba832fc1c5bf471c056033d18e"
    "8c0fffdfa29d964cfef63136863bce47484980e60e2adbe9b11a6c7b231dd3fb627874504e5404dc562a00a34a9f"
    "62997cf4105"
)


def ed_public(seed: bytes) -> bytes:
    key = Ed25519PrivateKey.from_private_bytes(seed)
    return key.public_key().public_bytes(Encoding.Raw, PublicFormat.Raw)


def ed_sign(seed: bytes, message: bytes) -> bytes:
    return Ed25519PrivateKey.from_private_bytes(seed).sign(message)


def x_public(priv: bytes) -> bytes:
    key = X25519PrivateKey.from_private_bytes(priv)
    return key.public_key().public_bytes(Encoding.Raw, PublicFormat.Raw)


def x_agree(priv: bytes, pub: bytes) -> bytes:
    return X25519PrivateKey.from_private_bytes(priv).exchange(
        X25519PublicKey.from_public_bytes(pub)
    )


def sender_id(ed_pub: bytes) -> bytes:
    return hashlib.sha256(ed_pub).digest()[:16]


def hkdf_sha256(salt: bytes, ikm: bytes, info: bytes, length: int = 32) -> bytes:
    return HKDF(algorithm=hashes.SHA256(), length=length, salt=salt or bytes(32), info=info).derive(
        ikm
    )


def be32(value: int) -> bytes:
    return value.to_bytes(4, "big")


def seal_envelope(
    plain: bytes,
    workspace_key: bytes,
    signer_seed: bytes,
    epoch: int,
    message_id: bytes,
    message_key: bytes,
    nonce: bytes,
    wrap_nonce: bytes,
) -> bytes:
    head = bytearray()
    head += b"OCSYNC"
    head += bytes([1, 1])
    head += be32(epoch)
    head += message_id
    head += sender_id(ed_public(signer_seed))
    head += nonce
    head += (58).to_bytes(2, "big")
    head += wrap_nonce
    assert len(head) == 70
    wrapped = AESGCM(workspace_key).encrypt(wrap_nonce, message_key, bytes(head))
    before_ciphertext = bytes(head) + wrapped
    assert len(before_ciphertext) == 118
    body = before_ciphertext + AESGCM(message_key).encrypt(nonce, plain, before_ciphertext)
    return body + ed_sign(signer_seed, body)


def open_envelope(data: bytes, workspace_key: bytes, signer_pub: bytes) -> bytes:
    assert data[:6] == b"OCSYNC" and data[6] == 1 and data[7] == 1
    assert int.from_bytes(data[56:58], "big") == 58
    signed, signature = data[:-64], data[-64:]
    Ed25519PublicKey.from_public_bytes(signer_pub).verify(signature, signed)
    message_key = AESGCM(workspace_key).decrypt(data[58:70], data[70:118], data[:70])
    return AESGCM(message_key).decrypt(data[44:56], data[118:-64], data[:118])


def slot_hkdf_info(epoch: int, recipient_x_pub: bytes, ephemeral_pub: bytes) -> bytes:
    return b"OCSYNC1-slot-wrap-v1" + be32(epoch) + recipient_x_pub + ephemeral_pub


def wrap_slot(
    workspace_key: bytes,
    epoch: int,
    recipient_ed_pub: bytes,
    recipient_x_pub: bytes,
    pairing_seed: bytes,
    ephemeral_priv: bytes,
    wrap_nonce: bytes,
) -> bytes:
    ephemeral_pub = x_public(ephemeral_priv)
    agreement = x_agree(ephemeral_priv, recipient_x_pub)
    assert agreement != bytes(32)
    wrap_key = hkdf_sha256(
        ephemeral_pub, agreement, slot_hkdf_info(epoch, recipient_x_pub, ephemeral_pub)
    )
    head = bytearray()
    head += b"OCSLOT"
    head += bytes([1, 1])
    head += be32(epoch)
    head += sender_id(recipient_ed_pub)
    head += sender_id(ed_public(pairing_seed))
    head += recipient_x_pub
    head += ephemeral_pub
    head += wrap_nonce
    assert len(head) == 120
    body = bytes(head) + AESGCM(wrap_key).encrypt(wrap_nonce, workspace_key, bytes(head))
    assert len(body) == 168
    return body + ed_sign(pairing_seed, body)


def unwrap_slot(slot: bytes, recipient_x_priv: bytes, pairing_pub: bytes) -> bytes:
    assert len(slot) == 232 and slot[:6] == b"OCSLOT" and slot[6] == 1 and slot[7] == 1
    epoch = int.from_bytes(slot[8:12], "big")
    assert epoch != 0
    Ed25519PublicKey.from_public_bytes(pairing_pub).verify(slot[168:], slot[:168])
    recipient_x_pub, ephemeral_pub = slot[44:76], slot[76:108]
    agreement = x_agree(recipient_x_priv, ephemeral_pub)
    assert agreement != bytes(32)
    wrap_key = hkdf_sha256(
        ephemeral_pub, agreement, slot_hkdf_info(epoch, recipient_x_pub, ephemeral_pub)
    )
    return AESGCM(wrap_key).decrypt(slot[108:120], slot[120:168], slot[:120])


def test_envelope_golden_reseals_byte_identical_and_opens() -> None:
    golden = bytes.fromhex(ENVELOPE_GOLDEN)
    assert len(golden) == len(PLAIN) + 198
    resealed = seal_envelope(
        PLAIN,
        WORKSPACE_KEY_ENVELOPE,
        SIGNER_SEED,
        ENVELOPE_EPOCH,
        MESSAGE_ID,
        MESSAGE_KEY,
        PAYLOAD_NONCE,
        WRAP_NONCE_ENVELOPE,
    )
    assert resealed == golden
    assert open_envelope(golden, WORKSPACE_KEY_ENVELOPE, ed_public(SIGNER_SEED)) == PLAIN
    assert golden[28:44].hex() == ENVELOPE_SENDER_ID


def test_slot_golden_for_another_device_reseals_byte_identical_and_unwraps() -> None:
    golden = bytes.fromhex(SLOT_PEER_GOLDEN)
    assert len(golden) == 232
    resealed = wrap_slot(
        WORKSPACE_KEY_SLOT,
        1,
        ed_public(RECIPIENT_ED_SEED),
        x_public(RECIPIENT_X_PRIV),
        PAIRING_SEED,
        EPHEMERAL_PRIV_PEER,
        WRAP_NONCE_SLOT,
    )
    assert resealed == golden
    assert unwrap_slot(golden, RECIPIENT_X_PRIV, ed_public(PAIRING_SEED)) == WORKSPACE_KEY_SLOT
    assert golden[12:28].hex() == RECIPIENT_ID
    assert golden[28:44].hex() == PAIRING_SENDER_ID


def test_self_slot_golden_reseals_byte_identical_and_unwraps() -> None:
    golden = bytes.fromhex(SLOT_SELF_GOLDEN)
    assert len(golden) == 232
    resealed = wrap_slot(
        WORKSPACE_KEY_SLOT,
        1,
        ed_public(RECIPIENT_ED_SEED),
        x_public(RECIPIENT_X_PRIV),
        RECIPIENT_ED_SEED,
        EPHEMERAL_PRIV_SELF,
        WRAP_NONCE_SELF,
    )
    assert resealed == golden
    assert unwrap_slot(golden, RECIPIENT_X_PRIV, ed_public(RECIPIENT_ED_SEED)) == WORKSPACE_KEY_SLOT
    # A self slot names the same device as recipient and as pairing sender.
    assert golden[12:28] == golden[28:44]


def test_sender_id_expectations() -> None:
    assert sender_id(ed_public(SIGNER_SEED)).hex() == ENVELOPE_SENDER_ID
    assert sender_id(ed_public(PAIRING_SEED)).hex() == PAIRING_SENDER_ID
    assert sender_id(ed_public(RECIPIENT_ED_SEED)).hex() == RECIPIENT_ID


def test_hkdf_matches_rfc_5869_case_1() -> None:
    # The library HKDF the slot wrap uses agrees with the hand-rolled Kotlin one on the RFC answer.
    okm = hkdf_sha256(bytes(range(13)), bytes([0x0B] * 22), bytes(range(0xF0, 0xFA)), length=42)
    assert okm.hex() == (
        "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"
    )
