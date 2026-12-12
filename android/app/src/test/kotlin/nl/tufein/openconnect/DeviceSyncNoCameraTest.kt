package nl.tufein.openconnect

import org.junit.Test
import java.io.File
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * M2 PR-D2: the pairing code is drawn as a QR image, but this app never *reads* one.
 *
 * The QR is only there so the other phone can hold its camera in front of it. Cercis itself has no
 * camera permission and no code reader, and the pairing code is also copyable text — so a phone without
 * a camera can still be paired. This test keeps that promise honest: the manifest asks for no camera,
 * the app carries no code-reading library, and the QR is drawn from the writer half of ZXing only.
 */
class DeviceSyncNoCameraTest {
    private val manifest = File("src/main/AndroidManifest.xml").readText(Charsets.UTF_8)
    private val buildFile = File("build.gradle.kts").readText(Charsets.UTF_8)

    @Test
    fun `the app asks for no camera permission`() {
        assertFalse(
            manifest.contains("android.permission.CAMERA"),
            "Cercis never reads a code, so it must not ask for the camera",
        )
    }

    @Test
    fun `no code-reading library comes with the app`() {
        // ZXing's writer is in the app; its reader is not. The reader lives in the `zxing-android-embedded`
        // artifact and in the CameraX capture libraries, and none of them may be a dependency.
        for (forbidden in listOf("zxing-android-embedded", "com.journeyapps", "camera-core", "camera-camera2", "camera-view", "camera-lifecycle")) {
            assertFalse(
                buildFile.contains(forbidden),
                "the app must not depend on $forbidden: it reads no codes",
            )
        }
        assertTrue(
            buildFile.contains("com.google.zxing:core"),
            "ZXing core is there for the writer (the QR image of the pairing code)",
        )
    }

    @Test
    fun `the QR is drawn from the writer only`() {
        val qr = File("src/main/kotlin/nl/tufein/openconnect/ui/PairingQrCode.kt").readText(Charsets.UTF_8)
        assertTrue(qr.contains("QRCodeWriter"), "the code is drawn with the writer")
        assertTrue(qr.contains("BarcodeFormat.QR_CODE"), "and it is a QR code")
        // The reader classes must not be referenced anywhere in the app.
        for (reader in listOf("MultiFormatReader", "QRCodeReader", "BarcodeReader", "DecodeHintType", "ResultParser")) {
            assertFalse(
                qr.contains(reader),
                "the app must not read codes: $reader is nowhere in the QR helper",
            )
        }
    }
}
