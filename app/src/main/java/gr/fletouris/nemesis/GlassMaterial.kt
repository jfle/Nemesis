package gr.fletouris.nemesis

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 6.20 liquid glass material for native player chrome, menus and dialogs.
 *
 * Mirrors assets/web/glass.js (AtlasGlass) for the dark overlay used over video. Every value is derived from the
 * Settings transparency (0 solid .. 100 fully clear) and tint so native menus and the web interface stay in step.
 * Pure Kotlin (no android.* types) so the numeric contract is covered by GlassMaterialTest.
 */
internal object GlassMaterial {
    private val HEX = Regex("^#[0-9a-fA-F]{6}$")
    const val DEFAULT_RGB = 0x232646
    const val DEFAULT_HEX = "#232646"
    const val DEFAULT_TRANSPARENCY = 38
    const val MIN_TRANSPARENCY = 0
    const val MAX_TRANSPARENCY = 100
    /** Above this, overlays and chrome fade on to nothing; the tint stops changing. */
    private const val CLEAR_FROM = 70

    data class Layers(
        val base: Float,
        val overlayTop: Float, val overlayMid: Float, val overlayBottom: Float,
        val chromeTop: Float, val chromeBottom: Float,
        val card: Float, val cardLow: Float, val field: Float, val control: Float,
        val controlHover: Float, val strong: Float,
    )

    fun clampTransparency(value: Int): Int = value.coerceIn(MIN_TRANSPARENCY, MAX_TRANSPARENCY)

    fun parseRgb(hex: String?): Int {
        val value = hex?.trim().orEmpty()
        return if (HEX.matches(value)) value.substring(1).toInt(16) else DEFAULT_RGB
    }

    fun normalizeHex(hex: String?): String {
        val value = hex?.trim().orEmpty()
        return if (HEX.matches(value)) value.uppercase() else DEFAULT_HEX
    }

    fun red(rgb: Int): Int = (rgb shr 16) and 0xFF
    fun green(rgb: Int): Int = (rgb shr 8) and 0xFF
    fun blue(rgb: Int): Int = rgb and 0xFF
    fun pack(r: Int, g: Int, b: Int): Int = ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private fun mix(a: Int, b: Int, fraction: Float): Int = (a + (b - a) * fraction).roundToInt().coerceIn(0, 255)

    fun mixRgb(a: Int, b: Int, fraction: Float): Int =
        pack(mix(red(a), red(b), fraction), mix(green(a), green(b), fraction), mix(blue(a), blue(b), fraction))

    fun darken(rgb: Int, fraction: Float): Int = mixRgb(rgb, 0, fraction)

    private fun srgbToLinear(v: Int): Float {
        val s = v / 255f
        return if (s <= 0.04045f) s / 12.92f else ((s + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()
    }

    private fun linearToSrgb(v: Float): Int {
        val s = if (v <= 0.0031308f) 12.92f * v else 1.055f * v.toDouble().pow(1.0 / 2.4).toFloat() - 0.055f
        return (s * 255f).roundToInt().coerceIn(0, 255)
    }

    fun relativeLuminance(rgb: Int): Float =
        0.2126f * srgbToLinear(red(rgb)) + 0.7152f * srgbToLinear(green(rgb)) + 0.0722f * srgbToLinear(blue(rgb))

    private val CANVAS_LUMINANCE = relativeLuminance(0x060711)

    /**
     * Dark-theme readability guard shared with assets/web/glass.js: light tints are normalised according to how
     * solid the glass is, so a light custom colour stays a readable dark glass when transparency is near 0 %.
     */
    fun darkGlassTint(rgb: Int, transparency: Int): Int {
        val t = clampTransparency(transparency).coerceAtMost(CLEAR_FROM)
        val base = 1f - t / 100f
        val target = 0.06f + 0.075f * (t / 70f)
        val maxTintLum = maxOf(0.02f, (target - (1f - base) * CANVAS_LUMINANCE) / base)
        val rawLum = relativeLuminance(rgb)
        if (rawLum <= maxTintLum) return rgb
        val scale = maxTintLum / rawLum
        return pack(
            linearToSrgb(srgbToLinear(red(rgb)) * scale),
            linearToSrgb(srgbToLinear(green(rgb)) * scale),
            linearToSrgb(srgbToLinear(blue(rgb)) * scale),
        )
    }

    fun layers(transparency: Int, light: Boolean = false): Layers {
        val t = clampTransparency(transparency)
        val solid = 1f - t / 100f
        val base = if (light) minOf(1f, solid + 0.12f) else solid
        val card = (if (light) 0.20f else 0.045f) + (if (light) 0.70f else 0.80f) * base.toDouble().pow(2.2).toFloat()
        fun c01(value: Float) = value.coerceIn(0f, 1f)
        // Menus and bars reach 0 at 100 %; cards, fields and buttons below keep a faint body so they can be found.
        val panel = if (light) minOf(1f, 1f - minOf(t, CLEAR_FROM) / 100f + 0.12f) else 1f - minOf(t, CLEAR_FROM) / 100f
        val fade = if (t <= CLEAR_FROM) 1f else (MAX_TRANSPARENCY - t) / (MAX_TRANSPARENCY - CLEAR_FROM).toFloat()
        fun pane(offset: Float) = c01((panel + offset * (1f - panel)) * fade)
        fun lift(extra: Float) = card + extra * (1f - card)
        return Layers(
            base = base,
            overlayTop = pane(-0.06f),
            overlayMid = pane(0f),
            overlayBottom = pane(0.08f),
            chromeTop = pane(-0.04f),
            chromeBottom = pane(0.01f),
            card = c01(card),
            cardLow = c01(card * 0.55f),
            field = c01(lift(0.06f)),
            control = c01(lift(0.10f)),
            controlHover = c01(lift(0.20f)),
            strong = c01(lift(0.34f)),
        )
    }

    fun argb(rgb: Int, alpha: Float): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        return (a shl 24) or (rgb and 0xFFFFFF)
    }

    /** Overlay gradient stops [top, middle, bottom] for menus, sheets and dialogs. */
    fun overlayColors(colorHex: String?, transparency: Int): IntArray {
        val rgb = darkGlassTint(parseRgb(colorHex), transparency)
        val a = layers(transparency)
        return intArrayOf(
            argb(rgb, a.overlayTop),
            argb(rgb, a.overlayMid),
            argb(darken(rgb, 0.45f), a.overlayBottom),
        )
    }

    /** Chrome gradient stops [top, bottom] for player bars and floating pills. */
    fun chromeColors(colorHex: String?, transparency: Int): IntArray {
        val rgb = darkGlassTint(parseRgb(colorHex), transparency)
        val a = layers(transparency)
        return intArrayOf(
            argb(rgb, a.chromeTop),
            argb(darken(rgb, 0.42f), a.chromeBottom),
        )
    }
}
