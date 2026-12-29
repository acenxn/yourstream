package dev.yourstream.ui.screens.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import dev.yourstream.ui.core.CardStyle
import dev.yourstream.ui.core.EmptyKind
import dev.yourstream.ui.core.EmptyState
import dev.yourstream.ui.core.ErrorState
import dev.yourstream.ui.core.HeroBanner
import dev.yourstream.ui.core.HeroModel
import dev.yourstream.ui.core.LocalDimens
import dev.yourstream.ui.core.LocalWindowLayout
import dev.yourstream.ui.core.MediaRow
import dev.yourstream.ui.core.PagedMediaRow
import dev.yourstream.ui.core.SkeletonHero
import dev.yourstream.ui.core.SkeletonRow
import dev.yourstream.ui.core.UiState
import dev.yourstream.ui.core.focusHighlight
import dev.yourstream.ui.core.inkPanel
import dev.yourstream.ui.screens.R
import dev.yourstream.ui.screens.Tile
import dev.yourstream.ui.screens.navigation.OpenTarget
import dev.yourstream.ui.screens.tileActions
import dev.yourstream.ui.screens.tileCard

/** Paged rows of Home; collected by the route, passed in so the screen stays testable. */
class HomeRows(
    val recentlyAdded: LazyPagingItems<Tile>,
    val series: LazyPagingItems<Tile>? = null,
)

@Composable
fun HomeRoute(onOpen: (OpenTarget) -> Unit, onSeeAll: (HomeSection) -> Unit, onSignIn: () -> Unit, onChooseSources: () -> Unit, vm: HomeViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val rows = HomeRows(vm.recentlyAdded.collectAsLazyPagingItems())
    HomeScreen(state, rows, vm::onAction, onOpen, onSeeAll, onSignIn, onChooseSources)
}

/** Stateless: renders [HomeUiState] + [HomeRows]; every user intent goes out through the callbacks. */
@Composable
fun HomeScreen(
    state: HomeUiState,
    rows: HomeRows,
    onAction: (HomeAction) -> Unit,
    onOpen: (OpenTarget) -> Unit,
    onSeeAll: (HomeSection) -> Unit,
    onSignIn: () -> Unit,
    onChooseSources: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        // Pinned above the rows: what indexing is doing (the rows below update live).
        // Indexing progress floats above the navigation on every tab (IndexingPill).
        HomeContent(state, rows, onAction, onOpen, onSeeAll, onSignIn, onChooseSources)
    }
}

@Composable
private fun HomeContent(
    state: HomeUiState,
    rows: HomeRows,
    onAction: (HomeAction) -> Unit,
    onOpen: (OpenTarget) -> Unit,
    onSeeAll: (HomeSection) -> Unit,
    onSignIn: () -> Unit,
    onChooseSources: () -> Unit,
) {
    val blocking = state.blocking
    val statusTop = androidx.compose.foundation.layout.WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val manga = dev.yourstream.ui.core.LocalMangaStyle.current
    // Settings → Layout → Home rows.
    val shown = dev.yourstream.ui.screens.settings.LocalAppSettings.current.homeRows
    val layout = dev.yourstream.ui.screens.settings.LocalAppSettings.current.layout
    val movies = stringResource(R.string.nav_movies)
    val seriesLabel = stringResource(R.string.nav_series)
    // Settings → Layout → Home layout: "Popular · Movies", and titles not out yet left out.
    val catalogs = (if (shown.catalogs) state.catalogs else emptyList()).map { c ->
        val type = when (c.type) { dev.yourstream.catalog.api.CatalogType.MOVIE -> movies; dev.yourstream.catalog.api.CatalogType.SERIES -> seriesLabel; null -> null }
        c.copy(
            title = if (layout.showCatalogType && type != null) "${c.title} · $type" else c.title,
            tiles = if (layout.hideUnreleased) c.tiles.filter { it.card.key !in c.unreleased } else c.tiles,
        )
    }.filter { it.tiles.isNotEmpty() }
    if (blocking != null) {
        val setupAction = when (blocking) {
            EmptyKind.NOT_SIGNED_IN -> onSignIn
            EmptyKind.NO_SOURCES -> onChooseSources
            else -> null
        }
        val waiting = shown.catalogs && state.catalogsLoading
        if (catalogs.isEmpty() && !waiting) {
            EmptyState(blocking, Modifier.statusBarsPadding().testTag("home"), onAction = setupAction)
            return
        }
        // Nothing of your own yet: the add-on catalogs are still there to browse, under a short
        // panel that says what to do next (sign in, choose chats).
        val card = tileCard()
        val actions = tileActions({ onAction(HomeAction.Tile(it)) }, onOpen)
        LazyColumn(
            Modifier.fillMaxSize().testTag("home"),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(top = statusTop + 16.dp, bottom = 32.dp + dev.yourstream.ui.core.LocalBottomClearance.current),
            verticalArrangement = Arrangement.spacedBy(LocalDimens.current.rowGap),
        ) {
            item(key = "setup") { SetupPanel(blocking, setupAction) }
            catalogs.forEach { c ->
                item(key = c.key) { MediaRow(c.title, c.tiles, card, { onOpen(it.open) }, actions = actions) }
            }
            // The add-on rows are on their way: placeholders where they will appear.
            if (catalogs.isEmpty() && waiting) items(2, key = { "catalog-loading-$it" }) { SkeletonRow(modifier = Modifier.testTag("home-catalogs-loading")) }
        }
        return
    }
    val actions = tileActions({ onAction(HomeAction.Tile(it)) }, onOpen)
    val card = tileCard()
    val heroFocus = remember { FocusRequester() }
    val d = LocalDimens.current
    val fullBleedHero = !manga && state.banner == null && shown.hero && (state.heroSlides.isNotEmpty() || state.heroLoading)
    LazyColumn(
        Modifier.fillMaxSize().testTag("home"),
        // The Classic hero carousel starts at the very top (edge-to-edge behind the status bar, like Nuvio's).
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            top = if (fullBleedHero) 0.dp else statusTop + if (LocalWindowLayout.current.isTv) 32.dp else 16.dp,
            bottom = 32.dp + dev.yourstream.ui.core.LocalBottomClearance.current,
        ),
        verticalArrangement = Arrangement.spacedBy(d.rowGap),
    ) {
        state.banner?.let { b -> item(key = "banner") { Banner(b, onSignIn, onChooseSources) } }
        // Settings → Layout → Home layout → Hero catalogs: a carousel from them, else the library hero.
        if (shown.hero && state.heroSlides.isNotEmpty()) item(key = "hero-carousel") { HeroCarousel(state.heroSlides, onOpen, primaryFocus = heroFocus) }
        // Still asking the hero catalogs: keep their space empty rather than flash the library hero.
        else if (shown.hero && state.heroLoading) item(key = "hero-carousel") { HeroCarouselPlaceholder() }
        else if (shown.hero) item(key = "hero") {
            when (val h = state.hero) {
                UiState.Loading -> SkeletonHero()
                is UiState.Content -> HeroBanner(heroModel(h.value), { onOpen(h.value.primary) }, { onOpen(h.value.secondary) }, primaryFocus = heroFocus)
                else -> Unit
            }
        }
        if (shown.continueWatching) continueWatching(state.continueWatching, card, actions, onOpen, onSeeAll, onAction, layout)
        // Your newest Telegram files (the add-on rows below are catalogs; a title you also have on
        // Telegram carries a badge there). The Series row is gone (the user's decision, 0.12).
        if (shown.recentlyAdded) paged("recent", R.string.home_recently_added, rows.recentlyAdded, HomeSection.RECENTLY_ADDED, card, actions, onOpen, onSeeAll,
            tag = R.string.home_from_telegram)
        // Catalog add-ons (Settings → Add-ons): information only; titles in the library open their details.
        catalogs.forEach { c ->
            item(key = c.key) { MediaRow(c.title, c.tiles, card, { onOpen(it.open) }, actions = actions) }
        }
    }
    // Remote users start on the hero's main button.
    val hasHero = shown.hero && (state.heroSlides.isNotEmpty() || state.hero is UiState.Content)
    LaunchedEffect(hasHero) { if (hasHero) runCatching { heroFocus.requestFocus() } }
}

@Composable
private fun heroModel(h: HeroItem) = HeroModel(
    key = h.key, title = h.title,
    eyebrow = stringResource(if (h.kind == HeroItem.Kind.CONTINUE) R.string.home_continue else R.string.hero_new),
    meta = listOfNotNull(h.episodeLabel, h.meta).joinToString(" · ").ifEmpty { null },
    posterUrl = h.posterUrl, progress = h.progress,
    primaryLabel = when {
        h.kind == HeroItem.Kind.NEW && h.primary is OpenTarget.Details -> stringResource(R.string.action_episodes)
        h.kind == HeroItem.Kind.NEW -> stringResource(R.string.action_play)
        h.episodeLabel != null -> stringResource(R.string.action_resume_episode, h.episodeLabel)
        else -> stringResource(R.string.action_resume)
    },
    secondaryLabel = stringResource(R.string.action_more_info),
)

private fun LazyListScope.continueWatching(
    state: UiState<List<Tile>>, card: (Tile) -> dev.yourstream.ui.core.MediaCardModel, actions: (Tile) -> List<dev.yourstream.ui.core.CardAction>,
    onOpen: (OpenTarget) -> Unit, onSeeAll: (HomeSection) -> Unit, onAction: (HomeAction) -> Unit,
    layout: dev.yourstream.ui.screens.settings.LayoutSettings,
) {
    // Settings → Layout → Continue Watching: card style, and what a tap does.
    val style = if (layout.continueStyle == dev.yourstream.ui.screens.settings.ContinueStyle.POSTER) CardStyle.POSTER else CardStyle.WIDE
    val open: (Tile) -> OpenTarget = { t ->
        if (layout.continueOpens == dev.yourstream.ui.screens.settings.ContinueOpens.DETAILS && t.itemId != null) OpenTarget.Details(t.itemId) else t.open
    }
    item(key = "continue") {
        when (state) {
            UiState.Loading -> SkeletonRow(stringResource(R.string.home_continue), style)
            is UiState.Content -> MediaRow(stringResource(R.string.home_continue), state.value, card, { onOpen(open(it)) },
                style = style, actions = actions, onSeeAll = { onSeeAll(HomeSection.CONTINUE_WATCHING) })
            is UiState.Error -> ErrorState(state.error, Modifier.fillMaxWidth().padding(16.dp)) { onAction(HomeAction.Retry) }
            is UiState.Empty -> Unit
        }
    }
}

private fun LazyListScope.paged(
    key: String, title: Int, items: LazyPagingItems<Tile>, section: HomeSection,
    card: (Tile) -> dev.yourstream.ui.core.MediaCardModel, actions: (Tile) -> List<dev.yourstream.ui.core.CardAction>,
    onOpen: (OpenTarget) -> Unit, onSeeAll: (HomeSection) -> Unit, tag: Int? = null,
) {
    item(key = key) { PagedMediaRow(stringResource(title), items, card, { onOpen(it.open) }, actions = actions, onSeeAll = { onSeeAll(section) }, tag = tag?.let { stringResource(it) }) }
}

@Composable
private fun Banner(banner: HomeBanner, onSignIn: () -> Unit, onChooseSources: () -> Unit) {
    val (text, action) = when (banner) {
        HomeBanner.NOT_SIGNED_IN -> stringResource(R.string.home_banner_signed_out) to onSignIn
        HomeBanner.NO_SOURCES -> stringResource(R.string.home_banner_no_sources) to onChooseSources
        HomeBanner.OFFLINE -> stringResource(R.string.home_banner_offline) to null
    }
    val m = Modifier.padding(horizontal = LocalDimens.current.gutter).testTag("banner")
    if (action != null) {
        AssistChip(onClick = action, label = { Text(text) }, leadingIcon = { Icon(Icons.Filled.Info, contentDescription = null) }, modifier = m.focusHighlight())
    } else {
        // Information only: not a button (screen readers would announce an action that does nothing).
        androidx.compose.foundation.layout.Row(m, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Icon(Icons.Filled.Info, contentDescription = null, tint = androidx.compose.material3.MaterialTheme.colorScheme.primary)
            Text(text, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

/** "Indexing 2 chats · 134 files found" with progress. Status only. */
/** "Sign in to watch your own videos" above the catalogs, while the library is still empty. */
@Composable
private fun SetupPanel(kind: EmptyKind, action: (() -> Unit)?) {
    val d = LocalDimens.current
    val (title, message, button) = when (kind) {
        EmptyKind.NOT_SIGNED_IN -> Triple(R.string.home_setup_sign_in_title, R.string.home_setup_sign_in_message, R.string.home_setup_sign_in)
        EmptyKind.NO_SOURCES -> Triple(R.string.home_setup_sources_title, R.string.home_setup_sources_message, R.string.home_setup_sources)
        else -> Triple(R.string.home_setup_indexing_title, R.string.home_setup_indexing_message, null)
    }
    androidx.compose.material3.Surface(
        color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainer,
        shape = androidx.compose.material3.MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = d.gutter)
            .inkPanel(androidx.compose.material3.MaterialTheme.shapes.large).testTag("home-setup"),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(title), style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
            Text(stringResource(message), style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
            if (button != null && action != null) {
                androidx.compose.material3.Button(onClick = action, modifier = Modifier.padding(top = 4.dp).focusHighlight().testTag("home-setup-action")) {
                    Text(stringResource(button))
                }
            }
        }
    }
}
