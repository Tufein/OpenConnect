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
- **M2 PR-A (additive note) implements the core crypto only:** `SyncEnvelope` and
  `SyncSlot` under `android/core/.../core/sync/` plus their tests and the Python
  vector test (`tests/unit/test_sync_envelope_vectors.py`). No server code, no app
  wiring and no queue/pairing flow lands with it; PR-B and PR-C do that. The pins
  above this bullet are unchanged.
- **M2 PR-C1 (additive note) implements the core engine only, activities only:**
  [SyncPayload.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/sync/SyncPayload.kt) and
  [SyncEngine.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/sync/SyncEngine.kt)
  plus their tests. No schema change, no worker, no HTTP transport, no UI and no server change lands with
  it, and sync is not enabled anywhere by this change; PR-C2 persists the state and wires the transport.
- **M2 PR-C2 (additive note) wires the engine into the app:** schema 16 keeps the
  engine's state in the app database (ledger, applied messages, cursor, paired
  senders) with one transaction per envelope, `UrlConnectionSyncTransport`
  speaks the relay endpoints below over HTTPS with the existing home-server
  address and phone token, device keys live in the secret vault, and a
  periodic worker runs the round. Device sync is **off by default** behind its
  own switch (no UI in C2), and no pairing flow, daily or sleep records land
  in C2.
- **M2 PR-D2 (additive note) puts the pairing, revocation and recovery on screen, no format change:**
  the card *Sync between apparaten* in Settings
  ([DeviceSyncCard.kt](../android/app/src/main/kotlin/nl/tufein/openconnect/ui/DeviceSyncCard.kt), with its
  state in [DeviceSyncCardController.kt](../android/app/src/main/kotlin/nl/tufein/openconnect/sync/DeviceSyncCardController.kt))
  binds the switch to `DeviceSyncController.enable()`/`disable()`, shows the outcome of a round or a step
  in the words of `DeviceSyncOutcome`, and walks the two pairing routes, the paired-device list with a
  revoke button each, and the recovery code. The controller gains three read-only seams
  (`deviceIdentity()`, `pairedDevices()`, `createRecovery()`); the pairing-code, slot and recovery-slot
  formats below are untouched, no server change and no crypto change land with it.
  **The pairing route is copy-and-paste, not scan:** the new device shows its public keys as a request, the
  existing device pastes that request and hands back the pairing code and the workspace id, and the new
  device pastes both back. The pairing code is also drawn as a QR image
  ([PairingQrCode.kt](../android/app/src/main/kotlin/nl/tufein/openconnect/ui/PairingQrCode.kt), ZXing core
  writer only) so a phone held next to the other one can be read by a camera *the other phone* runs: there
  is no camera permission in this app and the app never reads a code. The recovery code and its slot are
  shown once and are written nowhere.
- **M2 PR-D1 (additive note) implements pairing, revocation and recovery in core, no UI:**
  [SyncPairing.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/sync/SyncPairing.kt) and
  [SyncRecoverySlot.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/sync/SyncRecoverySlot.kt)
  plus the controller seams in `DeviceSyncController`. The pairing-code and recovery-slot formats below are
  frozen by this change before the code that produces them; no server change, no QR/camera work and no UI
  land with it (the relay's immutable-slot contract above is unchanged).
- **M2 PR-C3 (additive note) extends the same motor with daily and sleep kinds:**
  [SyncPayload.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/sync/SyncPayload.kt) and
  [SyncEngine.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/sync/SyncEngine.kt)
  now also carry `daily` and `sleep` records (see *Kinds in v1 (M2 PR-C3)* below). No schema
  change, no worker, UI or server change lands with it; the C2 worker runs the same
  `syncOnce` round, which now covers the new kinds by itself.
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

## Slot v1: the per-device wrap

One paired device and one epoch get one slot of a fixed 232 bytes. The workspace
key is wrapped for that device's X25519 public key and the whole slot is signed by
the pairing (existing) device, binding the slot to that device. A device pairing
itself in makes its own slot the same way, with itself as both recipient and
pairing sender; genesis is epoch 1, and a slot never carries epoch 0.

| Field | Offset | Size | Value / meaning |
|-------|--------|------|-----------------|
| `magic` | 0 | 6 | `"OCSLOT"` — the letters O C S L O T |
| `version` | 6 | 1 | `= 1` in v1; an unknown or higher version is rejected before unwrapping |
| `suite` | 7 | 1 | `= 1` in v1: AES-256-GCM + X25519/HKDF-SHA256 + Ed25519; an unknown suite is rejected before unwrapping |
| `key_epoch` | 8 | 4 | Unsigned big-endian epoch of the wrapped workspace key; `0` is refused (genesis is 1) |
| `recipient_id` | 12 | 16 | `SHA-256(recipient Ed25519 public key)[0:16]`; names the device this slot is for |
| `sender_id` | 28 | 16 | `SHA-256(pairing Ed25519 public key)[0:16]`; names the pairing device whose signature must verify |
| `recipient_x25519_pub` | 44 | 32 | The recipient device's X25519 public key, the agreement peer of the wrap |
| `ephemeral_x25519_pub` | 76 | 32 | The one-off X25519 public key of this slot's wrap |
| `wrap_nonce` | 108 | 12 | AES-GCM nonce for wrapping the workspace key |
| `wrapped_workspace_key` | 120 | 48 | 32-byte workspace key + 16-byte tag, AES-256-GCM under the HKDF wrap key below, with associated data = bytes 0–120 |
| `signature` | 168 | 64 | Ed25519 signature by the pairing device over bytes 0–168 |

Fixed-field arithmetic: the fields from `magic` through `wrap_nonce` are
contiguous and sum to 120 bytes (6+1+1+4+16+16+32+32+12 = 120), then the
48-byte wrapped key, then the 64-byte signature: **a slot is exactly 232 bytes**
(120 + 48 + 64 = 232).

Receive order for a slot — fail closed, signature before any agreement:

1. Refuse a slot that is not exactly 232 bytes, a bad `magic`, version or suite,
   or epoch 0, before any other work.
2. Look up the pairing sender by `sender_id`; an unknown or revoked sender is
   refused here, before the signature is asked for and before any agreement.
3. **Verify the Ed25519 signature first**, over bytes 0–168.
4. Compute the X25519 agreement with the ephemeral public key; an all-zero
   agreement is refused before any unwrap (a small-order peer public key).
5. Derive the wrap key with HKDF-SHA256 (next section) and unwrap the workspace
   key (associated data bytes 0–120); a wrong recipient key fails the GCM tag.

## HKDF transcript for the slot wrap

The wrap key is HKDF-SHA256 (RFC 5869, hand-rolled on HMAC-SHA256 in
[SyncCrypto.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/sync/SyncCrypto.kt))
over the ephemeral agreement, with the ephemeral public key as salt:

- `PRK = HMAC-SHA256(salt, IKM)` with `salt = ephemeral_x25519_pub` and
  `IKM = X25519(ephemeral_priv, recipient_x_pub)` (an empty salt would be 32 zero bytes);
- `T(1) = HMAC-SHA256(PRK, info || 0x01)`, the wrap key is the first 32 bytes, where
  `info = "OCSYNC1-slot-wrap-v1" || BE32(key_epoch) || recipient_x_pub || ephemeral_pub`
  — the ASCII prefix `OCSYNC1-slot-wrap-v1`, the epoch as unsigned big-endian BE32
  (`key_epoch`), then the recipient public key, then the ephemeral public key,
  concatenated in that order with no separators;
- if `IKM` is all zero bytes the wrap is refused first: an all-zero agreement is
  refused before HKDF and before any unwrap, on the wrapping side and on the receiving side alike.

## Provider note (M2 PR-A)

The curve operations live behind the internal `SyncCurveOps` seam in
[SyncCrypto.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/sync/SyncCrypto.kt):
raw 32-byte values only (an Ed25519 seed, never an expanded key; an X25519 scalar;
raw public keys derived from the seed or scalar in that one place). The implementation
is BouncyCastle lightweight (`org.bouncycastle.crypto.*`, dependency
`org.bouncycastle:bcprov-jdk18on:1.87`, an exact pin) and nothing else: No JCE
provider is registered, and HKDF-SHA256 is hand-rolled on `HmacSHA256`, not taken
from a library HKDF. The APK spike-gate for this dependency (dependency only,
minified release builds, budget 8,388,608 bytes) measured 7,281,023 bytes on the
GitHub channel (headroom 1,107,585 bytes) and 7,258,967 bytes on the store channel
(headroom 1,129,641 bytes) — green against the stop rule (over budget, or under
512 KiB of headroom on either channel), so the implementation proceeded behind the
seam. The envelope and slot code is in
[SyncEnvelope.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/sync/SyncEnvelope.kt)
and [SyncSlot.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/sync/SyncSlot.kt),
guarded by `SyncEnvelopeTest`, `SyncSlotTest` and `SyncCryptoTest` plus the Python
vector test named in the status notes above. No server or app code uses it yet:
the existing /phone/push remains as described at the top of this page.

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

## Relay (M2 PR-B)

M2 PR-B lands the own server as an encrypted relay: it stores and serves the
opaque envelopes and slots above, enforces the signature, sender and epoch
rules server-side, and never decrypts anything. The relay code is
[sync_relay.py](../src/openconnect/services/sync_relay.py) (header parsing and
Ed25519 verification only — there is no payload-opening operation in that
module), the endpoints live in [routes_api.py](../src/openconnect/web/routes_api.py)
next to the unchanged phone push, and the blobs sit in `sync_senders`,
`sync_envelopes` and `sync_slots` in [db.py](../src/openconnect/storage/db.py).
The existing `/api/phone/push` is not changed by this.

Every relay endpoint uses the existing phone-token auth, ahead of every other
check: while `OPENCONNECT_PHONE_TOKEN` is unset the endpoint answers 404 (as
if it were not there); with a wrong or missing bearer token it answers 401
with `WWW-Authenticate: Bearer`. Every request also carries the required
`X-Workspace-Id` header, a client-generated 16-byte hex id (32 hex chars);
a missing or malformed header is a 422. There is no workspace authorisation
beyond the bearer token: the server is single-user, and the workspace id only
partitions stored blobs.

| Endpoint | Body / params | Answers |
|----------|---------------|---------|
| `PUT /api/sync/senders` | JSON `{sender_id` (32 hex), `pubkey_b64` (32 bytes), `epoch` (int ≥ 1)} | 201 new · 200 same pubkey again · 409 a different pubkey for a known `sender_id` (never overwritten) |
| `POST /api/sync/envelopes` | `application/octet-stream`, ≤ 25 MiB | 201 `{seq}` · 200 `{duplicate: true, seq}` for a known `message_id` |
| `GET /api/sync/envelopes` | `?after=<seq>&limit=<n>` (default 100, max 1000) | `{items: [{seq, epoch, sender_id, message_id, envelope_b64}], next_after}` |
| `PUT /api/sync/slots` | `application/octet-stream`, exactly 232 bytes | 201 new · 200 identical slot again · 409 different bytes for a known recipient+epoch |
| `GET /api/sync/slots` | `?epoch=<n>` (required) | `{items: [{recipient_id, epoch, slot_b64}]}` for exactly that epoch |

Check order for `POST /api/sync/envelopes`: bearer token → workspace header
format → body size (413 over 25 MiB) → header parse (magic `OCSYNC`, version
1, suite 1, `header_len` 58, epoch ≥ 1, length ≥ 198; else 422) → sender
known (else 403) → Ed25519 signature over everything before the last 64
bytes (else 422) → epoch rollback (else 422) → `message_id` duplicate →
store. The rollback rule compares against the highest epoch seen for the
workspace in **both** envelopes and slots. `PUT /api/sync/slots` follows the
same shape: layout (magic `OCSLOT`, version 1, suite 1, exactly 232 bytes,
epoch ≥ 1; else 422) → pairing sender (bytes 28–44) known (else 403) →
signature over bytes 0–168 (else 422) → idempotent store as in the table.

Two deliberate decisions are pinned by tests:

- **Duplicate delivery is a 200, not a 409.** Re-posting a `message_id` the
  workspace already has answers `{duplicate: true, seq}` with the original
  sequence number, so a retry after a timeout feels like success. Dedupe is
  on `message_id` alone (after the signature and rollback checks pass): the
  first stored bytes win, whatever a retry carries.
- **The sender `epoch` field is validated and then ignored.** The
  `sync_senders` schema has no epoch column by design; epochs live on the
  envelopes and slots themselves. Sender registration still requires an
  integer epoch ≥ 1 in the JSON body.

Bootstrap warning: the first `PUT /api/sync/senders` is only bearer-gated, so
anyone holding the phone token can register a sender id. The server registry
is a defence-in-depth / DoS filter (unknown senders are refused before any
signature work), **not trust**: real trust is the QR-paired public keys on
the devices themselves (PR-D1), and a registered pubkey is never silently
replaced (409 above). Retention and quota are consciously out of scope here;
blobs are kept until a later milestone sets a policy.

## Payload and engine (M2 PR-C1)

The engine in [SyncEngine.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/sync/SyncEngine.kt)
walks the relay and seals one record per envelope; the record inside is defined by
[SyncPayload.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/sync/SyncPayload.kt).
**Record set v1 is activities only**: a put and its tombstone, nothing else. Daily and sleep records are a
later kind (PR-C3), and samples, body, water, userData and blood pressure are explicitly outside v1.

Inside the envelope, after decryption, a payload is UTF-8 open-format v1 JSON with exactly one activity
record and one `sync` block:

```json
{"format":"openconnect-backup","version":1,"createdAt":"<ISO>","activities":[activityJson],"daily":[],"sleep":[],"sync":{"v":1,"kind":"activity","id":"<activity-id>","deleted":false,"updatedAt":"<ISO-ms>","senderId":"<32hex>"}}
```

Encoding reuses the existing `Backup.activityJson` serialisation (the layout `Backup.writePart` writes);
a tombstone is the same object with `"activities":[]` and `"deleted":true`. On receipt the sync block is
parsed **first** and checked against the envelope before any activity is read: `v` is 1, `kind` is
`"activity"`, `senderId` is 32 hex characters and equals the envelope's `sender_id`, `deleted` is a boolean,
and `updatedAt` parses. A sender mismatch, an unknown kind, a tombstone carrying an activity, a put
carrying zero or several activities, an activity whose id differs from the sync block's, non-empty
`daily`/`sleep`, or any missing or damaged sync-block field is refused fail-closed — counted, never
applied (`Backup.restore` is never called on a sync payload).

The conflict rule is fixed per `(kind, record_id)`: the tuple `(stamp_ms, sender_id, message_id)`,
compared lexicographically with unsigned bytes for the ids, and the greatest tuple wins. There is no
field-level merging: a losing put changes nothing and a losing tombstone deletes nothing, but a loser is
still marked as an applied message, terminally and deterministically, so a replay of it does nothing.
The stamp is the sender's clock in milliseconds, clamped per send as `stamp = max(nowMs, lastStamp + 1)`
with `lastStamp` in the sync state store (and raised when a higher stamp is seen), so one sender's stamps
never go backwards.

Pull walks the relay in sequence order, dedupes on `message_id` before opening, then opens and applies
(valid records only): a put is upserted, a tombstone trashes the locally active activity through
the existing trash semantics — never a hard delete. The poison decision is explicit: an envelope that is
refused at open or at payload validation (bad signature, unknown sender, rollback epoch, truncated, a
damaged payload) is counted in the report and **the cursor advances past a refused envelope**, so one
rotten envelope can never wedge the walk behind it; applied messages, the ledger entry and the highest
epoch seen travel with each outcome. In C1 all of that state is in-memory behind the `SyncStateStore`
interface; making apply-plus-ledger-plus-cursor atomic in one database transaction is PR-C2's schema work,
and no such claim is made here.

Push is a poll-diff, shaped after the existing home-server push but decided per record by hash: the
SHA-256 of `activityJson` in UTF-8 is compared with the ledger's hash, and a new or changed activity goes
out as a new put envelope — one record per envelope. A record the ledger knows and has not deleted that is
not locally active (trashed, or hard-gone after a trash purge) goes out as a tombstone; restoring an
activity from the trash makes its hash differ from the tombstone ledger and sends a put again. On a
transport network failure the batch stops and the failed record's hash is **not** recorded, so the next
tick sends it again; a duplicate answer from the relay (the 200 above) counts as success and marks the
ledger. The engine talks only to the `SyncTransport`, `SyncStateStore` and `SyncKeys` interfaces: there is
no HTTP transport, worker, schema change, UI switch or server change in C1, and `/phone/push` is untouched.

## Kinds in v1 (M2 PR-C3)

PR-C3 adds two kinds to the same payload and the same engine — `SyncPayload.KIND_DAILY` (`"daily"`) and
`SyncPayload.KIND_SLEEP` (`"sleep"`) next to `SyncPayload.KIND_ACTIVITY` (`"activity"`) — with no schema
change: the schema-16 ledger already keys records by a generic `kind` column, so `(kind, record_id)` simply
gains the new kinds. One record per envelope and the open-format v1 arrays stay as they are: a daily put
carries its one record in `daily` (the other arrays empty), a sleep put its one record in `sleep`, encoded
with the same `Backup.dailyJson` / `Backup.sleepJson` serialisation `Backup.writePart` writes.

- **Identity is the date.** An activity's record id is its activity id; a daily or sleep record's id is its
  date as an ISO string (`DailySummary.date` / `SleepSummary.date`, `yyyy-MM-dd`) — exactly the key the
  repositories already upsert by (one row per day). The sync block's `id` must equal that date, a payload
  whose record sits in the wrong array is refused, and sender/kind checks are the activity ones.
- **Daily and sleep have no tombstones.** There is no delete for a day or a night in the app, so there is
  nothing to sync as a deletion: a daily/sleep payload with `"deleted":true` is refused fail-closed, the
  engine never sends a daily/sleep tombstone, and a daily/sleep record a device does not (yet) hold is never
  read as a deletion of a peer's record. Only an activity tombstone exists, as in C1.
- **Whole-record last-writer-wins, deliberately simpler than phone push.** Per `(kind, record_id)` the same
  conflict tuple `(stamp_ms, sender_id, message_id)` decides, lexicographically greatest wins, and the
  winner's *complete* record replaces the loser's — there is no field-level merging. This is device-to-device
  sync, not the phone push: `phone_push` merges a pushed day's known fields onto the server's existing day
  (a field-level merge against a server copy), and that merge logic is explicitly **not** copied here.
  Sync instead takes or leaves the whole record, which is the simpler rule two equal devices can both apply.
- **Poll-diff over all records.** Push hashes every local record — activities, daily summaries and sleep
  summaries — with SHA-256 over `Backup.activityJson` / `Backup.dailyJson` / `Backup.sleepJson` in UTF-8
  (the canonical form the encode writes), and sends each absent or changed record as one new put envelope
  with its kind in the sync block. No window logic: the hash-diff runs over all local records. A network
  failure records no hash (the next tick sends the record again) and a duplicate-200 answer counts as
  success, exactly as in C1. Pull applies a winning daily record through `upsertDaily` and a winning sleep
  record through `upsertSleep`, inside the same per-envelope transaction as activities; the poison-cursor
  behaviour is unchanged. Samples, body, water, userData and blood pressure remain outside record set v1.

## Pairing code v1 (M2 PR-D1)

A pairing code is how an existing, paired device introduces a new device. It is
**not** a slot and it carries no workspace key and no private key: anyone who
reads the code learns public keys and a one-time nonce, and still cannot unwrap
the slot, which needs the new device's X25519 private key in its vault.

The code is UTF-8 JSON with exactly these fields, in this order when encoded
(decoding accepts any field order, but no missing and no extra field):

| Field | JSON type | Value / meaning |
|-------|-----------|-----------------|
| `v` | number | `= 1` in v1; any other value is refused (bad version) |
| `relayBase` | string | The pairing device's relay base address, non-blank; the new device's own configured address stays authoritative in v1 |
| `senderEdPub` | string | Pairing device's Ed25519 public key, base64url without padding, 32 bytes decoded |
| `fingerprint` | string | Full SHA-256 of `senderEdPub` as 64 lowercase hex characters (recomputed and compared on decode) |
| `nonce` | string | One-time pairing nonce, base64url without padding, 16 bytes decoded; a pairing code is single-use by intent |
| `recipientXPub` | string | The *new* device's X25519 public key, base64url without padding, 32 bytes decoded — the key the slot is wrapped for |
| `ephemeralXPub` | string | The pairing device's one-off X25519 public key for this pairing's slot wrap, base64url without padding, 32 bytes decoded |

The **code form** is the base64url encoding without padding of the compact
JSON's UTF-8 bytes. The code carries no epoch and no workspace id in v1
(frozen above): the new device finds its slot by probing epochs (see *Flows*
below), and the workspace partition is shared out of band before the fetch.

Decode refusal list (fail closed, before any slot is touched):

- **bad code** — not base64url without padding (padding `=` or a non-url
  alphabet character is refused), over 4096 characters, not UTF-8 JSON, a
  missing or extra field, a wrong JSON type, a blank `relayBase`, or a
  base64url field that does not decode to its frozen length.
- **bad version** — `v` is not 1.
- **fingerprint mismatch** — `fingerprint` is not exactly 64 lowercase hex
  characters, or is not the SHA-256 hex of the decoded `senderEdPub`.
- **wrong recipient** — the code's `recipientXPub` is not this device's own
  derived X25519 public key, or a candidate slot's `recipient_id` is not this
  device's sender id.
- **no slot for pairing** — no fetched slot binds this pairing: its
  `sender_id`, `recipient_id`, `recipient_x25519_pub` and `ephemeral_x25519_pub`
  must equal the code's pairing sender, this device, the code's
  `recipientXPub` and the code's `ephemeralXPub` respectively.
- **bad slot signature** — a binding slot's Ed25519 signature does not verify
  against the `senderEdPub` **from the code**, never against the server
  registry: the relay cannot substitute its own device, because a swapped-in
  signature only verifies under a key the code itself named out of band.

The ephemeral private key behind `ephemeralXPub` is drawn fresh per pairing by
the pairing device and never leaves the core pairing object that created the
code; making the slot is a method of that live object
(`createPairingSlot`), in the same call flow as creating the code. A code
string alone can never make a slot — parsing it gives public values only.

## Recovery slot v1 (M2 PR-D1)

A recovery slot is a second wrap of one epoch's workspace key, under a key
derived from a recovery code the owner keeps offline (see *Key model* above).
It is a new format with its own magic, frozen here before the code that
produces it. Size and offsets are analogous to the slot, minus the two X25519
public keys, plus a salt:

| Field | Offset | Size | Value / meaning |
|-------|--------|------|-----------------|
| `magic` | 0 | 6 | `"OCREC1"` — the letters O C R E C 1 |
| `version` | 6 | 1 | `= 1` in v1; an unknown or higher version is rejected before unwrapping |
| `suite` | 7 | 1 | `= 1` in v1: AES-256-GCM + HKDF-SHA256 + Ed25519; an unknown suite is rejected before unwrapping |
| `key_epoch` | 8 | 4 | Unsigned big-endian epoch of the wrapped workspace key; `0` is refused (genesis is 1) |
| `signer_id` | 12 | 16 | `SHA-256(signer Ed25519 public key)[0:16]`; names the device that made (and signed) this recovery slot |
| `salt` | 28 | 16 | Random HKDF salt for this recovery wrap, fresh per wrap |
| `wrap_nonce` | 44 | 12 | AES-GCM nonce for wrapping the workspace key |
| `wrapped_workspace_key` | 56 | 48 | 32-byte workspace key + 16-byte tag, AES-256-GCM under the HKDF wrap key below, with associated data = bytes 0–56 |
| `signature` | 104 | 64 | Ed25519 signature by the signer device over bytes 0–104 |

Fixed-field arithmetic: the fields from `magic` through `wrap_nonce` are
contiguous and sum to 56 bytes (6+1+1+4+16+16+12 = 56), then the 48-byte
wrapped key, then the 64-byte signature: **a recovery slot is exactly 168
bytes** (56 + 48 + 64 = 168).

The wrap key is HKDF-SHA256 (RFC 5869, the same hand-rolled `HkdfSha256` as
the slot wrap) with the slot's salt and the recovery code as input key
material: `salt = salt` (the 16-byte field above),
`IKM = codeBytes` (16 bytes), and
`info = "OCSYNC1-recovery-wrap-v1" || BE32(key_epoch)` — the ASCII prefix
`OCSYNC1-recovery-wrap-v1`, then the epoch as unsigned big-endian BE32
(`key_epoch`), concatenated with no separators; the wrap key is the first
32 bytes of the HKDF expand.

Who signs, and how the receiver verifies: the recovery slot is signed by the
device that makes it, with that device's Ed25519 seed (the same device whose
`signer_id` the slot carries). The receiver verifies the signature **before**
any HKDF unwrap, against a signer public key it already knows: a paired or own
public key from its local paired-senders store, or a public key supplied out
of band with the recovery material (the lost-every-device case, where there is
no store yet). An unknown signer is refused before the signature is asked
for; a signature that does not verify under the known key is refused next;
only then is the workspace key unwrapped. The recovery code itself and the
recovery slot never travel to the relay in v1: the relay's slot endpoint stays
the 232-byte `OCSLOT` contract above, unchanged, and a recovery slot is
offline material the owner keeps with the code.

The recovery code is 16 bytes (at least 128 bits of entropy) drawn from the
platform random source. Its human form is the existing lower-case hex
convention of this protocol's ids: **32 lowercase hex characters**. Decoding
trims surrounding whitespace, removes `-` and space separators (grouping is
for humans only), accepts upper- or lower-case, and then requires exactly 32
hex characters — anything else is refused as a bad recovery code before any
slot work. Encoding always emits the 32 lowercase hex characters with no
separators.

## Pairing, revocation and recovery flows (M2 PR-D1)

**Pairing (existing device introduces a new device).**

1. The new device's public keys are known to the existing device out of band
   (in v1 core they are call inputs; showing/scanning them is D2's work). The
   existing device draws a fresh ephemeral X25519 pair and a 16-byte nonce,
   and freezes them into a pairing code (format above) naming its own
   Ed25519 public key and fingerprint.
2. In the same flow, the live pairing object wraps the current epoch's
   workspace key for the new device (a normal `OCSLOT` slot whose ephemeral
   public key is the code's `ephemeralXPub`), and the slot is put to the relay
   (`PUT /api/sync/slots`, the unchanged endpoint). The ephemeral private key
   is wiped when the pairing object is dropped; it is never in the code.
3. The new device parses the code fail-closed (refusal list above), checks
   the fingerprint against `senderEdPub`, and checks `recipientXPub` is its
   own derived X25519 public key.
4. Slot fetch by probing epochs: the new device fetches `GET /api/sync/slots`
   for epoch 1, then 2, and so on (at most 64 epochs), stopping at the first
   epoch the relay answers empty; within one shared workspace the relay
   partition (the existing `X-Workspace-Id`) is shared out of band before
   this fetch — the code carries no workspace id in v1. Old epoch slots stay
   on the relay (slots are immutable per recipient+epoch), so probing upward
   from 1 always passes the pairing epoch before the empty epoch.
5. The new device accepts the one slot that binds the code (sender,
   recipient, recipient X25519 pub, ephemeral pub), verifies its signature
   against the code's `senderEdPub` — never the server registry — and only
   then unwraps the workspace key with its own X25519 private key. It stores
   the pairing device as a paired sender (`sender_id`, code `senderEdPub`;
   the code carries no long-term X25519 pub for the pairing device, so its
   stored X25519 pub stays null until a later pairing teaches it one — see
   the paired-senders note in the implementation) and stores the unwrapped
   workspace key per epoch in the vault, next to the untouched epoch-1 key.

**Revocation (epoch rotation, forward-only).**

1. A paired device revokes another: it draws a fresh workspace key for
   epoch+1 and, per remaining device, a fresh slot — its own ephemeral
   X25519 pair per slot, signed by the revoking device — plus, optionally, a
   fresh recovery slot for the new epoch under a new recovery code.
2. The new slots are put to the relay under the new epoch (a new
   recipient+epoch key, so the immutable-slot 409 contract does not object);
   the revoked device simply has no slot at epoch+1, and old slots stay put.
3. The revoking device stores the new epoch's workspace key in the vault,
   drops the revoked device from its paired senders, and seals at epoch+1
   from then on. Remaining devices that know the revoker's public key unwrap
   their epoch+1 slot on their next round (the same probe-and-unwrap against
   a locally paired signer, never the registry).
4. Forward-only, honestly: the revoked device keeps whatever it copied while
   paired — an epoch≤revocation envelope still opens for it, and an
   epoch+1 envelope does not (it has no epoch+1 workspace key). Rotation
   protects later epochs; it cannot unread the past.

**Recovery (no operator).**

1. A device makes a recovery slot for the current epoch (format above),
   signed with its own Ed25519 seed, and the owner keeps the slot bytes and
   the 32-hex-character recovery code offline. The code is shown once (D2);
   there is no server copy and no operator reset.
2. With every device gone, a fresh install with fresh device keys takes the
   recovery slot bytes, the code, and the signer device's known public key
   (supplied out of band with the material), verifies the signature first,
   then HKDF-unwraps the workspace key, and stores it per epoch in the vault
   exactly as a pairing would. A wrong code fails the GCM tag; a tampered
   slot fails the signature — both refuse with nothing stored.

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
