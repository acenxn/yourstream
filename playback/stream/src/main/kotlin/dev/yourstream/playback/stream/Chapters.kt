package dev.yourstream.playback.stream

import java.nio.charset.StandardCharsets
import java.util.Locale

data class Chapter(
    val title: String,
    val startMs: Long,
    val endMs: Long? = null,
)

enum class SkipKind { RECAP, INTRO, CREDITS }

data class SkipSegment(
    val kind: SkipKind,
    val startMs: Long,
    val endMs: Long,
    val title: String,
)

interface RandomAccessReader {
    val size: Long
    suspend fun readAt(position: Long, buffer: ByteArray, offset: Int = 0, length: Int = buffer.size): Int
}

/**
 * Clean-room bounded container chapter parser supporting Matroska/WebM EBML `Chapters`
 * (including direct and `SeekHead`-referenced tail chapters) and MP4/M4V/MOV Nero `chpl` boxes.
 * Never throws on malformed data and caps total bytes read per invocation.
 */
object ChapterParser {
    private const val MAX_TOTAL_READ_BYTES = 2L * 1024 * 1024
    private const val MAX_SEGMENT_SCAN_BYTES = 512L * 1024
    private const val MAX_MP4_BOX_STEPS = 64
    private const val MAX_ELEMENT_BYTES = 1024 * 1024

    // EBML / Matroska element IDs (with VINT marker bits preserved).
    private const val ID_EBML = 0x1A45DFA3L
    private const val ID_SEGMENT = 0x18538067L
    private const val ID_SEEK_HEAD = 0x114D9B74L
    private const val ID_SEEK = 0x4DBBL
    private const val ID_SEEK_ID = 0x53ABL
    private const val ID_SEEK_POSITION = 0x53ACL
    private const val ID_CLUSTER = 0x1F43B675L
    private const val ID_CHAPTERS = 0x1043A770L
    private const val ID_EDITION_ENTRY = 0x45B9L
    private const val ID_EDITION_FLAG_HIDDEN = 0x45BDL
    private const val ID_EDITION_FLAG_DEFAULT = 0x45DBL
    private const val ID_CHAPTER_ATOM = 0xB6L
    private const val ID_CHAPTER_TIME_START = 0x91L
    private const val ID_CHAPTER_TIME_END = 0x92L
    private const val ID_CHAPTER_FLAG_HIDDEN = 0x98L
    private const val ID_CHAPTER_DISPLAY = 0x80L
    private const val ID_CHAP_STRING = 0x85L
    private const val ID_CHAP_LANGUAGE = 0x437CL

    suspend fun parse(reader: RandomAccessReader, durationMs: Long? = null): List<Chapter> {
        if (reader.size < 16) return emptyList()
        val bounded = BoundedReader(reader, MAX_TOTAL_READ_BYTES)
        val raw = try {
            val probe = ByteArray(16)
            val n = bounded.readFully(0L, probe, 16)
            if (n < 8) return emptyList()
            when {
                isMatroska(probe) -> parseMatroska(bounded)
                isMp4(probe) -> parseMp4(bounded)
                else -> emptyList()
            }
        } catch (_: Throwable) {
            emptyList()
        }
        return normalize(raw, durationMs)
    }

    private fun isMatroska(h: ByteArray): Boolean =
        (h[0].toInt() and 0xFF) == 0x1A &&
            (h[1].toInt() and 0xFF) == 0x45 &&
            (h[2].toInt() and 0xFF) == 0xDF &&
            (h[3].toInt() and 0xFF) == 0xA3

    private fun isMp4(h: ByteArray): Boolean =
        h[4] == 'f'.code.toByte() &&
            h[5] == 't'.code.toByte() &&
            h[6] == 'y'.code.toByte() &&
            h[7] == 'p'.code.toByte()

    private fun normalize(raw: List<Chapter>, durationMs: Long?): List<Chapter> {
        val valid = raw.filter { it.startMs >= 0L }.sortedBy { it.startMs }
        if (valid.isEmpty()) return emptyList()
        return valid.mapIndexed { idx, ch ->
            val title = ch.title.trim().ifEmpty { "Chapter ${idx + 1}" }
            val nextStart = valid.getOrNull(idx + 1)?.startMs
            val resolvedEnd = ch.endMs?.takeIf { it > ch.startMs }
                ?: nextStart?.takeIf { it > ch.startMs }
                ?: durationMs?.takeIf { it > ch.startMs }
            Chapter(title = title, startMs = ch.startMs, endMs = resolvedEnd)
        }
    }

    // ------------------------------------------------------------------ Matroska / WebM

    private suspend fun parseMatroska(reader: BoundedReader): List<Chapter> {
        val headerEl = readEbmlElementHeader(reader, 0L) ?: return emptyList()
        if (headerEl.id != ID_EBML || headerEl.size < 0L) return emptyList()
        val segOffset = headerEl.dataOffset + headerEl.size
        val segEl = readEbmlElementHeader(reader, segOffset) ?: return emptyList()
        if (segEl.id != ID_SEGMENT) return emptyList()
        val segDataStart = segEl.dataOffset
        val segEnd = if (segEl.size >= 0L) minOf(reader.size, segDataStart + segEl.size) else reader.size
        val scanLimit = minOf(segEnd, segDataStart + MAX_SEGMENT_SCAN_BYTES)

        var pos = segDataStart
        var chaptersOffset: Long? = null
        val secondarySeekHeads = mutableListOf<Long>()

        while (pos < scanLimit && !reader.exhausted) {
            val el = readEbmlElementHeader(reader, pos) ?: break
            when (el.id) {
                ID_CHAPTERS -> return parseChaptersElement(reader, el, segEnd)
                ID_CLUSTER -> break
                ID_SEEK_HEAD -> {
                    val seekBytes = readElementBytes(reader, el, segEnd)
                    if (seekBytes != null) {
                        val targets = parseSeekHeadBytes(seekBytes)
                        targets.chaptersOffset?.let { rel ->
                            val abs = segDataStart + rel
                            if (abs in segDataStart until segEnd && chaptersOffset == null) {
                                chaptersOffset = abs
                            }
                        }
                        targets.seekHeadOffsets.forEach { rel ->
                            val abs = segDataStart + rel
                            if (abs in segDataStart until segEnd && abs != pos) {
                                secondarySeekHeads += abs
                            }
                        }
                    }
                }
            }
            if (el.size < 0L) break
            val next = el.dataOffset + el.size
            if (next <= pos || next > segEnd) break
            pos = next
        }

        if (chaptersOffset == null && secondarySeekHeads.isNotEmpty()) {
            // Follow at most one hop to a trailing SeekHead.
            val targetOffset = secondarySeekHeads.first()
            val shEl = readEbmlElementHeader(reader, targetOffset)
            if (shEl != null && shEl.id == ID_SEEK_HEAD) {
                val seekBytes = readElementBytes(reader, shEl, segEnd)
                if (seekBytes != null) {
                    parseSeekHeadBytes(seekBytes).chaptersOffset?.let { rel ->
                        val abs = segDataStart + rel
                        if (abs in segDataStart until segEnd) chaptersOffset = abs
                    }
                }
            }
        }

        val finalOffset = chaptersOffset ?: return emptyList()
        val chEl = readEbmlElementHeader(reader, finalOffset) ?: return emptyList()
        if (chEl.id != ID_CHAPTERS) return emptyList()
        return parseChaptersElement(reader, chEl, segEnd)
    }

    private suspend fun parseChaptersElement(reader: BoundedReader, el: EbmlHeader, segEnd: Long): List<Chapter> {
        val bytes = readElementBytes(reader, el, segEnd) ?: return emptyList()
        return parseChaptersBytes(bytes)
    }

    private class SeekTargets(val chaptersOffset: Long?, val seekHeadOffsets: List<Long>)

    private fun parseSeekHeadBytes(data: ByteArray): SeekTargets {
        var chaptersOffset: Long? = null
        val seekHeads = mutableListOf<Long>()
        var pos = 0
        while (pos < data.size) {
            val el = readEbmlHeader(data, pos, data.size) ?: break
            val childEnd = if (el.size >= 0L) minOf(data.size, el.dataOffset + el.size.toInt()) else data.size
            if (el.id == ID_SEEK && el.dataOffset <= childEnd) {
                var seekId: Long? = null
                var seekPos: Long? = null
                var sp = el.dataOffset
                while (sp < childEnd) {
                    val se = readEbmlHeader(data, sp, childEnd) ?: break
                    val sEnd = if (se.size >= 0L) minOf(childEnd, se.dataOffset + se.size.toInt()) else childEnd
                    when (se.id) {
                        ID_SEEK_ID -> seekId = readBigEndianUnsigned(data, se.dataOffset, sEnd - se.dataOffset)
                        ID_SEEK_POSITION -> seekPos = readBigEndianUnsigned(data, se.dataOffset, sEnd - se.dataOffset)
                    }
                    if (sEnd <= sp) break
                    sp = sEnd
                }
                if (seekId == ID_CHAPTERS && seekPos != null && chaptersOffset == null) {
                    chaptersOffset = seekPos
                } else if (seekId == ID_SEEK_HEAD && seekPos != null) {
                    seekHeads += seekPos
                }
            }
            if (childEnd <= pos) break
            pos = childEnd
        }
        return SeekTargets(chaptersOffset, seekHeads)
    }

    private data class Edition(val isDefault: Boolean, val isHidden: Boolean, val chapters: List<Chapter>)

    private fun parseChaptersBytes(data: ByteArray): List<Chapter> {
        val editions = mutableListOf<Edition>()
        var pos = 0
        while (pos < data.size) {
            val el = readEbmlHeader(data, pos, data.size) ?: break
            val end = if (el.size >= 0L) minOf(data.size, el.dataOffset + el.size.toInt()) else data.size
            if (el.id == ID_EDITION_ENTRY && el.dataOffset <= end) {
                editions += parseEdition(data, el.dataOffset, end)
            }
            if (end <= pos) break
            pos = end
        }
        val visible = editions.filter { !it.isHidden && it.chapters.isNotEmpty() }
        return (visible.firstOrNull { it.isDefault } ?: visible.firstOrNull())?.chapters.orEmpty()
    }

    private fun parseEdition(data: ByteArray, start: Int, end: Int): Edition {
        var isDefault = false
        var isHidden = false
        val chapters = mutableListOf<Chapter>()
        var pos = start
        while (pos < end) {
            val el = readEbmlHeader(data, pos, end) ?: break
            val cEnd = if (el.size >= 0L) minOf(end, el.dataOffset + el.size.toInt()) else end
            when (el.id) {
                ID_EDITION_FLAG_DEFAULT -> isDefault = (readBigEndianUnsigned(data, el.dataOffset, cEnd - el.dataOffset) ?: 0L) != 0L
                ID_EDITION_FLAG_HIDDEN -> isHidden = (readBigEndianUnsigned(data, el.dataOffset, cEnd - el.dataOffset) ?: 0L) != 0L
                ID_CHAPTER_ATOM -> parseChapterAtom(data, el.dataOffset, cEnd)?.let { chapters += it }
            }
            if (cEnd <= pos) break
            pos = cEnd
        }
        return Edition(isDefault, isHidden, chapters)
    }

    private data class DisplayEntry(val title: String, val language: String?)

    private fun parseChapterAtom(data: ByteArray, start: Int, end: Int): Chapter? {
        var timeStartNs: Long? = null
        var timeEndNs: Long? = null
        var hidden = false
        val displays = mutableListOf<DisplayEntry>()
        var pos = start
        while (pos < end) {
            val el = readEbmlHeader(data, pos, end) ?: break
            val cEnd = if (el.size >= 0L) minOf(end, el.dataOffset + el.size.toInt()) else end
            when (el.id) {
                ID_CHAPTER_TIME_START -> timeStartNs = readBigEndianUnsigned(data, el.dataOffset, cEnd - el.dataOffset)
                ID_CHAPTER_TIME_END -> timeEndNs = readBigEndianUnsigned(data, el.dataOffset, cEnd - el.dataOffset)
                ID_CHAPTER_FLAG_HIDDEN -> hidden = (readBigEndianUnsigned(data, el.dataOffset, cEnd - el.dataOffset) ?: 0L) != 0L
                ID_CHAPTER_DISPLAY -> parseDisplay(data, el.dataOffset, cEnd)?.let { displays += it }
            }
            if (cEnd <= pos) break
            pos = cEnd
        }
        if (hidden || timeStartNs == null) return null
        val chosen = displays.firstOrNull { it.language.equals("eng", ignoreCase = true) }
            ?: displays.firstOrNull { it.language.equals("und", ignoreCase = true) }
            ?: displays.firstOrNull()
        val title = chosen?.title.orEmpty()
        return Chapter(
            title = title,
            startMs = timeStartNs / 1_000_000L,
            endMs = timeEndNs?.let { it / 1_000_000L },
        )
    }

    private fun parseDisplay(data: ByteArray, start: Int, end: Int): DisplayEntry? {
        var title: String? = null
        var language: String? = null
        var pos = start
        while (pos < end) {
            val el = readEbmlHeader(data, pos, end) ?: break
            val cEnd = if (el.size >= 0L) minOf(end, el.dataOffset + el.size.toInt()) else end
            when (el.id) {
                ID_CHAP_STRING -> if (cEnd >= el.dataOffset) {
                    title = String(data, el.dataOffset, cEnd - el.dataOffset, StandardCharsets.UTF_8)
                }
                ID_CHAP_LANGUAGE -> if (cEnd >= el.dataOffset) {
                    language = String(data, el.dataOffset, cEnd - el.dataOffset, StandardCharsets.US_ASCII).trim()
                }
            }
            if (cEnd <= pos) break
            pos = cEnd
        }
        return title?.let { DisplayEntry(it, language) }
    }

    private class EbmlHeader(val id: Long, val size: Long, val dataOffset: Long)
    private class EbmlMemHeader(val id: Long, val size: Long, val dataOffset: Int)

    private suspend fun readEbmlElementHeader(reader: BoundedReader, offset: Long): EbmlHeader? {
        val buf = ByteArray(16)
        val n = reader.readFully(offset, buf, minOf(16L, reader.size - offset).toInt())
        if (n < 2) return null
        val parsed = readEbmlHeader(buf, 0, n) ?: return null
        return EbmlHeader(parsed.id, parsed.size, offset + parsed.dataOffset)
    }

    private suspend fun readElementBytes(reader: BoundedReader, el: EbmlHeader, limit: Long): ByteArray? {
        if (el.size <= 0L || el.size > MAX_ELEMENT_BYTES || el.dataOffset + el.size > limit) return null
        val len = el.size.toInt()
        val out = ByteArray(len)
        val read = reader.readFully(el.dataOffset, out, len)
        return if (read == len) out else null
    }

    private fun readEbmlHeader(data: ByteArray, offset: Int, end: Int): EbmlMemHeader? {
        if (offset >= end) return null
        val firstId = data[offset].toInt() and 0xFF
        val idLen = vintLength(firstId, 4) ?: return null
        if (offset + idLen > end) return null
        var id = 0L
        for (i in 0 until idLen) {
            id = (id shl 8) or (data[offset + i].toLong() and 0xFFL)
        }
        val sizePos = offset + idLen
        if (sizePos >= end) return null
        val firstSize = data[sizePos].toInt() and 0xFF
        val sizeLen = vintLength(firstSize, 8) ?: return null
        if (sizePos + sizeLen > end) return null
        val mask = 0xFF ushr sizeLen
        var size = (firstSize and mask).toLong()
        var allOnes = (firstSize and mask) == mask
        for (i in 1 until sizeLen) {
            val b = data[sizePos + i].toInt() and 0xFF
            size = (size shl 8) or b.toLong()
            if (b != 0xFF) allOnes = false
        }
        val resolvedSize = if (allOnes) -1L else size
        return EbmlMemHeader(id, resolvedSize, sizePos + sizeLen)
    }

    private fun vintLength(firstByte: Int, maxLen: Int): Int? {
        if (firstByte == 0) return null
        var mask = 0x80
        for (len in 1..maxLen) {
            if ((firstByte and mask) != 0) return len
            mask = mask ushr 1
        }
        return null
    }

    private fun readBigEndianUnsigned(data: ByteArray, offset: Int, length: Int): Long? {
        if (length !in 1..8 || offset < 0 || offset + length > data.size) return null
        var v = 0L
        for (i in 0 until length) {
            v = (v shl 8) or (data[offset + i].toLong() and 0xFFL)
        }
        return v
    }

    // ------------------------------------------------------------------ MP4 / M4V / MOV

    private suspend fun parseMp4(reader: BoundedReader): List<Chapter> {
        val moov = findBox(reader, 0L, reader.size, "moov") ?: return emptyList()
        val udta = findBox(reader, moov.dataOffset, moov.end, "udta") ?: return emptyList()
        val chpl = findBox(reader, udta.dataOffset, udta.end, "chpl") ?: return emptyList()
        val size = chpl.end - chpl.dataOffset
        if (size < 5 || size > MAX_ELEMENT_BYTES) return emptyList()
        val buf = ByteArray(size.toInt())
        if (reader.readFully(chpl.dataOffset, buf, buf.size) != buf.size) return emptyList()
        return parseChpl(buf)
    }

    private class Mp4Box(val type: String, val dataOffset: Long, val end: Long)

    private suspend fun findBox(reader: BoundedReader, start: Long, end: Long, targetType: String): Mp4Box? {
        var pos = start
        val hdr = ByteArray(16)
        var steps = 0
        while (pos + 8 <= end && steps++ < MAX_MP4_BOX_STEPS && !reader.exhausted) {
            if (reader.readFully(pos, hdr, 8) < 8) return null
            val rawSize = readU32(hdr, 0)
            val type = String(hdr, 4, 4, StandardCharsets.US_ASCII)
            val headerSize: Long
            val boxSize: Long
            when (rawSize) {
                0L -> {
                    headerSize = 8L
                    boxSize = end - pos
                }
                1L -> {
                    if (pos + 16 > end || reader.readFully(pos + 8, hdr, 8) < 8) return null
                    headerSize = 16L
                    boxSize = readU64(hdr, 0)
                }
                else -> {
                    headerSize = 8L
                    boxSize = rawSize
                }
            }
            if (boxSize < headerSize) return null
            val boxEnd = pos + boxSize
            if (boxEnd > end || boxEnd <= pos) return null
            if (type == targetType) return Mp4Box(type, pos + headerSize, boxEnd)
            pos = boxEnd
        }
        return null
    }

    private fun parseChpl(data: ByteArray): List<Chapter> {
        if (data.size < 5) return emptyList()
        val version = data[0].toInt() and 0xFF
        var pos = 4 // version (1) + flags (3)
        if (version >= 1) pos += 4 // reserved
        if (pos >= data.size) return emptyList()
        val count = data[pos++].toInt() and 0xFF
        val out = ArrayList<Chapter>(count)
        for (i in 0 until count) {
            if (pos + 9 > data.size) break
            val start100ns = readU64(data, pos)
            pos += 8
            val titleLen = data[pos++].toInt() and 0xFF
            if (pos + titleLen > data.size) break
            val title = String(data, pos, titleLen, StandardCharsets.UTF_8)
            pos += titleLen
            if (start100ns >= 0L) {
                out += Chapter(title = title, startMs = start100ns / 10_000L)
            }
        }
        return out
    }

    private fun readU32(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFF) shl 24) or
            ((b[off + 1].toLong() and 0xFF) shl 16) or
            ((b[off + 2].toLong() and 0xFF) shl 8) or
            (b[off + 3].toLong() and 0xFF)

    private fun readU64(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFF) shl 56) or
            ((b[off + 1].toLong() and 0xFF) shl 48) or
            ((b[off + 2].toLong() and 0xFF) shl 40) or
            ((b[off + 3].toLong() and 0xFF) shl 32) or
            ((b[off + 4].toLong() and 0xFF) shl 24) or
            ((b[off + 5].toLong() and 0xFF) shl 16) or
            ((b[off + 6].toLong() and 0xFF) shl 8) or
            (b[off + 7].toLong() and 0xFF)

    private class BoundedReader(private val delegate: RandomAccessReader, private val maxBytes: Long) {
        val size: Long get() = delegate.size
        private var readSoFar = 0L
        val exhausted: Boolean get() = readSoFar >= maxBytes

        suspend fun readFully(position: Long, buffer: ByteArray, length: Int): Int {
            if (length <= 0 || position < 0L || position >= size) return 0
            val capped = minOf(length.toLong(), size - position, maxBytes - readSoFar).toInt()
            if (capped <= 0) return 0
            var total = 0
            while (total < capped) {
                val n = delegate.readAt(position + total, buffer, total, capped - total)
                if (n <= 0) break
                total += n
                readSoFar += n
            }
            return total
        }
    }
}

/** Classifies normalized chapter titles into skippable recap, intro, or credits segments. */
object SkipDetector {
    private val NON_ALNUM = Regex("[^a-z0-9 ]+")
    private val MULTI_SPACE = Regex("\\s+")

    private val RECAP_PHRASES = setOf("recap", "previously", "previously on", "last time", "summary")
    private val INTRO_PHRASES = setOf(
        "intro", "introduction", "opening", "op", "opening credits", "opening theme",
        "main title", "main titles", "title sequence", "theme song", "op theme",
    )
    private val CREDITS_PHRASES = setOf(
        "credits", "end credits", "closing credits", "ending", "ed", "outro",
        "ending theme", "closing", "ed theme", "end titles",
    )

    fun detect(chapters: List<Chapter>, durationMs: Long?): List<SkipSegment> {
        if (chapters.isEmpty()) return emptyList()
        return chapters.mapNotNull { ch ->
            val endMs = ch.endMs ?: return@mapNotNull null
            val lengthMs = endMs - ch.startMs
            if (lengthMs <= 0L) return@mapNotNull null
            val norm = ch.title.trim().lowercase(Locale.ROOT)
                .replace(NON_ALNUM, " ")
                .replace(MULTI_SPACE, " ")
                .trim()
            if (norm.isEmpty()) return@mapNotNull null

            val kind = classify(norm, ch.startMs, lengthMs, durationMs) ?: return@mapNotNull null
            SkipSegment(kind = kind, startMs = ch.startMs, endMs = endMs, title = ch.title)
        }
    }

    private fun classify(norm: String, startMs: Long, lengthMs: Long, durationMs: Long?): SkipKind? = when {
        matches(norm, RECAP_PHRASES) &&
            lengthMs in 5_000L..300_000L &&
            (durationMs == null || durationMs <= 0L || startMs <= durationMs / 4 || startMs <= 600_000L) -> SkipKind.RECAP
        matches(norm, INTRO_PHRASES) &&
            lengthMs in 5_000L..300_000L &&
            (durationMs == null || durationMs <= 0L || startMs <= durationMs * 2 / 5 || startMs <= 900_000L) -> SkipKind.INTRO
        matches(norm, CREDITS_PHRASES) &&
            lengthMs in 5_000L..900_000L &&
            (durationMs == null || durationMs <= 0L || startMs >= durationMs / 2) -> SkipKind.CREDITS
        else -> null
    }

    private fun matches(norm: String, phrases: Set<String>): Boolean {
        if (norm in phrases) return true
        val padded = " $norm "
        return phrases.any { phrase ->
            phrase.length >= 4 && padded.contains(" $phrase ")
        }
    }
}
