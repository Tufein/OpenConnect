// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.watch

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import nl.tufein.openconnect.core.watch.ble.CalendarItem

/** True when Android lets this app read the calendar (v1.42.0, B4). */
fun hasCalendarPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

/**
 * v1.42.0 (B4): the phone's appointments between two moments, for the watch. Reads only the title, the place, the start,
 * the end and "all day" of each occurrence (repeats included, through `Instances`), from calendars that are shown, and
 * leaves out appointments that were declined. Nothing is kept. Without the permission, or when the calendar cannot be
 * read, there are no appointments.
 */
object AndroidCalendarReader {
    /** More than a watch can show in one answer; the rest would not fit anyway. */
    private const val MAX_ROWS = 100

    private val COLUMNS = arrayOf(
        CalendarContract.Instances.TITLE,
        CalendarContract.Instances.EVENT_LOCATION,
        CalendarContract.Instances.BEGIN,
        CalendarContract.Instances.END,
        CalendarContract.Instances.ALL_DAY,
    )

    fun read(context: Context, from: Instant, to: Instant, zone: ZoneId = ZoneId.systemDefault()): List<CalendarItem> {
        if (!hasCalendarPermission(context) || !from.isBefore(to)) return emptyList()
        // all-day appointments are stored from midnight UTC: ask a day wider and place them on the local day below
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from.minusSeconds(86_400).toEpochMilli())
            ContentUris.appendId(it, to.plusSeconds(86_400).toEpochMilli())
        }.build()
        // v2.0.0-rc.4: SELF_ATTENDEE_STATUS is NULL for an event the person did not answer; SQL's NULL != 2 is NULL, so
        // those events used to fall out. Keep them, and only leave out an explicit "declined".
        val where = "${CalendarContract.Instances.VISIBLE} = 1 AND (" +
            "${CalendarContract.Instances.SELF_ATTENDEE_STATUS} IS NULL OR " +
            "${CalendarContract.Instances.SELF_ATTENDEE_STATUS} != ${CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED})"
        val out = ArrayList<CalendarItem>()
        try {
            context.contentResolver.query(uri, COLUMNS, where, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                while (c.moveToNext() && out.size < MAX_ROWS) {
                    val allDay = c.getInt(4) == 1
                    var start = Instant.ofEpochMilli(c.getLong(2))
                    var end = Instant.ofEpochMilli(c.getLong(3))
                    if (allDay) {
                        start = start.atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(zone).toInstant()
                        end = end.atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(zone).toInstant()
                    }
                    if (!end.isAfter(from) && start != from || !start.isBefore(to)) continue
                    out += CalendarItem(
                        title = c.getString(0)?.takeIf { it.isNotBlank() } ?: "(no title)",
                        start = start,
                        end = if (end.isBefore(start)) start else end,
                        allDay = allDay,
                        location = c.getString(1)?.takeIf { it.isNotBlank() },
                    )
                }
            }
        } catch (e: SecurityException) {
            return emptyList()
        } catch (e: IllegalArgumentException) {
            return emptyList()
        }
        return out
    }
}
