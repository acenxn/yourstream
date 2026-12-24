package dev.yourstream.ui.core

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ImageRoutingTest {
    private val origin = MockWebServer()
    private val proxy = MockWebServer()
    private var clock = 0L

    @Before fun start() { origin.start(); proxy.start() }
    @After fun stop() { origin.close(); proxy.close() }

    private var proxiesOn = true

    private fun client() = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS)
        .addInterceptor(ImageRouting({ clock }, { url -> listOf(proxy.url("/p?url=" + url.encodedPath).toString()) }, { proxiesOn }))
        .build()

    private fun image() = MockResponse.Builder().code(200).setHeader("Content-Type", "image/jpeg").body("JPEG").build()
    private fun get(c: OkHttpClient, path: String) = c.newCall(Request.Builder().url(origin.url(path)).build()).execute()

    @Test
    fun reachableImagesComeDirectly() {
        origin.enqueue(image())
        get(client(), "/t/p/w342/a.jpg").use { assertEquals(200, it.code); assertEquals("JPEG", it.body.string()) }
        assertEquals(0, proxy.requestCount)
    }

    @Test
    fun blockPagesAndDeadHostsGoThroughTheProxyAndAreRemembered() {
        val c = client()
        // An ISP block page: 200, but HTML instead of an image.
        origin.enqueue(MockResponse.Builder().code(200).setHeader("Content-Type", "text/html").body("<html>blocked</html>").build())
        proxy.enqueue(image())
        get(c, "/t/p/w342/a.jpg").use { assertEquals(200, it.code); assertEquals("JPEG", it.body.string()) }
        assertEquals("/p?url=/t/p/w342/a.jpg", proxy.takeRequest().target)

        // The host is remembered: the next poster goes straight to the proxy.
        proxy.enqueue(image())
        get(c, "/t/p/w342/b.jpg").use { assertEquals(200, it.code) }
        assertEquals(1, origin.requestCount)

        // After 30 minutes the host is tried again.
        clock += 31 * 60_000L
        origin.enqueue(image())
        get(c, "/t/p/w342/c.jpg").use { assertEquals(200, it.code) }
        assertEquals(2, origin.requestCount)
    }

    @Test
    fun aHostThatCannotBeReachedIsProxied() {
        val dead = "http://127.0.0.1:1/t/p/w342/a.jpg" // nothing listens on port 1
        proxy.enqueue(image())
        client().newCall(Request.Builder().url(dead).build()).execute().use { assertEquals(200, it.code) }
        assertEquals(1, proxy.requestCount)
    }

    @Test
    fun withProxiesOffABlockedPosterNeverReachesAProxy() {
        proxiesOn = false
        origin.enqueue(MockResponse.Builder().code(200).setHeader("Content-Type", "text/html").body("<html>blocked</html>").build())
        get(client(), "/t/p/w342/a.jpg").use { assertEquals("<html>blocked</html>", it.body.string()) }
        val dead = "http://127.0.0.1:1/t/p/w342/a.jpg"
        runCatching { client().newCall(Request.Builder().url(dead).build()).execute().close() }
        assertEquals(0, proxy.requestCount)
    }

    @Test
    fun missingImagesAreNotProxied() {
        origin.enqueue(MockResponse.Builder().code(404).build())
        get(client(), "/t/p/w342/none.jpg").use { assertEquals(404, it.code) }
        assertEquals(0, proxy.requestCount)
    }

    @Test
    fun publicProxies() {
        val routes = ImageRouting.proxies("https://image.tmdb.org/t/p/w342/abc.jpg".toHttpUrl())
        assertEquals("https://wsrv.nl/?url=https%3A%2F%2Fimage.tmdb.org%2Ft%2Fp%2Fw342%2Fabc.jpg", routes[0])
        assertEquals("https://i0.wp.com/image.tmdb.org/t/p/w342/abc.jpg?ssl=1", routes[1])
    }

    @Test
    fun privateLanAndCredentialedUrlsAreNeverSentToThirdPartyProxies() {
        assertTrue(ImageRouting.proxies("http://192.168.1.5:8096/poster.jpg".toHttpUrl()).isEmpty())
        assertTrue(ImageRouting.proxies("http://10.0.0.2/poster.jpg".toHttpUrl()).isEmpty())
        assertTrue(ImageRouting.proxies("http://172.16.0.1/poster.jpg".toHttpUrl()).isEmpty())
        assertTrue(ImageRouting.proxies("http://172.31.255.1/poster.jpg".toHttpUrl()).isEmpty())
        assertTrue(ImageRouting.proxies("http://127.0.0.1:8080/poster.jpg".toHttpUrl()).isEmpty())
        assertTrue(ImageRouting.proxies("http://localhost:8080/poster.jpg".toHttpUrl()).isEmpty())
        assertTrue(ImageRouting.proxies("http://nas.local/poster.jpg".toHttpUrl()).isEmpty())
        assertTrue(ImageRouting.proxies("http://media.lan/poster.jpg".toHttpUrl()).isEmpty())
        assertTrue(ImageRouting.proxies("http://[::1]:8080/poster.jpg".toHttpUrl()).isEmpty())
        assertTrue(ImageRouting.proxies("https://cdn.example.com/p.jpg?token=abc".toHttpUrl()).isEmpty())
        assertTrue(ImageRouting.proxies("https://cdn.example.com/p.jpg?api_key=abc".toHttpUrl()).isEmpty())
        assertTrue(ImageRouting.proxies("https://cdn.example.com/p.jpg?auth=1".toHttpUrl()).isEmpty())
        assertTrue(ImageRouting.proxies("https://cdn.example.com/p.jpg?secret=xyz".toHttpUrl()).isEmpty())
        assertTrue(ImageRouting.proxies("https://cdn.example.com/p.jpg?sig=deadbeef".toHttpUrl()).isEmpty())
        assertTrue(ImageRouting.proxies("https://cdn.example.com/p.jpg?pass=123".toHttpUrl()).isEmpty())
        assertTrue(ImageRouting.proxies("http://172.32.0.1/poster.jpg".toHttpUrl()).isNotEmpty())
    }

    @Test
    fun offlineFailuresDoNotPoisonBlockedHostCache() {
        val c = client()
        // Both direct and proxy fail (simulating device offline).
        origin.enqueue(MockResponse.Builder().code(503).build())
        proxy.enqueue(MockResponse.Builder().code(503).build())
        val failed = runCatching { get(c, "/t/p/w342/a.jpg").close() }.isFailure
        assertTrue(failed)
        assertEquals(1, origin.requestCount)
        assertEquals(1, proxy.requestCount)

        // When back online, origin is tried directly again (not skipped for 30 minutes).
        origin.enqueue(image())
        get(c, "/t/p/w342/b.jpg").use { assertEquals(200, it.code); assertEquals("JPEG", it.body.string()) }
        assertEquals(2, origin.requestCount)
        assertEquals(1, proxy.requestCount)
    }

    @Test
    fun privateAndLanHttpUrlsAreNotUpgradedToHttps() {
        assertEquals("http://10.0.0.5:8096/p.jpg", posterUrl("http://10.0.0.5:8096/p.jpg"))
        assertEquals("http://192.168.0.10/p.jpg", posterUrl("http://192.168.0.10/p.jpg"))
        assertEquals("http://172.16.1.2/p.jpg", posterUrl("http://172.16.1.2/p.jpg"))
        assertEquals("http://172.31.1.2/p.jpg", posterUrl("http://172.31.1.2/p.jpg"))
        assertEquals("https://172.32.1.2/p.jpg", posterUrl("http://172.32.1.2/p.jpg"))
        assertEquals("http://127.0.0.1:8080/p.jpg", posterUrl("http://127.0.0.1:8080/p.jpg"))
        assertEquals("http://localhost:8080/p.jpg", posterUrl("http://localhost:8080/p.jpg"))
        assertEquals("http://plex.local/p.jpg", posterUrl("http://plex.local/p.jpg"))
        assertEquals("http://nas.lan/p.jpg", posterUrl("http://nas.lan/p.jpg"))
        assertEquals("http://[::1]:8080/p.jpg", posterUrl("http://[::1]:8080/p.jpg"))
    }

    @Test
    fun artworkSourcesInOrder() {
        val art = "https://image.tmdb.org/a.jpg\ntgthumb://thumb/1/2"
        assertEquals(listOf("https://image.tmdb.org/a.jpg", "tgthumb://poster/1/2"), artworkSources(art, portraitSlot = true), "poster slots ask for poster-shaped thumbnails")
        assertEquals(listOf("https://image.tmdb.org/a.jpg", "tgthumb://thumb/1/2"), artworkSources(art, portraitSlot = false))
        assertEquals(listOf("https://x.example/b.jpg"), artworkSources("http://x.example/b.jpg\n\nnull", portraitSlot = true), "http upgraded, blanks dropped")
        assertTrue(artworkSources(null, true).isEmpty())
        assertTrue(TelegramThumbs.isPosterShaped(213, 320))
        assertTrue(!TelegramThumbs.isPosterShaped(320, 320), "square channel logos are not posters")
        assertTrue(!TelegramThumbs.isPosterShaped(320, 180), "video frames are not posters")
    }
}
