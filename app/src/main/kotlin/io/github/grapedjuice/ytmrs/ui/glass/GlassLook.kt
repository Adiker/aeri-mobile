package io.github.grapedjuice.ytmrs.ui.glass

import io.github.grapedjuice.ytmrs.ui.Look
import io.github.grapedjuice.ytmrs.ui.LookStyle
import io.github.grapedjuice.ytmrs.ui.ThemeSpec
import io.github.grapedjuice.ytmrs.ui.Tokens
import io.github.grapedjuice.ytmrs.ui.Tone

/** What the Liquid Glass look is by itself in [tone]; [io.github.grapedjuice.ytmrs.ui.specOf] puts the choices in [look] on top. */
@Suppress("UNUSED_PARAMETER")
internal fun glassSpec(look: Look, tone: Tone): ThemeSpec = ThemeSpec(style = LookStyle.Glass)

/** The design's tokens [base] as the Liquid Glass look has them. A page with a cover of its own passes through here twice. */
@Suppress("UNUSED_PARAMETER")
internal fun glassTokens(base: Tokens, spec: ThemeSpec): Tokens = base
