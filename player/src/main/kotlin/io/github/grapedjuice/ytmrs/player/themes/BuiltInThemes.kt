package io.github.grapedjuice.ytmrs.player.themes

/** The two themes the app comes with, as on the computer. No other theme can take their ids. */
object BuiltInThemes {
    /** The app's own look. On the phone it is the design itself: nothing is read from this one but its name. */
    const val DEFAULT = "aeri"
    const val CLASSIC = "classic"

    /** The id [DEFAULT] had before the app was renamed. */
    private const val OLD_DEFAULT = "ytm-rs"

    /** The id a theme goes by now. */
    fun current(id: String): String = if (id == OLD_DEFAULT) DEFAULT else id

    fun has(id: String): Boolean = current(id).let { it == DEFAULT || it == CLASSIC }

    val aeri = ThemeFile(
        id = DEFAULT, name = "Aeri", creators = listOf("Aeri"), source = "Aeri", accent = ThemeAccent.Cover,
        blurb = "The app's own look: animated album-art background, left-aligned karaoke lyrics.",
    )

    /** The computer's own file. */
    internal const val CLASSIC_JSON = """{
        "id": "classic", "name": "Classic", "creators": ["Aeri"],
        "blurb": "Plain dark with red accents and no album-art colors.", "source": "Aeri",
        "accent": "#ff3048",
        "background": { "mode": "accent_gradient", "solid": "#0c0a0e", "scrim": 0.3 },
        "lyrics": { "rem": 16, "opacity_transition": { "secs": 0.195 }, "blur_transition": { "secs": 0.35 } },
        "cover": { "radius": 12, "shadow": 0.55, "shadow_blur": 60 },
        "now_playing": { "title_align": "left", "title_px": 28, "artist_px": 17 },
        "chrome": { "bar_height": 86, "bar_radius": 18, "bar_margin": [14, 14] },
        "app": { "page_bg": "accent", "sidebar": "glass", "bar_alpha": 0.55, "card_radius": 8, "thumb_radius": 5,
                 "panel_radius": 14, "search_radius": 21, "text_dim": "#b2acba" } }"""

    val classic: ThemeFile by lazy { ThemeFile.parse(CLASSIC_JSON) }

    val all: List<ThemeFile> get() = listOf(aeri, classic)
}
