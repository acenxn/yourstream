package dev.yourstream.catalog.sync

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.yourstream.catalog.api.CatalogItem
import dev.yourstream.catalog.api.CatalogMetadata
import dev.yourstream.catalog.api.CatalogProvider
import dev.yourstream.catalog.api.CatalogProviderInfo
import dev.yourstream.catalog.api.CatalogType
import dev.yourstream.catalog.api.StreamProvider
import dev.yourstream.catalog.core.toPartialMetadata
import dev.yourstream.catalog.api.ExternalMetadataFallback
import dev.yourstream.catalog.api.LibraryAvailability
import dev.yourstream.catalog.api.LocalCatalogSource
import dev.yourstream.catalog.core.CatalogCache
import dev.yourstream.catalog.core.CatalogManager
import dev.yourstream.core.common.AppError
import dev.yourstream.core.common.AppResult
import dev.yourstream.core.common.Clock
import dev.yourstream.core.common.Logger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Builds catalog providers. Supplied by the app module, the only place that knows the concrete
 * built-in add-ons and how HTTP clients are made.
 */
interface CatalogProviderFactory {
    /** Add-ons that ship with the app (on by default; the user can switch them off). */
    fun builtIns(): List<CatalogProvider>

    /** A provider for an add-on the user added by its manifest URL (`https://…/manifest.json`). */
    fun custom(manifestUrl: String, name: String): CatalogProvider
}

/** Where an add-on came from, for the Add-ons page's sections (all speak the Stremio protocol). */
enum class AddonSource { BUILT_IN, STREMIO, NUVIO }

/** One add-on as the Add-ons screen shows it. */
data class CatalogAddon(
    val id: String,
    val name: String,
    /** Null for built-in add-ons. */
    val manifestUrl: String?,
    val builtIn: Boolean,
    val enabled: Boolean,
    val source: AddonSource = if (builtIn) AddonSource.BUILT_IN else AddonSource.STREMIO,
)

/**
 * The user's add-ons: built-in ones (switchable) plus Stremio and Nuvio add-ons added by their
 * link. Stored on the device; the [CatalogManager] is rebuilt when the set changes. Catalog and
 * meta resources feed Home and Search; the stream resource is asked only when a title is opened.
 */
@Singleton
class CatalogAddons @Inject constructor(
    @ApplicationContext context: Context,
    private val factory: CatalogProviderFactory,
    private val cache: CatalogCache,
    private val clock: Clock,
    private val logger: Logger,
    private val external: ExternalMetadataFallback,
    private val local: LocalCatalogSource,
    private val library: LibraryAvailability,
) {
    private val prefs = context.getSharedPreferences("catalog_addons", Context.MODE_PRIVATE)
    private val builtIns: List<CatalogProvider> by lazy { factory.builtIns() }
    private val customProviders = HashMap<String, CatalogProvider>()

    private val _addons = MutableStateFlow(load())
    val addons: StateFlow<List<CatalogAddon>> = _addons.asStateFlow()

    private var built: Pair<List<CatalogAddon>, CatalogManager>? = null

    /** The manager for the enabled add-ons (same instance until the add-ons change). */
    @Synchronized
    fun manager(): CatalogManager {
        val current = _addons.value
        built?.takeIf { it.first == current }?.let { return it.second }
        val providers = current.filter { it.enabled }.mapNotNull { a -> provider(a) }
        return CatalogManager(providers, cache, clock, logger, external, local, library).also { built = current to it }
    }

    /**
     * Adds a Stremio catalog add-on from what the user pasted (`https://…`, `stremio://…`, with or
     * without `/manifest.json`). The manifest is fetched first: it must answer and list catalogs.
     */
    suspend fun add(input: String, source: AddonSource = AddonSource.STREMIO): AppResult<CatalogAddon> {
        val url = normalize(input) ?: return AppResult.Err(AppError.InvalidInput("ADDON_URL",
            if (input.trim().startsWith("http://", ignoreCase = true)) "Use the add-on's https:// link (plain http:// works only for add-ons on your own network)."
            else "Paste the add-on's https:// or stremio:// link."))
        _addons.value.firstOrNull { it.manifestUrl == url }?.let { return AppResult.Err(AppError.InvalidInput("ADDON_DUPLICATE", "${it.name} is already added.")) }
        val probe = runCatching { factory.custom(url, "Add-on") }.getOrElse {
            return AppResult.Err(AppError.InvalidInput("ADDON_URL", "That is not an add-on link."))
        }
        val info = try {
            when (val r = probe.describe()) {
                is AppResult.Ok -> r.value
                is AppResult.Err -> return AppResult.Err(r.error)
            }
        } finally {
            closeQuietly(probe)
        }
        if (info.catalogs.isEmpty() && "stream" !in info.resources && "meta" !in info.resources) {
            return AppResult.Err(AppError.InvalidInput("ADDON_UNSUPPORTED", "${info.name} offers no catalogs, details or streams."))
        }
        val cleanName = sanitizeName(info.name).ifBlank { url }
        val addon = CatalogAddon(probe.id.value, cleanName, url, builtIn = false, enabled = true,
            source = if (source == AddonSource.BUILT_IN) AddonSource.STREMIO else source)
        synchronized(this) {
            closeQuietly(customProviders.remove(url))
            update(_addons.value.filterNot { it.id == addon.id } + addon)
        }
        return AppResult.Ok(addon)
    }

    /** What an add-on's manifest says it offers (null: not reachable right now). */
    suspend fun describe(id: String): CatalogProviderInfo? {
        val a = _addons.value.firstOrNull { it.id == id } ?: return null
        return (synchronized(this) { provider(a) }?.describe() as? AppResult.Ok)?.value
    }

    /**
     * Fetches an add-on's manifest again (the Add-ons page's refresh, like Nuvio's): an add-on
     * that changed its name in its manifest keeps the new name, and the catalog manager is rebuilt
     * so Home and Search use the catalogs the add-on lists now. Null: not reachable right now
     * (nothing is changed then).
     */
    suspend fun refresh(id: String): CatalogProviderInfo? {
        val a = _addons.value.firstOrNull { it.id == id } ?: return null
        val info = (synchronized(this) { provider(a) }?.describe() as? AppResult.Ok)?.value ?: return null
        synchronized(this) {
            val cleanName = sanitizeName(info.name)
            val renamed = !a.builtIn && cleanName.isNotBlank() && cleanName != a.name
            if (renamed) {
                // The provider carries the name it was made with: make it again under the new one.
                a.manifestUrl?.let { closeQuietly(customProviders.remove(it)) }
                update(_addons.value.map { if (it.id == id) it.copy(name = cleanName) else it })
            }
            built = null
        }
        return info
    }

    /** An add-on's logo from the manifest fetched in this session (no network; null when not known). */
    fun logo(id: String): String? = _addons.value.firstOrNull { it.id == id }?.let { a -> synchronized(this) { provider(a) }?.knownInfo?.logo }

    /** Enabled add-ons that answer "how can I watch X?" (Stremio stream resource). */
    suspend fun streamProviders(): List<StreamProvider> =
        synchronized(this) { _addons.value.filter { it.enabled }.mapNotNull { provider(it) as? StreamProvider } }
            .filter { runCatching { it.hasStreams() }.getOrDefault(false) }

    /**
     * Details for a catalog title, with its episode list for series. The manager asks the owning
     * add-on (or TMDB/Cinemeta); when episodes are missing, the enabled add-ons with details are
     * asked by IMDb id, then Cinemeta (unless Cinemeta was disabled by the user).
     */
    suspend fun metadata(item: CatalogItem): CatalogMetadata {
        val base = runCatching { manager().metadata(item).value }.getOrNull()
        if (base != null && (item.ref.type != CatalogType.SERIES || base.videos.isNotEmpty())) return base
        val imdb = item.ref.imdbId ?: item.ref.id.takeIf { it.startsWith("tt") } ?: return base ?: item.toPartialMetadata()
        val ref = item.ref.copy(id = imdb)
        val (enabledProviders, cinemetaDisabled) = synchronized(this) {
            val current = _addons.value
            val providers = current.filter { it.enabled }.mapNotNull { provider(it) }
            val disabled = current.any { !it.enabled && (it.id == "cinemeta" || it.manifestUrl == CINEMETA) }
            providers to disabled
        }
        val hasCinemeta = enabledProviders.any { it.id.value == "cinemeta" }
        val candidates = if (cinemetaDisabled || hasCinemeta) enabledProviders else enabledProviders + listOfNotNull(cinemeta)
        for (p in candidates) {
            val m = (runCatching { p.metadata(ref.copy(provider = p.id)) }.getOrNull() as? AppResult.Ok)?.value ?: continue
            if (item.ref.type != CatalogType.SERIES || m.videos.isNotEmpty()) {
                return (base ?: m).copy(videos = m.videos, description = base?.description ?: m.description, posterUrl = base?.posterUrl ?: m.posterUrl,
                    backdropUrl = base?.backdropUrl ?: m.backdropUrl)
            }
        }
        return base ?: item.toPartialMetadata()
    }

    private val cinemeta: CatalogProvider? by lazy { runCatching { factory.custom(CINEMETA, "Cinemeta") }.getOrNull() }

    @Synchronized
    fun setEnabled(id: String, enabled: Boolean) = update(_addons.value.map { if (it.id == id) it.copy(enabled = enabled) else it })

    /** Removes an add-on the user added (built-in ones can only be switched off). */
    @Synchronized
    fun remove(id: String) {
        _addons.value.filter { it.id == id && !it.builtIn }.forEach { a ->
            a.manifestUrl?.let { closeQuietly(customProviders.remove(it)) }
        }
        update(_addons.value.filterNot { it.id == id && !it.builtIn })
    }

    /**
     * Moves an add-on one place up ([by] = -1) or down (+1). The order is the user's priority:
     * Home's catalog rows and a title's stream groups follow it. Kept across restarts.
     */
    @Synchronized
    fun move(id: String, by: Int) {
        val list = _addons.value.toMutableList()
        val from = list.indexOfFirst { it.id == id }
        val to = from + by
        if (from < 0 || to !in list.indices) return
        list.add(to, list.removeAt(from))
        update(list)
    }

    private fun closeQuietly(provider: CatalogProvider?) {
        runCatching { (provider as? java.io.Closeable)?.close() }
    }

    private fun provider(a: CatalogAddon): CatalogProvider? =
        if (a.builtIn) builtIns.firstOrNull { it.id.value == a.id }
        else a.manifestUrl?.let { url -> customProviders.getOrPut(url) { factory.custom(url, a.name) } }

    private fun update(list: List<CatalogAddon>) {
        val disabled = list.filter { it.builtIn && !it.enabled }.map { it.id }.toSet()
        val custom = list.filter { !it.builtIn }.joinToString("\n") {
            listOf(it.manifestUrl, sanitizeName(it.name), if (it.enabled) "1" else "0", it.source.name.lowercase()).joinToString(SEP)
        }
        prefs.edit().putStringSet(KEY_DISABLED, disabled).putString(KEY_CUSTOM, custom).putString(KEY_ORDER, list.joinToString("\n") { it.id }).apply()
        _addons.value = list
    }

    private fun load(): List<CatalogAddon> {
        val disabled = prefs.getStringSet(KEY_DISABLED, emptySet()).orEmpty()
        val builtIn = builtIns.map { CatalogAddon(it.id.value, it.displayName, null, builtIn = true, enabled = it.id.value !in disabled) }
        val custom = prefs.getString(KEY_CUSTOM, "").orEmpty().lines().filter { it.isNotBlank() }.mapNotNull { line ->
            val parts = line.split(SEP)
            val url = parts.getOrNull(0)?.let(::normalize) ?: return@mapNotNull null
            val name = parts.getOrNull(1)?.let(::sanitizeName)?.ifBlank { null } ?: url
            val p = runCatching { factory.custom(url, name) }.getOrNull() ?: return@mapNotNull null
            customProviders[url] = p
            val source = if (parts.getOrNull(3) == "nuvio") AddonSource.NUVIO else AddonSource.STREMIO
            CatalogAddon(p.id.value, name, url, builtIn = false, enabled = parts.getOrNull(2) != "0", source = source)
        }
        // The user's order (move up / down); add-ons it does not name (new built-ins) keep theirs at the end.
        val order = prefs.getString(KEY_ORDER, null)?.lines()?.filter { it.isNotBlank() }.orEmpty()
        return (builtIn + custom).sortedBy { a -> order.indexOf(a.id).let { if (it < 0) Int.MAX_VALUE else it } }
    }

    companion object {
        private const val KEY_DISABLED = "disabled_builtin"
        private const val KEY_CUSTOM = "custom"
        private const val KEY_ORDER = "order"
        private const val SEP = "\t"
        const val CINEMETA = "https://v3-cinemeta.strem.io/manifest.json"

        internal fun sanitizeName(name: String): String =
            name.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ').trim()

        /** An add-on's settings page: its link with "/configure" in place of "/manifest.json" (Stremio convention). */
        fun configureUrl(manifestUrl: String): String {
            val base = manifestUrl.substringBefore('?').removeSuffix("/manifest.json")
            val query = manifestUrl.substringAfter('?', "")
            return if (query.isEmpty()) "$base/configure" else "$base/configure?$query"
        }

        /**
         * "stremio://host/x" or "https://host/x/" → "https://host/x/manifest.json"; null if not a
         * web link. Plain http:// only for add-ons on the user's own network (pure; tested).
         */
        fun normalize(input: String): String? {
            var s = input.trim().replace(Regex("\\s+"), "")
            if (s.isEmpty()) return null
            s = when {
                s.startsWith("stremio://", ignoreCase = true) -> "https://" + s.substring("stremio://".length)
                s.startsWith("https://", ignoreCase = true) -> "https://" + s.substring("https://".length)
                s.startsWith("http://", ignoreCase = true) -> "http://" + s.substring("http://".length)
                s.contains("://") -> return null
                else -> "https://$s"
            }
            s = s.substringBefore('#')
            val queryIdx = s.indexOf('?')
            val base = (if (queryIdx >= 0) s.substring(0, queryIdx) else s).trimEnd('/')
            val query = if (queryIdx >= 0) s.substring(queryIdx) else ""
            s = (if (base.endsWith("/manifest.json")) base else "$base/manifest.json") + query
            if (s.startsWith("http://") && !dev.yourstream.catalog.api.AddonLinks.isLocalHttp(s)) return null
            val host = s.substringAfter("://").substringBefore('/').substringBefore('?').substringAfterLast('@')
            if (host.isEmpty() || !(host.contains('.') || host.startsWith("localhost") || host.startsWith("["))) return null
            return s
        }
    }
}
