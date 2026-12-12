package nl.tufein.openconnect.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.SyncLogEntry
import nl.tufein.openconnect.core.WeeklyGoals
import nl.tufein.openconnect.core.formats.FormatError
import nl.tufein.openconnect.core.reports.ReportError
import nl.tufein.openconnect.i18n.AppLocale
import java.io.IOException
import java.time.LocalDate

/**
 * The Settings screen's own view model (A5 step 2a): the preference state and actions that used to live in
 * [AppViewModel], moved one-to-one. It reads and writes the same [AppContainer.settings] through the same container
 * [AppViewModel] uses, and holds no init block of its own: its flows are read from the stored settings when it is
 * constructed, before any action can run.
 *
 * Three things stay with [AppViewModel] because other screens need them, and arrive here as hooks wired by
 * [AppViewModel] when it creates this view model: [onGoalsChanged] reworks the home screen after the goals change,
 * [onSourcesChanged] restarts the live heart rate and reloads the days after the device choice changes, and [onTell]
 * shows a message in the same snackbar the rest of the app uses. The hooks are only called from actions, never while
 * this view model is being built, so [AppViewModel]'s init order (its locks above its init block) is untouched.
 */
class SettingsViewModel(
    application: Application,
    private val onGoalsChanged: () -> Unit = {},
    private val onSourcesChanged: (oura: Boolean) -> Unit = {},
    private val onTell: (String) -> Unit = {},
) : AndroidViewModel(application) {
    internal val container = (application as OpenConnectApp).container

    private val _goals = MutableStateFlow(container.settings.weeklyGoals)

    /** The weekly goals, as set in Settings. */
    val goals: StateFlow<WeeklyGoals> = _goals.asStateFlow()

    /** Re-reads the goals after *Delete all data* or a restored backup replaced the stored settings. */
    internal fun refreshGoals() {
        _goals.value = container.settings.weeklyGoals
    }

    fun setGoals(goals: WeeklyGoals) {
        container.settings.weeklyGoals = goals
        _goals.value = container.settings.weeklyGoals
        onGoalsChanged()
    }

    private val _theme = MutableStateFlow(container.settings.themeMode)

    /** "system", "dark" or "light". */
    val theme: StateFlow<String> = _theme.asStateFlow()

    fun setTheme(mode: String) {
        container.settings.themeMode = mode
        _theme.value = container.settings.themeMode
        redrawWidget()
    }

    private val _appLanguage = MutableStateFlow(container.settings.appLanguage)

    /** The language of the app's own texts: "system" (follow the phone) or "en", "nl", "de" or "fr". */
    val appLanguage: StateFlow<String> = _appLanguage.asStateFlow()

    /**
     * Switches the app's own language. AppCompat hands it to Android's per-app locale (and reproduces the Activity on
     * older versions), the choice is stored for the next start, and the widget is repainted now so the home screen
     * does not keep the old language until the next sync.
     */
    fun setAppLanguage(choice: String) {
        container.settings.appLanguage = choice
        _appLanguage.value = container.settings.appLanguage
        AppLocale.apply(_appLanguage.value)
        redrawWidget()
    }

    private val _sources = MutableStateFlow(sourcesNow())

    /** Which devices the person uses, as chosen at the first start or later in Settings. */
    val sources: StateFlow<SourcesUi> = _sources.asStateFlow()

    private fun sourcesNow() = container.settings.let { SourcesUi(it.onboarded, it.useGarmin, it.useOura) }

    /** Saves the choice of devices (from the first start or Settings); the first-start questions are then done. */
    fun setSources(garmin: Boolean, oura: Boolean) {
        val settings = container.settings
        settings.useGarmin = garmin
        settings.useOura = oura
        settings.onboarded = true
        _sources.value = sourcesNow()
        container.applySources()
        onSourcesChanged(oura)
    }

    private fun lookNow() = Look(
        Palette.of(container.settings.palette).key,
        Letters.of(container.settings.letters).key,
        Style.of(container.settings.style).key,
        container.settings.signals,
        RingWeight.of(container.settings.rings).key,
        container.settings.hero,
        container.settings.scanlines,
        container.settings.retroSounds,
        container.settings.levelUps,
    )

    private val _look = MutableStateFlow(lookNow())

    /** The colour theme. */
    val look: StateFlow<Look> = _look.asStateFlow()

    private fun homePrefsNow() = HomePrefs(
        HomeMetric.of(container.settings.homeMetric).key,
        container.settings.homeBattery,
        container.settings.homeJournal,
        container.settings.homeLast7,
        container.settings.homeLive,
        container.settings.homeOnThisDay,
    )

    private val _homePrefs = MutableStateFlow(homePrefsNow())

    /** The card under the battery and the optional cards on the front page. */
    val homePrefs: StateFlow<HomePrefs> = _homePrefs.asStateFlow()

    /** The card under the battery: any [HomeMetric] key; an unknown key falls back to calories. */
    fun setHomeMetric(metric: String) {
        container.settings.homeMetric = HomeMetric.of(metric).key
        _homePrefs.value = homePrefsNow()
    }

    fun setHomeBattery(show: Boolean) {
        container.settings.homeBattery = show
        _homePrefs.value = homePrefsNow()
    }

    fun setHomeOnThisDay(show: Boolean) {
        container.settings.homeOnThisDay = show
        _homePrefs.value = homePrefsNow()
    }

    fun setHomeJournal(show: Boolean) {
        container.settings.homeJournal = show
        _homePrefs.value = homePrefsNow()
    }

    fun setHomeLast7(show: Boolean) {
        container.settings.homeLast7 = show
        _homePrefs.value = homePrefsNow()
    }

    fun setHomeLive(show: Boolean) {
        container.settings.homeLive = show
        _homePrefs.value = homePrefsNow()
    }

    fun setLook(palette: String) {
        container.settings.palette = Palette.of(palette).key
        _look.value = lookNow()
        redrawWidget()
    }

    fun setLetters(letters: String) {
        container.settings.letters = Letters.of(letters).key
        _look.value = lookNow()
        redrawWidget()
    }

    fun setStyle(style: String) {
        container.settings.style = Style.of(style).key
        _look.value = lookNow()
        redrawWidget()
    }

    /** "soft" keeps the signals in the theme's family, "clear" gives each its own strong colour. */
    fun setSignals(signals: String) {
        container.settings.signals = if (signals == "clear") "clear" else "soft"
        _look.value = lookNow()
    }

    /** "thin" (the default) or "bold"; the orbs on the front page and the ring tab follow it. */
    fun setRings(rings: String) {
        container.settings.rings = RingWeight.of(rings).key
        _look.value = lookNow()
    }

    /** Scanlines over the Retro style, on or off. */
    fun setScanlines(on: Boolean) {
        container.settings.scanlines = on
        _look.value = lookNow()
    }

    /** 8-bit tunes after a sync that brought something new, on or off. */
    fun setRetroSounds(on: Boolean) {
        container.settings.retroSounds = on
        _look.value = lookNow()
    }

    /** Level-up messages (and their tunes, with the sounds on) after new data, on or off. */
    fun setLevelUps(on: Boolean) {
        container.settings.levelUps = on
        _look.value = lookNow()
    }

    /** Plays the sync tune once, so the switch can be heard before it is trusted. */
    fun playTune() = container.chiptune.play(nl.tufein.openconnect.core.retro.Chiptune.SYNC)

    /** "auto" follows the hour; "dawn", "day", "dusk" and "night" hold one light. */
    fun setHero(hero: String) {
        container.settings.hero = hero
        _look.value = lookNow()
    }

    /** The widget has no Compose theme; repaint it with the new palette, style or letters as soon as one is picked. */
    private fun redrawWidget() {
        nl.tufein.openconnect.widget.HomeWidget.refresh(getApplication()) { container.widgetSummary(LocalDate.now()) }
    }

    private val _appIcon = MutableStateFlow(AppIcons.current(application))

    /** The icon on the launcher, one of [AppIcon]. */
    val appIcon: StateFlow<AppIcon> = _appIcon.asStateFlow()

    fun setAppIcon(icon: AppIcon) {
        AppIcons.select(getApplication(), icon)
        _appIcon.value = AppIcons.current(getApplication())
    }

    private val _automation = MutableStateFlow(container.settings.shareWithAutomation)

    /** Whether the summary for Tasker and Home Assistant is broadcast (v1.30.0). */
    val automation: StateFlow<Boolean> = _automation.asStateFlow()

    fun setShareWithAutomation(on: Boolean) = io {
        container.settings.shareWithAutomation = on
        _automation.value = on
        container.automation.reset()
        if (on) container.publishAutomation()
    }

    private val _nudges = MutableStateFlow(container.settings.nudges.enabled)
    val nudges: StateFlow<Boolean> = _nudges.asStateFlow()

    fun setNudges(on: Boolean) {
        container.setNudges(on)
        _nudges.value = on
    }

    private val _lock = MutableStateFlow(LockUi(container.lockGate.enabled, container.lockGate.locked))

    /** Whether the app is locked; the activity shows the lock screen while [LockUi.locked]. */
    val lock: StateFlow<LockUi> = _lock.asStateFlow()

    private fun publishLock() {
        _lock.value = LockUi(container.lockGate.enabled, container.lockGate.locked)
    }

    fun lockLeft() = container.lockGate.left()

    fun lockReturned() {
        container.lockGate.returned()
        publishLock()
    }

    fun unlocked() {
        container.lockGate.markUnlocked()
        publishLock()
    }

    fun setAppLock(on: Boolean) {
        container.setAppLock(on)
        publishLock()
    }

    /** What the last syncs did, newest first. */
    val syncLog: StateFlow<List<SyncLogEntry>> get() = container.syncLog.entries

    fun clearSyncLog() = container.syncLog.clear()

    // ------------------------------------------------------------------ device sync (M2 PR-D2)

    /** The card *Sync between apparaten*: the switch, the status line, the pairing and recovery state. */
    val deviceSync: StateFlow<DeviceSyncUi> = container.deviceSyncCard.state

    /** Re-reads the switch and the paired devices, so the card shows what is true now. */
    fun refreshDeviceSync() = container.deviceSyncCard.refresh()

    /** The device-sync switch: on plans the periodic job, off cancels it. */
    fun setDeviceSync(on: Boolean) = container.deviceSyncCard.switch(on)

    /** Makes a pairing code for a new device, from the request that device pasted in. */
    fun makePairing(request: String) = container.deviceSyncCard.makePairing(request)

    /** Finishes a pairing on the new device: the pairing code and the workspace id. */
    fun acceptPairing(code: String, workspaceId: String) = container.deviceSyncCard.acceptPairing(code, workspaceId)

    /** Revokes a paired device by its short id: the epoch is rotated forward-only. */
    fun revokeDevice(shortId: String) = container.deviceSyncCard.revoke(shortId)

    /** Makes the recovery material: a fresh recovery code and the slot bytes, shown once. */
    fun makeRecovery() = container.deviceSyncCard.makeRecovery()

    /** Forgets the recovery material after the owner closed the dialog: there is no second copy. */
    fun dismissRecovery() = container.deviceSyncCard.dismissRecovery()

    /** Recovers on a fresh install: the recovery code, the slot bytes and the signer's public key. */
    fun recoverWorkspace(code: String, slot: String, signer: String) = container.deviceSyncCard.recover(code, slot, signer)

    internal fun text(id: Int, vararg args: Any) =
        AppLocale.wrap(getApplication(), container.settings.appLanguage).getString(id, *args)

    private fun tell(message: String) = onTell(message)

    private fun io(block: suspend () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                block()
            } catch (e: ReportError) {
                tell(e.message ?: text(R.string.error_generic))
            } catch (e: FormatError) {
                tell(e.message ?: text(R.string.error_generic))
            } catch (e: IOException) {
                tell(text(R.string.error_io))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                tell(e.message ?: text(R.string.error_generic))
            }
        }
    }
}
