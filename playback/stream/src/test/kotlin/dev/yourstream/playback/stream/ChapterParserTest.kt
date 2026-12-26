package dev.yourstream.playback.stream

import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChapterParserTest {
    private class ByteArrayReader(private val bytes: ByteArray) : RandomAccessReader {
        override val size: Long get() = bytes.size.toLong()
        override suspend fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
            if (position < 0L || position >= bytes.size) return -1
            val n = minOf(length, bytes.size - position.toInt())
            System.arraycopy(bytes, position.toInt(), buffer, offset, n)
            return n
        }
    }

    // ------------------------------------------------------------------ EBML builders

    private fun ebmlId(id: Int): ByteArray = when {
        id <= 0xFF -> byteArrayOf(id.toByte())
        id <= 0xFFFF -> byteArrayOf((id ushr 8).toByte(), id.toByte())
        id <= 0xFFFFFF -> byteArrayOf((id ushr 16).toByte(), (id ushr 8).toByte(), id.toByte())
        else -> byteArrayOf((id ushr 24).toByte(), (id ushr 16).toByte(), (id ushr 8).toByte(), id.toByte())
    }

    private fun ebmlSize(size: Int): ByteArray = when {
        size < 0x7F -> byteArrayOf((0x80 or size).toByte())
        size < 0x3FFF -> byteArrayOf((0x40 or (size ushr 8)).toByte(), (size and 0xFF).toByte())
        else -> byteArrayOf(
            (0x20 or (size ushr 16)).toByte(),
            ((size ushr 8) and 0xFF).toByte(),
            (size and 0xFF).toByte(),
        )
    }

    private fun ebmlEl(id: Int, payload: ByteArray): ByteArray =
        ByteArrayOutputStream().apply {
            write(ebmlId(id))
            write(ebmlSize(payload.size))
            write(payload)
        }.toByteArray()

    private fun ebmlUint(v: Long): ByteArray {
        if (v == 0L) return byteArrayOf(0)
        val out = mutableListOf<Byte>()
        var x = v
        while (x > 0L) {
            out.add(0, (x and 0xFF).toByte())
            x = x ushr 8
        }
        return out.toByteArray()
    }

    private fun chapterAtom(title: String, startMs: Long, endMs: Long? = null, lang: String = "eng"): ByteArray {
        val display = ebmlEl(
            0x80,
            ebmlEl(0x85, title.toByteArray(StandardCharsets.UTF_8)) +
                ebmlEl(0x437C, lang.toByteArray(StandardCharsets.US_ASCII)),
        )
        return ebmlEl(
            0xB6,
            ebmlEl(0x91, ebmlUint(startMs * 1_000_000L)) +
                (endMs?.let { ebmlEl(0x92, ebmlUint(it * 1_000_000L)) } ?: ByteArray(0)) +
                display,
        )
    }

    private fun concat(vararg parts: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        parts.forEach(::write)
    }.toByteArray()

    private fun mkvHeader(): ByteArray = ebmlEl(0x1A45DFA3, ebmlEl(0x4286, byteArrayOf(1)))

    // ------------------------------------------------------------------ MP4 builders

    private fun box(type: String, payload: ByteArray): ByteArray {
        val size = 8 + payload.size
        return ByteArrayOutputStream().apply {
            write((size ushr 24) and 0xFF)
            write((size ushr 16) and 0xFF)
            write((size ushr 8) and 0xFF)
            write(size and 0xFF)
            write(type.toByteArray(StandardCharsets.US_ASCII))
            write(payload)
        }.toByteArray()
    }

    private fun chpl(version: Int, entries: List<Pair<Long, String>>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(version)
        out.write(byteArrayOf(0, 0, 0)) // flags
        if (version >= 1) out.write(byteArrayOf(0, 0, 0, 0)) // reserved
        out.write(entries.size)
        for ((startMs, title) in entries) {
            val t = startMs * 10_000L
            for (shift in 56 downTo 0 step 8) out.write(((t ushr shift) and 0xFF).toInt())
            val titleBytes = title.toByteArray(StandardCharsets.UTF_8)
            out.write(titleBytes.size)
            out.write(titleBytes)
        }
        return out.toByteArray()
    }

    @Test
    fun parsesMkvDirectChapters() = runTest {
        val chaptersEl = ebmlEl(
            0x1043A770,
            ebmlEl(
                0x45B9,
                concat(
                    ebmlEl(0x45DB, byteArrayOf(1)),
                    chapterAtom("Recap", 0L, 60_000L),
                    chapterAtom("Opening", 60_000L, 150_000L),
                    chapterAtom("Part A", 150_000L),
                ),
            ),
        )
        val seg = ebmlEl(0x18538067, chaptersEl)
        val file = concat(mkvHeader(), seg)

        val parsed = ChapterParser.parse(ByteArrayReader(file), durationMs = 1_400_000L)
        assertEquals(
            listOf(
                Chapter("Recap", 0L, 60_000L),
                Chapter("Opening", 60_000L, 150_000L),
                Chapter("Part A", 150_000L, 1_400_000L),
            ),
            parsed,
        )
    }

    @Test
    fun parsesMkvTailChaptersViaSeekHead() = runTest {
        val chaptersEl = ebmlEl(
            0x1043A770,
            ebmlEl(
                0x45B9,
                concat(
                    chapterAtom("Intro", 0L, 90_000L),
                    chapterAtom("Ending", 1_200_000L, 1_290_000L),
                ),
            ),
        )
        val filler = ByteArray(256)
        // Build placeholder SeekHead to compute exact segment-relative offset of Chapters.
        fun buildSeekHead(chapOffset: Long): ByteArray = ebmlEl(
            0x114D9B74,
            ebmlEl(
                0x4DBB,
                ebmlEl(0x53AB, byteArrayOf(0x10, 0x43, 0xA7.toByte(), 0x70)) +
                    ebmlEl(0x53AC, byteArrayOf((chapOffset ushr 8).toByte(), (chapOffset and 0xFF).toByte())),
            ),
        )
        val seekSize = buildSeekHead(0x0100L).size
        val cluster = ebmlEl(0x1F43B675, filler)
        val chaptersOffset = (seekSize + cluster.size).toLong()
        val seekHead = buildSeekHead(chaptersOffset)
        val seg = ebmlEl(0x18538067, concat(seekHead, cluster, chaptersEl))
        val file = concat(mkvHeader(), seg)

        val parsed = ChapterParser.parse(ByteArrayReader(file), durationMs = 1_300_000L)
        assertEquals(2, parsed.size)
        assertEquals("Intro", parsed[0].title)
        assertEquals(0L, parsed[0].startMs)
        assertEquals("Ending", parsed[1].title)
        assertEquals(1_200_000L, parsed[1].startMs)
    }

    @Test
    fun parsesMp4ChplV0AndV1() = runTest {
        val entries = listOf(0L to "Prologue", 45_000L to "Intro", 135_000L to "Episode", 1_200_000L to "Credits")
        for (version in listOf(0, 1)) {
            val mp4 = concat(
                box("ftyp", "isom\u0000\u0000\u0002\u0000isom".toByteArray(StandardCharsets.US_ASCII)),
                box("mdat", ByteArray(64)),
                box("moov", box("udta", box("chpl", chpl(version, entries)))),
            )
            val parsed = ChapterParser.parse(ByteArrayReader(mp4), durationMs = 1_320_000L)
            assertEquals(4, parsed.size, "version=$version")
            assertEquals("Intro", parsed[1].title)
            assertEquals(45_000L, parsed[1].startMs)
            assertEquals(135_000L, parsed[1].endMs)
            assertEquals("Credits", parsed[3].title)
            assertEquals(1_320_000L, parsed[3].endMs)
        }
    }

    @Test
    fun skipDetectorClassifiesValidSegmentsAndRejectsFalsePositives() {
        val duration = 1_500_000L // 25 min
        val chapters = listOf(
            Chapter("Recap", 0L, 45_000L),
            Chapter("Opening Credits", 45_000L, 135_000L),
            Chapter("Introduction to Quantum Theory", 135_000L, 700_000L), // too long (9+ min)
            Chapter("Ending", 200_000L, 260_000L), // too early for credits (< 50%)
            Chapter("Flash", 10_000L, 12_000L), // too short (< 5 s)
            Chapter("End Credits", 1_350_000L, 1_470_000L),
        )
        val segments = SkipDetector.detect(chapters, duration)
        assertEquals(
            listOf(
                SkipSegment(SkipKind.RECAP, 0L, 45_000L, "Recap"),
                SkipSegment(SkipKind.INTRO, 45_000L, 135_000L, "Opening Credits"),
                SkipSegment(SkipKind.CREDITS, 1_350_000L, 1_470_000L, "End Credits"),
            ),
            segments,
        )
        assertTrue(SkipDetector.detect(emptyList(), duration).isEmpty())
    }
}
