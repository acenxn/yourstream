package dev.yourstream.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.percentOffset
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import dev.yourstream.library.api.PlaybackTarget
import dev.yourstream.playback.media3.PlaybackStatus
import dev.yourstream.ui.core.ErrorKind
import dev.yourstream.ui.core.UiError
import dev.yourstream.ui.core.WindowLayout
import dev.yourstream.ui.core.YourStreamTheme
import dev.yourstream.ui.screens.episodes.EpisodeItem
import dev.yourstream.ui.screens.episodes.SeasonTab
import dev.yourstream.ui.screens.navigation.OpenTarget
import dev.yourstream.ui.screens.player.EpisodeLink
import dev.yourstream.ui.screens.player.EpisodesPanel
import dev.yourstream.ui.screens.player.PlayerAction
import dev.yourstream.ui.screens.player.PlayerScreen
import dev.yourstream.ui.screens.player.PlayerUiState
import dev.yourstream.ui.screens.player.QualityInfo
import dev.yourstream.ui.screens.player.TrackOption
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w960dp-h540dp")
class PlayerScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val actions = mutableListOf<PlayerAction>()
    private val played = mutableListOf<OpenTarget.Play>()
    private var backs = 0

    private fun episode(n: Long) = OpenTarget.Play(PlaybackTarget(5, n))

    private val base = PlayerUiState(
        "Ben 10", "S01E06 · Washington B.C.", PlaybackStatus.READY, isPlaying = false,
        positionMs = 60_000, durationMs = 1_320_000, bufferedMs = 300_000,
        quality = QualityInfo("1080p", "1920 × 1080", "HEVC", "23.976 fps", audio = "AAC · Stereo"),
        audio = listOf(TrackOption("a1", "Hindi"), TrackOption("a2", "Tamil")), selectedAudio = "a1",
        subtitles = listOf(TrackOption("s1", "English")),
        previous = EpisodeLink("S01E05", "Pilot", episode(5)),
        next = EpisodeLink("S01E07", "Hero Time", episode(7)),
    )
    private var state by mutableStateOf(base)

    private val done = LoadStates(LoadState.NotLoading(true), LoadState.NotLoading(true), LoadState.NotLoading(true))
    private val episodes = (5L..7L).map { EpisodeItem(it, "S01E%02d".format(it), null, watched = it == 5L, available = true, play = episode(it)) }

    /**
     * With the test clock paused, state written outside composition (key handlers, the test's own
     * `state`) is announced on the next looper turn; announce it now, then let [ms] pass.
     */
    private fun settle(ms: Long) {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        compose.mainClock.advanceTimeBy(ms)
    }

    private fun show(layout: WindowLayout) = compose.setContent {
        YourStreamTheme(layout) {
            val items = flowOf(PagingData.from(episodes, done)).collectAsLazyPagingItems()
            PlayerScreen(state, { actions += it }, { backs++ }, { played += it }, items) { Box(Modifier.fillMaxSize().testTag("surface")) }
        }
    }

    @Test
    fun touchControlsLockSettingsSourcesAndSubtitleStyle() {
        var settings by mutableStateOf(dev.yourstream.ui.screens.settings.AppSettings())
        state = base.copy(sources = listOf(
            dev.yourstream.ui.screens.player.SourceOption(1, "1080p · Tamil", "2.1 GB · Ben.10.1080p.mkv", playing = true),
            dev.yourstream.ui.screens.player.SourceOption(2, "720p · Hindi", "0.9 GB · Ben.10.720p.mkv", playing = false),
        ))
        compose.setContent {
            YourStreamTheme(WindowLayout.COMPACT) {
                androidx.compose.runtime.CompositionLocalProvider(dev.yourstream.ui.screens.settings.LocalAppSettings provides settings) {
                    val items = flowOf(PagingData.from(episodes, done)).collectAsLazyPagingItems()
                    PlayerScreen(state, { actions += it }, { backs++ }, { played += it }, items, onFit = {}, onSettings = { settings = it }) {
                        Box(Modifier.fillMaxSize().testTag("surface"))
                    }
                }
            }
        }
        // Frequent actions stay visible while source selection lives in settings.
        compose.onNodeWithTag("speed").assertTextContains("1×", substring = true)
        compose.onNodeWithTag("subtitles").assertTextContains("Subtitles")
        compose.onNodeWithTag("audio").assertTextContains("Audio", substring = true)
        compose.onNodeWithTag("position").assertTextContains("1:00")
        compose.onNodeWithTag("player-settings").performClick()
        compose.onNodeWithTag("sources").assertTextContains("Sources (2)")

        // Sources: switching to the other file.
        compose.onNodeWithTag("sources").performClick()
        compose.onNodeWithTag("panel:sources").assertExists()
        compose.onNodeWithText("720p · Hindi", substring = true).performClick()
        assertEquals(PlayerAction.PlaySource(2), actions.last())

        // Subtitles → Style: changes are kept in the settings.
        compose.onNodeWithTag("subtitles").performClick()
        compose.onNodeWithTag("subtitle-style-open").performClick()
        compose.onNodeWithTag("style-color:Yellow").performClick()
        compose.onNodeWithTag("style-bold").performClick()
        assertEquals(dev.yourstream.ui.screens.settings.AppSettings.SUBTITLE_COLORS[1], settings.subtitleColor)
        assertEquals(true, settings.subtitleBold)
        compose.onNodeWithTag("style-reset").performScrollTo().performClick()
        assertEquals(false, settings.subtitleBold)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

        // Lock: controls and gestures gone, back does nothing; the unlock button brings them back.
        compose.onNodeWithTag("player-lock").performClick()
        compose.onNodeWithTag("player-locked").assertExists()
        compose.onNodeWithTag("play-pause").assertDoesNotExist()
        compose.onNodeWithTag("player-gestures").assertDoesNotExist()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(0, backs, "back does not leave a locked player")
        compose.onNodeWithTag("player-unlock").performClick()
        compose.onNodeWithTag("player-locked").assertDoesNotExist()
        compose.onNodeWithTag("play-pause").assertExists()
    }

    @Test
    fun landscapePlayerKeepsNextVisibleAndHonorsSeekInterval() {
        compose.setContent {
            YourStreamTheme(WindowLayout.COMPACT) {
                androidx.compose.runtime.CompositionLocalProvider(
                    dev.yourstream.ui.screens.settings.LocalAppSettings provides
                        dev.yourstream.ui.screens.settings.AppSettings(seekSeconds = 15),
                ) {
                    PlayerScreen(base, { actions += it }, {}, { played += it }) { Box(Modifier.fillMaxSize()) }
                }
            }
        }
        compose.onNodeWithTag("forward").assertTextContains("15").performClick()
        assertEquals(PlayerAction.SeekBy(15_000L), actions.last())
        compose.onNodeWithTag("rewind").performClick()
        assertEquals(PlayerAction.SeekBy(-15_000L), actions.last())
        compose.onNodeWithTag("next-episode").assertIsDisplayed().performClick()
        assertEquals(episode(7), played.last())
        compose.onNodeWithTag("previous-episode").assertDoesNotExist()
        compose.onNodeWithTag("player-settings").performClick()
        compose.onNodeWithTag("previous-episode").performClick()
        assertEquals(episode(5), played.last())
    }

    @Test
    fun swipeToSeekCoversMoreOfLongerVideos() {
        assertEquals(60_000L, dev.yourstream.ui.screens.player.swipeSeekSpanMs(22 * 60_000L))
        assertEquals(90_000L, dev.yourstream.ui.screens.player.swipeSeekSpanMs(45 * 60_000L))
        assertEquals(120_000L, dev.yourstream.ui.screens.player.swipeSeekSpanMs(150 * 60_000L))
        // Half the width forward in a 2½-hour film: +60 s; never before 0 or past the end.
        assertEquals(660_000L, dev.yourstream.ui.screens.player.swipeSeekTarget(600_000L, 150 * 60_000L, 0.5f))
        assertEquals(0L, dev.yourstream.ui.screens.player.swipeSeekTarget(10_000L, 22 * 60_000L, -1f))
        assertEquals(22 * 60_000L, dev.yourstream.ui.screens.player.swipeSeekTarget(22 * 60_000L - 5_000, 22 * 60_000L, 1f))
    }

    @Test
    fun tvTransportPanelsAndBack() {
        show(WindowLayout.TV)
        compose.onNodeWithTag("play-pause").assertIsFocused()
        compose.onNodeWithTag("play-pause").performClick()
        compose.onNodeWithTag("forward").performClick()
        compose.onNodeWithTag("rewind").performClick()
        assertEquals(listOf<PlayerAction>(PlayerAction.TogglePlay, PlayerAction.SeekBy(10_000), PlayerAction.SeekBy(-10_000)), actions)
        compose.onNodeWithTag("next-episode").performClick()
        compose.onNodeWithTag("previous-episode").performClick()
        assertEquals(listOf(episode(7), episode(5)), played)

        // Audio: the selected track is offered first; choosing closes the panel.
        compose.onNodeWithTag("audio").performClick()
        compose.onNodeWithTag("option:Hindi").assertIsFocused()
        compose.onNodeWithTag("option:Tamil").performClick()
        assertEquals(PlayerAction.SelectAudio("a2"), actions.last())
        compose.onNodeWithTag("panel:audio").assertDoesNotExist()

        compose.onNodeWithTag("subtitles").performClick()
        compose.onNodeWithTag("option:Off").performClick()
        assertEquals(PlayerAction.SelectSubtitle(null), actions.last())

        compose.onNodeWithTag("speed").performClick()
        compose.onNodeWithTag("option:1.5×").performClick()
        assertEquals(PlayerAction.SetSpeed(1.5f), actions.last())

        compose.onNodeWithTag("quality-badge").assertExists()
        compose.onNodeWithText("1080p · HEVC").performClick()
        compose.onNodeWithText("1080p · 1920 × 1080").assertExists()
        compose.onNodeWithText("HEVC · 23.976 fps").assertExists()

        // BACK closes the panel first, then (paused) leaves the player.
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("panel:info").assertDoesNotExist()
        assertEquals(0, backs)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(1, backs)
    }

    @Test
    fun controlsHideWhilePlayingAndTheRemoteStillWorks() {
        state = base.copy(isPlaying = true)
        compose.mainClock.autoAdvance = false
        show(WindowLayout.TV)
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("play-pause").assertExists()
        compose.mainClock.advanceTimeBy(5_000)
        compose.onNodeWithTag("play-pause").assertDoesNotExist()

        // Hidden controls: left/right seek with a running total, centre toggles and shows them.
        compose.onNodeWithTag("player").performKeyInput { pressKey(Key.DirectionRight) }
        settle(100)
        compose.onNodeWithTag("seek-flash").assertExists()
        compose.onNodeWithText("+10 s").assertExists()
        compose.onNodeWithTag("player").performKeyInput { pressKey(Key.DirectionRight) }
        settle(100)
        compose.onNodeWithText("+20 s").assertExists()
        assertEquals(listOf<PlayerAction>(PlayerAction.SeekBy(10_000), PlayerAction.SeekBy(10_000)), actions)
        compose.onNodeWithTag("player").performKeyInput { pressKey(Key.MediaNext) }
        assertEquals(listOf(episode(7)), played)
        compose.onNodeWithTag("player").performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals(PlayerAction.TogglePlay, actions.last())
        settle(500)
        compose.onNodeWithTag("play-pause").assertExists()
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp")
    fun touchGesturesResumeAndEpisodeList() {
        state = base.copy(
            resumedFromMs = 754_000,
            episodes = EpisodesPanel(listOf(SeasonTab(1, "Season 1"), SeasonTab(2, "Season 2")), 1, currentEpisodeId = 6),
        )
        show(WindowLayout.COMPACT)
        compose.onNodeWithText("Resumed from 12:34").assertExists()
        compose.onNodeWithTag("start-over").performClick()
        assertEquals(PlayerAction.StartOver, actions.last())

        compose.onNodeWithTag("player-gestures").performTouchInput { doubleClick(percentOffset(0.92f, 0.5f)) }
        compose.onNodeWithTag("player-gestures").performTouchInput { doubleClick(percentOffset(0.08f, 0.5f)) }
        assertEquals(listOf<PlayerAction>(PlayerAction.SeekBy(10_000), PlayerAction.SeekBy(-10_000)), actions.takeLast(2))

        compose.onNodeWithTag("episodes").performClick()
        compose.onNodeWithTag("panel:episodes").assertExists()
        compose.onNodeWithText("Now playing").assertExists()
        compose.onNodeWithTag("episode:6").assertIsNotEnabled() // the playing one
        compose.onNodeWithTag("episode:7").performClick()
        assertEquals(episode(7), played.last())
        compose.onNodeWithTag("chip:Season 2").performClick()
        assertEquals(PlayerAction.SelectSeason(2), actions.last())
    }

    @Test
    fun errorsOfferRetryAndSkipThenUpNextCountsDown() {
        compose.mainClock.autoAdvance = false
        state = base.copy(status = PlaybackStatus.ERROR, error = UiError(ErrorKind.OFFLINE, "timeout"))
        show(WindowLayout.TV)
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("play-pause").assertDoesNotExist() // the error is on its own, not under the controls
        compose.onNodeWithText("Try again").performClick()
        assertEquals(PlayerAction.Retry, actions.last())
        compose.onNodeWithTag("error-skip").performClick()
        assertEquals(episode(7), played.last())

        // End of an episode: "Up next" counts down, Cancel stops it.
        state = base.copy(status = PlaybackStatus.ENDED, positionMs = 1_320_000)
        settle(3_500)
        compose.onNodeWithText("Playing in 7 s").assertExists()
        compose.onNodeWithTag("up-next-cancel").performClick()
        settle(10_000)
        compose.onNodeWithTag("up-next").assertDoesNotExist()
        assertEquals(1, played.size)

        // A new next episode offers again; left alone, it plays.
        state = state.copy(next = EpisodeLink("S01E08", null, episode(8)))
        settle(11_000)
        assertEquals(episode(8), played.last())
    }

    @Test
    fun upNextAppearsNearTheEndWithoutCountingDown() {
        state = base.copy(isPlaying = false, positionMs = 1_300_000)
        show(WindowLayout.COMPACT)
        compose.onNodeWithTag("up-next").assertExists()
        compose.onNodeWithTag("up-next-countdown").assertDoesNotExist()
        compose.onNodeWithTag("play-next").performClick()
        assertTrue(played.single() == episode(7))
    }

    /** Reported from a device: a spinner showed behind the Play button while buffering. */
    @Test
    fun bufferingRingsPlayInsteadOfHidingBehindIt() {
        state = base.copy(status = dev.yourstream.playback.media3.PlaybackStatus.BUFFERING)
        show(WindowLayout.COMPACT)
        // Both there: Play keeps its place (and still works), the ring is drawn around it.
        compose.onNodeWithTag("play-pause").assertExists().performClick()
        compose.onNodeWithTag("player-loading").assertExists()
        assertEquals(PlayerAction.TogglePlay, actions.last())
        val play = compose.onNodeWithTag("play-pause").fetchSemanticsNode().boundsInRoot
        val ring = compose.onNodeWithTag("player-loading").fetchSemanticsNode().boundsInRoot
        assertEquals(play.center.x, ring.center.x, 1f)
        assertEquals(play.center.y, ring.center.y, 1f)
        kotlin.test.assertTrue(ring.width > play.width, "the ring is outside the button")
    }

    @Test
    fun lockedPlayerBlocksHardwareAndMediaKeys() {
        show(WindowLayout.COMPACT)
        compose.onNodeWithTag("player-lock").performClick()
        compose.onNodeWithTag("player-locked").assertExists()
        actions.clear()
        played.clear()
        compose.onNodeWithTag("player").performKeyInput {
            pressKey(Key.MediaPlayPause)
            pressKey(Key.Spacebar)
            pressKey(Key.MediaFastForward)
            pressKey(Key.MediaNext)
            pressKey(Key.DirectionRight)
        }
        assertTrue(actions.isEmpty(), "locked player must ignore media/playback keys")
        assertTrue(played.isEmpty(), "locked player must ignore skip keys")
    }

    @Test
    fun resumeChipTimerSurvivesControlsAutoHide() {
        compose.mainClock.autoAdvance = false
        state = base.copy(isPlaying = true, resumedFromMs = 120_000)
        show(WindowLayout.COMPACT)
        compose.mainClock.advanceTimeByFrame()
        // Controls auto-hide at 3 s, but the 10 s resume timer keeps running.
        compose.mainClock.advanceTimeBy(4_000)
        compose.onNodeWithTag("play-pause").assertDoesNotExist()
        assertTrue(PlayerAction.DismissResume !in actions)
        compose.mainClock.advanceTimeBy(7_000)
        assertTrue(PlayerAction.DismissResume in actions)
    }

    @Test
    fun overlappingPlayersPreservePipEligibility() {
        val ownerA = Any()
        val ownerB = Any()
        dev.yourstream.ui.screens.player.PictureInPicture.setEligible(ownerA, true)
        assertTrue(dev.yourstream.ui.screens.player.PictureInPicture.eligible.value)
        dev.yourstream.ui.screens.player.PictureInPicture.setEligible(ownerB, true)
        dev.yourstream.ui.screens.player.PictureInPicture.clearEligible(ownerA)
        assertTrue(dev.yourstream.ui.screens.player.PictureInPicture.eligible.value, "incoming player keeps PiP eligible after outgoing disposes")
        dev.yourstream.ui.screens.player.PictureInPicture.clearEligible(ownerB)
        assertTrue(!dev.yourstream.ui.screens.player.PictureInPicture.eligible.value)
    }

    @Test
    fun boostChaptersSkipAndExternalPlayerActions() {
        var externalCalls = 0
        val chapters = listOf(
            dev.yourstream.playback.stream.Chapter("Intro", 0L, 90_000L),
            dev.yourstream.playback.stream.Chapter("Act I", 90_000L, 600_000L),
        )
        val skips = listOf(
            dev.yourstream.playback.stream.SkipSegment(dev.yourstream.playback.stream.SkipKind.INTRO, 0L, 90_000L, "Intro"),
        )
        state = base.copy(positionMs = 20_000L, chapters = chapters, skipSegments = skips, canOpenExternal = true)
        compose.setContent {
            YourStreamTheme(WindowLayout.COMPACT) {
                val items = flowOf(PagingData.from(episodes, done)).collectAsLazyPagingItems()
                PlayerScreen(
                    state, { actions += it }, { backs++ }, { played += it }, items,
                    onExternalPlayer = { externalCalls++; true },
                ) { Box(Modifier.fillMaxSize().testTag("surface")) }
            }
        }

        // Skip Intro floating pill jumps to segment end.
        compose.onNodeWithTag("skip-segment").assertTextContains("Skip intro").performClick()
        assertEquals(PlayerAction.SeekTo(90_000L), actions.last())

        // Dismiss hides the skip pill for the segment.
        compose.onNodeWithTag("skip-dismiss").performClick()
        compose.onNodeWithTag("skip-segment").assertDoesNotExist()

        // Boost panel selects +50%.
        compose.onNodeWithTag("player-settings").performClick()
        compose.onNodeWithTag("boost").performClick()
        compose.onNodeWithTag("panel:boost").assertExists()
        compose.onNodeWithTag("option:+50%").performClick()
        assertEquals(PlayerAction.SetAudioBoost(50), actions.last())

        // Chapters panel jumps to Act I.
        compose.onNodeWithTag("player-settings").performClick()
        compose.onNodeWithTag("chapters").performClick()
        compose.onNodeWithTag("panel:chapters").assertExists()
        compose.onNodeWithTag("chapter:1").performClick()
        assertEquals(PlayerAction.SeekTo(90_000L), actions.last())

        // External player pill invokes callback.
        compose.onNodeWithTag("player-settings").performClick()
        compose.onNodeWithTag("external-player").performClick()
        assertEquals(1, externalCalls)

        // Error overlay also offers external player handoff.
        state = state.copy(status = PlaybackStatus.ERROR, error = UiError(ErrorKind.UNKNOWN, "decoder failed"))
        compose.onNodeWithTag("error-external").performClick()
        assertEquals(2, externalCalls)
    }

    @Test
    fun unifiedStreamPlayerShowsQualityAndMapsTorrentState() {
        val streamState = dev.yourstream.ui.screens.addon.StreamPlayerState(
            playing = false,
            buffering = false,
            positionMs = 60_000L,
            durationMs = 1_320_000L,
            bufferedMs = 240_000L,
            speed = 1f,
            quality = QualityInfo("1080p", "1920 × 1080", "HEVC"),
            audio = listOf(
                dev.yourstream.ui.screens.addon.StreamTrack(0, 0, "Tamil · 5.1", true),
                dev.yourstream.ui.screens.addon.StreamTrack(0, 1, "English · Stereo", false),
            ),
            subtitles = listOf(
                dev.yourstream.ui.screens.addon.StreamTrack(1, 0, "English", true),
            ),
            torrent = dev.yourstream.playback.torrent.TorrentStats(
                phase = dev.yourstream.playback.torrent.TorrentPhase.METADATA,
                peers = 18,
                downloadBps = 4_400_000L,
                fileName = "Vikram.2022.1080p.mkv",
            ),
        )
        val mapped = dev.yourstream.ui.screens.addon.toPlayerUiState(
            state = streamState,
            title = "Vikram",
            subtitle = null,
            isTorrent = true,
            canOpenExternal = false,
            streamStatus = "18 peers · 4.2 MB/s · 12%",
            statusBanner = "Finding peers · 18 peers",
            statusBannerTitle = "Vikram.2022.1080p.mkv",
        )
        assertEquals(dev.yourstream.ui.screens.player.StreamOrigin.TORRENT, mapped.streamOrigin)
        assertEquals(PlaybackStatus.BUFFERING, mapped.status)
        assertEquals("0:0", mapped.selectedAudio)
        assertEquals("1:0", mapped.selectedSubtitle)
        assertEquals(false, mapped.canOpenExternal)

        val addonMapped = dev.yourstream.ui.screens.addon.toPlayerUiState(
            state = streamState.copy(torrent = null),
            title = "Vikram",
            subtitle = null,
            isTorrent = false,
            canOpenExternal = true,
        )
        assertEquals(dev.yourstream.ui.screens.player.StreamOrigin.ADDON, addonMapped.streamOrigin)
        assertEquals(PlaybackStatus.READY, addonMapped.status)
        assertEquals(true, addonMapped.canOpenExternal)

        compose.setContent {
            YourStreamTheme(WindowLayout.COMPACT) {
                PlayerScreen(mapped, { actions += it }, { backs++ }, {}, onRotate = {}, onFit = {}) {
                    Box(Modifier.fillMaxSize().testTag("surface"))
                }
            }
        }
        compose.onNodeWithTag("stream-torrent-line").assertTextContains("18 peers · 4.2 MB/s · 12%")
        compose.onNodeWithTag("stream-torrent-status").assertTextContains("Finding peers · 18 peers", substring = true)
        compose.onNodeWithTag("quality-badge").assertTextContains("1080p")
        // Tap total time to see remaining time.
        compose.onNodeWithTag("duration").assertTextContains("22:00")
        compose.onNodeWithTag("duration").performClick()
        compose.onNodeWithTag("duration").assertTextContains("−21:00")
        // Unified track panels work on add-on/torrent streams.
        compose.onNodeWithTag("audio").performClick()
        compose.onNodeWithTag("option:English · Stereo").performClick()
        assertEquals(PlayerAction.SelectAudio("0:1"), actions.last())
        compose.onNodeWithTag("subtitles").performClick()
        compose.onNodeWithTag("option:Off").performClick()
        assertEquals(PlayerAction.SelectSubtitle(null), actions.last())
    }
}
