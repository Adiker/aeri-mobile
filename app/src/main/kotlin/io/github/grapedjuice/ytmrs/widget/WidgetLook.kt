package io.github.grapedjuice.ytmrs.widget

/**
 * What a widget of a size shows: the strip (one row of cells) or the card (two and more), and
 * which buttons there is room for besides Play. Both kinds can be resized into each other, so
 * the size decides and not the kind that was picked.
 */
internal data class WidgetLook(val card: Boolean, val like: Boolean, val next: Boolean) {
    companion object {
        /** The card needs this much height for a cover worth looking at over its buttons. */
        const val CARD_HEIGHT = 116

        /** Four buttons of 48 side by side, and the card's edges. */
        const val LIKE_WIDTH = 212

        /** The strip's cover, Play and Next, with a title still worth reading between them. */
        const val NEXT_WIDTH = 220

        /** The look for a widget [width] by [height] dp; a height or width of 0 is one the launcher did not say. */
        fun of(width: Int, height: Int, cardByDefault: Boolean): WidgetLook {
            val card = if (height <= 0) cardByDefault else height >= CARD_HEIGHT
            return WidgetLook(
                card = card,
                like = card && (width <= 0 || width >= LIKE_WIDTH),
                next = card || width <= 0 || width >= NEXT_WIDTH,
            )
        }
    }
}
