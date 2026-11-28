# Tasker and Home Assistant

Since v1.30.0 Cercis can share a short summary with automation apps on your phone, such as
[Tasker](https://tasker.joaoapps.com/) and the [Home Assistant companion app](https://companion.home-assistant.io/).
Turn the lights on when your readiness is high, log your steps in a spreadsheet, or show your last run on a dashboard.

**It is off until you switch it on:** *Settings → Tasker and Home Assistant → Share the summary*.

## What it is

When the switch is on, Cercis sends an Android broadcast with the action

```
nl.tufein.openconnect.SUMMARY
```

each time the numbers below change: when you open the app, after a sync, after the watch sent data. An unchanged
summary is not sent again. Cercis only sends; it has no receiver, so no app can send it a command.

**Who can read it.** Any app on this phone that listens for that action. Home Assistant passes what it receives on to
your own Home Assistant server. The privacy page in the app lists it under *What leaves your phone*.

**What it never contains:** names of activities, GPS points or routes, the journal, notes, keys, or anything about
other people.

## The values

Each value is an extra of the broadcast. A value Cercis does not know (no watch data today, no sleep last night) is
left out, never sent as zero.

| Extra | Type | Meaning |
|---|---|---|
| `version` | number | The format of the summary, now 1. It goes up only when a key changes meaning or disappears. |
| `date` | text | The day the numbers are for, `YYYY-MM-DD`. |
| `steps` | number | Steps today. |
| `resting_hr` | number | Resting heart rate today, beats per minute. |
| `hrv_ms` | number | Heart-rate variability of last night, milliseconds. |
| `body_battery` | number | Highest Body Battery today, 0 to 100. |
| `readiness` | number | Cercis' own readiness for today, 0 to 100. |
| `sleep_minutes` | number | Minutes asleep in the night that ended today. |
| `sleep_score` | number | The sleep score of that night, when the watch or ring gave one. |
| `advice` | text | Today's advice: `rest`, `easy`, `normal` or `push`. |
| `week_km` | decimal | Kilometres this week (Monday to Sunday), two decimals. |
| `week_activities` | number | Activities this week. |
| `last_sport` | text | Sport of your newest activity: `running`, `cycling`, `walking`, ... |
| `last_start` | text | When it started, UTC, `2026-11-27T06:30:12Z`. |
| `last_km` | decimal | Its distance in kilometres, two decimals. |
| `last_minutes` | number | Its duration in minutes. |

## Tasker

1. *Profiles → +* → *Event → System → Intent Received*.
2. *Action*: `nl.tufein.openconnect.SUMMARY`. Leave the rest empty.
3. Add a task. The extras are Tasker variables with the same name: `%steps`, `%readiness`, `%advice`, `%last_km`.

Example: a profile on that intent with the task *If `%readiness` > 70 → Notify "Good day for a hard session"*.

## Home Assistant

1. In the companion app: *Settings → Companion app → Manage sensors → Last update trigger*, switch it on.
2. Under *Intent*, add `nl.tufein.openconnect.SUMMARY`.
3. When Cercis sends the summary, the sensor updates; the companion app is meant to pass the extras along as attributes
   of that sensor. A template sensor can then read one value, for example:

```yaml
template:
  - sensor:
      - name: "Readiness"
        state: "{{ state_attr('sensor.my_phone_last_update_trigger', 'readiness') }}"
```

## Not tried yet

Both setups follow the apps' own documentation, but neither has been tried with a real Tasker or a real Home Assistant
yet. If an extra does not arrive as described, please open an issue with what you saw.

---

## Nederlands (kort)

Vanaf v1.30.0 kan Cercis een korte samenvatting delen met Tasker en Home Assistant op je telefoon. Standaard uit:
*Instellingen → Tasker en Home Assistant → Samenvatting delen*. De app stuurt dan de broadcast
`nl.tufein.openconnect.SUMMARY` met de waarden uit de tabel hierboven, telkens als ze veranderen. Elke app op de
telefoon die luistert kan hem lezen, en Home Assistant stuurt hem door naar je eigen server. Nooit namen, routes, het
journaal of sleutels; Cercis neemt geen opdrachten terug aan.
