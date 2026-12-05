package gr.fletouris.stremioffline

import android.app.UiModeManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.tv.TvContract
import android.net.Uri
import android.os.SystemClock
import java.util.concurrent.Executors

/**
 * "Nemesis Player" row on the Google TV home screen, like Stremio's: Continue watching, and choosing a card starts
 * playback straight away (movie where you left off, or the next episode of a series).
 */
object HomeChannel {
    private val exec = Executors.newSingleThreadExecutor()
    @Volatile private var lastRun = 0L

    fun refresh(ctx: Context, force: Boolean = false) {
        val app = ctx.applicationContext
        val tv = (app.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager).currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        if (!tv) return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastRun < 15_000) return
        lastRun = now
        exec.execute { runCatching { update(app) }.onFailure { android.util.Log.w("HomeChannel", "refresh failed", it) } }
    }

    private fun update(ctx: Context) {
        val prefs = ctx.getSharedPreferences("home_channel", Context.MODE_PRIVATE)
        val resolver = ctx.contentResolver
        val name = ctx.applicationInfo.loadLabel(ctx.packageManager).toString()
        var channel = prefs.getLong("channel", -1L)
        if (channel >= 0) {
            val uri = TvContract.buildChannelUri(channel)
            val columns = arrayOf(TvContract.Channels.COLUMN_DISPLAY_NAME)
            resolver.query(uri, columns, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) {
                    channel = -1L
                } else if (cursor.getString(0) != name) {
                    runCatching {
                        storeChannelLogo(ctx, channel)
                        val values = ContentValues().apply { put(TvContract.Channels.COLUMN_DISPLAY_NAME, name) }
                        resolver.update(uri, values, null, null)
                    }.onFailure { android.util.Log.w("HomeChannel", "channel branding update failed", it) }
                }
            }
        }
        if (channel < 0) {
            val values = ContentValues().apply {
                put(TvContract.Channels.COLUMN_TYPE, TvContract.Channels.TYPE_PREVIEW)
                put(TvContract.Channels.COLUMN_DISPLAY_NAME, name)
                put(TvContract.Channels.COLUMN_APP_LINK_INTENT_URI,
                    Intent(ctx, MainActivity::class.java).toUri(Intent.URI_INTENT_SCHEME))
            }
            val uri = resolver.insert(TvContract.Channels.CONTENT_URI, values) ?: return
            channel = ContentUris.parseId(uri)
            prefs.edit().putLong("channel", channel).putString("programs", "").apply()
            runCatching { storeChannelLogo(ctx, channel) }
            // An app's first channel is shown on the home screen without asking.
            runCatching { TvContract.requestChannelBrowsable(ctx, channel) }
        }
        val items = Core.browse.continueWatching()
        val old = prefs.getString("programs", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }
        old.forEach { runCatching { resolver.delete(TvContract.buildPreviewProgramUri(it), null, null) } }
        val ids = mutableListOf<Long>()
        for (i in 0 until minOf(items.length(), 12)) {
            val m = items.optJSONObject(i) ?: continue
            val type = m.optString("type")
            val target = if (type == "series") m.optString("next") else m.optString("id")
            if (target.isBlank() || !Regex("^tt\\d+(:\\d+:\\d+)?$").matches(target)) continue
            val values = ContentValues().apply {
                put(TvContract.PreviewPrograms.COLUMN_CHANNEL_ID, channel)
                put(TvContract.PreviewPrograms.COLUMN_TYPE, if (type == "series") TvContract.PreviewPrograms.TYPE_TV_EPISODE else TvContract.PreviewPrograms.TYPE_MOVIE)
                put(TvContract.PreviewPrograms.COLUMN_TITLE, m.optString("name"))
                val label = m.optString("label").replace("Next:", tr("Next:", "Επόμενο:")).replace("% watched", tr("% watched", "% προβλήθηκε"))
                put(TvContract.PreviewPrograms.COLUMN_SHORT_DESCRIPTION, listOf(label, m.optString("epTitle")).filter { it.isNotBlank() }.joinToString(" · "))
                m.optString("poster").takeIf { it.startsWith("http") }?.let { put(TvContract.PreviewPrograms.COLUMN_POSTER_ART_URI, it) }
                put(TvContract.PreviewPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, TvContract.PreviewPrograms.ASPECT_RATIO_2_3)
                put(TvContract.PreviewPrograms.COLUMN_INTENT_URI,
                    Intent(Intent.ACTION_VIEW, Uri.parse("stremioffline://play/$type/$target")).setPackage(ctx.packageName).toUri(Intent.URI_INTENT_SCHEME))
                put(TvContract.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID, target)
                put(TvContract.PreviewPrograms.COLUMN_WEIGHT, 1000 - i)
            }
            resolver.insert(TvContract.PreviewPrograms.CONTENT_URI, values)?.let { ids += ContentUris.parseId(it) }
        }
        prefs.edit().putString("programs", ids.joinToString(",")).apply()
        android.util.Log.i("HomeChannel", "row updated with ${ids.size} titles")
    }

    private fun storeChannelLogo(ctx: Context, channel: Long) {
        val icon = ctx.packageManager.getApplicationIcon(ctx.packageName)
        val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, 256, 256)
        icon.draw(Canvas(bitmap))
        ctx.contentResolver.openOutputStream(TvContract.buildChannelLogoUri(channel))?.use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
