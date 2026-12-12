package nl.tufein.openconnect

import android.content.Context
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.core.sync.InMemorySyncTransport
import nl.tufein.openconnect.core.sync.PostResult
import nl.tufein.openconnect.core.sync.RelayEnvelope
import nl.tufein.openconnect.core.sync.RelaySlot
import nl.tufein.openconnect.core.sync.RelayTransport
import nl.tufein.openconnect.core.sync.SyncTransportException
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeUsb
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * M2 PR-D2 in the real Settings screen: the card *Sync between devices* is off by default, shows only the
 * switch while it is off, and walks the pairing, revocation and recovery routes when it is on.
 *
 * The relay is a fake in memory (the same contract as the real one: a slot per recipient and epoch is
 * immutable), so the whole flow runs through the real controller of D1 without a server.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class SettingsDeviceSyncTest : AppTestBase() {
    /** The relay in memory with the real slot contract: per recipient+epoch immutable. */
    private class FakeRelay : RelayTransport {
        val envelopes = InMemorySyncTransport()
        val slots = ArrayList<ByteArray>()

        override var lastFailure: SyncTransportException? = null
            private set

        override fun listEnvelopes(after: Long, limit: Int): List<RelayEnvelope> = envelopes.listEnvelopes(after, limit)

        override fun postEnvelope(bytes: ByteArray): PostResult = envelopes.postEnvelope(bytes)

        override fun registerSender(senderIdHex: String, pubkeyB64: String, epoch: UInt) = Unit

        override fun putSlot(slot: ByteArray) {
            if (slots.none { it.contentEquals(slot) }) slots += slot.copyOf()
        }

        override fun fetchSlots(epoch: UInt): List<RelaySlot> =
            slots.map { RelaySlot(nl.tufein.openconnect.data.SyncBytes.hex(it.copyOfRange(12, 28)), epoch, it.copyOf()) }
    }

    /**
     * Starts the app with a fake relay behind the device-sync controller. [configured] says whether the
     * home-server address and token are there; [syncOn] whether the device-sync switch was already on.
     */
    private fun launchWithRelay(configured: Boolean = true, syncOn: Boolean = false) {
        val relay = FakeRelay()
        launchFresh(prepare = { app ->
            app.getSharedPreferences("secure-test", Context.MODE_PRIVATE).edit().clear().commit()
            val settings = SettingsStore(app, secure = { app.getSharedPreferences("secure-test", Context.MODE_PRIVATE) })
            val repo = SqliteRepository(app)
            app.containerOverride = AppContainer(
                repository = repo,
                settings = settings,
                usb = FakeUsb { error("no watch") },
                ble = FakeBle(),
                deviceSyncTransport = { relay },
            )
            // The address and the token live in the shared preferences and the vault; a leftover from an
            // earlier test would make this one look configured when it is not.
            settings.homeServer.address = null
            settings.homeServer.token = null
            if (configured) {
                settings.homeServer.address = "https://home.example"
                settings.homeServer.token = "a-phone-token-of-thirty-two-chars"
            }
            settings.sync.enabled = syncOn
        })
    }

    /** Opens the card in Settings and scrolls to its switch. */
    private fun openCard() {
        tab("Settings").performClick()
        scrollToText("Sync between devices")
        if (!hasText("Sync between my devices", substring = false)) clickText("Sync between devices")
        scrollToText("Sync between my devices")
    }

    @Test
    fun theCardIsOffByDefaultAndShowsOnlyTheSwitch() {
        launchWithRelay()
        try {
            openCard()
            // Off: the switch and what it would do, and nothing else.
            assertTrue(hasText("Off. The address and the phone token", substring = true))
            assertFalse(hasText("Make a pairing code", substring = false), "no pairing button while the sync is off")
            assertFalse(hasText("Make a recovery code", substring = false), "no recovery button while the sync is off")
            assertFalse(hasText("Paired devices", substring = false), "no device list while the sync is off")

            // The switch is off in the stored settings too.
            val app = ApplicationProvider.getApplicationContext<OpenConnectApp>()
            assertFalse(app.container.settings.sync.enabled, "the switch is off by default")
        } finally {
            ApplicationProvider.getApplicationContext<OpenConnectApp>().containerOverride = null
        }
    }

    @Test
    fun switchingOnWithoutAServerSaysWhatIsMissing() {
        launchWithRelay(configured = false, syncOn = true)
        try {
            openCard()
            // The card reads the stored switch when it opens: the switch is on, but the server is not set up.
            assertTrue(hasText("The address and the phone token of your own server are missing", substring = true))
        } finally {
            ApplicationProvider.getApplicationContext<OpenConnectApp>().containerOverride = null
        }
    }

    @Test
    fun thePairingRouteMakesACodeAndTheRecoveryRouteIsShownOnce() {
        launchWithRelay(syncOn = true)
        try {
            // A round first: the workspace key it makes is what a pairing code and a recovery slot wrap.
            val app = ApplicationProvider.getApplicationContext<OpenConnectApp>()
            app.container.deviceSync.syncInBackground()
            openCard()

            // A real pairing code for a device that is not this one: the request of the new device.
            val request = app.container.deviceSyncCard.request()!!
            rule.onNode(hasTestTag("device-sync-request-field"), useUnmergedTree = true)
                .performTextInput(request.edPublicKeyB64 + "\n" + request.xPublicKeyB64)
            clickButton("device-sync-make-pairing")
            rule.waitUntil(15_000) {
                rule.onAllNodes(hasTestTag("device-sync-pairing-code"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            // The workspace id is shown beside it: the new device needs both.
            assertTrue(hasText(app.container.settings.sync.workspaceId!!, substring = false), "the workspace id is shown")
            // And the code is drawn as a QR image, with the code as its text alternative.
            assertTrue(
                rule.onAllNodes(hasTestTag("device-sync-qr"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(),
                "the pairing code is drawn as a QR image",
            )

            // The recovery code is shown once, in a dialog of its own.
            scrollToTag("device-sync-make-recovery")
            clickButton("device-sync-make-recovery")
            waitForText("This is the only time these are on screen", substring = true)
            assertTrue(hasText("Recovery code", substring = false))
            clickButton("device-sync-recovery-close")
            rule.waitUntil(15_000) { !hasText("This is the only time these are on screen", substring = true) }

            // Asking again makes a new one (a fresh code), never the old one.
            clickButton("device-sync-make-recovery")
            waitForText("This is the only time these are on screen", substring = true)
        } finally {
            ApplicationProvider.getApplicationContext<OpenConnectApp>().containerOverride = null
        }
    }

    @Test
    fun aRequestThatIsNotARequestIsRefusedInWords() {
        launchWithRelay(syncOn = true)
        try {
            val app = ApplicationProvider.getApplicationContext<OpenConnectApp>()
            app.container.deviceSync.syncInBackground()
            openCard()
            // A request that is not a request is refused in words, and no code appears.
            rule.onNode(hasTestTag("device-sync-request-field"), useUnmergedTree = true).performTextInput("not-a-request")
            clickButton("device-sync-make-pairing")
            waitForText("That is not a device request", substring = true)
            assertFalse(
                rule.onAllNodes(hasTestTag("device-sync-pairing-code"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(),
                "no code for a request that is not one",
            )
        } finally {
            ApplicationProvider.getApplicationContext<OpenConnectApp>().containerOverride = null
        }
    }

    @Test
    fun aWrongRecoveryCodeIsRefusedInWords() {
        launchWithRelay(syncOn = true)
        try {
            openCard()
            scrollToTag("device-sync-recover")
            rule.onNode(hasTestTag("device-sync-recovery-code-field"), useUnmergedTree = true).performTextInput("zz")
            rule.onNode(hasTestTag("device-sync-recovery-slot-field"), useUnmergedTree = true).performTextInput("zz")
            rule.onNode(hasTestTag("device-sync-signer-field"), useUnmergedTree = true).performTextInput("zz")
            clickButton("device-sync-recover")
            waitForText("The recovery code, the slot or the signer", substring = true)
        } finally {
            ApplicationProvider.getApplicationContext<OpenConnectApp>().containerOverride = null
        }
    }

    @Test
    fun thePairedDevicesAreListedAndTheOtherOneCanBeRevoked() {
        launchWithRelay(syncOn = true)
        try {
            val app = ApplicationProvider.getApplicationContext<OpenConnectApp>()
            // A round first, then a second device paired in: the card lists both.
            app.container.deviceSync.syncInBackground()
            val paired = app.container.deviceSync.pairNewDevice(ByteArray(32) { 7 }, ByteArray(32) { 9 })
            assertEquals(nl.tufein.openconnect.sync.DeviceSyncOutcome.Ok, paired.outcome, paired.reason)

            openCard()
            scrollToText("Paired devices")
            assertTrue(hasText("This device (", substring = true), "this device is marked")
            // The other device has a revoke button, and it asks before it does it.
            val other = app.container.deviceSync.pairedDevices().single { !it.isThisDevice }
            clickButton("device-sync-revoke-${other.shortId}")
            waitForText("will get no new data from the next round on", substring = true)
            clickButton("device-sync-revoke-confirm")
            rule.waitUntil(15_000) {
                app.container.deviceSync.pairedDevices().none { !it.isThisDevice }
            }
            // And the list shows only this device now.
            scrollToText("Paired devices")
            assertTrue(hasText("This device (", substring = true))
        } finally {
            ApplicationProvider.getApplicationContext<OpenConnectApp>().containerOverride = null
        }
    }

    /** A pixel button keeps its test tag on the outer box and its click on the row inside: look down for the click. */
    private fun clickButton(tag: String) {
        fun find(node: androidx.compose.ui.semantics.SemanticsNode): androidx.compose.ui.semantics.SemanticsNode? {
            if (node.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick)) return node
            return node.children.firstNotNullOfOrNull { find(it) }
        }
        val root = rule.onNode(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNode()
        val target = find(root) ?: throw AssertionError("no click action inside test tag $tag")
        rule.runOnIdle { target.config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action?.invoke() }
        rule.waitForIdle()
    }
}
