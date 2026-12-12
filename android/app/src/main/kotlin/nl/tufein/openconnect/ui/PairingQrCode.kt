package nl.tufein.openconnect.ui

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * M2 PR-D2: the pairing code as a QR image, so the other phone can hold it in front of a camera.
 *
 * This is the writer half of ZXing only: the app never reads a code, and there is no camera permission
 * anywhere in the app — the pairing code is also there as copyable text, which is what the new device
 * needs when the two phones are not next to each other.
 *
 * The image is a drawing of the code and nothing more: its content description is the code itself, so a
 * screen reader reads the text, not "an image".
 */
@Composable
fun PairingQrCode(code: String, modifier: Modifier = Modifier, sizePx: Int = QR_SIZE_PX) {
    val bitmap = remember(code, sizePx) { qrBitmap(code, sizePx) } ?: return
    Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = code,
        modifier = modifier
            .size(sizePx.dp)
            .semantics { contentDescription = code }
            .testTag("device-sync-qr"),
    )
}
/** The QR image for [code], or null when the code cannot be drawn (a too long code, say). */
private fun qrBitmap(code: String, sizePx: Int): Bitmap? = try {
    val hints = mapOf(
        // The pairing code is short and copied by hand; a bigger correction level makes it readable on a
        // screen that is filmed at an angle.
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        EncodeHintType.MARGIN to 1,
    )
    val matrix = QRCodeWriter().encode(code, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).also { image ->
        for (x in 0 until sizePx) {
            for (y in 0 until sizePx) {
                image.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
            }
        }
    }
} catch (_: Exception) {
    null
}

/** How wide the pairing QR is, in pixels: big enough to scan from a phone held next to the other one. */
private const val QR_SIZE_PX = 320
