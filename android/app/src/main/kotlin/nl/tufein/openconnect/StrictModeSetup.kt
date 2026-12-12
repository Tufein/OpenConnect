// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect

import android.os.StrictMode
import android.os.strictmode.Violation
import android.util.Log
import java.util.concurrent.Executor

/**
 * A13: StrictMode in debug builds. Disk or network work on the main thread is a violation: it is logged and handed
 * to the listener given to [install] (the app's own use logs it, under the `StrictMode` log tag). A release build
 * installs nothing, so this file changes no release behaviour at all.
 *
 * The thread policy is set on the calling thread: [install] runs first in `OpenConnectApp.onCreate`, which is the
 * main thread, the only thread whose disk/network work StrictMode polices this way. The VM policy is process-wide
 * and only logs (leaked closables and leaked activities are diagnostics, not main-thread stalls).
 *
 * Deliberate end state of this change is log-and-listen, not death. Building the container on the main thread does
 * one-time wiring I/O per process (the cache directory check, the first load of the encrypted preferences), so a
 * penaltyDeath would crash a debug build at first start; making death safe means building the container off the
 * main thread, which is a follow-up architectural decision, not a small fix. The listener makes every violation
 * visible in logcat and in tests until then.
 */
object StrictModeSetup {
    private val DIRECT: Executor = Executor { it.run() }

    private val LOGGING: (Violation) -> Unit = { violation ->
        Log.w("StrictMode", "disk or network work on the main thread", violation)
    }

    fun install(
        listener: (Violation) -> Unit = LOGGING,
        executor: Executor = DIRECT,
        debug: Boolean = BuildConfig.DEBUG,
    ) {
        if (!debug) return
        StrictMode.setThreadPolicy(threadPolicy(listener, executor))
        StrictMode.setVmPolicy(vmPolicy(listener, executor))
    }

    internal fun threadPolicy(listener: (Violation) -> Unit, executor: Executor): StrictMode.ThreadPolicy =
        StrictMode.ThreadPolicy.Builder()
            .detectDiskReads()
            .detectDiskWrites()
            .detectNetwork()
            .penaltyListener(executor) { violation -> listener(violation) }
            .penaltyLog()
            .build()

    internal fun vmPolicy(listener: (Violation) -> Unit, executor: Executor): StrictMode.VmPolicy =
        StrictMode.VmPolicy.Builder()
            .detectLeakedClosableObjects()
            .detectActivityLeaks()
            .penaltyListener(executor) { violation: Violation -> listener(violation) }
            .penaltyLog()
            .build()
}
