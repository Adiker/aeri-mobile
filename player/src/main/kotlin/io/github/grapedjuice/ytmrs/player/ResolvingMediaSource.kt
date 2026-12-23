package io.github.grapedjuice.ytmrs.player

import android.net.Uri
import android.os.Handler
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.CompositeMediaSource
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.text.SubtitleParser
import io.github.grapedjuice.ytmrs.innertube.Resolved
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.IOException

/**
 * A song that finds its stream only when the player prepares it: stream URLs expire, so
 * each play (and each prepare after an error) resolves a fresh one. Then it plays the file
 * in ranged chunks, or HLS where files are cut off on this network.
 *
 * The player prepares a queue item lazily, when it is about to load it (the playing song,
 * and the next one shortly before the switch), so a long queue does not resolve every song
 * at once. A song that cannot be resolved still gets a timeline: its period fails to load,
 * so the error belongs to that song and shows up only when the player reaches it.
 */
@OptIn(UnstableApi::class)
class ResolvingMediaSource(
    private val item: MediaItem,
    private val services: YtmServices,
    private val scope: CoroutineScope,
    private val loadErrorPolicy: LoadErrorHandlingPolicy,
    /** How far into the song the player is to start it (ms). */
    private val startsAt: suspend (MediaItem) -> Long,
) : CompositeMediaSource<Int>() {
    private var child: MediaSource? = null

    /** An audio provider's file, when that is what [child] plays, and how long it says it is. */
    private var external: ExternalStream? = null
    private var externalMs: Long? = null
    private var job: Job? = null
    private var generation = 0

    override fun getMediaItem(): MediaItem = item

    override fun prepareSourceInternal(mediaTransferListener: TransferListener?) {
        super.prepareSourceInternal(mediaTransferListener)
        val handler: Handler = Util.createHandlerForCurrentLooper()
        val gen = ++generation
        val videoId = item.mediaId
        // A downloaded song plays from its file: no network, no account.
        services.offline.playable(videoId)?.let { d ->
            if (BuildConfig.DEBUG) Log.d(TAG, "playing $videoId from its download")
            val db = d.loudnessDb
            if (db != null) services.loudness[videoId] = db else services.loudness.remove(videoId)
            services.onLoudness?.invoke(videoId)
            val c = offlineChild(d)
            child = c
            prepareChildSource(0, c)
            return
        }
        if (BuildConfig.DEBUG) Log.d(TAG, "resolving $videoId")
        job = scope.launch {
            val result = try {
                Result.success(resolve().let { it to reading(it) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            handler.post {
                if (gen != generation) return@post
                val c = result.fold(
                    onSuccess = { (r, reading) ->
                        if (BuildConfig.DEBUG) Log.d(TAG, "resolved $videoId: ${r.describe()}")
                        val db = when (r) {
                            is Resolved.File -> r.stream.loudnessDb
                            is Resolved.Hls -> r.hls.loudnessDb
                            is Resolved.External -> r.loudnessDb
                        }
                        if (db != null) services.loudness[videoId] = db else services.loudness.remove(videoId)
                        services.onLoudness?.invoke(videoId)
                        childFor(r, reading)
                    },
                    onFailure = { e -> failedChild(ResolveFailed(videoId, e)) },
                )
                child = c
                prepareChildSource(0, c)
            }
        }
    }

    /** The song's stream: from an audio provider when there is one that has it, else from YouTube. */
    private suspend fun resolve(): Resolved {
        val track = item.toTrack()
        // One played before may still be here, whole: then YouTube is not asked for anything.
        services.songCache.ready()
        val online = services.online.value
        fun kept() = services.songCache.whole(item.mediaId, services.resolver.wantNow(), online)
        // Offline nobody else has to be asked first.
        if (!online) kept()?.let { return it }
        val youtube = suspend { kept() ?: services.resolver.resolve(item.mediaId, uploaded = track.uploaded) }
        // In a jam everyone plays the same audio.
        if (services.audio.none || services.jam.active) return youtube()
        val quality = services.playbackPrefs.streamQuality(services.isMetered())
        return services.audio.play(AudioRequest(track, AudioRequest.Purpose.Play, quality, startsAt(item)), youtube)
    }

    /** What was resolved, for the debug log: no URL in it. */
    private fun Resolved.describe(): String = when (this) {
        is Resolved.File -> "File itag ${stream.itag} from $source (asked ${want.name}, ${if (services.isMetered()) "metered" else "unmetered"} network)"
        is Resolved.Hls -> "Hls"
        is Resolved.External -> toString()
    }

    /** How the file is read, and what is needed to go on doing so: through what is kept of songs played before. */
    private class FileReading(val through: SongCache.Reading, val external: ExternalStream? = null)

    /** Null for HLS, which is not a file. Looks into the cache, so not on the playback thread. */
    private fun reading(r: Resolved): FileReading? = when (r) {
        is Resolved.File -> {
            val s = r.stream
            val stream = FileStream(item.mediaId, r.source, s.url, s.size, s.userAgent) {
                runBlocking { services.resolver.refresh(item.mediaId, r.source, s.size, r.want).url }
            }
            FileReading(services.songCache.youtube(item.mediaId, r, ChunkedDataSource.Factory(services.http, stream)))
        }
        is Resolved.Hls -> null
        is Resolved.External -> {
            val stream = ExternalStream(item.toTrack(), r, services.audio[r.provider])
            FileReading(services.songCache.external(item.mediaId, r, ExternalDataSource.Factory(services.http, stream)), stream)
        }
    }

    private fun childFor(r: Resolved, reading: FileReading?): MediaSource = when (r) {
        is Resolved.File -> {
            val mime = if (r.stream.opus) MimeTypes.AUDIO_WEBM else MimeTypes.AUDIO_MP4
            ProgressiveMediaSource.Factory(reading!!.through.source, EXTRACTORS)
                .setLoadErrorHandlingPolicy(loadErrorPolicy)
                .createMediaSource(item.buildUpon().setUri(ChunkedDataSource.uriFor(item.mediaId)).setMimeType(mime).setCustomCacheKey(reading.through.key).build())
        }
        is Resolved.Hls -> {
            val network = OkHttpDataSource.Factory(services.http).setUserAgent(r.hls.userAgent)
            HlsMediaSource.Factory(network)
                .setLoadErrorHandlingPolicy(loadErrorPolicy)
                .createMediaSource(item.buildUpon().setUri(r.hls.mediaPlaylistUrl).setMimeType(MimeTypes.APPLICATION_M3U8).build())
        }
        is Resolved.External -> {
            external = reading!!.external
            ProgressiveMediaSource.Factory(reading.through.source, ExternalDataSource.EXTRACTORS)
                .setLoadErrorHandlingPolicy(loadErrorPolicy)
                .createMediaSource(item.buildUpon().setUri(ChunkedDataSource.uriFor(item.mediaId)).setCustomCacheKey(reading.through.key).build())
        }
    }

    /**
     * The song's downloaded file, read from the downloads cache only: the cache is never
     * written to here, and a part that is missing fails rather than reaching the network.
     */
    private fun offlineChild(d: Downloaded): MediaSource {
        val read = CacheDataSource.Factory().setCache(services.offline.cache).setCacheWriteDataSinkFactory(null)
        return ProgressiveMediaSource.Factory(read, if (d.from == null) EXTRACTORS else ExternalDataSource.EXTRACTORS)
            .setLoadErrorHandlingPolicy(loadErrorPolicy)
            .createMediaSource(item.buildUpon().setUri(ChunkedDataSource.uriFor(item.mediaId)).setMimeType(d.mime).setCustomCacheKey(item.mediaId).build())
    }

    /** A source whose only load fails with [error], so the failure is this song's alone. */
    private fun failedChild(error: IOException): MediaSource =
        ProgressiveMediaSource.Factory({ FailingDataSource(error) }, EXTRACTORS)
            .setLoadErrorHandlingPolicy(loadErrorPolicy)
            .createMediaSource(item.buildUpon().setUri(ChunkedDataSource.uriFor(item.mediaId)).build())

    override fun onChildSourceInfoRefreshed(childSourceId: Int, mediaSource: MediaSource, newTimeline: Timeline) {
        if (external != null) externalMs = newTimeline.getWindow(0, Timeline.Window()).durationMs.takeIf { it != C.TIME_UNSET }
        refreshSourceInfo(newTimeline)
    }

    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod {
        val period = child!!.createPeriod(id, allocator, startPositionUs)
        return external?.let { CheckedPeriod(period, it) { externalMs } } ?: period
    }

    override fun releasePeriod(mediaPeriod: MediaPeriod) {
        child?.releasePeriod((mediaPeriod as? CheckedPeriod)?.inner ?: mediaPeriod)
    }

    override fun releaseSourceInternal() {
        generation++
        job?.cancel()
        job = null
        child = null
        external = null
        externalMs = null
        super.releaseSourceInternal()
    }

    /** Builds a [ResolvingMediaSource] for every item the player is given. */
    class Factory(
        private val services: YtmServices,
        private val scope: CoroutineScope,
        /** How far into a song the player is to start it (ms); asked for only when audio providers are. */
        private val startsAt: suspend (MediaItem) -> Long = { 0 },
    ) : MediaSource.Factory {
        private var policy: LoadErrorHandlingPolicy = NoRetryOnRefusal(DefaultLoadErrorHandlingPolicy())

        override fun setDrmSessionManagerProvider(drmSessionManagerProvider: DrmSessionManagerProvider): MediaSource.Factory = this

        override fun setLoadErrorHandlingPolicy(loadErrorHandlingPolicy: LoadErrorHandlingPolicy): MediaSource.Factory {
            policy = NoRetryOnRefusal(loadErrorHandlingPolicy)
            return this
        }

        override fun getSupportedTypes(): IntArray = intArrayOf(C.CONTENT_TYPE_OTHER, C.CONTENT_TYPE_HLS)

        override fun createMediaSource(mediaItem: MediaItem): MediaSource = ResolvingMediaSource(mediaItem, services, scope, policy, startsAt)
    }

    /** Throws [error] on open: the stand-in data source of a song that could not be resolved. */
    private class FailingDataSource(private val error: IOException) : BaseDataSource(false) {
        override fun open(dataSpec: DataSpec): Long = throw error
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = throw error
        override fun getUri(): Uri? = null
        override fun close() {}
    }

    private companion object {
        const val TAG = "YtmStream"

        /** Opus in WebM and AAC in MP4 are all YouTube's audio files come as. */
        val EXTRACTORS = ExtractorsFactory {
            val subtitles = SubtitleParser.Factory.UNSUPPORTED
            arrayOf<Extractor>(MatroskaExtractor(subtitles), FragmentedMp4Extractor(subtitles), Mp4Extractor(subtitles))
        }
    }
}

/**
 * [base], except that a refused or unresolvable stream is never retried in place: retrying
 * the same URL cannot help, so the error goes straight to the player's recovery, which
 * resolves the song again. The same for an audio provider's file, already tried again.
 */
@OptIn(UnstableApi::class)
class NoRetryOnRefusal(private val base: LoadErrorHandlingPolicy) : LoadErrorHandlingPolicy by base {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        if (isFinal(loadErrorInfo.exception)) C.TIME_UNSET else base.getRetryDelayMsFor(loadErrorInfo)

    companion object {
        /** Whether [e] (or a cause of it) is a refusal, a failed resolve or an audio provider's file that failed. */
        fun isFinal(e: Throwable): Boolean =
            generateSequence(e) { it.cause }.take(10).any { it is StreamRefused || it is ResolveFailed || it is ExternalFailed }
    }
}
