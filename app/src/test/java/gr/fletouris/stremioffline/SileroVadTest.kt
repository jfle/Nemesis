package gr.fletouris.stremioffline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class SileroVadTest {
    private val model = File("src/main/assets/silero_vad.bin").takeIf { it.isFile } ?: File("app/src/main/assets/silero_vad.bin")

    private fun signal(): FloatArray = FloatArray(16000 * 6) { i ->
        (0.3 * sin(2 * PI * 220 * i / 16000) * (0.5 + 0.5 * sin(2 * PI * 3 * i / 16000)) + 0.05 * sin(i * 0.37) +
            0.1 * sin(2 * PI * 1200 * i / 16000) * ((i / 4000) % 2)).toFloat()
    }

    /** Same numbers as onnxruntime gives for the original Silero model (silero_vad_16k_sequence.onnx, v6.3). */
    @Test fun inferenceMatchesReference() {
        val expected = floatArrayOf(0.827813f, 0.551520f, 0.618829f, 0.291328f, 0.178808f, 0.385047f, 0.267681f, 0.318162f, 0.158523f, 0.068851f,
            0.048746f, 0.023361f, 0.026691f, 0.037409f, 0.019038f, 0.014440f, 0.013985f, 0.013981f, 0.021449f)
        SileroVad(model.readBytes()).let { vad ->
            val p = vad.probabilities(signal())
            assertEquals(187, p.size)
            for (k in expected.indices) assertEquals("chunk ${k * 10}", expected[k], p[k * 10], 1e-4f)
        }
    }

    @Test fun silenceHasNoSpeech() {
        SileroVad(model.readBytes()).let { vad ->
            val p = vad.probabilities(FloatArray(16000 * 10))
            assertTrue(SileroVad.spans(p).isEmpty())
        }
    }

    @Test fun spansFollowSileroRules() {
        // 32 ms chunks: 10 speech, 2 dips between thresholds (kept), 10 speech, 5 silent (> 100 ms), 3 speech (< 250 ms: dropped)
        val p = FloatArray(10) { 0.9f } + FloatArray(2) { 0.4f } + FloatArray(10) { 0.9f } + FloatArray(5) { 0.05f } + FloatArray(3) { 0.9f } + FloatArray(6) { 0.05f }
        val s = SileroVad.spans(p, originMs = 1000)
        assertEquals(1, s.size)
        assertEquals(1000L, s[0].start)                    // padded start clamps at the origin
        assertEquals(1000 + 22 * 32 + 30L, s[0].end)       // silence began after 22 chunks, plus 30 ms padding
    }

    @Test fun resamplerKeepsTimeAndPitch() {
        val r = SileroVad.Resampler(48000, 16000)
        val out = ArrayList<Float>(); val buf = FloatArray(8)
        for (i in 0 until 48000) { val n = r.process(sin(2 * PI * 1000 * i / 48000).toFloat(), buf); for (k in 0 until n) out += buf[k] }
        assertTrue("one second in, ~16000 samples out: ${out.size}", abs(out.size - 16000) <= 2)
        // a 1 kHz tone crosses zero ~2000 times a second
        val crossings = (1 until out.size).count { out[it - 1] < 0 && out[it] >= 0 || out[it - 1] >= 0 && out[it] < 0 }
        assertTrue("zero crossings $crossings", crossings in 1980..2020)
        val r44 = SileroVad.Resampler(44100, 16000); var n44 = 0
        repeat(44100) { n44 += r44.process(0f, buf) }
        assertTrue(abs(n44 - 16000) <= 2)
    }
}
