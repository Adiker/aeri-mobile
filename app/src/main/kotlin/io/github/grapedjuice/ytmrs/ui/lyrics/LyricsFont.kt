package io.github.grapedjuice.ytmrs.ui.lyrics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.ui.LocalSpec
import io.github.grapedjuice.ytmrs.ui.LookStyle
import io.github.grapedjuice.ytmrs.ui.uiFont

/**
 * Inter, as the desktop has it: Latin, Greek and Cyrillic, every other letter from the phone's own fonts.
 * Its Bold is the SemiBold, so that the three weights to choose from differ.
 */
private val Inter by lazy {
    FontFamily(
        Font(R.font.inter_regular, FontWeight.Normal), Font(R.font.inter_medium, FontWeight.Medium),
        Font(R.font.inter_semibold, FontWeight.SemiBold), Font(R.font.inter_semibold, FontWeight.Bold), Font(R.font.inter_extrabold, FontWeight.ExtraBold),
    )
}

/** The type of the lyrics: Inter in the Aeri look, the look's own in the other two. Null is the phone's. */
@Composable
@ReadOnlyComposable
internal fun lyricsFont(): FontFamily? = when (LocalSpec.current.style) {
    LookStyle.Aeri -> Inter
    LookStyle.Material, LookStyle.Glass -> uiFont
}
