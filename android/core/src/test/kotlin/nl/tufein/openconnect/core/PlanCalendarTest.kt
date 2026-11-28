package nl.tufein.openconnect.core

import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** K2: the plan as an iCalendar file, checked against the rules of RFC 5545 rather than against a copy of itself. */
class PlanCalendarTest {
    private val plan = TrainingPlans.build(PlanConfig(PlanGoal.TEN_K, runsPerWeek = 3, weeks = 8, start = "2026-11-02", baselineKm = 30.0))
    private val stamp = Instant.parse("2026-11-28T16:30:15Z")

    private fun words(name: String = "Cercis: 10K plan") = PlanCalendar.Words(
        calendarName = name,
        sessionNames = mapOf(
            SessionType.EASY to "Easy run",
            SessionType.LONG to "Long run",
            SessionType.TEMPO to "Tempo run",
            SessionType.INTERVALS to "Intervals",
            SessionType.RACE to "Race day",
        ),
        sessionHints = mapOf(SessionType.EASY to "Keep it easy, you can talk.", SessionType.RACE to "Go for it."),
        category = "Running",
        weekLabel = { week, weeks -> "Week $week of $weeks" },
    )

    private fun ics(name: String = "Cercis: 10K plan", plan: TrainingPlan = this.plan) = PlanCalendar.toIcs(plan, words(name), stamp)

    /** Section 3.1 read backwards: split on CRLF, then glue a continuation line (it starts with a space) onto the one before. */
    private fun unfold(text: String): List<String> {
        val out = ArrayList<String>()
        for (physical in text.removeSuffix("\r\n").split("\r\n")) {
            if (physical.startsWith(" ") && out.isNotEmpty()) out[out.lastIndex] = out.last() + physical.substring(1) else out += physical
        }
        return out
    }

    private fun events(text: String): List<Map<String, String>> {
        val result = ArrayList<Map<String, String>>()
        var current: MutableMap<String, String>? = null
        for (line in unfold(text)) {
            when {
                line == "BEGIN:VEVENT" -> current = LinkedHashMap()
                line == "END:VEVENT" -> { result += current!!; current = null }
                current != null -> current[line.substringBefore(':')] = line.substringAfter(':')
            }
        }
        return result
    }

    @Test
    fun theFileIsAWellFormedCalendar() {
        val text = ics()
        val lines = unfold(text)
        assertEquals("BEGIN:VCALENDAR", lines.first())
        assertEquals("END:VCALENDAR", lines.last())
        assertContains(lines, "VERSION:2.0")
        assertContains(lines, "PRODID:${PlanCalendar.PRODID}")
        assertTrue(text.endsWith("\r\n"))
        // Every line break is CRLF: a bare LF or CR would be a different file for strict readers.
        assertFalse(text.replace("\r\n", "").contains('\n'))
        assertFalse(text.replace("\r\n", "").contains('\r'))
        assertEquals(lines.count { it.startsWith("BEGIN:VEVENT") }, lines.count { it == "END:VEVENT" })
    }

    @Test
    fun noLineIsLongerThan75OctetsEvenWithLongNamesAndMultibyteCharacters() {
        val name = "Marathon training für Ünïcode “quotes” — ".repeat(6) + "é".repeat(80) + "日本語".repeat(20)
        val text = ics(name)
        for (physical in text.removeSuffix("\r\n").split("\r\n")) {
            assertTrue(physical.toByteArray(Charsets.UTF_8).size <= PlanCalendar.MAX_LINE_OCTETS, "too long: $physical")
        }
        // Folding loses nothing: unfolding gives the name back, whole characters and all.
        val calName = unfold(text).first { it.startsWith("X-WR-CALNAME:") }.removePrefix("X-WR-CALNAME:")
        assertEquals(name.replace(",", "\\,"), calName)
        assertFalse(text.contains('�'), "a character was cut in half")
    }

    @Test
    fun textValuesAreEscapedAsTheStandardSays() {
        assertEquals("a\\\\b\\;c\\,d\\ne", PlanCalendar.escape("a\\b;c,d\ne"))
        assertEquals("one\\ntwo\\nthree", PlanCalendar.escape("one\r\ntwo\rthree"))
        assertEquals("tabgone", PlanCalendar.escape("tab\u0009gone")) // other control characters are dropped
        val text = ics("Plan; with, odd \\ chars\nand a break")
        val calName = unfold(text).first { it.startsWith("X-WR-CALNAME:") }
        assertEquals("X-WR-CALNAME:Plan\\; with\\, odd \\\\ chars\\nand a break", calName)
        // The escaped value holds no raw line break, so the file keeps one line per property.
        assertFalse(calName.contains('\n'))
    }

    @Test
    fun everySessionIsOneAllDayEventOnItsOwnDay() {
        val sessions = plan.weeks.flatMap { w -> w.sessions.map { w to it } }
        val events = events(ics())
        assertEquals(sessions.size, events.size)
        val compact = DateTimeFormatter.BASIC_ISO_DATE
        for ((event, pair) in events.zip(sessions)) {
            val (week, session) = pair
            assertEquals(compact.format(session.date), event["DTSTART;VALUE=DATE"])
            assertEquals(compact.format(session.date.plusDays(1)), event["DTEND;VALUE=DATE"], "all-day events end the day after")
            assertEquals("20261128T163015Z", event["DTSTAMP"])
            assertEquals("TRANSPARENT", event["TRANSP"], "a run does not make you busy for the rest of the calendar")
            assertEquals("Running", event["CATEGORIES"])
            assertContains(event.getValue("DESCRIPTION"), "Week ${week.number} of ${plan.weeks.size}")
        }
    }

    @Test
    fun theSummaryNamesTheSessionAndItsDistanceWithADotWhateverTheLanguage() {
        val previous = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("nl-NL")) // a comma decimal separator must not leak into the file
            val first = plan.weeks.first().sessions.first()
            val summary = events(ics()).first().getValue("SUMMARY")
            val km = String.format(java.util.Locale.ROOT, "%.1f", first.distanceKm)
            assertEquals("Easy run · $km km".replace("Easy run", words().sessionNames.getValue(first.type)), summary)
            assertFalse(summary.contains("km,"))
            assertContains(summary, ".")
        } finally {
            java.util.Locale.setDefault(previous)
        }
    }

    @Test
    fun theRaceDayIsInTheCalendarAndNamedAsSuch() {
        val raceEvent = events(ics()).last()
        assertContains(raceEvent.getValue("SUMMARY"), "Race day")
        assertEquals(DateTimeFormatter.BASIC_ISO_DATE.format(plan.raceDate), raceEvent["DTSTART;VALUE=DATE"])
        assertContains(raceEvent.getValue("DESCRIPTION"), "Go for it.")
    }

    @Test
    fun everyEventHasItsOwnStableIdentity() {
        val first = events(ics()).map { it.getValue("UID") }
        assertEquals(first.size, first.toSet().size, "UIDs must be unique inside one file")
        // Importing the file again later must update the events, not add copies: nothing about the moment is in the UID.
        val later = events(PlanCalendar.toIcs(plan, words(), Instant.parse("2027-01-01T00:00:00Z"))).map { it.getValue("UID") }
        assertEquals(first, later)
        for (uid in first) assertTrue(uid.endsWith("@openconnect") && uid.none { it.isWhitespace() }, uid)
    }

    @Test
    fun anAdaptedSessionKeepsItsIdentityWhenItsTypeChanges() {
        // The same week and place in the week with another type: same UID, so a calendar app updates the event.
        val week = plan.weeks[2]
        val changed = week.sessions.mapIndexed { i, s -> if (i == 1) s.copy(type = SessionType.TEMPO) else s }
        val altered = plan.copy(weeks = plan.weeks.map { if (it.number == week.number) it.copy(sessions = changed) else it })
        assertEquals(events(ics()).map { it["UID"] }, events(ics(plan = altered)).map { it["UID"] })
        assertTrue(events(ics(plan = altered)).any { it.getValue("SUMMARY").startsWith("Tempo run") })
    }

    @Test
    fun aMissingWordFallsBackToTheTypeName() {
        val bare = PlanCalendar.Words("x", emptyMap(), emptyMap(), "Running") { w, n -> "$w/$n" }
        val text = PlanCalendar.toIcs(plan, bare, stamp)
        assertContains(unfold(text).first { it.startsWith("SUMMARY:") }, "easy")
        assertFalse(unfold(text).any { it == "DESCRIPTION:" })
    }

    @Test
    fun theFileIsPlainUtf8WithoutAByteOrderMark() {
        val bytes = ics("Café").toByteArray(Charsets.UTF_8)
        assertFalse(bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte(), "no byte order mark")
        assertEquals('B'.code.toByte(), bytes[0])
        assertEquals(LocalDate.parse("2026-11-02"), plan.start)
    }
}
