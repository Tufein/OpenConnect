package nl.tufein.openconnect

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.i18n.AppLocale
import nl.tufein.openconnect.ui.AppViewModel
import nl.tufein.openconnect.ui.LockScreen
import nl.tufein.openconnect.ui.OpenConnectRoot
import nl.tufein.openconnect.ui.OpenConnectTheme

class MainActivity : AppCompatActivity() {
    internal val viewModel: AppViewModel by viewModels()

    /**
     * The stored app language is applied to the Activity's own context as well as to AppCompat's per-app locale.
     * AppCompat handles the platform side on Android 13 and newer; wrapping here makes the very first frames (and
     * a test runner that does not apply per-app locales) use the chosen resources immediately.
     */
    override fun attachBaseContext(newBase: Context) {
        val choice = SettingsStore(newBase).appLanguage
        super.attachBaseContext(if (choice == AppLocale.SYSTEM) newBase else AppLocale.wrap(newBase, choice))
    }

    /** Android's fingerprint / face / screen-lock check; built in onCreate because it registers for a result. */
    private lateinit var unlocker: nl.tufein.openconnect.lock.Unlocker

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        unlocker = (application as OpenConnectApp).unlockerOverride?.invoke(this) ?: nl.tufein.openconnect.lock.DeviceUnlocker(this)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIncoming(intent)
        // The retro pack's tunes play only while the app is on screen; a tune for a sync in the background is dropped.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.homeViewModel.jingles.collect { (application as OpenConnectApp).container.chiptune.play(it) }
            }
        }
        setContent {
            val mode by viewModel.settingsViewModel.theme.collectAsState()
            val look by viewModel.settingsViewModel.look.collectAsState()
            val appLanguage by viewModel.settingsViewModel.appLanguage.collectAsState()
            // AppCompat recreates the Activity for a new per-app locale on a real phone. Doing it explicitly as
            // well keeps the first frame in the chosen language on test runners and older vendor builds.
            val startLanguage = remember { appLanguage }
            LaunchedEffect(appLanguage) {
                if (appLanguage != startLanguage) recreate()
            }
            val systemDark = isSystemInDarkTheme()
            val dark = when (mode) {
                "dark" -> true
                "light" -> false
                else -> systemDark
            }
            // The bars follow the theme the person picked in Settings, not only the phone's.
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark },
                )
                onDispose { }
            }
            OpenConnectTheme(mode, look.palette, look.letters, look.style, look.signals, look.rings, look.hero, look.scanlines) {
                var pendingExport by remember { mutableStateOf<Pair<String, String>?>(null) }
                var pendingCsv by remember { mutableStateOf<String?>(null) }
                val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
                    if (uris.isNotEmpty()) viewModel.importUris(uris)
                }
                val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
                    val request = pendingExport
                    pendingExport = null
                    if (uri != null && request != null) viewModel.activitiesViewModel.exportActivity(request.first, request.second, uri)
                }
                val csvPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
                    val kind = pendingCsv
                    pendingCsv = null
                    if (uri != null && kind != null) viewModel.exportCsv(kind, uri)
                }
                val planCalendarPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/calendar")) { uri ->
                    if (uri != null) viewModel.exportPlanCalendar(uri)
                }
                val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
                    if (uri != null) viewModel.backup(uri)
                }
                val protectedBackupPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
                    if (uri != null) viewModel.backupProtected(uri) else viewModel.forgetBackupPassword()
                }
                val jsonPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
                    if (uri != null) viewModel.exportJson(uri)
                }
                val exportAllPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
                    if (uri != null) viewModel.exportAll(uri)
                }
                val routePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) viewModel.loadRoute(uri)
                }
                val routeSavePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
                    if (uri != null) viewModel.saveRoute(uri)
                }
                val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) viewModel.restore(uri)
                }
                val lockUi by viewModel.settingsViewModel.lock.collectAsState()
                val lockAvailable = remember(lockUi) { unlocker.available() }
                // With the lock on, the recent-apps list and screenshots must not show the data either.
                DisposableEffect(lockUi.enabled) {
                    if (lockUi.enabled) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    onDispose { }
                }
                // A phone that lost its screen lock has nothing to check against, so the app opens rather than lock you out.
                if (lockUi.locked && lockAvailable) {
                    LockScreen(onUnlock = { unlocker.unlock { ok -> if (ok) viewModel.settingsViewModel.unlocked() } })
                    LaunchedEffect(Unit) { unlocker.unlock { ok -> if (ok) viewModel.settingsViewModel.unlocked() } }
                    return@OpenConnectTheme
                }
                OpenConnectRoot(
                    lockAvailable = lockAvailable,
                    onAppLock = { on ->
                        // Switching it on needs the check first, so nobody locks themselves out by accident.
                        if (on) unlocker.unlock { ok -> if (ok) viewModel.settingsViewModel.setAppLock(true) } else viewModel.settingsViewModel.setAppLock(false)
                    },
                    onBackup = { backupPicker.launch(viewModel.backupFileName()) },
                    onBackupProtected = { password ->
                        viewModel.holdBackupPassword(password)
                        protectedBackupPicker.launch(viewModel.backupFileName())
                    },
                    onRestore = { restorePicker.launch(arrayOf("*/*")) },
                    onExportAll = { exportAllPicker.launch(viewModel.exportAllFileName()) },
                    onExportJson = { jsonPicker.launch(viewModel.jsonFileName()) },
                    vm = viewModel,
                    onImport = { importPicker.launch(arrayOf("*/*")) },
                    onExport = { id, format ->
                        pendingExport = id to format
                        exportPicker.launch(viewModel.activitiesViewModel.exportFileName(id, format))
                    },
                    onExportCsv = { kind ->
                        pendingCsv = kind
                        csvPicker.launch(viewModel.csvFileName(kind))
                    },
                    onExportPlanCalendar = { planCalendarPicker.launch(viewModel.planCalendarFileName()) },
                    onPickRoute = { routePicker.launch(arrayOf("*/*")) },
                    onSaveRoute = { routeSavePicker.launch(viewModel.routeFileName()) },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.settingsViewModel.lockReturned()
    }

    override fun onStop() {
        super.onStop()
        viewModel.settingsViewModel.lockLeft()
    }

    override fun onResume() {
        super.onResume()
        // Look for new data whenever the app comes to the front, and every ten minutes while it stays there.
        viewModel.onResume()
    }

    override fun onPause() {
        super.onPause()
        viewModel.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncoming(intent)
    }

    /** A GPX/TCX/FIT file shared or opened with OpenConnect is imported straight away. */
    private fun handleIncoming(intent: Intent?) {
        if (intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            viewModel.onWatchAttached()
            return
        }
        val uris = when (intent?.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(
                if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                },
            )
            else -> emptyList()
        }
        if (uris.isNotEmpty()) viewModel.importUris(uris)
    }

    private companion object {
        // The scrims Android itself uses behind the navigation bar on phones with three buttons.
        val LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
        val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }
}
