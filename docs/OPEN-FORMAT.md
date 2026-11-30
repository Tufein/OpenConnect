# The open format

Your data is yours. Cercis can write everything it holds as one plain JSON file that you can read with a text editor,
`jq`, a spreadsheet import or a few lines of Python, without Cercis and without any key. The same file is the backup:
Cercis reads it back, so it is both an export and a way to move to a new phone.

This page is the contract. A test (`OpenFormatTest`) writes a file and fails when a field of it is not named here, and
another reads a file written by version 1 of the format, so neither the description nor the old files can drift.

## Getting a file

- **Settings, Backup: "All data (JSON)"** writes `openconnect-data-<date>.json`. One record per line, UTF-8.
- **Settings, Backup: "Backup"** writes the same content compressed with gzip (`openconnect-backup-<date>.ocbak`). Smaller; the structure is
  identical. Unzip it with any gzip tool and you have the JSON file.
- **Backup with password** (since v1.25.0) writes the compressed backup inside an encrypted envelope, described under
  *Protected backups* below. The "All data (JSON)" file is never encrypted: it is meant to be read.
- **Restore** accepts any of the three, and asks for the password first when the file has one. A restore **adds and
  replaces by identity** (the same activity id, the same day, the same reading) and never deletes anything.

## What is never in the file

No key, token or password: not the Claude or Gemini key, not Garmin, Oura or WHOOP credentials. No AI reports (they can be
written again) and not the record of which watch files were read (the next sync reads them again).

## Layout

The file is one JSON object. The first three keys identify it:

| Key | Type | Meaning |
|-----|------|---------|
| `format` | string | Always `"openconnect-backup"`. A reader refuses a file with another value. |
| `version` | integer | The version of this format, now `1`. See *Versions* below. |
| `createdAt` | string | When the file was written, an ISO 8601 instant in UTC (`2026-11-28T16:30:15Z`). |

Then the data, each as an array (empty when there is none):

### `activities`

One object per activity, with its track.

| Key | Type | Meaning |
|-----|------|---------|
| `id` | string | Identity inside Cercis. |
| `source` | string | Where it came from, free text such as `import`, `garmin` or `demo`. |
| `externalId` | string, optional | The id at the source. |
| `name` | string | The title. |
| `sport` | string | `running`, `cycling`, `swimming`, `walking`, `hiking`, `strength`, `yoga` or `other`. |
| `startTime` | string | ISO 8601 instant, UTC. |
| `durationS` | number | Seconds. |
| `distanceM` | number | Metres. |
| `elevationGainM` | number | Metres climbed. |
| `avgHr`, `maxHr` | integer, optional | Beats per minute. |
| `calories` | integer, optional | Kilocalories. |
| `deviceName` | string, optional | For example `fenix 8`. |
| `aerobicEffect`, `anaerobicEffect` | number, optional | The watch's Training Effect, `0.0` to `5.0` (since v1.65.0). |
| `trainingLoad` | number, optional | The watch's exercise load for the activity (its EPOC estimate), `0` to `5000` (since v1.65.0). |
| `perceivedEffort` | integer, optional | How hard it felt, `1` to `10`, as answered on the watch (since v1.65.0). |
| `feel` | integer, optional | How you felt, `0` (very weak) to `100` (very strong), as answered on the watch (since v1.65.0). |
| `sets` | array, optional | The sets of a strength workout, rests included, in order (since v1.66.0); see below. |
| `poolLengthM` | number, optional | The length of the pool in metres, `10` to `150`, as set on the watch for a pool swim (since v1.67.0). A pool of 25 yards is `22.86`. |
| `lengths` | array, optional | The lengths of a pool swim, rests at the wall included, in order (since v1.67.0); see below. |
| `laps` | array, optional | The laps the watch recorded (lap button, auto lap or the steps of a workout), in order (since v1.68.0); left out when the watch wrote only one; see below. |
| `stats` | object, optional | More numbers the watch wrote for the activity: elapsed and moving time, top speed, descent and temperature (since v1.69.0); see below. |
| `track` | array | The samples, see below; empty when there is no track. |

A **track point** is an array, in this order: `[time, lat, lon, ele, hr, cadence, power, distance]`. `time` is an ISO 8601
instant, `lat` and `lon` are degrees, `ele` metres above sea level, `hr` beats per minute, `cadence` steps per minute
(one foot, as the watch records it), `power` watts and `distance` metres since the start. Each value except `time` is
`null` when it was not recorded.

A **set** (since v1.66.0) is an object; every key except `type` is left out when the watch did not record it:

| Key | Type | Meaning |
|-----|------|---------|
| `start` | string | ISO 8601 instant, UTC. |
| `durationS` | number | Seconds, `0` to `21600`. |
| `type` | string | `active` for a working set, `rest` for the rest between sets. |
| `reps` | integer | Repetitions, `0` to `1000`. |
| `weightKg` | number | Kilograms, `0` to `1000`. |
| `exercise` | string | The exercise category by its name in Garmin's FIT profile (`exercise_category`), such as `bench_press` or `squat`. A name Cercis does not know reads as no exercise. |

A **length** (since v1.67.0) is an object; every key except `type` is left out when the watch did not record it:

| Key | Type | Meaning |
|-----|------|---------|
| `start` | string | ISO 8601 instant, UTC. |
| `durationS` | number | Seconds, `0` to `3600`. |
| `type` | string | `active` for a length swum, `rest` for a rest at the wall. |
| `strokes` | integer | Strokes counted on the length, `0` to `500`. |
| `stroke` | string | The stroke by its name in Garmin's FIT profile (`swim_stroke`): `freestyle`, `backstroke`, `breaststroke`, `butterfly`, `drill`, `mixed`, `im`, `im_by_round` or `rimo` (reverse medley). A name Cercis does not know reads as no stroke. |

A **lap** (since v1.68.0) is an object; every key is left out when the watch did not record it:

| Key | Type | Meaning |
|-----|------|---------|
| `start` | string | ISO 8601 instant, UTC. |
| `durationS` | number | Seconds on the timer (a pause does not count), `0` to `86400`. |
| `distanceM` | number | Metres, `0` to `1000000`. |
| `avgHr` | integer | Average heart rate, `20` to `250` beats per minute. |
| `avgPower` | integer | Average power, `0` to `3000` watts. |
| `ascentM` | integer | Metres climbed, `0` to `10000`. |
| `intensity` | string | What the lap was, by its name in Garmin's FIT profile (`intensity`): `active`, `rest`, `warmup`, `cooldown`, `recovery`, `interval` or `other`. A workout sets it per step. |

The **stats** object (since v1.69.0) leaves out every key the watch did not write:

| Key | Type | Meaning |
|-----|------|---------|
| `elapsedS` | number | Seconds from start to finish, pauses included, `0` to `604800`; left out when it equals the timer time (`durationS`). |
| `movingS` | number | Seconds in motion, `0` to `604800`. |
| `maxSpeedMps` | number | Top speed in metres per second, above `0` and up to `60`. |
| `descentM` | integer | Metres descended, `0` to `20000`. |
| `avgTempC`, `minTempC`, `maxTempC` | integer | Temperature at the watch in degrees Celsius, `-60` to `70`. Worn on the wrist it reads warmer than the air. |

### `daily`

One object per calendar day of all-day data.

| Key | Type | Meaning |
|-----|------|---------|
| `date` | string | `YYYY-MM-DD`. |
| `steps` | integer | Steps. `stepsGoal` (optional) is the goal for the day. |
| `distanceM` | number | Metres walked or run during the day. |
| `activeKcal`, `floorsClimbed` | integer | Active kilocalories, floors climbed. |
| `moderateIntensityMin`, `vigorousIntensityMin` | integer | Minutes of intensity. |
| `restingHr`, `minHr`, `maxHr` | integer, optional | Heart rate of the day. |
| `avgStress`, `maxStress` | integer, optional | Garmin's 0 to 100 stress scale. |
| `bodyBatteryHigh`, `bodyBatteryLow` | integer, optional | Body Battery, 0 to 100. |
| `hrvMs` | integer, optional | Heart-rate variability, milliseconds. |
| `spo2Avg`, `spo2Min` | integer, optional | Blood oxygen, percent. |
| `respirationAvg` | number, optional | Breaths per minute. |

### `sleep`

One object per night, dated by the day it ends: `date`, `durationS`, `deepS`, `lightS`, `remS`, `awakeS` (seconds),
`score` (integer, optional) and, since v1.46.0, `startTime` and `endTime` (ISO-8601 moments, optional): when the main
sleep began and ended, if the source said so. A reader that does not know them can ignore them; the server does for now.

### `body`

`date`, `grams` (the weight in grams) and `bodyFat` (percent, optional).

### `water`

`date` and `ml` (millilitres drunk that day).

### `bloodPressure`

Since v1.41.0. One object per reading: `time` (an ISO 8601 instant, which identifies the reading), `systolic` and
`diastolic` (mmHg), `pulse` (beats per minute, optional) and `source` (`hand` when typed in, `healthconnect` when read from
Health Connect). Missing in older files.

### `samples`

The watch's readings through the day, one array per reading: `[metric, time, day, value]`. `metric` is a code:
`1` heart rate, `2` resting heart rate, `3` stress, `4` Body Battery, `5` respiration, `6` blood oxygen, `7` HRV,
`8` HRV last night, `20` steps walking, `21` steps running, `22` distance walking, `23` distance running, `24` active
kilocalories walking, `25` active kilocalories running, `26` ascent, `27` moderate minutes, `28` vigorous minutes.
`time` is an ISO 8601 instant, `day` is `YYYY-MM-DD` and `value` a number.

### `oura`, `whoop`, `hume`

One object per day for each ring or band, as the app keeps it (`day` as `YYYY-MM-DD` plus that device's own numbers:
scores, sleep seconds, heart rate). The fields differ per device and are optional; a reader should take what it knows.

### `userData`

What you wrote or chose in the app, which does not live in the database.

| Key | Type | Meaning |
|-----|------|---------|
| `journal` | string | The marked days of the journal (a JSON text of its own). |
| `gear` | string | Your shoes and which shoe an activity used (a JSON text of its own). |
| `trainingPlan` | string | The training plan with its decisions (a JSON text of its own). |
| `raceGoal` | string | The race goal (a JSON text of its own). |
| `maxHr` | integer | Your maximum heart rate, `0` when not set. |
| `goals` | array | Three integers: weekly minutes of intensity, kilometres, number of activities. |
| `workouts` | string | The work-outs you made in the app (a JSON text of its own). |
| `initials` | string | The initials in the hi-score table. |
| `activityNotes` | string | The notes you wrote on activities (since v1.34.0): a JSON object from activity id to text, at most 1,000 characters each. Never part of an activity, so never sent anywhere. Missing in older files. |

## Versions

- `version` is an integer. **Adding** an optional field does not change it: a reader ignores keys it does not know, and a
  writer leaves out what is missing.
- A **change that an old reader would misread** (renaming a field, changing a unit, a different order in an array)
  raises `version`. Cercis reads every version it ever wrote and refuses a file with a higher one, with a message to
  update the app.
- There is one version so far.

## Protected backups

*Back-up with password* seals the whole backup file (the gzip bytes above) in one envelope. Anyone can open it with the
password, with a few lines of Python, without Cercis:

```
offset  size  what
0       5     the letters OCENC
5       1     version of the envelope, now 1
6       4     number of PBKDF2 rounds, big-endian (now 600000)
10      16    salt, random per file
26      12    nonce, random per file
38      n+16  AES-256-GCM ciphertext followed by its 16-byte tag
```

- The key is **PBKDF2-HMAC-SHA256** over the password with that salt and number of rounds, 32 bytes.
- The first 38 bytes (everything before the ciphertext) are the **associated data** of the GCM seal, so a changed header
  fails like a changed byte of content.
- The password is normalised to Unicode form NFKC and then written as UTF-8, so the same letters typed another way open
  the same file. It has at least 8 characters when a file is made.
- A reader refuses a number of rounds of 0 or above 10 million, and a version higher than the one it knows.
- A wrong password and a damaged file both fail the GCM tag; the app says "wrong password, or the file is damaged".
- There is **no way back from a forgotten password**. The envelope protects the file, not the phone: whoever has the file
  and a guessable password has your data.

```python
import hashlib, struct
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

blob = open("openconnect-backup-2026-11-28.ocbak", "rb").read()
assert blob[:5] == b"OCENC" and blob[5] == 1
rounds, = struct.unpack(">I", blob[6:10])
salt, nonce = blob[10:26], blob[26:38]
key = hashlib.pbkdf2_hmac("sha256", password.encode(), salt, rounds, 32)   # password: NFKC-normalised
gzip_bytes = AESGCM(key).decrypt(nonce, blob[38:], blob[:38])
```

A test (`BackupCryptoTest`) opens a file made by exactly this Python code, so the description cannot drift from the app.

## Reading it yourself

```sh
# every run, newest last: date, distance in km, name
jq -r '.activities[] | select(.sport=="running") | [.startTime, (.distanceM/1000|floor), .name] | @tsv' openconnect-data-2026-11-28.json

# steps per day
jq -r '.daily[] | [.date, .steps] | @csv' openconnect-data-2026-11-28.json
```

The file has one record per line, so `grep` and `head` work on it too, even when it holds ten years of tracks.
