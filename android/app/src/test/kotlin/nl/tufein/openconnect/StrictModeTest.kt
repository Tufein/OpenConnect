// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect

import android.os.Looper
import android.os.StrictMode
import android.os.strictmode.DiskReadViolation
import android.os.strictmode.DiskWriteViolation
import android.os.strictmode.NetworkViolation
import android.os.strictmode.Violation
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * A13: in a debug build, disk or network work on a thread running StrictMode is a violation that reaches the
 * listener installed by [StrictModeSetup].
 *
 * The drive below is deliberately through `BlockGuard`'s thread policy — the exact call Android's libcore makes on a
 * real phone when a thread reads, writes or talks to the network. A plain `File.readText()` cannot be used here:
 * under Robolectric host-JVM file I/O never consults BlockGuard, so no violation would ever fire however the policy
 * is set (checked with a throwaway probe before this test was written). Driving the policy exercises the real
 * StrictMode dispatch: mask check, timing pass over the thread's looper, listener callback.
 *
 * The drive runs on a fresh thread with its own looper: StrictMode queues its timing pass on the thread's looper and
 * tracks it in a thread-local list, and Robolectric clears the main looper's queue between tests — in a full suite
 * run that strands the queued pass and swallows later violations on the main thread. A fresh looper starts clean.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class StrictModeTest {
    private val direct = Executor { it.run() }

    @After
    fun resetPolicies() {
        StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.LAX)
        StrictMode.setVmPolicy(StrictMode.VmPolicy.LAX)
    }

    /**
     * The call libcore makes on a real device for the three operations StrictModeSetup must detect. `BlockGuard` is
     * not in the compile-time Android stub, hence the reflection; the policy object and its methods are the real ones.
     */
    private fun driveBlockGuard(method: String) {
        val policy = Class.forName("dalvik.system.BlockGuard").getMethod("getThreadPolicy").invoke(null)
        (policy as Any).javaClass.getMethod(method).invoke(policy)
    }

    /**
     * Installs a recording listener on a fresh thread, drives [methods] there and lets that thread drain its own
     * looper (where StrictMode posted its timing pass). Everything happens on the fresh thread: its thread-local
     * StrictMode state starts clean, and a paused looper only runs its queue on its own thread.
     */
    private fun violationsAtListener(methods: List<String>): List<Violation> {
        val seen = CopyOnWriteArrayList<Violation>()
        val failure = AtomicReference<Throwable?>()
        val thread = Thread {
            try {
                Looper.prepare()
                val looper = Looper.myLooper() ?: fail("no looper on the drive thread")
                StrictModeSetup.install(listener = { seen.add(it) }, executor = direct)
                for (method in methods) {
                    driveBlockGuard(method)
                    try {
                        shadowOf(looper).idle()
                    } catch (_: Throwable) {
                        // A penaltyDeath dispatch throws the violation while the posted timing pass runs; the
                        // listener has already been called by then, which is what these tests assert.
                    }
                }
                looper.quit()
            } catch (t: Throwable) {
                failure.set(t)
            }
        }
        thread.start()
        thread.join(30_000)
        assertTrue(!thread.isAlive, "drive thread did not finish")
        failure.get()?.let { fail("drive thread failed: $it") }
        return seen
    }

    @Test
    fun `a disk read reaches the installed listener`() {
        val seen = violationsAtListener(listOf("onReadFromDisk"))

        assertTrue(seen.any { it is DiskReadViolation }, "expected a DiskReadViolation at the listener, got $seen")
    }

    @Test
    fun `disk writes and network reach the listener too`() {
        val seen = violationsAtListener(listOf("onWriteToDisk", "onNetwork"))

        assertTrue(seen.any { it is DiskWriteViolation }, "expected a DiskWriteViolation at the listener, got $seen")
        assertTrue(seen.any { it is NetworkViolation }, "expected a NetworkViolation at the listener, got $seen")
    }

    @Test
    fun `installing sets a vm policy for leaked objects`() {
        StrictModeSetup.install(listener = {}, executor = direct)

        assertTrue(StrictMode.getVmPolicy() !== StrictMode.VmPolicy.LAX, "expected a VmPolicy, got ${StrictMode.getVmPolicy()}")
    }

    @Test
    fun `install is a no-op outside a debug build`() {
        val seen = CopyOnWriteArrayList<Violation>()
        StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.LAX)
        StrictMode.setVmPolicy(StrictMode.VmPolicy.LAX)
        val threadBefore = StrictMode.getThreadPolicy().toString()
        val vmBefore = StrictMode.getVmPolicy().toString()

        StrictModeSetup.install(listener = { seen.add(it) }, executor = direct, debug = false)

        assertTrue(threadBefore == StrictMode.getThreadPolicy().toString(), "a release install must not touch the thread policy")
        assertTrue(vmBefore == StrictMode.getVmPolicy().toString(), "a release install must not touch the vm policy")

        driveBlockGuard("onReadFromDisk")
        try {
            shadowOf(Looper.getMainLooper()).idle()
        } catch (_: Throwable) {
            // Asserted empty below either way; a stray dispatch must not fail this test from the looper drain.
        }
        assertTrue(seen.isEmpty(), "no listener may be wired in a release build, got $seen")
    }
}
