package dev.yourstream.ui.core

import android.content.Context
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import okhttp3.OkHttpClient
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import okio.Path.Companion.toPath
import java.util.concurrent.TimeUnit

/**
 * The app's poster loader: a browser-like User-Agent (some image hosts refuse unknown clients),
 * timeouts and connection retries for slow mobile networks, [ImageRouting] for hosts the
 * network blocks, a 25 % memory cache and a 300 MB disk cache so scrolling a big library does
 * not download posters twice.
 */
fun appImageLoader(context: Context, thumbnails: ThumbnailSource? = null): ImageLoader {
    val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true).followSslRedirects(true)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).header("Accept", "image/avif,image/webp,image/*,*/*;q=0.8").build())
        }
        .addInterceptor(ImageRouting())
        // Inside the routing: a blocked DNS answer is retried with secure DNS before any proxy.
        .addInterceptor(dev.yourstream.core.network.SecureDns.Retry())
        .dns(dev.yourstream.core.network.SecureDns.dns)
        .build()
    return ImageLoader.Builder(context)
        .components {
            add(OkHttpNetworkFetcherFactory(callFactory = { client }))
            thumbnails?.let { add(TelegramThumbFetcher.Factory(it)) }
        }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.25).build() }
        .diskCache { DiskCache.Builder().directory(context.cacheDir.resolve("posters").toOkioPath()).maxSizeBytes(300L * 1024 * 1024).build() }
        .crossfade(150)
        .build()
}

/**
 * Image hosts this network cannot reach are fetched through public image proxies instead.
 *
 * Some Indian ISPs (Jio above all) block TMDB, whose image server holds most posters; a poster
 * from there would never load. A request that fails (no connection, a block page instead of an
 * image, 403/451/5xx) is repeated through wsrv.nl, then WordPress's i0.wp.com, which fetch the
 * image on their side. The failing host is remembered for 30 minutes, so the next posters go
 * straight to a proxy instead of waiting for the block again. 404s are real: never proxied.
 *
 * The proxies see the image's address (which title's poster) and the device's IP address, so
 * they can be turned off ([enabled], Settings → Integrations → Image proxies); a blocked poster
 * then shows the title placeholder.
 */
class ImageRouting(
    private val now: () -> Long = System::currentTimeMillis,
    private val routes: (okhttp3.HttpUrl) -> List<String> = ::proxies,
    private val enabled: () -> Boolean = { useProxies },
) : okhttp3.Interceptor {
    private val blockedUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()

    override fun intercept(chain: okhttp3.Interceptor.Chain): okhttp3.Response {
        val request = chain.request()
        if (!enabled()) return chain.proceed(request)
        val proxyRoutes = routes(request.url)
        if (proxyRoutes.isEmpty()) return chain.proceed(request)
        val host = request.url.host
        var directError: java.io.IOException? = null
        var directFailed = false
        if ((blockedUntil[host] ?: 0L) <= now()) {
            try {
                val direct = chain.proceed(request)
                if (direct.isSuccessful && direct.isImage()) {
                    blockedUntil.remove(host)
                    return direct
                }
                if (direct.code == 404 || direct.code == 410) return direct
                direct.close()
                directFailed = true
            } catch (e: java.io.IOException) {
                if (chain.call().isCanceled()) throw e
                directError = e
                directFailed = true
            }
        }
        var last: java.io.IOException? = directError
        for (route in proxyRoutes) {
            try {
                val proxied = chain.proceed(request.newBuilder().url(route).build())
                if (proxied.isSuccessful && proxied.isImage()) {
                    if (directFailed) blockedUntil[host] = now() + BLOCK_MS
                    return proxied
                }
                proxied.close()
            } catch (e: java.io.IOException) {
                if (chain.call().isCanceled()) throw e
                last = e
            }
        }
        throw last ?: java.io.IOException("image not reachable: $host")
    }

    private fun okhttp3.Response.isImage(): Boolean {
        val type = header("Content-Type")?.lowercase() ?: return true
        return type.startsWith("image/") || type.startsWith("application/octet-stream") || type.startsWith("binary/")
    }

    companion object {
        private const val BLOCK_MS = 30 * 60_000L
        private val SENSITIVE_QUERY_KEYS = listOf("token", "key", "auth", "secret", "sig", "pass")

        /** Settings → "Image proxies" (on by default; see the class description). */
        @Volatile var useProxies: Boolean = true

        /** The same image through public image proxies, in order (pure; tested). */
        fun proxies(url: okhttp3.HttpUrl): List<String> {
            if (isPrivateOrLocalHost(url.host) || hasSensitiveCredentials(url)) return emptyList()
            val bare = url.toString().substringAfter("://")
            return listOf(
                "https://wsrv.nl/?url=" + java.net.URLEncoder.encode(url.toString(), "UTF-8"),
                "https://i0.wp.com/" + bare.substringBefore('?') + (if (url.isHttps) "?ssl=1" else ""),
            )
        }

        private fun hasSensitiveCredentials(url: okhttp3.HttpUrl): Boolean {
            if (url.username.isNotEmpty() || url.password.isNotEmpty()) return true
            return url.queryParameterNames.any { name ->
                val lower = name.lowercase(java.util.Locale.ROOT)
                SENSITIVE_QUERY_KEYS.any { sensitive -> lower == sensitive || lower.contains(sensitive) }
            }
        }
    }
}

internal fun isPrivateOrLocalHost(rawHost: String): Boolean {
    val host = rawHost.trim().lowercase(java.util.Locale.ROOT).removePrefix("[").removeSuffix("]")
    if (host.isEmpty()) return false
    if (host == "localhost" || host == "::1" || host == "0:0:0:0:0:0:0:1" || host.endsWith(".local") || host.endsWith(".lan")) return true
    val parts = host.split('.')
    if (parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }) {
        val a = parts[0].toInt()
        val b = parts[1].toInt()
        if (a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b in 16..31) || (a == 169 && b == 254)) return true
    }
    return false
}

private fun extractHost(httpUrl: String): String {
    val afterScheme = httpUrl.substringAfter("://")
    val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
    val hostPort = authority.substringAfter('@')
    return if (hostPort.startsWith("[")) hostPort.substringBefore(']') + "]" else hostPort.substringBefore(':')
}

/**
 * Artwork models in the order to try them. A title's artwork is one or more models separated by
 * new lines (its poster, then its Telegram thumbnail); in portrait (poster) slots, Telegram
 * thumbnails are only used when the thumbnail itself is portrait, never a channel's square logo
 * or a landscape video frame (pure; tested).
 */
fun artworkSources(artwork: String?, portraitSlot: Boolean): List<String> =
    artwork.orEmpty().split('\n').mapNotNull(::posterUrl)
        .map { if (portraitSlot && it.startsWith(TelegramThumbs.PREFIX)) TelegramThumbs.POSTER_PREFIX + it.removePrefix(TelegramThumbs.PREFIX) else it }
        .distinct()

/**
 * Poster links as add-ons and metadata give them, made loadable: `http://` is upgraded to
 * `https://` for public hosts (Android blocks plain HTTP), while private/LAN/localhost URLs stay
 * `http://`; protocol-relative `//host/…` gets `https:`, blanks are null.
 */
fun posterUrl(url: String?): String? {
    val u = url?.trim()?.takeIf { it.isNotEmpty() && it != "null" && it != "N/A" } ?: return null
    return when {
        u.startsWith(TelegramThumbs.PREFIX) || u.startsWith(TelegramThumbs.POSTER_PREFIX) -> u
        u.startsWith("//") -> "https:$u"
        u.startsWith("http://", ignoreCase = true) -> {
            if (isPrivateOrLocalHost(extractHost(u))) u else "https://" + u.substring(7)
        }
        u.startsWith("https://", ignoreCase = true) -> u
        else -> null
    }
}

private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

/**
 * A video's own Telegram thumbnail, as artwork for titles without a matched poster. Movie
 * channels usually upload the poster as the thumbnail, so this is often exactly the right image.
 */
fun interface ThumbnailSource {
    /** Local file of the thumbnail of message [messageId] in [chatId] (downloaded if needed), or null. */
    suspend fun localPath(chatId: Long, messageId: Long): String?
}

object TelegramThumbs {
    const val PREFIX = "tgthumb://thumb/"
    /** The same thumbnail, but only when it is portrait (a poster); square logos and video frames are refused. */
    const val POSTER_PREFIX = "tgthumb://poster/"

    /** Image model for the thumbnail of a message; "chatId:messageId" from the library ([ref]). */
    fun url(ref: String): String = PREFIX + ref.replace(':', '/')

    internal fun parse(url: String): Pair<Long, Long>? {
        val parts = url.removePrefix(PREFIX).removePrefix(POSTER_PREFIX).split('/')
        return parts.getOrNull(0)?.toLongOrNull()?.let { c -> parts.getOrNull(1)?.toLongOrNull()?.let { m -> c to m } }
    }

    /** Portrait enough to be a poster: at least 1.15 times as tall as wide (pure; tested). */
    fun isPosterShaped(width: Int, height: Int): Boolean = width > 0 && height >= width * 1.15f
}

private class TelegramThumbFetcher(private val url: String, private val source: ThumbnailSource) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val (chat, message) = TelegramThumbs.parse(url) ?: throw java.io.IOException("bad thumbnail reference")
        val path = source.localPath(chat, message) ?: throw java.io.IOException("no thumbnail")
        if (url.startsWith(TelegramThumbs.POSTER_PREFIX)) {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(path, bounds)
            if (!TelegramThumbs.isPosterShaped(bounds.outWidth, bounds.outHeight)) throw java.io.IOException("thumbnail is not a poster")
        }
        return SourceFetchResult(ImageSource(path.toPath(), FileSystem.SYSTEM), mimeType = null, dataSource = DataSource.DISK)
    }

    class Factory(private val source: ThumbnailSource) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            val s = data.toString()
            return if (s.startsWith(TelegramThumbs.PREFIX) || s.startsWith(TelegramThumbs.POSTER_PREFIX)) TelegramThumbFetcher(s, source) else null
        }
    }
}
