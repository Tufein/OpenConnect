package nl.tufein.openconnect.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * v1.34.0 (E5): an activity's name and sport changed afterwards. The id, the source, the device, the numbers and the
 * track stay, so the detail screen still says where it came from. A sync never writes an activity it already has, so
 * the change sticks; a restore of an older backup brings the old name back, like any other restore.
 */
object ActivityEdit {
    const val MAX_NAME = 80

    /** The changed activity, or null for a blank name: an activity always keeps a name. */
    fun apply(activity: Activity, name: String, sport: Sport): Activity? {
        val clean = name.trim().replace(WHITESPACE, " ").take(MAX_NAME).trim()
        if (clean.isEmpty()) return null
        return activity.copy(name = clean, sport = sport)
    }

    private val WHITESPACE = Regex("\\s+")
}

/**
 * v1.34.0 (E5): the notes written on activities, by activity id. They stay on the phone and in the backup; they are
 * never part of an activity, so nothing that sends activities (the coach, the AI report, the phone push) ever sees them.
 */
data class ActivityNotes(val notes: Map<String, String> = emptyMap()) {
    fun of(id: String): String? = notes[id]

    /** [text] tidied and cut to [MAX_LENGTH]; a blank text removes the note. */
    fun with(id: String, text: String): ActivityNotes {
        val clean = text.trim().take(MAX_LENGTH).trim()
        return if (clean.isEmpty()) without(id) else copy(notes = notes + (id to clean))
    }

    fun without(id: String): ActivityNotes = if (id in notes) copy(notes = notes - id) else this

    /** A merge: the note of [from] goes onto [to], after [to]'s own when both have one. */
    fun move(from: String, to: String): ActivityNotes {
        val moved = notes[from] ?: return this
        val text = notes[to]?.let { "$it\n\n$moved" } ?: moved
        return copy(notes = notes - from + (to to text.take(MAX_LENGTH)))
    }

    fun encode(): String = JsonObject(notes.toSortedMap().mapValues { JsonPrimitive(it.value) }).toString()

    companion object {
        const val MAX_LENGTH = 1000

        /** Empty for nothing stored or a damaged text; a note that is not text is skipped. */
        fun decode(text: String?): ActivityNotes {
            if (text.isNullOrBlank()) return ActivityNotes()
            return try {
                val o = Json.parseToJsonElement(text) as? JsonObject ?: return ActivityNotes()
                ActivityNotes(o.mapNotNull { (id, v) -> (v as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.let { id to it } }.toMap())
            } catch (_: Exception) {
                ActivityNotes()
            }
        }
    }
}
