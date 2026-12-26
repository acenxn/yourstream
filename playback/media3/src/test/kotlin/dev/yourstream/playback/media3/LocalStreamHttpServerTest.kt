package dev.yourstream.playback.media3

import dev.yourstream.core.common.NoOpLogger
import dev.yourstream.playback.stream.TelegramFileStreamer
import dev.yourstream.playback.testing.SimulatedTelegramFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Test
import java.io.File
import java.net.Socket
import java.net.URI
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LocalStreamHttpServerTest {
    private val workDir: File = Files.createTempDirectory("http-srv-test-").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val repo = SimulatedTelegramFiles(workDir)
    private val streamer = TelegramFileStreamer(repo, scope)
    private val server = LocalStreamHttpServer(streamer, NoOpLogger)

    @After
    fun tearDown() {
        server.stop()
        scope.cancel()
        repo.close()
        workDir.deleteRecursively()
    }

    private data class HttpResp(val statusLine: String, val headers: Map<String, String>, val body: ByteArray)

    private fun sendRaw(url: String, method: String = "GET", extraHeaders: Map<String, String> = emptyMap()): HttpResp {
        val u = URI(url)
        Socket(u.host, u.port).use { sock ->
            sock.soTimeout = 5_000
            val out = sock.getOutputStream()
            val req = buildString {
                append("$method ${u.rawPath} HTTP/1.1\r\n")
                append("Host: ${u.host}:${u.port}\r\n")
                extraHeaders.forEach { (k, v) -> append("$k: $v\r\n") }
                append("\r\n")
            }
            out.write(req.toByteArray(StandardCharsets.US_ASCII))
            out.flush()
            val raw = sock.getInputStream().readBytes()
            val sep = findHeaderEnd(raw)
            val headerLines = String(raw, 0, sep, StandardCharsets.US_ASCII).split("\r\n")
            val headers = headerLines.drop(1).mapNotNull { line ->
                val c = line.indexOf(':')
                if (c > 0) line.substring(0, c).trim().lowercase() to line.substring(c + 1).trim() else null
            }.toMap()
            return HttpResp(headerLines.first(), headers, raw.copyOfRange(sep + 4, raw.size))
        }
    }

    private fun findHeaderEnd(b: ByteArray): Int {
        for (i in 0..b.size - 4) {
            if (b[i] == '\r'.code.toByte() && b[i + 1] == '\n'.code.toByte() && b[i + 2] == '\r'.code.toByte() && b[i + 3] == '\n'.code.toByte()) {
                return i
            }
        }
        error("no header end")
    }

    @Test
    fun servesFullHeadRangeInvalidTokenAndErrors() {
        val data = ByteArray(1000) { (it % 251).toByte() }
        val src = File(workDir, "movie.mkv").apply { writeBytes(data) }
        repo.addFile(id = 1, source = src, alreadyDownloaded = true)
        val media = PlayableMedia(
            title = "Movie", fileName = "movie.mkv", fileId = 1, remoteUniqueId = "u1",
            sizeBytes = data.size.toLong(), durationMs = 10_000L, mimeType = null,
            width = 1920, height = 1080, alreadyDownloaded = true,
        )
        val url = server.register(media)
        assertTrue(url.startsWith("http://127.0.0.1:"))

        val full = sendRaw(url)
        assertTrue(full.statusLine.contains("200 OK"))
        assertEquals("video/x-matroska", full.headers["content-type"])
        assertEquals("bytes", full.headers["accept-ranges"])
        assertContentEquals(data, full.body)

        val head = sendRaw(url, method = "HEAD")
        assertTrue(head.statusLine.contains("200 OK"))
        assertEquals("1000", head.headers["content-length"])
        assertEquals(0, head.body.size)

        val partial = sendRaw(url, extraHeaders = mapOf("Range" to "bytes=100-199"))
        assertTrue(partial.statusLine.contains("206 Partial Content"))
        assertEquals("bytes 100-199/1000", partial.headers["content-range"])
        assertContentEquals(data.copyOfRange(100, 200), partial.body)

        val openEnd = sendRaw(url, extraHeaders = mapOf("Range" to "bytes=950-"))
        assertTrue(openEnd.statusLine.contains("206 Partial Content"))
        assertEquals("bytes 950-999/1000", openEnd.headers["content-range"])
        assertContentEquals(data.copyOfRange(950, 1000), openEnd.body)

        val suffix = sendRaw(url, extraHeaders = mapOf("Range" to "bytes=-50"))
        assertTrue(suffix.statusLine.contains("206 Partial Content"))
        assertEquals("bytes 950-999/1000", suffix.headers["content-range"])
        assertContentEquals(data.copyOfRange(950, 1000), suffix.body)

        val badRange = sendRaw(url, extraHeaders = mapOf("Range" to "bytes=1000-1200"))
        assertTrue(badRange.statusLine.contains("416"))

        val post = sendRaw(url, method = "POST")
        assertTrue(post.statusLine.contains("405"))

        val badTokenUrl = "http://127.0.0.1:${server.port}/stream/${"0".repeat(32)}/movie.mkv"
        val notFound = sendRaw(badTokenUrl)
        assertTrue(notFound.statusLine.contains("404"))
    }

    @Test
    fun servesRangeAcrossSplitPieces() {
        val p1 = ByteArray(400) { (it % 127).toByte() }
        val p2 = ByteArray(600) { (128 + it % 100).toByte() }
        val combined = p1 + p2
        val f1 = File(workDir, "split.mp4.001").apply { writeBytes(p1) }
        val f2 = File(workDir, "split.mp4.002").apply { writeBytes(p2) }
        repo.addFile(id = 10, source = f1, alreadyDownloaded = true)
        repo.addFile(id = 11, source = f2, alreadyDownloaded = true)
        val media = PlayableMedia(
            title = "Split", fileName = "split.mp4", fileId = 10, remoteUniqueId = "sp1",
            sizeBytes = combined.size.toLong(), durationMs = 20_000L, mimeType = "video/mp4",
            width = 1920, height = 1080, alreadyDownloaded = true,
            parts = listOf(StreamPart(10, 400L, "sp1"), StreamPart(11, 600L, "sp2")),
        )
        val url = server.register(media)
        val crossing = sendRaw(url, extraHeaders = mapOf("Range" to "bytes=350-449"))
        assertTrue(crossing.statusLine.contains("206 Partial Content"))
        assertEquals("bytes 350-449/1000", crossing.headers["content-range"])
        assertContentEquals(combined.copyOfRange(350, 450), crossing.body)
    }
}
