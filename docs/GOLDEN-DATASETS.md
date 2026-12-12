# Golden datasets (N2): pinned outputs for the core analyses

[ANALYSIS-CONTRACT.md](ANALYSIS-CONTRACT.md) pins what every calculation promises: its input, output, unit, window
and known limits. This page pins what the core calculations currently return, number for number, on fixed small
inputs. The pins live in one Kotlin test,
[GoldenDatasetsTest.kt](../android/core/src/test/kotlin/nl/tufein/openconnect/core/GoldenDatasetsTest.kt), guarded by
[test_golden_datasets.py](../tests/unit/test_golden_datasets.py). A formula change that moves a pinned field fails
that test, so the change is a deliberate, reviewed act instead of a silent drift.

This page is intentionally separate from the contract page: the N1 contract test requires every analysis id there
to appear exactly once, so a golden table cannot live in that document.

## Selection rule

An analysis belongs to the core set only when all of its input is exact and supplied by the test:

- the input is a plain list (`List<Activity>`, `List<DailySummary>` or `List<SleepSummary>`), a fixed "today", or
  plain scalars, enums, maps or already-computed summary objects;
- it needs no `Repository`;
- it needs no mandatory `ZoneId` (the one core calculator that accepts a zone takes it optionally, and the golden
  passes `zone = null` explicitly, so no clock or time-zone reading can enter the result);
- it needs no track or GPS data;
- it does not depend on the building of large aggregate tables over many records.

Applying that rule to the 44 frozen N1 analyses gives the core set of 17 below. The other 27 are deferred, each
with its reason in the second table. 17 + 27 = 44, and every N1 id is classified exactly once;
[test_golden_datasets.py](../tests/unit/test_golden_datasets.py) enforces that mechanically (see
[Extension rule](#extension-rule)).

Every golden runs on the same frame: a fixed today at file level (`LocalDate.parse("2026-06-30")`), activities
starting at 08:00 UTC, and no reading of the system clock or default time zone anywhere in the test.

## Tolerances

| Quantity | Tolerance |
|----------|-----------|
| counts, dates, enums, booleans, nulls | exact |
| kilometres, hours, beats per minute, milliseconds (as `Double`) | 1e-9 |
| ratios, shares, percentages | 1e-9 |
| form fitness / fatigue / form points | 1e-6 |
| VO2max current value and its estimates (ml/kg/min) | 0.01 |
| season-plan weeks and block dates | exact |

One deliberate exception is recorded here: for the form series the existing tests use a loose convergence
tolerance in one place (fitness within 3.0 after 300 steady days) and a formula-relative 1e-9 in another
(the 42/7-day decay written with `Math.pow`). The goldens pin the iterated recurrence's literal values with
1e-6 — tighter than the loose convergence check, looser than the formula check because a literal cannot be
re-derived with `Math.pow` in the test oracle. The VO2max tolerance follows the existing VO2max test, which
pins a single-run estimate to about 0.05; the golden pins the current value and every estimate to 0.01.

## Changing a golden

There is no update mechanism, no regenerate flag and no golden resource file. Changing an expected value is a
conscious test change that needs its reason in the pull request — the same pull request that changes the
formula. Golden values are derived from the existing per-calculator tests (each case below names the test it
extends): if a per-calculator test and a golden derivation disagree, the existing test wins and the row is
stopped and reported, never silently moved.

## Core set (17)

One Kotlin test per row, marked with a `golden-id:` comment. Each row has one normal case and one
boundary/null case.

| Analysis | Normal case | Boundary case | Pinned fields |
|----------|-------------|---------------|---------------|
| `readiness` | all five signals weighted | missing signals drop out; a single signal is null | score, level, every component (part and score, in order) |
| `training-load` | steady routine, six weekly totals | too little history is null | week start dates and loads, acute, chronic weekly average, ratio, status |
| `ramp-rate` | same load as usual is steady | the 0.8 edge belongs to steady; no activities is null | ratio, this week load, usual week load, level |
| `form` | one session decays over 14 points | barely any fitness has no status; under 14 days history is null | point count, first/latest date, load, fitness, fatigue, form, status |
| `today-advice` | excellent readiness with fresh form pushes | the weaker signal limits; unwell always rests; nothing known is null | level, limited-by |
| `training-status` | heavy load with rising fitness is productive | no VO2max summary leaves the trend unknown; no load is null | state, load, load ratio, trend, VO2 change |
| `vo2max` | median of the last five estimates in the window | a single estimate is null | estimate count, dates, activity ids, every estimate, current |
| `race-shape` | marathon volume and long-run shares | no runs and a run outside the window are null | distance, weekly km, longest run, required km values, both shares, shape, verdict |
| `chart-insight` | steps summary with average, extremes and goal days | an all-null series is null | metric, days with data, average, latest, lowest/highest with dates, verdict, trend fields, goal days, first/latest date |
| `early-warning` | two odd days on resting HR is mild | both signals off is strong; normal days are null | level, odd days, resting HR above normal, HRV below normal |
| `monotony-strain` | varied week with rest days | the same load daily hits the monotony cap; no history is null | monotony, strain, week load, rest days, verdict, usual strain |
| `sleep-need` | a week of seven hours is a big debt | a hard day adds a quarter hour; under four nights is null | need tonight, last night, debt hours, nights counted, debt level |
| `sleep-consistency` | the same night every night is steady (zone null) | a 30-minute spread is the variable edge; under seven nights is null | average, spread minutes, shortest/longest, nights, rhythm, regularity |
| `resting-hr-trend` | the same as usual is stable | exactly two beats lower counts as lower; no data is null | recent, normal, difference, direction |
| `hrv-status` | a week within a tenth of normal is balanced | a clearly low week is low; too few nights is null | recent ms, normal ms, level, change percent |
| `step-goal-week` | goal days counted against the day goal | a missing or zero goal defaults to 10000; under three days with steps is null | days reached, days with data, goal, average steps, best day and its steps |
| `season-plan` | twelve weeks to a marathon in four blocks | one week is taper only; a race today or past is null | goal, weeks to race, block phases/starts/weeks, block ends, current block |

## Deferred (27)

These analyses are not pinned yet, each for the reason named. Deferred does not mean untested: every one keeps
its existing per-calculator tests.

| Analysis | Category | Reason |
|----------|----------|--------|
| `achievements` | repository | reads `Repository` (activities, dailies, sleeps) plus a zone |
| `personal-records` | repository | substrate row over a `Repository` |
| `weekly-summary` | repository | substrate row over `StatsService` and a `Repository` |
| `py-dashboard` | repository | Python repository-backed summary; a Python golden would be a separate tranche |
| `py-records` | repository | Python repository-backed records; a Python golden would be a separate tranche |
| `py-achievements` | repository | Python repository-backed badges; a Python golden would be a separate tranche |
| `threshold` | track/GPS | needs a track with heart-rate samples |
| `pace-zones` | track/GPS | counts time in zones from a track |
| `heart-zones` | track/GPS | counts time in zones from a track |
| `gap` | track/GPS | grade-adjusted pace needs elevation along a track |
| `heatmap` | track/GPS | builds a grid from track positions |
| `route-matcher` | track/GPS | compares track start, end and middle points |
| `best-efforts` | track/GPS | fastest stretches are searched inside a track (the hi-score table is also repository-backed) |
| `py-kilometre-splits` | track/GPS | Python splits come from a track's distances or GPS positions |
| `sleep-regularity` | zone-required | the caller must supply a `ZoneId`; days are noon-to-noon in that zone |
| `on-this-day` | zone-required | activity days are cut in the caller's zone |
| `day-insights` | custom-input builders | takes a purpose-built `DaySeries` per source, not a plain stored list |
| `device-comparison` | custom-input builders | takes a day series per device in use |
| `journal-insights` | custom-input builders | takes a `JournalBook` of tags per day plus dailies and sleeps |
| `year-score` | large aggregates | a whole-calendar-year presentation aggregate over activities and dailies |
| `look-back` | large aggregates | a presentation aggregate: year comparison, month grid and record timeline |
| `year-overview` | large aggregates | twelve month rows over dailies, sleeps and activities |
| `health-years` | large aggregates | per-year averages over all supplied years |
| `streaks` | large aggregates | streaks over the whole supplied history |
| `activity-around` | large aggregates | a presentation aggregate joining watch and ring readings around one activity, in a zone |
| `hrv-band` | tranche 2 (same input shape) | plain dailies plus today, like the core daily calculators; pinned in a follow-up tranche |
| `breathing` | tranche 2 (same input shape) | plain dailies plus today, like the core daily calculators; pinned in a follow-up tranche |

## Extension rule

A new analysis must be classified — core or deferred, with a reason — before it merges. This is mechanical:

- [test_golden_datasets.py](../tests/unit/test_golden_datasets.py) loads the frozen 44-id inventory from
  [test_analysis_contract.py](../tests/unit/test_analysis_contract.py) and asserts that the core and deferred
  tables above are disjoint and together equal exactly those 44 ids, each appearing once in this document.
- The same test reads the `golden-id:` markers and the frozen `GOLDEN_IDS` list in the Kotlin test and asserts
  both equal the core table here, in the same order.
- A new core analysis therefore needs three things in one change: a row in the core table, a marked golden test,
  and its place in `GOLDEN_IDS`. A new deferred analysis needs its row and reason in the deferred table.
