package dev.yourstream.playback.media3

import android.content.Context
import android.media.MediaCodec
import android.media.MediaFormat
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.PersistableBundle
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.ThrowingRunnable
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.CryptoInfo
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.test.utils.FakeClock
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.media3.test.utils.robolectric.TestPlayerRunHelper
import androidx.test.core.app.ApplicationProvider
import dev.yourstream.playback.testing.TestMedia
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowTrace
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class PlayerRenderersTest {

    @get:Rule
    val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir: File = Files.createTempDirectory("renderers-test").toFile()

    @Before
    fun setUp() {
        ShadowTrace.setEnabled(false)
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun controllableAudioSinkForwardsConfigureAndAllDefaultMethods() {
        var forcePcm = false
        val sink = ControllableAudioSink(DefaultAudioSink.Builder(context).build()) { forcePcm }
        val pcm = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setPcmEncoding(C.ENCODING_PCM_16BIT)
            .setChannelCount(2)
            .setSampleRate(48_000)
            .build()
        val eac3 = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_E_AC3)
            .setChannelCount(6)
            .setSampleRate(48_000)
            .build()

        sink.setClock(FakeClock(true))
        sink.setPlayerId(PlayerId.UNSET)
        sink.getAudioCapabilities()
        sink.setOutputStreamOffsetUs(0L)
        sink.configure(AudioSink.AudioSinkConfig.Builder(pcm).build())
        sink.configure(pcm, 0, null)

        forcePcm = true
        assertFalse(sink.supportsFormat(eac3))
        assertEquals(AudioSink.SINK_FORMAT_UNSUPPORTED, sink.getFormatSupport(eac3))
        assertEquals(AudioOffloadSupport.DEFAULT_UNSUPPORTED, sink.getFormatOffloadSupport(eac3))
        assertTrue(sink.supportsFormat(pcm))
        sink.release()
    }

    @Test
    fun hdr10PlusMaskingCodecAdapterForwardsDefaultMethods() {
        var useBufferCalled = false
        var listenerRegistered = false
        val stub = object : MediaCodecAdapter {
            override fun dequeueInputBufferIndex(): Int = -1
            override fun dequeueOutputBufferIndex(bufferInfo: MediaCodec.BufferInfo): Int = -1
            override fun getOutputFormat(): MediaFormat = MediaFormat()
            override fun getInputBuffer(index: Int): ByteBuffer? = null
            override fun getOutputBuffer(index: Int): ByteBuffer? = null
            override fun queueInputBuffer(index: Int, offset: Int, size: Int, presentationTimeUs: Long, flags: Int) = Unit
            override fun queueSecureInputBuffer(index: Int, offset: Int, info: CryptoInfo, presentationTimeUs: Long, flags: Int) = Unit
            override fun releaseOutputBuffer(index: Int, render: Boolean) = Unit
            override fun releaseOutputBuffer(index: Int, renderTimeStampNs: Long) = Unit
            override fun flush() = Unit
            override fun release() = Unit
            override fun setOnFrameRenderedListener(listener: MediaCodecAdapter.OnFrameRenderedListener, handler: Handler) = Unit
            override fun setOutputSurface(surface: Surface) = Unit
            override fun detachOutputSurface() = Unit
            override fun setParameters(params: Bundle) = Unit
            override fun setVideoScalingMode(scalingMode: Int) = Unit
            override fun needsReconfiguration(): Boolean = false
            override fun getMetrics(): PersistableBundle = PersistableBundle()
            override fun subscribeToVendorParameters(names: MutableList<String>) = Unit
            override fun unsubscribeFromVendorParameters(names: MutableList<String>) = Unit

            override fun <E : Exception> useBuffer(runnable: ThrowingRunnable<E>) {
                useBufferCalled = true
                runnable.run()
            }

            override fun registerOnBufferAvailableListener(
                listener: MediaCodecAdapter.OnBufferAvailableListener,
            ): Boolean {
                listenerRegistered = true
                return true
            }
        }

        val wrapped = Hdr10PlusMaskingCodecAdapter(stub) { false }
        var bodyRan = false
        wrapped.useBuffer(ThrowingRunnable<RuntimeException> { bodyRan = true })
        assertTrue(useBufferCalled)
        assertTrue(bodyRan)
        assertTrue(wrapped.registerOnBufferAvailableListener(object : MediaCodecAdapter.OnBufferAvailableListener {}))
        assertTrue(listenerRegistered)
    }

    @Test
    fun playerRenderersPlayMp4WithAudioAndVideoEnabled() {
        val file = TestMedia.file(TestMedia.SMALL_360P, dir)
        val player = ExoPlayer.Builder(context, playerRenderers(context, CodecSessionState()))
            .setClock(FakeClock(true))
            .build()
        try {
            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            player.playWhenReady = true
            player.prepare()
            TestPlayerRunHelper.run(player).withTimeoutMs(30_000).untilState(Player.STATE_READY)

            assertEquals(Player.STATE_READY, player.playbackState)
            assertNull(player.playerError)
            assertNotNull(player.videoFormat)
            assertNotNull(player.audioFormat)
        } finally {
            player.release()
        }
    }
}
