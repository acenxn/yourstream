package dev.yourstream.playback.media3

import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CodecRecoveryTest {
    private data class FakeCodec(val name: String, val software: Boolean = false)

    @Test
    fun audioLadderOrdersPcmThenFfmpegThenExcludeThenNull() {
        val state = CodecSessionState()
        val ladder = CodecRecoveryLadder()
        val failure = CodecFailureInfo(
            errorCode = PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            isAudio = true,
            isVideo = false,
            mimeType = MimeTypes.AUDIO_E_AC3,
            failedCodecName = "c2.vendor.eac3.decoder",
            tunnelingActive = false,
        )
        assertEquals(CodecRemedy.FORCE_PCM_AUDIO, ladder.nextStep(failure, state))
        assertTrue(state.forcePcmAudio)
        assertEquals(CodecRemedy.FORCE_FFMPEG_AUDIO, ladder.nextStep(failure, state))
        assertTrue(state.forceFfmpegAudio)
        assertEquals(CodecRemedy.EXCLUDE_CODEC, ladder.nextStep(failure, state))
        assertTrue("c2.vendor.eac3.decoder" in state.excludedCodecs)
        assertNull(ladder.nextStep(failure, state))
    }

    @Test
    fun videoLadderOrdersDolbyVisionTunnelingHdr10PlusExcludeAndSoftware() {
        val state = CodecSessionState()
        val ladder = CodecRecoveryLadder(maxExclusions = 2)
        val failure = CodecFailureInfo(
            errorCode = PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            isAudio = false,
            isVideo = true,
            mimeType = MimeTypes.VIDEO_DOLBY_VISION,
            failedCodecName = "c2.vendor.dv",
            tunnelingActive = true,
        )
        assertEquals(CodecRemedy.FALLBACK_DOLBY_VISION, ladder.nextStep(failure, state))
        assertTrue(state.fallbackDolbyVision)
        assertEquals(CodecRemedy.DISABLE_TUNNELING, ladder.nextStep(failure, state))
        assertTrue(state.disableTunneling)
        assertEquals(CodecRemedy.MASK_HDR10_PLUS, ladder.nextStep(failure, state))
        assertTrue(state.maskHdr10Plus)
        assertEquals(CodecRemedy.EXCLUDE_CODEC, ladder.nextStep(failure, state))
        assertTrue("c2.vendor.dv" in state.excludedCodecs)
        // Second failure with a different codec name gets excluded too (cap = 2).
        assertEquals(CodecRemedy.EXCLUDE_CODEC, ladder.nextStep(failure.copy(failedCodecName = "c2.vendor.hevc"), state))
        assertEquals(CodecRemedy.SOFTWARE_VIDEO, ladder.nextStep(failure.copy(failedCodecName = "c2.vendor.hevc2"), state))
        assertTrue(state.preferSoftwareVideo)
        assertNull(ladder.nextStep(failure.copy(failedCodecName = "c2.vendor.hevc2"), state))
    }

    @Test
    fun selectDecoderCandidatesHandlesDvFallbackFfmpegBypassExclusionsAndSoftwareSort() {
        val dv = listOf(FakeCodec("hw.dv"))
        val hevc = listOf(FakeCodec("hw.hevc", false), FakeCodec("sw.hevc", true))
        val avc = listOf(FakeCodec("hw.avc", false))

        // DV fallback routes to HEVC base layer.
        assertEquals(
            hevc,
            selectDecoderCandidates(
                MimeTypes.VIDEO_DOLBY_VISION, dv, { hevc }, { avc },
                FakeCodec::name, FakeCodec::software,
                forceFfmpegAudio = false, fallbackDolbyVision = true, preferSoftwareVideo = false, excludedCodecs = emptySet(),
            ),
        )
        // Missing DV decoder automatically falls back to HEVC.
        assertEquals(
            hevc,
            selectDecoderCandidates(
                MimeTypes.VIDEO_DOLBY_VISION, emptyList(), { hevc }, { avc },
                FakeCodec::name, FakeCodec::software,
                forceFfmpegAudio = false, fallbackDolbyVision = false, preferSoftwareVideo = false, excludedCodecs = emptySet(),
            ),
        )
        // Prefer software sorts software first and excludes failed codec.
        assertEquals(
            listOf(FakeCodec("sw.hevc", true)),
            selectDecoderCandidates(
                MimeTypes.VIDEO_H265, hevc, { hevc }, { avc },
                FakeCodec::name, FakeCodec::software,
                forceFfmpegAudio = false, fallbackDolbyVision = false, preferSoftwareVideo = true, excludedCodecs = setOf("hw.hevc"),
            ),
        )
        // Missing HEVC falls back to AVC.
        assertEquals(
            avc,
            selectDecoderCandidates(
                MimeTypes.VIDEO_DOLBY_VISION, emptyList(), { emptyList() }, { avc },
                FakeCodec::name, FakeCodec::software,
                forceFfmpegAudio = false, fallbackDolbyVision = false, preferSoftwareVideo = false, excludedCodecs = emptySet(),
            ),
        )
        // FFmpeg audio bypass returns empty platform list.
        assertEquals(
            emptyList(),
            selectDecoderCandidates(
                MimeTypes.AUDIO_E_AC3, listOf(FakeCodec("hw.eac3")), { emptyList() }, { emptyList() },
                FakeCodec::name, FakeCodec::software,
                forceFfmpegAudio = true, fallbackDolbyVision = false, preferSoftwareVideo = false, excludedCodecs = emptySet(),
            ),
        )
    }
}
