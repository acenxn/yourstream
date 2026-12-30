package dev.yourstream.ui.screens.player

import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.offset
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import dev.yourstream.ui.core.LocalMangaStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import dev.yourstream.ui.core.AppIcons
import dev.yourstream.ui.core.ChipOption
import dev.yourstream.ui.core.ChipRow
import dev.yourstream.ui.core.ErrorState
import dev.yourstream.ui.core.LocalDimens
import dev.yourstream.ui.core.LocalWindowLayout
import dev.yourstream.ui.core.ProgressLine
import dev.yourstream.ui.core.Timeline
import dev.yourstream.ui.core.WindowLayout
import dev.yourstream.ui.core.focusHighlight
import dev.yourstream.ui.screens.R
import dev.yourstream.ui.screens.episodes.EpisodeItem
import dev.yourstream.ui.screens.navigation.OpenTarget
import dev.yourstream.ui.screens.timeLabel
import kotlinx.coroutines.delay

@Composable
fun PlayerRoute(onBack: () -> Unit, onPlay: (OpenTarget.Play) -> Unit, vm: PlayerViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    // Leaving the screen visibly (home button, another app, screen off) pauses playback, unless
    // background playback is on (Settings → Playback): then the media notification takes over.
    val owner = LocalLifecycleOwner.current
    val background by androidx.compose.runtime.rememberUpdatedState(dev.yourstream.ui.screens.settings.LocalAppSettings.current.backgroundPlayback)
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP && !background) vm.onAction(PlayerAction.Pause) }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    ImmersiveMode()
    // Phones and tablets open the player in landscape; the rotate button switches to portrait and back.
    val tv = LocalWindowLayout.current == WindowLayout.TV
    val settings = dev.yourstream.ui.screens.settings.LocalAppSettings.current
    var landscape by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(settings.playerLandscape) }
    var fit by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(settings.defaultFit) }
    if (!tv) Orientation(landscape)
    RestoreBrightnessOnExit()
    val prefs: dev.yourstream.ui.screens.settings.AppPreferencesViewModel = hiltViewModel()
    val context = LocalContext.current
    PlayerScreen(
        state, vm::onAction, onBack, onPlay, vm.episodeItems.collectAsLazyPagingItems(),
        onRotate = if (tv) null else ({ landscape = !landscape }),
        fit = fit, onFit = { fit = fit.next() },
        onSettings = { new -> prefs.update { new } },
        onExternalPlayer = { vm.openInExternalPlayer(context) },
    ) { PlayerSurface(vm.player, state.isPlaying, fit) }
}

/** Locks the screen to landscape (either way up) or portrait while the player is shown; back to normal after. */
@Composable
internal fun Orientation(landscape: Boolean) {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity) {
        PlayerWindowOwner.enterOrientation()
        onDispose {
            if (PlayerWindowOwner.leaveOrientation() == 0) {
                activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
    DisposableEffect(activity, landscape) {
        activity.requestedOrientation = if (landscape) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        onDispose { }
    }
}

/** Full screen video: system bars hidden while the player is shown (a swipe brings them back briefly). */
@Composable
internal fun ImmersiveMode() {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity) {
        PlayerWindowOwner.enterImmersive()
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            if (PlayerWindowOwner.leaveImmersive() == 0) {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}

@Composable
internal fun PlayerSurface(player: Player, playing: Boolean, fit: VideoFit = VideoFit.FIT) {
    val settings = dev.yourstream.ui.screens.settings.LocalAppSettings.current
    PipEligible(playing)
    AndroidView(
        factory = { ctx -> PlayerView(ctx).apply { useController = false; this.player = player } },
        update = {
            if (it.player !== player) it.player = player
            it.keepScreenOn = playing
            it.resizeMode = fit.resizeMode
            // Subtitle look (player → Subtitles → Style, or Settings): size, colour, bold, outline or
            // dark box, distance from the bottom.
            it.subtitleView?.apply {
                setFractionalTextSize(androidx.media3.ui.SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * settings.subtitleScale)
                setApplyEmbeddedStyles(!settings.subtitleBox)
                setBottomPaddingFraction(settings.subtitleOffset)
                setStyle(
                    androidx.media3.ui.CaptionStyleCompat(
                        settings.subtitleColor,
                        if (settings.subtitleBox) 0xB3000000.toInt() else android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                        if (settings.subtitleBox) androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE else androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                        android.graphics.Color.BLACK, if (settings.subtitleBold) android.graphics.Typeface.DEFAULT_BOLD else null,
                    ),
                )
            }
        },
        onRelease = { it.player = null },
        modifier = Modifier.fillMaxSize(),
    )
}

enum class PlayerPanel { SETTINGS, EPISODES, AUDIO, SUBTITLES, SPEED, INFO, SUBTITLE_STYLE, SOURCES, BOOST, CHAPTERS }

private const val UP_NEXT_BEFORE_END_MS = 30_000L
private const val UP_NEXT_COUNTDOWN_S = 10

/**
 * Stateless player UI over a video [surface].
 *
 * * **Touch:** tap shows/hides the controls; double-tap the left/right half seeks 10 s; large
 *   centre buttons; drag or tap the timeline.
 * * **Remote/keyboard:** with the controls hidden, left/right seek 10 s, centre plays/pauses and
 *   any other key shows the controls; with them shown, the D-pad moves between controls. Media
 *   keys (play/pause, rewind, fast-forward, next, previous) and space work at any time. BACK
 *   closes a panel, then (TV, while playing) hides the controls, then leaves.
 * * Controls hide after a few seconds of playback (longer if the accessibility timeout says so)
 *   and stay while paused, buffering, ended, or with a panel or error open.
 */
@Composable
fun PlayerScreen(
    state: PlayerUiState,
    onAction: (PlayerAction) -> Unit,
    onBack: () -> Unit,
    onPlay: (OpenTarget.Play) -> Unit,
    episodes: LazyPagingItems<EpisodeItem>? = null,
    /** Switches landscape/portrait; null hides the button (TV). */
    onRotate: (() -> Unit)? = null,
    fit: VideoFit = VideoFit.FIT,
    /** Cycles [VideoFit]; null hides the button. */
    onFit: (() -> Unit)? = null,
    /** Saves a change made in the player (subtitle style); null hides that menu. */
    onSettings: ((dev.yourstream.ui.screens.settings.AppSettings) -> Unit)? = null,
    /** Opens current playback in an external video player; returns false if no app handles it. */
    onExternalPlayer: (() -> Boolean)? = null,
    surface: @Composable () -> Unit,
) {
    val layout = LocalWindowLayout.current
    val tv = layout == WindowLayout.TV
    val settings = dev.yourstream.ui.screens.settings.LocalAppSettings.current
    val seekStepMs = settings.seekMs
    var controls by remember { mutableStateOf(true) }
    var interactions by remember { mutableIntStateOf(0) }
    var panel by rememberSaveable { mutableStateOf<PlayerPanel?>(null) }
    var flash by remember { mutableStateOf<SeekFlash?>(null) }
    var upNextDismissed by remember(state.next) { mutableStateOf(false) }
    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val inPip by inPictureInPicture()
    var hint by remember { mutableStateOf<PlayerHint?>(null) }
    var speedBeforeHold by remember { mutableStateOf<Float?>(null) }
    // Locked: no controls and no gestures until unlocked (Nuvio's lock).
    var locked by rememberSaveable { mutableStateOf(false) }
    // Swipe-to-seek: where the swipe started and where it would land.
    var swipeFrom by remember { mutableStateOf<Long?>(null) }
    var swipeTo by remember { mutableStateOf<Long?>(null) }
    val fitLabel = fit.label()
    val fitChanged = remember { mutableStateOf(false) }
    LaunchedEffect(fit) { if (fitChanged.value) hint = PlayerHint(AppIcons.AspectRatio, fitLabel) else fitChanged.value = true }

    fun poke() { controls = true; interactions++ }
    fun seek(deltaMs: Long) {
        onAction(PlayerAction.SeekBy(deltaMs))
        // Repeated seeks in one direction add up in the bubble ("+30 s").
        val f = flash
        val forward = deltaMs > 0
        val seconds = (kotlin.math.abs(deltaMs) / 1000).toInt()
        flash = SeekFlash(if (f != null && f.forward == forward) f.seconds + seconds else seconds, forward, (f?.id ?: 0) + 1)
    }

    val a11y = LocalAccessibilityManager.current
    val hideAfter = remember(a11y) { a11y?.calculateRecommendedTimeoutMillis(3_000, containsIcons = true, containsText = true, containsControls = true) ?: 3_000 }
    val autoHide = state.isPlaying && panel == null && state.error == null && !state.ended
    LaunchedEffect(controls, interactions, autoHide) {
        if (controls && autoHide) { delay(hideAfter); controls = false }
    }
    // Focus follows what is on screen: the play button with the controls, else the screen itself
    // (so the remote still reaches it), a panel's own focus while one is open.
    LaunchedEffect(controls, panel, state.error == null) {
        if (panel == null && state.error == null) {
            if (controls && tv) androidx.compose.runtime.withFrameNanos { }
            runCatching { if (controls) playFocus.requestFocus() else rootFocus.requestFocus() }
        }
    }
    LaunchedEffect(flash) { if (flash != null) { delay(700); flash = null } }
    LaunchedEffect(state.ended) { if (state.ended) poke() }
    LaunchedEffect(state.resumedFromMs) {
        if (state.resumedFromMs != null) {
            delay(10_000)
            onAction(PlayerAction.DismissResume)
        }
    }

    BackHandler {
        when {
            // Locked: back does nothing (the unlock button is the way out).
            locked -> Unit
            panel != null -> panel = null
            tv && controls && state.isPlaying -> controls = false
            else -> onBack()
        }
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black).testTag("player")
            .onPreviewKeyEvent { e ->
                if (locked) {
                    return@onPreviewKeyEvent when (e.key) {
                        Key.MediaPlayPause, Key.Spacebar, Key.MediaPlay, Key.MediaPause,
                        Key.MediaFastForward, Key.MediaRewind, Key.MediaNext, Key.MediaPrevious,
                        Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown,
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Menu, Key.Info -> true
                        else -> false
                    }
                }
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (controls) interactions++
                when (e.key) {
                    Key.MediaPlayPause, Key.Spacebar -> { onAction(PlayerAction.TogglePlay); poke(); true }
                    Key.MediaPlay -> { if (!state.isPlaying) onAction(PlayerAction.TogglePlay); true }
                    Key.MediaPause -> { onAction(PlayerAction.Pause); poke(); true }
                    Key.MediaFastForward -> { seek(seekStepMs); true }
                    Key.MediaRewind -> { seek(-seekStepMs); true }
                    Key.MediaNext -> { state.next?.let { onPlay(it.play) }; true }
                    Key.MediaPrevious -> { state.previous?.let { onPlay(it.play) }; true }
                    else -> false
                }
            }
            .onKeyEvent { e ->
                if (locked) return@onKeyEvent true
                // Only reached with nothing else focused, i.e. while the controls are hidden.
                if (controls || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> { seek(-seekStepMs); true }
                    Key.DirectionRight -> { seek(seekStepMs); true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { onAction(PlayerAction.TogglePlay); poke(); true }
                    Key.DirectionUp, Key.DirectionDown, Key.Menu, Key.Info -> { poke(); true }
                    else -> false
                }
            }
            .focusRequester(rootFocus)
            .focusable(),
    ) {
        surface()
        // Picture-in-picture: only the video; controls come back with the full screen.
        if (inPip) return@Box
        if (locked) {
            val unlockFeel = dev.yourstream.ui.core.rememberHaptics()
            LockedOverlay { unlockFeel.perform(dev.yourstream.ui.core.Haptic.CONFIRM); locked = false; poke() }
            return@Box
        }
        // Gesture layer above the video (the video view itself does not take touches).
        val context = androidx.activity.compose.LocalActivity.current ?: androidx.compose.ui.platform.LocalContext.current
        val brightness = stringResource(R.string.player_brightness)
        val volume = stringResource(R.string.player_volume)
        val holdLabel = stringResource(R.string.player_speed_hold)
        val haptics = dev.yourstream.ui.core.rememberHaptics()
        Box(
            Modifier.fillMaxSize().testTag("player-gestures").playerGestures(
                context,
                onTap = { if (controls) controls = false else poke() },
                onSeek = { forward -> haptics.perform(dev.yourstream.ui.core.Haptic.THRESHOLD); seek(if (forward) seekStepMs else -seekStepMs) },
                onHoldSpeed = { holding ->
                    if (holding) { haptics.perform(dev.yourstream.ui.core.Haptic.LONG_PRESS); speedBeforeHold = state.speed; onAction(PlayerAction.SetSpeed(settings.holdSpeed)); hint = PlayerHint(AppIcons.FastForward, holdLabel) }
                    else { onAction(PlayerAction.SetSpeed(speedBeforeHold ?: 1f)); speedBeforeHold = null; hint = null }
                },
                onHint = { hint = it },
                brightnessLabel = brightness, volumeLabel = volume,
                onSwipeSeek = { phase, fraction ->
                    val duration = state.durationMs ?: 0
                    if (duration <= 0) return@playerGestures
                    when (phase) {
                        SwipePhase.START -> { haptics.perform(dev.yourstream.ui.core.Haptic.THRESHOLD); swipeFrom = state.positionMs; swipeTo = state.positionMs }
                        // A tick for every 10 s crossed, so the jump is felt as well as seen.
                        SwipePhase.MOVE -> swipeFrom?.let { from ->
                            val to = swipeSeekTarget(from, duration, fraction)
                            if ((to - from) / 10_000 != ((swipeTo ?: from) - from) / 10_000) haptics.perform(dev.yourstream.ui.core.Haptic.STEP)
                            swipeTo = to
                        }
                        SwipePhase.END -> { swipeTo?.let { onAction(PlayerAction.SeekTo(it)) }; swipeFrom = null; swipeTo = null }
                        SwipePhase.CANCEL -> { swipeFrom = null; swipeTo = null }
                    }
                },
                onStep = { haptics.perform(dev.yourstream.ui.core.Haptic.STEP) },
            ),
        )
        // While swiping: where the video will land, and by how much.
        val from = swipeFrom
        val to = swipeTo
        if (from != null && to != null) {
            val delta = to - from
            Surface(shape = MaterialTheme.shapes.extraLarge, color = Color.Black.copy(alpha = 0.65f), contentColor = Color.White,
                modifier = Modifier.align(Alignment.Center).testTag("swipe-seek")) {
                Text("${timeLabel(to)}  (${if (delta >= 0) "+" else "−"}${timeLabel(kotlin.math.abs(delta))})", style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
            }
        }

        val showSpinner = state.loading && state.error == null

        val noExternalLabel = stringResource(R.string.player_no_external_app)
        val launchExternal: (() -> Unit)? = onExternalPlayer?.takeIf { state.canOpenExternal }?.let { cb ->
            { if (!cb()) hint = PlayerHint(AppIcons.OpenExternal, noExternalLabel) }
        }

        AnimatedVisibility(
            controls && state.error == null,
            enter = fadeIn(androidx.compose.animation.core.tween(150)), exit = fadeOut(androidx.compose.animation.core.tween(150)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Controls(state, tv, layout == WindowLayout.COMPACT, playFocus, onAction, onBack, onPlay, { panel = it }, ::poke, ::seek, onFit, fitLabel,
                onLock = if (tv) null else ({ locked = true; panel = null }), onExternal = launchExternal)
        }
        // Buffering: one ring in the middle of the screen, drawn above the controls. With the
        // controls up it circles the Play button (reported: a spinner showed behind Play).
        if (showSpinner) Buffering(Modifier.align(Alignment.Center), aroundPlay = controls && !tv)
        if (showSpinner && state.statusBanner != null) {
            GlassIsland(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(top = 148.dp, start = 24.dp, end = 24.dp)
                    .semantics(mergeDescendants = true) {}
                    .testTag("stream-torrent-status"),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    state.statusBannerTitle?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 360.dp),
                        )
                    }
                    Text(
                        state.statusBanner,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        PlayerHintBubble(hint, onDone = { if (speedBeforeHold == null) hint = null }, Modifier.align(Alignment.Center))

        state.recovery?.let { r ->
            GlassIsland(
                shape = CircleShape,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = if (controls) 88.dp else 24.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                // The controller's wording is technical; the common case gets a plain sentence.
                val text = if (r == "waiting for network") stringResource(R.string.player_waiting_network) else r
                Text(text, color = Color.White, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp).testTag("recovery"))
            }
        }

        flash?.let { f -> SeekFlashBubble(f, Modifier.align(if (f.forward) Alignment.CenterEnd else Alignment.CenterStart)) }

        val next = state.next
        val duration = state.durationMs ?: 0
        val nearEnd = duration > 5 * 60_000 && duration - state.positionMs in 0..UP_NEXT_BEFORE_END_MS
        val showUpNext = next != null && !upNextDismissed && state.error == null && (state.ended || nearEnd)
        if (showUpNext) {
            UpNext(
                next, countdown = state.ended && settings.autoplayNext,
                onPlay = { onPlay(next.play) },
                onCancel = { upNextDismissed = true; poke() },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = if (controls) 144.dp else 28.dp),
            )
        }

        var dismissedSkips by remember(state.title) { mutableStateOf(emptySet<Long>()) }
        val activeSkip = state.skipSegments.firstOrNull { seg ->
            seg.startMs !in dismissedSkips && state.positionMs in seg.startMs..(seg.endMs - 1_500L).coerceAtLeast(seg.startMs)
        }
        if (activeSkip != null && state.error == null && panel == null && !showUpNext) {
            val skipLabel = stringResource(
                when (activeSkip.kind) {
                    dev.yourstream.playback.stream.SkipKind.RECAP -> R.string.player_skip_recap
                    dev.yourstream.playback.stream.SkipKind.INTRO -> R.string.player_skip_intro
                    dev.yourstream.playback.stream.SkipKind.CREDITS -> R.string.player_skip_credits
                },
            )
            val manga = LocalMangaStyle.current
            val skipShape = if (manga) MaterialTheme.shapes.medium else CircleShape
            Surface(
                shape = skipShape,
                color = if (manga) Color.Black.copy(alpha = 0.80f) else Color.White,
                contentColor = if (manga) Color.White else Color.Black,
                border = if (manga) BorderStroke(1.dp, Color.White.copy(alpha = 0.5f)) else null,
                modifier = Modifier.align(Alignment.BottomEnd)
                    .padding(end = 24.dp, bottom = if (controls) 144.dp else 28.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.heightIn(min = 48.dp)
                            .focusHighlight(skipShape)
                            .clickable(role = Role.Button) {
                                if (activeSkip.kind == dev.yourstream.playback.stream.SkipKind.CREDITS &&
                                    next != null && duration > 0 && activeSkip.endMs >= duration - 3_000L
                                ) {
                                    onPlay(next.play)
                                } else {
                                    onAction(PlayerAction.SeekTo(activeSkip.endMs))
                                }
                            }
                            .padding(start = 18.dp, end = 8.dp)
                            .testTag("skip-segment"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(AppIcons.SkipNext, null, modifier = Modifier.size(18.dp))
                        if (manga) {
                            Box(Modifier.size(5.dp).background(MaterialTheme.colorScheme.tertiary, CircleShape))
                        }
                        Text(skipLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    }
                    IconButton(
                        onClick = { dismissedSkips = dismissedSkips + activeSkip.startMs },
                        modifier = Modifier.size(40.dp).padding(end = 4.dp).focusHighlight(CircleShape).testTag("skip-dismiss"),
                    ) {
                        Icon(Icons.Filled.Close, stringResource(R.string.action_close), modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        panel?.let { p -> Panel(p, state, episodes, layout == WindowLayout.COMPACT, onAction, onPlay, onClose = { panel = null; poke() },
            settings = settings, onSettings = onSettings, openPanel = { panel = it },
            playbackSettings = {
                PlaybackSettings(state, fitLabel, onFit, onRotate, launchExternal, onPlay,
                    openPanel = { panel = it }, close = { panel = null; poke() })
            }) }

        state.error?.let { e ->
            // A Surface, so the message takes the theme's on-surface colour (not black on black).
            Surface(color = Color.Black.copy(alpha = 0.85f), contentColor = Color.White, modifier = Modifier.fillMaxSize().testTag("player-error")) {
                ErrorState(e, onRetry = { onAction(PlayerAction.Retry) }, extraActions = {
                    launchExternal?.let { openExt ->
                        OutlinedButton(onClick = openExt, modifier = Modifier.focusHighlight().testTag("error-external")) {
                            Text(stringResource(R.string.player_open_external))
                        }
                    }
                    state.next?.let { n ->
                        OutlinedButton(onClick = { onPlay(n.play) }, modifier = Modifier.focusHighlight().testTag("error-skip")) {
                            Text(stringResource(R.string.player_skip_to, n.label))
                        }
                    }
                    if (!tv) TextButton(onClick = onBack, modifier = Modifier.focusHighlight()) { Text(stringResource(R.string.player_back)) }
                })
            }
        }
    }
}

private data class SeekFlash(val seconds: Int, val forward: Boolean, val id: Int)

@Composable
private fun SeekFlashBubble(f: SeekFlash, modifier: Modifier) {
    Surface(shape = MaterialTheme.shapes.extraLarge, color = Color.Black.copy(alpha = 0.6f), modifier = modifier.padding(horizontal = 48.dp)) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!f.forward) Icon(AppIcons.FastRewind, null, tint = Color.White)
            Text(
                stringResource(if (f.forward) R.string.player_seek_flash_forward else R.string.player_seek_flash_back, f.seconds),
                color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("seek-flash"),
            )
            if (f.forward) Icon(AppIcons.FastForward, null, tint = Color.White)
        }
    }
}

/**
 * The buffering ring. [aroundPlay]: the controls are up, so it is drawn just outside the 80 dp
 * Play button (same centre); otherwise alone, on a dark disc so it reads on bright video.
 */
@Composable
private fun Buffering(modifier: Modifier, aroundPlay: Boolean = false) {
    val label = stringResource(R.string.player_buffering)
    Box(modifier.size(96.dp).testTag("player-loading").semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        if (!aroundPlay) Box(Modifier.size(72.dp).background(Color.Black.copy(alpha = 0.45f), androidx.compose.foundation.shape.CircleShape))
        CircularProgressIndicator(
            Modifier.size(if (aroundPlay) 96.dp else 56.dp),
            color = if (aroundPlay) Color.White else MaterialTheme.colorScheme.primary, strokeWidth = if (aroundPlay) 3.dp else 4.dp,
        )
    }
}

private val Ivory = Color(0xFFFFEED1)
private val TopScrim = Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent))
private val BottomScrim = Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f)))

@Composable
private fun originLabel(origin: StreamOrigin): String = stringResource(
    when (origin) {
        StreamOrigin.TELEGRAM -> R.string.player_origin_telegram
        StreamOrigin.LOCAL -> R.string.player_origin_local
        StreamOrigin.ADDON -> R.string.player_origin_addon
        StreamOrigin.TORRENT -> R.string.player_origin_torrent
    },
)

@Composable
private fun Controls(
    state: PlayerUiState,
    tv: Boolean,
    compact: Boolean,
    playFocus: FocusRequester,
    onAction: (PlayerAction) -> Unit,
    onBack: () -> Unit,
    onPlay: (OpenTarget.Play) -> Unit,
    openPanel: (PlayerPanel) -> Unit,
    poke: () -> Unit,
    seek: (Long) -> Unit,
    onFit: (() -> Unit)? = null,
    fitLabel: String = "",
    onLock: (() -> Unit)? = null,
    onExternal: (() -> Unit)? = null,
) {
    val settings = dev.yourstream.ui.screens.settings.LocalAppSettings.current
    val seekStepMs = settings.seekMs
    val seekSeconds = settings.seekSeconds
    var showRemaining by rememberSaveable { mutableStateOf(false) }
    val gutter = if (tv) 48.dp else if (compact) 16.dp else 24.dp
    val insets = androidx.compose.foundation.layout.WindowInsets.displayCutout
        .union(androidx.compose.foundation.layout.WindowInsets.navigationBars)
        .union(androidx.compose.foundation.layout.WindowInsets.statusBars).asPaddingValues()
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    val side = maxOf(insets.calculateLeftPadding(direction), insets.calculateRightPadding(direction))
    val topInset = if (tv) 0.dp else insets.calculateTopPadding()
    val bottomInset = if (tv) 0.dp else insets.calculateBottomPadding()
    val edge = gutter + side

    val metaLine = listOfNotNull(
        state.subtitle,
        state.streamStatus ?: state.streamOrigin?.let { originLabel(it) },
    ).joinToString(" · ").ifEmpty { null }

    Box(Modifier.fillMaxSize().testTag("player-controls")) {
        Column(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().background(TopScrim)
                .padding(top = (if (tv) 24.dp else 10.dp) + topInset, bottom = 16.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = edge).heightIn(min = 56.dp).testTag("player-top"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    Modifier.weight(1f).padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!tv) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.size(48.dp).focusHighlight(CircleShape).testTag("player-back"),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.player_back), tint = Color.White)
                        }
                    }
                    Column(
                        Modifier.padding(start = if (tv) 0.dp else 2.dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Text(
                            state.title,
                            color = Color.White,
                            style = if (tv) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() },
                        )
                        metaLine?.let { line ->
                            Text(
                                line,
                                color = Color.White.copy(alpha = 0.72f),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = if (state.streamStatus != null) Modifier.testTag("stream-torrent-line") else Modifier,
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val badge = if (tv) state.quality?.badge else state.quality?.resolution ?: state.quality?.badge
                    if (badge != null) {
                        Box(
                            Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .focusHighlight(CircleShape)
                                .clickable(role = Role.Button) { openPanel(PlayerPanel.INFO) }
                                .testTag("quality-badge"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(5.dp),
                                border = BorderStroke(1.dp, Color.White),
                                color = Color.Transparent,
                                contentColor = Color.White,
                            ) {
                                Text(
                                    badge, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1,
                                )
                            }
                        }
                    } else {
                        IconButton(
                            onClick = { openPanel(PlayerPanel.INFO) },
                            modifier = Modifier.size(48.dp).focusHighlight(CircleShape).testTag("info"),
                        ) {
                            Icon(Icons.Filled.Info, stringResource(R.string.player_quality), tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                    if (!tv) {
                        PictureInPictureButton(settings.pictureInPicture && state.isPlaying)
                        BarIcon(Icons.Filled.Settings, stringResource(R.string.nav_settings), "player-settings") {
                            openPanel(PlayerPanel.SETTINGS)
                        }
                    }
                }
            }
            state.resumedFromMs?.let { r ->
                ResumeChip(r, { onAction(PlayerAction.StartOver) }, { onAction(PlayerAction.DismissResume) }, Modifier.padding(start = edge, top = 8.dp), autoDismiss = false)
            }
        }

        // TV keeps transport controls in the bottom row.
        if (!tv) {
            Row(
                Modifier.align(Alignment.Center).testTag("player-center"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 16.dp else 26.dp),
            ) {
                SeekButton(false, seekSeconds) { seek(-seekStepMs) }
                PlayPause(state, 64.dp, playFocus, onAction)
                SeekButton(true, seekSeconds) { seek(seekStepMs) }
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(BottomScrim)
                .padding(top = 36.dp, bottom = (if (tv) 24.dp else 12.dp) + bottomInset),
        ) {
            val duration = state.durationMs ?: 0
            val seekLabel = stringResource(R.string.player_seek_bar)
            val scrubberAccent = if (LocalMangaStyle.current) MaterialTheme.colorScheme.tertiary else Color(0xFFFF9857)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = edge).testTag("player-times"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PlayerTime(timeLabel(state.positionMs), "position")
                if (duration > 0) {
                    Timeline(
                        state.positionMs, duration, state.bufferedMs,
                        onScrubStart = { onAction(PlayerAction.ScrubStart) },
                        onScrubEnd = { onAction(PlayerAction.ScrubEnd(it)) },
                        timeLabel = ::timeLabel,
                        onInteraction = poke,
                        chapterMarksMs = state.chapters.map { it.startMs },
                        accentColor = scrubberAccent,
                        thumbColor = Ivory,
                        keyStepMs = seekStepMs,
                        modifier = Modifier.weight(1f).focusHighlight(MaterialTheme.shapes.small).testTag("seek")
                            .semantics { contentDescription = seekLabel },
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (duration > 0) {
                    val rightTime = if (showRemaining) "−${timeLabel((duration - state.positionMs).coerceAtLeast(0))}" else timeLabel(duration)
                    val durationText = if (state.speed != 1f) "${PlayerViewModel.speedLabel(state.speed)} · $rightTime" else rightTime
                    PlayerTime(durationText, "duration", onClick = { showRemaining = !showRemaining; poke() })
                }
            }

            if (!tv) {
                TouchActions(state, onLock, openPanel, onPlay, Modifier.fillMaxWidth().padding(horizontal = edge))
                return@Column
            }

            val hasRightItems = state.subtitles.isNotEmpty() || state.audio.size > 1 ||
                state.sources.isNotEmpty() || state.chapters.isNotEmpty() ||
                state.episodes != null || onExternal != null || state.next != null

            val leftContent: @Composable () -> Unit = {
                state.previous?.let { p ->
                    IslandAction(AppIcons.SkipPrevious, stringResource(R.string.player_prev_short), "previous-episode") { onPlay(p.play) }
                }
                BarIcon(AppIcons.FastRewind, stringResource(R.string.player_rewind), "rewind") { seek(-seekStepMs) }
                PlayPause(state, 52.dp, playFocus, onAction)
                BarIcon(AppIcons.FastForward, stringResource(R.string.player_forward), "forward") { seek(seekStepMs) }
                onFit?.let { f -> IslandAction(AppIcons.AspectRatio, fitLabel, "aspect") { f(); poke() } }
                IslandAction(AppIcons.Speed, PlayerViewModel.speedLabel(state.speed), "speed", active = state.speed != 1f) { openPanel(PlayerPanel.SPEED) }
                IslandAction(
                    AppIcons.Volume,
                    if (state.audioBoostPercent > 0) stringResource(R.string.player_boost_value, state.audioBoostPercent) else stringResource(R.string.player_pill_boost),
                    "boost",
                    active = state.audioBoostPercent > 0,
                ) { openPanel(PlayerPanel.BOOST) }
            }

            val rightContent: @Composable () -> Unit = {
                if (state.subtitles.isNotEmpty()) {
                    IslandAction(AppIcons.Subtitles, stringResource(R.string.player_pill_subs), "subtitles", active = state.selectedSubtitle != null) { openPanel(PlayerPanel.SUBTITLES) }
                }
                if (state.audio.size > 1) {
                    IslandAction(AppIcons.Audio, stringResource(R.string.player_pill_audio), "audio") { openPanel(PlayerPanel.AUDIO) }
                }
                if (state.sources.isNotEmpty()) {
                    IslandAction(AppIcons.Explore, stringResource(R.string.player_pill_sources, state.sources.size), "sources") { openPanel(PlayerPanel.SOURCES) }
                }
                if (state.chapters.isNotEmpty()) {
                    IslandAction(AppIcons.Chapters, stringResource(R.string.player_pill_chapters), "chapters") { openPanel(PlayerPanel.CHAPTERS) }
                }
                if (state.episodes != null) {
                    IslandAction(AppIcons.Episodes, stringResource(R.string.player_episodes), "episodes") { openPanel(PlayerPanel.EPISODES) }
                }
                onExternal?.let { openExt ->
                    IslandAction(AppIcons.OpenExternal, stringResource(R.string.player_pill_external), "external-player") { openExt() }
                }
                state.next?.let { n ->
                    IslandAction(AppIcons.SkipNext, stringResource(R.string.player_next_short), "next-episode") { onPlay(n.play) }
                }
            }

            BoxWithConstraints(Modifier.fillMaxWidth().padding(start = edge, end = edge, top = 8.dp)) {
                val availableWidth = maxWidth
                if (availableWidth >= 560.dp) {
                    Row(
                        Modifier.fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .widthIn(min = availableWidth)
                            .testTag("player-actions"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlassIsland {
                            Row(
                                Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) { leftContent() }
                        }
                        if (hasRightItems) {
                            Spacer(Modifier.width(12.dp))
                            GlassIsland {
                                Row(
                                    Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) { rightContent() }
                            }
                        }
                    }
                } else {
                    Column(
                        Modifier.fillMaxWidth().testTag("player-actions"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GlassIsland {
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) { leftContent() }
                        }
                        if (hasRightItems) {
                            GlassIsland {
                                Row(
                                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) { rightContent() }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PictureInPictureButton(enabled: Boolean) {
    val activity = LocalActivity.current ?: return
    if (!enabled || !activity.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
    val label = stringResource(R.string.settings_pip)
    IconButton(
        onClick = {
            val params = android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9)).build()
            runCatching { activity.enterPictureInPictureMode(params) }
        },
        modifier = Modifier.testTag("player-pip").semantics { contentDescription = label },
    ) {
        Canvas(Modifier.size(24.dp)) {
            drawRoundRect(Color.White, topLeft = androidx.compose.ui.geometry.Offset(2.dp.toPx(), 4.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(20.dp.toPx(), 16.dp.toPx()),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()),
                style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            drawRect(Color.White, center, androidx.compose.ui.geometry.Size(7.dp.toPx(), 5.dp.toPx()))
        }
    }
}

@Composable
private fun SeekButton(forward: Boolean, seconds: Int, onClick: () -> Unit) {
    val haptics = dev.yourstream.ui.core.rememberHaptics()
    val tag = if (forward) "forward" else "rewind"
    val label = stringResource(if (forward) R.string.player_seek_short_forward else R.string.player_seek_short_back, seconds)
    IconButton(
        onClick = { haptics.perform(dev.yourstream.ui.core.Haptic.TAP); onClick() },
        modifier = Modifier.size(56.dp).semantics { contentDescription = label }.testTag(tag),
    ) {
        Canvas(Modifier.size(34.dp).scale(if (forward) 1f else -1f, 1f)) {
            drawArc(Color.White, -90f, -308f, false,
                style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
            drawPath(androidx.compose.ui.graphics.Path().apply {
                moveTo(center.x - 1.dp.toPx(), -5.dp.toPx())
                lineTo(center.x + 7.dp.toPx(), 0f)
                lineTo(center.x - 1.dp.toPx(), 5.dp.toPx())
                close()
            }, Color.White)
        }
        Text(seconds.toString(), color = Color.White, style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold, modifier = Modifier.testTag("$tag-amount"))
    }
}

@Composable
private fun TouchActions(
    state: PlayerUiState,
    onLock: (() -> Unit)?,
    openPanel: (PlayerPanel) -> Unit,
    onPlay: (OpenTarget.Play) -> Unit,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier.testTag("player-actions")) {
        val width = maxWidth
        val short = width < 660.dp
        val iconsOnly = width < 560.dp
        Row(
            Modifier.horizontalScroll(rememberScrollState()).widthIn(min = width),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                onLock?.let { LockButton(it) }
                if (state.episodes != null) {
                    TouchAction(AppIcons.Episodes, stringResource(R.string.player_episodes), "episodes", glass = true, iconOnly = iconsOnly) {
                        openPanel(PlayerPanel.EPISODES)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(if (short) 0.dp else 12.dp)) {
                if (state.audio.size > 1) {
                    TouchAction(AppIcons.Audio, stringResource(R.string.player_audio), "audio", iconOnly = iconsOnly) { openPanel(PlayerPanel.AUDIO) }
                }
                if (state.subtitles.isNotEmpty()) {
                    TouchAction(AppIcons.Subtitles, stringResource(R.string.player_subtitles), "subtitles", iconOnly = iconsOnly) { openPanel(PlayerPanel.SUBTITLES) }
                }
                val speed = PlayerViewModel.speedLabel(state.speed)
                TouchAction(AppIcons.Speed, if (short) speed else stringResource(R.string.player_speed_value, speed), "speed") {
                    openPanel(PlayerPanel.SPEED)
                }
            }
            state.next?.let { next ->
                TouchAction(AppIcons.SkipNext, stringResource(if (short) R.string.player_next_short else R.string.player_next_episode),
                    "next-episode", primary = true, iconOnly = width < 380.dp) { onPlay(next.play) }
            } ?: Spacer(Modifier.width(0.dp))
        }
    }
}

@Composable
private fun TouchAction(
    icon: ImageVector,
    label: String,
    tag: String,
    glass: Boolean = false,
    primary: Boolean = false,
    iconOnly: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = if (glass) RoundedCornerShape(10.dp) else CircleShape
    Surface(
        onClick = onClick,
        shape = shape,
        color = when {
            primary -> Ivory
            glass -> Color.White.copy(alpha = 0.10f)
            else -> Color.Transparent
        },
        contentColor = if (primary) Color(0xFF101417) else Color.White,
        border = if (glass) BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)) else null,
        modifier = Modifier.testTag(tag),
    ) {
        Row(
            Modifier.heightIn(min = 36.dp).padding(horizontal = if (primary || glass) 14.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (iconOnly) {
                Icon(icon, label, Modifier.size(20.dp))
                return@Row
            }
            if (!primary) Icon(icon, null, Modifier.size(20.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = if (primary) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
            if (primary) Icon(icon, null, Modifier.size(20.dp))
        }
    }
}

@Composable
private fun PlaybackSettings(
    state: PlayerUiState,
    fitLabel: String,
    onFit: (() -> Unit)?,
    onRotate: (() -> Unit)?,
    onExternal: (() -> Unit)?,
    onPlay: (OpenTarget.Play) -> Unit,
    openPanel: (PlayerPanel) -> Unit,
    close: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
        onFit?.let { TouchAction(AppIcons.AspectRatio, fitLabel, "aspect") { close(); it() } }
        onRotate?.let { TouchAction(AppIcons.ScreenRotation, stringResource(R.string.player_rotate), "rotate") { close(); it() } }
        val boost = if (state.audioBoostPercent > 0) stringResource(R.string.player_boost_value, state.audioBoostPercent)
            else stringResource(R.string.player_boost)
        TouchAction(AppIcons.Volume, boost, "boost") { openPanel(PlayerPanel.BOOST) }
        if (state.sources.isNotEmpty()) {
            TouchAction(AppIcons.Explore, stringResource(R.string.player_pill_sources, state.sources.size), "sources") { openPanel(PlayerPanel.SOURCES) }
        }
        if (state.chapters.isNotEmpty()) {
            TouchAction(AppIcons.Chapters, stringResource(R.string.player_chapters), "chapters") { openPanel(PlayerPanel.CHAPTERS) }
        }
        state.previous?.let { previous ->
            TouchAction(AppIcons.SkipPrevious, stringResource(R.string.player_previous_episode), "previous-episode") { close(); onPlay(previous.play) }
        }
        onExternal?.let { TouchAction(AppIcons.OpenExternal, stringResource(R.string.player_pill_external), "external-player") { close(); it() } }
    }
}

@Composable
private fun PlayPause(state: PlayerUiState, size: androidx.compose.ui.unit.Dp, focus: FocusRequester, onAction: (PlayerAction) -> Unit) {
    val label = stringResource(if (state.isPlaying) R.string.player_pause else R.string.player_play)
    val haptics = dev.yourstream.ui.core.rememberHaptics()
    FilledIconButton(
        onClick = { haptics.perform(dev.yourstream.ui.core.Haptic.TAP); onAction(PlayerAction.TogglePlay) },
        modifier = Modifier.size(size).focusRequester(focus).focusHighlight(CircleShape).testTag("play-pause")
            .semantics { contentDescription = label },
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = Ivory, contentColor = Color(0xFF101417)),
    ) {
        Icon(if (state.isPlaying) AppIcons.Pause else Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(size * 0.48f))
    }
}

@Composable
private fun BarIcon(icon: ImageVector, label: String, tag: String, onClick: () -> Unit) {
    val haptics = dev.yourstream.ui.core.rememberHaptics()
    IconButton(onClick = { haptics.perform(dev.yourstream.ui.core.Haptic.TAP); onClick() }, modifier = Modifier.size(48.dp).focusHighlight(CircleShape).testTag(tag)) {
        Icon(icon, label, tint = Color.White)
    }
}

@Composable
internal fun ResumeChip(fromMs: Long, onStartOver: () -> Unit, onDismiss: () -> Unit, modifier: Modifier, autoDismiss: Boolean = true) {
    if (autoDismiss) LaunchedEffect(fromMs) { delay(10_000); onDismiss() }
    GlassIsland(shape = CircleShape, modifier = modifier.testTag("resume-chip")) {
        Row(Modifier.padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.player_resumed, timeLabel(fromMs)), color = Color.White, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onStartOver, modifier = Modifier.focusHighlight(CircleShape).testTag("start-over")) {
                Text(stringResource(R.string.player_start_over), color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun UpNext(next: EpisodeLink, countdown: Boolean, onPlay: () -> Unit, onCancel: () -> Unit, modifier: Modifier) {
    var left by remember(next, countdown) { mutableIntStateOf(UP_NEXT_COUNTDOWN_S) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(next, countdown) {
        if (!countdown) return@LaunchedEffect
        runCatching { focus.requestFocus() }
        while (left > 0) { delay(1_000); left-- }
        onPlay()
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = GlassSheetColor,
        contentColor = Color.White,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        modifier = modifier.widthIn(max = 360.dp).testTag("up-next").semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.player_up_next), style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.72f))
            Text(listOfNotNull(next.label, next.title).joinToString(" · "), style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (countdown) {
                Text(stringResource(R.string.player_playing_in, left), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f), modifier = Modifier.testTag("up-next-countdown"))
                ProgressLine(1f - left.toFloat() / UP_NEXT_COUNTDOWN_S, Modifier.fillMaxWidth(), color = Color.White, trackColor = Color.White.copy(alpha = 0.2f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onPlay,
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Ivory, contentColor = Color(0xFF101417)),
                    modifier = Modifier.focusRequester(focus).focusHighlight().testTag("play-next"),
                ) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.player_play_now))
                }
                TextButton(onClick = onCancel, modifier = Modifier.focusHighlight().testTag("up-next-cancel")) {
                    Text(stringResource(R.string.player_cancel), color = Color.White)
                }
            }
        }
    }
}

/**
 * A frosted dark-glass side sheet (bottom sheet on phones) over the video for one setting or
 * the episode list. Stays crisp white-on-dark regardless of system Light/Dark theme.
 */
@Composable
private fun BoxScope.Panel(
    panel: PlayerPanel,
    state: PlayerUiState,
    episodes: LazyPagingItems<EpisodeItem>?,
    compact: Boolean,
    onAction: (PlayerAction) -> Unit,
    onPlay: (OpenTarget.Play) -> Unit,
    onClose: () -> Unit,
    settings: dev.yourstream.ui.screens.settings.AppSettings = dev.yourstream.ui.screens.settings.AppSettings(),
    onSettings: ((dev.yourstream.ui.screens.settings.AppSettings) -> Unit)? = null,
    openPanel: (PlayerPanel) -> Unit = {},
    playbackSettings: @Composable () -> Unit,
) {
    // Scrim: a tap outside closes the panel.
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose))
    val title = stringResource(
        when (panel) {
            PlayerPanel.SETTINGS -> R.string.nav_settings
            PlayerPanel.EPISODES -> R.string.player_episodes
            PlayerPanel.AUDIO -> R.string.player_audio
            PlayerPanel.SUBTITLES -> R.string.player_subtitles
            PlayerPanel.SPEED -> R.string.player_speed
            PlayerPanel.INFO -> R.string.player_quality
            PlayerPanel.SUBTITLE_STYLE -> R.string.player_style
            PlayerPanel.SOURCES -> R.string.player_sources
            PlayerPanel.BOOST -> R.string.player_boost
            PlayerPanel.CHAPTERS -> R.string.player_chapters
        },
    )
    val shape = if (compact) RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    else RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
    Surface(
        shape = shape,
        color = GlassSheetColor,
        contentColor = Color.White,
        border = BorderStroke(1.dp, Color.White.copy(alpha = if (LocalMangaStyle.current) 0.45f else 0.16f)),
        modifier = (if (compact) Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = 480.dp)
        else Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(400.dp)).testTag("panel:${panel.name.lowercase()}"),
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(Modifier.padding(vertical = 12.dp)) {
                // Panel content sits on a 24 dp edge: the title, the options, the close icon.
                Row(Modifier.padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.weight(1f).semantics { heading() })
                    // Subtitles → Style (size, colour, bold, background, position).
                    if (panel == PlayerPanel.SUBTITLES && onSettings != null) {
                        TextButton(onClick = { openPanel(PlayerPanel.SUBTITLE_STYLE) }, modifier = Modifier.focusHighlight().testTag("subtitle-style-open")) {
                            Text(stringResource(R.string.player_style), color = Color.White)
                        }
                    }
                    IconButton(onClick = onClose, modifier = Modifier.focusHighlight(CircleShape)) {
                        Icon(Icons.Filled.Close, stringResource(R.string.action_close), tint = Color.White)
                    }
                }
                when (panel) {
                    PlayerPanel.SETTINGS -> playbackSettings()
                    PlayerPanel.AUDIO -> Options(state.audio.map { it.id to it.label }, state.selectedAudio) { id -> id?.let { onAction(PlayerAction.SelectAudio(it)) }; onClose() }
                    PlayerPanel.SUBTITLES -> Options(
                        listOf<Pair<String?, String>>(null to stringResource(R.string.player_subtitles_off)) + state.subtitles.map { it.id to it.label }, state.selectedSubtitle,
                    ) { id -> onAction(PlayerAction.SelectSubtitle(id)); onClose() }
                    PlayerPanel.SPEED -> {
                        val normal = stringResource(R.string.player_speed_normal)
                        Options(PlayerViewModel.SPEEDS.map { it.toString() to if (it == 1f) "${PlayerViewModel.speedLabel(it)} · $normal" else PlayerViewModel.speedLabel(it) }, state.speed.toString()) { id ->
                            id?.toFloatOrNull()?.let { onAction(PlayerAction.SetSpeed(it)) }; onClose()
                        }
                    }
                    PlayerPanel.BOOST -> {
                        if (state.audioBoostPercent >= 75) {
                            Text(
                                stringResource(R.string.player_boost_warning),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.72f),
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                            )
                        }
                        val options = dev.yourstream.playback.media3.AudioBooster.PRESETS.map { pct ->
                            pct.toString() to if (pct == 0) stringResource(R.string.player_boost_off) else stringResource(R.string.player_boost_value, pct)
                        }
                        Options(options, state.audioBoostPercent.toString()) { id ->
                            id?.toIntOrNull()?.let { onAction(PlayerAction.SetAudioBoost(it)) }; onClose()
                        }
                    }
                    PlayerPanel.CHAPTERS -> ChaptersList(state.chapters, state.positionMs) { startMs ->
                        onAction(PlayerAction.SeekTo(startMs)); onClose()
                    }
                    PlayerPanel.INFO -> Info(state.quality)
                    PlayerPanel.SUBTITLE_STYLE -> onSettings?.let { SubtitleStyle(settings, it) }
                    PlayerPanel.SOURCES -> Options(state.sources.map { it.mediaId.toString() to "${it.label}\n${it.detail}" }, state.sources.firstOrNull { it.playing }?.mediaId?.toString()) { id ->
                        id?.toLongOrNull()?.takeIf { m -> state.sources.none { it.playing && it.mediaId == m } }?.let { onAction(PlayerAction.PlaySource(it)) }; onClose()
                    }
                    PlayerPanel.EPISODES -> state.episodes?.let { e -> EpisodeList(e, episodes, onAction, onPlay) }
                }
            }
        }
    }
}

@Composable
private fun ChaptersList(chapters: List<dev.yourstream.playback.stream.Chapter>, positionMs: Long, onSelect: (Long) -> Unit) {
    val focus = remember { FocusRequester() }
    val activeIdx = chapters.indexOfFirst { ch ->
        positionMs >= ch.startMs && positionMs < (ch.endMs ?: Long.MAX_VALUE)
    }.coerceAtLeast(0)
    LazyColumn(state = rememberLazyListState(activeIdx), modifier = Modifier.testTag("chapter-list")) {
        items(chapters.size) { i ->
            val ch = chapters[i]
            val active = positionMs >= ch.startMs && positionMs < (ch.endMs ?: Long.MAX_VALUE)
            Row(
                Modifier.fillMaxWidth()
                    .then(if (i == activeIdx) Modifier.focusRequester(focus) else Modifier)
                    .clickable { onSelect(ch.startMs) }
                    .focusHighlight()
                    .background(if (active) Color.White.copy(alpha = 0.14f) else Color.Transparent)
                    .padding(horizontal = 24.dp, vertical = 12.dp)
                    .testTag("chapter:$i"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    timeLabel(ch.startMs),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) Color.White else Color.White.copy(alpha = 0.65f),
                )
                Text(
                    ch.title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = if (active) Color.White else Color.White.copy(alpha = 0.88f),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

@Composable
private fun Options(options: List<Pair<String?, String>>, selected: String?, onSelect: (String?) -> Unit) {
    val focus = remember { FocusRequester() }
    val haptics = dev.yourstream.ui.core.rememberHaptics()
    val initial = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    LazyColumn(state = rememberLazyListState(initial)) {
        items(options.size) { i ->
            val (id, label) = options[i]
            Row(
                Modifier.fillMaxWidth().then(if (i == initial) Modifier.focusRequester(focus) else Modifier)
                    .selectable(selected = id == selected, role = Role.RadioButton, onClick = { haptics.perform(dev.yourstream.ui.core.Haptic.SELECT); onSelect(id) })
                    .focusHighlight().padding(start = 22.dp, end = 24.dp, top = 4.dp, bottom = 4.dp).testTag("option:$label"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = id == selected,
                    onClick = null,
                    colors = RadioButtonDefaults.colors(selectedColor = Color.White, unselectedColor = Color.White.copy(alpha = 0.65f)),
                )
                Text(label, style = MaterialTheme.typography.bodyLarge, color = Color.White, modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp))
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

@Composable
private fun Info(q: QualityInfo?) {
    val context = LocalContext.current
    val unknown = stringResource(R.string.player_info_unknown)
    val rows = listOf(
        R.string.player_info_resolution to listOfNotNull(q?.resolution, q?.dimensions).joinToString(" · ").ifEmpty { null },
        R.string.player_info_video to listOfNotNull(q?.videoCodec, q?.frameRate).joinToString(" · ").ifEmpty { null },
        R.string.player_info_bitrate to q?.bitrate,
        R.string.player_info_audio to q?.audio,
        R.string.player_info_size to q?.sizeBytes?.let { Formatter.formatShortFileSize(context, it) },
        R.string.player_info_file to q?.fileName,
    )
    val focus = remember { FocusRequester() }
    // Focusable so the remote can scroll it and BACK closes it.
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).focusRequester(focus).focusable().testTag("info")) {
        rows.forEachIndexed { i, (label, value) ->
            if (i > 0) HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
            Column(Modifier.padding(vertical = 10.dp).semantics(mergeDescendants = true) {}) {
                Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.65f))
                Text(value ?: unknown, style = MaterialTheme.typography.bodyLarge, color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

@Composable
private fun EpisodeList(panel: EpisodesPanel, items: LazyPagingItems<EpisodeItem>?, onAction: (PlayerAction) -> Unit, onPlay: (OpenTarget.Play) -> Unit) {
    if (panel.seasons.size > 1) {
        // The chips line up with the panel's own 24 dp inset, not the screen gutter.
        CompositionLocalProvider(LocalDimens provides LocalDimens.current.copy(gutter = 24.dp)) {
            ChipRow(panel.seasons.map { ChipOption(it.seasonId, it.name) }, panel.selectedSeasonId, { onAction(PlayerAction.SelectSeason(it)) }, Modifier.padding(bottom = 8.dp))
        }
    }
    if (items == null) return
    val list = rememberLazyListState()
    val focus = remember { FocusRequester() }
    // Open at the playing episode.
    val current = (0 until items.itemCount).firstOrNull { items.peek(it)?.episodeId == panel.currentEpisodeId }
    LaunchedEffect(current) {
        // One episode above the playing one stays in view, for context.
        current?.let { idx ->
            list.scrollToItem((idx - 1).coerceAtLeast(0))
            androidx.compose.runtime.withFrameNanos { }
            runCatching { focus.requestFocus() }
        }
    }
    if (items.loadState.refresh is LoadState.Loading && items.itemCount == 0) {
        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color.White) }
    }
    LazyColumn(state = list, modifier = Modifier.testTag("episode-list")) {
        items(items.itemCount, key = items.itemKey { it.episodeId }) { i ->
            val e = items[i] ?: return@items
            val playing = e.episodeId == panel.currentEpisodeId
            Row(
                Modifier.fillMaxWidth().then(if (playing) Modifier.focusRequester(focus) else Modifier)
                    .clickable(enabled = e.available && !playing) { onPlay(e.play) }
                    .focusHighlight()
                    .background(if (playing) Color.White.copy(alpha = 0.14f) else Color.Transparent)
                    .padding(horizontal = 24.dp, vertical = 12.dp).testTag("episode:${e.episodeId}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    if (playing) Text(stringResource(R.string.player_now_playing), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.72f))
                    Text(
                        e.title,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = if (e.available) Color.White else Color.White.copy(alpha = 0.5f),
                    )
                    e.progress?.let { ProgressLine(it, Modifier.fillMaxWidth().padding(top = 6.dp), color = Color.White, trackColor = Color.White.copy(alpha = 0.2f)) }
                }
                if (e.watched) Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.padding(start = 12.dp))
            }
        }
    }
}
