package gr.fletouris.stremioffline

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import org.json.JSONObject

internal object PlaybackLauncher {
    private val players = linkedMapOf("media3" to "Media3 (ExoPlayer, Stremio's player)", "vlc" to "VLC", "mpv" to "mpv (as in Stremio)", "external" to "External player")

    private fun secondary(a: AppCompatActivity) = a is VlcPlayerActivity || a is MpvPlayerActivity

    fun preference(value: String) = if (value in players || value == "ask") value else "media3"

    fun headers(candidate: JSONObject?): Map<String, String> =
        candidate?.optJSONObject("headers")?.let { json -> json.keys().asSequence().associateWith { json.optString(it) } }.orEmpty()

    fun candidate(id: String, key: String?): JSONObject? = key?.let(Core.cands::get)?.takeIf {
        it.optString("stremioId") == id && it.optString("sourceManifest") in Core.cfg.streamProviders &&
            Uri.parse(it.optString("url")).scheme?.lowercase() in setOf("http", "https")
    }

    fun open(activity: AppCompatActivity, id: String, key: String? = null) {
        if (Core.cfg.player == "ask") choose(activity, id, key)
        else launch(activity, Core.cfg.player, id, key)
    }

    fun choose(activity: AppCompatActivity, id: String, key: String? = null, current: String? = null) {
        val modes = players.filterKeys { it != current }
        AlertDialog.Builder(activity).setTitle(el("Open with"))
            .setItems(elAll(modes.values.toTypedArray())) { _, which ->
                if (launch(activity, modes.keys.elementAt(which), id, key) && current != null) activity.finish()
            }.setNegativeButton(el("Cancel"), null).show()
    }

    fun replace(activity: AppCompatActivity, mode: String, id: String, key: String?, position: Long?, renewed: Boolean) {
        if (launch(activity, mode, id, key, position, renewed) && secondary(activity)) activity.finish()
    }

    // Same order as Stremio on Android TV: ExoPlayer first, VLC as the backup; mpv only as a last resort.
    private val fallbackOrder = listOf("media3", "vlc", "mpv")
    private val shortNames = mapOf("media3" to "Media3", "mpv" to "mpv", "vlc" to "VLC")

    /**
     * Reopens the same title at the same position in the next built-in player that hasn't been tried yet.
     * Returns false when every player has failed (the caller then shows its error) or fallback is off.
     */
    fun fallback(activity: AppCompatActivity, mode: String, id: String, key: String?, position: Long?): Boolean {
        if (!Core.cfg.playerFallback || activity.isFinishing || activity.isDestroyed) return false
        val tried = activity.intent.getStringExtra("tried").orEmpty().split(',').filter(String::isNotBlank).toSet() + mode
        val online = candidate(id, key)
        if (key != null && online == null) return false
        val vlcHeadersOk = headers(online).keys.all { it.lowercase() in setOf("user-agent", "referer") }
        val next = fallbackOrder.firstOrNull { it !in tried && (it != "vlc" || vlcHeadersOk) } ?: return false
        message(activity, "${shortNames[mode]} couldn't play this. Trying ${shortNames[next]}…")
        if (!launch(activity, next, id, key, position?.takeIf { it > 0 }, renewed = true, tried = tried)) return false
        activity.finish()
        return true
    }

    private fun launch(
        activity: AppCompatActivity, mode: String, id: String, key: String?,
        position: Long? = null, renewed: Boolean = false, tried: Set<String> = emptySet()
    ): Boolean {
        val online = candidate(id, key)
        if (key != null && online == null) {
            message(activity, "This stream expired. Choose it again from the title.")
            return false
        }
        val local = if (online == null) Core.library.find(id) else null
        if (online == null && local == null) {
            message(activity, "This file is not downloaded.")
            return false
        }
        if (mode == "external") {
            if (headers(online).isNotEmpty()) {
                AlertDialog.Builder(activity).setTitle(el("This stream needs the built-in player"))
                    .setMessage(el("The source requires request headers that external players may not support."))
                    .setPositiveButton(el("Use Media3")) { _, _ ->
                        if (launch(activity, "media3", id, key) && secondary(activity)) activity.finish()
                    }.setNegativeButton(el("Cancel"), null).show()
                return false
            }
            if (online != null) {
                val stream = Uri.parse(online.getString("url"))
                val picker = OnlineSubtitlePicker(activity, online)
                AlertDialog.Builder(activity).setTitle(el("External player"))
                    .setItems(elAll(arrayOf("Choose online subtitles", "Play without online subtitles"))) { _, choice ->
                        if (choice == 0) picker.show { file, _ ->
                            if (launchExternal(activity, stream, file, false)) {
                                picker.keepForExternalPlayback(file)
                                OnlinePlayback.remember(online)
                            }
                            picker.close()
                        } else {
                            picker.close()
                            if (launchExternal(activity, stream, null, false)) OnlinePlayback.remember(online)
                        }
                    }.setNegativeButton(el("Cancel")) { _, _ -> picker.close() }
                    .setOnCancelListener { picker.close() }.show()
                return false
            }
            return try {
                val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.playback", local!!.video)
                launchExternal(activity, uri, local.subs.firstOrNull()?.file, true)
            } catch (_: RuntimeException) {
                message(activity, "Couldn't share this file with an external player.")
                false
            }
        }

        // LibVLC exposes options for User-Agent and Referer, but not arbitrary request headers.
        val requiresMedia3 = mode == "vlc" && headers(online).keys.any { it.lowercase() !in setOf("user-agent", "referer") }
        if (requiresMedia3) {
            if (activity is PlayerActivity) {
                message(activity, "VLC cannot send this stream's required request headers.")
                return false
            }
            message(activity, "Using Media3 for this stream's required request headers.")
        }
        val target = if (mode == "mpv") MpvPlayerActivity::class.java else if (mode == "vlc" && !requiresMedia3) VlcPlayerActivity::class.java else PlayerActivity::class.java
        val intent = Intent(activity, target).putExtra("id", id).putExtra("candidate", key).putExtra("renewed", renewed)
        if (position != null) intent.putExtra("resumeAt", position)
        if (tried.isNotEmpty()) intent.putExtra("tried", tried.joinToString(","))
        activity.startActivity(intent)
        return true
    }

    private fun launchExternal(activity: AppCompatActivity, uri: Uri, subtitle: java.io.File?, local: Boolean): Boolean {
        return try {
            val request = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/*")
            if (local) request.clipData = ClipData.newUri(activity.contentResolver, "Video", uri)
            if (subtitle != null) {
                val subUri = FileProvider.getUriForFile(activity, "${activity.packageName}.playback", subtitle)
                val clip = request.clipData
                if (clip == null) request.clipData = ClipData.newUri(activity.contentResolver, "Subtitle", subUri)
                else clip.addItem(ClipData.Item(subUri))
                request.putExtra("subtitles_location", subUri.toString())
                request.putExtra("subs", arrayOf(subUri))
                request.putExtra("subs.enable", arrayOf(subUri))
            }
            if (request.clipData != null) request.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            activity.startActivity(Intent.createChooser(request, "Choose video player"))
            true
        } catch (_: RuntimeException) {
            message(activity, "Couldn't open an external video player. Try Media3 or VLC.")
            false
        }
    }

    private fun message(activity: AppCompatActivity, text: String) {
        Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
    }
}
