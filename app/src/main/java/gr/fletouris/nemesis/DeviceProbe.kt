package gr.fletouris.nemesis

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.view.Display
import kotlin.math.max
import kotlin.math.min

/**
 * Reads what this device decodes in hardware and what its screen can show, once per app start.
 * On a Galaxy Tab S10 Lite: 2112×1320 LCD without HDR, hardware HEVC / H.264 / VP9, no AV1, Dolby AC-3/E-AC-3,
 * no DTS/TrueHD, no Dolby Vision → the best picture is 1080p SDR in HEVC or H.264.
 */
object DeviceProbe {
    @Volatile private var cached: DeviceCaps? = null
    @Volatile private var cachedLowMemory: Boolean? = null

    fun caps(ctx: Context): DeviceCaps = cached ?: runCatching { probe(ctx) }.getOrDefault(DeviceCaps.TABLET).also { cached = it }

    /**
     * 2 GB TV boxes such as the Xiaomi Mi Box S 2nd gen. The video decoder shares these 2 GB with the
     * system, so the players keep their buffers short and bounded there.
     */
    fun lowMemory(ctx: Context): Boolean = cachedLowMemory ?: run {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val info = android.app.ActivityManager.MemoryInfo().also(am::getMemoryInfo)
        (am.isLowRamDevice || info.totalMem < 3_000_000_000L).also { cachedLowMemory = it }
    }

    private fun hw(info: MediaCodecInfo): Boolean = if (Build.VERSION.SDK_INT >= 29) info.isHardwareAccelerated && !info.isSoftwareOnly else !info.name.startsWith("c2.android") && !info.name.startsWith("OMX.google")

    private fun probe(ctx: Context): DeviceCaps {
        val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }
        fun has(mime: String, hardware: Boolean) = decoders.any { d -> d.supportedTypes.any { it.equals(mime, true) } && (!hardware || hw(d)) }
        val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val display = dm.getDisplay(Display.DEFAULT_DISPLAY)
        val mode = display?.mode
        val w = mode?.physicalWidth ?: 1920; val h = mode?.physicalHeight ?: 1080
        // Many LCD tablets "support" HDR10/HLG by tone-mapping onto an SDR panel (the Tab S10 Lite reports 450 nits
        // peak). Only a bright panel shows HDR as intended, so count it as HDR from 600 nits up.
        @Suppress("DEPRECATION")
        val hdr = display?.hdrCapabilities
        val hdrTypes = hdr?.supportedHdrTypes ?: IntArray(0)
        val realHdr = hdrTypes.isNotEmpty() && (hdr?.desiredMaxLuminance ?: 0f) >= 600f
        return DeviceCaps(
            screenShort = min(w, h), screenLong = max(w, h),
            hevcHw = has(MediaFormat.MIMETYPE_VIDEO_HEVC, true),
            av1Hw = has(MediaFormat.MIMETYPE_VIDEO_AV1, true),
            vp9Hw = has(MediaFormat.MIMETYPE_VIDEO_VP9, true),
            dolbyVision = has(MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION, false),
            hdrDisplay = realHdr,
            dts = has("audio/vnd.dts", false) || has("audio/vnd.dts.hd", false),
            truehd = has("audio/true-hd", false),
            hdrFormats = buildSet {
                if (Display.HdrCapabilities.HDR_TYPE_HDR10 in hdrTypes) add("hdr10")
                if (Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS in hdrTypes) add("hdr10plus")
                if (Display.HdrCapabilities.HDR_TYPE_HLG in hdrTypes) add("hlg")
            },
        )
    }

    fun describe(c: DeviceCaps): String = buildList {
        add("${c.screenLong}×${c.screenShort} screen → ${c.bestRes}")
        add(if (c.hdrDisplay) "HDR screen" else "SDR screen")
        add(listOfNotNull("H.264", if (c.hevcHw) "HEVC" else null, if (c.vp9Hw) "VP9" else null, if (c.av1Hw) "AV1" else null).joinToString("/") + " in hardware")
        if (!c.av1Hw) add("no AV1")
        if (!c.dolbyVision) add("no Dolby Vision")
        if (!c.dts) add("no DTS")
    }.joinToString(" · ")
}
