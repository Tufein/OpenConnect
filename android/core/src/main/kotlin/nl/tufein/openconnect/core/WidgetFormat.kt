package nl.tufein.openconnect.core

/**
 * The three shapes the home-screen widget can take. The launcher owns the size; the widget picks the layout that fits
 * and shows more when there is room. Added in v1.7.0.
 */
enum class WidgetFormat {
    /** Two cells wide or one high: readiness and today's steps, nothing else. */
    SMALL,

    /** The usual card (three by two cells): readiness, steps and this week's activity goal. */
    MEDIUM,

    /** Four by three cells or more: the medium card plus last night's sleep and the resting heart rate. */
    LARGE,
}

/** Picks a [WidgetFormat] from the space the launcher reports, in dp. */
object WidgetFormats {
    /** Three cells wide (70 × 3 − 30), the size the widget asks for by default. */
    const val MEDIUM_WIDTH_DP = 180

    /** Four cells wide. */
    const val LARGE_WIDTH_DP = 250

    /** Two cells high. */
    const val MEDIUM_HEIGHT_DP = 110

    /** Three cells high. */
    const val LARGE_HEIGHT_DP = 180

    /**
     * A size the launcher does not report yet (both numbers zero) means "no options": the default card, exactly what
     * the widget looked like before v1.7.0.
     */
    fun forSize(widthDp: Int, heightDp: Int): WidgetFormat = when {
        widthDp <= 0 && heightDp <= 0 -> WidgetFormat.MEDIUM
        widthDp >= LARGE_WIDTH_DP && heightDp >= LARGE_HEIGHT_DP -> WidgetFormat.LARGE
        widthDp >= MEDIUM_WIDTH_DP && heightDp >= MEDIUM_HEIGHT_DP -> WidgetFormat.MEDIUM
        else -> WidgetFormat.SMALL
    }
}

/**
 * v1.36.0 (G8): how the widget is drawn, following the app's own choices. [pixel] uses the pixel letters (Jersey) and
 * shows readiness as a three-digit arcade score; [framed] draws the Retro style's square frame in the theme's accent
 * colour around the screen. The colours always come from the chosen palette, so the LCD palette (G3) needs nothing extra.
 */
data class WidgetLook(val pixel: Boolean, val framed: Boolean)

object WidgetLooks {
    /** Pixel letters follow the letters choice ("pixel"); the frame follows the Retro style ("retro"), as in the app. */
    fun of(style: String?, letters: String?): WidgetLook = WidgetLook(pixel = letters == "pixel", framed = style == "retro")

    /** Readiness as an arcade score: three digits, so 72 reads "072". Out of range is clamped to 0 to 999. */
    fun score(value: Int): String = value.coerceIn(0, 999).toString().padStart(3, '0')
}
