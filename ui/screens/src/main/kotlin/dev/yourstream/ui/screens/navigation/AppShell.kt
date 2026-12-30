package dev.yourstream.ui.screens.navigation

import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.sp
import dev.yourstream.ui.core.inkPanel
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.tv.material3.NavigationDrawerItem as TvNavigationDrawerItem
import dev.yourstream.ui.core.WindowLayout
import dev.yourstream.ui.core.YourStreamTheme
import dev.yourstream.ui.core.focusHighlight
import dev.yourstream.ui.core.rememberWindowLayout

/**
 * The app's root composable: theme, navigation, and the shell for the current [WindowLayout].
 * The graph is movable content, so switching shells (e.g. entering the full-screen player)
 * never recreates screens.
 */
@Composable
fun YourStreamUi(appVersion: String? = null, layout: WindowLayout = rememberWindowLayout()) {
    val prefs: dev.yourstream.ui.screens.settings.AppPreferencesViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel()
    val settings by prefs.settings.collectAsStateWithLifecycle()
    val dark = when (settings.theme) {
        dev.yourstream.ui.screens.settings.ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
        dev.yourstream.ui.screens.settings.ThemeMode.DARK -> true
        dev.yourstream.ui.screens.settings.ThemeMode.LIGHT -> false
    }
    val reducedMotion = settings.reduceMotion || dev.yourstream.ui.core.rememberSystemReducedMotion()
    androidx.compose.runtime.CompositionLocalProvider(
        dev.yourstream.ui.screens.settings.LocalAppSettings provides settings,
        dev.yourstream.ui.core.LocalReducedMotion provides reducedMotion,
        dev.yourstream.ui.core.LocalHapticsEnabled provides settings.haptics,
    ) {
    YourStreamTheme(
        layout, darkTheme = dark, manga = settings.style == dev.yourstream.ui.screens.settings.UiStyle.MANGA,
        amoled = settings.amoledBlack, posterScale = settings.layout.posterScale,
    ) {
    androidx.compose.runtime.CompositionLocalProvider(
        dev.yourstream.ui.core.LocalCardLook provides dev.yourstream.ui.core.CardLook(settings.layout.posterRadius?.let { it.dp }, settings.layout.hideLabels),
    ) {
        Surface(Modifier.fillMaxSize()) {
            val nav = rememberNavController()
            val navigator = remember(nav) { AppNavigator(nav) }
            val entry by nav.currentBackStackEntryAsState()
            val destination = entry?.destination
            val current = TopLevel.entries.firstOrNull { t -> destination?.hierarchy?.any { it.hasRoute(t.route::class) } == true }
            // The players and the first-run guide use the whole screen, without navigation.
            val fullScreen = destination?.hasRoute(PlayerRoute::class) == true || destination?.hasRoute(StreamPlayerRoute::class) == true ||
                destination?.hasRoute(FirstRunRoute::class) == true
            val graph = remember(nav) { movableContentOf { m: Modifier -> AppNavHost(nav, navigator, appVersion, m) } }
            val shell: ShellViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel()
            val indexing by shell.indexing.collectAsStateWithLifecycle()
            // First launch: the guided first run opens over Home (finishing or skipping it returns there).
            val openFirstRun by shell.openFirstRun.collectAsStateWithLifecycle()
            androidx.compose.runtime.LaunchedEffect(openFirstRun) {
                if (openFirstRun) { shell.firstRunOpened(); navigator.firstRun() }
            }
            if (fullScreen) graph(Modifier.fillMaxSize())
            else AdaptiveShell(layout, current, navigator::top, indexing, navigator::libraryStatus) { graph(it) }
            // A newer version on the Releases page: offered once per session (not over the player).
            if (!fullScreen && !androidx.compose.ui.platform.LocalInspectionMode.current) dev.yourstream.ui.screens.update.UpdatePrompt()
        }
    }
    }
    }
}

/**
 * Navigation chrome per layout, all with the same [MAIN_TABS]: bottom navigation bar (phone),
 * rail (tablet), drawer (large), TV drawer.
 * While indexing runs, its status floats at the bottom of every tab ([IndexingPill]).
 */
@Composable
fun AdaptiveShell(
    layout: WindowLayout,
    current: TopLevel?,
    onSelect: (TopLevel) -> Unit,
    indexing: dev.yourstream.ui.screens.IndexingStatus = dev.yourstream.ui.screens.IndexingStatus(),
    onIndexing: () -> Unit = {},
    content: @Composable (Modifier) -> Unit,
) {
    // A light tick when another tab is chosen (every navigation style goes through here).
    val haptics = dev.yourstream.ui.core.rememberHaptics()
    val pick: (TopLevel) -> Unit = { t -> if (t != current?.tab) haptics.perform(dev.yourstream.ui.core.Haptic.SELECT); onSelect(t) }
    val withStatus: @Composable (Modifier) -> Unit = { m ->
        androidx.compose.foundation.layout.Box(m) {
            content(Modifier.fillMaxSize())
            IndexingPill(indexing, onIndexing, Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(bottom = 8.dp))
        }
    }
    when (layout) {
        WindowLayout.COMPACT -> {
            val showBar = current != null
            val settings = dev.yourstream.ui.screens.settings.LocalAppSettings.current
            val floating = settings.layout.navStyle.floating(dev.yourstream.ui.core.LocalMangaStyle.current)
            if (floating) {
                FloatingShell(
                    current,
                    pick,
                    showBar,
                    settings.layout.navStyle == dev.yourstream.ui.screens.settings.NavStyle.ADAPTIVE ||
                        settings.layout.navStyle == dev.yourstream.ui.screens.settings.NavStyle.INK_DOCK,
                    indexing,
                    onIndexing,
                    content,
                )
                return
            }
            // A bar under the content on the main tabs (Classic Material bar); other pages
            // (details, players, settings pages) use the whole screen. Nothing floats over the lists,
            // so they need no extra bottom padding (LocalBottomClearance stays 0).
            Column(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background)) {
                // Status bar padding applied (and consumed) here, as the old scaffold did: Home has no
                // top bar of its own, and screens' top bars must not add it a second time. The
                // navigation bar takes the system navigation bar's inset when it is shown.
                androidx.compose.foundation.layout.Box(
                    Modifier.weight(1f).fillMaxWidth(),
                ) {
                    content(Modifier.fillMaxSize())
                    IndexingPill(indexing, onIndexing, Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(bottom = 8.dp))
                }
                if (showBar) MainNavigationBar(current, pick)
            }
        }

        WindowLayout.MEDIUM -> {
            val manga = dev.yourstream.ui.core.LocalMangaStyle.current
            Row(Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = if (manga) androidx.compose.material3.NavigationRailDefaults.ContainerColor else androidx.compose.material3.MaterialTheme.colorScheme.background,
                    modifier = Modifier.testTag("nav:rail"),
                ) {
                    MAIN_TABS.forEach { t ->
                        NavigationRailItem(
                            selected = t == current?.tab, onClick = { pick(t) },
                            icon = { Icon(t.icon, contentDescription = null) }, label = { Text(stringResource(t.label)) },
                            modifier = Modifier.focusHighlight().testTag("nav:${t.name}"),
                        )
                    }
                }
                if (!manga) {
                    androidx.compose.material3.VerticalDivider(
                        thickness = 0.5.dp,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.outlineVariant,
                    )
                }
                withStatus(
                    Modifier.weight(1f)
                        .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.statusBars)
                        .navigationBarsPadding(),
                )
            }
        }

        WindowLayout.EXPANDED -> {
            val manga = dev.yourstream.ui.core.LocalMangaStyle.current
            PermanentNavigationDrawer(
                drawerContent = {
                    PermanentDrawerSheet(
                        drawerContainerColor = if (manga) androidx.compose.material3.DrawerDefaults.standardContainerColor else androidx.compose.material3.MaterialTheme.colorScheme.background,
                        modifier = Modifier.width(240.dp).testTag("nav:drawer"),
                    ) {
                        MAIN_TABS.forEach { t ->
                            NavigationDrawerItem(
                                label = { Text(stringResource(t.label)) }, selected = t == current?.tab, onClick = { pick(t) },
                                icon = { Icon(t.icon, contentDescription = null) },
                                modifier = Modifier.padding(horizontal = 12.dp).focusHighlight().testTag("nav:${t.name}"),
                            )
                        }
                    }
                },
            ) {
                withStatus(
                    Modifier.fillMaxSize()
                        .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.statusBars)
                        .navigationBarsPadding(),
                )
            }
        }

        WindowLayout.TV -> TvShell(current, pick, withStatus)
    }
}

/** Compose for TV: a collapsible side drawer that opens when focus moves into it (D-pad left). */
@Composable
private fun TvShell(current: TopLevel?, onSelect: (TopLevel) -> Unit, content: @Composable (Modifier) -> Unit) {
    androidx.tv.material3.NavigationDrawer(
        drawerContent = {
            Column(Modifier.padding(12.dp).testTag("nav:tv")) {
                MAIN_TABS.forEach { t ->
                    TvNavigationDrawerItem(
                        selected = t == current?.tab, onClick = { onSelect(t) },
                        leadingContent = { androidx.tv.material3.Icon(t.icon, contentDescription = null) },
                        modifier = Modifier.testTag("nav:${t.name}"),
                    ) { androidx.tv.material3.Text(stringResource(t.label)) }
                }
            }
        },
    ) { content(Modifier.fillMaxSize()) }
}

/**
 * The phone's navigation, with the [MAIN_TABS]: the manga style's floating dock
 * ([FloatingInkDock]), the glass floating pill ([FloatingNavigationBar]), or the flat bar in
 * the classic style. Each item is a full-height tab ("tab" role, selected state for screen
 * readers). The style is chosen in Settings → Layout → Navigation bar (Adaptive: Floating Ink
 * Dock in the manga style, the glass floating bar otherwise; or Ink Dock, Always expanded, Always
 * compact, Classic). Tab names show under every icon, or only under the selected one; the names
 * stay in the accessibility tree either way.
 *
 * The classic bar is built from M3's own container colours, elevation, insets and
 * [NavigationBarItem]s, without the 8 dp gaps `NavigationBar` puts between items (with six tabs
 * they made tabs under 48 dp wide on 320 dp screens; kept for narrow screens and large fonts).
 */
@Composable
fun MainNavigationBar(
    current: TopLevel?,
    onSelect: (TopLevel) -> Unit,
    modifier: Modifier = Modifier,
    compactHint: Boolean = false,
    hazeState: HazeState? = null,
) {
    val settings = dev.yourstream.ui.screens.settings.LocalAppSettings.current
    val labels = settings.dockLabels
    val manga = dev.yourstream.ui.core.LocalMangaStyle.current
    // Settings → Layout → Navigation bar → Style: Adaptive, Ink Dock, Always expanded, Always
    // compact, Classic. Adaptive and Ink Dock float and shrink/expand while scrolling.
    when (settings.layout.navStyle) {
        dev.yourstream.ui.screens.settings.NavStyle.INK_DOCK -> { FloatingInkDock(current, onSelect, labels, modifier, compact = compactHint); return }
        dev.yourstream.ui.screens.settings.NavStyle.EXPANDED -> { FloatingNavigationBar(current, onSelect, labels, settings.layout.navGlow, modifier, hazeState = if (manga) null else hazeState); return }
        dev.yourstream.ui.screens.settings.NavStyle.COMPACT -> { FloatingNavigationBar(current, onSelect, labels, settings.layout.navGlow, modifier, compact = true, hazeState = if (manga) null else hazeState); return }
        dev.yourstream.ui.screens.settings.NavStyle.ADAPTIVE -> {
            if (manga) FloatingInkDock(current, onSelect, labels, modifier, compact = compactHint)
            else FloatingNavigationBar(current, onSelect, labels, settings.layout.navGlow, modifier, compact = compactHint, hazeState = hazeState)
            return
        }
        dev.yourstream.ui.screens.settings.NavStyle.CLASSIC -> Unit
    }
    // NuvioMobile's flat Classic bar: background fill, hairline top divider, clean icon (+ optional label) tabs.
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.background,
        modifier = modifier.fillMaxWidth().testTag("nav:bar"),
    ) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 0.5.dp, color = colors.outlineVariant)
            Row(
                Modifier.fillMaxWidth()
                    .windowInsetsPadding(androidx.compose.material3.NavigationBarDefaults.windowInsets)
                    .height(if (labels) 64.dp else 56.dp)
                    .selectableGroup(),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                MAIN_TABS.forEach { t ->
                    val selected = t == current?.tab
                    val tint = if (selected) colors.primary else colors.onSurfaceVariant
                    val name = stringResource(t.label)
                    Column(
                        Modifier.weight(1f).fillMaxHeight()
                            .selectable(selected = selected, onClick = { onSelect(t) }, role = androidx.compose.ui.semantics.Role.Tab)
                            .focusHighlight()
                            .testTag("nav:${t.name}"),
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                    ) {
                        Icon(t.icon, contentDescription = if (labels) null else name, tint = tint, modifier = Modifier.size(24.dp))
                        if (labels) {
                            Text(
                                name,
                                color = tint,
                                fontSize = 11.sp,
                                fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Phones with Nuvio's floating bar: the content runs behind the bar (lists end above it through
 * [dev.yourstream.ui.core.LocalBottomClearance]). [adaptive]: the bar shrinks to icons while the
 * content scrolls down and grows back when it scrolls up.
 */
@Composable
private fun FloatingShell(
    current: TopLevel?, onSelect: (TopLevel) -> Unit, showBar: Boolean, adaptive: Boolean,
    indexing: dev.yourstream.ui.screens.IndexingStatus, onIndexing: () -> Unit, content: @Composable (Modifier) -> Unit,
) {
    var compact by remember { androidx.compose.runtime.mutableStateOf(false) }
    val manga = dev.yourstream.ui.core.LocalMangaStyle.current
    val hazeState = rememberHazeState()
    // Back to full size on another tab.
    androidx.compose.runtime.LaunchedEffect(current) { compact = false }
    val connection = remember(adaptive) { AdaptiveBarScroll { compact = it }.takeIf { adaptive } ?: object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {} }
    val navInset = androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val reduced = dev.yourstream.ui.core.LocalReducedMotion.current
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background)) {
        androidx.compose.runtime.CompositionLocalProvider(
            dev.yourstream.ui.core.LocalBottomClearance provides (FloatingBarClearance + navInset),
        ) {
            androidx.compose.foundation.layout.Box(
                Modifier.fillMaxSize()
                    .then(if (!manga) Modifier.hazeSource(state = hazeState) else Modifier)
                    .nestedScroll(connection),
            ) {
                content(Modifier.fillMaxSize())
                IndexingPill(indexing, onIndexing, Modifier.align(androidx.compose.ui.Alignment.BottomCenter)
                    .padding(bottom = 8.dp + if (showBar) FloatingBarClearance + navInset else navInset))
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = showBar,
            enter = if (reduced) androidx.compose.animation.EnterTransition.None else androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(160)),
            exit = if (reduced) androidx.compose.animation.ExitTransition.None else androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)),
            modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter),
        ) {
            MainNavigationBar(
                current,
                onSelect,
                compactHint = compact,
                hazeState = if (manga) null else hazeState,
            )
        }
    }
}

/**
 * Adaptive bar, as in Nuvio: scrolling 60 px down folds the names away, 60 px up brings them
 * back. The distance adds up while the direction stays the same and starts over when it turns,
 * so small jitters and short flicks do not make the bar pump.
 */
internal class AdaptiveBarScroll(private val threshold: Float = 60f, private val onCompact: (Boolean) -> Unit) :
    androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
    private var travelled = 0f

    override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
        val dy = available.y
        if (dy != 0f) {
            if (travelled != 0f && (dy > 0f) != (travelled > 0f)) travelled = 0f
            travelled += dy
            if (travelled <= -threshold) { onCompact(true); travelled = 0f }
            else if (travelled >= threshold) { onCompact(false); travelled = 0f }
        }
        return androidx.compose.ui.geometry.Offset.Zero
    }

    override fun onPostScroll(
        consumed: androidx.compose.ui.geometry.Offset,
        available: androidx.compose.ui.geometry.Offset,
        source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
    ): androidx.compose.ui.geometry.Offset {
        if (consumed.y == 0f && available.y > 0f) {
            travelled = 0f
            onCompact(false)
        }
        return androidx.compose.ui.geometry.Offset.Zero
    }
}
