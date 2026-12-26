package dev.yourstream.playback.media3

import dev.yourstream.core.common.AppResult
import dev.yourstream.core.common.NoOpLogger
import dev.yourstream.library.api.PlaybackTarget
import dev.yourstream.playback.adaptive.DownloadGovernor
import dev.yourstream.playback.stream.DataSaver
import dev.yourstream.playback.stream.HotSliceCache
import dev.yourstream.playback.testing.SimulatedTelegramFiles
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class StreamWarmupTest {
    private val workDir: File = Files.createTempDirectory("warmup-test-").toFile()

    @After
    fun tearDown() {
        DataSaver.mode = DataSaver.Mode.OFF
        DataSaver.metered = { false }
        workDir.deleteRecursively()
    }

    @Test
    fun warmsHeadAndTailIntoHotSliceCache() = runTest {
        val repo = SimulatedTelegramFiles(workDir)
        try {
            val data = ByteArray(2 * 1024 * 1024) { (it % 251).toByte() }
            val src = File(workDir, "film.mkv").apply { writeBytes(data) }
            repo.addFile(id = 5, source = src, alreadyDownloaded = true)
            val media = PlayableMedia(
                title = "Film", fileName = "film.mkv", fileId = 5, remoteUniqueId = "f5",
                sizeBytes = data.size.toLong(), durationMs = 60_000L, mimeType = "video/x-matroska",
                width = 1920, height = 1080, alreadyDownloaded = true,
                target = PlaybackTarget(1), mediaId = 10,
            )
            val resolver = object : MediaSourceResolver {
                override suspend fun resolve(target: PlaybackTarget, mediaId: Long?) = AppResult.Ok(media)
            }
            val governor = DownloadGovernor(repo, backgroundScope)
            val cache = HotSliceCache()
            val warmup = StreamWarmup(
                resolver, governor, cache, backgroundScope, NoOpLogger,
                debounceMs = 50L, pollMs = 20L, maxWaitMs = 2_000L, clockMs = { testScheduler.currentTime },
            )

            warmup.warm(PlaybackTarget(1), 10)
            advanceTimeBy(200L)
            runCurrent()

            val headOut = ByteArray(16)
            assertEquals(16, cache.read(5, 0L, headOut, 0, 16))
            assertContentEquals(data.copyOfRange(0, 16), headOut)

            val tailStart = data.size - StreamWarmup.TAIL_BYTES
            val tailOut = ByteArray(16)
            assertEquals(16, cache.read(5, tailStart, tailOut, 0, 16))
            assertContentEquals(data.copyOfRange(tailStart.toInt(), tailStart.toInt() + 16), tailOut)
        } finally {
            repo.close()
        }
    }

    @Test
    fun skippedWhenDataSaverOrMetered() = runTest {
        val repo = SimulatedTelegramFiles(workDir)
        try {
            var resolveCount = 0
            val resolver = object : MediaSourceResolver {
                override suspend fun resolve(target: PlaybackTarget, mediaId: Long?): AppResult<PlayableMedia> {
                    resolveCount++
                    return AppResult.Err(dev.yourstream.core.common.AppError.NotFound("unused"))
                }
            }
            val governor = DownloadGovernor(repo, backgroundScope)
            val cache = HotSliceCache()
            val warmup = StreamWarmup(
                resolver, governor, cache, backgroundScope, NoOpLogger,
                debounceMs = 0L, pollMs = 10L, maxWaitMs = 100L, clockMs = { testScheduler.currentTime },
            )

            DataSaver.mode = DataSaver.Mode.ALWAYS
            warmup.warm(PlaybackTarget(1))
            advanceTimeBy(100L); runCurrent()
            assertEquals(0, resolveCount)

            DataSaver.mode = DataSaver.Mode.OFF
            DataSaver.metered = { true }
            warmup.warm(PlaybackTarget(2))
            advanceTimeBy(100L); runCurrent()
            assertEquals(0, resolveCount)
        } finally {
            repo.close()
        }
    }

    @Test
    fun onPlaybackStartingCancelsWarmupCleanly() = runTest {
        val repo = SimulatedTelegramFiles(workDir)
        try {
            var resolved = 0
            val resolver = object : MediaSourceResolver {
                override suspend fun resolve(target: PlaybackTarget, mediaId: Long?): AppResult<PlayableMedia> {
                    resolved++
                    return AppResult.Err(dev.yourstream.core.common.AppError.NotFound("none"))
                }
            }
            val governor = DownloadGovernor(repo, backgroundScope)
            val cache = HotSliceCache()
            val warmup = StreamWarmup(
                resolver, governor, cache, backgroundScope, NoOpLogger,
                debounceMs = 500L, pollMs = 10L, maxWaitMs = 100L, clockMs = { testScheduler.currentTime },
            )

            warmup.warm(PlaybackTarget(1))
            advanceTimeBy(100L)
            warmup.onPlaybackStarting(setOf(99))
            advanceTimeBy(1_000L); runCurrent()
            assertEquals(0, resolved, "playback starting before debounce must cancel warm-up")
        } finally {
            repo.close()
        }
    }
}
