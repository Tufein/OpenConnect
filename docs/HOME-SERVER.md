# Your own server

Since v1.31.0 the phone app can write to your own OpenConnect server, and the server can tell another service (Home
Assistant, n8n, a script) when a new activity arrives. Both are off until you set them up.

## 1. The phone writes to your server

After every sync that brought something new, Cercis sends what your server has not had yet: your **activities with their
tracks**, your **days** and your **nights**. It uses the app's open format ([OPEN-FORMAT.md](OPEN-FORMAT.md)), so an
example of exactly what goes across is [examples/phone-push-v1.json](examples/phone-push-v1.json). Never the journal,
notes, your work-outs' text or any key.

### On the server

1. Make a token of at least 24 characters, for example:

   ```bash
   python -c 'import secrets; print(secrets.token_urlsafe(32))'
   ```

2. Start the server with it:

   ```bash
   OPENCONNECT_PHONE_TOKEN=<that token> openconnect serve
   ```

   With Docker, put `OPENCONNECT_PHONE_TOKEN=...` in your `.env`. A shorter token is refused at start-up.

3. Put the server behind HTTPS with a certificate the phone trusts (a reverse proxy such as Caddy, Traefik or nginx with
   Let's Encrypt, or Tailscale's HTTPS). **The app sends only over HTTPS** and never follows a redirect with your token.
   If you use `OPENCONNECT_PASSWORD`, nothing changes for the phone: its push carries its own token.

### On the phone

*Settings → Your own server*:

1. **Server address:** `https://your.server` (a path such as `https://example.org/openconnect` works too).
2. **Phone token:** the same token as on the server. It is stored encrypted on the phone.
3. **Save.** The card then says where your data goes.
4. **Send now** sends once; **Send after every sync** keeps it going.

The first push sends your whole history, at most 500 activities at a time; the rest goes with the next pushes. After
that only what is new goes, plus the days and nights of the last two days (a day fills up as it goes, and a night
arrives the morning after).

### What the server does with it

| What arrives | What the server does |
|---|---|
| An activity with an id it already has | The phone's copy replaces it (a rename or a merge on the phone comes through) |
| An activity with another id that starts within 90 seconds of one it has | Nothing: it is the same training from another source (your server's own Garmin sync, an archive) and is never overwritten or doubled |
| A new activity | Stored |
| A day | The phone's values for what the phone knows; what only the server has (Garmin's HRV status, VO2max) stays |
| A night | The phone's replaces the server's |

Nothing is deleted: an activity you delete on the phone stays on the server. **Send everything again** on the card
sends it all once more; the server updates by id, so nothing is doubled.

### What the card says when it goes wrong

| Card | Meaning |
|---|---|
| The server refused the token | `401` or `403`: the token on the phone is not `OPENCONNECT_PHONE_TOKEN` |
| No phone push at that address | `404`: not an OpenConnect server, older than v1.31.0, or no `OPENCONNECT_PHONE_TOKEN` set |
| The server answered with a redirect | `301`, `302`, ...: type the address it redirects to |
| One activity is larger than the server accepts | `413` for a single activity (the app already sends fewer per request first) |
| No answer from the server | No network, the server is off, or its certificate is not trusted |

### The request

```
POST /api/phone/push
Authorization: Bearer <OPENCONNECT_PHONE_TOKEN>
Content-Type: application/json
Content-Encoding: gzip

{"format": "openconnect-backup", "version": 1, "createdAt": "...", "activities": [...], "daily": [...], "sleep": [...]}
```

The answer is `{"activities": {"new": 1, "updated": 0, "already_there": 0}, "days": 1, "nights": 1}`. A body over
25 MB, or over 200 MB unpacked, is refused with `413`; a file that is not the open format, or has a damaged record, with
`400`, and then nothing of it is stored.

## 2. A webhook when a new activity arrives

```bash
OPENCONNECT_ACTIVITY_WEBHOOK_URL=https://homeassistant.local:8123/api/webhook/openconnect-run
OPENCONNECT_ACTIVITY_WEBHOOK_SECRET=<another secret>
```

Each time the server stores an activity it did not have (from the phone, a sync, an upload or `openconnect import`),
and that activity **started in the last seven days**, it POSTs:

```json
{"event": "activity.created", "version": 1,
 "activity": {"id": "ble:2026-11-28T06:30:00Z", "source": "ble", "sport": "running", "name": "Morning run",
              "start_time": "2026-11-28T06:30:00Z", "duration_s": 20.0, "distance_m": 60.5,
              "elevation_gain_m": 1.0, "avg_hr": 142, "max_hr": 151, "calories": 4, "device_name": "fenix 8"}}
```

- With a secret, the header `X-OpenConnect-Signature: sha256=<hex>` is the HMAC-SHA256 of the body with that secret.
  Check it before you trust the message.
- **Never the track or GPS points.** The message says that you trained, not where.
- Older activities (ten years from an archive, a first sync) do not fire: they are history, not news.
- It is sent in the background with a ten-second timeout and tried once. A receiver that is down never slows a sync.

Checking the signature in Python:

```python
import hashlib, hmac

def genuine(body: bytes, header: str, secret: str) -> bool:
    expected = "sha256=" + hmac.new(secret.encode(), body, hashlib.sha256).hexdigest()
    return hmac.compare_digest(expected, header)
```

## Not tried yet

Both were tested against fakes here (the phone's code against a server in memory, the server against the very file the
app writes, the webhook against a fake receiver), not with a real phone talking to a real server over the internet, and
not with a real Home Assistant.

---

## Nederlands (kort)

Vanaf v1.31.0 kan de app naar je eigen OpenConnect-server schrijven. Zet op de server `OPENCONNECT_PHONE_TOKEN` (minstens
24 tekens), zet hem achter HTTPS, en typ op de telefoon onder *Instellingen → Je eigen server* het adres en hetzelfde
token. Na elke synchronisatie gaan je activiteiten met routes, je dagen en je nachten mee; nooit het journaal, notities
of sleutels. Een training die de server al uit een andere bron heeft, wordt nooit overschreven of verdubbeld.
Met `OPENCONNECT_ACTIVITY_WEBHOOK_URL` stuurt de server een kort bericht (zonder route) naar bijvoorbeeld Home Assistant
als er een nieuwe activiteit van de laatste zeven dagen binnenkomt, ondertekend met `OPENCONNECT_ACTIVITY_WEBHOOK_SECRET`.
