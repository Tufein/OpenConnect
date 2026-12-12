"""N1: docs/ANALYSIS-CONTRACT.md cannot lose a calculation unnoticed.

The contract page pins, per existing analysis, its input, output, unit, window and
known limits. This test reads that inventory straight out of the code in three
layers: every `object *Calculator` in the Android core must be named on the page,
every frozen (file, entry point) pair must still exist and still be the row's
stated entry point, and every `ChartMetric` value must be named on the page. It
deliberately does not pin any output number: golden datasets are N2, a
contribution path is N3 and UI references are N4.
"""

import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CONTRACT = ROOT / "docs" / "ANALYSIS-CONTRACT.md"
CORE = (
    ROOT / "android" / "core" / "src" / "main" / "kotlin" / "nl" / "tufein" / "openconnect" / "core"
)
KT = "android/core/src/main/kotlin/nl/tufein/openconnect/core"

# Frozen N1 inventory: analysis id -> (repo-relative file, entry point in the Code column).
EXPECTED = {
    "readiness": (f"{KT}/Readiness.kt", "ReadinessCalculator.compute"),
    "training-load": (f"{KT}/TrainingLoad.kt", "TrainingLoadCalculator.compute"),
    "ramp-rate": (f"{KT}/RampRate.kt", "RampRateCalculator.compute"),
    "form": (f"{KT}/Form.kt", "FormCalculator.compute"),
    "today-advice": (f"{KT}/Form.kt", "TodayAdviceCalculator.compute"),
    "training-status": (f"{KT}/TrainingStatus.kt", "TrainingStatusCalculator.compute"),
    "vo2max": (f"{KT}/Vo2Max.kt", "Vo2Max.summary"),
    "race-shape": (f"{KT}/RaceShape.kt", "RaceShapeCalculator.compute"),
    "threshold": (f"{KT}/ThresholdEstimate.kt", "ThresholdCalculator.estimate"),
    "pace-zones": (f"{KT}/PaceZones.kt", "PaceZones.timeInZones"),
    "heart-zones": (f"{KT}/HeartZones.kt", "HeartZones.timeInZones"),
    "chart-insight": (f"{KT}/ChartInsight.kt", "ChartInsight.of"),
    "day-insights": (f"{KT}/DayInsights.kt", "DayInsights.of"),
    "device-comparison": (f"{KT}/DeviceComparison.kt", "DeviceComparison.of"),
    "early-warning": (f"{KT}/EarlyWarning.kt", "EarlyWarning.compute"),
    "journal-insights": (f"{KT}/Journal.kt", "JournalInsights.effects"),
    "monotony-strain": (f"{KT}/Recovery.kt", "MonotonyCalculator.compute"),
    "sleep-need": (f"{KT}/Recovery.kt", "SleepNeedCalculator.compute"),
    "sleep-consistency": (f"{KT}/SleepConsistency.kt", "SleepConsistencyCalculator.compute"),
    "sleep-regularity": (f"{KT}/SleepRegularity.kt", "SleepRegularityCalculator.compute"),
    "resting-hr-trend": (f"{KT}/RestingHrTrend.kt", "RestingHrTrendCalculator.compute"),
    "step-goal-week": (f"{KT}/StepGoalWeek.kt", "StepGoalWeekCalculator.compute"),
    "hrv-status": (f"{KT}/HrvStatus.kt", "HrvStatusCalculator.compute"),
    "hrv-band": (f"{KT}/HrvBand.kt", "HrvBandCalculator.compute"),
    "breathing": (f"{KT}/Breathing.kt", "BreathingCalculator.compute"),
    "gap": (f"{KT}/RunningForm.kt", "RunningFormCalculator.compute"),
    "achievements": (f"{KT}/Achievements.kt", "AchievementsCalculator.compute"),
    "year-score": (f"{KT}/YearScore.kt", "YearScoreCalculator.compute"),
    "season-plan": (f"{KT}/SeasonPlan.kt", "SeasonPlanner.plan"),
    "heatmap": (f"{KT}/Heatmap.kt", "Heatmap.build"),
    "route-matcher": (f"{KT}/RouteMatcher.kt", "RouteMatcher.isSameRoute"),
    "best-efforts": (f"{KT}/BestEfforts.kt", "BestEfforts.inTrack"),
    "personal-records": (f"{KT}/Stats.kt", "personalRecords"),
    "weekly-summary": (f"{KT}/Stats.kt", "StatsService.summary"),
    "look-back": (f"{KT}/LookBack.kt", "LookBackCalculator.report"),
    "year-overview": (f"{KT}/YearOverview.kt", "YearOverviewCalculator.compute"),
    "health-years": (f"{KT}/HealthYears.kt", "HealthYearsCalculator.compute"),
    "on-this-day": (f"{KT}/OnThisDay.kt", "OnThisDayCalculator.compute"),
    "streaks": (f"{KT}/Streaks.kt", "Streaks.compute"),
    "activity-around": (f"{KT}/ActivityAround.kt", "ActivityAroundCalculator.compute"),
    "py-dashboard": ("src/openconnect/services/dashboard.py", "DashboardService.summary"),
    "py-records": ("src/openconnect/services/records.py", "personal_records"),
    "py-achievements": ("src/openconnect/services/achievements.py", "compute_achievements"),
    "py-kilometre-splits": ("src/openconnect/ai/facts.py", "kilometre_splits"),
}


def _calculator_objects() -> set[str]:
    found = set()
    for path in CORE.rglob("*.kt"):
        found.update(re.findall(r"object\s+(\w+Calculator)\b", path.read_text(encoding="utf-8")))
    return found


def _chart_metrics() -> list[str]:
    text = (CORE / "ChartInsight.kt").read_text(encoding="utf-8")
    text = re.sub(r"/\*.*?\*/", "", text, flags=re.S)
    match = re.search(r"enum class ChartMetric \{([^;]*);", text, re.S)
    assert match, "enum class ChartMetric not found in ChartInsight.kt"
    body = re.sub(r"//[^\n]*", "", match.group(1))
    return re.findall(r"\b[A-Z][A-Z0-9_]+\b", body)


def _row_ids(text: str) -> list[str]:
    return re.findall(r"^\| `([^`]+)` \|", text, re.M)


def test_every_calculator_object_in_core_is_named_in_the_contract():
    text = CONTRACT.read_text(encoding="utf-8")
    missing = sorted(name for name in _calculator_objects() if name not in text)
    assert missing == [], f"calculators without a contract row: {missing}"


def test_the_frozen_inventory_matches_the_files_entry_points_and_rows():
    text = CONTRACT.read_text(encoding="utf-8")
    assert _row_ids(text) == list(EXPECTED), "contract rows and the frozen inventory differ"
    for analysis, (relative, symbol) in EXPECTED.items():
        path = ROOT / relative
        assert path.is_file(), f"{analysis}: {relative} does not exist"
        code = path.read_text(encoding="utf-8")
        root_name, _, leaf = symbol.partition(".")
        assert root_name in code, f"{analysis}: {root_name} not found in {relative}"
        if leaf:
            assert re.search(rf"\b{re.escape(leaf)}\b", code), (
                f"{analysis}: {leaf} not found in {relative}"
            )
        rows = [line for line in text.splitlines() if line.startswith(f"| `{analysis}` |")]
        assert len(rows) == 1 and text.count(f"`{analysis}`") == 1, (
            f"{analysis}: contract row must appear exactly once"
        )
        assert symbol in rows[0], f"{analysis}: {symbol} not named in its contract row"


def test_every_chart_metric_is_named_in_the_contract():
    text = CONTRACT.read_text(encoding="utf-8")
    metrics = _chart_metrics()
    assert len(metrics) == 14, f"ChartMetric parsing drifted: {metrics}"
    missing = [metric for metric in metrics if metric not in text]
    assert missing == [], f"ChartMetric values without a contract mention: {missing}"
