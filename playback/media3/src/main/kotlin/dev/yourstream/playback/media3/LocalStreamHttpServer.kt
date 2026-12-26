package dev.yourstream.playback.media3

import dev.yourstream.core.common.Logger
import dev.yourstream.playback.stream.StreamHints
import dev.yourstream.playback.stream.TelegramFileStream
import dev.yourstream.playback.stream.TelegramFileStreamer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Loopback-only (`127.0.0.1`) HTTP Range proxy server allowing external video players to stream
 * single or split Telegram files through [TelegramFileStreamer]. Protected by a random 128-bit
 * per-session URL token and stopped automatically when idle or on sign-out.
 */
@Singleton
class LocalStreamHttpServer internal constructor(
    private val streamer: TelegramFileStreamer,
    private val logger: Logger,
    private val idleTimeoutMs: Long,
) {
    @Inject
    constructor(streamer: TelegramFileStreamer, logger: Logger) : this(streamer, logger, DEFAULT_IDLE_TIMEOUT_MS)

    private data class RegisteredStream(val token: String, val media: PlayableMedia, val createdAtMs: Long)

    private val random = SecureRandom()
    private val streams = ConcurrentHashMap<String, RegisteredStream>()
    private val activeConnections = AtomicInteger(0)
    private val lastActivityMs = AtomicLong(0L)
    private val lock = Any()

    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var serverScope: CoroutineScope? = null
    @Volatile private var acceptJob: Job? = null
    @Volatile private var watchdogJob: Job? = null

    val port: Int get() = serverSocket?.localPort ?: -1

    fun register(media: PlayableMedia): String {
        val localPort = ensureStarted()
        val token = generateToken()
        lastActivityMs.set(System.currentTimeMillis())
        synchronized(lock) {
            while (streams.size >= MAX_REGISTRATIONS) {
                val oldest = streams.values.minByOrNull { it.createdAtMs } ?: break
                streams.remove(oldest.token)
            }
            streams[token] = RegisteredStream(token, media, System.currentTimeMillis())
        }
        val safeName = URLEncoder.encode(media.fileName.ifBlank { "video" }, StandardCharsets.UTF_8.name())
            .replace("+", "%20")
        return "http://127.0.0.1:$localPort/stream/$token/$safeName"
    }

    fun stop() {
        val sock: ServerSocket?
        val scope: CoroutineScope?
        synchronized(lock) {
            sock = serverSocket
            scope = serverScope
            serverSocket = null
            serverScope = null
            acceptJob?.cancel(); acceptJob = null
            watchdogJob?.cancel(); watchdogJob = null
            streams.clear()
        }
        runCatching { sock?.close() }
        scope?.let { it.coroutineContext[Job]?.cancel() }
    }

    private fun ensureStarted(): Int = synchronized(lock) {
        serverSocket?.takeIf { !it.isClosed }?.let { return@synchronized it.localPort }
        val sock = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        serverSocket = sock
        serverScope = scope
        lastActivityMs.set(System.currentTimeMillis())
        acceptJob = scope.launch {
            while (isActive && !sock.isClosed) {
                val client = try {
                    sock.accept()
                } catch (_: Throwable) {
                    break
                }
                launch { handleClient(client) }
            }
        }
        watchdogJob = scope.launch {
            while (isActive && !sock.isClosed) {
                delay(minOf(idleTimeoutMs.coerceAtLeast(50L), 30_000L))
                if (activeConnections.get() == 0 && System.currentTimeMillis() - lastActivityMs.get() >= idleTimeoutMs) {
                    stop()
                    break
                }
            }
        }
        sock.localPort
    }

    private suspend fun handleClient(socket: Socket) {
        activeConnections.incrementAndGet()
        lastActivityMs.set(System.currentTimeMillis())
        try {
            socket.use { client ->
                client.soTimeout = 30_000
                val reader = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII))
                val out = client.getOutputStream()
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(' ')
                if (parts.size < 2) {
                    sendStatus(out, 400, "Bad Request", null)
                    return
                }
                val method = parts[0].uppercase(Locale.ROOT)
                val rawPath = parts[1].substringBefore('?')

                val headers = HashMap<String, String>()
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase(Locale.ROOT)] = line.substring(colon + 1).trim()
                    }
                }

                if (method != "GET" && method != "HEAD") {
                    sendStatus(out, 405, "Method Not Allowed", null)
                    return
                }

                val token = extractToken(rawPath)
                val reg = token?.let { streams[it] }
                if (reg == null) {
                    sendStatus(out, 404, "Not Found", null)
                    return
                }

                val media = reg.media
                val totalSize = media.sizeBytes
                val mime = media.inferredMimeType() ?: "application/octet-stream"
                val rangeHeader = headers["range"]

                if (totalSize <= 0L) {
                    sendStatus(out, 416, "Range Not Satisfiable", "bytes */0")
                    return
                }

                val range = if (rangeHeader != null) {
                    parseByteRange(rangeHeader, totalSize) ?: run {
                        sendStatus(out, 416, "Range Not Satisfiable", "bytes */$totalSize")
                        return
                    }
                } else {
                    0L..(totalSize - 1L)
                }

                val status = if (rangeHeader != null) 206 else 200
                val reason = if (rangeHeader != null) "Partial Content" else "OK"
                val contentLength = range.last - range.first + 1L

                val headerText = buildString {
                    append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    append("Content-Type: ").append(mime).append("\r\n")
                    append("Content-Length: ").append(contentLength).append("\r\n")
                    if (rangeHeader != null) {
                        append("Content-Range: bytes ").append(range.first).append('-').append(range.last).append('/').append(totalSize).append("\r\n")
                    }
                    append("Connection: close\r\n\r\n")
                }
                out.write(headerText.toByteArray(StandardCharsets.US_ASCII))
                out.flush()

                if (method == "GET") {
                    streamRange(media, range.first, contentLength, out)
                    out.flush()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            logger.w(TAG, "local stream client closed: ${t.message}")
        } finally {
            lastActivityMs.set(System.currentTimeMillis())
            activeConnections.decrementAndGet()
        }
    }

    private suspend fun streamRange(media: PlayableMedia, start: Long, length: Long, out: OutputStream) {
        val buf = ByteArray(CHUNK_BYTES)
        var remaining = length
        if (!media.isSplit) {
            val stream = streamer.open(media.fileId, start, StreamHints(media.sizeBytes.takeIf { it > 0 }, media.durationMs))
            stream.use { s ->
                copyFromStream(s, buf, remaining, out)
            }
            return
        }
        val layout = SplitLayout(media.parts.map { it.sizeBytes })
        var (pieceIndex, inPiece) = layout.locate(start)
        while (remaining > 0L && pieceIndex in media.parts.indices) {
            val part = media.parts[pieceIndex]
            val toReadFromPiece = minOf(remaining, part.sizeBytes - inPiece)
            val stream = streamer.open(part.fileId, inPiece, StreamHints(part.sizeBytes, null))
            stream.use { s ->
                copyFromStream(s, buf, toReadFromPiece, out)
            }
            remaining -= toReadFromPiece
            pieceIndex++
            inPiece = 0L
        }
    }

    private suspend fun copyFromStream(stream: TelegramFileStream, buf: ByteArray, length: Long, out: OutputStream) {
        var remaining = length
        while (remaining > 0L) {
            val want = minOf(buf.size.toLong(), remaining).toInt()
            val n = stream.read(buf, 0, want)
            if (n <= 0) break
            out.write(buf, 0, n)
            remaining -= n
            lastActivityMs.set(System.currentTimeMillis())
        }
    }

    private fun sendStatus(out: OutputStream, code: Int, reason: String, contentRange: String?) {
        val resp = buildString {
            append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
            if (contentRange != null) append("Content-Range: ").append(contentRange).append("\r\n")
            append("Content-Length: 0\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(resp.toByteArray(StandardCharsets.US_ASCII))
        out.flush()
    }

    private fun generateToken(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        val hex = CharArray(bytes.size * 2)
        val digits = "0123456789abcdef"
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            hex[i * 2] = digits[v ushr 4]
            hex[i * 2 + 1] = digits[v and 0x0F]
        }
        return String(hex)
    }

    companion object {
        private const val TAG = "LocalStreamHttpServer"
        private const val MAX_REGISTRATIONS = 4
        private const val CHUNK_BYTES = 64 * 1024
        const val DEFAULT_IDLE_TIMEOUT_MS = 10L * 60_000L

        internal fun extractToken(path: String): String? {
            if (!path.startsWith("/stream/")) return null
            val rest = path.removePrefix("/stream/")
            val token = rest.substringBefore('/')
            return token.takeIf { it.length == 32 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
        }

        internal fun parseByteRange(header: String, totalSize: Long): LongRange? {
            if (totalSize <= 0L) return null
            val trimmed = header.trim()
            if (!trimmed.startsWith("bytes=", ignoreCase = true)) return null
            val spec = trimmed.substring(6).substringBefore(',').trim()
            val dash = spec.indexOf('-')
            if (dash < 0) return null
            val startStr = spec.substring(0, dash).trim()
            val endStr = spec.substring(dash + 1).trim()
            return if (startStr.isEmpty()) {
                val suffix = endStr.toLongOrNull() ?: return null
                if (suffix <= 0L) return null
                val start = (totalSize - suffix).coerceAtLeast(0L)
                start..(totalSize - 1L)
            } else {
                val start = startStr.toLongOrNull() ?: return null
                if (start < 0L || start >= totalSize) return null
                val end = if (endStr.isEmpty()) totalSize - 1L else (endStr.toLongOrNull() ?: return null).coerceAtMost(totalSize - 1L)
                if (end < start) return null
                start..end
            }
        }
    }
}
