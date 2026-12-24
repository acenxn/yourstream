package dev.yourstream.catalog.stremio

import dev.yourstream.catalog.api.CatalogDescriptor
import dev.yourstream.catalog.api.CatalogExtra
import dev.yourstream.catalog.api.CatalogItem
import dev.yourstream.catalog.api.CatalogItemRef
import dev.yourstream.catalog.api.CatalogMetadata
import dev.yourstream.catalog.api.CatalogPage
import dev.yourstream.catalog.api.AddonStream
import dev.yourstream.catalog.api.CatalogProvider
import dev.yourstream.catalog.api.CatalogVideo
import dev.yourstream.catalog.api.StreamProvider
import dev.yourstream.catalog.api.CatalogProviderInfo
import dev.yourstream.catalog.api.CatalogType
import dev.yourstream.core.common.AppError
import dev.yourstream.core.common.AppResult
import dev.yourstream.core.common.Clock
import dev.yourstream.core.network.RateLimiter
import dev.yourstream.core.network.getJson
import io.ktor.client.HttpClient
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLEncoder

/**
 * The Stremio add-on protocol (also what Nuvio add-ons speak):
 *   GET {base}/manifest.json
 *   GET {base}/catalog/{type}/{id}[/{extra=value&…}].json
 *   GET {base}/meta/{type}/{id}.json
 *   GET {base}/stream/{type}/{id}.json   (only when the user opens a title)
 * Catalog listings never carry media; streams are asked for only from add-ons that declare the
 * stream resource, and only for the types and id prefixes they declare.
 */
class StremioCatalogProvider(
    private val client: HttpClient,
    val definition: StremioAddonDefinition,
    clock: Clock = Clock.System,
    requestsPerSecond: Int = 4,
) : CatalogProvider, StreamProvider, java.io.Closeable {

    override val id = definition.id
    override val displayName = definition.displayName
    override val attribution = definition.attribution

    override fun close() {
        client.close()
    }

    private val limiter = RateLimiter(requestsPerSecond, 1_000, clock)

    @Volatile private var activeBase: String = definition.baseUrls.first()
    @Volatile private var info: CatalogProviderInfo? = null
    override val knownInfo: CatalogProviderInfo? get() = info

    // ------------------------------------------------------------------ manifest

    override suspend fun describe(): AppResult<CatalogProviderInfo> {
        var last: AppError = AppError.Network()
        for (base in listOf(activeBase) + definition.baseUrls.filter { it != activeBase }) {
            limiter.acquire()
            when (val r = client.getJson("$base/manifest.json", JsonElement.serializer())) {
                is AppResult.Ok -> {
                    val obj = r.value as? JsonObject ?: return AppResult.Err(AppError.Unknown("Manifest at $base is not an object"))
                    if (isNuvioPluginRepository(obj)) return AppResult.Err(AppError.InvalidInput("NUVIO_PLUGINS", NUVIO_PLUGINS))
                    val parsed = parseManifest(obj, base)
                    activeBase = base
                    info = parsed
                    return AppResult.Ok(parsed)
                }
                is AppResult.Err -> last = r.error
            }
        }
        return AppResult.Err(last)
    }

    private fun parseManifest(m: JsonObject, base: String): CatalogProviderInfo {
        val topPrefixes = m.strings("idPrefixes")
        val topTypes = m.strings("types")
        val resources = mutableListOf<String>()
        val metaPrefixes = mutableListOf<String>()
        val streamPrefixes = mutableListOf<String>()
        val streamTypes = mutableListOf<String>()
        for (r in m.array("resources")) {
            when (r) {
                is JsonPrimitive -> {
                    resources += r.content
                    if (r.content == "meta") metaPrefixes += topPrefixes
                    if (r.content == "stream") { streamPrefixes += topPrefixes; streamTypes += topTypes }
                }
                is JsonObject -> r.str("name")?.let { name ->
                    resources += name
                    if (name == "meta") metaPrefixes += r.strings("idPrefixes").ifEmpty { topPrefixes }
                    if (name == "stream") {
                        streamPrefixes += r.strings("idPrefixes").ifEmpty { topPrefixes }
                        streamTypes += r.strings("types").ifEmpty { topTypes }
                    }
                }
                else -> Unit
            }
        }
        val catalogs = m.array("catalogs").mapNotNull { it as? JsonObject }.mapNotNull { c ->
            val type = typeOf(c.str("type")) ?: return@mapNotNull null
            val entry = StremioCatalogEntry(type, c.str("id") ?: return@mapNotNull null, c.str("name") ?: c.str("id")!!)
            if (!definition.includeCatalog(entry)) return@mapNotNull null
            val extras = c.array("extra").mapNotNull { it as? JsonObject }.mapNotNull { e ->
                e.str("name")?.let { CatalogExtra(it, e.bool("isRequired"), e.strings("options")) }
            }.toMutableList()
            // Legacy manifest fields.
            c.strings("extraSupported").forEach { n -> if (extras.none { it.name == n }) extras += CatalogExtra(n, n in c.strings("extraRequired")) }
            c.strings("genres").takeIf { it.isNotEmpty() }?.let { g ->
                val i = extras.indexOfFirst { it.name == "genre" }
                if (i >= 0) extras[i] = extras[i].copy(options = extras[i].options.ifEmpty { g }) else extras += CatalogExtra("genre", options = g)
            }
            CatalogDescriptor(id, entry.id, type, entry.name, definition.catalogLanguages(entry), definition.catalogTags(entry), extras)
        }
        val resourcePrefixes = m.array("resources").mapNotNull { it as? JsonObject }.flatMap { it.strings("idPrefixes") }
        val hints = m.obj("behaviorHints")
        return CatalogProviderInfo(id, m.str("name") ?: displayName, m.str("version"), m.str("description"), catalogs,
            resources.distinct(), metaPrefixes.distinct(), base, streamTypes.map { it.lowercase() }.distinct(), streamPrefixes.distinct(),
            logo = m.str("logo")?.takeIf { it.startsWith("https://") || it.startsWith("http://") },
            types = topTypes.map { it.lowercase() }.distinct(),
            idPrefixes = (topPrefixes + resourcePrefixes).distinct(),
            configurable = hints?.bool("configurable") == true || hints?.bool("configurationRequired") == true,
            p2p = hints?.bool("p2p") == true)
    }

    private suspend fun knownInfo(): AppResult<CatalogProviderInfo> = info?.let { AppResult.Ok(it) } ?: describe()

    // ------------------------------------------------------------------ catalog

    override suspend fun page(catalog: CatalogDescriptor, skip: Int, genre: String?): AppResult<CatalogPage> {
        // Catalogs without paging have one page only: do not ask the add-on for "skip" it ignores.
        if (skip > 0 && !catalog.supportsPaging) return AppResult.Ok(CatalogPage(emptyList(), null))
        val extras = buildList {
            genre?.let { add("genre" to it) }
            if (skip > 0) add("skip" to skip.toString())
        }
        return fetchCatalog(catalog, extras).let { r ->
            when (r) {
                // Paging counts what the add-on returned, including entries we dropped.
                is AppResult.Ok -> AppResult.Ok(CatalogPage(r.value.items, if (catalog.supportsPaging && r.value.rawCount > 0) skip + r.value.rawCount else null))
                is AppResult.Err -> r
            }
        }
    }

    override suspend fun search(query: String, type: CatalogType?): AppResult<List<CatalogItem>> {
        val info = when (val r = knownInfo()) { is AppResult.Ok -> r.value; is AppResult.Err -> return r }
        val searchable = info.catalogs.filter { it.supportsSearch && (type == null || it.type == type) }
        if (searchable.isEmpty()) return AppResult.Err(AppError.InvalidState("$displayName has no search"))
        val all = mutableListOf<CatalogItem>()
        for (catalog in searchable) {
            when (val r = fetchCatalog(catalog, listOf("search" to query))) {
                is AppResult.Ok -> all += r.value.items
                is AppResult.Err -> if (all.isEmpty() && catalog == searchable.last()) return r
            }
        }
        return AppResult.Ok(all.distinctBy { it.ref.id })
    }

    private class Fetched(val items: List<CatalogItem>, val rawCount: Int)

    private suspend fun fetchCatalog(catalog: CatalogDescriptor, extras: List<Pair<String, String>>): AppResult<Fetched> {
        val extraPath = if (extras.isEmpty()) "" else "/" + extras.joinToString("&") { (k, v) -> "$k=${enc(v)}" }
        val path = "/catalog/${typePath(catalog.type)}/${enc(catalog.id)}$extraPath.json"
        return when (val r = getWithFailover(path)) {
            is AppResult.Err -> r
            is AppResult.Ok -> {
                val metas = (r.value as? JsonObject)?.array("metas").orEmpty()
                val items = metas.mapNotNull { (it as? JsonObject)?.let { m -> toItem(m, catalog) } }.filter(definition.includeItem)
                AppResult.Ok(Fetched(items, metas.size))
            }
        }
    }

    // ------------------------------------------------------------------ meta

    override suspend fun metadata(ref: CatalogItemRef): AppResult<CatalogMetadata> {
        val info = when (val r = knownInfo()) { is AppResult.Ok -> r.value; is AppResult.Err -> return r }
        // No idPrefixes in the manifest means the add-on answers for any id.
        if (!info.supportsMeta || (info.metaIdPrefixes.isNotEmpty() && info.metaIdPrefixes.none { ref.id.startsWith(it) })) {
            return AppResult.Err(AppError.InvalidState("$displayName has no metadata for ${ref.id.take(20)}"))
        }
        return when (val r = getWithFailover("/meta/${typePath(ref.type)}/${enc(ref.id)}.json")) {
            is AppResult.Err -> r
            // Add-ons answer unknown ids with {}, {"meta":null} or even [].
            is AppResult.Ok -> (r.value as? JsonObject)?.obj("meta")?.let { AppResult.Ok(toMetadata(it, ref)) }
                ?: AppResult.Err(AppError.NotFound("${ref.id.take(40)} at $displayName"))
        }
    }

    // ------------------------------------------------------------------ streams

    override suspend fun hasStreams(): Boolean = (knownInfo() as? AppResult.Ok)?.value?.supportsStreams == true

    override suspend fun handles(type: CatalogType, id: String): Boolean {
        val info = (knownInfo() as? AppResult.Ok)?.value ?: return false
        if (!info.supportsStreams) return false
        val typeOk = info.streamTypes.isEmpty() || typePath(type) in info.streamTypes || (type == CatalogType.SERIES && "tv" in info.streamTypes)
        return typeOk && (info.streamIdPrefixes.isEmpty() || info.streamIdPrefixes.any { id.startsWith(it) })
    }

    override suspend fun streams(type: CatalogType, id: String): AppResult<List<AddonStream>> {
        if (!hasStreams()) return AppResult.Err(AppError.InvalidState("$displayName has no streams"))
        return when (val r = getWithFailover("/stream/${typePath(type)}/${enc(id)}.json")) {
            is AppResult.Err -> r
            is AppResult.Ok -> AppResult.Ok((r.value as? JsonObject)?.array("streams").orEmpty().mapNotNull { (it as? JsonObject)?.let(::toStream) })
        }
    }

    private fun toStream(s: JsonObject): AddonStream? {
        val hints = s.obj("behaviorHints")
        val headers = hints?.obj("proxyHeaders")?.obj("request")?.mapNotNull { (k, v) ->
            val value = (v as? JsonPrimitive)?.content ?: return@mapNotNull null
            if (k.isBlank() || k.lowercase() in BLOCKED_HEADERS) return@mapNotNull null
            if (k.any { it == '\r' || it == '\n' || it == ':' } || value.any { it == '\r' || it == '\n' }) return@mapNotNull null
            k to value
        }?.toMap().orEmpty()
        val rawUrl = s.str("url")
        // Some add-ons give torrents as magnet links instead of infoHash + sources.
        val isMagnet = rawUrl?.startsWith("magnet:", ignoreCase = true) == true
        val magnet = if (isMagnet) Magnets.parse(rawUrl!!) else null
        val url = rawUrl?.takeIf { !isMagnet }
        val rawExternal = s.str("externalUrl") ?: s.str("ytId")?.let { "https://www.youtube.com/watch?v=$it" }
        val external = rawExternal?.takeIf {
            (it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)) &&
                it.none { ch -> ch == '\r' || ch == '\n' }
        }
        val hash = s.str("infoHash")?.lowercase() ?: magnet?.infoHash
        if (url == null && external == null && hash == null) return null
        return AddonStream(
            addon = displayName,
            name = s.str("name") ?: displayName,
            description = s.str("description") ?: s.str("title"),
            url = url, externalUrl = external, infoHash = hash, headers = headers,
            fileIdx = s.str("fileIdx")?.toIntOrNull()?.takeIf { it >= 0 },
            sources = (s.strings("sources") + magnet?.trackers.orEmpty().map { "tracker:$it" }).distinct(),
            fileName = hints?.str("filename"),
            sizeBytes = hints?.str("videoSize")?.toLongOrNull()?.takeIf { it > 0 },
        )
    }

    /** A Nuvio plugin repository lists JavaScript "scrapers" and none of the add-on resources. */
    private fun isNuvioPluginRepository(m: JsonObject): Boolean =
        m["scrapers"] is kotlinx.serialization.json.JsonArray && m["resources"] == null && m["catalogs"] == null

    // ------------------------------------------------------------------ plumbing

    /** Primary base first; on network/server trouble the other mirrors, remembering the one that worked. */
    private suspend fun getWithFailover(path: String): AppResult<JsonElement> {
        val bases = listOf(activeBase) + definition.baseUrls.filter { it != activeBase }
        var last: AppResult<JsonElement> = AppResult.Err(AppError.Network())
        for (base in bases) {
            limiter.acquire()
            val r = client.getJson(base + path, JsonElement.serializer())
            if (r is AppResult.Ok) { activeBase = base; return r }
            last = r
            val e = (r as AppResult.Err).error
            val transient = e is AppError.Network || e is AppError.Timeout || (e is AppError.Remote && e.isServerError)
            if (!transient) return r
        }
        return last
    }

    private fun toItem(m: JsonObject, catalog: CatalogDescriptor): CatalogItem? {
        val rawId = m.str("id") ?: return null
        val ids = StremioIds.parse(rawId)
        val type = typeOf(m.str("type")) ?: catalog.type
        val title = m.str("name") ?: ids.title ?: return null
        return CatalogItem(
            ref = CatalogItemRef(id, type, rawId, ids.imdbId, ids.tmdbId),
            title = title,
            year = firstYear(m.str("year")) ?: firstYear(m.str("releaseInfo")) ?: ids.year,
            posterUrl = m.str("poster") ?: ids.posterUrl,
            backdropUrl = m.str("background"),
            description = m.str("description") ?: ids.description,
            genres = (m.strings("genres") + m.strings("genre")).distinct(),
            rating = m.str("imdbRating")?.toDoubleOrNull(),
            runtimeMinutes = parseRuntimeMinutes(m.str("runtime")),
            cast = m.strings("cast"),
            directors = m.strings("director"),
            languages = catalog.languages,
            catalogId = catalog.id,
        )
    }

    private fun toMetadata(m: JsonObject, ref: CatalogItemRef): CatalogMetadata {
        val ids = StremioIds.parse(ref.id)
        // Add-ons keyed on other ids (tmdb:, kitsu:) often still say the IMDb id: stream add-ons need it.
        val imdb = ref.imdbId ?: listOfNotNull(m.str("imdb_id"), m.str("imdbId"), m.str("id")).firstOrNull { IMDB.matches(it) }
        return CatalogMetadata(
            ref = ref.copy(imdbId = imdb),
            title = m.str("name") ?: ids.title ?: ref.id,
            year = firstYear(m.str("year")) ?: firstYear(m.str("releaseInfo")) ?: ids.year,
            description = m.str("description") ?: ids.description,
            posterUrl = m.str("poster") ?: ids.posterUrl,
            backdropUrl = m.str("background"),
            genres = (m.strings("genres") + m.strings("genre")).distinct(),
            cast = m.strings("cast"),
            directors = m.strings("director"),
            runtimeMinutes = parseRuntimeMinutes(m.str("runtime")),
            rating = m.str("imdbRating")?.toDoubleOrNull(),
            releaseDate = m.str("released")?.take(10),
            originalLanguage = m.str("language"),
            videos = m.array("videos").mapNotNull { it as? JsonObject }.mapNotNull { v ->
                val vid = v.str("id") ?: return@mapNotNull null
                CatalogVideo(
                    id = vid,
                    season = v.str("season")?.toIntOrNull(),
                    episode = (v.str("episode") ?: v.str("number"))?.toIntOrNull(),
                    title = v.str("name") ?: v.str("title"),
                    released = v.str("released")?.take(10),
                    thumbnail = v.str("thumbnail"),
                    overview = v.str("overview") ?: v.str("description"),
                )
            }.sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 })),
        )
    }

    private fun typeOf(text: String?): CatalogType? = when (text?.lowercase()) {
        "movie" -> CatalogType.MOVIE
        "series", "tv" -> CatalogType.SERIES
        else -> null
    }

    private fun typePath(type: CatalogType) = if (type == CatalogType.MOVIE) "movie" else "series"

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    companion object {
        private val IMDB = Regex("tt\\d{5,}")
        private val BLOCKED_HEADERS = setOf("host", "cookie", "authorization", "proxy-authorization", "transfer-encoding", "content-length")
        private val HOURS_MINUTES_REGEX = Regex("(\\d+)\\s*(?:h|hr|hrs|hour|hours)\\b(?:\\s*(\\d+)\\s*(?:m|min|mins|minute|minutes)?\\b)?")
        private val FIRST_NUMBER_REGEX = Regex("(\\d+)")
        const val NUVIO_PLUGINS = "This is a Nuvio plugin repository, which YourStream doesn't use. " +
            "Paste a Stremio or Nuvio add-on link instead (it ends in manifest.json)."

        /** Parses runtimes like `"1 h 45 min"` → 105, `"2h 30m"` → 150, `"120 min"` → 120. */
        internal fun parseRuntimeMinutes(runtime: String?): Int? {
            val raw = runtime?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
            HOURS_MINUTES_REGEX.find(raw)?.let { m ->
                val hours = m.groupValues[1].toIntOrNull() ?: return null
                val mins = m.groupValues[2].toIntOrNull() ?: 0
                return (hours * 60 + mins).takeIf { it > 0 }
            }
            return FIRST_NUMBER_REGEX.find(raw)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }
        }
    }
}
