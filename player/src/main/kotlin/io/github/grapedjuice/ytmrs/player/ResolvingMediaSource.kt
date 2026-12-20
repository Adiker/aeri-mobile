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
) : CompositeMediaSource<Int>() {
    private var child: MediaSource? = null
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
            val c = offlineChild(d.mime)
            child = c
            prepareChildSource(0, c)
            return
        }
        if (BuildConfig.DEBUG) Log.d(TAG, "resolving $videoId")
        job = scope.launch {
            val result = try {
                Result.success(services.resolver.resolve(videoId, uploaded = item.toTrack().uploaded))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            handler.post {
                if (gen != generation) return@post
                val c = result.fold(
                    onSuccess = { r ->
                        if (BuildConfig.DEBUG) Log.d(TAG, "resolved $videoId: ${r.describe()}")
                        val db = when (r) {
                            is Resolved.File -> r.stream.loudnessDb
                            is Resolved.Hls -> r.hls.loudnessDb
                        }
                        if (db != null) services.loudness[videoId] = db else services.loudness.remove(videoId)
                        services.onLoudness?.invoke(videoId)
                        childFor(r)
                    },
                    onFailure = { e -> failedChild(ResolveFailed(videoId, e)) },
                )
                child = c
                prepareChildSource(0, c)
            }
        }
    }

    /** What was resolved, for the debug log: no URL in it. */
    private fun Resolved.describe(): String = when (this) {
        is Resolved.File -> "File itag ${stream.itag} from $source (asked ${want.name}, ${if (services.isMetered()) "metered" else "unmetered"} network)"
        is Resolved.Hls -> "Hls"
    }

    private fun childFor(r: Resolved): MediaSource = when (r) {
        is Resolved.File -> {
            val s = r.stream
            val stream = FileStream(item.mediaId, r.source, s.url, s.size, s.userAgent) {
                runBlocking { services.resolver.refresh(item.mediaId, r.source, s.size, r.want).url }
            }
            val mime = if (s.opus) MimeTypes.AUDIO_WEBM else MimeTypes.AUDIO_MP4
            ProgressiveMediaSource.Factory(ChunkedDataSource.Factory(services.http, stream), EXTRACTORS)
                .setLoadErrorHandlingPolicy(loadErrorPolicy)
                .createMediaSource(item.buildUpon().setUri(ChunkedDataSource.uriFor(item.mediaId)).setMimeType(mime).setCustomCacheKey(item.mediaId).build())
        }
        is Resolved.Hls -> {
            val network = OkHttpDataSource.Factory(services.http).setUserAgent(r.hls.userAgent)
            HlsMediaSource.Factory(network)
                .setLoadErrorHandlingPolicy(loadErrorPolicy)
                .createMediaSource(item.buildUpon().setUri(r.hls.mediaPlaylistUrl).setMimeType(MimeTypes.APPLICATION_M3U8).build())
        }
    }

    /**
     * The song's downloaded file, read from the downloads cache only: the cache is never
     * written to here, and a part that is missing fails rather than reaching the network.
     */
    private fun offlineChild(mime: String?): MediaSource {
        val read = CacheDataSource.Factory().setCache(services.offline.cache).setCacheWriteDataSinkFactory(null)
        return ProgressiveMediaSource.Factory(read, EXTRACTORS)
            .setLoadErrorHandlingPolicy(loadErrorPolicy)
            .createMediaSource(item.buildUpon().setUri(ChunkedDataSource.uriFor(item.mediaId)).setMimeType(mime).setCustomCacheKey(item.mediaId).build())
    }

    /** A source whose only load fails with [error], so the failure is this song's alone. */
    private fun failedChild(error: IOException): MediaSource =
        ProgressiveMediaSource.Factory({ FailingDataSource(error) }, EXTRACTORS)
            .setLoadErrorHandlingPolicy(loadErrorPolicy)
            .createMediaSource(item.buildUpon().setUri(ChunkedDataSource.uriFor(item.mediaId)).build())

    override fun onChildSourceInfoRefreshed(childSourceId: Int, mediaSource: MediaSource, newTimeline: Timeline) {
        refreshSourceInfo(newTimeline)
    }

    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod =
        child!!.createPeriod(id, allocator, startPositionUs)

    override fun releasePeriod(mediaPeriod: MediaPeriod) {
        child?.releasePeriod(mediaPeriod)
    }

    override fun releaseSourceInternal() {
        generation++
        job?.cancel()
        job = null
        child = null
        super.releaseSourceInternal()
    }

    /** Builds a [ResolvingMediaSource] for every item the player is given. */
    class Factory(private val services: YtmServices, private val scope: CoroutineScope) : MediaSource.Factory {
        private var policy: LoadErrorHandlingPolicy = NoRetryOnRefusal(DefaultLoadErrorHandlingPolicy())

        override fun setDrmSessionManagerProvider(drmSessionManagerProvider: DrmSessionManagerProvider): MediaSource.Factory = this

        override fun setLoadErrorHandlingPolicy(loadErrorHandlingPolicy: LoadErrorHandlingPolicy): MediaSource.Factory {
            policy = NoRetryOnRefusal(loadErrorHandlingPolicy)
            return this
        }

        override fun getSupportedTypes(): IntArray = intArrayOf(C.CONTENT_TYPE_OTHER, C.CONTENT_TYPE_HLS)

        override fun createMediaSource(mediaItem: MediaItem): MediaSource = ResolvingMediaSource(mediaItem, services, scope, policy)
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
 * resolves the song again.
 */
@OptIn(UnstableApi::class)
class NoRetryOnRefusal(private val base: LoadErrorHandlingPolicy) : LoadErrorHandlingPolicy by base {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        if (isFinal(loadErrorInfo.exception)) C.TIME_UNSET else base.getRetryDelayMsFor(loadErrorInfo)

    companion object {
        /** Whether [e] (or a cause of it) is a refusal or a failed resolve. */
        fun isFinal(e: Throwable): Boolean =
            generateSequence(e) { it.cause }.take(10).any { it is StreamRefused || it is ResolveFailed }
    }
}
