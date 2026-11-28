package nl.tufein.openconnect.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The training plan as an iCalendar file (RFC 5545), so the sessions show up in any calendar app (v1.23.0, K2): one
 * all-day event per planned session, which does not block the day as busy time. Nothing is sent anywhere; the app saves
 * the text to the file you choose.
 *
 * Calendar apps treat the UID as the identity of an event, so it is built from the plan's start, goal, week and the place
 * of the session in the week, never from its type or day: when a plan adaptation moves or changes a session and you
 * import the file again, the event is updated instead of showing up twice.
 */
object PlanCalendar {
    const val PRODID = "-//OpenConnect//Cercis training plan//EN"

    /** RFC 5545 section 3.1: no content line is longer than 75 octets, not counting the line break. */
    const val MAX_LINE_OCTETS = 75

    /** The words in the calendar, in the language of the app. */
    class Words(
        val calendarName: String,
        val sessionNames: Map<SessionType, String>,
        val sessionHints: Map<SessionType, String>,
        val category: String,
        val weekLabel: (week: Int, weeks: Int) -> String,
    )

    private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)

    fun toIcs(plan: TrainingPlan, words: Words, stamp: Instant): String {
        val stampText = STAMP.format(stamp)
        val lines = ArrayList<String>()
        lines += "BEGIN:VCALENDAR"
        lines += "VERSION:2.0"
        lines += "PRODID:$PRODID"
        lines += "CALSCALE:GREGORIAN"
        lines += "METHOD:PUBLISH"
        lines += "X-WR-CALNAME:" + escape(words.calendarName)
        for (week in plan.weeks) {
            for ((index, session) in week.sessions.withIndex()) {
                val name = words.sessionNames[session.type] ?: session.type.name.lowercase()
                val km = String.format(Locale.ROOT, "%.1f", session.distanceKm)
                val hint = words.sessionHints[session.type]
                lines += "BEGIN:VEVENT"
                lines += "UID:" + uid(plan, week.number, index)
                lines += "DTSTAMP:$stampText"
                lines += "DTSTART;VALUE=DATE:" + day(session.date)
                lines += "DTEND;VALUE=DATE:" + day(session.date.plusDays(1)) // all-day events end the day after
                lines += "SUMMARY:" + escape("$name · $km km")
                lines += "DESCRIPTION:" + escape(listOfNotNull(words.weekLabel(week.number, plan.weeks.size), hint).joinToString("\n"))
                lines += "CATEGORIES:" + escape(words.category)
                lines += "TRANSP:TRANSPARENT"
                lines += "END:VEVENT"
            }
        }
        lines += "END:VCALENDAR"
        return lines.joinToString("") { fold(it) + "\r\n" }
    }

    /** The stable identity of one session: see the class text. */
    fun uid(plan: TrainingPlan, week: Int, index: Int): String =
        "cercis-${plan.start}-${plan.config.goal.name.lowercase()}-w$week-s${index + 1}@openconnect"

    private fun day(date: LocalDate): String = DateTimeFormatter.BASIC_ISO_DATE.format(date)

    /** TEXT values (RFC 5545 section 3.3.11): a backslash, a semicolon and a comma are escaped, a line break becomes `\n`. */
    internal fun escape(text: String): String {
        val out = StringBuilder(text.length + 8)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '\\' -> out.append("\\\\")
                c == ';' -> out.append("\\;")
                c == ',' -> out.append("\\,")
                c == '\r' -> {
                    out.append("\\n")
                    if (i + 1 < text.length && text[i + 1] == '\n') i++
                }
                c == '\n' -> out.append("\\n")
                c.code < 0x20 || c.code == 0x7F -> Unit // other control characters have no place in a calendar line
                else -> out.append(c)
            }
            i++
        }
        return out.toString()
    }

    /**
     * Folds a content line at [MAX_LINE_OCTETS] octets (section 3.1): the break is a line break and one space, which the
     * reader takes away again. The cut falls between characters, never inside the bytes of one.
     */
    internal fun fold(line: String): String {
        if (line.toByteArray(Charsets.UTF_8).size <= MAX_LINE_OCTETS) return line
        val out = StringBuilder()
        var octets = 0
        var limit = MAX_LINE_OCTETS
        var i = 0
        while (i < line.length) {
            val cp = line.codePointAt(i)
            val chars = Character.charCount(cp)
            val size = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8).size
            if (octets + size > limit) {
                out.append("\r\n ")
                octets = 0
                limit = MAX_LINE_OCTETS - 1 // the leading space counts
            }
            out.appendCodePoint(cp)
            octets += size
            i += chars
        }
        return out.toString()
    }
}
