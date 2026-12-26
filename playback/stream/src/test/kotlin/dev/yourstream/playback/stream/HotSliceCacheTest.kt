package dev.yourstream.playback.stream

import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class HotSliceCacheTest {
    @Test
    fun putAndReadSubrange() {
        val cache = HotSliceCache(maxTotalBytes = 1024, maxSliceBytes = 512)
        val data = ByteArray(100) { it.toByte() }
        cache.put(fileId = 7, offset = 200L, data = data)
        assertEquals(100L, cache.sizeBytes)

        val out = ByteArray(20)
        val n = cache.read(fileId = 7, position = 210L, dest = out, destOffset = 0, length = 20)
        assertEquals(20, n)
        assertContentEquals(ByteArray(20) { (10 + it).toByte() }, out)

        // Read past end clips cleanly.
        val tail = ByteArray(30)
        val tn = cache.read(fileId = 7, position = 290L, dest = tail, destOffset = 0, length = 30)
        assertEquals(10, tn)
        assertContentEquals(ByteArray(10) { (90 + it).toByte() }, tail.copyOf(10))

        // Misses return 0.
        assertEquals(0, cache.read(fileId = 7, position = 199L, dest = out, destOffset = 0, length = 10))
        assertEquals(0, cache.read(fileId = 8, position = 210L, dest = out, destOffset = 0, length = 10))
    }

    @Test
    fun lruEvictionAndDeduplication() {
        val cache = HotSliceCache(maxTotalBytes = 100, maxSliceBytes = 60)
        val a = ByteArray(40) { 1 }
        val b = ByteArray(40) { 2 }
        val c = ByteArray(40) { 3 }
        cache.put(1, 0L, a)
        cache.put(2, 0L, b)
        assertEquals(80L, cache.sizeBytes)

        // Touch file 1 so file 2 becomes LRU.
        val buf = ByteArray(4)
        assertEquals(4, cache.read(1, 0L, buf, 0, 4))

        // Inserting c evicts file 2.
        cache.put(3, 0L, c)
        assertEquals(80L, cache.sizeBytes)
        assertEquals(4, cache.read(1, 0L, buf, 0, 4))
        assertEquals(0, cache.read(2, 0L, buf, 0, 4))
        assertEquals(4, cache.read(3, 0L, buf, 0, 4))

        // Replacing same (fileId, offset) deduplicates.
        val a2 = ByteArray(30) { 9 }
        cache.put(1, 0L, a2)
        assertEquals(70L, cache.sizeBytes)
        assertEquals(4, cache.read(1, 0L, buf, 0, 4))
        assertEquals(9.toByte(), buf[0])
    }

    @Test
    fun clearFileAndClearAll() {
        val cache = HotSliceCache(maxTotalBytes = 1024, maxSliceBytes = 512)
        cache.put(1, 0L, ByteArray(10) { 1 })
        cache.put(1, 500L, ByteArray(20) { 2 })
        cache.put(2, 0L, ByteArray(30) { 3 })
        assertEquals(60L, cache.sizeBytes)

        cache.clearFile(1)
        assertEquals(30L, cache.sizeBytes)
        assertEquals(0, cache.read(1, 0L, ByteArray(4), 0, 4))

        cache.clearAll()
        assertEquals(0L, cache.sizeBytes)
        assertEquals(0, cache.read(2, 0L, ByteArray(4), 0, 4))
    }

    @Test
    fun oversizedAndInvalidSlicesAreIgnored() {
        val cache = HotSliceCache(maxTotalBytes = 100, maxSliceBytes = 50)
        cache.put(1, 0L, ByteArray(0))
        cache.put(1, -1L, ByteArray(10))
        cache.put(1, 0L, ByteArray(51))
        assertEquals(0L, cache.sizeBytes)
    }
}
