package nl.tufein.openconnect.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.widget.RemoteViews
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import nl.tufein.openconnect.ui.Palette
import nl.tufein.openconnect.ui.colorSchemeFor
import nl.tufein.openconnect.MainActivity
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.WidgetFormat
import nl.tufein.openconnect.core.WidgetFormats
import nl.tufein.openconnect.core.WidgetLook
import nl.tufein.openconnect.core.WidgetLooks
import nl.tufein.openconnect.core.WidgetSummary
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.i18n.AppLocale
import java.text.NumberFormat
import java.time.LocalDate

/**
 * The home-screen widget: readiness, today's steps and the week's activity goal, tap to open the app. Since v1.7.0 it
 * comes in three formats: a small cell shows readiness and steps, the usual card adds the week, and a large card also
 * shows last night's sleep and the resting heart rate. Since v1.36.0 it follows the app's look too: the pixel letters with
 * readiness as an arcade score, and the Retro style's square frame ([WidgetLook]).
 */
class HomeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val summary = summaryOf(context)
        for (id in ids) manager.updateAppWidget(id, HomeWidgetViews.build(context, summary, formatOf(manager, id)))
    }

    /** The launcher calls this while the user drags the widget bigger or smaller; the layout follows. */
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) {
        manager.updateAppWidget(id, HomeWidgetViews.build(context, summaryOf(context), formatOf(newOptions)))
    }

    companion object {
        /** Redraws every widget on the home screen; called when new data arrived. Does nothing when there is no widget. */
        fun refresh(context: Context, summary: () -> WidgetSummary?) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, HomeWidget::class.java))
            if (ids.isEmpty()) return
            val data = summary()
            for (id in ids) manager.updateAppWidget(id, HomeWidgetViews.build(context, data, formatOf(manager, id)))
        }

        private fun summaryOf(context: Context): WidgetSummary? =
            runCatching { (context.applicationContext as OpenConnectApp).container.widgetSummary(LocalDate.now()) }.getOrNull()

        /** The launcher reports the smallest size the widget may take, in dp; older launchers report nothing. */
        private fun formatOf(manager: AppWidgetManager, id: Int): WidgetFormat = formatOf(manager.getAppWidgetOptions(id))

        private fun formatOf(options: Bundle): WidgetFormat = WidgetFormats.forSize(
            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH),
            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT),
        )
    }
}

object HomeWidgetViews {
    /** The widget is a RemoteViews, so it cannot read the Compose theme: paint it from the saved palette instead. */
    private fun schemeFor(context: Context): ColorScheme {
        val settings = (context.applicationContext as? OpenConnectApp)?.container?.settings ?: SettingsStore(context)
        val dark = when (settings.themeMode) {
            "dark" -> true
            "light" -> false
            else -> context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        }
        return colorSchemeFor(Palette.of(settings.palette), dark)
    }

    /** The look the app is set to: its style and letters, as saved. */
    private fun lookFor(context: Context): WidgetLook {
        val settings = (context.applicationContext as? OpenConnectApp)?.container?.settings ?: SettingsStore(context)
        return WidgetLooks.of(settings.style, settings.letters)
    }

    /** RemoteViews cannot change a font, so the pixel letters are a layout of their own for each format. */
    internal fun layoutFor(format: WidgetFormat, look: WidgetLook): Int = when (format) {
        WidgetFormat.SMALL -> if (look.pixel) R.layout.widget_home_pixel_small else R.layout.widget_home_small
        WidgetFormat.MEDIUM -> if (look.pixel) R.layout.widget_home_pixel else R.layout.widget_home
        WidgetFormat.LARGE -> if (look.pixel) R.layout.widget_home_pixel_large else R.layout.widget_home_large
    }

    fun build(
        context: Context,
        summary: WidgetSummary?,
        format: WidgetFormat = WidgetFormat.MEDIUM,
        look: WidgetLook = lookFor(context),
    ): RemoteViews {
        val views = RemoteViews(context.packageName, layoutFor(format, look))
        val colors = schemeFor(context)
        // The widget has no Activity to follow, so its texts and number grouping come from the saved app language.
        val localized = AppLocale.wrap(context, SettingsStore(context).appLanguage)
        val numbers = NumberFormat.getIntegerInstance(localized.resources.configuration.locales[0])
        // v1.36.0: the Retro style's square frame in the accent colour around the screen; elsewhere the screen fills it.
        val frame = if (look.framed) (FRAME_DP * context.resources.displayMetrics.density).toInt() else 0
        views.setInt(R.id.widget_root, "setBackgroundColor", (if (look.framed) colors.primary else colors.background).toArgb())
        views.setViewPadding(R.id.widget_root, frame, frame, frame, frame)
        views.setInt(R.id.widget_screen, "setBackgroundColor", colors.background.toArgb())
        views.setInt(R.id.widget_readiness_label, "setTextColor", colors.onSurfaceVariant.toArgb())
        views.setInt(R.id.widget_readiness, "setTextColor", colors.primary.toArgb())
        views.setInt(R.id.widget_steps, "setTextColor", colors.onBackground.toArgb())
        val dash = localized.getString(R.string.widget_none)
        val readiness = summary?.readiness?.let { if (look.pixel) WidgetLooks.score(it) else it.toString() }
        views.setTextViewText(R.id.widget_readiness, readiness ?: dash)
        views.setTextViewText(
            R.id.widget_steps,
            if (summary?.steps == null) {
                localized.getString(R.string.widget_steps_none)
            } else {
                val steps = numbers.format(summary.steps)
                if (summary.stepsGoal != null) {
                    localized.getString(R.string.widget_steps_goal, steps, numbers.format(summary.stepsGoal))
                } else {
                    localized.getString(R.string.widget_steps, steps)
                }
            },
        )
        if (format != WidgetFormat.SMALL) {
            views.setInt(R.id.widget_week, "setTextColor", colors.onSurfaceVariant.toArgb())
            views.setTextViewText(
                R.id.widget_week,
                if (summary == null || summary.weekActivityGoal == 0) {
                    localized.getString(R.string.widget_week_free, summary?.weekActivities ?: 0)
                } else {
                    localized.getString(R.string.widget_week, summary.weekActivities, summary.weekActivityGoal)
                },
            )
        }
        if (format == WidgetFormat.LARGE) {
            views.setInt(R.id.widget_sleep, "setTextColor", colors.onBackground.toArgb())
            views.setInt(R.id.widget_rest, "setTextColor", colors.onSurfaceVariant.toArgb())
            val sleep = summary?.sleepMinutes
            views.setTextViewText(
                R.id.widget_sleep,
                if (sleep == null) localized.getString(R.string.widget_sleep_none) else localized.getString(R.string.widget_sleep, sleep / 60, sleep % 60),
            )
            views.setTextViewText(
                R.id.widget_rest,
                summary?.restingHr?.let { localized.getString(R.string.widget_rest, it) } ?: localized.getString(R.string.widget_rest_none),
            )
        }
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        views.setOnClickPendingIntent(R.id.widget_root, open)
        return views
    }

    /** The width of the Retro frame. */
    private const val FRAME_DP = 3f
}
