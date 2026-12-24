package dev.yourstream.di

import dev.yourstream.core.common.AppResult
import dev.yourstream.telegram.api.TelegramFileRepository
import dev.yourstream.telegram.api.TelegramMessageRepository
import dev.yourstream.telegram.api.model.MessageLookup
import dev.yourstream.ui.core.ThumbnailSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds

/**
 * Thumbnails of indexed Telegram videos, for titles without a matched poster. TDLib file ids are
 * only valid per session, so the message is looked up (from TDLib's local cache when it has it),
 * its thumbnail (a few KB) downloaded at high priority, and the local path remembered.
 */
@Singleton
class TelegramThumbnails @Inject constructor(
    private val messages: TelegramMessageRepository,
    private val files: TelegramFileRepository,
) : ThumbnailSource {
    private sealed interface FetchResult {
        data class Done(val path: String?) : FetchResult
        data object Cancelled : FetchResult
    }

    private val paths = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > MAX_CACHE
    }
    /** Missing thumbnails are not asked for again in this session. */
    private val missing = object : LinkedHashMap<String, Unit>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Unit>?) = size > MAX_CACHE
    }
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<FetchResult>>()
    private val generation = AtomicLong()
    private val parallel = Semaphore(PARALLEL)

    /** Clears remembered thumbnail paths and missing entries (e.g., on sign-out). */
    fun clear() {
        generation.incrementAndGet()
        synchronized(paths) { paths.clear() }
        synchronized(missing) { missing.clear() }
    }

    override suspend fun localPath(chatId: Long, messageId: Long): String? {
        val key = "$chatId:$messageId"
        while (true) {
            val cached = synchronized(paths) { paths[key] }
            if (cached != null) {
                if (File(cached).exists()) return cached
                synchronized(paths) { paths.remove(key) }
            }
            if (synchronized(missing) { missing.containsKey(key) }) return null

            val mine = CompletableDeferred<FetchResult>()
            val existing = inFlight.putIfAbsent(key, mine)
            if (existing != null) {
                return when (val r = existing.await()) {
                    is FetchResult.Done -> r.path
                    FetchResult.Cancelled -> continue
                }
            }
            val gen = generation.get()
            var completed = false
            try {
                val resolved = parallel.withPermit {
                    val found = (messages.lookupMessages(chatId, listOf(messageId)) as? AppResult.Ok)?.value?.firstOrNull() as? MessageLookup.Found
                    val fileId = found?.message?.media?.thumbnailFileId
                    if (fileId == null) {
                        if (found != null && generation.get() == gen) synchronized(missing) { missing[key] = Unit }
                        return@withPermit null
                    }
                    var file = (files.getFile(fileId) as? AppResult.Ok)?.value ?: return@withPermit null
                    if (!file.isDownloadingCompleted) {
                        files.download(fileId, priority = PRIORITY)
                        file = withTimeoutOrNull(TIMEOUT) { files.observeFile(fileId).first { it.isDownloadingCompleted } } ?: return@withPermit null
                    }
                    file.localPath?.takeIf { it.isNotBlank() && File(it).exists() }?.also { path ->
                        if (generation.get() == gen) synchronized(paths) { paths[key] = path }
                    }
                }
                completed = true
                mine.complete(FetchResult.Done(resolved))
                return resolved
            } catch (e: CancellationException) {
                mine.complete(FetchResult.Cancelled)
                throw e
            } catch (t: Throwable) {
                mine.complete(FetchResult.Done(null))
                throw t
            } finally {
                if (!completed) mine.complete(FetchResult.Cancelled)
                inFlight.remove(key, mine)
            }
        }
    }

    private companion object {
        const val PARALLEL = 6
        /** Above background prefetch, below playback (32). */
        const val PRIORITY = 16
        const val MAX_CACHE = 2_000
        val TIMEOUT = 20.seconds
    }
}
