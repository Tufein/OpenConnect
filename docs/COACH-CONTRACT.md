# The coach contract: source and window of every offline note (F7)

The coach without an AI speaks in `CoachNote`s, and every note must be able to say where it comes from. This page
pins that promise, row by row: for each kind of note its source, the input it requires, the window the number
behind it was computed over, the unit, and when the note is marked `careful`. It changes no behaviour; it states
what the code already does, so a change to a source or a window is a deliberate change to this contract, guarded
by the tests listed under [How it is guarded](#how-it-is-guarded).

Two design facts make the contract enforceable at all:

- **The source is fixed by the type.** `CoachNote` is a sealed interface with a required `val source: NoteSource`,
  and each of the seven subtypes overrides it with its own value. A sentence without a source cannot be
  constructed: there is no subtype, and no way to build one, that leaves the source open.
- **The window is not on the note.** A note carries its kind and its numbers, never a window. Except for
  `Plan.week` and `Warning.days` (the week number and the run length, which *are* numbers), the window lives in
  the upstream calculators that produced the input. `OfflineCoach.review` only copies numbers from an input that
  already exists: a note exists only when its input does. So the contract pins the upstream constants instead of
  a window field.

## The contract

| Source | Note type | Required source / input | Window (upstream) | Unit | careful | Code anchor |
|--------|-----------|-------------------------|-------------------|------|---------|-------------|
| PLAN | `CoachNote.Plan` | `PlanProgress` with a finished plan week (state done or behind, planned volume above zero); weeks in `excusedWeeks` are excluded | the last finished plan week | km (`plannedKm`, `actualKm`) | only when the verdict is far behind | [OfflineCoach.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/OfflineCoach.kt), `CoachNote.Plan` and `OfflineCoach.lastFinishedWeek` |
| GOALS | `CoachNote.Goals` | `WeeklyGoalProgress` for this week | this week, counted out of 3 goals | goals reached / total (count) | always false | [OfflineCoach.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/OfflineCoach.kt), `CoachNote.Goals` and `OfflineCoach.review` |
| LOAD | `CoachNote.Load` | `TrainingLoad` | last 7 days ÷ the average week of the last 28 days; needs at least 14 days of history (`TrainingLoadCalculator.MIN_HISTORY_DAYS` = 14) | × (ratio) | only when the load status is overreaching | [TrainingLoad.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/TrainingLoad.kt), `TrainingLoadCalculator` |
| RAMP | `CoachNote.Ramp` | `RampRate` | last 7 days ÷ the average of the previous 4 weeks; needs at least 35 days of history (`RampRateCalculator.WEEKS_BEFORE` = 4, `RampRateCalculator.MIN_HISTORY_DAYS` = 35) | × (ratio) | only when the ramp level is a spike | [RampRate.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/RampRate.kt), `RampRateCalculator` |
| ADVICE | `CoachNote.Advice` | `TodayAdvice` | today; readiness against a 28-day baseline with at least 5 baseline days (`ReadinessCalculator.BASELINE_DAYS` = 28, `MIN_BASELINE_DAYS` = 5), and form with 42-day fitness against 7-day fatigue (`FormCalculator.FITNESS_DAYS` = 42, `FATIGUE_DAYS` = 7); the weaker of the two decides | enum (`AdviceLevel`, `AdviceLimit`) | when the level is rest or easy | [Form.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/Form.kt), `TodayAdviceCalculator`; [Readiness.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/Readiness.kt), `ReadinessCalculator` |
| STATUS | `CoachNote.Status` | `TrainingStatus` (which itself needs a `TrainingLoad`) | the load as in the LOAD row, plus the VO2max trend over the last 8 weeks (56 days, `Vo2Max.WINDOW_DAYS` = 56, at least 2 estimates for a summary); the trend itself needs at least 4 estimates (`TrainingStatusCalculator.MIN_ESTIMATES` = 4) | × (load ratio) and ml/kg/min (`vo2Change`, nullable) | when the state is overreaching or unproductive | [TrainingStatus.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/TrainingStatus.kt), `TrainingStatusCalculator`; [Vo2Max.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/Vo2Max.kt), `Vo2Max` |
| WARNING | `CoachNote.Warning` | `BodyWarning` | the last up to 3 days against the 28 days before them (`EarlyWarning.RECENT_DAYS` = 3, `BASELINE_DAYS` = 28), with at least 7 baseline values (`MIN_BASELINE` = 7); a warning exists only from 2 odd days in a row, so `days` is 2 or 3 | days | always true | [EarlyWarning.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/EarlyWarning.kt), `EarlyWarning` |

The screen words each note and shows its source line under it: `noteText` and `noteSource` in
[OfflineCoachCards.kt](../android/app/src/main/kotlin/nl/tufein/openconnect/ui/OfflineCoachCards.kt) map each
subtype to its strings (`coach_src_*` in the app's `strings.xml`, and the note sentence itself), so the numbers
in the sentence and in the source line are the same numbers the note carries.

## The AI side: an input contract, not an output contract

With a key, the coach can also answer free questions, and the contract there covers only what goes *in*:

- **The facts are bounded.** `coachFacts` in [Facts.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/reports/Facts.kt)
  builds a read-only digest from already-computed plan state: at most 12 plan weeks (`COACH_PLAN_WEEKS` = 12),
  each with week number, planned and actual kilometres and state, plus at most one current plan proposal. It
  never reads activities or settings, and the digest holds no dates, no names and no tracks: numbers, not GPS.
- **The prompt rules are fixed.** `COACH_PROMPT` in [Prompts.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/reports/Prompts.kt)
  allows only the supplied facts, says *Never invent or estimate figures*, forbids changing the plan, and says
  this is not medical advice: *Do not diagnose.*
- **The answer comes back unchanged.** `CoachService.ask` in [Coach.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/reports/Coach.kt)
  trims the question and returns the provider's answer text as it arrived. No source or window is attached to
  an AI sentence, and none is claimed here.
- **The preview is the request.** `CoachDisclosure` in [CoachDisclosure.kt](../android/core/src/main/kotlin/nl/tufein/openconnect/core/reports/CoachDisclosure.kt)
  is built by the same functions the providers use, so the folded "What goes to the AI?" card shows the exact
  request that sending would send, not a description of it.

Offline remains the standard: without a key the notes above are the coach, and adding a key changes nothing
about them.

## What this contract does not claim

- **AI answers have no per-sentence source or window.** Free-text answers are not structured into notes, so no
  sentence of an AI answer carries a source row or an upstream window. Giving the AI shell the same rules as
  the offline notes is later work (the scenario corpus F8 and the AI shell F9), not part of this contract.
- **Three source lines say less than their row.** These are recorded findings, not fixes in this change:
  - the GOALS source line names the three goal kinds but no window and no count;
  - the ADVICE source line names readiness and form today, but not their upstream windows (the 28-day baseline,
    the 42/7-day form averages);
  - the STATUS note carries `vo2Change`, but neither its sentence nor its source line shows that number: the
    line shows the load ratio and the words "the trend of your VO2max estimates" only.
- **A changed upstream window changes the contract.** The windows above are pinned by their constants; if a
  calculator's window changes, the matching test fails until this page and the pinned values change with it.
  That failure is the point.

## Proefcorpus (F8)

The offline coach is pinned by a frozen scenario corpus in
[OfflineCoachCorpusTest.kt](../android/core/src/test/kotlin/nl/tufein/openconnect/core/OfflineCoachCorpusTest.kt):
nine fixed week scenarios, each fed to `OfflineCoach.review` with the full expected note lists (order, fields
and `careful`) asserted. The corpus is a Kotlin test table, not JSON fixtures: the scenarios build their inputs
with the same builders as `OfflineCoachTest` and `CoachContractTest`, so a rule change fails against the exact
numbers it produced. Two rules are enforced in the corpus itself: the expected notes must cover every
`NoteSource`, and every source whose subtype allows both must appear careful and not careful (GOALS is always
false, WARNING always true); the scenario ids must be unique, and are frozen by `test_coach_contract.py`
(doc ids, code ids and the frozen set there must agree).

| Id | Story | Pinned notes |
|----|-------|--------------|
| `steady-base-week` | A moderate base week: on plan, all goals reached, heavy load, steady ramp, normal advice, productive status, mild warning | PLAN ON_PLAN, GOALS 3/3, LOAD HEAVY, RAMP STEADY; WARNING MILD/2, ADVICE NORMAL, STATUS PRODUCTIVE |
| `ill-week-excused` | The last finished week is behind but excused (illness): no PLAN note, and no fallback to the week before it; the rest of the base week stands | GOALS 3/3, LOAD HEAVY, RAMP STEADY; WARNING MILD/2, ADVICE NORMAL, STATUS PRODUCTIVE |
| `missed-week-far-behind` | Nothing of the plan run (share 0.0): the careful PLAN verdict | PLAN FAR_BEHIND (careful), rest as the base week |
| `slightly-behind-not-careful` | 60 percent of the plan: slightly behind, explicitly not careful | PLAN SLIGHTLY_BEHIND, rest as the base week |
| `ahead-and-push` | 125 percent of the plan with a push day | PLAN AHEAD, ADVICE PUSH, rest as the base week |
| `ill-today-rest` | Marked ill today | ADVICE REST limited by ILLNESS (careful), rest as the base week |
| `race-week-taper` | Race-week taper: light load and a steady, slightly lower ramp. There is no race note to pin, because `review` takes no race input: a taper week shows only as these ordinary numbers | LOAD LIGHT, RAMP STEADY, STATUS RECOVERY, no WARNING |
| `body-warning-first` | A body warning that comes first today, on top of the load spike behind it | WARNING STRONG/3 first, ADVICE EASY, STATUS UNPRODUCTIVE; LOAD OVERREACHING and RAMP SPIKE careful |
| `empty-input` | The baseline: no numbers at all | Both lists empty |

AI answers are outside this corpus: `CoachService.ask` and `coachFacts` stay an input contract only (see
[The AI side](#the-ai-side-an-input-contract-not-an-output-contract) above), with no live keys in the corpus.
Giving the AI shell the same rules is later work (F9), not part of this corpus.

## How it is guarded

- `CoachContractTest` ([CoachContractTest.kt](../android/core/src/test/kotlin/nl/tufein/openconnect/core/CoachContractTest.kt)):
  exactly one contract row per `NoteSource`, one subtype per source; the window of every note kind pinned by its
  upstream constants through an exhaustive `when` (a new subtype does not compile); and, through
  `OfflineCoach.review` with all inputs at once, the numbers each row promises (`Plan.week`/`plannedKm`/
  `actualKm`, `Warning.days`, `Load.ratio`, `Ramp.ratio`, `Status.loadRatio`).
- `OfflineCoachScreenTest.everyNoteKindShowsItsSourceLine` ([OfflineCoachScreenTest.kt](../android/app/src/test/kotlin/nl/tufein/openconnect/OfflineCoachScreenTest.kt)):
  all seven note kinds on the coach screen, each with its exact source line, including the plan, goals and
  status lines pinned word for word.
- `OfflineCoachTest` ([OfflineCoachTest.kt](../android/core/src/test/kotlin/nl/tufein/openconnect/core/OfflineCoachTest.kt)):
  subtype to source and to `careful`, every source used, and a note only when its input exists.
- `CoachDisclosureTest` ([CoachDisclosureTest.kt](../android/core/src/test/kotlin/nl/tufein/openconnect/core/CoachDisclosureTest.kt)):
  the disclosure preview is byte-for-byte the request that would be sent.
- `test_coach_contract.py` ([test_coach_contract.py](../tests/unit/test_coach_contract.py)): this page and the
  code stay aligned — the seven `NoteSource` values are exactly the contract rows, every code path named here
  exists, and the prompt and facts bounds above are still in the code.
- `OfflineCoachCorpusTest` ([OfflineCoachCorpusTest.kt](../android/core/src/test/kotlin/nl/tufein/openconnect/core/OfflineCoachCorpusTest.kt)):
  the nine frozen F8 scenarios of [Proefcorpus (F8)](#proefcorpus-f8) produce exactly their pinned notes through
  `OfflineCoach.review`, cover every source and every careful combination the subtypes allow, with unique ids;
  `test_coach_contract.py` freezes those ids against this page, so a scenario added in code only fails there.

See also [AI.md](AI.md) for how keys, providers and reports work, and [INSIGHTS.md](INSIGHTS.md) for the
readiness and form numbers behind the advice row.
