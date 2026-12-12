package nl.tufein.openconnect.data

import android.content.Context
import android.content.SharedPreferences
import nl.tufein.openconnect.ai.AiSettings
import nl.tufein.openconnect.core.WeeklyGoals
import nl.tufein.openconnect.core.reports.AiVendor
import nl.tufein.openconnect.garmin.GarminSettings
import nl.tufein.openconnect.health.HealthSettings
import nl.tufein.openconnect.i18n.AppLocale
import nl.tufein.openconnect.notify.NudgeSettings
import nl.tufein.openconnect.sync.DeviceSyncSettings
import nl.tufein.openconnect.watch.GarminBleOptions
import nl.tufein.openconnect.watch.GarminBleWatch
import nl.tufein.openconnect.watch.GarminWatchMemory
import nl.tufein.openconnect.watch.BleSensor
import nl.tufein.openconnect.watch.LiveOptions
import nl.tufein.openconnect.watch.LiveSensorMemory
import java.util.Locale

/**
 * The theme a fresh install starts with: Olive, the near-black olive and warm cream of the editorial look. The wallpaper
 * colours and every older colour theme stay available in Settings.
 */
internal fun defaultPaletteKey(): String = "olive"

/**
 * App settings. Every key (Claude, Gemini, Garmin) lives in Android Keystore-backed encrypted preferences; if that is
 * unavailable on a device the key is simply not stored, never written in plain text.
 *
 * [secure] makes the encrypted preferences, or null when the phone cannot; tests pass plain preferences instead.
 */
class SettingsStore(
    private val context: Context,
    secure: () -> SharedPreferences? = { secretPreferences(context) },
) : AiSettings {
    private val prefs: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val securePrefs: SharedPreferences? by lazy(secure)

    /** Language of generated reports and coach answers: "en" or "nl". Defaults to the phone's language, not the app's own language choice. */
    override var language: String
        get() = prefs.getString(KEY_LANGUAGE, null) ?: if (AppLocale.systemLanguage() == "nl") "nl" else "en"
        set(value) = prefs.edit().putString(KEY_LANGUAGE, value).apply()

    /** "auto" (Claude, else Gemini, else the offline template), "template", "anthropic" or "gemini". */
    override var choice: String
        get() = prefs.getString(KEY_PROVIDER, "auto") ?: "auto"
        set(value) = prefs.edit().putString(KEY_PROVIDER, value).apply()

    override val canStoreKeys: Boolean get() = securePrefs != null

    /** A secret from the encrypted preferences: null when there is none, or when the phone's key store will not open it. */
    private fun secret(name: String): String? = try {
        securePrefs?.getString(name, null)
    } catch (_: Exception) {
        null
    }

    /**
     * Stores a secret in the encrypted preferences (a blank or null [value] removes it). Encrypting happens right here,
     * so a key store that has gone bad (after a restore from another phone, say) throws now: the secret is then simply
     * not stored, exactly as when the phone has no encrypted storage at all. It is never written in plain text, and it
     * never takes the screen down with it.
     */
    private fun putSecret(name: String, value: String?, trim: Boolean = false) {
        val store = securePrefs ?: return
        try {
            store.edit().apply { if (value.isNullOrBlank()) remove(name) else putString(name, if (trim) value.trim() else value) }.apply()
        } catch (_: Exception) {
            // not stored
        }
    }

    override fun key(vendor: AiVendor): String? = secret(keyName(vendor))

    override fun setKey(vendor: AiVendor, key: String?) = putSecret(keyName(vendor), key, trim = true)

    override fun model(vendor: AiVendor): String? = prefs.getString(modelName(vendor), null)?.takeIf { it.isNotBlank() }

    override fun setModel(vendor: AiVendor, model: String?) {
        prefs.edit().apply { if (model.isNullOrBlank()) remove(modelName(vendor)) else putString(modelName(vendor), model.trim()) }.apply()
    }

    /** "system" (follow the phone), "dark" or "light". */
    var themeMode: String
        get() = prefs.getString(KEY_THEME, "system")?.takeIf { it in THEMES } ?: "system"
        set(value) = prefs.edit().putString(KEY_THEME, value.takeIf { it in THEMES } ?: "system").apply()

    /**
     * The app's own language: "system" (follow the phone) or one of [AppLocale.SUPPORTED]. A value this version does
     * not know, from a newer version or a hand-edited file, opens as "system" rather than in a language we cannot show.
     */
    var appLanguage: String
        get() = AppLocale.normalize(prefs.getString(KEY_APP_LANGUAGE, null))
        set(value) = prefs.edit().putString(KEY_APP_LANGUAGE, AppLocale.normalize(value)).apply()

    /**
     * The colour theme, a key of [nl.tufein.openconnect.ui.Palette]. A fresh install starts on Olive; a key of a theme
     * that is no longer offered (arcade, gameboy, synthwave and the other older screens) opens as "olive", because the
     * user interface falls back to the calm default and never crashes on an old setting.
     */
    var palette: String
        get() = prefs.getString(KEY_PALETTE, null) ?: defaultPaletteKey()
        set(value) = prefs.edit().putString(KEY_PALETTE, value).apply()

    /** The letters, a key of [nl.tufein.openconnect.ui.Letters]: "pixel" (the Retro look) or "clear" (plain and easier to read, the default). */
    var letters: String
        get() = prefs.getString(KEY_LETTERS, "clear")?.takeIf { it == "pixel" || it == "clear" } ?: "clear"
        set(value) = prefs.edit().putString(KEY_LETTERS, if (value == "pixel") "pixel" else "clear").apply()

    /** The style of shapes and lines, a key of [nl.tufein.openconnect.ui.Style]: "editorial" (the default), "clean", "retro" or "classic". */
    var style: String
        get() = prefs.getString(KEY_STYLE, "editorial")?.takeIf { it == "editorial" || it == "clean" || it == "retro" || it == "classic" } ?: "editorial"
        set(value) = prefs.edit().putString(KEY_STYLE, if (value == "editorial" || value == "clean" || value == "retro" || value == "classic") value else "editorial").apply()

    /** Whether the signals keep the theme's soft colours ("soft", the default) or get one clear colour each ("clear"). */
    var signals: String
        get() = prefs.getString(KEY_SIGNALS, "soft")?.takeIf { it == "soft" || it == "clear" } ?: "soft"
        set(value) = prefs.edit().putString(KEY_SIGNALS, if (value == "clear") "clear" else "soft").apply()

    /** Scanlines over the Retro style, like an old CRT screen (v1.15.0); off by default. */
    var scanlines: Boolean
        get() = prefs.getBoolean(KEY_SCANLINES, false)
        set(value) = prefs.edit().putBoolean(KEY_SCANLINES, value).apply()

    /** A short 8-bit tune when a sync brings something new in, while the app is open (v1.15.0); off by default. */
    var retroSounds: Boolean
        get() = prefs.getBoolean(KEY_RETRO_SOUNDS, false)
        set(value) = prefs.edit().putBoolean(KEY_RETRO_SOUNDS, value).apply()

    /** A short message (and, with [retroSounds], a tune) when new data unlocks a trophy or a level (v1.16.0); off by default. */
    var levelUps: Boolean
        get() = prefs.getBoolean(KEY_LEVEL_UPS, false)
        set(value) = prefs.edit().putBoolean(KEY_LEVEL_UPS, value).apply()

    /** The thickness of the metric rings: "thin" (the default) or "bold". */
    var rings: String
        get() = prefs.getString(KEY_RINGS, "thin")?.takeIf { it == "thin" || it == "bold" } ?: "thin"
        set(value) = prefs.edit().putString(KEY_RINGS, if (value == "bold") "bold" else "thin").apply()

    /**
     * The tone of the photo header: "auto" (the default, which follows the hour), "dawn", "day", "dusk" or "night".
     * A fixed key lets the photo keep one light; auto gives it another as the day moves.
     */
    var hero: String
        get() = prefs.getString(KEY_HERO, "auto")?.takeIf { it in HERO_TONES } ?: "auto"
        set(value) = prefs.edit().putString(KEY_HERO, value.takeIf { it in HERO_TONES } ?: "auto").apply()

    /** The card under the battery on the front page, a [HOME_METRICS] key; calories keep the old page. */
    var homeMetric: String
        get() = prefs.getString(KEY_HOME_METRIC, "calories")?.takeIf { it in HOME_METRICS } ?: "calories"
        set(value) = prefs.edit().putString(KEY_HOME_METRIC, value.takeIf { it in HOME_METRICS } ?: "calories").apply()

    /** Whether the battery card is drawn on the front page. On by default. */
    var homeBattery: Boolean
        get() = prefs.getBoolean(KEY_HOME_BATTERY, true)
        set(value) = prefs.edit().putBoolean(KEY_HOME_BATTERY, value).apply()

    /** Whether the journal (the check-in card and the journal card) is drawn on the front page. On by default. */
    var homeJournal: Boolean
        get() = prefs.getBoolean(KEY_HOME_JOURNAL, true)
        set(value) = prefs.edit().putBoolean(KEY_HOME_JOURNAL, value).apply()

    /** Whether the "Last 7 days" section is drawn on the front page. On by default. */
    var homeLast7: Boolean
        get() = prefs.getBoolean(KEY_HOME_LAST7, true)
        set(value) = prefs.edit().putBoolean(KEY_HOME_LAST7, value).apply()

    /** Whether the "On this day" card (what you did on this date in earlier years) is drawn on the front page. On by default. */
    var homeOnThisDay: Boolean
        get() = prefs.getBoolean(KEY_HOME_ON_THIS_DAY, true)
        set(value) = prefs.edit().putBoolean(KEY_HOME_ON_THIS_DAY, value).apply()

    /** Whether the live heart-rate card is drawn on the front page. On by default for someone with a Garmin watch. */
    var homeLive: Boolean
        get() = prefs.getBoolean(KEY_HOME_LIVE, true)
        set(value) = prefs.edit().putBoolean(KEY_HOME_LIVE, value).apply()

    /** The record of the last syncs, as the text [nl.tufein.openconnect.core.SyncLog] writes. */
    var syncLogText: String
        get() = prefs.getString(KEY_SYNC_LOG, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SYNC_LOG, value).apply()

    /** The training plan the user chose, as [nl.tufein.openconnect.core.PlanConfig] writes it; empty for none. */
    var trainingPlan: String
        get() = prefs.getString(KEY_PLAN, "") ?: ""
        set(value) = prefs.edit().putString(KEY_PLAN, value).apply()

    /** The race the user is aiming at, as [nl.tufein.openconnect.core.RaceGoal] writes it; empty for none. */
    var raceGoal: String
        get() = prefs.getString(KEY_RACE, "") ?: ""
        set(value) = prefs.edit().putString(KEY_RACE, value).apply()

    /** The maximum heart rate the zones are worked out from; 0 means "use the highest measured". */
    var maxHr: Int
        get() = prefs.getInt(KEY_MAX_HR, 0)
        set(value) = prefs.edit().putInt(KEY_MAX_HR, value).apply()

    /**
     * v1.64.0 (B10): the heart-rate settings the watch wrote into the newest activity file a sync read (its maximum,
     * threshold and resting heart rate, how it works out its zones, when and which watch). Only shown and offered on the
     * Zones tab; [maxHr] changes only when the person takes it over.
     */
    val watchHeartProfile: nl.tufein.openconnect.core.watch.WatchHeartProfile?
        get() = nl.tufein.openconnect.core.watch.WatchHeartProfiles.decode(prefs.getString(KEY_WATCH_HEART, null))

    /** Keeps [profile] unless the one already kept came from a newer activity; true when it was kept. */
    fun keepWatchHeartProfile(profile: nl.tufein.openconnect.core.watch.WatchHeartProfile): Boolean {
        val newest = nl.tufein.openconnect.core.watch.WatchHeartProfiles.newer(watchHeartProfile, profile)
        if (newest != profile) return false
        prefs.edit().putString(KEY_WATCH_HEART, nl.tufein.openconnect.core.watch.WatchHeartProfiles.encode(profile)).apply()
        return true
    }

    /** The days marked in the journal, as [nl.tufein.openconnect.core.JournalBook] writes them. */
    var journal: String
        get() = prefs.getString(KEY_JOURNAL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_JOURNAL, value).apply()

    /** The shoes and the activities put on a pair by hand, as [nl.tufein.openconnect.core.GearBook] writes them. */
    var gear: String
        get() = prefs.getString(KEY_GEAR, "") ?: ""
        set(value) = prefs.edit().putString(KEY_GEAR, value).apply()

    /** v1.34.0 (E5): the notes written on activities, as [nl.tufein.openconnect.core.ActivityNotes] writes them. */
    var activityNotes: String
        get() = prefs.getString(KEY_ACTIVITY_NOTES, "") ?: ""
        set(value) = prefs.edit().putString(KEY_ACTIVITY_NOTES, value).apply()

    /** Work-outs made in the app, as [nl.tufein.openconnect.core.WorkoutBook] writes them. */
    var workouts: String
        get() = prefs.getString(KEY_WORKOUTS, "") ?: ""
        set(value) = prefs.edit().putString(KEY_WORKOUTS, value).apply()

    /** The three letters on the hi-score table (v1.17.0); empty until chosen, shown as AAA. In the backup. */
    var initials: String
        get() = prefs.getString(KEY_INITIALS, "") ?: ""
        set(value) = prefs.edit().putString(KEY_INITIALS, value).apply()

    /**
     * Groups of activities the person said are not the same training (v1.29.0), as
     * [nl.tufein.openconnect.core.Duplicates.encodeKept] writes them. Not in the backup: after a restore the report may
     * ask once more.
     */
    var keptDoubles: String
        get() = prefs.getString(KEY_KEPT_DOUBLES, "") ?: ""
        set(value) = prefs.edit().putString(KEY_KEPT_DOUBLES, value).apply()

    /**
     * Whether the summary for Tasker and Home Assistant is broadcast (v1.30.0). Off unless the person switches it on,
     * because any app on the phone that listens can read it. A preference, so *Delete all data* leaves it.
     */
    var shareWithAutomation: Boolean
        get() = prefs.getBoolean(KEY_AUTOMATION, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTOMATION, value).apply()

    /**
     * The person's own OpenConnect server (v1.31.0): the address and the switch are plain preferences, the phone token is
     * encrypted like the other keys and never written in plain text, and the ledger says what the server already has.
     * Preferences, so *Delete all data* leaves them; the card's *Forget server* clears them.
     */
    val homeServer: nl.tufein.openconnect.homeserver.HomeServerSettings = object : nl.tufein.openconnect.homeserver.HomeServerSettings {
        override val canStoreToken: Boolean get() = securePrefs != null

        override var address: String?
            get() = prefs.getString(KEY_HOME_SERVER_ADDRESS, null)?.takeIf { it.isNotBlank() }
            set(value) = prefs.edit().apply { if (value.isNullOrBlank()) remove(KEY_HOME_SERVER_ADDRESS) else putString(KEY_HOME_SERVER_ADDRESS, value.trim()) }.apply()

        override var token: String?
            get() = secret(KEY_HOME_SERVER_TOKEN)
            set(value) = putSecret(KEY_HOME_SERVER_TOKEN, value, trim = true)

        override var on: Boolean
            get() = prefs.getBoolean(KEY_HOME_SERVER_ON, false)
            set(value) = prefs.edit().putBoolean(KEY_HOME_SERVER_ON, value).apply()

        override var ledger: String?
            get() = prefs.getString(KEY_HOME_SERVER_LEDGER, null)
            set(value) = prefs.edit().apply { if (value == null) remove(KEY_HOME_SERVER_LEDGER) else putString(KEY_HOME_SERVER_LEDGER, value) }.apply()

        override var lastOkMs: Long
            get() = prefs.getLong(KEY_HOME_SERVER_LAST_OK, 0L)
            set(value) = prefs.edit().putLong(KEY_HOME_SERVER_LAST_OK, value).apply()
    }

    /**
     * M2 PR-C2: the encrypted device-to-device sync switch, shaped like [homeServer] above. The switch and the
     * workspace id are plain preferences (a preference, so *Delete all data* leaves them, like the home-server
     * ones); this device's Ed25519 seed, X25519 private key and the epoch-1 workspace key are Base64 strings in
     * the secret vault, like every other key, and never written in plain text. M2 PR-D1 adds later-epoch
     * workspace keys as their own vault entries (`device_sync_workspace_key_<epoch>`), epoch 1 keeping its
     * C2 entry, so a rotated key never overwrites the genesis one. The switch is **off by default**
     * and nothing here is shown in the UI yet (the switch text is D2's work); the controller reads and writes
     * these through [DeviceSyncSettings], so D2 only has to bind a switch to enable()/disable() there. The relay
     * address and phone token are the existing home-server ones ([homeServer]) — deliberately no new fields.
     */
    val sync: DeviceSyncSettings = object : DeviceSyncSettings {
        override val canStoreKeys: Boolean get() = securePrefs != null

        override var enabled: Boolean
            get() = prefs.getBoolean(KEY_SYNC_ON, false)
            set(value) = prefs.edit().putBoolean(KEY_SYNC_ON, value).apply()

        override var workspaceId: String?
            get() = prefs.getString(KEY_SYNC_WORKSPACE_ID, null)?.takeIf { it.isNotBlank() }
            set(value) = prefs.edit().apply { if (value.isNullOrBlank()) remove(KEY_SYNC_WORKSPACE_ID) else putString(KEY_SYNC_WORKSPACE_ID, value.trim()) }.apply()

        override var signerSeedB64: String?
            get() = secret(KEY_SYNC_SIGNER_SEED)
            set(value) = putSecret(KEY_SYNC_SIGNER_SEED, value, trim = true)

        override var x25519PrivateB64: String?
            get() = secret(KEY_SYNC_X25519_PRIVATE)
            set(value) = putSecret(KEY_SYNC_X25519_PRIVATE, value, trim = true)

        override var workspaceKeyEpoch1B64: String?
            get() = secret(KEY_SYNC_WORKSPACE_KEY_1)
            set(value) = putSecret(KEY_SYNC_WORKSPACE_KEY_1, value, trim = true)

        // M2 PR-D1: workspace keys per epoch, additively. Epoch 1 keeps its C2 vault key above (the
        // migration path: an existing epoch-1 key stays findable exactly where C2 put it); every later
        // epoch gets its own vault entry `device_sync_workspace_key_<epoch>`, never a shared slot.
        override fun workspaceKeyB64ForEpoch(epoch: UInt): String? =
            if (epoch == 1u) workspaceKeyEpoch1B64 else secret(syncWorkspaceKeyName(epoch))

        override fun putWorkspaceKeyB64(epoch: UInt, value: String?) {
            if (epoch == 1u) {
                workspaceKeyEpoch1B64 = value
            } else {
                putSecret(syncWorkspaceKeyName(epoch), value, trim = true)
            }
        }

        private fun syncWorkspaceKeyName(epoch: UInt): String {
            require(epoch in 2u..1_000_000u) { "A sync workspace-key epoch out of range." }
            return "device_sync_workspace_key_$epoch"
        }
    }

    /** The charge of the things this app talks to; -1 or 0 time means it was never reported. */
    var watchBattery: Int
        get() = prefs.getInt(KEY_WATCH_BATTERY, -1)
        set(value) = prefs.edit().putInt(KEY_WATCH_BATTERY, value).apply()

    var watchBatteryAt: Long
        get() = prefs.getLong(KEY_WATCH_BATTERY_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_WATCH_BATTERY_AT, value).apply()

    var ringBattery: Int
        get() = prefs.getInt(KEY_RING_BATTERY, -1)
        set(value) = prefs.edit().putInt(KEY_RING_BATTERY, value).apply()

    var ringBatteryAt: Long
        get() = prefs.getLong(KEY_RING_BATTERY_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_RING_BATTERY_AT, value).apply()

    /** Oura said no (403) when the ring's charge was asked for; a new login can allow it. */
    var ringBatteryRefused: Boolean
        get() = prefs.getBoolean(KEY_RING_BATTERY_REFUSED, false)
        set(value) = prefs.edit().putBoolean(KEY_RING_BATTERY_REFUSED, value).apply()

    /** What the person wrote or chose (journal, shoes, plan, race, max heart rate, goals) for the backup. No keys. */
    fun userData() = nl.tufein.openconnect.core.UserData(journal, gear, trainingPlan, raceGoal, maxHr, weeklyGoals, workouts, initials, activityNotes)

    /** Stores what a restore merged ([nl.tufein.openconnect.core.UserData.mergedWith]); each field only changes if it differs. */
    fun applyUserData(data: nl.tufein.openconnect.core.UserData) {
        if (data.journal != journal) journal = data.journal
        if (data.gear != gear) gear = data.gear
        if (data.trainingPlan != trainingPlan) trainingPlan = data.trainingPlan
        if (data.raceGoal != raceGoal) raceGoal = data.raceGoal
        if (data.maxHr != maxHr) maxHr = data.maxHr
        if (data.weeklyGoals != weeklyGoals) weeklyGoals = data.weeklyGoals
        if (data.workouts != workouts) workouts = data.workouts
        if (data.initials != initials) initials = data.initials
        if (data.activityNotes != activityNotes) activityNotes = data.activityNotes
    }

    /**
     * Removes everything the person wrote or chose, so that *Delete all data* is true for the settings side too:
     * the journal, shoes, activity notes, training plan, race, maximum heart rate (and the watch's, since v1.64.0), weekly goals, work-outs, hi-score initials, the duplicate groups kept apart, the sync log, the Health
     * Connect ledger and the record of nudges already sent.
     *
     * Keys, tokens, onboarding, theme, language, app lock and the device switches stay: the key vault is cleared by
     * its own flow, and the rest is a preference rather than data. [nl.tufein.openconnect.ui.AppViewModel.clearAll]
     * calls this together with the repository.
     */
    fun clearUserData() {
        prefs.edit()
            .remove(KEY_JOURNAL)
            .remove(KEY_GEAR)
            .remove(KEY_ACTIVITY_NOTES)
            .remove(KEY_PLAN)
            .remove(KEY_RACE)
            .remove(KEY_MAX_HR)
            .remove(KEY_WATCH_HEART)
            .remove(KEY_GOAL_INTENSITY)
            .remove(KEY_GOAL_DISTANCE)
            .remove(KEY_GOAL_ACTIVITIES)
            .remove(KEY_WORKOUTS)
            .remove(KEY_INITIALS)
            .remove(KEY_KEPT_DOUBLES)
            .remove(KEY_SYNC_LOG)
            .remove(KEY_HEALTH_LEDGER)
            .remove(KEY_NUDGES_SENT)
            .apply()
    }

    /** Whether the first-start questions (which devices do you use) were answered. */
    var onboarded: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDED, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDED, value).apply()

    /** Whether the Garmin parts (account, watch, sync status) are shown. On unless the person said no. */
    var useGarmin: Boolean
        get() = prefs.getBoolean(KEY_USE_GARMIN, true)
        set(value) = prefs.edit().putBoolean(KEY_USE_GARMIN, value).apply()

    /** Whether the Oura tab is shown and the ring is synced. Off unless the person chose it. */
    var useOura: Boolean
        get() = prefs.getBoolean(KEY_USE_OURA, false)
        set(value) = prefs.edit().putBoolean(KEY_USE_OURA, value).apply()

    /** Whether the app asks for the fingerprint, face or screen lock when it opens. */
    var appLock: Boolean
        get() = prefs.getBoolean(KEY_APP_LOCK, false)
        set(value) = prefs.edit().putBoolean(KEY_APP_LOCK, value).apply()

    /** The weekly goals shown on Home; a goal of 0 is switched off. */
    var weeklyGoals: WeeklyGoals
        get() = WeeklyGoals(
            intensityMinutes = prefs.getInt(KEY_GOAL_INTENSITY, WeeklyGoals().intensityMinutes),
            distanceKm = prefs.getInt(KEY_GOAL_DISTANCE, WeeklyGoals().distanceKm),
            activities = prefs.getInt(KEY_GOAL_ACTIVITIES, WeeklyGoals().activities),
        ).coerced()
        set(value) {
            val g = value.coerced()
            prefs.edit().putInt(KEY_GOAL_INTENSITY, g.intensityMinutes).putInt(KEY_GOAL_DISTANCE, g.distanceKm).putInt(KEY_GOAL_ACTIVITIES, g.activities).apply()
        }

    /**
     * The Garmin Personal API key (encrypted like the AI keys, and never written in plain text) and what the Garmin
     * screen remembers about syncing.
     */
    val garmin: GarminSettings = object : GarminSettings {
        override val canStoreKey: Boolean get() = securePrefs != null

        override var key: String?
            get() = secret(KEY_GARMIN)
            set(value) = putSecret(KEY_GARMIN, value, trim = true)

        override var days: Int
            get() = prefs.getInt(KEY_GARMIN_DAYS, 30)
            set(value) = prefs.edit().putInt(KEY_GARMIN_DAYS, value).apply()

        /** On unless the person turned it off: Garmin Connect syncs by itself too, and nothing happens without a key. */
        override var autoSync: Boolean
            get() = prefs.getBoolean(KEY_GARMIN_AUTO, true)
            set(value) = prefs.edit().putBoolean(KEY_GARMIN_AUTO, value).apply()

        override var lastSyncMs: Long
            get() = prefs.getLong(KEY_GARMIN_LAST, 0L)
            set(value) = prefs.edit().putLong(KEY_GARMIN_LAST, value).apply()
    }

    /**
     * The Oura link: the owner's own Oura application and the login. The secret and the tokens are encrypted like the
     * other keys and never written in plain text; the client id and the redirect address are not secret.
     */
    val oura: nl.tufein.openconnect.oura.OuraSettings = object : nl.tufein.openconnect.oura.OuraSettings {
        override val canStoreSecrets: Boolean get() = securePrefs != null

        override var clientId: String?
            get() = prefs.getString(KEY_OURA_CLIENT, null)
            set(value) = prefs.edit().apply { if (value.isNullOrBlank()) remove(KEY_OURA_CLIENT) else putString(KEY_OURA_CLIENT, value) }.apply()

        override var clientSecret: String?
            get() = secret(KEY_OURA_SECRET)
            set(value) = putSecret(KEY_OURA_SECRET, value)

        override var redirectUri: String
            get() = prefs.getString(KEY_OURA_REDIRECT, null)?.takeIf { it.isNotBlank() } ?: nl.tufein.openconnect.core.oura.OuraAuth.DEFAULT_REDIRECT
            set(value) = prefs.edit().putString(KEY_OURA_REDIRECT, value).apply()

        override var tokens: nl.tufein.openconnect.core.oura.OuraTokens?
            get() {
                val access = secret(KEY_OURA_ACCESS) ?: return null
                return nl.tufein.openconnect.core.oura.OuraTokens(access, secret(KEY_OURA_REFRESH), java.time.Instant.ofEpochMilli(prefs.getLong(KEY_OURA_EXPIRES, 0L)))
            }
            set(value) {
                putSecret(KEY_OURA_ACCESS, value?.access)
                putSecret(KEY_OURA_REFRESH, value?.refresh)
                prefs.edit().putLong(KEY_OURA_EXPIRES, value?.expiresAt?.toEpochMilli() ?: 0L).apply()
            }

        override var pendingLogin: String?
            get() = secret(KEY_OURA_PENDING)
            set(value) = putSecret(KEY_OURA_PENDING, value)

        override var lastSyncMs: Long
            get() = prefs.getLong(KEY_OURA_LAST, 0L)
            set(value) = prefs.edit().putLong(KEY_OURA_LAST, value).apply()

        override var ringBattery: Int
            get() = this@SettingsStore.ringBattery
            set(value) {
                this@SettingsStore.ringBattery = value
            }

        override var ringBatteryAt: Long
            get() = this@SettingsStore.ringBatteryAt
            set(value) {
                this@SettingsStore.ringBatteryAt = value
            }

        override var ringBatteryRefused: Boolean
            get() = this@SettingsStore.ringBatteryRefused
            set(value) {
                this@SettingsStore.ringBatteryRefused = value
            }
    }


    /** The watch that last synced over Bluetooth: its address and name, nothing secret. */
    val garminWatch: GarminWatchMemory = object : GarminWatchMemory {
        override fun load(): GarminBleWatch? {
            val address = prefs.getString(KEY_BLE_ADDRESS, null) ?: return null
            return GarminBleWatch(address, prefs.getString(KEY_BLE_NAME, null) ?: address, paired = true)
        }

        override fun save(watch: GarminBleWatch?) {
            prefs.edit().apply {
                if (watch == null) {
                    remove(KEY_BLE_ADDRESS)
                    remove(KEY_BLE_NAME)
                } else {
                    putString(KEY_BLE_ADDRESS, watch.address)
                    putString(KEY_BLE_NAME, watch.name)
                }
            }.apply()
        }

        override fun others(): List<GarminBleWatch> {
            val text = prefs.getString(KEY_BLE_OTHERS, null) ?: return emptyList()
            // a damaged list is no list: the current watch still works, and the next sync writes a good one
            return runCatching {
                val array = org.json.JSONArray(text)
                (0 until array.length()).mapNotNull { i ->
                    val o = array.optJSONObject(i) ?: return@mapNotNull null
                    val address = o.optString("address").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    GarminBleWatch(address, o.optString("name").takeIf { it.isNotBlank() } ?: address, paired = true)
                }
            }.getOrDefault(emptyList())
        }

        override fun saveOthers(watches: List<GarminBleWatch>) {
            if (watches.isEmpty()) {
                prefs.edit().remove(KEY_BLE_OTHERS).apply()
                return
            }
            val array = org.json.JSONArray()
            for (w in watches) array.put(org.json.JSONObject().put("address", w.address).put("name", w.name))
            prefs.edit().putString(KEY_BLE_OTHERS, array.toString()).apply()
        }
    }

    /**
     * v1.47.0 (B11): the battery card shows the current watch. When another watch becomes the current one, the reading of
     * the one before is kept under its address and the new one's last reading (or none) comes back.
     */
    fun switchWatchBattery(from: String?, to: String?) {
        if (from == to) return
        val edit = prefs.edit()
        if (from != null) {
            edit.putInt(KEY_WATCH_BATTERY + "_" + from, watchBattery).putLong(KEY_WATCH_BATTERY_AT + "_" + from, watchBatteryAt)
        }
        val level = if (to == null) -1 else prefs.getInt(KEY_WATCH_BATTERY + "_" + to, -1)
        val at = if (to == null) 0L else prefs.getLong(KEY_WATCH_BATTERY_AT + "_" + to, 0L)
        edit.putInt(KEY_WATCH_BATTERY, level).putLong(KEY_WATCH_BATTERY_AT, at).apply()
    }

    /** The Bluetooth switches: archive on the watch and background sync (off by default), find my phone (on). */
    val garminBle: GarminBleOptions = object : GarminBleOptions {
        override var archiveAfterRead: Boolean
            get() = prefs.getBoolean(KEY_BLE_ARCHIVE, false)
            set(value) = prefs.edit().putBoolean(KEY_BLE_ARCHIVE, value).apply()
        override var background: Boolean
            get() = prefs.getBoolean(KEY_BLE_BACKGROUND, false)
            set(value) = prefs.edit().putBoolean(KEY_BLE_BACKGROUND, value).apply()
        override var findPhone: Boolean
            get() = prefs.getBoolean(KEY_BLE_FIND_PHONE, true)
            set(value) = prefs.edit().putBoolean(KEY_BLE_FIND_PHONE, value).apply()
        override var calendar: Boolean
            get() = prefs.getBoolean(KEY_BLE_CALENDAR, false)
            set(value) = prefs.edit().putBoolean(KEY_BLE_CALENDAR, value).apply()
        override var music: Boolean
            get() = prefs.getBoolean(KEY_BLE_MUSIC, false)
            set(value) = prefs.edit().putBoolean(KEY_BLE_MUSIC, value).apply()
        override var weather: Boolean
            get() = prefs.getBoolean(KEY_BLE_WEATHER, false)
            set(value) = prefs.edit().putBoolean(KEY_BLE_WEATHER, value).apply()
        override var lastWeather: nl.tufein.openconnect.watch.LastWeather?
            get() {
                val at = prefs.getLong(KEY_BLE_WEATHER_AT, 0L)
                if (at <= 0L) return null
                return nl.tufein.openconnect.watch.LastWeather(
                    prefs.getInt(KEY_BLE_WEATHER_TEMP, 0),
                    prefs.getString(KEY_BLE_WEATHER_SKY, null)?.takeIf { it.isNotEmpty() },
                    at,
                )
            }
            set(value) {
                val edit = prefs.edit()
                if (value == null) {
                    edit.remove(KEY_BLE_WEATHER_AT).remove(KEY_BLE_WEATHER_TEMP).remove(KEY_BLE_WEATHER_SKY)
                } else {
                    edit.putLong(KEY_BLE_WEATHER_AT, value.atMillis).putInt(KEY_BLE_WEATHER_TEMP, value.tempC).putString(KEY_BLE_WEATHER_SKY, value.skyKey ?: "")
                }
                edit.apply()
            }
        override var liveSteps: Boolean
            get() = prefs.getBoolean(KEY_BLE_LIVE_STEPS, false)
            set(value) = prefs.edit().putBoolean(KEY_BLE_LIVE_STEPS, value).apply()

        // health data: a field of this object, so it lives in memory only and never reaches the settings file
        @Volatile
        override var lastSteps: nl.tufein.openconnect.watch.LiveSteps? = null
        override var liveStats: Boolean
            get() = prefs.getBoolean(KEY_BLE_LIVE_STATS, false)
            set(value) = prefs.edit().putBoolean(KEY_BLE_LIVE_STATS, value).apply()
        override var autoSync: Boolean
            get() = prefs.getBoolean(KEY_BLE_AUTO_SYNC, true)
            set(value) = prefs.edit().putBoolean(KEY_BLE_AUTO_SYNC, value).apply()

        // health data again: memory only
        @Volatile
        override var lastStats: nl.tufein.openconnect.core.watch.ble.LiveStats = nl.tufein.openconnect.core.watch.ble.LiveStats()

        override var weatherPlace: nl.tufein.openconnect.core.weather.WeatherPlace?
            get() {
                // the place is kept as whole hundredths of a degree, which is exactly the rounding to about a kilometre
                if (!prefs.contains(KEY_WEATHER_PLACE_LAT) || !prefs.contains(KEY_WEATHER_PLACE_LON)) return null
                val name = prefs.getString(KEY_WEATHER_PLACE_NAME, null)?.takeIf { it.isNotBlank() } ?: return null
                val place = nl.tufein.openconnect.core.weather.WeatherPlace(
                    name,
                    prefs.getString(KEY_WEATHER_PLACE_DETAIL, null).orEmpty(),
                    prefs.getInt(KEY_WEATHER_PLACE_LAT, 0) / 100.0,
                    prefs.getInt(KEY_WEATHER_PLACE_LON, 0) / 100.0,
                )
                return place.takeIf { nl.tufein.openconnect.core.weather.WeatherService.valid(it.latitude, it.longitude) }
            }
            set(value) {
                val edit = prefs.edit()
                if (value == null || !nl.tufein.openconnect.core.weather.WeatherService.valid(value.latitude, value.longitude)) {
                    edit.remove(KEY_WEATHER_PLACE_NAME).remove(KEY_WEATHER_PLACE_DETAIL)
                        .remove(KEY_WEATHER_PLACE_LAT).remove(KEY_WEATHER_PLACE_LON)
                } else {
                    edit.putString(KEY_WEATHER_PLACE_NAME, value.name).putString(KEY_WEATHER_PLACE_DETAIL, value.detail)
                        .putInt(KEY_WEATHER_PLACE_LAT, Math.round(value.latitude * 100.0).toInt())
                        .putInt(KEY_WEATHER_PLACE_LON, Math.round(value.longitude * 100.0).toInt())
                }
                edit.apply()
            }
    }

    /** The sensor that last streamed a live heart rate, and whether the app starts it by itself. */
    val liveSensor: LiveSensorMemory = object : LiveSensorMemory {
        override fun load(): BleSensor? {
            val address = prefs.getString(KEY_LIVE_ADDRESS, null) ?: return null
            return BleSensor(
                address,
                prefs.getString(KEY_LIVE_NAME, null) ?: address,
                garmin = prefs.getBoolean(KEY_LIVE_GARMIN, false),
            )
        }

        override fun save(sensor: BleSensor?) {
            prefs.edit().apply {
                if (sensor == null) {
                    remove(KEY_LIVE_ADDRESS)
                    remove(KEY_LIVE_NAME)
                } else {
                    putString(KEY_LIVE_ADDRESS, sensor.address)
                    putString(KEY_LIVE_NAME, sensor.name)
                    putBoolean(KEY_LIVE_GARMIN, sensor.garmin)
                }
            }.apply()
        }
    }

    val liveOptions: LiveOptions = object : LiveOptions {
        override var autoStart: Boolean
            get() = prefs.getBoolean(KEY_LIVE_AUTO, true)
            set(value) = prefs.edit().putBoolean(KEY_LIVE_AUTO, value).apply()
    }

    /** The notification switch (off by default) and the record of nudges already sent. */
    val nudges: NudgeSettings = object : NudgeSettings {
        override var enabled: Boolean
            get() = prefs.getBoolean(KEY_NUDGES, false)
            set(value) = prefs.edit().putBoolean(KEY_NUDGES, value).apply()
        override var sent: List<String>
            get() = (prefs.getString(KEY_NUDGES_SENT, "") ?: "").lines().filter { it.isNotBlank() }
            set(value) = prefs.edit().putString(KEY_NUDGES_SENT, value.joinToString("\n")).apply()
        override val goals: WeeklyGoals get() = weeklyGoals
        override val gear: String get() = this@SettingsStore.gear
    }

    /** What the person chose for sending phone notifications to the watch. Everything is off or empty until they choose. */
    val forwarding: nl.tufein.openconnect.notify.ForwardStore = object : nl.tufein.openconnect.notify.ForwardStore {
        override var enabled: Boolean
            get() = prefs.getBoolean(KEY_FORWARD, false)
            set(value) = prefs.edit().putBoolean(KEY_FORWARD, value).apply()
        override var apps: Set<String>
            get() = (prefs.getString(KEY_FORWARD_APPS, "") ?: "").lines().filter { it.isNotBlank() }.toSet()
            set(value) = prefs.edit().putString(KEY_FORWARD_APPS, value.sorted().joinToString("\n")).apply()
        override var hideContent: Boolean
            get() = prefs.getBoolean(KEY_FORWARD_HIDE, false)
            set(value) = prefs.edit().putBoolean(KEY_FORWARD_HIDE, value).apply()
        override var onlyWhenScreenOff: Boolean
            get() = prefs.getBoolean(KEY_FORWARD_SCREEN_OFF, false)
            set(value) = prefs.edit().putBoolean(KEY_FORWARD_SCREEN_OFF, value).apply()
    }

    /** The Health Connect switches: send activities after every sync, and fill missing days from the phone. Both off by default. */
    val health: HealthSettings = object : HealthSettings {
        override var auto: Boolean
            get() = prefs.getBoolean(KEY_HEALTH_AUTO, false)
            set(value) = prefs.edit().putBoolean(KEY_HEALTH_AUTO, value).apply()

        override var autoImport: Boolean
            get() = prefs.getBoolean(KEY_HEALTH_AUTO_IMPORT, false)
            set(value) = prefs.edit().putBoolean(KEY_HEALTH_AUTO_IMPORT, value).apply()
    }

    /** What was already sent to Health Connect (client id and a fingerprint per activity), so the automatic export sends only what is new. */
    val healthLedger: nl.tufein.openconnect.core.health.ExportLedger = object : nl.tufein.openconnect.core.health.ExportLedger {
        override fun fingerprints(): Map<String, String> =
            nl.tufein.openconnect.core.health.ExportLedger.decode(prefs.getString(KEY_HEALTH_LEDGER, null))

        override fun remember(sent: Map<String, String>) {
            val all = fingerprints() + sent
            prefs.edit().putString(KEY_HEALTH_LEDGER, nl.tufein.openconnect.core.health.ExportLedger.encode(all)).apply()
        }
    }

    private fun keyName(vendor: AiVendor) = when (vendor) {
        AiVendor.CLAUDE -> KEY_CLAUDE // the name v0.1 to v0.4 used, so an earlier key is still found
        AiVendor.GEMINI -> KEY_GEMINI
    }

    private fun modelName(vendor: AiVendor) = when (vendor) {
        AiVendor.CLAUDE -> KEY_CLAUDE_MODEL
        AiVendor.GEMINI -> KEY_GEMINI_MODEL
    }

    companion object {
        val THEMES = listOf("system", "dark", "light")

        /** The tones the photo header can take; "auto" picks one from the hour. */
        val HERO_TONES = listOf("auto", "dawn", "day", "dusk", "night")

        /** The cards the front page can show under the battery; "calories" is the default and the old page. */
        val HOME_METRICS = listOf("calories", "steps", "resting_hr", "stress", "sleep", "readiness", "activity")

        private const val KEY_LANGUAGE = "report_language"
        private const val KEY_PROVIDER = "provider"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_APP_LANGUAGE = "app_language"
        private const val KEY_PALETTE = "theme_palette"
        private const val KEY_LETTERS = "theme_letters"
        private const val KEY_SCANLINES = "retro_scanlines"
        private const val KEY_RETRO_SOUNDS = "retro_sounds"
        private const val KEY_LEVEL_UPS = "retro_level_ups"
        private const val KEY_INITIALS = "retro_initials"
        private const val KEY_KEPT_DOUBLES = "kept_doubles"
        private const val KEY_AUTOMATION = "share_with_automation"
        private const val KEY_HOME_SERVER_ADDRESS = "home_server_address"
        private const val KEY_HOME_SERVER_TOKEN = "home_server_token"
        private const val KEY_HOME_SERVER_ON = "home_server_on"
        private const val KEY_HOME_SERVER_LEDGER = "home_server_ledger"
        private const val KEY_HOME_SERVER_LAST_OK = "home_server_last_ok"
        private const val KEY_SYNC_ON = "device_sync_on"
        private const val KEY_SYNC_WORKSPACE_ID = "device_sync_workspace_id"
        private const val KEY_SYNC_SIGNER_SEED = "device_sync_signer_seed"
        private const val KEY_SYNC_X25519_PRIVATE = "device_sync_x25519_private"
        private const val KEY_SYNC_WORKSPACE_KEY_1 = "device_sync_workspace_key_1"
        private const val KEY_STYLE = "theme_style"
        private const val KEY_SIGNALS = "theme_signals"
        private const val KEY_RINGS = "theme_rings"
        private const val KEY_HERO = "theme_hero"
        private const val KEY_HOME_METRIC = "home_metric"
        private const val KEY_HOME_BATTERY = "home_battery"
        private const val KEY_HOME_JOURNAL = "home_journal"
        private const val KEY_HOME_LAST7 = "home_last7"
        private const val KEY_HOME_LIVE = "home_live"
        private const val KEY_HOME_ON_THIS_DAY = "home_on_this_day"
        private const val KEY_OURA_CLIENT = "oura_client_id"
        private const val KEY_OURA_SECRET = "oura_client_secret"
        private const val KEY_OURA_REDIRECT = "oura_redirect"
        private const val KEY_OURA_ACCESS = "oura_access"
        private const val KEY_OURA_REFRESH = "oura_refresh"
        private const val KEY_OURA_EXPIRES = "oura_expires"
        private const val KEY_OURA_PENDING = "oura_pending"
        private const val KEY_OURA_LAST = "oura_last_sync"
        private const val KEY_ONBOARDED = "onboarded"
        private const val KEY_USE_GARMIN = "use_garmin"
        private const val KEY_USE_OURA = "use_oura"
        private const val KEY_PLAN = "training_plan"
        private const val KEY_RACE = "race_goal"
        private const val KEY_MAX_HR = "max_hr"
        private const val KEY_WATCH_HEART = "watch_heart_profile"
        private const val KEY_GEAR = "gear"
        private const val KEY_ACTIVITY_NOTES = "activity_notes"
        private const val KEY_WORKOUTS = "workouts"
        private const val KEY_WATCH_BATTERY = "watch_battery"
        private const val KEY_WATCH_BATTERY_AT = "watch_battery_at"
        private const val KEY_RING_BATTERY = "ring_battery"
        private const val KEY_RING_BATTERY_AT = "ring_battery_at"
        private const val KEY_RING_BATTERY_REFUSED = "ring_battery_refused"
        private const val KEY_JOURNAL = "journal"
        private const val KEY_APP_LOCK = "app_lock"
        private const val KEY_SYNC_LOG = "sync_log"
        private const val KEY_HEALTH_AUTO = "health_connect_auto"
        private const val KEY_HEALTH_AUTO_IMPORT = "health_connect_auto_import"
        private const val KEY_HEALTH_LEDGER = "health_connect_ledger"
        private const val KEY_FORWARD = "forward_enabled"
        private const val KEY_FORWARD_APPS = "forward_apps"
        private const val KEY_FORWARD_HIDE = "forward_hide_content"
        private const val KEY_FORWARD_SCREEN_OFF = "forward_only_screen_off"
        private const val KEY_NUDGES = "nudges_enabled"
        private const val KEY_NUDGES_SENT = "nudges_sent"
        private const val KEY_BLE_ARCHIVE = "ble_archive_after_read"
        private const val KEY_BLE_FIND_PHONE = "ble_find_phone"
        private const val KEY_BLE_CALENDAR = "ble_calendar"
        private const val KEY_BLE_MUSIC = "ble_music"
        private const val KEY_BLE_WEATHER = "ble_weather"
        private const val KEY_BLE_LIVE_STEPS = "ble_live_steps"
        private const val KEY_BLE_LIVE_STATS = "ble_live_stats"
        private const val KEY_BLE_AUTO_SYNC = "ble_auto_sync"
        private const val KEY_BLE_WEATHER_AT = "ble_weather_at"
        private const val KEY_BLE_WEATHER_TEMP = "ble_weather_temp"
        private const val KEY_BLE_WEATHER_SKY = "ble_weather_sky"
        private const val KEY_WEATHER_PLACE_NAME = "weather_place_name"
        private const val KEY_WEATHER_PLACE_DETAIL = "weather_place_detail"
        private const val KEY_WEATHER_PLACE_LAT = "weather_place_lat100"
        private const val KEY_WEATHER_PLACE_LON = "weather_place_lon100"
        private const val KEY_BLE_BACKGROUND = "ble_background"
        private const val KEY_LIVE_ADDRESS = "live_sensor_address"
        private const val KEY_LIVE_NAME = "live_sensor_name"
        private const val KEY_LIVE_GARMIN = "live_sensor_garmin"
        private const val KEY_LIVE_AUTO = "live_auto_start"
        private const val KEY_GOAL_INTENSITY = "goal_intensity_minutes"
        private const val KEY_GOAL_DISTANCE = "goal_distance_km"
        private const val KEY_GOAL_ACTIVITIES = "goal_activities"
        private const val KEY_CLAUDE = "anthropic_api_key"
        private const val KEY_CLAUDE_MODEL = "model"
        private const val KEY_GEMINI = "gemini_api_key"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_GARMIN = "garmin_personal_api_key"
        private const val KEY_GARMIN_DAYS = "garmin_days"
        private const val KEY_GARMIN_AUTO = "garmin_auto_sync"
        private const val KEY_GARMIN_LAST = "garmin_last_sync"
        private const val KEY_BLE_ADDRESS = "garmin_ble_address"
        private const val KEY_BLE_NAME = "garmin_ble_name"
        private const val KEY_BLE_OTHERS = "garmin_ble_others"

        private fun secretPreferences(context: Context): SharedPreferences? {
            val legacy = LegacySecretVault.open(context)
            val vault = try {
                SecretVault.open(context, KeystoreSecretCipher()).also { it.migrateFrom(legacy) }
            } catch (_: Exception) {
                null
            }
            return vault ?: legacy
        }
    }
}
