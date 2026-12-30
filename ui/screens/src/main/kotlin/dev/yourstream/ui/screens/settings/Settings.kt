package dev.yourstream.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.yourstream.core.language.LanguageCatalog
import dev.yourstream.media.api.MediaIndexRepository
import dev.yourstream.playback.tracks.TrackPreferenceStore
import dev.yourstream.telegram.api.TelegramAuthManager
import dev.yourstream.telegram.api.TelegramUserRepository
import dev.yourstream.telegram.api.model.AuthState
import dev.yourstream.ui.core.LocalDimens
import dev.yourstream.ui.core.LocalMangaStyle
import dev.yourstream.ui.core.ScreenScaffold
import dev.yourstream.ui.core.focusHighlight
import dev.yourstream.ui.core.inkPanel
import dev.yourstream.ui.screens.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The settings hub: one summary line per section. */
data class SettingsUiState(
    val signedInAs: String? = null,
    val signedIn: Boolean = false,
    val enabledSources: Int = 0,
    val languages: String = "",
    /** Multi-device progress sync: on/off (it is optional and off until the user turns it on). */
    val syncOn: Boolean = false,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    auth: TelegramAuthManager,
    users: TelegramUserRepository,
    index: MediaIndexRepository,
    private val tracks: TrackPreferenceStore,
    sync: dev.yourstream.sync.ProgressSync,
) : ViewModel() {
    private val languages = MutableStateFlow("")

    val state: StateFlow<SettingsUiState> = combine(auth.state, users.currentUser, index.observeChats(), languages, sync.status) { a, user, chats, langs, syncStatus ->
        SettingsUiState(
            signedInAs = user?.let { listOf(it.firstName, it.lastName).filter(String::isNotBlank).joinToString(" ").ifEmpty { it.username } },
            signedIn = a == AuthState.Ready,
            // Telegram chats only: folders on the device have their own row.
            enabledSources = chats.count { it.enabled && !dev.yourstream.media.api.LocalSourceIds.isLocal(it.chatId) },
            languages = langs,
            syncOn = syncStatus.enabled,
        )
    }.catch { emit(SettingsUiState()) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    /** Called when the hub is shown again (the languages screen may have changed them). */
    fun refresh() = viewModelScope.launch {
        val p = runCatching { tracks.preferences() }.getOrNull() ?: return@launch
        languages.value = (p.audio.take(3).map(LanguageCatalog::displayName)).joinToString(", ")
    }
}

@Composable
fun SettingsRoute(
    appVersion: String?, onAccount: () -> Unit, onSources: () -> Unit, onLanguages: () -> Unit,
    more: SettingsLinks = SettingsLinks(),
    /** Null: the hub; else that category's page. */
    page: SettingsPage? = null,
    onPage: (SettingsPage) -> Unit = {},
    onBack: () -> Unit = {},
    vm: SettingsViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.refresh() }
    val updates: dev.yourstream.ui.screens.update.UpdateViewModel = hiltViewModel()
    val update by updates.state.collectAsStateWithLifecycle()
    val prefsVm: AppPreferencesViewModel = hiltViewModel()
    val prefs by prefsVm.settings.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val resetDone = stringResource(R.string.settings_reset_done)
    val secured = androidx.compose.runtime.remember { dev.yourstream.core.network.SecureDns.securedHosts().sorted() }
    val indexingVm: IndexingSettingsViewModel = hiltViewModel()
    val indexing by indexingVm.policy.collectAsStateWithLifecycle()
    val homeCatalogsVm: HomeCatalogsViewModel = hiltViewModel()
    val homeCatalogs by homeCatalogsVm.catalogs.collectAsStateWithLifecycle()
    val host = SettingsHost(
        state, appVersion, prefs, { new -> prefsVm.update { new } }, onAccount, onSources, onLanguages, more,
        updateLine = dev.yourstream.ui.screens.update.updateSummary(updates.installedVersion, update),
        onUpdate = {
            when (update) {
                is dev.yourstream.ui.screens.update.UpdateState.Available, is dev.yourstream.ui.screens.update.UpdateState.NeedsPermission -> updates.install()
                is dev.yourstream.ui.screens.update.UpdateState.Downloading, is dev.yourstream.ui.screens.update.UpdateState.Installing,
                dev.yourstream.ui.screens.update.UpdateState.Checking -> Unit
                else -> updates.check()
            }
        },
        onSourceCode = {
            runCatching {
                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(SOURCE_URL)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        },
        onReset = {
            prefsVm.reset()
            android.widget.Toast.makeText(context, resetDone, android.widget.Toast.LENGTH_SHORT).show()
        },
        securedHosts = secured,
        indexing = indexing,
        onIndexing = { indexingVm.set(it) },
        onPage = onPage,
        homeCatalogs = HomeCatalogsHost(
            catalogs = homeCatalogs,
            onSetShown = homeCatalogsVm::setShown,
            onMove = homeCatalogsVm::move,
            onRename = homeCatalogsVm::rename,
            onReset = homeCatalogsVm::reset,
            onSetHero = homeCatalogsVm::setHero,
        ),
    )
    if (page == null) SettingsScreen(host, onPage) else SettingsPageScreen(page, host, onBack)
}

private const val SOURCE_URL = "https://github.com/Deepakraj1207/yourstream"

/** The advanced screens reachable from Settings. */
data class SettingsLinks(
    val libraryStatus: (() -> Unit)? = null,
    val stats: (() -> Unit)? = null,
    val sync: (() -> Unit)? = null,
    val addons: (() -> Unit)? = null,
    val tmdb: (() -> Unit)? = null,
    /** The guided first run, opened again. */
    val setupGuide: (() -> Unit)? = null,
    /** Settings → Advanced → Storage. */
    val storage: (() -> Unit)? = null,
    /** Settings → Content → Files on this device. */
    val localFiles: (() -> Unit)? = null,
)

/**
 * Everything the settings hub and its pages show, and where their rows lead: one bundle, so the
 * hub, every page and the search results render the same rows.
 */
data class SettingsHost(
    val state: SettingsUiState = SettingsUiState(),
    val appVersion: String? = null,
    val prefs: AppSettings = AppSettings(),
    val onPrefs: (AppSettings) -> Unit = {},
    val onAccount: () -> Unit = {},
    val onSources: () -> Unit = {},
    val onLanguages: () -> Unit = {},
    val links: SettingsLinks = SettingsLinks(),
    /** "Version 0.4.0 · Up to date", "Update to 0.5.0"; null shows the plain version. */
    val updateLine: String? = null,
    val onUpdate: (() -> Unit)? = null,
    val onSourceCode: (() -> Unit)? = null,
    val onReset: (() -> Unit)? = null,
    /** Hosts resolved through DNS over HTTPS right now (Integrations → Secure DNS). */
    val securedHosts: List<String> = emptyList(),
    /** When background indexing may run (Content & discovery → Indexing). */
    val indexing: dev.yourstream.media.api.model.IndexingPolicy = dev.yourstream.media.api.model.IndexingPolicy(),
    val onIndexing: (dev.yourstream.media.api.model.IndexingPolicy) -> Unit = {},
    /** Opens another Settings page (Layout's own pages). */
    val onPage: (SettingsPage) -> Unit = {},
    /** Home catalog controls hoisted from Hilt so SettingsPageScreen stays pure in tests. */
    val homeCatalogs: HomeCatalogsHost? = null,
)

/** The indexing policy for Settings (it lives with the indexer: background workers read it). */
@HiltViewModel
class IndexingSettingsViewModel @Inject constructor(private val indexer: dev.yourstream.media.api.MediaIndexer) : ViewModel() {
    val policy: StateFlow<dev.yourstream.media.api.model.IndexingPolicy> = indexer.policy
    fun set(policy: dev.yourstream.media.api.model.IndexingPolicy) = viewModelScope.launch { runCatching { indexer.setPolicy(policy) } }
}

/**
 * YourStream's Bento Control Deck settings hub: a compact profile banner with live status pills,
 * modular 2-column category tiles, a full-width Playback hero tile, quick action tiles, and a
 * 3-up utility row. Search expands from the top-right action button and renders inline controls.
 */
@Composable
fun SettingsScreen(host: SettingsHost, onPage: (SettingsPage) -> Unit = {}) {
    var query by rememberSaveable { mutableStateOf("") }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<SettingsDialog?>(null) }
    val rows = SettingsRows(host) { dialog = it }
    val results = searchResults(query, host)
    val noMatch = stringResource(R.string.settings_search_none, query.trim())
    val manga = LocalMangaStyle.current
    val colors = MaterialTheme.colorScheme
    val searchActive = searchOpen || query.isNotEmpty()
    val appearanceBadge = when {
        host.prefs.amoledBlack -> stringResource(R.string.settings_pill_amoled)
        host.prefs.theme == ThemeMode.SYSTEM -> stringResource(R.string.settings_theme_system_short)
        else -> themeLabel(host.prefs.theme)
    }
    val contentBadge = if (host.state.enabledSources > 0) {
        pluralStringResource(R.plurals.indexing_pill_chats, host.state.enabledSources, host.state.enabledSources)
    } else null
    val integrationsBadge = stringResource(
        if (host.prefs.secureDns || host.prefs.secureDnsFallback) R.string.settings_pill_doh_on else R.string.settings_pill_direct,
    )
    val contentSubtitle = pageSummary(SettingsPage.CONTENT, host)
    val aboutSubtitle = host.appVersion?.let { stringResource(R.string.settings_version, it) } ?: pageSummary(SettingsPage.ABOUT, host)

    ScreenScaffold(
        title = stringResource(R.string.nav_settings),
        actions = {
            IconButton(
                onClick = {
                    if (searchActive) {
                        searchOpen = false
                        query = ""
                    } else {
                        searchOpen = true
                    }
                },
                modifier = Modifier
                    .focusHighlight(CircleShape)
                    .testTag("settings-search-toggle"),
            ) {
                Surface(
                    shape = CircleShape,
                    color = colors.surfaceContainerHigh,
                    border = if (manga) null else BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.7f)),
                    modifier = Modifier.size(40.dp).inkPanel(CircleShape),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (searchActive) Icons.Filled.Clear else Icons.Filled.Search,
                            contentDescription = stringResource(if (searchActive) R.string.settings_search_close else R.string.settings_search_hint),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            if (searchActive) {
                SearchField(
                    query = query,
                    autoFocus = searchOpen,
                    modifier = Modifier
                        .widthIn(max = 760.dp)
                        .fillMaxWidth()
                        .padding(horizontal = LocalDimens.current.gutter, vertical = 4.dp),
                ) { query = it }
            }
            SettingsList(modifier = Modifier.weight(1f)) {
                if (query.isBlank()) {
                    item(key = "profile") { BentoHubProfileCard(host) }
                    item(key = "bento-look") {
                        Row(
                            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max).padding(top = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            BentoCategoryTile(
                                title = stringResource(SettingsPage.APPEARANCE.title),
                                subtitle = styleLabel(host.prefs.style),
                                iconSlot = { BentoThemeSwatches() },
                                badge = appearanceBadge,
                                tag = "settings-page:${SettingsPage.APPEARANCE.name}",
                                onClick = { onPage(SettingsPage.APPEARANCE) },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            BentoCategoryTile(
                                title = stringResource(SettingsPage.LAYOUT.title),
                                subtitle = stringResource(SettingsPage.LAYOUT.detail),
                                iconSlot = { Icon(SettingsPage.LAYOUT.icon, contentDescription = null, modifier = Modifier.size(22.dp)) },
                                badge = navStyleLabel(host.prefs.layout.navStyle),
                                tag = "settings-page:${SettingsPage.LAYOUT.name}",
                                onClick = { onPage(SettingsPage.LAYOUT) },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                    }
                    item(key = "bento-playback") {
                        BentoPlaybackHeroTile(host) { onPage(SettingsPage.PLAYBACK) }
                    }
                    item(key = "bento-watch") {
                        Row(
                            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            BentoCategoryTile(
                                title = stringResource(SettingsPage.CONTENT.title),
                                subtitle = contentSubtitle,
                                iconSlot = { Icon(SettingsPage.CONTENT.icon, contentDescription = null, modifier = Modifier.size(22.dp)) },
                                badge = contentBadge,
                                tag = "settings-page:${SettingsPage.CONTENT.name}",
                                onClick = { onPage(SettingsPage.CONTENT) },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            BentoCategoryTile(
                                title = stringResource(SettingsPage.INTEGRATIONS.title),
                                subtitle = stringResource(SettingsPage.INTEGRATIONS.detail),
                                iconSlot = { Icon(SettingsPage.INTEGRATIONS.icon, contentDescription = null, modifier = Modifier.size(22.dp)) },
                                badge = integrationsBadge,
                                tag = "settings-page:${SettingsPage.INTEGRATIONS.name}",
                                onClick = { onPage(SettingsPage.INTEGRATIONS) },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                    }
                    if (host.links.sync != null || host.links.storage != null) {
                        item(key = "bento-quick") {
                            Row(
                                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                host.links.sync?.let { openSync ->
                                    BentoCategoryTile(
                                        title = stringResource(R.string.settings_sync),
                                        subtitle = stringResource(if (host.state.syncOn) R.string.settings_sync_short_on else R.string.settings_sync_short_off),
                                        iconSlot = { Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(22.dp)) },
                                        badge = stringResource(if (host.state.syncOn) R.string.settings_pill_on else R.string.settings_pill_off),
                                        tag = "settings-sync",
                                        onClick = openSync,
                                        modifier = Modifier.weight(1f).fillMaxHeight(),
                                    )
                                }
                                host.links.storage?.let { openStorage ->
                                    BentoCategoryTile(
                                        title = stringResource(R.string.settings_clear_cache),
                                        subtitle = stringResource(R.string.settings_storage),
                                        iconSlot = { Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(22.dp)) },
                                        badge = null,
                                        tag = "settings-clear-cache",
                                        onClick = openStorage,
                                        modifier = Modifier.weight(1f).fillMaxHeight(),
                                    )
                                }
                            }
                        }
                    }
                    item(key = "bento-utility") {
                        Row(
                            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            host.links.stats?.let { openStats ->
                                BentoUtilityTile(
                                    title = stringResource(R.string.settings_stats_short),
                                    subtitle = stringResource(R.string.settings_stats_tile_detail),
                                    icon = Icons.Filled.DateRange,
                                    tag = "settings-stats",
                                    onClick = openStats,
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                )
                            }
                            BentoUtilityTile(
                                title = stringResource(SettingsPage.ADVANCED.title),
                                subtitle = stringResource(R.string.settings_advanced_tile_detail),
                                icon = SettingsPage.ADVANCED.icon,
                                tag = "settings-page:${SettingsPage.ADVANCED.name}",
                                onClick = { onPage(SettingsPage.ADVANCED) },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            BentoUtilityTile(
                                title = stringResource(SettingsPage.ABOUT.title),
                                subtitle = aboutSubtitle,
                                icon = SettingsPage.ABOUT.icon,
                                tag = "settings-page:${SettingsPage.ABOUT.name}",
                                onClick = { onPage(SettingsPage.ABOUT) },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                    }
                } else {
                    results.forEach { (heading, entries) ->
                        item(key = "result-head:$heading") { SettingsGroup(heading) }
                        bentoEntries("result:$heading", entries, rows, compactTiles = false)
                    }
                    if (results.isEmpty()) item(key = "none") {
                        Text(
                            noMatch,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp).testTag("settings-no-match"),
                        )
                    }
                }
            }
        }
    }
    dialog?.let { SettingsDialogs(it, host) { dialog = null } }
}

/** One category of Settings with a live summary strip, Bento tiles, and inline controls. */
@Composable
fun SettingsPageScreen(page: SettingsPage, host: SettingsHost, onBack: () -> Unit) {
    var dialog by remember { mutableStateOf<SettingsDialog?>(null) }
    val rows = SettingsRows(host) { dialog = it }
    val groups = SETTINGS.filter { it.page == page && it.shown(host) }.groupBy { it.group }
    val summary = pageHeaderSummary(page, host)
    val layoutPages = if (page == SettingsPage.LAYOUT) SettingsPage.entries.filter { it.parent == SettingsPage.LAYOUT } else emptyList()
    val layoutSummaries = layoutPages.associateWith { pageSummary(it, host) }
    ScreenScaffold(stringResource(page.title), onBack = onBack) {
        SettingsList {
            item(key = "page-summary") { BentoPageSummaryStrip(summary) }
            if (page == SettingsPage.LAYOUT) {
                layoutPages.chunked(2).forEach { pair ->
                    item(key = "layout-row:${pair.first().name}") {
                        Row(
                            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            pair.forEach { child ->
                                BentoCategoryTile(
                                    title = stringResource(child.title),
                                    subtitle = layoutSummaries.getValue(child),
                                    iconSlot = { Icon(child.icon, contentDescription = null, modifier = Modifier.size(22.dp)) },
                                    badge = null,
                                    tag = "settings-page:${child.name}",
                                    onClick = { host.onPage(child) },
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            } else {
                groups.forEach { (group, entries) ->
                    item(key = "group:$group") { SettingsGroup(stringResource(group)) }
                    bentoEntries("group:$group", entries, rows, compactTiles = true)
                }
            }
        }
    }
    dialog?.let { SettingsDialogs(it, host) { dialog = null } }
}

private fun LazyListScope.bentoEntries(
    groupKey: String,
    entries: List<SettingEntry>,
    rows: SettingsRows,
    compactTiles: Boolean,
) {
    val runs = mutableListOf<Pair<SettingLayout, MutableList<SettingEntry>>>()
    for (entry in entries) {
        val mode = if (!compactTiles && entry.layout == SettingLayout.TOGGLE_TILE) SettingLayout.CARD else entry.layout
        if (runs.isNotEmpty() && runs.last().first == mode) {
            runs.last().second.add(entry)
        } else {
            runs.add(mode to mutableListOf(entry))
        }
    }
    runs.forEachIndexed { runIdx, (mode, run) ->
        when (mode) {
            SettingLayout.TOGGLE_TILE -> {
                run.chunked(2).forEachIndexed { pairIdx, pair ->
                    item(key = "$groupKey:tiles:$runIdx:$pairIdx") {
                        if (pair.size == 2) {
                            Row(
                                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                pair.forEach { e ->
                                    Box(Modifier.weight(1f).fillMaxHeight()) {
                                        CompositionLocalProvider(LocalBentoCompactTile provides true) {
                                            e.row(rows)
                                        }
                                    }
                                }
                            }
                        } else {
                            CompositionLocalProvider(LocalBentoCompactTile provides false) {
                                pair[0].row(rows)
                            }
                        }
                    }
                }
            }
            SettingLayout.CARD -> {
                run.forEach { e ->
                    item(key = "$groupKey:${e.key}") { e.row(rows) }
                }
            }
            SettingLayout.GROUPED -> {
                item(key = "$groupKey:grouped:$runIdx") {
                    SettingsCard {
                        CompositionLocalProvider(LocalBentoGrouped provides true) {
                            run.forEachIndexed { idx, e ->
                                if (idx > 0) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                    )
                                }
                                e.row(rows)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Settings matching [query] (name, group, page or keywords), grouped under their page's name. */
@Composable
private fun searchResults(query: String, host: SettingsHost): List<Pair<String, List<SettingEntry>>> {
    val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    // Resolved every time (stringResource in a fixed loop); the list is small.
    val indexed = SETTINGS.map { e ->
        val heading = e.page?.let { stringResource(it.title) } ?: stringResource(e.section.title)
        Triple(e, heading, listOf(stringResource(e.title), stringResource(e.group), heading, e.keywords).joinToString(" ").lowercase())
    }
    if (words.isEmpty()) return emptyList()
    return indexed.filter { (e, _, text) -> e.shown(host) && words.all { it in text } }
        .groupBy({ it.second }, { it.first }).toList()
}

@Composable
private fun SettingsList(modifier: Modifier = Modifier.fillMaxSize(), content: LazyListScope.() -> Unit) {
    LazyColumn(
        modifier.widthIn(max = 760.dp).fillMaxWidth().testTag("settings"),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = LocalDimens.current.gutter,
            end = LocalDimens.current.gutter,
            top = 8.dp,
            bottom = 8.dp + dev.yourstream.ui.core.LocalBottomClearance.current,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
private fun SearchField(
    query: String,
    autoFocus: Boolean = false,
    modifier: Modifier = Modifier,
    onChange: (String) -> Unit,
) {
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val manga = LocalMangaStyle.current
    val shape = if (manga) MaterialTheme.shapes.extraLarge else RoundedCornerShape(16.dp)
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(autoFocus) {
        if (autoFocus) runCatching { focusRequester.requestFocus() }
    }
    androidx.compose.material3.OutlinedTextField(
        value = query, onValueChange = onChange,
        placeholder = { Text(stringResource(R.string.settings_search_hint)) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) IconButton(onClick = { onChange("") }) {
                Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.search_clear))
            }
        },
        singleLine = true,
        shape = shape,
        colors = if (manga) androidx.compose.material3.OutlinedTextFieldDefaults.colors()
        else androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f),
            focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
        ),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { keyboard?.hide() }),
        modifier = modifier
            .focusRequester(focusRequester)
            .focusHighlight(shape)
            .testTag("settings-search"),
    )
}

@Composable
private fun SettingsDialogs(dialog: SettingsDialog, host: SettingsHost, onClose: () -> Unit) {
    val prefs = host.prefs
    val onPrefs = host.onPrefs
    when (dialog) {
        SettingsDialog.TORRENT_CONSENT -> TorrentConsentDialog(onEnable = { onPrefs(prefs.copy(torrentStreaming = true)) }, onClose = onClose)
        SettingsDialog.RESET -> androidx.compose.material3.AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.settings_reset_confirm_title)) },
            text = { Text(stringResource(R.string.settings_reset_confirm_text)) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { host.onReset?.invoke(); onClose() }, modifier = Modifier.testTag("reset-confirm")) {
                    Text(stringResource(R.string.settings_reset_action))
                }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = onClose) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/** A rounded container used for grouped panels (licenses, previews, catalog lists). */
@Composable
internal fun SettingsCard(content: @Composable () -> Unit) {
    BentoSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(Modifier.padding(vertical = 4.dp)) { content() }
    }
}

@Composable
internal fun SettingRow(title: String, supporting: String?, icon: androidx.compose.ui.graphics.vector.ImageVector?, tag: String? = null, onClick: (() -> Unit)? = null) {
    BentoActionRow(title = title, supporting = supporting, icon = icon, tag = tag, onClick = onClick)
}

@Composable
internal fun SettingToggle(title: String, supporting: String?, icon: androidx.compose.ui.graphics.vector.ImageVector, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    if (LocalBentoCompactTile.current) {
        BentoToggleTile(title = title, icon = icon, checked = checked, tag = tag, onChange = onChange, modifier = Modifier.fillMaxSize())
    } else {
        BentoSwitchCard(title = title, supporting = supporting, icon = icon, checked = checked, tag = tag, onChange = onChange)
    }
}

@Composable
internal fun SettingsGroup(title: String) {
    if (LocalMangaStyle.current) {
        Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(start = 4.dp),
            ) {
                dev.yourstream.ui.core.MangaAccentDot()
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
            }
            HorizontalDivider(
                Modifier.padding(top = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
            )
        }
    } else {
        Text(
            title.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                letterSpacing = TextUnit(0.9f, TextUnitType.Sp),
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 2.dp).semantics { heading() },
        )
    }
}


/**
 * Asked before torrent streaming is turned on (Settings, or tapping a torrent result while it is
 * off): what it does and that other people can see the device's IP address.
 */
@Composable
fun TorrentConsentDialog(onEnable: () -> Unit, onClose: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.torrent_consent_title)) },
        text = { Text(stringResource(R.string.torrent_consent_text)) },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = { onEnable(); onClose() }, modifier = Modifier.testTag("torrent-consent-enable")) {
                Text(stringResource(R.string.torrent_consent_enable))
            }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onClose, modifier = Modifier.testTag("torrent-consent-cancel")) { Text(stringResource(R.string.action_cancel)) } },
    )
}
