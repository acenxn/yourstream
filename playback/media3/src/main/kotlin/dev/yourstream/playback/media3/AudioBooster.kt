package dev.yourstream.playback.media3

import android.media.audiofx.LoudnessEnhancer
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi

/**
 * Safe wrapper around Android's [LoudnessEnhancer] for optional dialogue/volume boost (0..+100%,
 * mapped to 0..1500 mB / +15 dB). All audiofx calls are guarded so devices or test environments
 * without audio effect support degrade cleanly.
 */
@OptIn(UnstableApi::class)
class AudioBooster {
    private var enhancer: LoudnessEnhancer? = null
    private var sessionId: Int = C.AUDIO_SESSION_ID_UNSET

    @Volatile var boostPercent: Int = 0
        private set

    fun attach(audioSessionId: Int) {
        if (audioSessionId <= 0 || audioSessionId == C.AUDIO_SESSION_ID_UNSET) return
        if (sessionId == audioSessionId) {
            if (boostPercent > 0 && enhancer == null) applyGain()
            return
        }
        releaseEnhancer()
        sessionId = audioSessionId
        if (boostPercent > 0) applyGain()
    }

    fun setBoost(percent: Int) {
        val clamped = percent.coerceIn(0, MAX_BOOST_PERCENT)
        boostPercent = clamped
        if (clamped == 0) {
            releaseEnhancer()
        } else {
            applyGain()
        }
    }

    private fun applyGain() {
        val sid = sessionId
        if (sid <= 0 || sid == C.AUDIO_SESSION_ID_UNSET) return
        val targetMb = percentToMillibels(boostPercent)
        runCatching {
            val fx = enhancer ?: LoudnessEnhancer(sid).also { enhancer = it }
            fx.setTargetGain(targetMb)
            fx.enabled = true
        }.onFailure {
            releaseEnhancer()
        }
    }

    private fun releaseEnhancer() {
        val fx = enhancer ?: return
        enhancer = null
        runCatching { fx.enabled = false }
        runCatching { fx.release() }
    }

    fun release() {
        releaseEnhancer()
        sessionId = C.AUDIO_SESSION_ID_UNSET
    }

    companion object {
        const val MAX_BOOST_PERCENT = 100
        const val MB_PER_PERCENT = 15
        val PRESETS: List<Int> = listOf(0, 25, 50, 75, 100)

        fun percentToMillibels(percent: Int): Int =
            percent.coerceIn(0, MAX_BOOST_PERCENT) * MB_PER_PERCENT
    }
}
