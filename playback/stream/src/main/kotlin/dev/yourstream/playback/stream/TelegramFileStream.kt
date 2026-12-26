package dev.yourstream.playback.stream

import kotlinx.coroutines.CancellationException
import java.io.Closeable

/**
 * A positioned, forward-reading view of a Telegram file that works while the file is being
 * downloaded. Seeking = closing and opening a new stream at the new position (what Media3 does);
 * the shared download window then moves to the new position.
 *
 * Suspending and cancellable: cancelling the caller (or interrupting a thread blocked in
 * `runBlocking`) aborts a wait immediately. Used by one reader at a time.
 */
class TelegramFileStream internal constructor(
    private val session: TelegramFileStreamer.FileSession,
    startPosition: Long,
) : Closeable {
    val fileId: Int get() = session.fileId

    /** Total size in bytes, or -1 when Telegram does not know it. */
    val size: Long get() = session.size

    var position: Long = startPosition
        private set

    /** Exclusive end of the bytes known to be on the device from [position]. */
    private var availableEnd = startPosition
    private val reader = LocalPartReader(session.fileId, session.repository, session.streamingConfig)
    private var closed = false
    private val openedAt = session.clock.nanos()

    /** Nanoseconds from open to the first byte (null until then): startup / seek latency of this stream. */
    var timeToFirstByteNanos: Long? = null
        private set

    /**
     * Reads up to [length] bytes into [buffer]. Returns the number read (> 0), or -1 at the end of
     * the file. Suspends while the data is being downloaded.
     */
    suspend fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        check(!closed) { "stream closed" }
        if (length == 0) return 0
        val size = size
        if (size >= 0 && position >= size) return -1
        val cached = session.hotSliceCache?.read(session.fileId, position, buffer, offset, length) ?: 0
        if (cached > 0) {
            if (timeToFirstByteNanos == null) timeToFirstByteNanos = session.clock.nanos() - openedAt
            position += cached
            session.bytesServed.addAndGet(cached.toLong())
            session.served.add(position - cached, cached.toLong())
            try {
                session.maintainWindow(position, maxOf(availableEnd, position))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort window maintenance.
            }
            return cached
        }
        if (position >= availableEnd) {
            val available = session.awaitData(position)
            if (available <= 0) return -1
            availableEnd = position + available
        }
        val availableBytes = minOf(Int.MAX_VALUE.toLong(), availableEnd - position).toInt()
        val n = minOf(length, availableBytes)
        val read = reader.read(session.file.localPath, position, buffer, offset, n, availableBytes)
        if (timeToFirstByteNanos == null) timeToFirstByteNanos = session.clock.nanos() - openedAt
        position += read
        session.bytesServed.addAndGet(read.toLong())
        session.served.add(position - read, read.toLong())
        // Keep the download window ahead of where the reader is now.
        try {
            session.maintainWindow(position, availableEnd)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Post-read window maintenance is best-effort: bytes were already read and position advanced.
        }
        return read
    }

    /**
     * Starts downloading from [position] without waiting for the bytes: used to fetch the start
     * of a split file's next piece while the current piece is still being read.
     */
    suspend fun prefetch() {
        check(!closed) { "stream closed" }
        session.maintainWindow(position, availableEnd)
    }

    /** Fills [buffer] completely unless the file ends first. Returns the bytes read. */
    suspend fun readFully(buffer: ByteArray, offset: Int = 0, length: Int = buffer.size): Int {
        var total = 0
        while (total < length) {
            val n = read(buffer, offset + total, length - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    override fun close() {
        if (closed) return
        closed = true
        session.directReads.addAndGet(reader.directReads)
        session.partReads.addAndGet(reader.partReads)
        reader.close()
        if (session.openStreams.decrementAndGet() == 0 && session.releasePending.get()) {
            session.onLastStreamClosed()
        }
    }
}
