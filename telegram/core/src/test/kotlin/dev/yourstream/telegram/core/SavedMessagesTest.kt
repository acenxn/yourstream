package dev.yourstream.telegram.core

import dev.yourstream.core.common.AppError
import dev.yourstream.core.common.AppResult
import dev.yourstream.telegram.api.SavedDocument
import dev.yourstream.telegram.core.file.DefaultTelegramFileRepository
import dev.yourstream.telegram.core.saved.DefaultTelegramSavedMessages
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SavedMessagesTest {
    private val client = FakeTelegramClient()
    private val store = DefaultTelegramSavedMessages(client, DefaultTelegramFileRepository(client)).apply {
        uploadDir = Files.createTempDirectory("saved").toFile()
    }

    @Test
    fun replaceKeepsOneTaggedCopyAndLeavesOtherMessagesAlone() = runBlocking {
        client.saved += dev.yourstream.telegram.core.client.TgDocumentMessage(500, 1, 1, "notes.pdf", "my own notes", 10)
        store.replace("#app-sync", "sync.bin", "#app-sync v1", byteArrayOf(1, 2, 3))
        store.replace("#app-sync", "sync.bin", "#app-sync v1", byteArrayOf(4, 5))

        val found = (store.find("#app-sync") as AppResult.Ok).value
        assertEquals(1, found.size, "the older copy was deleted")
        assertContentEquals(byteArrayOf(4, 5), (store.read(found.single()) as AppResult.Ok).value)
        assertEquals(setOf(500L, 2L), client.saved.map { it.messageId }.toSet(), "untagged messages are never touched")
        assertIs<AppResult.Err>(store.read(found.single(), maxBytes = 1), "size limit")
        Unit
    }

    @Test
    fun readCancelsDownloadOnTimeout() = runTest {
        val doc = SavedDocument(messageId = 10, date = 1000, fileId = 55, fileName = "sync.bin", caption = "#app-sync", size = 10)
        val result = store.read(doc, maxBytes = 100)
        assertIs<AppResult.Err>(result)
        assertIs<AppError.Network>(result.error)
        assertTrue("cancelDownloadFile:55" in client.calls, "download must be cancelled on timeout")
    }

    @Test
    fun readRejectsOversizedDownloadedPayloadAndCatchesIoException() = runBlocking {
        val oversizedDir = Files.createTempDirectory("saved-io").toFile()
        val bigFile = File(oversizedDir, "big.bin").apply { writeBytes(ByteArray(50)) }
        val customFiles = object : dev.yourstream.telegram.api.TelegramFileRepository by DefaultTelegramFileRepository(client) {
            var localPath: String? = bigFile.absolutePath
            override fun observeFile(fileId: Int) = kotlinx.coroutines.flow.flowOf(
                FakeTelegramClient.file(fileId).copy(size = 5, isDownloadingCompleted = true, localPath = localPath),
            )
        }
        val localStore = DefaultTelegramSavedMessages(client, customFiles)
        val doc = SavedDocument(messageId = 11, date = 1000, fileId = 56, fileName = "sync.bin", caption = "#app-sync", size = 5)

        val tooLarge = localStore.read(doc, maxBytes = 10)
        assertIs<AppResult.Err>(tooLarge)
        assertIs<AppError.InvalidState>(tooLarge.error)

        // Pointing at a directory triggers IOException on readBytes()
        customFiles.localPath = oversizedDir.absolutePath
        val ioErr = localStore.read(doc, maxBytes = 10_000)
        assertIs<AppResult.Err>(ioErr)
        assertIs<AppError.Unknown>(ioErr.error)
        Unit
    }
}
