package nl.tufein.openconnect

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import nl.tufein.openconnect.ui.BackupPasswordForm
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.RestoreAsk
import nl.tufein.openconnect.ui.RestorePasswordForm
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** v1.25.0 (H4): the two password questions inside the Backup card, without an Activity. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class BackupPasswordFormsTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private fun has(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun theBackupFormOnlyAcceptsALongEnoughPasswordTypedTwice() {
        var chosen: String? = null
        var dismissed = false
        rule.setContent { OpenConnectTheme { BackupPasswordForm(onConfirm = { chosen = it }, onCancel = { dismissed = true }) } }
        rule.onNodeWithText("Protect the backup").assertExists()
        assertTrue(has("If you forget it there is no way back"), "the warning is said before the password is typed")
        rule.onNodeWithText("Choose where to save").assertIsNotEnabled()

        rule.onNodeWithTag("backup-password").performTextInput("short")
        assertTrue(has("Use at least 8 characters."))
        rule.onNodeWithText("Choose where to save").assertIsNotEnabled()

        rule.onNodeWithTag("backup-password").performTextInput("er and longer")
        rule.onNodeWithTag("backup-password-again").performTextInput("shorter and longe")
        assertTrue(has("The two passwords are not the same."))
        rule.onNodeWithText("Choose where to save").assertIsNotEnabled()

        rule.onNodeWithTag("backup-password-again").performTextInput("r")
        assertFalse(has("The two passwords are not the same."))
        rule.onNodeWithText("Choose where to save").assertIsEnabled().performClick()
        assertEquals("shorter and longer", chosen)
        assertFalse(dismissed)
    }

    @Test
    fun cancellingTheBackupFormHandsOverNothing() {
        var chosen: String? = null
        var dismissed = false
        rule.setContent { OpenConnectTheme { BackupPasswordForm(onConfirm = { chosen = it }, onCancel = { dismissed = true }) } }
        rule.onNodeWithTag("backup-password").performTextInput("a perfectly fine one")
        rule.onNodeWithText("Cancel").performClick()
        assertNull(chosen)
        assertTrue(dismissed)
    }

    @Test
    fun theRestoreFormIsNotThereUntilAskedFor() {
        rule.setContent { OpenConnectTheme { RestorePasswordForm(RestoreAsk(), onConfirm = {}, onCancel = {}) } }
        assertFalse(has("This backup has a password"))
    }

    @Test
    fun theRestoreFormHandsOverThePasswordAndShowsAWrongOne() {
        val ask = mutableStateOf(RestoreAsk(open = true))
        var given: String? = null
        rule.setContent { OpenConnectTheme { RestorePasswordForm(ask.value, onConfirm = { given = it }, onCancel = {}) } }
        rule.onNodeWithText("This backup has a password").assertExists()
        rule.onNodeWithText("Open").assertIsNotEnabled()
        rule.onNodeWithTag("restore-password").performTextInput("my secret")
        rule.onNodeWithText("Open").assertIsEnabled().performClick()
        assertEquals("my secret", given)

        rule.runOnIdle { ask.value = RestoreAsk(open = true, wrong = true) }
        assertTrue(has("That password does not open the file, or the file is damaged."))

        rule.runOnIdle { ask.value = RestoreAsk(open = true, busy = true) }
        rule.waitForIdle()
        assertFalse(has("That password does not open the file"), "while it works the old complaint is gone")
        assertTrue(has("Opening…"))
        rule.onNodeWithText("Open").assertIsNotEnabled()
    }

    @Test
    fun cancellingTheRestoreFormIsReported() {
        var dismissed = false
        rule.setContent { OpenConnectTheme { RestorePasswordForm(RestoreAsk(open = true), onConfirm = {}, onCancel = { dismissed = true }) } }
        rule.onNodeWithText("Cancel").performClick()
        assertTrue(dismissed)
    }

    private fun assertTrue(value: Boolean, message: String? = null) = kotlin.test.assertTrue(value, message)
}
