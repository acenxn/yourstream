package dev.yourstream.playback.media3

import android.media.MediaCodec
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ThrowingRunnable
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import java.io.ByteArrayOutputStream

/**
 * Clean-room Annex-B HEVC HDR10+ dynamic metadata (ITU-T T.35 SEI) stripper.
 * Works around OEM hardware decoders that crash, stall, or mis-tone-map HDR10+ streams.
 */
object HevcHdr10PlusStripper {
    private const val NAL_PREFIX_SEI = 39
    private const val NAL_SUFFIX_SEI = 40
    private const val SEI_USER_DATA_REGISTERED_ITU_T_T35 = 4

    // ITU-T T.35 country code (0xB5 = USA), terminal provider code (0x003C = Samsung),
    // provider oriented code (0x0001), application identifier (0x04 = ST 2094-40 HDR10+).
    private val HDR10_PLUS_PREFIX = byteArrayOf(0xB5.toByte(), 0x00, 0x3C, 0x00, 0x01, 0x04)

    /**
     * Returns a copy of `data[offset until offset + length]` with HDR10+ SEI messages removed,
     * or `null` if no HDR10+ SEI payload was found (zero allocation on the fast path).
     */
    fun strip(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): ByteArray? {
        if (offset < 0 || length < 5 || offset + length > data.size) return null
        val end = offset + length
        val nals = findAnnexBNals(data, offset, end)
        if (nals.isEmpty()) return null

        var modified = false
        var out: ByteArrayOutputStream? = null

        for (i in nals.indices) {
            val nal = nals[i]
            val payloadLen = nal.end - nal.payloadStart
            val replacement: ByteArray? = if (payloadLen >= 3) {
                val nalType = ((data[nal.payloadStart].toInt() and 0xFF) ushr 1) and 0x3F
                if (nalType == NAL_PREFIX_SEI || nalType == NAL_SUFFIX_SEI) {
                    filterSeiNal(data, nal)
                } else {
                    KEEP_ORIGINAL
                }
            } else {
                KEEP_ORIGINAL
            }

            if (replacement !== KEEP_ORIGINAL) {
                if (!modified) {
                    modified = true
                    out = ByteArrayOutputStream(length)
                    // Preserve any prefix bytes before the first start code and all prior NALs verbatim.
                    if (nal.startCodeStart > offset) {
                        out.write(data, offset, nal.startCodeStart - offset)
                    }
                }
                if (replacement != null) out!!.write(replacement)
            } else if (modified) {
                out!!.write(data, nal.startCodeStart, nal.end - nal.startCodeStart)
            }
        }
        return if (modified) out!!.toByteArray() else null
    }

    private val KEEP_ORIGINAL = ByteArray(0)

    private class NalSpan(val startCodeStart: Int, val payloadStart: Int, val end: Int)

    private fun findAnnexBNals(data: ByteArray, start: Int, end: Int): List<NalSpan> {
        val starts = mutableListOf<Pair<Int, Int>>() // (startCodeStart, payloadStart)
        var i = start
        while (i + 2 < end) {
            if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) {
                if (data[i + 2] == 1.toByte()) {
                    starts += i to (i + 3)
                    i += 3
                    continue
                } else if (i + 3 < end && data[i + 2] == 0.toByte() && data[i + 3] == 1.toByte()) {
                    starts += i to (i + 4)
                    i += 4
                    continue
                }
            }
            i++
        }
        if (starts.isEmpty()) return emptyList()
        return List(starts.size) { idx ->
            val (sc, ps) = starts[idx]
            val nalEnd = if (idx + 1 < starts.size) starts[idx + 1].first else end
            NalSpan(sc, ps, nalEnd)
        }
    }

    private class SeiMessage(val type: Int, val payload: ByteArray)

    /**
     * Returns [KEEP_ORIGINAL] when no HDR10+ message is present, `null` when the entire NAL should
     * be dropped, or the rebuilt raw Annex-B NAL bytes when mixed SEI messages survive.
     */
    private fun filterSeiNal(data: ByteArray, nal: NalSpan): ByteArray? {
        val rbsp = removeEmulationPrevention(data, nal.payloadStart + 2, nal.end)
        val kept = mutableListOf<SeiMessage>()
        var droppedAny = false
        var p = 0

        while (p < rbsp.size) {
            if (rbsp[p] == 0x80.toByte()) break
            val (type, afterType) = readFfSum(rbsp, p) ?: return KEEP_ORIGINAL
            val (size, afterSize) = readFfSum(rbsp, afterType) ?: return KEEP_ORIGINAL
            if (size < 0 || afterSize + size > rbsp.size) return KEEP_ORIGINAL
            if (isHdr10PlusSei(type, rbsp, afterSize, size)) {
                droppedAny = true
            } else {
                kept += SeiMessage(type, rbsp.copyOfRange(afterSize, afterSize + size))
            }
            p = afterSize + size
        }

        if (!droppedAny) return KEEP_ORIGINAL
        if (kept.isEmpty()) return null

        val newRbsp = ByteArrayOutputStream()
        for (msg in kept) {
            writeFfSum(newRbsp, msg.type)
            writeFfSum(newRbsp, msg.payload.size)
            newRbsp.write(msg.payload)
        }
        newRbsp.write(0x80) // rbsp_trailing_bits

        val out = ByteArrayOutputStream()
        out.write(data, nal.startCodeStart, nal.payloadStart + 2 - nal.startCodeStart)
        out.write(insertEmulationPrevention(newRbsp.toByteArray()))
        return out.toByteArray()
    }

    private fun isHdr10PlusSei(type: Int, rbsp: ByteArray, offset: Int, size: Int): Boolean {
        if (type != SEI_USER_DATA_REGISTERED_ITU_T_T35 || size < HDR10_PLUS_PREFIX.size) return false
        for (i in HDR10_PLUS_PREFIX.indices) {
            if (rbsp[offset + i] != HDR10_PLUS_PREFIX[i]) return false
        }
        return true
    }

    private fun readFfSum(data: ByteArray, start: Int): Pair<Int, Int>? {
        var sum = 0
        var i = start
        while (i < data.size) {
            val b = data[i++].toInt() and 0xFF
            sum += b
            if (b < 0xFF) return sum to i
        }
        return null
    }

    private fun writeFfSum(out: ByteArrayOutputStream, value: Int) {
        var rem = value
        while (rem >= 0xFF) {
            out.write(0xFF)
            rem -= 0xFF
        }
        out.write(rem)
    }

    private fun removeEmulationPrevention(data: ByteArray, start: Int, end: Int): ByteArray {
        val out = ByteArrayOutputStream(end - start)
        var zeros = 0
        var i = start
        while (i < end) {
            val b = data[i++]
            if (zeros >= 2 && b == 3.toByte()) {
                zeros = 0
                continue
            }
            out.write(b.toInt() and 0xFF)
            zeros = if (b == 0.toByte()) zeros + 1 else 0
        }
        return out.toByteArray()
    }

    private fun insertEmulationPrevention(rbsp: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(rbsp.size + 4)
        var zeros = 0
        for (b in rbsp) {
            val ub = b.toInt() and 0xFF
            if (zeros >= 2 && ub <= 3) {
                out.write(3)
                zeros = 0
            }
            out.write(ub)
            zeros = if (ub == 0) zeros + 1 else 0
        }
        return out.toByteArray()
    }
}

@OptIn(UnstableApi::class)
class Hdr10PlusMaskingCodecAdapter(
    private val delegate: MediaCodecAdapter,
    private val enabled: () -> Boolean,
) : MediaCodecAdapter by delegate {
    override fun <E : Exception> useBuffer(runnable: ThrowingRunnable<E>) {
        delegate.useBuffer(runnable)
    }

    override fun registerOnBufferAvailableListener(
        listener: MediaCodecAdapter.OnBufferAvailableListener,
    ): Boolean = delegate.registerOnBufferAvailableListener(listener)

    override fun queueInputBuffer(index: Int, offset: Int, size: Int, presentationTimeUs: Long, flags: Int) {
        if (enabled() && size > 0 && (flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
            var replacedSize: Int? = null
            runCatching {
                delegate.useBuffer(ThrowingRunnable<RuntimeException> {
                    val buf = delegate.getInputBuffer(index) ?: return@ThrowingRunnable
                    val reader = buf.duplicate()
                    reader.position(offset)
                    reader.limit(offset + size)
                    val raw = ByteArray(size)
                    reader.get(raw)
                    val stripped = HevcHdr10PlusStripper.strip(raw) ?: return@ThrowingRunnable
                    if (stripped.size > size) return@ThrowingRunnable
                    val writer = buf.duplicate()
                    writer.position(offset)
                    writer.limit(offset + size)
                    writer.put(stripped)
                    replacedSize = stripped.size
                })
            }
            val newSize = replacedSize
            if (newSize != null) {
                delegate.queueInputBuffer(index, offset, newSize, presentationTimeUs, flags)
                return
            }
        }
        delegate.queueInputBuffer(index, offset, size, presentationTimeUs, flags)
    }
}

@OptIn(UnstableApi::class)
class Hdr10PlusMaskingCodecAdapterFactory(
    private val delegate: MediaCodecAdapter.Factory,
    private val enabled: () -> Boolean,
) : MediaCodecAdapter.Factory {
    override fun createAdapter(configuration: MediaCodecAdapter.Configuration): MediaCodecAdapter {
        val adapter = delegate.createAdapter(configuration)
        val shouldWrap = enabled() && (
            configuration.codecInfo.mimeType == MimeTypes.VIDEO_H265 ||
                configuration.format.sampleMimeType == MimeTypes.VIDEO_H265 ||
                configuration.format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION
            )
        return if (shouldWrap) Hdr10PlusMaskingCodecAdapter(adapter, enabled) else adapter
    }
}
