package dev.yourstream.ui.screens.browse

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import dev.yourstream.library.api.LibraryKind
import dev.yourstream.library.api.LibrarySort
import dev.yourstream.library.api.WatchFilter
import dev.yourstream.ui.core.ChipOption
import dev.yourstream.ui.core.EmptyKind
import dev.yourstream.ui.core.EmptyState
import dev.yourstream.ui.core.LocalDimens
import dev.yourstream.ui.core.PagedContent
import dev.yourstream.ui.core.PagedMediaGrid
import dev.yourstream.ui.core.ScreenScaffold
import dev.yourstream.ui.core.SkeletonGrid
import dev.yourstream.ui.core.MenuChip
import dev.yourstream.ui.core.focusHighlight
import dev.yourstream.ui.core.styledFilterChipBorder
import dev.yourstream.ui.core.styledFilterChipColors
import dev.yourstream.ui.core.styledFilterChipShape
import dev.yourstream.ui.screens.R
import dev.yourstream.ui.screens.Tile
import dev.yourstream.ui.screens.navigation.OpenTarget
import dev.yourstream.ui.screens.tileActions
import dev.yourstream.ui.screens.tileCard

@Composable
fun LibraryRoute(onOpen: (OpenTarget) -> Unit, vm: LibraryViewModel = hiltViewModel()) = BrowseRoute(R.string.nav_library, EmptyKind.MY_LIBRARY_EMPTY, vm, onOpen)

@Composable
fun MoviesRoute(onOpen: (OpenTarget) -> Unit, vm: MoviesViewModel = hiltViewModel()) = BrowseRoute(R.string.nav_movies, EmptyKind.LIBRARY_EMPTY, vm, onOpen)

@Composable
fun SeriesRoute(onOpen: (OpenTarget) -> Unit, vm: SeriesViewModel = hiltViewModel()) = BrowseRoute(R.string.nav_series, EmptyKind.LIBRARY_EMPTY, vm, onOpen)

@Composable
fun UntitledRoute(onOpen: (OpenTarget) -> Unit, onBack: () -> Unit, vm: UntitledViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    BrowseScreen(stringResource(R.string.untitled_title), EmptyKind.LIBRARY_EMPTY, state, vm.items.collectAsLazyPagingItems(kotlinx.coroutines.Dispatchers.Main.immediate), vm::onAction, onOpen, onBack = onBack,
        intro = stringResource(R.string.untitled_intro))
}

@Composable
fun RecentlyAddedRoute(onOpen: (OpenTarget) -> Unit, vm: RecentlyAddedViewModel = hiltViewModel()) = BrowseRoute(R.string.nav_recent, EmptyKind.LIBRARY_EMPTY, vm, onOpen)

@Composable
private fun BrowseRoute(@StringRes title: Int, empty: EmptyKind, vm: BrowseViewModel, onOpen: (OpenTarget) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    BrowseScreen(stringResource(title), empty, state, vm.items.collectAsLazyPagingItems(kotlinx.coroutines.Dispatchers.Main.immediate), vm::onAction, onOpen)
}

/**
 * A library grid: title with count, one row of filter chips, posters. Empty: [empty] (or "no
 * results" when filters are set, with the filters still there to undo them). Loading: skeletons.
 */
@Composable
fun BrowseScreen(
    title: String, empty: EmptyKind, state: BrowseUiState, items: LazyPagingItems<Tile>, onAction: (BrowseAction) -> Unit, onOpen: (OpenTarget) -> Unit,
    onBack: (() -> Unit)? = null, intro: String? = null,
) {
    // Only show filters once count is known > 0 (or filters are active), avoiding a flash before resolving to 0.
    val showFilters = state.filters.isFiltered || (state.count ?: 0) > 0
    val count = state.count?.takeIf { showFilters }?.let { pluralStringResource(R.plurals.titles_count, it, it) }
    val actions = tileActions({ onAction(BrowseAction.Tile(it)) }, onOpen)
    val card = tileCard()
    val emptyKind = if (state.filters.isFiltered) EmptyKind.NO_RESULTS else empty
    ScreenScaffold(title, count = count, onBack = onBack) {
        Column(Modifier.fillMaxSize()) {
            intro?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = LocalDimens.current.gutter).padding(bottom = 8.dp).testTag("browse-intro"))
            }
            if (showFilters) FilterBar(state, onAction)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                PagedContent(
                    items = items,
                    empty = emptyKind,
                    modifier = Modifier.fillMaxSize(),
                    loading = {
                        when {
                            state.count == 0 -> EmptyState(emptyKind, Modifier.fillMaxSize())
                            state.count == null -> Box(Modifier.fillMaxSize())
                            else -> SkeletonGrid(modifier = Modifier.fillMaxSize())
                        }
                    },
                ) { paged ->
                    PagedMediaGrid(paged, card, { onOpen(it.open) }, actions = actions)
                }
            }
        }
    }
}

/** Sort, watch status and kind in one horizontally scrolling row of same-height chips. */
@Composable
private fun FilterBar(state: BrowseUiState, onAction: (BrowseAction) -> Unit) {
    val c = state.controls
    if (!c.kind && !c.sort && !c.watch && !c.playable) return
    val f = state.filters
    val chipShape = styledFilterChipShape()
    val chipColors = styledFilterChipColors()
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = LocalDimens.current.gutter).padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (c.sort) {
            val sorts = listOf(
                ChipOption(LibrarySort.RECENTLY_ADDED, stringResource(R.string.sort_added)), ChipOption(LibrarySort.TITLE, stringResource(R.string.sort_title)),
                ChipOption(LibrarySort.YEAR, stringResource(R.string.sort_year)), ChipOption(LibrarySort.RECENTLY_WATCHED, stringResource(R.string.sort_watched)),
                ChipOption(LibrarySort.SIZE, stringResource(R.string.sort_size)),
            )
            MenuChip(sorts.first { it.value == f.sort }.label, sorts, f.sort, { onAction(BrowseAction.SetSort(it)) }, tag = "sort")
        }
        if (c.watch) {
            val statuses = listOf(
                ChipOption(WatchFilter.ANY, stringResource(R.string.watch_any)), ChipOption(WatchFilter.UNWATCHED, stringResource(R.string.watch_unwatched)),
                ChipOption(WatchFilter.IN_PROGRESS, stringResource(R.string.watch_in_progress)), ChipOption(WatchFilter.WATCHED, stringResource(R.string.watch_watched)),
            )
            val label = if (f.watch == WatchFilter.ANY) stringResource(R.string.watch_label) else statuses.first { it.value == f.watch }.label
            MenuChip(label, statuses, f.watch, { onAction(BrowseAction.SetWatch(it)) }, highlighted = f.watch != WatchFilter.ANY, tag = "watch")
        }
        if (c.playable) {
            // Titles whose files were deleted stay in "My library" for their progress; shown on demand.
            FilterChip(
                selected = f.playableOnly, onClick = { onAction(BrowseAction.SetPlayableOnly(!f.playableOnly)) },
                label = { Text(stringResource(R.string.filter_playable_only), maxLines = 1) },
                shape = chipShape,
                colors = chipColors,
                border = styledFilterChipBorder(f.playableOnly),
                modifier = Modifier.focusHighlight(chipShape).testTag("playable-only"),
            )
        }
        if (c.kind) {
            if (c.sort || c.watch || c.playable) VerticalDivider(Modifier.height(24.dp), color = MaterialTheme.colorScheme.outlineVariant)
            listOf(
                ChipOption<LibraryKind?>(null, stringResource(R.string.filter_all)), ChipOption(LibraryKind.MOVIE, stringResource(R.string.nav_movies)),
                ChipOption(LibraryKind.SERIES, stringResource(R.string.nav_series)), ChipOption(LibraryKind.VIDEO, stringResource(R.string.filter_videos)),
            ).forEach { o ->
                val selected = f.kind == o.value
                FilterChip(
                    selected = selected, onClick = { onAction(BrowseAction.SetKind(o.value)) }, label = { Text(o.label, maxLines = 1) },
                    shape = chipShape,
                    colors = chipColors,
                    border = styledFilterChipBorder(selected),
                    modifier = Modifier.focusHighlight(chipShape).testTag("segment:${o.label}"),
                )
            }
        }
    }
}
