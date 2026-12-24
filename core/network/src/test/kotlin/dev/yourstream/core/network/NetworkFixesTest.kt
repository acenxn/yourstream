package dev.yourstream.core.network

import dev.yourstream.core.common.AppError
import dev.yourstream.core.common.AppResult
import dev.yourstream.core.common.Clock
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import org.junit.Test
import java.net.SocketTimeoutException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NetworkFixesTest {

    @Test
    fun forbiddenMapsToRemoteInsteadOfNotConfigured() = runTest {
        val client = HttpClients.create(MockEngine {
            respond("Forbidden", HttpStatusCode.Forbidden, headersOf(HttpHeaders.ContentType, "text/plain"))
        })
        try {
            val result = client.getJson("https://example.com/data", JsonElement.serializer())
            val err = assertIs<AppResult.Err>(result).error
            val remote = assertIs<AppError.Remote>(err)
            assertEquals(403, remote.status)
        } finally {
            client.close()
        }
    }

    @Test
    fun socketTimeoutMapsToTimeoutError() = runTest {
        val client = HttpClients.create(MockEngine {
            throw SocketTimeoutException("read timed out")
        })
        try {
            val result = client.getJson("https://example.com/slow", JsonElement.serializer())
            val err = assertIs<AppResult.Err>(result).error
            assertIs<AppError.Timeout>(err)
        } finally {
            client.close()
        }
    }

    @Test
    fun retryAfterSupportsDelaySecondsAndHttpDates() {
        val now = 1_700_000_000_000L
        assertEquals(42, parseRetryAfterSeconds("42", now))
        assertEquals(1, parseRetryAfterSeconds("0", now))
        assertEquals(3_600, parseRetryAfterSeconds("99999", now))
        assertEquals(10, parseRetryAfterSeconds("not-a-date", now))

        val futureDate = DateTimeFormatter.RFC_1123_DATE_TIME.format(
            Instant.ofEpochMilli(now + 125_000L).atOffset(ZoneOffset.UTC),
        )
        assertEquals(125, parseRetryAfterSeconds(futureDate, now))
    }

    @Test
    fun oversizedContentLengthIsRejectedBeforeOom() = runTest {
        val payload = "{\"x\":\"" + "a".repeat(256) + "\"}"
        val client = HttpClients.create(MockEngine {
            respond(payload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val response = client.get("https://example.com/huge")
            val err = kotlin.runCatching { readBodyCapped(response, maxBytes = 64) }.exceptionOrNull()
            assertTrue(err != null && (err.message?.contains("64") == true))
        } finally {
            client.close()
        }
    }

    @Test
    fun rateLimiterRecoversFromBackwardClockJump() = runTest {
        var now = 100_000L
        val limiter = RateLimiter(permits = 2, perMillis = 1_000L, clock = Clock { now })
        limiter.acquire() // tokens = 1, refilledAt = 100_000
        now = 50_000L // NTP backward jump of 50s
        limiter.acquire() // tokens = 0, refilledAt reset to 50_000
        now = 51_000L // +1s from jumped-back time (still 49s behind original 100_000)
        limiter.acquire() // refills immediately instead of stalling 49s
    }

    @Test
    fun serviceHealthResetClearsDisabledState() {
        val health = ServiceHealth(Clock { 1_000L })
        health.onError("tmdb", AppError.NotConfigured("bad key"))
        assertEquals(ServiceState.DISABLED, health.status("tmdb").state)
        health.reset("tmdb")
        val after = health.status("tmdb")
        assertEquals(ServiceState.AVAILABLE, after.state)
        assertEquals(0, after.consecutiveFailures)
        assertNull(after.lastError)
        assertTrue(health.canCall("tmdb"))
    }
}
