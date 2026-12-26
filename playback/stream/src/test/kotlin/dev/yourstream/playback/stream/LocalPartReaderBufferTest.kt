package dev.yourstream.playback.stream

import dev.yourstream.core.common.AppError
import dev.yourstream.core.common.AppResult
import dev.yourstream.telegram.api.TelegramFileRepository
import dev.yourstream.telegram.api.model.TelegramFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class LocalPartReaderBufferTest {
    private object NoOpRepo : TelegramFileRepository {
        override val fileUpdates: Flow<TelegramFile> = emptyFlow()
        override suspend fun getFile(fileId: Int): AppResult<TelegramFile> = AppResult.Err(AppError.NotFound("unused"))
        override suspend fun download(fileId: Int, priority: Int, offset: Long, limit: Long): AppResult<TelegramFile> =
            AppResult.Err(AppError.NotFound("unused"))
        override suspend fun cancelDownload(fileId: Int): AppResult<Unit> = AppResult.Ok(Unit)
        override suspend fun downloadedPrefixSize(fileId: Int, offset: Long): AppResult<Long> = AppResult.Ok(0L)
        override suspend fun readPart(fileId: Int, offset: Long, count: Long): AppResult<ByteArray> =
            AppResult.Err(AppError.NotFound("readPart should not be called"))
        override fun observeFile(fileId: Int): Flow<TelegramFile> = emptyFlow()
        override suspend fun deleteLocalCopy(fileId: Int): AppResult<Unit> = AppResult.Ok(Unit)
    }

    @Test
    fun tinySequentialReadsCoalesceIntoOneDiskRead() = runTest {
        val temp = File.createTempFile("lpr-buf-", ".bin")
        try {
            val content = ByteArray(100_000) { (it % 251).toByte() }
            temp.writeBytes(content)
            val reader = LocalPartReader(1, NoOpRepo, StreamingConfig(directFileReads = true))
            val out = ByteArray(4)
            var pos = 0L
            repeat(500) {
                val n = reader.read(temp.absolutePath, pos, out, 0, 4, availableBytes = (content.size - pos).toInt())
                assertEquals(4, n)
                assertContentEquals(content.copyOfRange(pos.toInt(), pos.toInt() + 4), out)
                pos += 4
            }
            // 500 * 4 = 2000 bytes served from a single 64 KiB read-ahead buffer fill.
            assertEquals(1L, reader.directReads)
            assertEquals(0L, reader.partReads)
            reader.close()
        } finally {
            temp.delete()
        }
    }

    @Test
    fun readAheadNeverExceedsAvailableBytes() = runTest {
        val temp = File.createTempFile("lpr-cap-", ".bin")
        try {
            val content = ByteArray(100_000) { i -> if (i < 16) (i + 1).toByte() else 0x7F.toByte() }
            temp.writeBytes(content)
            val reader = LocalPartReader(1, NoOpRepo, StreamingConfig(directFileReads = true))
            val first = ByteArray(4)
            val n1 = reader.read(temp.absolutePath, 0L, first, 0, 4, availableBytes = 16)
            assertEquals(4, n1)
            assertContentEquals(byteArrayOf(1, 2, 3, 4), first)

            // Remaining 12 confirmed bytes come from the buffer.
            val rest = ByteArray(32)
            val n2 = reader.read(temp.absolutePath, 4L, rest, 0, 32, availableBytes = 12)
            assertEquals(12, n2, "buffer must not serve bytes past confirmed availableBytes=16")
            assertContentEquals(ByteArray(12) { (5 + it).toByte() }, rest.copyOf(12))
            assertEquals(1L, reader.directReads)
            reader.close()
        } finally {
            temp.delete()
        }
    }
}
