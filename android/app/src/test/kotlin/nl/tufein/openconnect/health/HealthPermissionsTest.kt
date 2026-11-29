package nl.tufein.openconnect.health

import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.OpenConnectApp
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * v1.43.0 (D7): every Health Connect permission the app asks for is declared in the manifest (Health Connect silently
 * refuses one that is not), heart rate is optional, and the card still only needs the original five.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class HealthPermissionsTest {
    @Test
    fun everyAskedPermissionIsDeclaredAndHeartRateIsOptional() {
        val app = ApplicationProvider.getApplicationContext<OpenConnectApp>()
        @Suppress("DEPRECATION")
        val declared = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toSet()
        val missing = AndroidHealthConnectGateway.ASKED_PERMISSIONS - declared
        assertEquals(emptySet(), missing, "asked but not in the manifest")

        assertEquals("android.permission.health.WRITE_HEART_RATE", AndroidHealthConnectGateway.HEART_RATE_WRITE_PERMISSION)
        assertTrue(AndroidHealthConnectGateway.HEART_RATE_WRITE_PERMISSION in AndroidHealthConnectGateway.OPTIONAL_PERMISSIONS)
        assertTrue(AndroidHealthConnectGateway.HEART_RATE_WRITE_PERMISSION !in AndroidHealthConnectGateway.PERMISSIONS, "the card works without it")
        assertEquals(5, AndroidHealthConnectGateway.PERMISSIONS.size)
    }
}
