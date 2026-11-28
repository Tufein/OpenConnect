package nl.tufein.openconnect.widget

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.WidgetFormat
import nl.tufein.openconnect.core.WidgetLook
import nl.tufein.openconnect.core.WidgetLooks
import nl.tufein.openconnect.core.WidgetSummary
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.ui.Palette
import nl.tufein.openconnect.ui.colorSchemeFor
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeWidgetViewsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    /** The saved language lives in the preferences; leave the default behind for the other tests. */
    @After
    fun resetLanguage() {
        SettingsStore(context) { null }.appLanguage = "system"
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().remove("theme_palette").remove("theme_mode").commit()
    }

    private fun view(summary: WidgetSummary?, format: WidgetFormat = WidgetFormat.MEDIUM): View {
        Locale.setDefault(Locale.US)
        // RemoteViews.apply does not add the inflated layout to the parent it is given; it returns it.
        return HomeWidgetViews.build(context, summary, format).apply(context, FrameLayout(context))
    }

    private fun View.text(id: Int) = findViewById<TextView>(id).text.toString()

    private fun texts(summary: WidgetSummary?): Triple<String, String, String> {
        val root = view(summary)
        return Triple(root.text(R.id.widget_readiness), root.text(R.id.widget_steps), root.text(R.id.widget_week))
    }

    @Test
    fun `readiness, steps against the goal and the week are shown`() {
        val (r, steps, week) = texts(WidgetSummary(readiness = 72, steps = 6500, stepsGoal = 10_000, weekActivities = 2, weekActivityGoal = 3))
        assertEquals("72", r)
        assertEquals("6,500 of 10,000 steps", steps)
        assertEquals("2 of 3 activities this week", week)
    }

    @Test
    fun `missing data shows a dash and no steps, a goal that is off shows only the count`() {
        assertEquals(Triple("–", "No steps yet", "0 activities this week"), texts(null))
        val (_, steps, week) = texts(WidgetSummary(null, 800, null, 4, 0))
        assertEquals("800 steps", steps)
        assertEquals("4 activities this week", week)
    }

    @Test
    fun `the small format leaves the week out`() {
        val root = view(WidgetSummary(64, 1200, 8000, 1, 3), WidgetFormat.SMALL)
        assertEquals("64", root.text(R.id.widget_readiness))
        assertEquals("1,200 of 8,000 steps", root.text(R.id.widget_steps))
        assertNull(root.findViewById<TextView>(R.id.widget_week))
        assertNull(root.findViewById<TextView>(R.id.widget_sleep))
    }

    @Test
    fun `the large format adds sleep and the resting heart rate`() {
        val root = view(
            WidgetSummary(72, 6500, 10_000, 2, 3, sleepMinutes = 7 * 60 + 8, restingHr = 52),
            WidgetFormat.LARGE,
        )
        assertEquals("72", root.text(R.id.widget_readiness))
        assertEquals("2 of 3 activities this week", root.text(R.id.widget_week))
        assertEquals("7 h 8 m of sleep", root.text(R.id.widget_sleep))
        assertEquals("Resting 52 bpm", root.text(R.id.widget_rest))
    }

    @Test
    fun `the large format says so when sleep and rest are missing`() {
        val root = view(WidgetSummary(50, 300, null, 0, 0), WidgetFormat.LARGE)
        assertEquals("No sleep yet", root.text(R.id.widget_sleep))
        assertEquals("No resting heart rate", root.text(R.id.widget_rest))
    }

    @Test
    fun `the saved app language, not the phone's, picks the words and the grouping`() {
        // The helper pins the phone to US English; only the saved app language below is German.
        SettingsStore(context) { null }.appLanguage = "de"
        val root = view(
            WidgetSummary(72, 6500, 10_000, 2, 3, sleepMinutes = 7 * 60 + 8, restingHr = 52),
            WidgetFormat.LARGE,
        )
        assertEquals("72", root.text(R.id.widget_readiness))
        assertEquals("6.500 von 10.000 Schritten", root.text(R.id.widget_steps))
        assertEquals("2 von 3 Aktivitäten diese Woche", root.text(R.id.widget_week))
        assertEquals("7 Std. 8 Min. Schlaf", root.text(R.id.widget_sleep))
        assertEquals("Ruhepuls 52 bpm", root.text(R.id.widget_rest))
    }

    // ------------------------------------------------------------------ v1.36.0 (G8): the widget in every style

    private fun styled(look: WidgetLook, format: WidgetFormat = WidgetFormat.MEDIUM): Pair<RemoteViews, View> {
        Locale.setDefault(Locale.US)
        val views = HomeWidgetViews.build(context, WidgetSummary(72, 6500, 10_000, 2, 3, sleepMinutes = 430, restingHr = 52), format, look)
        return views to views.apply(context, FrameLayout(context))
    }

    private fun View.color(): Int = (background as ColorDrawable).color

    @Test
    fun `the plain widget fills its frame with the screen and shows readiness as a number`() {
        val (views, root) = styled(WidgetLook(pixel = false, framed = false))
        assertEquals(R.layout.widget_home, views.layoutId)
        assertEquals("72", root.text(R.id.widget_readiness))
        assertEquals(0, root.paddingLeft)
        assertEquals(root.findViewById<View>(R.id.widget_screen).color(), root.color())
    }

    @Test
    fun `the retro style draws a square frame in the accent colour around the screen`() {
        val (_, root) = styled(WidgetLook(pixel = false, framed = true))
        val screen = root.findViewById<View>(R.id.widget_screen)
        assertTrue(root.paddingLeft > 0 && root.paddingLeft == root.paddingBottom, "a frame on every side")
        assertNotEquals(screen.color(), root.color(), "the frame stands out from the screen")
        assertEquals(root.findViewById<TextView>(R.id.widget_readiness).currentTextColor, root.color(), "the accent colour, as readiness")
    }

    @Test
    fun `the pixel letters have a layout of their own in every size and readiness reads like an arcade score`() {
        val pixel = WidgetLook(pixel = true, framed = true)
        assertEquals(R.layout.widget_home_pixel_small, styled(pixel, WidgetFormat.SMALL).first.layoutId)
        assertEquals(R.layout.widget_home_pixel_large, styled(pixel, WidgetFormat.LARGE).first.layoutId)
        val (views, root) = styled(pixel)
        assertEquals(R.layout.widget_home_pixel, views.layoutId)
        assertEquals("072", root.text(R.id.widget_readiness))
        assertEquals("6,500 of 10,000 steps", root.text(R.id.widget_steps), "only readiness becomes a score")
        val large = styled(pixel, WidgetFormat.LARGE).second
        assertEquals("7 h 10 m of sleep", large.text(R.id.widget_sleep))
        assertEquals("Resting 52 bpm", large.text(R.id.widget_rest))
    }

    @Test
    fun `the lcd palette paints the widget in its greens`() {
        val settings = SettingsStore(context) { null }
        settings.palette = "lcd"
        settings.themeMode = "dark"
        val lcd = colorSchemeFor(Palette.LCD, dark = true)
        val (_, root) = styled(WidgetLook(pixel = true, framed = true))
        assertEquals(lcd.background.toArgb(), root.findViewById<View>(R.id.widget_screen).color())
        assertEquals(lcd.primary.toArgb(), root.color())
    }

    @Test
    fun `without a saved choice the widget follows the default style and letters`() {
        assertEquals(WidgetLooks.of(SettingsStore(context) { null }.style, SettingsStore(context) { null }.letters), WidgetLook(pixel = false, framed = false))
    }
}
