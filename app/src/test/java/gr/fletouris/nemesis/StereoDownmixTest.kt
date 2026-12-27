package gr.fletouris.nemesis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StereoDownmixTest {
    @Test fun fullScaleEffectsAreLimitedNotClipped() {
        val out = FloatArray(2)
        StereoDownmix.mix(FloatArray(6) { 1f }, out)
        assertTrue(out[0] > 1f) // a plain fold would cut this off
        val limiter = StereoDownmix.Limiter(48000)
        assertTrue(out[0] * limiter.gainFor(out[0]) <= StereoDownmix.CEILING + 1e-4f)
    }

    @Test fun quietDialogueKeepsItsLevelAndGainRecovers() {
        val limiter = StereoDownmix.Limiter(48000)
        assertEquals(1f, limiter.gainFor(0.3f), 0f)
        limiter.gainFor(2f)
        var g = 0f
        repeat(96000) { g = limiter.gainFor(0.1f) }
        assertEquals(1f, g, 0.01f)
    }

    @Test fun centreAndBassReachBothSides() {
        val out = FloatArray(2)
        StereoDownmix.mix(floatArrayOf(0f, 0f, 0.5f, 0.5f, 0f, 0f), out)
        assertTrue(out[0] > 0f)
        assertEquals(out[0], out[1], 0f)
    }
}
