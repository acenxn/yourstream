package dev.yourstream.playback.media3

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.yourstream.core.common.AppError
import dev.yourstream.core.common.AppResult
import dev.yourstream.library.api.PlaybackTarget
import dev.yourstream.telegram.api.TelegramFileRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Saving a Telegram video on the device to watch without a connection ("Download" on a title's
 * version). TDLib downloads the whole file into its own cache, at a low priority so playback
 * always comes first; the library marks it "On this device" when TDLib reports it complete.
 *
 * Downloads the user asked for are remembered ([isKept], by Telegram's stable unique id) so the
 * stream cache never trims them. Downloads run while the app runs; one interrupted (the app
 * closed) continues from where it stopped when "Download" is tapped again.
 *
 * A movie in raw pieces downloads every piece; its progress is the bytes of all pieces together,
 * and cancel / remove act on every piece.
 */
@Singleton
class VideoDownloads @Inject constructor(
    @ApplicationContext context: Context,
    private val resolver: MediaSourceResolver,
    private val files: TelegramFileRepository,
    @PlaybackScope private val scope: CoroutineScope,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val meta = context.getSharedPreferences(PREFS_META, Context.MODE_PRIVATE)
    private val _progress = MutableStateFlow<Map<Long, Float>>(emptyMap())

    /** Downloads running now: media id → fraction done. */
    val progress: StateFlow<Map<Long, Float>> = _progress.asStateFlow()
    private val watchers = ConcurrentHashMap<Long, Job>()

    fun isKept(remoteUniqueId: String): Boolean = prefs.getBoolean(remoteUniqueId, false)

    /** Whether any video is saved to this device (Settings → Storage's "Clear cache" leaves Telegram's files alone then). */
    fun hasKept(): Boolean = prefs.all.values.any { it == true }

    /** Forgets every saved video (Settings → Storage cleared Telegram's files, so none is on the device any more). */
    fun forgetAll() {
        watchers.values.forEach { it.cancel() }
        watchers.clear()
        _progress.value = emptyMap()
        prefs.edit().clear().apply()
        meta.edit().clear().apply()
    }

    suspend fun start(target: PlaybackTarget, mediaId: Long): AppResult<Unit> {
        val media = when (val r = telegramFile(target, mediaId)) {
            is AppResult.Ok -> r.value
            is AppResult.Err -> return r
        }
        val mediaKeys = keys(media)
        prefs.edit().apply { mediaKeys.forEach { putBoolean(it, true) } }.apply()
        saveMeta(mediaId, mediaKeys, media.fileIds)
        if (media.alreadyDownloaded) return AppResult.Ok(Unit)
        val done = HashMap<Int, Long>()
        val finished = HashSet<Int>()
        val startedIds = mutableListOf<Int>()
        for (id in media.fileIds) {
            val started = files.download(id, priority = PRIORITY, offset = 0, limit = 0)
            if (started is AppResult.Err) {
                startedIds.forEach { runCatching { files.cancelDownload(it) } }
                prefs.edit().apply { mediaKeys.forEach { remove(it) } }.apply()
                clearMeta(mediaId)
                return started
            }
            val f = (started as AppResult.Ok).value
            startedIds += id
            done[id] = f.downloadedSize
            if (f.isDownloadingCompleted) finished += id
        }
        if (finished.containsAll(media.fileIds)) {
            _progress.update { it - mediaId }
            return AppResult.Ok(Unit)
        }
        _progress.update { it + (mediaId to fraction(media.sizeBytes, done.values.sum())) }
        watchers.remove(mediaId)?.cancel()
        watchers[mediaId] = scope.launch {
            kotlinx.coroutines.flow.merge(*media.fileIds.map { files.observeFile(it) }.toTypedArray()).collect { f ->
                done[f.id] = f.downloadedSize
                if (f.isDownloadingCompleted) finished += f.id
                if (finished.containsAll(media.fileIds)) {
                    _progress.update { it - mediaId }
                    watchers.remove(mediaId)?.cancel()
                } else {
                    _progress.update { it + (mediaId to fraction(media.sizeBytes, done.values.sum())) }
                }
            }
        }
        return AppResult.Ok(Unit)
    }

    /** What is remembered as kept: the file, or every piece of a split file. */
    private fun keys(media: PlayableMedia): List<String> =
        if (media.isSplit) media.parts.map { it.remoteUniqueId } else listOf(media.remoteUniqueId)

    private fun saveMeta(mediaId: Long, uniqueKeys: List<String>, fileIds: List<Int>) {
        meta.edit()
            .putStringSet("keys:$mediaId", uniqueKeys.toSet())
            .putStringSet("files:$mediaId", fileIds.map { it.toString() }.toSet())
            .apply()
    }

    private fun savedKeys(mediaId: Long): List<String> =
        meta.getStringSet("keys:$mediaId", null)?.toList().orEmpty()

    private fun savedFileIds(mediaId: Long): List<Int> =
        meta.getStringSet("files:$mediaId", null)?.mapNotNull { it.toIntOrNull() }.orEmpty()

    private fun clearMeta(mediaId: Long) {
        meta.edit().remove("keys:$mediaId").remove("files:$mediaId").apply()
    }

    suspend fun cancel(target: PlaybackTarget, mediaId: Long): AppResult<Unit> {
        watchers.remove(mediaId)?.cancel()
        _progress.update { it - mediaId }
        val resolved = (telegramFile(target, mediaId) as? AppResult.Ok)?.value
        val knownKeys = resolved?.let(::keys) ?: savedKeys(mediaId)
        val knownFileIds = resolved?.fileIds ?: savedFileIds(mediaId)
        prefs.edit().apply { knownKeys.forEach { remove(it) } }.apply()
        clearMeta(mediaId)
        if (knownFileIds.isEmpty()) {
            return if (knownKeys.isNotEmpty()) AppResult.Ok(Unit) else AppResult.Err(AppError.NotFound("not a Telegram file"))
        }
        return knownFileIds.map { files.cancelDownload(it) }.firstOrNull { it is AppResult.Err } ?: AppResult.Ok(Unit)
    }

    /** Frees the space: the downloaded copy is deleted (the video stays in Telegram). */
    suspend fun remove(target: PlaybackTarget, mediaId: Long): AppResult<Unit> {
        watchers.remove(mediaId)?.cancel()
        _progress.update { it - mediaId }
        val resolved = (telegramFile(target, mediaId) as? AppResult.Ok)?.value
        val knownKeys = resolved?.let(::keys) ?: savedKeys(mediaId)
        val knownFileIds = resolved?.fileIds ?: savedFileIds(mediaId)
        prefs.edit().apply { knownKeys.forEach { remove(it) } }.apply()
        clearMeta(mediaId)
        if (knownFileIds.isEmpty()) {
            return if (knownKeys.isNotEmpty()) AppResult.Ok(Unit) else AppResult.Err(AppError.NotFound("not a Telegram file"))
        }
        return knownFileIds.map { files.deleteLocalCopy(it) }.firstOrNull { it is AppResult.Err } ?: AppResult.Ok(Unit)
    }

    private suspend fun telegramFile(target: PlaybackTarget, mediaId: Long): AppResult<PlayableMedia> =
        when (val r = resolver.resolve(target, mediaId)) {
            is AppResult.Ok -> if (r.value.isLocal) AppResult.Err(AppError.InvalidInput("LOCAL", "Already on this device")) else r
            is AppResult.Err -> r
        }

    companion object {
        /** The preferences that list kept downloads (account data: cleared on sign-out). */
        const val PREFS = "downloads"
        private const val PREFS_META = "downloads_meta"
        /** Below playback's priorities (TDLib: 1..32, higher first). */
        private const val PRIORITY = 1

        fun fraction(size: Long, done: Long): Float = if (size <= 0) 0f else (done.toFloat() / size).coerceIn(0f, 1f)
    }
}
