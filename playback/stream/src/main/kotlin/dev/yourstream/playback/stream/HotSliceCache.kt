package dev.yourstream.playback.stream

/**
 * Bounded, thread-safe in-memory LRU cache for hot head/tail slices of Telegram files
 * populated by stream warm-up. Eliminates TDLib/disk round trips during initial probing
 * and trailer index reads.
 */
class HotSliceCache(
    val maxTotalBytes: Long = 8L * 1024 * 1024,
    val maxSliceBytes: Int = 2 * 1024 * 1024,
) {
    private data class SliceKey(val fileId: Int, val offset: Long)
    private class SliceEntry(val key: SliceKey, val data: ByteArray) {
        val end: Long get() = key.offset + data.size
    }

    private val entries = LinkedHashMap<SliceKey, SliceEntry>(16, 0.75f, true)
    private val byFile = HashMap<Int, MutableList<SliceEntry>>()
    private var totalBytes = 0L

    val sizeBytes: Long get() = synchronized(this) { totalBytes }

    fun put(fileId: Int, offset: Long, data: ByteArray) {
        if (offset < 0L || data.isEmpty() || data.size > maxSliceBytes || data.size.toLong() > maxTotalBytes) return
        val key = SliceKey(fileId, offset)
        val copy = data.copyOf()
        synchronized(this) {
            removeEntryLocked(key)
            val iter = entries.entries.iterator()
            while (totalBytes + copy.size > maxTotalBytes && iter.hasNext()) {
                val oldest = iter.next().value
                iter.remove()
                totalBytes -= oldest.data.size
                removeFromFileIndexLocked(oldest)
            }
            val entry = SliceEntry(key, copy)
            entries[key] = entry
            byFile.getOrPut(fileId) { mutableListOf() }.add(entry)
            totalBytes += copy.size
        }
    }

    /**
     * Copies up to [length] cached bytes starting at [position] for [fileId] into [dest]
     * at [destOffset]. Returns the number of bytes copied, or 0 on a cache miss.
     */
    fun read(fileId: Int, position: Long, dest: ByteArray, destOffset: Int, length: Int): Int {
        if (length <= 0 || position < 0L) return 0
        synchronized(this) {
            val list = byFile[fileId] ?: return 0
            var best: SliceEntry? = null
            var bestAvail = 0L
            for (i in list.indices) {
                val entry = list[i]
                if (position >= entry.key.offset && position < entry.end) {
                    val avail = entry.end - position
                    if (avail > bestAvail) {
                        best = entry
                        bestAvail = avail
                    }
                }
            }
            val hit = best ?: return 0
            // Touch LRU order.
            entries[hit.key]
            val srcOffset = (position - hit.key.offset).toInt()
            val n = minOf(length, hit.data.size - srcOffset)
            System.arraycopy(hit.data, srcOffset, dest, destOffset, n)
            return n
        }
    }

    fun clearFile(fileId: Int) {
        synchronized(this) {
            val list = byFile.remove(fileId) ?: return
            for (i in list.indices) {
                val entry = list[i]
                if (entries.remove(entry.key) != null) {
                    totalBytes -= entry.data.size
                }
            }
        }
    }

    fun clearAll() {
        synchronized(this) {
            entries.clear()
            byFile.clear()
            totalBytes = 0L
        }
    }

    private fun removeEntryLocked(key: SliceKey) {
        val prev = entries.remove(key) ?: return
        totalBytes -= prev.data.size
        removeFromFileIndexLocked(prev)
    }

    private fun removeFromFileIndexLocked(entry: SliceEntry) {
        val list = byFile[entry.key.fileId] ?: return
        list.remove(entry)
        if (list.isEmpty()) byFile.remove(entry.key.fileId)
    }
}
