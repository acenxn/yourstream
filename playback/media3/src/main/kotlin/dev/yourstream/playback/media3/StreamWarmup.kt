package dev.yourstream.playback.media3

import dev.yourstream.core.common.AppResult
import dev.yourstream.core.common.Logger
import dev.yourstream.library.api.PlaybackTarget
import dev.yourstream.playback.adaptive.DownloadGovernor
import dev.yourstream.playback.stream.DataSaver
import dev.yourstream.playback.stream.HotSliceCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import javax.inject.Inject
import javax.inject.Singleton

/** Hints that a title is likely to be played soon (e.g. Details screen or Continue Watching). */
interface MediaWarmup {
    fun warm(target: PlaybackTarget, mediaId: Long? = null)
    fun cancel()

    object NoOp : MediaWarmup {
        override fun warm(target: PlaybackTarget, mediaId: Long?) = Unit
        override fun cancel() = Unit
    }
}

/**
 * Prefetches the first ~512 KiB (header/metadata) and last ~1 MiB (`moov`/`Cues` index) of a
 * title at low priority through [DownloadGovernor] and stores them in [HotSliceCache], honoring
 * [DataSaver] and metered-network policy.
 */
@Singleton
class StreamWarmup internal constructor(
    private val resolver: MediaSourceResolver,
    private val governor: DownloadGovernor,
    private val hotCache: HotSliceCache,
    private val scope: CoroutineScope,
    private val logger: Logger,
    private val debounceMs: Long,
    private val pollMs: Long,
    private val maxWaitMs: Long,
    private val clockMs: () -> Long,
) : MediaWarmup {

    @Inject
    constructor(
        resolver: MediaSourceResolver,
        governor: DownloadGovernor,
        hotCache: HotSliceCache,
        @PlaybackScope scope: CoroutineScope,
        logger: Logger,
    ) : this(resolver, governor, hotCache, scope, logger, DEBOUNCE_MS, POLL_MS, MAX_WARMUP_WAIT_MS, System::currentTimeMillis)

    private data class WarmKey(val target: PlaybackTarget, val mediaId: Long?)

    private var job: Job? = null
    @Volatile private var activeKey: WarmKey? = null
    @Volatile private var activeFileId: Int? = null
    private val recentWarmed = LinkedHashMap<WarmKey, Long>()

    override fun warm(target: PlaybackTarget, mediaId: Long?) {
        if (DataSaver.active || runCatching { DataSaver.metered() }.getOrDefault(false) || governor.isPrefetchPaused) {
            return
        }
        val key = WarmKey(target, mediaId)
        val now = clockMs()
        val prevFileId: Int?
        synchronized(this) {
            val last = recentWarmed[key]
            if (activeKey == key || (last != null && now - last < DEDUPE_MS)) return
            job?.cancel()
            prevFileId = activeFileId
            activeFileId = null
            activeKey = key
            job = scope.launch { runWarmup(key) }
        }
        if (prevFileId != null) {
            scope.launch { runCatching { governor.cancelPrefetch(prevFileId) } }
        }
    }

    /** Stops warm-up polling when playback starts; leaves the transfer running if playback uses the same file. */
    fun onPlaybackStarting(fileIds: Set<Int>) {
        val toCancel: Int?
        synchronized(this) {
            job?.cancel()
            job = null
            activeKey = null
            val id = activeFileId
            activeFileId = null
            toCancel = id?.takeIf { it !in fileIds }
        }
        if (toCancel != null) {
            scope.launch { runCatching { governor.cancelPrefetch(toCancel) } }
        }
    }

    override fun cancel() {
        val toCancel: Int?
        synchronized(this) {
            job?.cancel()
            job = null
            activeKey = null
            toCancel = activeFileId
            activeFileId = null
        }
        if (toCancel != null) {
            scope.launch { runCatching { governor.cancelPrefetch(toCancel) } }
        }
    }

    private suspend fun runWarmup(key: WarmKey) {
        try {
            if (debounceMs > 0L) delay(debounceMs)
            if (DataSaver.active || runCatching { DataSaver.metered() }.getOrDefault(false) || governor.isPrefetchPaused) {
                return
            }
            val media = (resolver.resolve(key.target, key.mediaId) as? AppResult.Ok)?.value ?: return
            if (media.isLocal) return

            val headFileId = media.fileIds.first()
            val headFileSize = if (media.isSplit) media.parts.first().sizeBytes else media.sizeBytes
            if (headFileSize <= 0L) return
            val headLen = minOf(HEAD_BYTES, headFileSize)

            val tailFileId = media.fileIds.last()
            val tailFileSize = if (media.isSplit) media.parts.last().sizeBytes else media.sizeBytes
            val tailStart = (tailFileSize - TAIL_BYTES).coerceAtLeast(if (tailFileId == headFileId) headLen else 0L)
            val tailLen = if (tailFileSize > tailStart) tailFileSize - tailStart else 0L

            if (!warmSlice(headFileId, 0L, headLen, media.alreadyDownloaded)) return
            if (tailLen > 0L) {
                warmSlice(tailFileId, tailStart, tailLen, media.alreadyDownloaded)
            }
            synchronized(this) {
                recentWarmed[key] = clockMs()
                while (recentWarmed.size > MAX_RECENT_ENTRIES) {
                    val it = recentWarmed.entries.iterator()
                    if (it.hasNext()) { it.next(); it.remove() }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            logger.w(TAG, "warm-up failed for ${key.target}", t)
        } finally {
            synchronized(this) {
                if (activeKey == key) activeKey = null
            }
        }
    }

    private suspend fun warmSlice(fileId: Int, offset: Long, length: Long, alreadyDownloaded: Boolean): Boolean {
        if (length <= 0L || length > Int.MAX_VALUE) return false
        var requested = false
        synchronized(this) { activeFileId = fileId }
        try {
            if (!alreadyDownloaded) {
                val deadline = clockMs() + maxWaitMs
                while (true) {
                    if (DataSaver.active || governor.isPrefetchPaused) return false
                    val have = (governor.downloadedPrefixSize(fileId, offset) as? AppResult.Ok)?.value ?: 0L
                    if (have >= length) break
                    if (clockMs() >= deadline) return false
                    if (!requested) {
                        when (governor.download(fileId, WARMUP_PRIORITY, offset + have, length - have)) {
                            is AppResult.Ok -> requested = true
                            is AppResult.Err -> return false
                        }
                    }
                    delay(pollMs)
                }
            }
            val bytes = readSliceBytes(fileId, offset, length.toInt()) ?: return false
            hotCache.put(fileId, offset, bytes)
            return true
        } finally {
            val shouldCancel = synchronized(this) {
                val match = activeFileId == fileId
                if (match) activeFileId = null
                requested && match
            }
            if (shouldCancel) {
                withContext(NonCancellable) { runCatching { governor.cancelPrefetch(fileId) } }
            }
        }
    }

    private suspend fun readSliceBytes(fileId: Int, offset: Long, length: Int): ByteArray? {
        val localPath = (governor.getFile(fileId) as? AppResult.Ok)?.value?.localPath
        if (localPath != null) {
            val direct = runCatching {
                val f = File(localPath)
                if (!f.canRead()) return@runCatching null
                RandomAccessFile(f, "r").use { raf ->
                    if (offset + length > raf.length()) return@runCatching null
                    val out = ByteArray(length)
                    raf.seek(offset)
                    raf.readFully(out)
                    out
                }
            }.getOrNull()
            if (direct != null) return direct
        }
        return when (val r = governor.readPart(fileId, offset, length.toLong())) {
            is AppResult.Ok -> r.value.takeIf { it.isNotEmpty() }
            is AppResult.Err -> null
        }
    }

    companion object {
        private const val TAG = "StreamWarmup"
        const val HEAD_BYTES = 512L * 1024
        const val TAIL_BYTES = 1024L * 1024
        const val WARMUP_PRIORITY = 4
        const val DEBOUNCE_MS = 300L
        const val POLL_MS = 150L
        const val MAX_WARMUP_WAIT_MS = 12_000L
        private const val DEDUPE_MS = 60_000L
        private const val MAX_RECENT_ENTRIES = 16
    }
}
