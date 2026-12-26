package dev.yourstream.playback.media3

import android.content.Context
import android.os.Debug
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.MediaSource
import dev.yourstream.core.common.AppResult
import dev.yourstream.library.api.PlaybackTarget
import dev.yourstream.playback.adaptive.AdaptiveStreaming
import dev.yourstream.playback.tracks.AnalyzedTrack
import dev.yourstream.playback.tracks.FileContext
import dev.yourstream.playback.tracks.PreferenceScope
import dev.yourstream.playback.tracks.TrackScope
import dev.yourstream.playback.tracks.TrackSelection
import dev.yourstream.playback.tracks.TrackSession
import dev.yourstream.playback.tracks.TrackType
import dev.yourstream.playback.adaptive.PlaybackPhase
import dev.yourstream.playback.adaptive.PlaybackSample
import dev.yourstream.playback.adaptive.SeekManager
import dev.yourstream.playback.adaptive.SeekTarget
import dev.yourstream.playback.stream.TelegramFileStreamer
import dev.yourstream.playback.stream.TelegramStreamException
import dev.yourstream.playback.stream.Ticker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Creates the ExoPlayer (tests substitute a Robolectric-friendly one). */
@OptIn(UnstableApi::class)
fun interface PlayerFactory {
    fun create(context: Context, mediaSourceFactory: MediaSource.Factory, loadControl: LoadControl): ExoPlayer
}

@OptIn(UnstableApi::class)
object DefaultPlayerFactory : PlayerFactory {
    override fun create(context: Context, mediaSourceFactory: MediaSource.Factory, loadControl: LoadControl): ExoPlayer =
        create(context, mediaSourceFactory, loadControl, CodecSessionState())

    fun create(context: Context, mediaSourceFactory: MediaSource.Factory, loadControl: LoadControl, codecState: CodecSessionState): ExoPlayer =
        ExoPlayer.Builder(context, playerRenderers(context, codecState))
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setVideoChangeFrameRateStrategy(frameRateStrategy())
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(30_000)
            .setHandleAudioBecomingNoisy(true)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .build()
}

/**
 * Plays Telegram media with ExoPlayer and turns its callbacks into one observable
 * [PlaybackState] plus [PlaybackMetrics].
 *
 *   resolve (library → Telegram file) → MediaItem(tgfile://…) → TelegramMediaSourceFactory
 *   → ProgressiveMediaSource → TelegramMediaDataSource → TelegramFileStreamer → Telegram
 *
 * Must be used from the main thread (ExoPlayer's application looper). [release] when done:
 * it stops the Telegram download of the file and lets the stream cache trim.
 */
@OptIn(UnstableApi::class)
class TelegramPlaybackController(
    context: Context,
    private val streamer: TelegramFileStreamer,
    private val resolver: MediaSourceResolver? = null,
    private val config: PlaybackConfig = PlaybackConfig(),
    private val progressSink: PlaybackProgressSink? = null,
    networkAvailable: Flow<Boolean>? = null,
    private val ticker: Ticker = Ticker.System,
    playerFactory: PlayerFactory = DefaultPlayerFactory,
    /** For work that must outlive the controller (cancelling the download, saving progress). */
    private val backgroundScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    /**
     * Phase 8 adaptive streaming (buffer manager, network monitor, seek manager, prefetch), built
     * with the controller's scope. Null = Phase 7 fixed buffering.
     */
    adaptive: ((CoroutineScope) -> AdaptivePlayback)? = null,
    /** Phase 9: preference-based audio/subtitle selection, remembered choices, external subtitles. */
    private val trackSupport: TrackSupport? = null,
    /** Optional warm-up coordinator cancelled/handed off when playback begins. */
    private val warmup: StreamWarmup? = null,
) {
    private val appContext: Context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** The adaptive parts in use, if any (for the test player's diagnostics). */
    val adaptive: AdaptivePlayback? = adaptive?.invoke(scope)

    val mediaSourceFactory = TelegramMediaSourceFactory.withDefaults(
        streamer, context, TelegramLoadErrorHandlingPolicy(config.loadRetries, config.retryBaseDelayMs, config.retryMaxDelayMs),
    )
    val loadControl: LoadControl = this.adaptive?.let { a -> AdaptiveLoadControl({ a.streaming.policy }) } ?: DefaultLoadControl.Builder()
        .setBufferDurationsMs(config.minBufferMs, config.maxBufferMs, config.bufferForPlaybackMs, config.bufferForPlaybackAfterRebufferMs)
        .setTargetBufferBytes(config.targetBufferBytes)
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()

    private val codecState = CodecSessionState()
    private val codecLadder = CodecRecoveryLadder()
    private val managedRenderers = playerFactory === DefaultPlayerFactory
    private val audioBooster = AudioBooster()

    /** The underlying player, for a PlayerView in the test player. */
    val player: ExoPlayer = if (managedRenderers) {
        DefaultPlayerFactory.create(context, mediaSourceFactory, loadControl, codecState)
    } else {
        playerFactory.create(context, mediaSourceFactory, loadControl)
    }

    private var chapterJob: Job? = null
    private var chaptersLoadedFor: PlayableMedia? = null
    private var chapters: List<dev.yourstream.playback.stream.Chapter> = emptyList()
    private var skipSegments: List<dev.yourstream.playback.stream.SkipSegment> = emptyList()

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _metrics = MutableStateFlow(PlaybackMetrics())
    val metrics: StateFlow<PlaybackMetrics> = _metrics.asStateFlow()

    private data class OpenRequest(
        val target: PlaybackTarget,
        val mediaId: Long?,
        val startPositionMs: Long?,
        val playWhenReady: Boolean,
    )

    private var media: PlayableMedia? = null
    private var lastTarget: OpenRequest? = null
    private var prepareStartNanos: Long? = null
    private var everReady = false
    private var pendingSeekStartNanos: Long? = null
    private var rebufferStartNanos: Long? = null
    private var autoRetries = 0
    private var recoveryRetries = 0
    private var versionSwitches = 0
    private val failedMediaIds = mutableSetOf<Long>()
    private var recovery: String? = null
    private var recoveryJob: Job? = null
    private var networkUp: Boolean? = null
    /** Errors and the recovery chosen for them, newest last (diagnostics). */
    private val _recoveryLog = MutableStateFlow<List<String>>(emptyList())
    val recoveryLog: StateFlow<List<String>> = _recoveryLog.asStateFlow()
    private var lastProgressSaveNanos = 0L
    private val progressSaveMutex = Mutex()
    private var lastProgressSaveJob: Job? = null
    private var released = false
    private var samplerJob: Job? = null

    private val seekManager: SeekManager? = this.adaptive?.let { a ->
        SeekManager(
            target = object : SeekTarget {
                override fun applySeek(positionMs: Long) = rawSeek(positionMs)
                override fun setFastSeek(enabled: Boolean) = setFastSeeking(enabled)
            },
            scope = scope,
            clock = { System.nanoTime() / 1_000_000 },
            governor = a.streaming.governor,
            onFocus = { media?.takeIf { !it.isLocal }?.let { streamer.focus(it.activeFileId).size } ?: 0 },
        )
    }
    private var trackSession: TrackSession? = null
    private var tracksJob: Job? = null
    private var tracksKey: String? = null
    private var mappedTracks: Media3Tracks.Mapped? = null
    private val _tracks = MutableStateFlow(TrackState())
    /** Detected tracks and the current choice with its reason (for a track menu / diagnostics). */
    val tracks: StateFlow<TrackState> = _tracks.asStateFlow()

    private var droppedFrames = 0L
    private var droppedAtLastSample = 0L
    private var lastSampleNanos = 0L
    private var fastSeekByPolicy = false
    private var scrubbing = false

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val now = ticker.nanos()
            when (playbackState) {
                Player.STATE_READY -> {
                    if (!everReady) {
                        everReady = true
                        prepareStartNanos?.let { start -> updateMetrics { it.copy(startupMs = ms(now - start)) } }
                    }
                    completeSeek(now)
                    rebufferStartNanos?.let { start ->
                        rebufferStartNanos = null
                        updateMetrics { it.copy(rebufferMs = it.rebufferMs + ms(now - start)) }
                    }
                    autoRetries = 0
                    recoveryRetries = 0
                    recovery = null
                    audioBooster.attach(player.audioSessionId)
                    val m = media
                    if (m != null && chapterJob == null && chaptersLoadedFor !== m) {
                        loadChapters(m)
                    }
                }
                Player.STATE_BUFFERING -> if (everReady && pendingSeekStartNanos == null && rebufferStartNanos == null) {
                    rebufferStartNanos = now
                    updateMetrics { it.copy(rebufferCount = it.rebufferCount + 1) }
                }
                Player.STATE_ENDED -> {
                    samplerJob?.cancel()
                    saveProgress(force = true)
                }
                Player.STATE_IDLE -> Unit
            }
            publish()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) saveProgress(force = true)
            else if (!released && media != null) startSampler() // leave the slow idle tick (or restart after ended) at once
            publish()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = publish()

        override fun onPlayerError(error: PlaybackException) {
            samplerJob?.cancel()
            pendingSeekStartNanos = null
            rebufferStartNanos = null
            recover(error, error.toPlaybackError())
            publish()
        }

        override fun onRenderedFirstFrame() {
            val start = prepareStartNanos ?: return
            if (_metrics.value.firstFrameMs == null) updateMetrics { it.copy(firstFrameMs = ms(ticker.nanos() - start)) }
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            // Seeks issued through the player directly (e.g. PlayerView controls) are measured too.
            if (reason == Player.DISCONTINUITY_REASON_SEEK && pendingSeekStartNanos == null) startSeek()
            publish()
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) = publish()
        override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) = publish()
        override fun onAudioSessionIdChanged(audioSessionId: Int) = audioBooster.attach(audioSessionId)

        override fun onTracksChanged(tracks: androidx.media3.common.Tracks) = handleTracks(tracks)
    }

    init {
        player.addListener(listener)
        player.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onDroppedVideoFrames(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, count: Int, elapsedMs: Long) {
                droppedFrames += count
            }
        })
        networkAvailable?.let { flow ->
            scope.launch {
                flow.distinctUntilChanged().collect { available ->
                    networkUp = available
                    val error = _state.value.error
                    if (available && config.autoRetryOnReconnect && error?.retryable == true && autoRetries < config.maxAutoRetries) {
                        autoRetries++
                        retry()
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ commands

    /** Resolves a library title and starts it. Availability problems come back as errors, without touching the player. */
    suspend fun open(target: PlaybackTarget, mediaId: Long? = null, startPositionMs: Long? = null, playWhenReady: Boolean = true): AppResult<PlayableMedia> {
        resetRecovery()
        lastTarget = OpenRequest(target, mediaId, startPositionMs, playWhenReady)
        val r = (resolver ?: error("no resolver")).resolve(target, mediaId)
        when (r) {
            // Returns what actually plays (with sideloaded subtitles and track context), not the bare resolution.
            is AppResult.Ok -> return AppResult.Ok(prepareTracks(r.value).also { play(it, startPositionMs, playWhenReady) })
            is AppResult.Err -> {
                val previous = this.media
                if (previous != null) {
                    player.stop()
                    player.clearMediaItems()
                    if (!previous.isLocal) releaseFile(previous)
                    this.media = null
                }
                _state.value = _state.value.copy(
                    status = PlaybackStatus.ERROR,
                    media = null,
                    error = PlaybackError(PlaybackErrorKind.FILE_UNAVAILABLE, r.error.message, retryable = r.error !is dev.yourstream.core.common.AppError.NotFound),
                )
            }
        }
        return r
    }

    fun play(media: PlayableMedia, startPositionMs: Long? = null, playWhenReady: Boolean = true) {
        check(!released) { "released" }
        val previous = this.media
        if (previous != null && !previous.isLocal && previous.fileIds != media.fileIds) releaseFile(previous)
        this.media = media
        if (media.target != lastTarget?.target) lastTarget = null
        codecState.reset()
        codecLadder.reset()
        chapterJob?.cancel(); chapterJob = null
        chaptersLoadedFor = null; chapters = emptyList(); skipSegments = emptyList()
        if (!media.isLocal) warmup?.onPlaybackStarting(media.fileIds.toSet())
        runCatching { player.setVideoChangeFrameRateStrategy(frameRateStrategy()) }
        tracksJob?.cancel(); tracksJob = null
        trackSession = trackSupport?.let { TrackSession(it.store, trackScopeOf(media), media.trackContext ?: FileContext(fileName = media.fileName)) }
        tracksKey = null; mappedTracks = null; _tracks.value = TrackState()
        this.adaptive?.let { a ->
            if (!media.isLocal) a.prefetch?.onPlaying(media.fileId)
            a.prefetch?.reset()
            a.next?.current = media
        }
        everReady = false
        pendingSeekStartNanos = null
        rebufferStartNanos = null
        _metrics.value = PlaybackMetrics()
        prepareStartNanos = ticker.nanos()
        Media3Tracks.resetOverrides(player)
        player.setMediaItem(media.mediaItem(), startPositionMs ?: 0L)
        player.playWhenReady = playWhenReady
        player.prepare()
        startSampler()
        publish()
    }

    // ------------------------------------------------------------------ tracks

    /**
     * Before play: external subtitle files (the user's Telegram subtitle files for this title),
     * file context for language detection, and ExoPlayer's initial language preferences.
     */
    private suspend fun prepareTracks(media: PlayableMedia): PlayableMedia {
        val t = trackSupport ?: return media
        Media3Tracks.presetLanguages(player, t.store.preferences())
        val context = runCatching { t.context?.context(media) }.getOrNull()
        val subtitles = media.target?.let { target -> runCatching { t.subtitles?.load(target, media.mediaId) }.getOrNull() }.orEmpty()
        return media.copy(subtitles = media.subtitles + subtitles, trackContext = context ?: media.trackContext)
    }

    private fun trackScopeOf(media: PlayableMedia): TrackScope? = media.target?.let {
        if (it.episodeId != null) TrackScope(it.itemId, PreferenceScope.SERIES) else TrackScope(it.itemId, PreferenceScope.MOVIE)
    }

    /** New track list from the player: detect languages, select by preference / memory, apply. Once per distinct list. */
    private fun handleTracks(t: androidx.media3.common.Tracks) {
        val session = trackSession ?: return
        val m = media ?: return
        val mapped = Media3Tracks.candidates(t, m.subtitles)
        if (mapped.candidates.isEmpty()) return
        mappedTracks = mapped
        val key = mapped.candidates.joinToString { it.id + "/" + it.supported }
        if (key == tracksKey) return
        tracksKey = key
        tracksJob?.cancel()
        tracksJob = scope.launch {
            val selection = session.onTracks(mapped.candidates)
            if (released || media !== m || trackSession !== session) return@launch
            Media3Tracks.apply(player, mapped, selection)
            publishTracks(session)
            trackSupport?.onAnalyzed?.let { cb -> backgroundScope.launch { runCatching { cb(m, session.tracks) } } }
        }
    }

    /** User picks an audio track: applied now and remembered for the movie / the whole series. */
    fun selectAudio(trackId: String) {
        val session = trackSession ?: return
        val mapped = mappedTracks ?: return
        scope.launch {
            session.userSelectedAudio(trackId) ?: return@launch
            if (released || trackSession !== session) return@launch
            val sel = session.selection ?: return@launch
            Media3Tracks.apply(player, mapped, sel)
            publishTracks(session)
        }
    }

    /** User picks a subtitle track, or null for off: applied and remembered. */
    fun selectSubtitle(trackId: String?) {
        val session = trackSession ?: return
        val mapped = mappedTracks ?: return
        scope.launch {
            if (trackId != null && session.userSelectedSubtitle(trackId) == null) return@launch
            if (trackId == null) session.userSelectedSubtitle(null)
            if (released || trackSession !== session) return@launch
            val sel = session.selection ?: return@launch
            Media3Tracks.apply(player, mapped, sel)
            publishTracks(session)
        }
    }

    private fun publishTracks(session: TrackSession) {
        _tracks.value = TrackState(
            audio = session.tracks.filter { it.track.type == TrackType.AUDIO },
            subtitles = session.tracks.filter { it.track.type == TrackType.SUBTITLE },
            selection = session.selection,
        )
    }

    fun resume() { player.play() }
    fun pause() { player.pause() }
    fun togglePlayPause() { if (player.playWhenReady) pause() else resume() }

    /** Playback speed, e.g. 0.5–2. Kept across retries and version switches (same player). */
    fun setSpeed(speed: Float) {
        player.setPlaybackSpeed(speed.coerceIn(0.25f, 4f))
        publish()
    }

    /** User seek. With adaptive streaming, bursts are coalesced and background transfers make way (SeekManager). */
    fun seekTo(positionMs: Long) {
        seekManager?.seekTo(positionMs) ?: rawSeek(positionMs)
    }

    /** Seek-bar drag start / end: key-frame previews at a bounded rate, then one exact seek. */
    fun beginScrub() { scrubbing = true; seekManager?.beginScrub() ?: setFastSeeking(true) }

    fun endScrub(positionMs: Long) {
        scrubbing = false
        seekManager?.endScrub(positionMs) ?: run { setFastSeeking(false); rawSeek(positionMs) }
    }

    private fun rawSeek(positionMs: Long) {
        startSeek()
        player.seekTo(positionMs.coerceAtLeast(0))
        publish()
    }

    fun seekBy(deltaMs: Long) = seekTo(player.currentPosition + deltaMs)

    /**
     * Fast seeking jumps to the nearest key frame instead of decoding up to the exact position:
     * less data and decoding per seek (scrubbing); exact seeking is the default.
     */
    fun setFastSeeking(enabled: Boolean) = player.setSeekParameters(if (enabled) SeekParameters.CLOSEST_SYNC else SeekParameters.EXACT)

    private fun resetRecovery() {
        recoveryJob?.cancel(); recoveryJob = null
        recoveryRetries = 0; versionSwitches = 0; failedMediaIds.clear(); recovery = null
    }

    /** Applies [CodecRecoveryLadder] (when using default renderers) then [PlaybackConfig.recovery]. */
    private fun recover(exception: PlaybackException, error: PlaybackError) {
        val policy = config.recovery ?: return
        val m = media ?: return
        if (managedRenderers) {
            val failure = extractCodecFailure(
                exception,
                player.videoFormat?.sampleMimeType,
                player.audioFormat?.sampleMimeType,
                player.isTunnelingEnabled,
            )
            val remedy = failure?.let { codecLadder.nextStep(it, codecState) }
            if (remedy != null) {
                if (remedy == CodecRemedy.FORCE_PCM_AUDIO) {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setAudioOffloadPreferences(androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.DEFAULT)
                        .build()
                }
                if (remedy == CodecRemedy.DISABLE_TUNNELING) {
                    (player.trackSelector as? androidx.media3.exoplayer.trackselection.DefaultTrackSelector)?.let { ts ->
                        ts.parameters = ts.parameters.buildUpon().setTunnelingEnabled(false).build()
                    }
                }
                recovery = remedy.label
                _recoveryLog.value = (_recoveryLog.value + "${error.kind}: ${error.message.take(120)} → $remedy").takeLast(20)
                val position = player.currentPosition.coerceAtLeast(0)
                val playWhenReady = player.playWhenReady
                recoveryJob?.cancel()
                recoveryJob = scope.launch(Dispatchers.Main) {
                    if (released) return@launch
                    updateMetrics { it.copy(retries = it.retries + 1) }
                    player.setMediaItem(m.mediaItem(), position)
                    player.playWhenReady = playWhenReady
                    player.prepare()
                    startSampler()
                    publish()
                }
                return
            }
        }
        val canSwitch = resolver != null && m.target != null && m.mediaId != null
        val action = policy.decide(error, recoveryRetries, versionSwitches, networkUp, canSwitch)
        _recoveryLog.value = (_recoveryLog.value + "${error.kind}: ${error.message.take(120)} → $action").takeLast(20)
        recoveryJob?.cancel()
        when (action) {
            is RecoveryAction.Retry -> {
                recoveryRetries = action.attempt
                recovery = "retry ${action.attempt} in ${action.delayMs / 1000} s"
                recoveryJob = scope.launch(Dispatchers.Main) { delay(action.delayMs); if (!released) retry() }
            }
            RecoveryAction.WaitForNetwork -> recovery = "waiting for network"
            RecoveryAction.SwitchVersion -> {
                versionSwitches++
                recoveryRetries = 0
                m.mediaId?.let { failedMediaIds += it }
                recovery = "switching to another version"
                val position = player.currentPosition.coerceAtLeast(0)
                val playWhenReady = player.playWhenReady
                // Posted, never run inside the player's own error callback.
                recoveryJob = scope.launch(Dispatchers.Main) {
                    when (val r = resolver!!.resolveExcluding(m.target!!, failedMediaIds)) {
                        is AppResult.Ok -> if (!released) {
                            updateMetrics { it.copy(retries = it.retries + 1) }
                            val switches = versionSwitches; val failed = failedMediaIds.toSet()
                            play(prepareTracks(r.value), position, playWhenReady)
                            versionSwitches = switches; failedMediaIds += failed
                            recoveryRetries = 0
                            recovery = "switched to ${r.value.fileName}"
                            publish()
                        }
                        is AppResult.Err -> { recovery = null; _recoveryLog.value = _recoveryLog.value + "no other version: ${r.error.message}"; publish() }
                    }
                }
            }
            is RecoveryAction.GiveUp -> recovery = null
        }
    }

    /** Optional dialogue/volume boost (0..+100%, mapped safely to LoudnessEnhancer gain). */
    fun setAudioBoost(percent: Int) {
        audioBooster.setBoost(percent)
        publish()
    }

    /** Re-prepares after an error; playback continues from the current position. */
    fun retry() {
        if (player.playerError == null && _state.value.status != PlaybackStatus.ERROR) return
        val m = media
        if (m != null) {
            updateMetrics { it.copy(retries = it.retries + 1) }
            if (player.currentMediaItem == null) play(m) else {
                player.prepare()
                startSampler()
            }
            publish()
            return
        }
        val req = lastTarget ?: return
        if (resolver == null) return
        val nextRetries = _metrics.value.retries + 1
        updateMetrics { it.copy(retries = nextRetries) }
        scope.launch {
            if (!released) {
                val res = open(req.target, req.mediaId, req.startPositionMs, req.playWhenReady)
                if (res is AppResult.Ok) updateMetrics { it.copy(retries = maxOf(it.retries, nextRetries)) }
            }
        }
    }

    /** Stops playback and the Telegram download of the current file. */
    fun stop() {
        saveProgress(force = true)
        player.stop()
        media?.let(::releaseFile)
        samplerJob?.cancel()
        publish()
    }

    fun release() {
        if (released) return
        this.adaptive?.prefetch?.cancel(backgroundScope)
        saveProgress(force = true)
        released = true
        chapterJob?.cancel(); chapterJob = null
        audioBooster.release()
        player.removeListener(listener)
        player.release()
        media?.let(::releaseFile)
        scope.cancel()
    }

    private fun loadChapters(m: PlayableMedia) {
        chaptersLoadedFor = m
        val durationMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: m.durationMs
        chapterJob = scope.launch(Dispatchers.IO) {
            val parsed = runCatching {
                val reader = chapterReader(m) ?: return@runCatching emptyList()
                dev.yourstream.playback.stream.ChapterParser.parse(reader, durationMs)
            }.getOrDefault(emptyList())
            val skips = dev.yourstream.playback.stream.SkipDetector.detect(parsed, durationMs)
            launch(Dispatchers.Main) {
                chapterJob = null
                if (!released && media === m) {
                    chapters = parsed
                    skipSegments = skips
                    publish()
                }
            }
        }
    }

    private fun chapterReader(m: PlayableMedia): dev.yourstream.playback.stream.RandomAccessReader? {
        if (m.isLocal) {
            val uri = android.net.Uri.parse(m.localUri ?: return null)
            return object : dev.yourstream.playback.stream.RandomAccessReader {
                override val size: Long = m.sizeBytes
                override suspend fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                    return appContext.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                        java.io.FileInputStream(pfd.fileDescriptor).channel.use { ch ->
                            if (position >= ch.size()) return@use -1
                            ch.read(java.nio.ByteBuffer.wrap(buffer, offset, length), position)
                        }
                    } ?: -1
                }
            }
        }
        if (m.sizeBytes <= 0L) return null
        if (m.isSplit) {
            val layout = SplitLayout(m.parts.map { it.sizeBytes })
            return object : dev.yourstream.playback.stream.RandomAccessReader {
                override val size: Long = layout.total
                override suspend fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                    if (position < 0L || position >= layout.total) return -1
                    val (pieceIdx, inPiece) = layout.locate(position)
                    val part = m.parts[pieceIdx]
                    val want = minOf(length.toLong(), part.sizeBytes - inPiece).toInt()
                    return streamer.readIfAvailable(part.fileId, inPiece, buffer, offset, want)
                }
            }
        }
        return object : dev.yourstream.playback.stream.RandomAccessReader {
            override val size: Long = m.sizeBytes
            override suspend fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                if (position < 0L || position >= m.sizeBytes) return -1
                return streamer.readIfAvailable(m.fileId, position, buffer, offset, length)
            }
        }
    }

    // ------------------------------------------------------------------ state

    /** Current state straight from the player (the flow is updated on events and every sample). */
    fun snapshot(): PlaybackState {
        val error = player.playerError?.toPlaybackError() ?: _state.value.error.takeIf { player.playerError == null && _state.value.status == PlaybackStatus.ERROR && player.currentMediaItem == null }
        val status = when {
            error != null -> PlaybackStatus.ERROR
            else -> when (player.playbackState) {
                Player.STATE_IDLE -> PlaybackStatus.IDLE
                Player.STATE_BUFFERING -> if (everReady) PlaybackStatus.BUFFERING else PlaybackStatus.PREPARING
                Player.STATE_READY -> PlaybackStatus.READY
                else -> PlaybackStatus.ENDED
            }
        }
        val duration = player.duration.takeIf { it != C.TIME_UNSET }
        val video = player.videoSize
        val format = player.videoFormat
        return PlaybackState(
            status = status,
            playWhenReady = player.playWhenReady,
            isPlaying = player.isPlaying,
            positionMs = player.currentPosition,
            durationMs = duration,
            bufferedPositionMs = player.bufferedPosition,
            media = media,
            error = error,
            // The stream's format is known at READY; the rendered size only after the first frame.
            videoWidth = video.width.takeIf { it > 0 } ?: format?.width?.takeIf { it > 0 },
            videoHeight = video.height.takeIf { it > 0 } ?: format?.height?.takeIf { it > 0 },
            seeking = pendingSeekStartNanos != null,
            // Offline while the file still has to come from Telegram: say so instead of an unexplained spinner.
            recovery = recovery ?: "waiting for network".takeIf { networkUp == false && error == null && (status == PlaybackStatus.PREPARING || status == PlaybackStatus.BUFFERING) },
            speed = player.playbackParameters.speed,
            format = streamFormat(format, player.audioFormat),
            audioBoostPercent = audioBooster.boostPercent,
            chapters = chapters,
            skipSegments = skipSegments,
        )
    }

    private fun streamFormat(video: androidx.media3.common.Format?, audio: androidx.media3.common.Format?): StreamFormat? {
        if (video == null && audio == null) return null
        fun Int.known() = takeIf { it != androidx.media3.common.Format.NO_VALUE && it > 0 }
        return StreamFormat(
            videoMimeType = video?.sampleMimeType,
            frameRate = video?.frameRate?.takeIf { it > 0f },
            videoBitrate = video?.let { it.averageBitrate.known() ?: it.peakBitrate.known() },
            audioMimeType = audio?.sampleMimeType,
            audioChannels = audio?.channelCount?.known(),
            audioSampleRate = audio?.sampleRate?.known(),
        )
    }

    private fun publish() {
        if (!released) _state.value = snapshot()
    }

    private fun startSampler() {
        samplerJob?.cancel()
        samplerJob = scope.launch {
            while (isActive) {
                sample()
                // Battery: sample fast only while something happens; paused/ended/error → slow tick.
                val busy = player.isPlaying || player.playbackState == Player.STATE_BUFFERING || pendingSeekStartNanos != null
                delay(if (busy) config.metricsSampleIntervalMs else IDLE_SAMPLE_MS)
            }
        }
    }

    /** Refreshes position/buffer, memory peaks, stream counters; saves progress periodically. */
    fun sample() {
        if (released) return
        publish()
        if (pendingSeekStartNanos != null && player.playbackState == Player.STATE_READY) completeSeek(ticker.nanos())
        val runtime = Runtime.getRuntime()
        val java = runtime.totalMemory() - runtime.freeMemory()
        val native = Debug.getNativeHeapAllocatedSize()
        val stats = media?.takeIf { !it.isLocal }?.let { streamer.stats(it.activeFileId) }
        updateMetrics {
            it.copy(
                peakJavaHeapBytes = maxOf(it.peakJavaHeapBytes, java),
                peakNativeHeapBytes = maxOf(it.peakNativeHeapBytes, native),
                bytesServed = stats?.bytesServed ?: it.bytesServed,
                downloadedBytes = stats?.downloadedBytes ?: it.downloadedBytes,
                downloadRequests = stats?.requestCount ?: it.downloadRequests,
                dataWaitMs = stats?.dataWaitMs ?: it.dataWaitMs,
            )
        }
        if (player.isPlaying) saveProgress(force = false)
        adaptiveSample()
    }

    /** Feeds the adaptive engine; its policy drives the load control (read live) and the download window. */
    private fun adaptiveSample() {
        val a = this.adaptive ?: return
        // A file on this device is read directly: there is no download window to steer.
        val m = media?.takeIf { !it.isLocal } ?: return
        val now = ticker.nanos()
        val elapsedSec = if (lastSampleNanos == 0L) 0.0 else (now - lastSampleNanos) / 1e9
        val dropRate = if (elapsedSec > 0) (droppedFrames - droppedAtLastSample) / elapsedSec else 0.0
        lastSampleNanos = now; droppedAtLastSample = droppedFrames
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }
        val fileDuration = duration ?: m.durationMs?.takeIf { it > 0 }
        val fileBitrate = fileDuration?.let { (m.sizeBytes * 1000 / it).takeIf { bps -> bps > 0 } }
        val videoBps = player.videoFormat?.bitrate?.takeIf { it > 0 }?.let { it / 8L }
        val audioBps = player.audioFormat?.bitrate?.takeIf { it > 0 }?.let { it / 8L }
        val formatBitrate = when {
            videoBps != null && audioBps != null -> videoBps + audioBps
            else -> videoBps ?: audioBps
        }
        val bitrate = when {
            fileBitrate != null && formatBitrate != null -> maxOf(fileBitrate, formatBitrate)
            else -> fileBitrate ?: formatBitrate
        }
        val phase = when {
            player.playerError != null || player.playbackState == Player.STATE_IDLE -> PlaybackPhase.IDLE
            player.playbackState == Player.STATE_ENDED -> PlaybackPhase.ENDED
            pendingSeekStartNanos != null -> PlaybackPhase.SEEKING
            player.playbackState == Player.STATE_BUFFERING -> if (everReady) PlaybackPhase.BUFFERING else PlaybackPhase.STARTING
            player.playWhenReady -> PlaybackPhase.PLAYING
            else -> PlaybackPhase.PAUSED
        }
        val policy = a.streaming.onSample(
            PlaybackSample(now / 1_000_000, phase, player.currentPosition, player.bufferedPosition, duration, bitrate, dropRate, player.isLoading),
            m.activeFileId,
        )
        if (!scrubbing && policy.preferFastSeek != fastSeekByPolicy) {
            fastSeekByPolicy = policy.preferFastSeek
            setFastSeeking(policy.preferFastSeek)
        }
    }

    private fun startSeek() {
        pendingSeekStartNanos = ticker.nanos()
        rebufferStartNanos = null
        updateMetrics { it.copy(seekCount = it.seekCount + 1) }
    }

    private fun completeSeek(now: Long) {
        val start = pendingSeekStartNanos ?: return
        pendingSeekStartNanos = null
        seekManager?.onSeekCompleted()
        updateMetrics { it.copy(seekLatenciesMs = (it.seekLatenciesMs + ms(now - start)).takeLast(MAX_SEEK_SAMPLES)) }
    }

    private fun saveProgress(force: Boolean) {
        val sink = progressSink ?: return
        val m = media ?: return
        val target = m.target ?: return
        val now = ticker.nanos()
        if (!force && now - lastProgressSaveNanos < config.progressSaveIntervalMs * 1_000_000) return
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return
        val position = if (player.playbackState == Player.STATE_ENDED) duration else player.currentPosition
        lastProgressSaveNanos = now
        val prev = lastProgressSaveJob
        lastProgressSaveJob = backgroundScope.launch {
            prev?.join()
            progressSaveMutex.withLock {
                sink.save(target, m.mediaId, position, duration)
            }
        }
    }

    private fun releaseFile(m: PlayableMedia) {
        if (m.isLocal) return
        if (m.isSplit) SplitReads.forget(m.fileId)
        backgroundScope.launch { m.fileIds.forEach { streamer.release(it, cancelDownload = true) } }
    }

    private inline fun updateMetrics(block: (PlaybackMetrics) -> PlaybackMetrics) { _metrics.value = block(_metrics.value) }

    private fun ms(nanos: Long) = nanos / 1_000_000

    private companion object {
        const val IDLE_SAMPLE_MS = 5_000L
        const val MAX_SEEK_SAMPLES = 200
    }
}

/** The tracks of the current file as analysed, and what is selected and why. */
data class TrackState(
    val audio: List<AnalyzedTrack> = emptyList(),
    val subtitles: List<AnalyzedTrack> = emptyList(),
    val selection: TrackSelection? = null,
)

/** Media3 error → what the app shows and whether a retry makes sense. */
fun PlaybackException.toPlaybackError(): PlaybackError {
    telegramCause()?.let { tg ->
        return when (tg) {
            is TelegramStreamException.Unavailable, is TelegramStreamException.OutOfRange ->
                PlaybackError(PlaybackErrorKind.FILE_UNAVAILABLE, tg.message ?: "File unavailable", retryable = false, code = errorCode)
            else -> PlaybackError(PlaybackErrorKind.NETWORK, tg.message ?: "Network error", retryable = tg.retryable, code = errorCode)
        }
    }
    return when (errorCode) {
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, PlaybackException.ERROR_CODE_IO_NO_PERMISSION ->
            PlaybackError(PlaybackErrorKind.FILE_UNAVAILABLE, message ?: errorCodeName, false, errorCode)
        in 2000..2999 -> PlaybackError(PlaybackErrorKind.NETWORK, message ?: errorCodeName, true, errorCode)
        in 3000..3999 -> PlaybackError(PlaybackErrorKind.UNSUPPORTED_FORMAT, message ?: errorCodeName, false, errorCode)
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
            PlaybackError(PlaybackErrorKind.UNSUPPORTED_FORMAT, message ?: errorCodeName, false, errorCode)
        in 4000..4999, in 5000..5999 -> PlaybackError(PlaybackErrorKind.DECODER, message ?: errorCodeName, false, errorCode)
        else -> PlaybackError(PlaybackErrorKind.UNKNOWN, message ?: errorCodeName, false, errorCode)
    }
}

/** The adaptive parts used by one controller. */
class AdaptivePlayback(
    val streaming: AdaptiveStreaming,
    /** Tells the prefetcher what plays now (it looks up the next episode from that). */
    val next: NextEpisodeProvider? = null,
) {
    val prefetch get() = streaming.prefetch
}
