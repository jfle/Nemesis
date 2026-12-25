package gr.fletouris.nemesis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 6.20 liquid glass material contract, mirrored from tools/ui-mock/glass.test.js. */
class GlassMaterialTest {
    private fun alpha(color: Int) = (color ushr 24) and 0xFF
    private fun rgb(color: Int) = color and 0xFFFFFF
    private fun assertAlpha(expected: Double, color: Int, tolerance: Int = 1) {
        val bytes = expected * 255.0
        assertTrue("alpha $expected -> expected ~$bytes, got ${alpha(color)}", kotlin.math.abs(alpha(color) - bytes) <= tolerance)
    }
    private fun assertClose(expected: Double, actual: Float, eps: Double = 1e-5) {
        assertTrue("expected $expected, got $actual", kotlin.math.abs(actual - expected) <= eps)
    }

    @Test fun normalizesInputs() {
        assertEquals("#232646", GlassMaterial.normalizeHex("bad"))
        assertEquals("#0C2D3E", GlassMaterial.normalizeHex(" #0c2d3e "))
        assertEquals(0x232646, GlassMaterial.parseRgb("#232646"))
        assertEquals(0x232646, GlassMaterial.parseRgb(null))
        assertEquals(0, GlassMaterial.clampTransparency(-4))
        assertEquals(100, GlassMaterial.clampTransparency(120))
        assertEquals(38, GlassMaterial.clampTransparency(38))
    }

    @Test fun mixesAndPacksColoursLikeTheWebModule() {
        assertEquals(0x808080, GlassMaterial.mixRgb(0x000000, 0xFFFFFF, 0.5f))
        assertEquals(0x32190A, GlassMaterial.darken(0x643214, 0.5f))
        assertEquals(0xFF232646.toInt(), GlassMaterial.argb(0x232646, 1f))
        assertEquals(0x00232646, GlassMaterial.argb(0x232646, 0f))
    }

    @Test fun zeroTransparencyIsSolidForNativePanels() {
        val overlay = GlassMaterial.overlayColors(null, 0)
        assertEquals(255, alpha(overlay[0])); assertEquals(255, alpha(overlay[1])); assertEquals(255, alpha(overlay[2]))
        val chrome = GlassMaterial.chromeColors(null, 0)
        assertEquals(255, alpha(chrome[0])); assertEquals(255, alpha(chrome[1]))
        assertClose(0.845, GlassMaterial.layers(0).card, 1e-4)
    }

    @Test fun defaultTransparencyMatchesWebTokens() {
        val layers = GlassMaterial.layers(38)
        assertClose(0.62, layers.base, 1e-4)
        assertClose(0.5972, layers.overlayTop, 1e-4)
        assertClose(0.62, layers.overlayMid, 1e-4)
        assertClose(0.6504, layers.overlayBottom, 1e-4)
        assertClose(0.6048, layers.chromeTop, 1e-4)
        assertClose(0.6238, layers.chromeBottom, 1e-4)
        assertClose(0.045 + 0.80 * Math.pow(0.62, 2.2), layers.card, 1e-4)

        val overlay = GlassMaterial.overlayColors("#232646", 38)
        assertEquals(0x232646, rgb(overlay[0]))
        assertEquals(0x232646, rgb(overlay[1]))
        assertEquals(0x131527, rgb(overlay[2]))
        assertAlpha(0.5972, overlay[0]); assertAlpha(0.62, overlay[1]); assertAlpha(0.6504, overlay[2])

        val chrome = GlassMaterial.chromeColors("#232646", 38)
        assertEquals(0x232646, rgb(chrome[0]))
        assertEquals(0x141629, rgb(chrome[1]))
        assertAlpha(0.6048, chrome[0]); assertAlpha(0.6238, chrome[1])
    }

    @Test fun fullTransparencyLeavesNoPanelBehind() {
        for (hex in listOf("#232646", "#AD99A8")) {
            assertTrue(GlassMaterial.overlayColors(hex, 100).all { alpha(it) == 0 })
            assertTrue(GlassMaterial.chromeColors(hex, 100).all { alpha(it) == 0 })
        }
        assertClose(0.0, GlassMaterial.layers(100, light = true).overlayMid)
        assertClose(0.15, GlassMaterial.layers(85).overlayMid, 1e-4)
        // Cards and buttons stay findable.
        assertClose(0.045, GlassMaterial.layers(100).card, 1e-4)
        assertTrue(GlassMaterial.layers(100).control > 0.1f)
        assertEquals(0xAD99A8, rgb(GlassMaterial.overlayColors("#AD99A8", 100)[1]))
    }

    @Test fun highTransparencyMatchesWebTokens() {
        val layers = GlassMaterial.layers(70)
        assertClose(0.30, layers.base, 1e-4)
        assertClose(0.258, layers.overlayTop, 1e-4)
        assertClose(0.30, layers.overlayMid, 1e-4)
        assertClose(0.356, layers.overlayBottom, 1e-4)
        assertClose(0.272, layers.chromeTop, 1e-4)
        assertClose(0.307, layers.chromeBottom, 1e-4)
        assertClose(0.045 + 0.80 * Math.pow(0.30, 2.2), layers.card, 1e-4)
        val overlay = GlassMaterial.overlayColors("#232646", 70)
        assertAlpha(0.258, overlay[0]); assertAlpha(0.30, overlay[1]); assertAlpha(0.356, overlay[2])
        val chrome = GlassMaterial.chromeColors("#232646", 70)
        assertAlpha(0.272, chrome[0]); assertAlpha(0.307, chrome[1])
    }

    @Test fun nativePanelsBecomeMoreTransparentMonotonically() {
        val keys = listOf<(GlassMaterial.Layers) -> Float>(
            { it.overlayTop }, { it.overlayMid }, { it.overlayBottom }, { it.chromeTop }, { it.chromeBottom },
            { it.card }, { it.cardLow }, { it.field }, { it.control }, { it.controlHover }, { it.strong },
        )
        val steps = (0..100 step 5).map { GlassMaterial.layers(it) }
        for (key in keys) for (i in 1 until steps.size) assertTrue(key(steps[i]) <= key(steps[i - 1]))
        val a0 = GlassMaterial.layers(0); val a38 = GlassMaterial.layers(38); val a70 = GlassMaterial.layers(70)
        for (key in keys) assertTrue(key(a0) > key(a38) && key(a38) > key(a70))
    }

    @Test fun lightLayersRespondToTransparency() {
        val a0 = GlassMaterial.layers(0, light = true)
        val a38 = GlassMaterial.layers(38, light = true)
        val a70 = GlassMaterial.layers(70, light = true)
        assertClose(0.90, a0.card, 1e-4)
        assertClose(0.74, a38.base, 1e-4)
        assertClose(0.20 + 0.70 * Math.pow(0.74, 2.2), a38.card, 1e-4)
        assertClose(0.20 + 0.70 * Math.pow(0.42, 2.2), a70.card, 1e-4)
        assertTrue(a0.card - a38.card > 0.25)
        assertTrue(a38.card - a70.card > 0.2)
    }

    @Test fun tintChangesPanelColourButNotOpacity() {
        val violet = GlassMaterial.overlayColors("#232646", 38)
        val ocean = GlassMaterial.overlayColors("#0c2d3e", 38)
        assertNotEquals(rgb(violet[1]), rgb(ocean[1]))
        assertEquals(0x0C2D3E, rgb(ocean[1]))
        assertEquals(alpha(violet[1]), alpha(ocean[1]))
        assertEquals(alpha(violet[2]), alpha(ocean[2]))
    }

    @Test fun darkPanelsNormaliseALightCustomTintWhenGlassIsSolid() {
        val raw = 0xAD99A8
        assertTrue(GlassMaterial.relativeLuminance(raw) > 0.3f)
        // At 70 % the chosen light tint is kept as-is.
        assertEquals(raw, rgb(GlassMaterial.overlayColors("#AD99A8", 70)[1]))
        // At 0 % the same tint is darkened (hue preserved) so white/muted text stays readable on a solid panel.
        val solid = GlassMaterial.overlayColors("#AD99A8", 0)[1]
        val solidRgb = rgb(solid)
        assertNotEquals(raw, solidRgb)
        assertTrue(GlassMaterial.relativeLuminance(solidRgb) <= 0.065f)
        assertTrue(GlassMaterial.red(solidRgb) >= GlassMaterial.green(solidRgb) && GlassMaterial.blue(solidRgb) >= GlassMaterial.green(solidRgb))
        assertTrue(GlassMaterial.red(solidRgb) < GlassMaterial.red(raw) && GlassMaterial.blue(solidRgb) < GlassMaterial.blue(raw))
        // Default dark colours are already dark and never change.
        assertEquals(0x232646, GlassMaterial.darkGlassTint(0x232646, 0))
        assertEquals(0x0C2D3E, GlassMaterial.darkGlassTint(0x0C2D3E, 0))
    }
}
