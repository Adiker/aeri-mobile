package io.github.grapedjuice.ytmrs.link

import io.github.grapedjuice.ytmrs.jam.JamCodes

/**
 * The code a computer shows, `K7PQ-4M2X`. The server finds the computer by its first half, the
 * [slot]. The [secret] is for the two devices alone: it never goes to the server or into a log.
 */
class LinkCode private constructor(internal val slot: String, internal val secret: String) {
    companion object {
        const val LENGTH = 8
        const val HALF = LENGTH / 2

        /** What of [text] can be in a code: any case, and without the dash and spaces around it. */
        fun clean(text: CharSequence): String = buildString {
            for (ch in text) {
                val c = if (ch in 'a'..'z') ch - 32 else ch
                if (c in JamCodes.ALPHABET && length < LENGTH) append(c)
            }
        }

        /** The code in [text], once all of it is there. */
        fun of(text: CharSequence): LinkCode? = clean(text).takeIf { it.length == LENGTH }?.let { LinkCode(it.take(HALF), it.drop(HALF)) }
    }
}
