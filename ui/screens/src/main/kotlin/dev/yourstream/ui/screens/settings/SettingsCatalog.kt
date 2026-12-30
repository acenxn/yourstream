package dev.yourstream.ui.screens.settings

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.yourstream.ui.core.AppIcons
import dev.yourstream.ui.screens.R
import dev.yourstream.ui.screens.player.label

/** The hub's sections, in Nuvio's order. */
enum class SettingsSection(@StringRes val title: Int) {
    YOU(R.string.settings_group_you),
    LOOK(R.string.settings_section_look),
    WATCH(R.string.settings_section_watch),
    SERVICES(R.string.settings_section_services),
    SYSTEM(R.string.settings_section_system),
}

/** A category of Settings: a row on the hub that opens its own page. */
enum class SettingsPage(val section: SettingsSection, @StringRes val title: Int, @StringRes val detail: Int, val parent: SettingsPage? = null) {
    APPEARANCE(SettingsSection.LOOK, R.string.settings_group_appearance, R.string.settings_page_appearance_detail),
    LAYOUT(SettingsSection.LOOK, R.string.settings_page_layout, R.string.settings_page_layout_detail),
    CONTENT(SettingsSection.WATCH, R.string.settings_page_content, R.string.settings_page_content_detail),
    PLAYBACK(SettingsSection.WATCH, R.string.settings_group_playback, R.string.settings_page_playback_detail),
    INTEGRATIONS(SettingsSection.SERVICES, R.string.settings_page_integrations, R.string.settings_page_integrations_detail),
    ADVANCED(SettingsSection.SYSTEM, R.string.settings_page_advanced, R.string.settings_page_advanced_detail),
    ABOUT(SettingsSection.SYSTEM, R.string.settings_group_about, R.string.settings_page_about_detail),

    // Settings → Layout's own pages (not on the hub).
    LAYOUT_HOME(SettingsSection.LOOK, R.string.layout_home, R.string.layout_home_detail, LAYOUT),
    LAYOUT_CONTINUE(SettingsSection.LOOK, R.string.home_continue, R.string.layout_continue_detail, LAYOUT),
    LAYOUT_POSTERS(SettingsSection.LOOK, R.string.layout_posters, R.string.layout_posters_detail, LAYOUT),
    LAYOUT_STREAMS(SettingsSection.LOOK, R.string.layout_streams, R.string.layout_streams_detail, LAYOUT),
    LAYOUT_DETAIL(SettingsSection.LOOK, R.string.layout_detail, R.string.layout_detail_detail, LAYOUT),
    LAYOUT_NAVIGATION(SettingsSection.LOOK, R.string.layout_navigation, R.string.layout_navigation_detail, LAYOUT);

    val icon: ImageVector get() = when (this) {
        APPEARANCE -> AppIcons.Palette
        LAYOUT -> AppIcons.Grid
        CONTENT -> AppIcons.Explore
        PLAYBACK -> Icons.Filled.PlayArrow
        INTEGRATIONS -> AppIcons.Link
        ADVANCED -> Icons.Filled.Build
        ABOUT -> Icons.Filled.Info
        LAYOUT_HOME -> Icons.Filled.Home
        LAYOUT_CONTINUE -> Icons.Filled.PlayArrow
        LAYOUT_POSTERS -> AppIcons.Grid
        LAYOUT_STREAMS -> AppIcons.Explore
        LAYOUT_DETAIL -> Icons.Filled.Info
        LAYOUT_NAVIGATION -> AppIcons.Tv
    }
}

/** Choices that open a dialog. */
enum class SettingsDialog { RESET, TORRENT_CONSENT }

/** How a setting entry is arranged inside a Bento section. */
internal enum class SettingLayout { CARD, TOGGLE_TILE, GROUPED }

/** What a setting's row works with: the settings bundle, and the dialogs it may open. */
class SettingsRows internal constructor(val host: SettingsHost, internal val open: (SettingsDialog) -> Unit) {
    val prefs: AppSettings get() = host.prefs
    val state: SettingsUiState get() = host.state
    fun change(new: AppSettings) = host.onPrefs(new)
}

/**
 * One setting: where it lives ([page], or the hub's [section] when [page] is null), the group
 * it is listed under, its name (what search matches, with [keywords]) and its row.
 */
internal class SettingEntry(
    val key: String,
    val section: SettingsSection,
    val page: SettingsPage?,
    @StringRes val group: Int,
    @StringRes val title: Int,
    val keywords: String = "",
    val shown: (SettingsHost) -> Boolean = { true },
    val layout: SettingLayout = SettingLayout.CARD,
    val row: @Composable SettingsRows.() -> Unit,
)

internal fun entry(
    key: String, page: SettingsPage, @StringRes group: Int, @StringRes title: Int, keywords: String = "",
    shown: (SettingsHost) -> Boolean = { true }, layout: SettingLayout = SettingLayout.CARD,
    row: @Composable SettingsRows.() -> Unit,
) = SettingEntry(key, page.section, page, group, title, keywords, shown, layout, row)

/** An open-source component the app is built on, and its license. */
internal data class License(val name: String, val what: String, val license: String)

internal val LICENSES = listOf(
    License("YourStream", "This app; its source code is on GitHub", "GNU GPL 3.0"),
    License("TDLib", "Telegram's client library", "Boost Software License 1.0"),
    License("tdl-coroutines", "Kotlin bindings for TDLib", "Apache License 2.0"),
    License("AndroidX, Jetpack Compose, Media3", "Interface, navigation, database, player", "Apache License 2.0"),
    License("Kotlin, kotlinx.coroutines, kotlinx.serialization", "Language and core libraries", "Apache License 2.0"),
    License("Dagger and Hilt", "Dependency injection", "Apache License 2.0"),
    License("OkHttp", "HTTP client, DNS over HTTPS", "Apache License 2.0"),
    License("Ktor", "HTTP client for add-ons and TMDB", "Apache License 2.0"),
    License("Coil", "Image loading", "Apache License 2.0"),
    License("libtorrent, libtorrent4j", "Torrent streaming", "BSD 3-Clause (libtorrent), MIT (libtorrent4j)"),
    License("FFmpeg decoder for Media3 (Jellyfin build)", "Audio formats the device lacks", "GNU GPL 3.0"),
    License("ZXing", "QR codes for sign-in", "Apache License 2.0"),
    License("Material icons", "Icons", "Apache License 2.0"),
    License("Bangers", "Manga lettering font", "SIL Open Font License 1.1"),
    License("Haze", "Backdrop blur for the floating navigation bar", "Apache License 2.0"),
)

/** Every setting, in the order pages list them. The hub, the pages and search all render from here. */
internal val SETTINGS: List<SettingEntry> = buildList {
    // ---- You (on the hub, under the profile card)
    add(SettingEntry("stats", SettingsSection.YOU, null, R.string.settings_group_you, R.string.settings_stats, "history watched time",
        shown = { it.links.stats != null }) {
        SettingRow(stringResource(R.string.settings_stats), stringResource(R.string.settings_stats_detail), Icons.Filled.DateRange, onClick = host.links.stats)
    })

    // ---- Appearance
    val ap = SettingsPage.APPEARANCE
    add(entry("style", ap, R.string.settings_group_display, R.string.settings_style, "manga classic look") {
        BentoSegmentedControl(
            title = stringResource(R.string.settings_style),
            options = UiStyle.entries.map { BentoOption(it, styleLabel(it)) },
            selected = prefs.style,
            tag = "pref-style",
        ) { change(prefs.copy(style = it)) }
    })
    add(entry("theme", ap, R.string.settings_group_display, R.string.settings_theme, "dark light night mode") {
        BentoSegmentedControl(
            title = stringResource(R.string.settings_theme),
            options = ThemeMode.entries.map { mode ->
                val shortLabel = if (mode == ThemeMode.SYSTEM) stringResource(R.string.settings_theme_system_short) else themeLabel(mode)
                BentoOption(mode, shortLabel, testLabel = themeLabel(mode))
            },
            selected = prefs.theme,
            tag = "pref-theme",
        ) { change(prefs.copy(theme = it)) }
    })
    add(entry("amoled", ap, R.string.settings_group_display, R.string.settings_amoled, "oled pure black dark") {
        SettingToggle(stringResource(R.string.settings_amoled), stringResource(R.string.settings_amoled_detail), AppIcons.Brightness, prefs.amoledBlack, "pref-amoled") {
            change(prefs.copy(amoledBlack = it))
        }
    })
    add(entry("reduce-motion", ap, R.string.settings_group_accessibility, R.string.settings_reduce_motion, "animation motion accessibility still fade", layout = SettingLayout.TOGGLE_TILE) {
        SettingToggle(stringResource(R.string.settings_reduce_motion), stringResource(R.string.settings_reduce_motion_detail), AppIcons.Brightness, prefs.reduceMotion, "pref-reduce-motion") {
            change(prefs.copy(reduceMotion = it))
        }
    })
    add(entry("haptics", ap, R.string.settings_group_accessibility, R.string.settings_haptics, "haptic vibration feedback touch buzz", layout = SettingLayout.TOGGLE_TILE) {
        SettingToggle(stringResource(R.string.settings_haptics), stringResource(R.string.settings_haptics_detail), AppIcons.Volume, prefs.haptics, "pref-haptics") {
            change(prefs.copy(haptics = it))
        }
    })

    // ---- Layout (and its own pages)
    addAll(layoutEntries())

    // ---- Content & discovery
    val co = SettingsPage.CONTENT
    add(entry("addons", co, R.string.settings_group_sources, R.string.settings_addons, "stremio nuvio catalogs streams", shown = { it.links.addons != null }) {
        SettingRow(stringResource(R.string.settings_addons), stringResource(R.string.settings_addons_detail), AppIcons.Explore, tag = "settings-addons", onClick = host.links.addons)
    })
    add(entry("sources", co, R.string.settings_group_sources, R.string.settings_sources, "telegram chats channels groups") {
        SettingRow(stringResource(R.string.settings_sources), pluralStringResource(R.plurals.settings_sources_count, state.enabledSources, state.enabledSources),
            Icons.AutoMirrored.Filled.List, tag = "settings-sources", onClick = host.onSources)
    })
    add(entry("local-files", co, R.string.settings_group_sources, R.string.settings_local_files, "local device phone folder storage sd card mediastore offline files",
        shown = { it.links.localFiles != null }) {
        SettingRow(stringResource(R.string.settings_local_files), stringResource(R.string.settings_local_files_detail), Icons.AutoMirrored.Filled.List,
            tag = "settings-local-files", onClick = host.links.localFiles)
    })
    add(entry("index-wifi", co, R.string.settings_group_indexing, R.string.settings_index_wifi, "wifi mobile data metered indexing", layout = SettingLayout.TOGGLE_TILE) {
        SettingToggle(stringResource(R.string.settings_index_wifi), stringResource(R.string.settings_index_wifi_detail), AppIcons.Update,
            host.indexing.wifiOnly, "pref-index-wifi") { host.onIndexing(host.indexing.copy(wifiOnly = it)) }
    })
    add(entry("index-battery", co, R.string.settings_group_indexing, R.string.settings_index_battery, "battery power low indexing", layout = SettingLayout.TOGGLE_TILE) {
        SettingToggle(stringResource(R.string.settings_index_battery), stringResource(R.string.settings_index_battery_detail), AppIcons.Brightness,
            host.indexing.batteryAware, "pref-index-battery") { host.onIndexing(host.indexing.copy(batteryAware = it)) }
    })
    add(entry("library-status", co, R.string.settings_group_library, R.string.settings_status, "indexing sync matching progress", shown = { it.links.libraryStatus != null }) {
        SettingRow(stringResource(R.string.settings_status), stringResource(R.string.settings_status_detail), AppIcons.Episodes, onClick = host.links.libraryStatus)
    })

    // ---- Playback
    val pl = SettingsPage.PLAYBACK
    add(entry("fit", pl, R.string.settings_group_player, R.string.settings_fit, "zoom stretch crop aspect") {
        BentoSegmentedControl(
            title = stringResource(R.string.settings_fit),
            options = dev.yourstream.ui.screens.player.VideoFit.entries.map { BentoOption(it, it.label()) },
            selected = prefs.defaultFit,
            tag = "pref-fit",
        ) { change(prefs.copy(defaultFit = it)) }
    })
    add(entry("landscape", pl, R.string.settings_group_player, R.string.settings_landscape, "rotate orientation", layout = SettingLayout.TOGGLE_TILE) {
        SettingToggle(stringResource(R.string.settings_landscape), stringResource(R.string.settings_landscape_detail), AppIcons.ScreenRotation, prefs.playerLandscape, "pref-landscape") {
            change(prefs.copy(playerLandscape = it))
        }
    })
    add(entry("pip", pl, R.string.settings_group_player, R.string.settings_pip, "pip floating window", layout = SettingLayout.TOGGLE_TILE) {
        SettingToggle(stringResource(R.string.settings_pip), stringResource(R.string.settings_pip_detail), AppIcons.Episodes, prefs.pictureInPicture, "pref-pip") {
            change(prefs.copy(pictureInPicture = it))
        }
    })
    add(entry("background", pl, R.string.settings_group_player, R.string.settings_background, "background audio screen off lock screen notification", layout = SettingLayout.TOGGLE_TILE) {
        SettingToggle(stringResource(R.string.settings_background), stringResource(R.string.settings_background_detail), AppIcons.Volume,
            prefs.backgroundPlayback, "pref-background") { change(prefs.copy(backgroundPlayback = it)) }
    })
    add(entry("match-frame-rate", pl, R.string.settings_group_player, R.string.settings_match_frame_rate, "refresh rate frame rate fps judder 24p seamless display", layout = SettingLayout.TOGGLE_TILE) {
        SettingToggle(stringResource(R.string.settings_match_frame_rate), stringResource(R.string.settings_match_frame_rate_detail), AppIcons.Tv,
            prefs.matchFrameRate, "pref-match-frame-rate") { change(prefs.copy(matchFrameRate = it)) }
    })
    add(entry("seek", pl, R.string.settings_group_controls, R.string.settings_seek, "skip forward back double tap") {
        BentoSegmentedControl(
            title = stringResource(R.string.settings_seek),
            options = AppSettings.SEEK_OPTIONS.map {
                BentoOption(it, stringResource(R.string.settings_seek_short, it), testLabel = stringResource(R.string.settings_seconds, it))
            },
            selected = prefs.seekSeconds,
            tag = "pref-seek",
        ) { change(prefs.copy(seekSeconds = it)) }
    })
    add(entry("hold", pl, R.string.settings_group_controls, R.string.settings_hold_speed, "speed fast long press") {
        BentoSegmentedControl(
            title = stringResource(R.string.settings_hold_speed),
            options = AppSettings.HOLD_SPEEDS.map { BentoOption(it, speedLabel(it)) },
            selected = prefs.holdSpeed,
            tag = "pref-hold",
        ) { change(prefs.copy(holdSpeed = it)) }
    })
    add(entry("autoplay", pl, R.string.settings_group_up_next, R.string.settings_autoplay, "next episode binge") {
        SettingToggle(stringResource(R.string.settings_autoplay), stringResource(R.string.settings_autoplay_detail), Icons.Filled.PlayArrow, prefs.autoplayNext, "pref-autoplay") {
            change(prefs.copy(autoplayNext = it))
        }
    })
    add(entry("languages", pl, R.string.settings_languages, R.string.settings_preferred_languages, "audio subtitles language tamil hindi english") {
        SettingRow(stringResource(R.string.settings_preferred_languages), state.languages.ifEmpty { stringResource(R.string.settings_preferred_languages_hint) },
            AppIcons.Audio, tag = "settings-languages", onClick = host.onLanguages)
    })
    add(entry("subtitle-size", pl, R.string.settings_languages, R.string.settings_subtitle_size, "captions text") {
        BentoSegmentedControl(
            title = stringResource(R.string.settings_subtitle_size),
            options = AppSettings.SUBTITLE_SCALES.map { BentoOption(it, subtitleSizeLabel(it)) },
            selected = prefs.subtitleScale,
            tag = "pref-subtitle-size",
        ) { change(prefs.copy(subtitleScale = it)) }
    })
    add(entry("subtitle-box", pl, R.string.settings_languages, R.string.settings_subtitle_box, "captions background outline") {
        SettingToggle(stringResource(R.string.settings_subtitle_box), stringResource(R.string.settings_subtitle_box_detail), AppIcons.Subtitles, prefs.subtitleBox, "pref-subtitle-box") {
            change(prefs.copy(subtitleBox = it))
        }
    })
    add(entry("ffmpeg", pl, R.string.settings_group_decoders, R.string.settings_app_decoders, "ffmpeg sound audio dts ac3 eac3 truehd no sound decoder") {
        SettingToggle(stringResource(R.string.settings_app_decoders), stringResource(R.string.settings_app_decoders_detail), AppIcons.Volume, prefs.appAudioDecodersFirst, "pref-ffmpeg") {
            change(prefs.copy(appAudioDecodersFirst = it))
        }
    })
    add(entry("dv-fallback", pl, R.string.settings_group_decoders, R.string.settings_dv_fallback, "dolby vision dv purple green hevc fallback decoder hdr") {
        SettingToggle(stringResource(R.string.settings_dv_fallback), stringResource(R.string.settings_dv_fallback_detail), AppIcons.Movie, prefs.dolbyVisionFallback, "pref-dv-fallback") {
            change(prefs.copy(dolbyVisionFallback = it))
        }
    })
    add(entry("hdr10-plus", pl, R.string.settings_group_decoders, R.string.settings_hdr10_plus, "hdr10+ hdr10 plus sei metadata strip crash flicker decoder") {
        SettingToggle(stringResource(R.string.settings_hdr10_plus), stringResource(R.string.settings_hdr10_plus_detail), AppIcons.Brightness, prefs.maskHdr10Plus, "pref-hdr10-plus") {
            change(prefs.copy(maskHdr10Plus = it))
        }
    })
    add(entry("data-saver", pl, R.string.settings_group_streaming, R.string.settings_data_saver, "data saver mobile data low data usage smaller version storage") {
        BentoSegmentedControl(
            title = stringResource(R.string.settings_data_saver),
            supporting = dataSaverSummary(prefs.dataSaver),
            options = dev.yourstream.playback.stream.DataSaver.Mode.entries.map { mode ->
                val shortLabel = if (mode == dev.yourstream.playback.stream.DataSaver.Mode.MOBILE_DATA) {
                    stringResource(R.string.settings_data_saver_mobile_short)
                } else {
                    dataSaverLabel(mode)
                }
                BentoOption(mode, shortLabel, testLabel = dataSaverLabel(mode))
            },
            selected = prefs.dataSaver,
            tag = "pref-data-saver",
        ) { change(prefs.copy(dataSaver = it)) }
    })
    add(entry("buffer", pl, R.string.settings_group_streaming, R.string.settings_buffer, "cache buffering preload") {
        BentoSegmentedControl(
            title = stringResource(R.string.settings_buffer),
            supporting = stringResource(R.string.settings_buffer_value, bufferLabel(prefs.streamBufferSeconds)),
            options = AppSettings.BUFFER_OPTIONS.map { sec ->
                BentoOption(sec, bufferShortLabel(sec), testLabel = bufferLabel(sec))
            },
            selected = prefs.streamBufferSeconds,
            tag = "pref-buffer",
        ) { change(prefs.copy(streamBufferSeconds = it)) }
    })
    add(entry("torrents", pl, R.string.settings_group_streaming, R.string.settings_torrents, "p2p bittorrent magnet peers") {
        SettingToggle(stringResource(R.string.settings_torrents), stringResource(R.string.settings_torrents_detail), AppIcons.Update, prefs.torrentStreaming, "pref-torrents") {
            // Turning on asks first (IP address visible to peers); turning off never does.
            if (it) open(SettingsDialog.TORRENT_CONSENT) else change(prefs.copy(torrentStreaming = false))
        }
    })

    // ---- Integrations
    val ig = SettingsPage.INTEGRATIONS
    add(entry("tmdb", ig, R.string.settings_group_metadata, R.string.tmdb_title, "tmdb api key posters metadata", shown = { it.links.tmdb != null }) {
        SettingRow(stringResource(R.string.tmdb_title), stringResource(R.string.settings_tmdb_detail), AppIcons.Movie, tag = "settings-tmdb", onClick = host.links.tmdb)
    })
    add(entry("secure-dns", ig, R.string.settings_group_network, R.string.settings_secure_dns, "dns doh blocked network jio isp tmdb") {
        val detail = if (prefs.secureDns) stringResource(R.string.settings_secure_dns_on) else stringResource(R.string.settings_secure_dns_off)
        SettingToggle(stringResource(R.string.settings_secure_dns), detail, Icons.Filled.Lock, prefs.secureDns, "pref-secure-dns") { change(prefs.copy(secureDns = it)) }
    })
    add(entry("secure-dns-fallback", ig, R.string.settings_group_network, R.string.settings_dns_fallback, "dns doh blocked network jio isp tmdb cloudflare google privacy",
        shown = { !it.prefs.secureDns }) {
        val detail = stringResource(R.string.settings_dns_fallback_detail) +
            (if (prefs.secureDnsFallback && host.securedHosts.isNotEmpty()) "\n" + stringResource(R.string.settings_secure_dns_now, host.securedHosts.take(3).joinToString(", ")) else "")
        SettingToggle(stringResource(R.string.settings_dns_fallback), detail, Icons.Filled.Lock, prefs.secureDnsFallback, "pref-dns-fallback") {
            change(prefs.copy(secureDnsFallback = it))
        }
    })
    add(entry("image-proxies", ig, R.string.settings_group_network, R.string.settings_image_proxies, "poster image proxy wsrv blocked tmdb privacy") {
        SettingToggle(stringResource(R.string.settings_image_proxies), stringResource(R.string.settings_image_proxies_detail), Icons.Filled.Lock, prefs.imageProxies, "pref-image-proxies") {
            change(prefs.copy(imageProxies = it))
        }
    })

    // ---- Services (on the hub): progress sync, after the Integrations page
    add(SettingEntry("sync", SettingsSection.SERVICES, null, R.string.settings_section_services, R.string.settings_sync, "progress devices saved messages trakt",
        shown = { it.links.sync != null }) {
        SettingRow(stringResource(R.string.settings_sync), stringResource(if (state.syncOn) R.string.settings_sync_on else R.string.settings_sync_off),
            Icons.Filled.Refresh, tag = "settings-sync", onClick = host.links.sync)
    })

    // ---- Advanced
    val ad = SettingsPage.ADVANCED
    add(entry("storage", ad, R.string.settings_group_maintenance, R.string.settings_storage, "storage space cache clear images posters videos downloads torrents", shown = { it.links.storage != null }) {
        SettingRow(stringResource(R.string.settings_storage), stringResource(R.string.settings_storage_detail), Icons.Filled.Delete, tag = "settings-storage", onClick = host.links.storage)
    })
    add(entry("reset", ad, R.string.settings_group_maintenance, R.string.settings_reset, "defaults restore", shown = { it.onReset != null }) {
        SettingRow(stringResource(R.string.settings_reset), stringResource(R.string.settings_reset_detail), Icons.Filled.Refresh, tag = "pref-reset") { open(SettingsDialog.RESET) }
    })

    // ---- System (on the hub, after Advanced and About): Clear cache, one tap from Settings
    add(SettingEntry("clear-cache", SettingsSection.SYSTEM, null, R.string.settings_section_system, R.string.settings_clear_cache,
        "clear cache free space storage delete videos posters", shown = { it.links.storage != null }) {
        SettingRow(stringResource(R.string.settings_clear_cache), stringResource(R.string.settings_clear_cache_detail), Icons.Filled.Delete,
            tag = "settings-clear-cache", onClick = host.links.storage)
    })

    // ---- About
    val ab = SettingsPage.ABOUT
    add(entry("version", ab, R.string.settings_group_app, R.string.app_name, "version") {
        SettingRow(stringResource(R.string.app_name), host.appVersion?.let { stringResource(R.string.settings_version, it) } ?: stringResource(R.string.settings_about_line), Icons.Filled.Info)
    })
    add(entry("update", ab, R.string.settings_group_app, R.string.update_row, "update upgrade new version apk", shown = { it.onUpdate != null }) {
        SettingRow(stringResource(R.string.update_row), host.updateLine, AppIcons.Update, tag = "update-row", onClick = host.onUpdate)
    })
    add(entry("setup-guide", ab, R.string.settings_group_app, R.string.settings_setup_guide, "welcome first run setup guide tour help start",
        shown = { it.links.setupGuide != null }) {
        SettingRow(stringResource(R.string.settings_setup_guide), stringResource(R.string.settings_setup_guide_detail), Icons.Filled.Info, tag = "setup-guide", onClick = host.links.setupGuide)
    })
    add(entry("source", ab, R.string.settings_group_app, R.string.settings_source, "github open source code", shown = { it.onSourceCode != null }) {
        SettingRow(stringResource(R.string.settings_source), stringResource(R.string.settings_source_detail), Icons.Filled.Share, onClick = host.onSourceCode)
    })
    LICENSES.forEachIndexed { i, l ->
        add(entry("license-$i", ab, R.string.settings_group_licenses, R.string.settings_group_licenses, "license licence open source ${l.name} ${l.what}", layout = SettingLayout.GROUPED) {
            SettingRow(l.name, "${l.what} · ${l.license}", null)
        })
    }
}

/** The hub's summary under a page's row: the page's own description, or what it is set to. */
@Composable
internal fun pageSummary(page: SettingsPage, host: SettingsHost): String = when (page) {
    SettingsPage.APPEARANCE -> listOfNotNull(styleLabel(host.prefs.style), themeLabel(host.prefs.theme), stringResource(R.string.settings_amoled).takeIf { host.prefs.amoledBlack })
        .joinToString(" · ")
    SettingsPage.CONTENT -> listOf(pluralStringResource(R.plurals.settings_sources_count, host.state.enabledSources, host.state.enabledSources), stringResource(R.string.settings_addons))
        .joinToString(" · ")
    SettingsPage.ABOUT -> host.updateLine ?: host.appVersion?.let { stringResource(R.string.settings_version, it) } ?: stringResource(page.detail)
    else -> layoutSummary(page, host) ?: stringResource(page.detail)
}

/** Compact live summary strip shown at the top of each Bento option sub-page. */
@Composable
internal fun pageHeaderSummary(page: SettingsPage, host: SettingsHost): String = when (page) {
    SettingsPage.PLAYBACK -> listOf(
        host.prefs.defaultFit.label(),
        stringResource(R.string.settings_seek_short, host.prefs.seekSeconds),
        speedLabel(host.prefs.holdSpeed),
        subtitleSizeLabel(host.prefs.subtitleScale),
    ).joinToString(" · ")
    SettingsPage.INTEGRATIONS -> listOf(
        "TMDB",
        stringResource(if (host.prefs.secureDns || host.prefs.secureDnsFallback) R.string.settings_pill_doh_on else R.string.settings_pill_direct),
    ).joinToString(" · ")
    SettingsPage.LAYOUT -> listOf(
        navStyleLabel(host.prefs.layout.navStyle),
        posterWidthLabel(host.prefs.layout.posterWidth),
    ).joinToString(" · ")
    else -> pageSummary(page, host)
}

@Composable
internal fun dataSaverLabel(m: dev.yourstream.playback.stream.DataSaver.Mode) = stringResource(
    when (m) {
        dev.yourstream.playback.stream.DataSaver.Mode.OFF -> R.string.settings_data_saver_off
        dev.yourstream.playback.stream.DataSaver.Mode.MOBILE_DATA -> R.string.settings_data_saver_mobile
        dev.yourstream.playback.stream.DataSaver.Mode.ALWAYS -> R.string.settings_data_saver_always
    },
)

/** "On mobile data · smallest version, less buffering, 500 MB kept"; "Off · …what it would do". */
@Composable
internal fun dataSaverSummary(m: dev.yourstream.playback.stream.DataSaver.Mode) =
    stringResource(R.string.settings_data_saver_value, dataSaverLabel(m))

internal fun speedLabel(s: Float) = (if (s % 1f == 0f) s.toInt().toString() else s.toString()) + "×"

@Composable
internal fun bufferLabel(seconds: Int): String =
    if (seconds < 60) stringResource(R.string.settings_seconds, seconds) else pluralStringResource(R.plurals.settings_minutes, seconds / 60, seconds / 60)

@Composable
internal fun bufferShortLabel(seconds: Int): String = when (seconds) {
    30 -> stringResource(R.string.settings_buffer_30s)
    60 -> stringResource(R.string.settings_buffer_1m)
    120 -> stringResource(R.string.settings_buffer_2m)
    300 -> stringResource(R.string.settings_buffer_5m)
    else -> bufferLabel(seconds)
}


@Composable
internal fun subtitleSizeLabel(scale: Float) = stringResource(
    when {
        scale < 0.9f -> R.string.settings_subtitle_small
        scale < 1.1f -> R.string.settings_subtitle_normal
        scale < 1.3f -> R.string.settings_subtitle_large
        scale < 1.6f -> R.string.settings_subtitle_larger
        else -> R.string.settings_subtitle_huge
    },
)

@Composable
internal fun styleLabel(s: UiStyle) = stringResource(if (s == UiStyle.MANGA) R.string.settings_style_manga else R.string.settings_style_classic)

@Composable
internal fun themeLabel(t: ThemeMode) = stringResource(
    when (t) {
        ThemeMode.SYSTEM -> R.string.settings_theme_system
        ThemeMode.DARK -> R.string.settings_theme_dark
        ThemeMode.LIGHT -> R.string.settings_theme_light
    },
)
