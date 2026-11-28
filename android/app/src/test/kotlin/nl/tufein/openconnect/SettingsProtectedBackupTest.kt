package nl.tufein.openconnect

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** v1.25.0 (H4) in the real Settings screen: the Backup card offers a backup with a password and asks for it in place. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class SettingsProtectedBackupTest : AppTestBase() {
    @Test
    fun theBackupCardOffersAPasswordAndAsksForItInPlace() {
        launchFresh()
        tab("Settings").performClick()
        scrollToText("Back up and restore")
        // Cards are open at first; a second tap would fold it away.
        if (!hasText("Back-up with password", substring = false)) clickText("Back up and restore")
        scrollToText("Back-up with password")
        assertFalse(hasText("Protect the backup", substring = false), "nothing is asked until it is chosen")

        clickText("Back-up with password")
        scrollToText("Protect the backup")
        assertTrue(hasText("If you forget it there is no way back", substring = true))
        rule.onNodeWithTag("backup-password").performTextInput("a long enough one")
        rule.onNodeWithTag("backup-password-again").performTextInput("a different one!")
        waitForText("The two passwords are not the same.")

        clickText("Cancel")
        rule.waitUntil(10_000) { !hasText("Protect the backup", substring = false) }
    }
}
