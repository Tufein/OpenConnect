package nl.tufein.openconnect.ui

import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation

/**
 * The Compose text-field password transformation is deprecated in favour of BasicSecureTextField. The app still uses
 * OutlinedTextField on purpose: its behaviour and tests are stable. Keep the one suppression here until the fields move.
 */
@Suppress("DEPRECATION")
fun securePasswordTransformation(): VisualTransformation = PasswordVisualTransformation()
