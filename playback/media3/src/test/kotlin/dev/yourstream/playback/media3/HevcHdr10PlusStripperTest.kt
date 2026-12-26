package dev.yourstream.playback.media3

import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HevcHdr10PlusStripperTest {
    private val prefixSeiHeader = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x4E, 0x01) // nal_unit_type = 39
    private val vclNal = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x02, 0x01, 0xAA.toByte(), 0xBB.toByte()) // nal_unit_type = 1
    private val hdr10PlusPayload = byteArrayOf(0xB5.toByte(), 0x00, 0x3C, 0x00, 0x01, 0x04, 0x11, 0x22)
    private val masteringDisplayPayload = byteArrayOf(0x01, 0x02, 0x03, 0x04)
    private val nonHdrT35Payload = byteArrayOf(0xB5.toByte(), 0x00, 0x31, 0x47, 0x41, 0x39, 0x34) // ATSC A/53 captions

    private fun buildSeiNal(vararg msgs: Pair<Int, ByteArray>): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write(prefixSeiHeader)
        for ((type, payload) in msgs) {
            out.write(type)
            out.write(payload.size)
            // Insert emulation prevention byte for 00 00 00..03 sequences.
            var zeros = 0
            for (b in payload) {
                val ub = b.toInt() and 0xFF
                if (zeros >= 2 && ub <= 3) {
                    out.write(3)
                    zeros = 0
                }
                out.write(ub)
                zeros = if (ub == 0) zeros + 1 else 0
            }
        }
        out.write(0x80)
        return out.toByteArray()
    }

    @Test
    fun nonSeiStreamReturnsNullWithoutAllocation() {
        assertNull(HevcHdr10PlusStripper.strip(vclNal))
    }

    @Test
    fun pureHdr10PlusSeiNalIsDroppedCompletely() {
        val input = buildSeiNal(4 to hdr10PlusPayload) + vclNal
        val stripped = HevcHdr10PlusStripper.strip(input)
        assertNotNull(stripped)
        assertContentEquals(vclNal, stripped)
    }

    @Test
    fun mixedSeiNalPreservesMasteringDisplayWhileStrippingHdr10Plus() {
        val input = buildSeiNal(137 to masteringDisplayPayload, 4 to hdr10PlusPayload) + vclNal
        val stripped = HevcHdr10PlusStripper.strip(input)
        assertNotNull(stripped)
        val expected = buildSeiNal(137 to masteringDisplayPayload) + vclNal
        assertContentEquals(expected, stripped)
    }

    @Test
    fun nonHdr10PlusT35SeiIsPreserved() {
        val input = buildSeiNal(4 to nonHdrT35Payload) + vclNal
        assertNull(HevcHdr10PlusStripper.strip(input))
    }

    @Test
    fun handlesEmulationPreventionBytesInsideHdr10PlusPayload() {
        val payloadWithZeros = byteArrayOf(0xB5.toByte(), 0x00, 0x3C, 0x00, 0x01, 0x04, 0x00, 0x00, 0x01, 0x00, 0x00, 0x02)
        val input = buildSeiNal(4 to payloadWithZeros) + vclNal
        val stripped = HevcHdr10PlusStripper.strip(input)
        assertNotNull(stripped)
        assertContentEquals(vclNal, stripped)
        assertTrue(stripped.size < input.size)
    }
}
