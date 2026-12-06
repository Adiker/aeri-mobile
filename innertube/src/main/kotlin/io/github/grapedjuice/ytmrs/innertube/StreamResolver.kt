package io.github.grapedjuice.ytmrs.innertube

import kotlinx.coroutines.delay
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Where a stream came from. The signed-in ones asked as the account, for a song refused signed out. */
enum class Source {
    VisionOs, VisionOsHls, IosProducer, VisionOsSignedIn, IosProducerSignedIn,
    TvSignedIn, WebEmbeddedSignedIn, TvCobaltSignedIn, WebMusicSignedIn,
}

/** What to play for a song. */
sealed interface Resolved {
    val source: Source

    data class File(val stream: AudioStream, override val source: Source) : Resolved
    data class Hls(val hls: HlsAudio) : Resolved {
        override val source: Source get() = Source.VisionOsHls
    }
}

/** A stream that needs an account signed out users cannot have. */
class NeedsAccount(cause: Refused) : IOException("sign in to play this song", cause)

/**
 * Picks the stream for a song: visionOS's file first, iOS Producer for what visionOS calls
 * not available, and HLS once file URLs have been cut off on this network. Signed in, a
 * song refused signed out (Premium-only, age-restricted) is asked for again as the account
 * before giving up, and the account's own uploads are asked for that way from the start:
 * as the Samsung TV and the Cobalt TV (their URLs solved with the player script, with
 * [scripts]), visionOS, iOS Producer, then the embedded web player and YouTube Music's web
 * player.
 */
class StreamResolver(
    private val api: InnerTube,
    private val clock: () -> Long = System::currentTimeMillis,
    private val scripts: PlayerScript? = null,
) {
    val players = PlayerApi(api)

    /**
     * Set once a file URL was refused (HTTP 403) even after fresh URLs: this network cuts
     * visionOS files off, so play HLS first from now on.
     */
    @Volatile var visionosHls: Boolean = false

    /** The format the visionOS file is picked in: [Want.Play], or [Want.Saver] to save data. */
    @Volatile var want: Want = Want.Play

    private val refusals = ConcurrentHashMap<String, Long>()

    /** Remembers for ten minutes that [source] refused [videoId]'s stream. */
    fun noteRefusal(videoId: String, source: Source) {
        refusals["$videoId|$source"] = clock()
        if (source == Source.VisionOs) visionosHls = true
    }

    private fun refused(videoId: String, source: Source): Boolean {
        val at = refusals["$videoId|$source"] ?: return false
        if (clock() - at < REFUSAL_KEPT_MS) return true
        refusals.remove("$videoId|$source")
        return false
    }

    /** The stream for [videoId]; an [uploaded] song (the account's own) is asked for as the account only. */
    suspend fun resolve(videoId: String, uploaded: Boolean = false): Resolved = resolve(videoId, want, hls = true, uploaded)

    /**
     * The song's file in [want]'s format, never HLS: for a download, which is kept as the
     * file it is.
     */
    suspend fun resolveFile(videoId: String, want: Want, uploaded: Boolean = false): Resolved.File =
        resolve(videoId, want, hls = false, uploaded) as Resolved.File

    private suspend fun resolve(videoId: String, want: Want, hls: Boolean, uploaded: Boolean): Resolved {
        // Only the account that uploaded a song may play it: no use asking signed out.
        if (uploaded) {
            if (api.account == null) throw NeedsAccount(Refused("LOGIN_REQUIRED", "an upload plays only for the account it belongs to"))
            return signedIn(videoId, want, uploaded = true) ?: throw IOException("the account's upload couldn't be resolved")
        }
        if (hls && visionosHls && !refused(videoId, Source.VisionOsHls)) {
            try {
                return Resolved.Hls(players.hlsAudio(videoId, api.visitorData()))
            } catch (e: Refused) {
                // Signed in, the file path below asks again as the account.
                if (e.needsAccount && api.account == null) throw NeedsAccount(e)
            } catch (_: IOException) {
                // Fall through to the file.
            }
        }
        if (refused(videoId, Source.VisionOs)) {
            if (refused(videoId, Source.IosProducer)) throw IOException("this song's stream was refused")
            return Resolved.File(iosProducer(videoId), Source.IosProducer)
        }
        return try {
            Resolved.File(visionOs(videoId, want, fresh = false), Source.VisionOs)
        } catch (e: Refused) {
            when {
                e.needsAccount -> signedIn(videoId, want) ?: throw NeedsAccount(e)
                // Gone, region-blocked, Made for Kids, or the account's own upload: as the
                // account first, then iOS Producer, which plays Made for Kids songs.
                e.notAvailable -> signedIn(videoId, want) ?: try {
                    Resolved.File(iosProducer(videoId), Source.IosProducer)
                } catch (_: IOException) {
                    throw e
                }
                else -> throw e
            }
        } catch (e: IOException) {
            // Network, 403, 5xx, a missing URL: once more with a fresh visitor ID.
            Resolved.File(visionOs(videoId, want, fresh = true), Source.VisionOs)
        }
    }

    /**
     * The song's file as the signed-in account, each client of [SIGNED_IN_ORDER] in turn: the
     * TVs first, which play whole files without Premium, then visionOS and iOS Producer, and
     * the web players last, whose files stop after about 1 MiB for an account without
     * Premium. The clients whose URLs the player script finishes are skipped without
     * [scripts], and so is any client whose stream was refused (a file cut off part way) in
     * the last ten minutes, so a retry goes on to the next one. An [uploaded] song skips the
     * clients that never serve uploads. Null signed out, or when none plays it.
     */
    private suspend fun signedIn(videoId: String, want: Want, uploaded: Boolean = false): Resolved.File? {
        val session = api.account ?: return null
        for (client in SIGNED_IN_ORDER) {
            if (uploaded && !client.uploads) continue
            if (refused(videoId, client.source)) continue
            if (client.player.js && scripts == null) continue
            try {
                return Resolved.File(signedInStream(videoId, client, want, session), client.source)
            } catch (e: Refused) {
                // The TV sometimes calls a song unplayable once and plays it when asked again.
                if (client.player == PlayerClient.TV_SAMSUNG && e.status == "UNPLAYABLE") {
                    delay(UNPLAYABLE_RETRY_MS)
                    try {
                        return Resolved.File(signedInStream(videoId, client, want, session), client.source)
                    } catch (_: IOException) {
                    }
                }
            } catch (_: IOException) {
            }
        }
        return null
    }

    /** [client]'s file for [videoId], asked as the account. */
    private suspend fun signedInStream(videoId: String, client: SignedInClient, want: Want, session: Session): AudioStream {
        val p = client.player
        if (!p.js) return players.audioStream(videoId, p, if (client.aacOnly) Want.Aac else want, visitor(session), session)
        val scripts = scripts ?: throw IOException("no player script solver")
        return solved(videoId, p, want, session, scripts)
    }

    private suspend fun solved(videoId: String, client: PlayerClient, want: Want, session: Session, scripts: PlayerScript): AudioStream =
        players.solvedStream(videoId, client, want, visitor(session), session, scripts)

    private suspend fun visitor(session: Session): String = session.visitorData ?: api.visitorData()

    /**
     * A fresh URL for the same file after a 403: same source, and the same size, or the
     * bytes already played would not line up.
     */
    suspend fun refresh(videoId: String, source: Source, size: Long, want: Want = this.want): AudioStream {
        val stream = when (source) {
            Source.IosProducer -> iosProducer(videoId)
            Source.VisionOsSignedIn, Source.IosProducerSignedIn, Source.TvSignedIn,
            Source.WebEmbeddedSignedIn, Source.TvCobaltSignedIn, Source.WebMusicSignedIn -> {
                // The same client again: another one would give another file.
                val session = api.account ?: throw IOException("signed out")
                signedInStream(videoId, SIGNED_IN_ORDER.first { it.source == source }, want, session)
            }
            else -> visionOs(videoId, want, fresh = false)
        }
        if (stream.size != size) throw IOException("the stream changed size")
        return stream
    }

    private suspend fun visionOs(videoId: String, want: Want, fresh: Boolean): AudioStream =
        players.audioStream(videoId, PlayerClient.VISIONOS, want, api.visitorData(fresh))

    private suspend fun iosProducer(videoId: String): AudioStream =
        players.audioStream(videoId, PlayerClient.IOS_PRODUCER, Want.Aac, api.visitorData())

    /**
     * A client asked as the account, the [source] its streams count as, whether it is asked
     * for AAC only, and whether it serves the account's [uploads] (the iOS clients give only
     * a short preview of one).
     */
    internal class SignedInClient(val player: PlayerClient, val source: Source, val aacOnly: Boolean = false, val uploads: Boolean = true)

    internal companion object {
        const val REFUSAL_KEPT_MS = 10 * 60 * 1000L
        const val UNPLAYABLE_RETRY_MS = 300L

        /**
         * The clients asked as the account, in order. The web players come last: without
         * Premium (and without a PO token) their files stop after about 1 MiB, so a song would
         * play a few seconds and fail.
         */
        val SIGNED_IN_ORDER = listOf(
            SignedInClient(PlayerClient.TV_SAMSUNG, Source.TvSignedIn),
            SignedInClient(PlayerClient.TV_COBALT, Source.TvCobaltSignedIn),
            SignedInClient(PlayerClient.VISIONOS, Source.VisionOsSignedIn, uploads = false),
            SignedInClient(PlayerClient.IOS_PRODUCER, Source.IosProducerSignedIn, aacOnly = true, uploads = false),
            SignedInClient(PlayerClient.WEB_EMBEDDED, Source.WebEmbeddedSignedIn),
            SignedInClient(PlayerClient.WEB_REMIX, Source.WebMusicSignedIn),
        )
    }
}
