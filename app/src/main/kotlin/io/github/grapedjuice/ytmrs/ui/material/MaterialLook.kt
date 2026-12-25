package io.github.grapedjuice.ytmrs.ui.material

import io.github.grapedjuice.ytmrs.ui.CoverColors
import io.github.grapedjuice.ytmrs.ui.Look
import io.github.grapedjuice.ytmrs.ui.LookStyle
import io.github.grapedjuice.ytmrs.ui.Palette
import io.github.grapedjuice.ytmrs.ui.ThemeSpec
import io.github.grapedjuice.ytmrs.ui.Tokens
import io.github.grapedjuice.ytmrs.ui.Tone

/** What the Material You look is by itself in [tone]; [io.github.grapedjuice.ytmrs.ui.specOf] puts the choices in [look] on top. */
@Suppress("UNUSED_PARAMETER")
internal fun materialSpec(look: Look, tone: Tone): ThemeSpec = ThemeSpec(style = LookStyle.Material)

/** Every color of the app in the Material You look, for a playing [cover] or none. */
internal fun materialTokens(cover: CoverColors?, spec: ThemeSpec): Tokens = Palette.designTokens(cover, spec)

/** [own], the colors of a page with a cover (or a color) of its own, on the background every page has: [app]'s. */
internal fun materialOnPage(own: Tokens, app: Tokens, spec: ThemeSpec): Tokens = Palette.designOnPage(own, app, spec)
