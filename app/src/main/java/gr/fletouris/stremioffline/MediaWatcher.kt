package gr.fletouris.stremioffline

import android.content.ComponentName
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import org.json.JSONObject

/**
 * Watches the media sessions of every other app on the box (YouTube, Stremio, GreekTV, ...) and reports their
 * play / pause / stop and title to Home Assistant as "stremioffline_media" events. Nemesis Player's own playback keeps
 * using "stremioffline_playback". Needs notification-listener access (granted once with ADB or in Settings).
 */
class MediaWatcher : NotificationListenerService() {
    private companion object { val IGNORED = setOf("com.android.bluetooth", "com.android.systemui") }
    private var msm: MediaSessionManager? = null
    private val main = Handler(Looper.getMainLooper())
    private val tracked = HashMap<MediaSession.Token, Pair<MediaController, MediaController.Callback>>()
    private val last = HashMap<String, String>()
    /** Last non-empty title/artist per app: YouTube and others briefly publish empty metadata while loading. */
    private val lastTitle = HashMap<String, Pair<String, String>>()
    private val changed = MediaSessionManager.OnActiveSessionsChangedListener { track(it ?: emptyList()) }

    override fun onListenerConnected() {
        val m = getSystemService(MediaSessionManager::class.java) ?: return
        msm = m
        val cn = ComponentName(this, MediaWatcher::class.java)
        runCatching { m.addOnActiveSessionsChangedListener(changed, cn, main); track(m.getActiveSessions(cn)) }
            .onFailure { android.util.Log.w("MediaWatcher", "no session access: ${it.message}") }
    }

    override fun onListenerDisconnected() {
        runCatching { msm?.removeOnActiveSessionsChangedListener(changed) }
        tracked.values.forEach { (c, cb) -> runCatching { c.unregisterCallback(cb) } }
        tracked.clear()
    }

    private fun track(list: List<MediaController>) {
        val live = list.map { it.sessionToken }.toSet()
        tracked.keys.filter { it !in live }.forEach { t ->
            tracked.remove(t)?.let { (c, cb) -> runCatching { c.unregisterCallback(cb) }; report(c, PlaybackState.STATE_STOPPED) }
        }
        for (c in list) {
            if (c.packageName == packageName || c.packageName in IGNORED || c.sessionToken in tracked) continue
            val cb = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(s: PlaybackState?) = report(c, s?.state ?: PlaybackState.STATE_NONE)
                override fun onMetadataChanged(m: MediaMetadata?) = report(c, c.playbackState?.state ?: PlaybackState.STATE_NONE)
                override fun onSessionDestroyed() = report(c, PlaybackState.STATE_STOPPED)
            }
            c.registerCallback(cb, main)
            tracked[c.sessionToken] = c to cb
            report(c, c.playbackState?.state ?: PlaybackState.STATE_NONE)
        }
    }

    private fun report(c: MediaController, st: Int) {
        val state = when (st) {
            PlaybackState.STATE_PLAYING -> "playing"
            PlaybackState.STATE_PAUSED -> "paused"
            PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING -> "buffering"
            PlaybackState.STATE_STOPPED, PlaybackState.STATE_NONE, PlaybackState.STATE_ERROR -> "stopped"
            else -> return
        }
        val md = runCatching { c.metadata }.getOrNull()
        val rawTitle = md?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
            ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)?.takeIf { it.isNotBlank() }
        val rawArtist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
        if (rawTitle != null) lastTitle[c.packageName] = rawTitle to rawArtist
        val (title, artist) = when {
            rawTitle != null -> rawTitle to rawArtist
            state == "stopped" -> { lastTitle.remove(c.packageName); "" to "" }
            else -> lastTitle[c.packageName] ?: ("" to "")
        }
        val key = "$state|$title"
        if (last[c.packageName] == key) return
        last[c.packageName] = key
        val data = JSONObject().put("state", state).put("app", c.packageName).put("app_name", ActivityReporter.label(this, c.packageName))
            .put("title", title).put("artist", artist)
        val pos = c.playbackState?.position ?: -1L
        val dur = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: -1L
        if (pos >= 0) data.put("position", pos / 1000)
        if (dur > 0) data.put("duration", dur / 1000)
        HomeAssistant.media(data)
    }
}