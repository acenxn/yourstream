package dev.yourstream.playback.media3

import androidx.media3.common.C
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class AudioBoosterTest {
    @Test
    fun percentToMillibelsClampsAndMapsPresets() {
        assertEquals(0, AudioBooster.percentToMillibels(-10))
        assertEquals(0, AudioBooster.percentToMillibels(0))
        assertEquals(375, AudioBooster.percentToMillibels(25))
        assertEquals(750, AudioBooster.percentToMillibels(50))
        assertEquals(1125, AudioBooster.percentToMillibels(75))
        assertEquals(1500, AudioBooster.percentToMillibels(100))
        assertEquals(1500, AudioBooster.percentToMillibels(250))
        assertEquals(listOf(0, 25, 50, 75, 100), AudioBooster.PRESETS)
    }

    @Test
    fun attachSetBoostAndReleaseAreSafeOnRobolectric() {
        val booster = AudioBooster()
        booster.attach(C.AUDIO_SESSION_ID_UNSET)
        booster.attach(42)
        booster.setBoost(50)
        assertEquals(50, booster.boostPercent)
        booster.setBoost(200)
        assertEquals(100, booster.boostPercent)
        booster.setBoost(-5)
        assertEquals(0, booster.boostPercent)
        booster.release()
    }
}
