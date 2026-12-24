package dev.yourstream.playback.media3

import dev.yourstream.core.common.AppError
import dev.yourstream.core.common.AppResult
import dev.yourstream.core.database.YourStreamDatabase
import dev.yourstream.library.api.EpisodeRepository
import dev.yourstream.library.api.MediaRepository
import dev.yourstream.library.api.MediaVersion
import dev.yourstream.library.api.PlaybackTarget
import dev.yourstream.telegram.api.TelegramFileRepository
import dev.yourstream.telegram.api.TelegramMessageRepository
import dev.yourstream.telegram.api.model.MessageLookup
import dev.yourstream.telegram.api.model.TelegramFile
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolves a library target to the Telegram file to stream.
 *
 * File availability is checked here, before the player starts:
 *  - the message is looked up again (file ids are only valid for the current Telegram session,
 *    and the message may have been deleted since indexing);
 *  - offline, the stored file id is used if Telegram still knows it with the same unique id;
 *  - a file Telegram cannot download (and that is not on the device) is reported unavailable;
 *  - a movie in raw pieces needs every piece: a missing, deleted or undownloadable piece is
 *    named in the error, because playback would stop there.
 */
@Singleton
class LibraryMediaSourceResolver @Inject constructor(
    private val media: MediaRepository,
    private val episodes: EpisodeRepository,
    private val db: YourStreamDatabase,
    private val messages: TelegramMessageRepository,
    private val files: TelegramFileRepository,
    private val localFiles: LocalFileCheck,
) : MediaSourceResolver {

    override suspend fun resolve(target: PlaybackTarget, mediaId: Long?): AppResult<PlayableMedia> {
        val versions = target.episodeId?.let { episodes.versions(it) } ?: media.versions(target)
        if (mediaId != null) {
            val version = versions.firstOrNull { it.mediaId == mediaId } ?: return AppResult.Err(AppError.NotFound("No playable file for this title"))
            return resolveVersion(target, version)
        }
        return firstPlayable(target, versions, emptySet())
    }

    override suspend fun resolveExcluding(target: PlaybackTarget, excludedMediaIds: Set<Long>): AppResult<PlayableMedia> {
        val versions = target.episodeId?.let { episodes.versions(it) } ?: media.versions(target)
        return firstPlayable(target, versions, excludedMediaIds)
    }

    /**
     * Tries versions best first: a file whose message was deleted since indexing, or that
     * Telegram can no longer download, falls through to the next version instead of failing.
     */
    private suspend fun firstPlayable(target: PlaybackTarget, versions: List<MediaVersion>, excluded: Set<Long>): AppResult<PlayableMedia> {
        val candidates = rank(versions).filter { it.mediaId !in excluded }
        if (candidates.isEmpty()) return AppResult.Err(AppError.NotFound(if (excluded.isEmpty()) "No playable file for this title" else "No other version of this title"))
        var firstNonNotFound: AppResult.Err? = null
        var last: AppResult.Err? = null
        for (v in candidates) {
            when (val r = resolveVersion(target, v)) {
                is AppResult.Ok -> return r
                is AppResult.Err -> {
                    last = r
                    if (r.error !is AppError.NotFound && firstNonNotFound == null) firstNonNotFound = r
                }
            }
        }
        return firstNonNotFound ?: last!!
    }

    private suspend fun resolveVersion(target: PlaybackTarget, version: MediaVersion): AppResult<PlayableMedia> {
        version.locator?.let { return resolveLocal(target, version, it) }
        if (version.isDeleted) return AppResult.Err(AppError.NotFound("The Telegram message of ${version.fileName} was deleted"))
        if (version.isSplit) return resolveSplit(target, version)

        val (file, mime) = when (val r = currentFile(version)) {
            is AppResult.Ok -> r.value
            is AppResult.Err -> return r
        }
        if (!file.isDownloadingCompleted && !file.canBeDownloaded) {
            return AppResult.Err(AppError.NotFound("Telegram can no longer download ${version.fileName}"))
        }
        val title = media.getItem(target.itemId)?.summary?.title ?: version.fileName
        return AppResult.Ok(
            PlayableMedia(
                title = title, fileName = version.fileName, fileId = file.id, remoteUniqueId = file.remoteUniqueId,
                sizeBytes = file.size.takeIf { it > 0 } ?: version.sizeBytes, durationMs = version.durationSeconds?.let { it * 1000L },
                mimeType = mime, width = null, height = version.resolution, alreadyDownloaded = file.isDownloadingCompleted,
                target = target, mediaId = version.mediaId,
            ),
        )
    }

    /**
     * Every piece of a split movie, looked up again in one call (offline: the file ids saved at
     * indexing). The pieces' sizes must be exact: they say where each piece starts in the file.
     */
    private suspend fun resolveSplit(target: PlaybackTarget, version: MediaVersion): AppResult<PlayableMedia> {
        val name = version.fileName.removeSuffix(".001")
        val missing = dev.yourstream.library.api.SplitFiles.missing(version.parts)
        if (missing.isNotEmpty()) {
            return AppResult.Err(AppError.NotFound("$name is missing piece ${missing.joinToString(", ") { "%03d".format(java.util.Locale.ROOT, it) }} in the chat, so it cannot be played"))
        }
        var lookupErr: AppResult.Err? = null
        val found = when (val r = messages.lookupMessages(version.chatId, version.parts.map { it.messageId })) {
            is AppResult.Ok -> r.value.mapNotNull { (it as? MessageLookup.Found)?.message }.associateBy { it.messageId }
                .mapValues { (_, m) -> m.media.file to m.media.mimeType }
            is AppResult.Err -> {
                lookupErr = r
                version.parts.mapNotNull { p -> (storedFile(p.mediaId) as? AppResult.Ok)?.value?.let { p.messageId to it } }.toMap()
                    .ifEmpty { return r }
            }
        }
        val pieces = version.parts.map { p ->
            val (file, _) = found[p.messageId]
                ?: return lookupErr ?: AppResult.Err(AppError.NotFound("Piece ${"%03d".format(java.util.Locale.ROOT, p.number)} of $name is no longer in the chat"))
            if (!file.isDownloadingCompleted && !file.canBeDownloaded) {
                return AppResult.Err(AppError.NotFound("Telegram can no longer download piece ${"%03d".format(java.util.Locale.ROOT, p.number)} of $name"))
            }
            val size = file.size.takeIf { it > 0 } ?: p.sizeBytes.takeIf { it > 0 }
                ?: return AppResult.Err(AppError.NotFound("The size of piece ${"%03d".format(java.util.Locale.ROOT, p.number)} of $name is unknown"))
            file to StreamPart(file.id, size, file.remoteUniqueId)
        }
        val first = pieces.first().first
        val title = media.getItem(target.itemId)?.summary?.title ?: name
        return AppResult.Ok(
            PlayableMedia(
                title = title, fileName = name, fileId = first.id, remoteUniqueId = first.remoteUniqueId,
                sizeBytes = pieces.sumOf { it.second.sizeBytes }, durationMs = version.durationSeconds?.let { it * 1000L },
                mimeType = found[version.parts.first().messageId]?.second, width = null, height = version.resolution,
                alreadyDownloaded = pieces.all { it.first.isDownloadingCompleted }, target = target, mediaId = version.mediaId,
                parts = pieces.map { it.second },
            ),
        )
    }

    /** A file on this device: played from its address if it can still be read (it may have been deleted or moved since the last scan). */
    private suspend fun resolveLocal(target: PlaybackTarget, version: MediaVersion, uri: String): AppResult<PlayableMedia> {
        if (version.isDeleted || !localFiles.readable(uri)) {
            return AppResult.Err(AppError.NotFound("${version.fileName} is no longer on this device"))
        }
        val title = media.getItem(target.itemId)?.summary?.title ?: version.fileName
        return AppResult.Ok(
            PlayableMedia(
                title = title, fileName = version.fileName, fileId = 0, remoteUniqueId = "media-${version.mediaId}",
                sizeBytes = version.sizeBytes, durationMs = version.durationSeconds?.let { it * 1000L }, mimeType = null,
                width = null, height = version.resolution, alreadyDownloaded = true, target = target, mediaId = version.mediaId,
                localUri = uri,
            ),
        )
    }

    private suspend fun currentFile(v: MediaVersion): AppResult<Pair<TelegramFile, String?>> =
        when (val r = messages.lookupMessages(v.chatId, listOf(v.messageId))) {
            is AppResult.Ok -> when (val found = r.value.firstOrNull()) {
                is MessageLookup.Found -> AppResult.Ok(found.message.media.file to found.message.media.mimeType)
                else -> AppResult.Err(AppError.NotFound("The Telegram message of ${v.fileName} no longer exists"))
            }
            is AppResult.Err -> storedFile(v.mediaId) ?: r
        }

    /** Offline fallback: the file id saved at indexing time, if Telegram still maps it to the same file. */
    private suspend fun storedFile(mediaId: Long): AppResult<Pair<TelegramFile, String?>>? {
        val row = db.mediaDao().getWithParsed(mediaId)?.media ?: return null
        val file = (files.getFile(row.fileId) as? AppResult.Ok)?.value ?: return null
        return if (file.remoteUniqueId == row.fileUniqueId) AppResult.Ok(file to row.mimeType) else null
    }

    companion object {
        /** Best version: not deleted/excluded, an original before a duplicate, then highest resolution, then largest. */
        fun chooseVersion(versions: List<MediaVersion>): MediaVersion? = rank(versions).firstOrNull()

        /**
         * All usable versions, best first: the highest resolution, the largest file. With data
         * saver on ([saver]): the one on this device first, then the smallest (see
         * [dev.yourstream.playback.stream.DataSaver.smallestFirst]). Originals before duplicates either way.
         */
        fun rank(versions: List<MediaVersion>, saver: Boolean = dev.yourstream.playback.stream.DataSaver.active): List<MediaVersion> {
            val usable = versions.filter { !it.isDeleted && !it.isExcluded }
            return if (!saver) usable.sortedWith(compareBy<MediaVersion> { it.isDuplicate }.thenByDescending { it.resolution ?: 0 }.thenByDescending { it.sizeBytes })
            else dev.yourstream.playback.stream.DataSaver.smallestFirst(
                usable.sortedBy { it.isDuplicate }, // stable: originals stay before duplicates of the same size
                onDevice = { it.isLocal || it.downloadState == DOWNLOADED }, height = { it.resolution }, size = { it.sizeBytes },
            )
        }

        /** The index's download state of a file that is completely on the device. */
        private const val DOWNLOADED = "COMPLETE"
    }
}

/** Whether a local file can still be opened (a deleted file or a lost folder permission cannot). */
fun interface LocalFileCheck {
    suspend fun readable(uri: String): Boolean
}

/** Opens the file for reading and closes it at once: the only reliable check across providers. */
class AndroidLocalFileCheck @Inject constructor(@dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context) : LocalFileCheck {
    override suspend fun readable(uri: String): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching { context.contentResolver.openFileDescriptor(android.net.Uri.parse(uri), "r")?.use { true } ?: false }.getOrDefault(false)
    }
}
