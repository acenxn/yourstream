package dev.yourstream.ui.screens.addon

import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.yourstream.playback.media3.PlaybackStatus
import dev.yourstream.playback.media3.WebStreams
import dev.yourstream.playback.torrent.TorrentDataSource
import dev.yourstream.playback.torrent.TorrentEngine
import dev.yourstream.playback.torrent.TorrentException
import dev.yourstream.playback.torrent.TorrentPhase
import dev.yourstream.playback.torrent.TorrentRequest
import dev.yourstream.playback.torrent.TorrentStats
import dev.yourstream.playback.torrent.TorrentStream
import dev.yourstream.playback.torrent.TorrentUri
import dev.yourstream.ui.core.ErrorKind
import dev.yourstream.ui.core.LocalWindowLayout
import dev.yourstream.ui.core.UiError
import dev.yourstream.ui.core.WindowLayout
import dev.yourstream.ui.screens.R
import dev.yourstream.ui.screens.navigation.StreamPlayerRoute
import dev.yourstream.ui.screens.player.ImmersiveMode
import dev.yourstream.ui.screens.player.Orientation
import dev.yourstream.ui.screens.player.PlayerAction
import dev.yourstream.ui.screens.player.PlayerScreen
import dev.yourstream.ui.screens.player.PlayerSurface
import dev.yourstream.ui.screens.player.PlayerUiState
import dev.yourstream.ui.screens.player.PlayerViewModel
import dev.yourstream.ui.screens.player.QualityInfo
import dev.yourstream.ui.screens.player.RestoreBrightnessOnExit
import dev.yourstream.ui.screens.player.StreamOrigin
import dev.yourstream.ui.screens.player.TrackOption
import dev.yourstream.ui.screens.player.VideoFit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale
import javax.inject.Inject

/** One selectable audio or subtitle track of the stream. */
data class StreamTrack(val groupIndex: Int, val trackIndex: Int, val label: String, val selected: Boolean)

data class StreamPlayerState(
    val playing: Boolean = false,
    val buffering: Boolean = true,
    val ended: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val speed: Float = 1f,
    val quality: QualityInfo? = null,
    val error: String? = null,
    val audio: List<StreamTrack> = emptyList(),
    val subtitles: List<StreamTrack> = emptyList(),
    /** Torrent streams: peers, speed, what is ready (null for web streams). */
    val torrent: TorrentStats? = null,
    /** Started at the remembered position (ms); null when it started from the beginning. */
    val resumedFromMs: Long? = null,
    /** Optional loudness boost percentage (0..100). */
    val boostPercent: Int = 0,
)

/**
 * Plays one add-on stream: a web stream (progressive HTTP, HLS or DASH, with the request
 * headers it needs, through [WebStreams]) or a torrent (through the [TorrentEngine], read while
 * it downloads).
 */
@OptIn(UnstableApi::class)
@HiltViewModel
class StreamPlayerViewModel @Inject constructor(
    saved: SavedStateHandle, web: WebStreams, private val torrents: TorrentEngine, prefs: dev.yourstream.ui.screens.settings.AppPreferences,
    private val active: dev.yourstream.playback.media3.ActivePlayback,
    private val progress: dev.yourstream.watch.engine.StreamProgressStore,
) : ViewModel() {
    val route = saved.toRoute<StreamPlayerRoute>()
    private val headers: Map<String, String> = runCatching {
        (Json.parseToJsonElement(route.headers) as JsonObject).mapNotNull { (k, v) -> (v as? JsonPrimitive)?.content?.let { k to it } }.toMap()
    }.getOrDefault(emptyMap())
    val isTorrent: Boolean = route.infoHash != null

    val player: ExoPlayer = web.player(
        DefaultMediaSourceFactory(if (isTorrent) TorrentDataSource.Factory(torrents::source) else web.dataSourceFactory(headers)),
        web.loadControl(prefs.settings.value.streamBufferSeconds * 1000),
    )

    private val audioBooster = dev.yourstream.playback.media3.AudioBooster()
    private val _state = MutableStateFlow(StreamPlayerState(torrent = if (isTorrent) TorrentStats() else null))
    val state: StateFlow<StreamPlayerState> = _state.asStateFlow()
    private var torrent: TorrentStream? = null
    private var torrentJob: Job? = null
    private val progressOps = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                for (op in progressOps) {
                    withContext(NonCancellable) { runCatching { op() } }
                }
            } finally {
                withContext(NonCancellable) {
                    while (true) {
                        val op = progressOps.tryReceive().getOrNull() ?: break
                        runCatching { op() }
                    }
                }
            }
        }
        player.addListener(object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) = publish()
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) audioBooster.attach(player.audioSessionId)
            }
            override fun onAudioSessionIdChanged(audioSessionId: Int) = audioBooster.attach(audioSessionId)
            override fun onPlayerError(error: PlaybackException) { _state.update { it.copy(error = describe(error)) } }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) played = true else saveProgress()
            }
        })
        if (isTorrent) startTorrent() else viewModelScope.launch { start(MediaItem.fromUri(route.url)) }
        viewModelScope.launch {
            var ticks = 0
            while (isActive) {
                publish(); delay(500)
                if (++ticks % 20 == 0 && player.isPlaying) saveProgress() // every 10 s while playing
            }
        }
        // The media notification and lock screen show what plays, and control this player.
        active.attach(player, route.title, route.subtitle)
    }

    /** Peers send the file list, then the player starts reading the file while it downloads. */
    private fun startTorrent() {
        torrentJob?.cancel()
        torrent?.let { old -> torrent = null; torrents.close(old) }
        torrentJob = viewModelScope.launch {
            _state.update { it.copy(error = null, torrent = TorrentStats()) }
            try {
                val request = TorrentRequest(route.infoHash!!, route.fileIdx.takeIf { it >= 0 }, route.sources.lines().filter { it.isNotBlank() }, route.fileName)
                val s = torrents.open(request) { st -> _state.update { it.copy(torrent = st) } }
                if (!isActive) {
                    torrents.close(s)
                    return@launch
                }
                torrent?.let(torrents::close)
                torrent = s
                launch { s.stats.collect { st -> _state.update { it.copy(torrent = st) } } }
                start(MediaItem.fromUri(TorrentUri.of(s.key, s.fileName)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(error = e.message ?: "the torrent could not be started") }
            }
        }
    }

    /** True once the stream has played: a stream that never started must not overwrite a good resume point. */
    private var played = false

    /** Starts [item] where the user stopped last time (same title and episode, any stream). */
    private suspend fun start(item: MediaItem) {
        val at = route.progressKey?.let { runCatching { progress.resumeAt(it) }.getOrNull() }
        player.setMediaItem(item, at ?: 0L)
        player.prepare()
        player.playWhenReady = true
        if (at != null) _state.update { it.copy(resumedFromMs = at) }
    }

    private fun saveProgress() {
        val key = route.progressKey ?: return
        if (!played) return
        val position = player.currentPosition
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
        progressOps.trySend { progress.save(key, route.title, route.subtitle, position, duration) }
    }

    /** "Start over": back to 0, and the remembered position is forgotten. */
    fun startOver() {
        player.seekTo(0)
        _state.update { it.copy(resumedFromMs = null) }
        route.progressKey?.let { key -> progressOps.trySend { progress.clear(key) } }
    }

    fun dismissResume() = _state.update { it.copy(resumedFromMs = null) }

    /** A torrent problem in its own words; otherwise Media3's error code, readable. */
    private fun describe(error: PlaybackException): String {
        var c: Throwable? = error
        while (c != null) {
            if (c is TorrentException) return c.message ?: "torrent error"
            c = c.cause
        }
        return error.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ')
    }

    private fun publish() {
        val t = player.currentTracks
        val playing = player.isPlaying
        val playbackState = player.playbackState
        val positionMs = player.currentPosition.coerceAtLeast(0)
        val durationMs = player.duration.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0) ?: 0
        val bufferedMs = player.bufferedPosition
        val speed = player.playbackParameters.speed
        val audio = tracks(t, C.TRACK_TYPE_AUDIO)
        val subtitles = tracks(t, C.TRACK_TYPE_TEXT)
        _state.update { current ->
            current.copy(
                playing = playing,
                buffering = playbackState == Player.STATE_BUFFERING || (playbackState == Player.STATE_IDLE && current.error == null),
                ended = playbackState == Player.STATE_ENDED,
                positionMs = positionMs,
                durationMs = durationMs,
                bufferedMs = bufferedMs,
                speed = speed,
                quality = extractQuality(route.fileName ?: current.torrent?.fileName),
                audio = audio,
                subtitles = subtitles,
            )
        }
    }

    private fun extractQuality(fileName: String?): QualityInfo? {
        val vf = player.videoFormat
        val af = player.audioFormat
        val w = vf?.width?.takeIf { it > 0 }
        val h = vf?.height?.takeIf { it > 0 }
        val resolution = PlayerViewModel.resolution(w, h)
        val dimensions = if (w != null && h != null) "$w × $h" else null
        val videoCodec = vf?.sampleMimeType?.let(PlayerViewModel::codecName)
        val frameRate = vf?.frameRate?.takeIf { it > 0f }?.let {
            if (it % 1f == 0f) "${it.toInt()} fps" else String.format(Locale.ROOT, "%.3f", it).trimEnd('0') + " fps"
        }
        val bitrate = vf?.bitrate?.takeIf { it > 0 }?.let(PlayerViewModel::bitrateLabel)
        val audioDesc = listOfNotNull(
            af?.sampleMimeType?.let(PlayerViewModel::codecName),
            af?.channelCount?.takeIf { it > 0 }?.let(PlayerViewModel::channelsLabel),
        ).joinToString(" · ").ifEmpty { null }
        if (resolution == null && dimensions == null && videoCodec == null && frameRate == null && bitrate == null && audioDesc == null && fileName == null) {
            return null
        }
        return QualityInfo(
            resolution = resolution,
            dimensions = dimensions,
            videoCodec = videoCodec,
            frameRate = frameRate,
            bitrate = bitrate,
            audio = audioDesc,
            fileName = fileName,
        )
    }

    private fun tracks(t: Tracks, type: Int): List<StreamTrack> = buildList {
        t.groups.forEachIndexed { gi, g ->
            if (g.type != type) return@forEachIndexed
            for (ti in 0 until g.length) {
                if (!g.isTrackSupported(ti)) continue
                val f = g.getTrackFormat(ti)
                val name = listOfNotNull(
                    f.label, f.language?.let { Locale(it).displayLanguage.takeIf(String::isNotBlank) },
                    f.channelCount.takeIf { it > 0 && type == C.TRACK_TYPE_AUDIO }?.let { "${it}ch" },
                ).distinct().joinToString(" · ").ifEmpty { "Track ${size + 1}" }
                add(StreamTrack(gi, ti, name, g.isTrackSelected(ti)))
            }
        }
    }

    fun toggle() { if (player.isPlaying) player.pause() else { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); player.play() } }
    fun seekBy(ms: Long) = player.seekTo((player.currentPosition + ms).coerceIn(0, player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE))
    fun seekTo(ms: Long) = player.seekTo(ms)
    fun setSpeed(speed: Float) = player.setPlaybackSpeed(speed)
    fun setBoost(percent: Int) {
        audioBooster.setBoost(percent)
        _state.update { it.copy(boostPercent = audioBooster.boostPercent) }
    }
    fun openInExternalPlayer(context: android.content.Context): Boolean {
        if (isTorrent || route.url.isBlank()) return false
        player.pause()
        return dev.yourstream.ui.screens.player.launchExternalPlayer(
            context = context,
            uri = android.net.Uri.parse(route.url),
            mimeType = "video/*",
            title = route.title,
            positionMs = player.currentPosition,
            headers = headers,
        )
    }
    fun retry() {
        if (isTorrent && torrent == null) { startTorrent(); return }
        _state.update { it.copy(error = null) }
        player.prepare()
        player.play()
    }

    fun select(track: StreamTrack?, type: Int) {
        val params = player.trackSelectionParameters.buildUpon()
        if (track == null) {
            params.setTrackTypeDisabled(type, true)
        } else {
            val groups = player.currentTracks.groups
            if (track.groupIndex !in groups.indices) return
            val group = groups[track.groupIndex].mediaTrackGroup
            if (track.trackIndex !in 0 until group.length) return
            params.setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(group, track.trackIndex))
        }
        player.trackSelectionParameters = params.build()
    }

    override fun onCleared() {
        saveProgress()
        progressOps.close()
        torrentJob?.cancel()
        audioBooster.release()
        active.detach(player) // before release: the media session lets go of it first
        player.release()
        torrent?.let { torrents.close(it); torrent = null }
    }
}

internal fun toPlayerUiState(
    state: StreamPlayerState,
    title: String,
    subtitle: String?,
    isTorrent: Boolean,
    canOpenExternal: Boolean,
    streamStatus: String? = null,
    statusBanner: String? = null,
    statusBannerTitle: String? = null,
    errorMessage: String? = null,
): PlayerUiState {
    val torrentPreparing = state.torrent?.let { it.phase == TorrentPhase.STARTING || it.phase == TorrentPhase.METADATA } == true
    val status = when {
        state.error != null -> PlaybackStatus.ERROR
        state.ended -> PlaybackStatus.ENDED
        state.buffering || torrentPreparing -> PlaybackStatus.BUFFERING
        else -> PlaybackStatus.READY
    }
    val audioTracks = state.audio.map { TrackOption("${it.groupIndex}:${it.trackIndex}", it.label) }
    val subtitleTracks = state.subtitles.map { TrackOption("${it.groupIndex}:${it.trackIndex}", it.label) }
    val selectedAudio = state.audio.firstOrNull { it.selected }?.let { "${it.groupIndex}:${it.trackIndex}" }
    val selectedSubtitle = state.subtitles.firstOrNull { it.selected }?.let { "${it.groupIndex}:${it.trackIndex}" }
    return PlayerUiState(
        title = title,
        subtitle = subtitle,
        status = status,
        isPlaying = state.playing,
        positionMs = state.positionMs,
        durationMs = state.durationMs.takeIf { it > 0 },
        bufferedMs = state.bufferedMs,
        speed = state.speed,
        quality = state.quality,
        error = state.error?.let { UiError(ErrorKind.UNKNOWN, errorMessage ?: it, retryable = true) },
        audio = audioTracks,
        subtitles = subtitleTracks,
        selectedAudio = selectedAudio,
        selectedSubtitle = selectedSubtitle,
        resumedFromMs = state.resumedFromMs,
        audioBoostPercent = state.boostPercent,
        canOpenExternal = canOpenExternal,
        streamOrigin = if (isTorrent) StreamOrigin.TORRENT else StreamOrigin.ADDON,
        streamStatus = streamStatus,
        statusBanner = statusBanner,
        statusBannerTitle = statusBannerTitle,
    )
}

@Composable
fun StreamPlayerDestination(onBack: () -> Unit, vm: StreamPlayerViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val settings = dev.yourstream.ui.screens.settings.LocalAppSettings.current
    val tv = LocalWindowLayout.current == WindowLayout.TV
    var landscape by rememberSaveable { mutableStateOf(settings.playerLandscape) }
    var fit by rememberSaveable { mutableStateOf(settings.defaultFit) }
    ImmersiveMode()
    if (!tv) Orientation(landscape)
    RestoreBrightnessOnExit()
    // As in the library player: leaving pauses unless background playback is on.
    val owner = LocalLifecycleOwner.current
    val background by rememberUpdatedState(settings.backgroundPlayback)
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP && !background) vm.player.pause() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val prefs: dev.yourstream.ui.screens.settings.AppPreferencesViewModel = hiltViewModel()
    val context = LocalContext.current

    val torrentStats = state.torrent
    val statusLine = torrentStats?.let { torrentLine(it) }?.takeIf { it.isNotBlank() }
    val bannerLine = torrentStats?.let { t ->
        when (t.phase) {
            TorrentPhase.STARTING -> stringResource(R.string.stream_torrent_starting)
            TorrentPhase.METADATA -> listOf(stringResource(R.string.stream_torrent_metadata), peersLabel(t.peers)).joinToString(" · ")
            else -> torrentLine(t).takeIf { it.isNotBlank() }
        }
    }
    val errorText = state.error?.let { stringResource(R.string.stream_error, it) }

    val uiState = toPlayerUiState(
        state = state,
        title = vm.route.title,
        subtitle = vm.route.subtitle,
        isTorrent = vm.isTorrent,
        canOpenExternal = !vm.isTorrent && vm.route.url.isNotBlank(),
        streamStatus = statusLine,
        statusBanner = bannerLine,
        statusBannerTitle = torrentStats?.fileName,
        errorMessage = errorText,
    )

    PlayerScreen(
        state = uiState,
        onAction = { action ->
            when (action) {
                PlayerAction.TogglePlay -> vm.toggle()
                PlayerAction.Pause -> vm.player.pause()
                is PlayerAction.SeekTo -> vm.seekTo(action.positionMs)
                is PlayerAction.SeekBy -> vm.seekBy(action.deltaMs)
                PlayerAction.ScrubStart -> Unit
                is PlayerAction.ScrubEnd -> vm.seekTo(action.positionMs)
                is PlayerAction.SetSpeed -> vm.setSpeed(action.speed)
                is PlayerAction.SetAudioBoost -> vm.setBoost(action.percent)
                is PlayerAction.SelectAudio -> {
                    val track = state.audio.firstOrNull { "${it.groupIndex}:${it.trackIndex}" == action.id }
                    if (track != null) vm.select(track, C.TRACK_TYPE_AUDIO)
                }
                is PlayerAction.SelectSubtitle -> {
                    val track = action.id?.let { id -> state.subtitles.firstOrNull { "${it.groupIndex}:${it.trackIndex}" == id } }
                    vm.select(track, C.TRACK_TYPE_TEXT)
                }
                PlayerAction.StartOver -> vm.startOver()
                PlayerAction.DismissResume -> vm.dismissResume()
                PlayerAction.Retry -> vm.retry()
                is PlayerAction.SelectSeason, is PlayerAction.PlaySource -> Unit
            }
        },
        onBack = onBack,
        onPlay = {},
        episodes = null,
        onRotate = if (tv) null else ({ landscape = !landscape }),
        fit = fit,
        onFit = { fit = fit.next() },
        onSettings = { new -> prefs.update { new } },
        onExternalPlayer = { vm.openInExternalPlayer(context) },
    ) { PlayerSurface(vm.player, state.playing, fit) }
}

@Composable
private fun torrentLine(t: TorrentStats): String = listOfNotNull(
    peersLabel(t.peers),
    rateLabel(t.downloadBps),
    if (t.phase == TorrentPhase.COMPLETE) stringResource(R.string.stream_torrent_complete)
    else (t.progress * 100).toInt().takeIf { it > 0 }?.let { stringResource(R.string.stream_torrent_done, it) },
).joinToString(" · ")

@Composable
private fun peersLabel(n: Int) = pluralStringResource(R.plurals.stream_torrent_peers, n, n)

/** 2_400_000 → "2.4 MB/s", 900_000 → "879 KB/s". */
internal fun rateLabel(bytesPerSecond: Long): String = when {
    bytesPerSecond >= 1_000_000 -> "%.1f MB/s".format(Locale.ROOT, bytesPerSecond / 1_048_576.0)
    else -> "${bytesPerSecond / 1024} KB/s"
}
