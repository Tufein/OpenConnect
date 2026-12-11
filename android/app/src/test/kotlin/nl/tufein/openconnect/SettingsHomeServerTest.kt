package nl.tufein.openconnect

import android.content.Context
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.homeserver.HomeServerHttp
import nl.tufein.openconnect.core.homeserver.HomeServerReply
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeUsb
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.Collections
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * v1.31.0 (J3) in the real Settings screen: *Your own server* refuses a plain-HTTP address, names the host once the
 * address is good, and the switch sends to the server with the token.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class SettingsHomeServerTest : AppTestBase() {
    @Test
    fun theCardRefusesHttpNamesTheHostAndTheSwitchSends() {
        val requests = Collections.synchronizedList(mutableListOf<Pair<String, String>>())
        val fake = HomeServerHttp { url, token, _ ->
            requests += url to token
            HomeServerReply(200, """{"activities":{"new":1,"updated":0,"already_there":0},"days":0,"nights":0}""")
        }
        launchFresh(prepare = { app ->
            app.getSharedPreferences("secure-test", Context.MODE_PRIVATE).edit().clear().commit()
            val settings = SettingsStore(app, secure = { app.getSharedPreferences("secure-test", Context.MODE_PRIVATE) })
            val repo = SqliteRepository(app)
            repo.upsertActivity(Activity(id = "run-1", name = "Run", startTime = Instant.parse("2026-11-27T07:00:00Z"), durationS = 1800.0, distanceM = 5000.0))
            app.containerOverride = AppContainer(
                repository = repo, settings = settings, usb = FakeUsb { error("no watch") }, ble = FakeBle(),
                homeServerHttp = fake,
            )
        })
        try {
            tab("Settings").performClick()
            scrollToText("Your own server")
            if (!hasText("Send after every sync", substring = false)) clickText("Your own server")
            scrollToText("Only HTTPS", substring = true)

            rule.onNode(hasTestTag("home-server-address")).performTextInput("http://home.example")
            rule.onNode(hasTestTag("home-server-token")).performTextInput("a-phone-token-of-thirty-two-chars")
            clickButton("home-server-save")
            waitForText("Type an address that starts with https://", substring = true)
            assertTrue(requests.isEmpty())

            rule.onNode(hasTestTag("home-server-address")).performTextClearance()
            rule.onNode(hasTestTag("home-server-address")).performTextInput("https://home.example")
            rule.onNode(hasTestTag("home-server-token")).performTextInput("a-phone-token-of-thirty-two-chars")
            clickButton("home-server-save")
            waitForText("Your data goes to home.example.")
            assertTrue(requests.isEmpty(), "saving sends nothing")

            clickTag("home-server-switch")
            rule.waitUntil(15_000) { requests.isNotEmpty() }
            assertEquals("https://home.example/api/phone/push" to "a-phone-token-of-thirty-two-chars", requests.first())
            waitForText("Sent at", substring = true)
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
        val _ = target.config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action?.invoke()
    }
}
