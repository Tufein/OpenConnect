# The sync protocol: encrypted envelope v1 and threat model (M1)

This page is the design for end-to-end encrypted sync between your own devices
(ROADMAP track M, gate Q1 in [ROADMAP.md](ROADMAP.md)). It pins the wire envelope
and names the attacker, the assets and the requirements first, before any sync
code exists (ROADMAP row M1). The implementation is later work: ROADMAP row M2
builds the sync engine, M3 the server as an encrypted relay and M4 key loss and
revocation. Nothing on this page is implemented yet, and no existing behaviour
changes here.

## Status and scope

- **PROPOSED v1, not implemented; existing /phone/push unchanged and is not E2E.**
  M1 is this document plus its doc-parity test
  (`tests/unit/test_sync_protocol.py`). There is no sync envelope, pairing or
  key-exchange code in the tree today, and this change adds none.
- The existing phone-to-server push keeps its current shape and is explicitly
  not end-to-end encrypted: the server reads plaintext open-format JSON (see
  *Existing anchors*). It is neither replaced nor re-lettered by this proposal.
- **Suite 1 is a single-person workspace with QR pairing** (owner default).
  One person pairs their own devices; an existing device introduces a new one
  out of band. Multi-person sharing is not claimed by suite 1.
- **OCENC is not adopted as the sync envelope.** The password-backup envelope
  is a precedent for layout and refusal rules, not the sync format (reasons in
  the anchors table below).
- Scope of v1 here: the envelope layout, the key/pairing/recovery/revocation
  design, and the threat model with requirements R1–R9. The record set inside
  the payload is defined by M2, not here.

## Existing anchors [EXISTING]

What follows exists on main today. This design builds on these pieces and says
so plainly where a piece cannot be reused.

| Anchor | Where (file + symbol) | What it gives this design | What it does not give |
|--------|-----------------------|---------------------------|-----------------------|
| Password-backup envelope **OCENC v1** — the precedent for layout and refusals | [OPEN-FORMAT.md](OPEN-FORMAT.md), *Protected backups*: magic `OCENC` at offset 0 (size 5), version at 5, PBKDF2 rounds big-endian at 6, salt 16 at 10, nonce 12 at 26, AES-256-GCM ciphertext+tag from 38, header as associated data. [BackupCrypto.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/BackupCrypto.kt): `BackupCrypto.encrypt`, `BackupCrypto.decrypt`, `VERSION` = 1, `HEADER_SIZE` = 38, `OVERHEAD`, `ITERATIONS` = 600_000, `MAX_ITERATIONS` = 10_000_000, `cipher` (`AES/GCM/NoPadding`), `pbkdf2` | Magic and version first; big-endian integer fields; the header authenticated as GCM associated data; a 16-byte tag; refuse a version higher than known and absurd work factors (rounds 0 or above 10 million) *before* doing the work | **Not reused as the sync envelope.** It is a password-derived symmetric seal (PBKDF2-HMAC-SHA256): anyone who has the password can both read *and forge* a file, so there is no sender authentication, no epoch, no revocation and no per-device key slot. A human password is also the wrong root of trust for device-to-device sync. M1 borrows its layout discipline, not its key model |
| OCENC test convention — the precedent for how M2 must test the sync envelope | [BackupCryptoTest.kt](../android/core/src/test/kotlin/nl/tufein/openconnect/core/BackupCryptoTest.kt): `pbkdf2 gives the published answers`, wrong-password refusal, byte-corruption refusal in header/content/tag, truncated file refusal, newer-version refusal, absurd-rounds refusal, and `a file made by another implementation still opens` (Python-produced golden vector opened by Kotlin) | The reject-case list M2 must mirror for `OCSYNC` (see *Refusals* below), and a cross-implementation golden-vector rule so the description and the code cannot drift | It tests a single-file backup, not sender signatures, epochs or replay; M2 needs those cases on top |
| Open format v1 — the payload | [OPEN-FORMAT.md](OPEN-FORMAT.md), *Layout* and *Versions*: `format` is always `"openconnect-backup"`, `version` is 1, optional fields may be added without a version change, a change an old reader would misread raises `version`, and Cercis refuses a higher version | **The payload form.** After decryption, a sync payload is open-format v1 JSON (R8). The envelope stays opaque and never interprets it | The open format itself is plaintext by design (it is meant to be read with `jq`); confidentiality must come from the envelope, not the format |
| Existing phone push — plaintext, **not E2E** | [HOME-SERVER.md](HOME-SERVER.md), *The request*: `POST /api/phone/push`, `Authorization: Bearer <OPENCONNECT_PHONE_TOKEN>`, `Content-Encoding: gzip`, open-format JSON body. [routes_api.py](../src/openconnect/web/routes_api.py): `phone_push` (route `/phone/push`, bearer check `_phone_token_ok`). [phone_push.py](../src/openconnect/services/phone_push.py): `push`, `decode_body` (gzip then JSON), `apply_push` | A working phone-to-own-server path whose payload shape (open format, gzip, bearer token, HTTPS-only) is the thing Q1 says does **not** satisfy end-to-end encryption: the server stores readable health data | **Explicitly not E2E and unchanged by M1.** The relay/server can read the records; a bearer token authenticates the phone to the server, it gives no confidentiality from the server and no sender signature. Suite 1 sync must not be described as this push |
| Device-local secret vault — precedent for key storage, not key exchange | [SecretCipher.kt](../android/app/src/main/kotlin/nl/tufein/openconnect/data/SecretCipher.kt): `SecretCipher.encrypt`/`decrypt`. [KeystoreSecretCipher.kt](../android/app/src/main/kotlin/nl/tufein/openconnect/data/KeystoreSecretCipher.kt): `KeystoreSecretCipher`, AES-256-GCM (`AES/GCM/NoPadding`), key alias `openconnect_secret_vault` that never leaves the Android Keystore | A device can keep its own private keys and wrapped keys under a platform key that never leaves the device | It is **device-local vault only**: no pairing, no key exchange, no way for a second device to learn a key. Sync needs the slot design below on top of local storage |

There is no existing sync envelope, pairing flow, X25519 or Ed25519 code in the
tree (verified by a tree-wide search for `OCSYNC`, `X25519` and `Ed25519` on
main: no hits). Everything from the next heading down is **[DESIGN]**.

## Envelope v1 [DESIGN]

One message is one envelope. The payload is opaque bytes to the envelope; M2
defines which records a message carries, in open-format v1 JSON form (R8).

| Field | Offset | Size | Value / meaning |
|-------|--------|------|-----------------|
| `magic` | 0 | 6 | `"OCSYNC"` — the letters O C S Y N C |
| `version` | 6 | 1 | `= 1` in v1; an unknown or higher version is rejected before decryption |
| `suite` | 7 | 1 | `= 1` in v1: AES-256-GCM + X25519/HKDF-SHA256 + Ed25519; an unknown suite is rejected before decryption |
| `key_epoch` | 8 | 4 | Unsigned big-endian epoch of the workspace key; a value lower than the highest epoch already seen is rejected (anti-rollback) |
| `message_id` | 12 | 16 | Random per message; the idempotency key — delivering the same message again applies it at most once |
| `sender_id` | 28 | 16 | `SHA-256(sender Ed25519 public key)[0:16]`; identifies the paired sender whose public key must verify the signature |
| `nonce` | 44 | 12 | AES-GCM nonce for the payload ciphertext; never reused under the same message key (the message key is fresh per message) |
| `header_len` | 56 | 2 | Unsigned big-endian length of the fixed header, `= 58` in v1 |
| `wrap_nonce` | 58 | 12 | AES-GCM nonce for wrapping the message key |
| `wrapped_message_key` | 70 | 48 | 32-byte message key + 16-byte tag, AES-256-GCM under the workspace key, with associated data = bytes 0–70 |
| `ciphertext+tag` | 118 | n+16 | Payload ciphertext (n bytes) + 16-byte tag, AES-256-GCM under the message key, with associated data = bytes 0–118 |
| `signature` | 118+n | 64 | Ed25519 signature over everything before it (bytes 0 to the end of `ciphertext+tag`), by the sender device; the last 64 bytes of the message |

Fixed-field arithmetic: the fields from `magic` through `header_len` are
contiguous and sum to the header length, 58 bytes (6+1+1+4+16+16+12+2 = 58),
and everything before the ciphertext (`magic` through
`wrapped_message_key`) is 118 bytes. **Total overhead is 198 bytes plus the
plaintext**: 118 fixed bytes before the ciphertext, plus the ciphertext's
16-byte tag, plus the 64-byte signature (118 + 16 + 64 = 198). A message is
therefore never shorter than 198 bytes.

Receive order — fail closed, cheapest and safest checks first:

1. Parse `magic` and `header_len`; refuse a **truncated** message (shorter
   than 198 bytes, or inconsistent with `header_len`) before any other work.
2. Refuse an unknown version and an unknown suite before decryption.
3. Refuse a rollback epoch: a `key_epoch` lower than the highest epoch seen
   for this workspace, and a revoked sender for this epoch.
4. **Verify the Ed25519 signature first, then decrypt.** The signature covers
   every byte before it, so a tampered header, wrapped key or ciphertext fails
   here and is never decrypted or applied.
5. Unwrap the message key under the workspace key for `key_epoch` (associated
   data bytes 0–70); a wrong key fails the GCM tag.
6. Decrypt the ciphertext under the message key (associated data bytes 0–118).
7. Apply at most once per `message_id` (idempotency is M2's engine, R3).

### Refusals (fail-closed)

A receiver refuses — decrypts nothing, applies nothing — on each of:

- **unknown version** — `version` is not 1 (unknown or higher than known).
- **unknown suite** — `suite` is not 1, so the algorithm combination is not AES-256-GCM + X25519/HKDF-SHA256 + Ed25519.
- **truncated** — fewer than 198 bytes, a bad `magic`/`header_len`, or a length inconsistent with the layout above.
- **bad signature** — the Ed25519 signature over everything before it does not verify under the paired public key for `sender_id`.
- **rollback epoch** — `key_epoch` is lower than the highest epoch this device has seen for the workspace.
- **revoked sender** — `sender_id` is not a currently paired sender for this epoch (revoked, or never paired).
- **wrong key** — the workspace key for this epoch does not unwrap `wrapped_message_key`, or the message key does not open the ciphertext (tag failure).

## Key model, pairing, recovery and revocation [DESIGN]

- **Workspace key per epoch.** A random 32-byte workspace key exists per
  `key_epoch`. Message keys are random per message and are wrapped under the
  workspace key (envelope bytes 70–118), so possession of the epoch's
  workspace key is what a paired device needs — and all a revoked device must
  lose.
- **Per-device slot.** For each paired device and epoch, a slot stores:
  `device_id`, the device's ephemeral X25519 public key, a wrap nonce, the
  workspace key wrapped for that device (key agreement via X25519, key
  derivation via HKDF-SHA256 — suite 1), and an Ed25519 signature by the
  pairing (existing) device over the slot fields, binding the slot to that
  device. M2 pins the exact HKDF inputs and slot encoding; the fields above
  are the v1 minimum. Private keys stay in the device-local vault (see the
  anchors table); slots carry no private key.
- **Pairing via QR (out of band).** An existing device shows a one-time QR
  code carrying: the server (relay) address, the fingerprint of the existing
  device, an ephemeral X25519 public key and a one-time nonce. The new device
  uses that out-of-band material to establish its slot; the one-time nonce
  makes a photographed or replayed pairing message useless a second time.
  **The server never mediates trust**: it transports pairing and sync blobs,
  but trust roots in the QR contents and fingerprint, so a relay that swaps a
  pairing blob cannot substitute its own device. This is the suite-1
  single-person trust model: you pair your own devices, face to face via QR.
- **Revocation is epoch rotation, forward-only.** Revoking a device means
  epoch+1: a fresh random workspace key, fresh slots for every remaining
  device (and a re-wrapped recovery slot), signed under the new epoch. This
  must be stated honestly: **forward-only** — ciphertext and keys a revoked
  device already copied remain readable by it. Rotation protects epochs after
  the revocation; it cannot unread what was copied before. (R4)
- **Recovery without an operator.** A recovery slot wraps the workspace key
  under a key derived from a recovery code with at least 128 bits of entropy,
  printed/shown for the owner to keep offline. Losing every device is
  recoverable with the code alone; there is no operator reset and no server
  backdoor. M4 builds the recovery UX (R5); the code itself never travels to
  the relay.

## Threat model [DESIGN]

### Assets

- The plaintext records (activities with tracks, days, nights, body data).
- The workspace key per epoch, and each message key before use.
- Device private keys (Ed25519 identity/signing, X25519 agreement) on each device.
- Integrity and order of the record set: no forged, dropped-in, replayed or rolled-back records applied as if genuine.

### Adversaries

- **Passive eavesdropper** — sees traffic between devices and the relay, learns sizes and timing.
- **Active man-in-the-middle** — can modify, inject or replay traffic in transit.
- **Malicious relay** — the own server as transport/storage: it sees ciphertext plus metadata (sender, epoch, sizes, timing) and can drop, reorder, replay or roll back messages, or swap pairing blobs.
- **Stolen, locked device** — attacker has the hardware powered off or the app locked; private keys sit in the device-local vault.
- **Revoked device** — formerly paired, now cut off by epoch rotation; it keeps whatever it copied while paired.
- **Malicious paired device** — a device that is (or was legitimately) paired: it can read everything its epoch's workspace key opens. **This design cannot prevent a paired reader from reading**; pairing is the trust decision.

### Requirements

| ID | Requirement | Guarded later by |
|----|-------------|------------------|
| R1 | **End-to-end confidentiality**: record plaintext is readable only on paired devices; a relay or eavesdropper sees ciphertext only | M2 envelope test (ciphertext reveals no payload bytes) and M3 fake-relay integration test (relay stores/serves only ciphertext) |
| R2 | **Sender authentication before decryption**: verify the sender's Ed25519 signature before decrypting or applying anything | M2 bad-signature and tamper tests (no decrypt/apply on a bad signature) |
| R3 | **Anti-replay and anti-rollback**: `key_epoch` never goes backwards and each `message_id` applies at most once, even if a relay replays or reorders | M2 epoch/message-id tests (rollback epoch refused; duplicate delivery idempotent) |
| R4 | **Revocation with rotation**: revoking a device rotates to epoch+1 with a new workspace key and new slots, forward-only | M4 revoked-device test (revoked device cannot open later epochs; honest forward-only limit documented) |
| R5 | **Recovery without an operator**: a recovery code of at least 128 bits of entropy unwraps the workspace key with no server/operator reset | M4 lost-device test (all devices gone, recovery code alone restores; no operator path exists) |
| R6 | **Fail-closed on unknown version/suite**: unknown envelope version or suite is refused before decryption, never guessed at | M2 refusal tests (unknown version, unknown suite, truncated) |
| R7 | **No keys in relay requests**: no workspace key, message key, private key or recovery material ever appears in a request to the relay | M3 integration test (the key never appears in a relay request; fake relay sees ciphertext only) |
| R8 | **Payload is open format v1**: after decryption the payload is open-format v1 JSON, the contract of [OPEN-FORMAT.md](OPEN-FORMAT.md) | M2/M3 test (decrypted payload parses as open format v1; envelope treats payload as opaque) |
| R9 | **Metadata leak is named**: what the relay unavoidably sees (sender, epoch, message sizes and timing) is stated, not hidden by omission | M3 relay test asserts only the named metadata is visible, and this section remains the statement of the leak |

### Non-goals

- Hiding metadata: sender, epoch, message timing and message size are visible
  to the relay and to an eavesdropper. Padding/traffic shaping is not claimed.
- Availability against a refusing relay: a relay that drops or withholds
  messages can deny sync. Detection of tampering is claimed; delivery is not.
- A stolen **unlocked** device: whoever holds an unlocked, paired device holds
  its keys. Only the locked-device case is in the model.
- Quantum resistance: suite 1 is classical (X25519, Ed25519, AES-256-GCM,
  HKDF-SHA256). No post-quantum claim is made.

Gate Q1 (ROADMAP.md) requires exactly this shape before sync ships: relay sees
no readable health data, deletion/conflict rules are fixed, a lost device can
be revoked and a recovery route needs no operator — evidence M1–M5. M5 (two
devices in CI plus a dated real-device trial) is the later proof consumer of
this design, not part of M1.

## What M2, M3 and M4 must guarantee

| Milestone | Must guarantee |
|-----------|----------------|
| M2 — sync engine | Implement Envelope v1 byte-for-byte (offsets, AD slices, verify-then-decrypt order), mirror the OCENC reject cases plus the refusals above, and make apply idempotent per `message_id` with the fixed conflict rule per record — R1, R2, R3, R6, R8 (ROADMAP row M2) |
| M3 — own server as encrypted relay | Upload/fetch/store ciphertext only, keep existing server functions separate, and prove no key material is ever in a relay request — R1, R7, R9 (ROADMAP row M3) |
| M4 — key loss and revocation | Build the QR pairing UX, epoch-rotation revocation and the recovery-code UX with no operator reset, and document the forward-only limit — R4, R5 (ROADMAP row M4) |

## How it is guarded

- `test_sync_protocol.py` ([test_sync_protocol.py](../tests/unit/test_sync_protocol.py)):
  this page cannot drift unnoticed — the envelope fields, offsets and sizes
  are frozen and must sum to the 58-byte header and the 198-byte overhead,
  version 1 and suite 1 are pinned with their refuse-before-decrypt rules,
  R1–R9 are each exactly one row with a guard, the refusal list is frozen,
  and the existing anchors named above must still exist in the code and docs.
- M1 intentionally has no production-code guard: there is no sync code to
  guard yet. M2 adds the envelope implementation tests (including a
  cross-implementation golden vector, following the OCENC precedent in
  [BackupCryptoTest.kt](../android/core/src/test/kotlin/nl/tufein/openconnect/core/BackupCryptoTest.kt)).

See also [OPEN-FORMAT.md](OPEN-FORMAT.md) for the payload format and the OCENC
precedent, [HOME-SERVER.md](HOME-SERVER.md) for the existing non-E2E push, and
[ROADMAP.md](ROADMAP.md) rows M1–M5 and gate Q1 for the milestone order.
