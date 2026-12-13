package com.echelon.eve.ui.format

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType

/**
 * The keyboard for a field where an ISK amount is typed and read with [parseIsk]: a letter keyboard, so "50m" and "1.5b"
 * can be typed (many number pads have no letters, and some no "." either), without autocorrect, and Done to close it.
 */
val IskKeyboard = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done)
