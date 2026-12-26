package dev.yourstream.playback.media3

enum class PlaybackStatus { IDLE, PREPARING, BUFFERING, READY, ENDED, ERROR }

enum class PlaybackErrorKind {
    /** Network down / too slow / Telegram server error. Retrying later can help. */
    NETWORK,
    /** The Telegram file or message is gone or cannot be downloaded. */
    FILE_UNAVAILABLE,
    /** Container or codec not supported on this device. */
    UNSUPPORTED_FORMAT,
    DECODER,
    UNKNOWN,
}

data class PlaybackError(val kind: PlaybackErrorKind, val message: String, val retryable: Boolean, val code: Int? = null)

data class PlaybackState(
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val playWhenReady: Boolean = false,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0,
    /** Null until known. */
    val durationMs: Long? = null,
    val bufferedPositionMs: Long = 0,
    val media: PlayableMedia? = null,
    val error: PlaybackError? = null,
    val videoWidth: Int? = null,
    val videoHeight: Int? = null,
    val seeking: Boolean = false,
    /** Automatic recovery in progress ("retry 2 in 4 s", "switching to another version", "waiting for network"). */
    val recovery: String? = null,
    /** Playback speed (1 = normal). */
    val speed: Float = 1f,
    /** What is being decoded, for the player's quality info. Null until the stream's format is known. */
    val format: StreamFormat? = null,
    /** Audio loudness boost percentage (0..100). */
    val audioBoostPercent: Int = 0,
    /** Parsed container chapters (MKV/MP4), populated asynchronously after READY. */
    val chapters: List<dev.yourstream.playback.stream.Chapter> = emptyList(),
    /** Detected skippable recap, intro, or credits segments derived from [chapters]. */
    val skipSegments: List<dev.yourstream.playback.stream.SkipSegment> = emptyList(),
)

/** Formats of the selected video and audio tracks, as Media3 reports them. */
data class StreamFormat(
    /** MIME type of the video stream ("video/hevc"). */
    val videoMimeType: String? = null,
    val frameRate: Float? = null,
    /** Average or peak bitrate in bits per second, when the container declares it. */
    val videoBitrate: Int? = null,
    /** MIME type of the selected audio stream ("audio/eac3"). */
    val audioMimeType: String? = null,
    val audioChannels: Int? = null,
    val audioSampleRate: Int? = null,
)

/** What the test player shows and the tests assert on. Times are wall-clock milliseconds. */
data class PlaybackMetrics(
    /** prepare() → first READY. */
    val startupMs: Long? = null,
    /** prepare() → first video frame rendered. */
    val firstFrameMs: Long? = null,
    /** Stalls during playback (READY → BUFFERING without a seek) and their total time. */
    val rebufferCount: Int = 0,
    val rebufferMs: Long = 0,
    val seekCount: Int = 0,
    /** seek → READY, per seek. */
    val seekLatenciesMs: List<Long> = emptyList(),
    val retries: Int = 0,
    val peakJavaHeapBytes: Long = 0,
    val peakNativeHeapBytes: Long = 0,
    /** Bytes handed to the player / downloaded from Telegram for this file during this playback. */
    val bytesServed: Long = 0,
    val downloadedBytes: Long = 0,
    val downloadRequests: Int = 0,
    /** Time the loader spent waiting for Telegram data. */
    val dataWaitMs: Long = 0,
) {
    val lastSeekLatencyMs: Long? get() = seekLatenciesMs.lastOrNull()
}

data class PlaybackConfig(
    /** Media3 buffer: keep 15–50 s decoded-ready data in memory, start after 1 s, resume after 2.5 s. */
    val minBufferMs: Int = 15_000,
    val maxBufferMs: Int = 50_000,
    val bufferForPlaybackMs: Int = 1_000,
    val bufferForPlaybackAfterRebufferMs: Int = 2_500,
    /** Hard cap on buffer memory, whatever the bitrate (4K files would otherwise use >100 MB). */
    val targetBufferBytes: Int = 32 * 1024 * 1024,
    val progressSaveIntervalMs: Long = 10_000,
    /** Load retries (stall/network) before the error reaches the player, with exponential backoff. */
    val loadRetries: Int = 5,
    val retryBaseDelayMs: Long = 1_000,
    val retryMaxDelayMs: Long = 8_000,
    /** Retry automatically when Telegram reconnects after a network error. */
    val autoRetryOnReconnect: Boolean = true,
    val maxAutoRetries: Int = 3,
    /** Automatic recovery from playback errors (retries, version switches). Null = off. */
    val recovery: PlaybackRecoveryPolicy? = PlaybackRecoveryPolicy(),
    val metricsSampleIntervalMs: Long = 500,
)
