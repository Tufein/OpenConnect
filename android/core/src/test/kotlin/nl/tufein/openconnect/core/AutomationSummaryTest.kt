// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import java.io.File
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** v1.30.0 (K3): the summary Tasker and Home Assistant can read. */
class AutomationSummaryTest {
    private val today = LocalDate.parse("2026-11-28")
    private val run = Activity(
        id = "garmin:1", name = "Secret route past my house", sport = Sport.RUNNING,
        startTime = Instant.parse("2026-11-27T06:30:12.345Z"), durationS = 1830.0, distanceM = 7234.5,
        track = listOf(TrackPoint(Instant.parse("2026-11-27T06:30:12Z"), lat = 52.123456, lon = 5.654321)),
    )
    private val day = DailySummary(today, steps = 8123, restingHr = 52, hrvMs = 61, bodyBatteryHigh = 87)
    private val night = SleepSummary(today, durationS = 7 * 3600 + 1790, score = 81)
    private val week = WeeklySummary(today.minusDays(5), today.plusDays(1), activityCount = 3, totalDistanceM = 21_456.0)

    @Test
    fun `everything known is there with plain values`() {
        val s = AutomationSummary.build(today, day, 74, night, AdviceLevel.EASY, week, run)
        assertEquals(1, s["version"])
        assertEquals("2026-11-28", s["date"])
        assertEquals(8123, s["steps"])
        assertEquals(52, s["resting_hr"])
        assertEquals(61, s["hrv_ms"])
        assertEquals(87, s["body_battery"])
        assertEquals(74, s["readiness"])
        assertEquals(450, s["sleep_minutes"])
        assertEquals(81, s["sleep_score"])
        assertEquals("easy", s["advice"])
        assertEquals(21.46, s["week_km"])
        assertEquals(3, s["week_activities"])
        assertEquals("running", s["last_sport"])
        assertEquals("2026-11-27T06:30:12Z", s["last_start"])
        assertEquals(7.23, s["last_km"])
        assertEquals(31, s["last_minutes"])
    }

    @Test
    fun `what is not known is left out rather than sent as zero`() {
        val s = AutomationSummary.build(today, null, null, null, null, null, null)
        assertEquals(setOf("version", "date"), s.keys)
        val quiet = AutomationSummary.build(today, DailySummary(today), null, SleepSummary(today), null, null, null)
        assertEquals(setOf("version", "date"), quiet.keys, "no steps and no sleep are not 0 steps and 0 minutes")
    }

    @Test
    fun `yesterday's numbers are not passed off as today's`() {
        val s = AutomationSummary.build(today, day.copy(date = today.minusDays(1)), null, null, null, null, null)
        assertFalse("steps" in s)
    }

    @Test
    fun `never a name, a place or a track`() {
        val s = AutomationSummary.build(today, day, 74, night, AdviceLevel.EASY, week, run)
        val text = s.toString()
        for (forbidden in listOf("Secret", "route", "52.12", "5.65", "garmin:1")) assertFalse(forbidden in text, forbidden)
        assertTrue(s.values.all { it is Int || it is Double || it is String })
    }

    @Test
    fun `every key built is in the list of keys, in its order`() {
        val s = AutomationSummary.build(today, day, 74, night, AdviceLevel.EASY, week, run)
        assertEquals(AutomationSummary.KEYS, s.keys.toList())
    }

    @Test
    fun `the summary from the store matches what is stored`() {
        val repo = InMemoryRepository()
        repo.upsertDaily(day)
        repo.upsertSleep(night)
        repo.upsertActivity(run)
        repo.upsertActivity(run.copy(id = "older", startTime = run.startTime.minusSeconds(86_400 * 3)))
        val s = AutomationSummary.of(repo, StatsService(repo) { Instant.parse("2026-11-28T12:00:00Z") }, today)
        assertEquals(8123, s["steps"])
        assertEquals(450, s["sleep_minutes"])
        assertEquals("2026-11-27T06:30:12Z", s["last_start"], "the newest activity")
        assertEquals(2, s["week_activities"])
    }

    @Test
    fun `the privacy register lists it as leaving for other apps, with no server of its own`() {
        val spec = nl.tufein.openconnect.core.privacy.PrivacyRegister.bySubject.getValue(nl.tufein.openconnect.core.privacy.PrivacySubject.AUTOMATION)
        assertEquals(nl.tufein.openconnect.core.privacy.PrivacyGroup.LEAVES_PHONE, spec.group)
        val send = spec.operations.single()
        assertEquals(nl.tufein.openconnect.core.privacy.PrivacyPlace.OTHER_APPS, send.destination)
        assertTrue(send.destination.hosts.isEmpty())
        assertTrue(nl.tufein.openconnect.core.privacy.PrivacyNever.GPS_POINTS in send.never)
        assertTrue(nl.tufein.openconnect.core.privacy.PrivacyNever.JOURNAL in send.never)
    }

    @Test
    fun `the automation guide names the action and every key`() {
        val doc = document()
        assertTrue(AutomationSummary.ACTION in doc)
        for (key in AutomationSummary.KEYS) assertTrue("`$key`" in doc, "docs/AUTOMATION.md does not describe $key")
    }

    private fun document(): String {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, "docs/AUTOMATION.md")
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        error("docs/AUTOMATION.md not found")
    }
}
