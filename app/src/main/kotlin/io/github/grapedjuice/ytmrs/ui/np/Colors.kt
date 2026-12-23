package io.github.grapedjuice.ytmrs.ui.np

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import io.github.grapedjuice.ytmrs.ui.Ytm

// Now Playing's own text on its backdrop: white on the usual dark one, near black on a light page's.
internal val PText: Color @Composable @ReadOnlyComposable get() = Ytm.npText
internal val PDim: Color @Composable @ReadOnlyComposable get() = Ytm.npDim
internal val PChip: Color @Composable @ReadOnlyComposable get() = Ytm.npChip
