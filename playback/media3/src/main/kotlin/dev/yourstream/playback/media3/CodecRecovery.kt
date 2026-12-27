package dev.yourstream.playback.media3

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import java.util.Collections

/** Per-playback decoder workaround flags toggled automatically by [CodecRecoveryLadder]. */
class CodecSessionState {
    @Volatile var forceFfmpegAudio: Boolean = false
    @Volatile var forcePcmAudio: Boolean = false
    @Volatile var fallbackDolbyVision: Boolean = false
    @Volatile var maskHdr10Plus: Boolean = false
    @Volatile var preferSoftwareVideo: Boolean = false
    @Volatile var disableTunneling: Boolean = false
    val excludedCodecs: MutableSet<String> = Collections.synchronizedSet(linkedSetOf())

    fun reset() {
        forceFfmpegAudio = false
        forcePcmAudio = false
        fallbackDolbyVision = false
        maskHdr10Plus = false
        preferSoftwareVideo = false
        disableTunneling = false
        excludedCodecs.clear()
    }
}

enum class CodecRemedy(val label: String) {
    FORCE_PCM_AUDIO("Disabling audio passthrough"),
    FORCE_FFMPEG_AUDIO("Switching to built-in audio decoder"),
    FALLBACK_DOLBY_VISION("Switching Dolby Vision to HDR base layer"),
    DISABLE_TUNNELING("Disabling tunneled playback"),
    MASK_HDR10_PLUS("Stripping HDR10+ metadata"),
    EXCLUDE_CODEC("Switching to another decoder"),
    SOFTWARE_VIDEO("Switching to software video decoder"),
}

data class CodecFailureInfo(
    val errorCode: Int,
    val isAudio: Boolean,
    val isVideo: Boolean,
    val mimeType: String?,
    val failedCodecName: String?,
    val tunnelingActive: Boolean,
)

@OptIn(UnstableApi::class)
fun extractCodecFailure(
    error: PlaybackException,
    currentVideoMime: String?,
    currentAudioMime: String?,
    tunnelingActive: Boolean,
): CodecFailureInfo? {
    val isAudioTrackError = error.errorCode in setOf(
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED,
    )
    val isDecoderError = error.errorCode in setOf(
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
    )
    if (!isAudioTrackError && !isDecoderError) return null

    var mime: String? = null
    var codecName: String? = null
    var c: Throwable? = error.cause
    while (c != null) {
        when (c) {
            is MediaCodecRenderer.DecoderInitializationException -> {
                if (mime == null) mime = c.mimeType
                if (codecName == null) codecName = c.codecInfo?.name
            }
            is MediaCodecDecoderException -> {
                if (codecName == null) codecName = c.codecInfo?.name
            }
        }
        c = c.cause
    }

    val isAudio = isAudioTrackError || mime?.startsWith("audio/") == true || (mime == null && currentAudioMime != null && currentVideoMime == null)
    val isVideo = !isAudio && (mime?.startsWith("video/") == true || currentVideoMime != null || isDecoderError)
    val resolvedMime = mime ?: if (isAudio) currentAudioMime else currentVideoMime
    return CodecFailureInfo(
        errorCode = error.errorCode,
        isAudio = isAudio,
        isVideo = isVideo,
        mimeType = resolvedMime,
        failedCodecName = codecName,
        tunnelingActive = tunnelingActive,
    )
}

/**
 * Clean-room stateful recovery ladder applied before switching versions or giving up.
 * Audio: disable passthrough -> FFmpeg audio -> exclude failing codec.
 * Video: DV base layer -> disable tunneling -> strip HDR10+ SEI -> exclude failing codec -> software video.
 */
class CodecRecoveryLadder(private val maxExclusions: Int = 3) {
    private val tried = mutableSetOf<CodecRemedy>()
    private var excludedCount = 0

    fun reset() {
        tried.clear()
        excludedCount = 0
    }

    fun nextStep(failure: CodecFailureInfo, state: CodecSessionState): CodecRemedy? {
        if (failure.isAudio) {
            if (CodecRemedy.FORCE_PCM_AUDIO !in tried && !state.forcePcmAudio) {
                tried += CodecRemedy.FORCE_PCM_AUDIO
                state.forcePcmAudio = true
                return CodecRemedy.FORCE_PCM_AUDIO
            }
            if (CodecRemedy.FORCE_FFMPEG_AUDIO !in tried && !state.forceFfmpegAudio) {
                tried += CodecRemedy.FORCE_FFMPEG_AUDIO
                state.forceFfmpegAudio = true
                return CodecRemedy.FORCE_FFMPEG_AUDIO
            }
            return tryExclude(failure.failedCodecName, state)
        }

        if (failure.isVideo) {
            val mime = failure.mimeType
            if (mime == MimeTypes.VIDEO_DOLBY_VISION && CodecRemedy.FALLBACK_DOLBY_VISION !in tried && !state.fallbackDolbyVision) {
                tried += CodecRemedy.FALLBACK_DOLBY_VISION
                state.fallbackDolbyVision = true
                return CodecRemedy.FALLBACK_DOLBY_VISION
            }
            if (failure.tunnelingActive && CodecRemedy.DISABLE_TUNNELING !in tried && !state.disableTunneling) {
                tried += CodecRemedy.DISABLE_TUNNELING
                state.disableTunneling = true
                return CodecRemedy.DISABLE_TUNNELING
            }
            if ((mime == MimeTypes.VIDEO_H265 || mime == MimeTypes.VIDEO_DOLBY_VISION) &&
                CodecRemedy.MASK_HDR10_PLUS !in tried && !state.maskHdr10Plus
            ) {
                tried += CodecRemedy.MASK_HDR10_PLUS
                state.maskHdr10Plus = true
                return CodecRemedy.MASK_HDR10_PLUS
            }
            tryExclude(failure.failedCodecName, state)?.let { return it }
            if (CodecRemedy.SOFTWARE_VIDEO !in tried && !state.preferSoftwareVideo) {
                tried += CodecRemedy.SOFTWARE_VIDEO
                state.preferSoftwareVideo = true
                return CodecRemedy.SOFTWARE_VIDEO
            }
        }
        return null
    }

    private fun tryExclude(codecName: String?, state: CodecSessionState): CodecRemedy? {
        if (codecName.isNullOrBlank() || excludedCount >= maxExclusions || codecName in state.excludedCodecs) return null
        state.excludedCodecs += codecName
        excludedCount++
        return CodecRemedy.EXCLUDE_CODEC
    }
}

/** Pure decoder selection and fallback filtering helper (unit-testable without Android MediaCodecInfo). */
fun <T> selectDecoderCandidates(
    mimeType: String,
    raw: List<T>,
    fallbackHevc: () -> List<T>,
    fallbackAvc: () -> List<T>,
    nameOf: (T) -> String,
    isSoftware: (T) -> Boolean,
    forceFfmpegAudio: Boolean,
    fallbackDolbyVision: Boolean,
    preferSoftwareVideo: Boolean,
    excludedCodecs: Set<String>,
): List<T> {
    if (mimeType.startsWith("audio/") && forceFfmpegAudio) return emptyList()

    fun sortVideo(list: List<T>): List<T> =
        if (mimeType.startsWith("video/") && preferSoftwareVideo) {
            list.filter(isSoftware) + list.filterNot(isSoftware)
        } else {
            list
        }

    val filtered = raw.filter { nameOf(it) !in excludedCodecs }
    if (mimeType == MimeTypes.VIDEO_DOLBY_VISION && (fallbackDolbyVision || filtered.isEmpty())) {
        val hevc = fallbackHevc().filter { nameOf(it) !in excludedCodecs }
        if (hevc.isNotEmpty()) return sortVideo(hevc)
        val avc = fallbackAvc().filter { nameOf(it) !in excludedCodecs }
        return sortVideo(avc)
    }
    return sortVideo(filtered)
}

@OptIn(UnstableApi::class)
class AppMediaCodecSelector(
    private val session: CodecSessionState,
    private val delegate: MediaCodecSelector = MediaCodecSelector.DEFAULT,
) : MediaCodecSelector {
    override fun getDecoderInfos(
        mimeType: String,
        requiresSecureDecoder: Boolean,
        requiresTunnelingDecoder: Boolean,
    ): List<MediaCodecInfo> {
        val raw = delegate.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
        return selectDecoderCandidates(
            mimeType = mimeType,
            raw = raw,
            fallbackHevc = { delegate.getDecoderInfos(MimeTypes.VIDEO_H265, requiresSecureDecoder, requiresTunnelingDecoder) },
            fallbackAvc = { delegate.getDecoderInfos(MimeTypes.VIDEO_H264, requiresSecureDecoder, requiresTunnelingDecoder) },
            nameOf = { it.name },
            isSoftware = { it.softwareOnly },
            forceFfmpegAudio = session.forceFfmpegAudio,
            fallbackDolbyVision = PlayerDecoders.dolbyVisionFallback || session.fallbackDolbyVision,
            preferSoftwareVideo = session.preferSoftwareVideo,
            excludedCodecs = session.excludedCodecs.toSet(),
        )
    }
}

@OptIn(UnstableApi::class)
class ControllableAudioSink(
    delegate: AudioSink,
    private val forcePcm: () -> Boolean,
) : ForwardingAudioSink(delegate) {
    override fun supportsFormat(format: Format): Boolean {
        if (forcePcm() && format.sampleMimeType != MimeTypes.AUDIO_RAW) return false
        return super.supportsFormat(format)
    }

    override fun getFormatSupport(format: Format): Int {
        if (forcePcm() && format.sampleMimeType != MimeTypes.AUDIO_RAW) return AudioSink.SINK_FORMAT_UNSUPPORTED
        return super.getFormatSupport(format)
    }

    override fun getFormatOffloadSupport(format: Format): AudioOffloadSupport {
        if (forcePcm() && format.sampleMimeType != MimeTypes.AUDIO_RAW) return AudioOffloadSupport.DEFAULT_UNSUPPORTED
        return super.getFormatOffloadSupport(format)
    }
}
