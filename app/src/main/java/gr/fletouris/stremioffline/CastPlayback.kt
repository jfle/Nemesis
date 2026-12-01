package gr.fletouris.stremioffline

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.mediarouter.app.MediaRouteButton
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.CastButtonFactory
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManager
import com.google.android.gms.cast.framework.SessionManagerListener
import android.widget.Button
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import java.io.File
import java.net.Inet4Address
import java.util.Locale

internal class CastPlayback(
    private val activity: AppCompatActivity,
    onlineUrl: String?,
    private val video: File?,
    private val title: () -> String,
    private val position: () -> Long,
    private val subtitle: () -> Caption?,
    private val pause: () -> Unit
) {
    data class Caption(val file: File, val language: String, val offset: Long = 0)
    private val url = onlineUrl?.takeIf { it.startsWith("https://", ignoreCase = true) }
    private val mime = when (U.ext(video?.name ?: Uri.parse(url.orEmpty()).path.orEmpty()).lowercase(Locale.ROOT)) {
        "mp4", "m4v" -> "video/mp4"
        "m3u8" -> "application/x-mpegURL"
        "mpd" -> "application/dash+xml"
        "webm" -> "video/webm"
        else -> if (video == null && url != null && !Regex("""\.(mkv|avi)(?:[?#]|$)""", RegexOption.IGNORE_CASE).containsMatchIn(url)) "video/mp4" else null
    }
    private var relay: CastFileServer? = null
    private var currentURL: String? = null
    private var generation = 0
    private var manager: SessionManager? = null
    private var playOnTv: Button? = null
    private var waitingForReceiver = false
    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) = Unit
        override fun onSessionStarted(session: CastSession, id: String) {
            if (!waitingForReceiver) return
            waitingForReceiver = false
            session.remoteMediaClient?.let(::start)
        }
        override fun onSessionStartFailed(session: CastSession, error: Int) { waitingForReceiver = false }
        override fun onSessionEnding(session: CastSession) = Unit
        override fun onSessionEnded(session: CastSession, error: Int) { waitingForReceiver = false; reset(false) }
        override fun onSessionResuming(session: CastSession, id: String) = Unit
        override fun onSessionResumed(session: CastSession, suspended: Boolean) = Unit
        override fun onSessionResumeFailed(session: CastSession, error: Int) = Unit
        override fun onSessionSuspended(session: CastSession, reason: Int) = Unit
    }
    private var client: RemoteMediaClient? = null
    private val callback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() {
            val content = client?.mediaInfo?.contentId
            if (content != currentURL || client?.playerState == com.google.android.gms.cast.MediaStatus.PLAYER_STATE_IDLE) reset(false)
        }
    }

    fun attach(parent: LinearLayout, button: (String, () -> Unit) -> android.widget.Button) {
        if (mime == null || (video == null && url == null)) return
        runCatching {
            val cast = CastContext.getSharedInstance(activity)
            manager = cast.sessionManager
            manager?.addSessionManagerListener(sessionListener, CastSession::class.java)
            val chooser = MediaRouteButton(activity).apply { contentDescription = "Choose Cast device" }
            CastButtonFactory.setUpMediaRouteButton(activity, chooser)
            val size = (44 * activity.resources.displayMetrics.density).toInt()
            parent.addView(chooser, LinearLayout.LayoutParams(size, size))
            playOnTv = button(el("Play on TV")) {
                val remote = manager?.currentCastSession?.remoteMediaClient
                when {
                    currentURL != null -> reset(true)
                    remote != null -> start(remote)
                    else -> {
                        waitingForReceiver = true
                        chooser.performClick()
                    }
                }
            }
            parent.addView(playOnTv)
        }
    }

    private fun start(remote: RemoteMediaClient) {
        reset(false)
        val attempt = generation
        try {
            val caption = subtitle()
            val vtt = caption?.let { webVtt(it) }
            if (video != null || vtt != null) {
                val ip = lanAddress() ?: run { notice("Connect the tablet and TV to the same local network."); return }
                relay = CastFileServer(ip, video, requireNotNull(mime), vtt).also { it.start(15_000, true) }
            }
            val videoURL = if (video != null) requireNotNull(relay).videoUrl else requireNotNull(url)
            currentURL = videoURL
            client = remote
            val metadata = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply { putString(MediaMetadata.KEY_TITLE, title()) }
            val media = MediaInfo.Builder(videoURL).setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
                .setContentType(mime).setMetadata(metadata)
            val hasCaption = vtt != null && caption != null
            if (hasCaption) {
                val track = MediaTrack.Builder(1L, MediaTrack.TYPE_TEXT).setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                    .setContentId(requireNotNull(relay).subtitleUrl).setContentType("text/vtt")
                    .setLanguage(U.lang2(caption.language)).setName(AudioLanguages.display(caption.language)).build()
                media.setMediaTracks(listOf(track))
            }
            val request = MediaLoadRequestData.Builder().setMediaInfo(media.build())
                .setCurrentTime(position().coerceAtLeast(0)).setAutoplay(true).build()
            remote.load(request).setResultCallback { result ->
                if (generation != attempt) return@setResultCallback
                if (result.status.isSuccess) {
                    playOnTv?.text = "Stop casting"
                    remote.registerCallback(callback)
                    if (hasCaption) remote.setActiveMediaTracks(longArrayOf(1L))
                    pause()
                } else {
                    reset(false)
                    notice("The TV couldn’t play this video or subtitle format.")
                }
            }
        } catch (_: Exception) {
            reset(false)
            notice("Couldn’t start casting.")
        }
    }

    fun close() {
        waitingForReceiver = false
        manager?.removeSessionManagerListener(sessionListener, CastSession::class.java)
        manager = null
        reset(true)
    }

    private fun reset(stop: Boolean) {
        generation++
        playOnTv?.text = "Play on TV"
        val remote = client
        remote?.unregisterCallback(callback)
        if (stop && currentURL != null && remote?.mediaInfo?.contentId == currentURL) remote?.stop()
        currentURL = null
        client = null
        relay?.stop()
        relay = null
    }

    private fun lanAddress(): String? {
        val manager = activity.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val networks = listOfNotNull(manager.activeNetwork) + manager.allNetworks.toList()
        return networks.distinct().firstNotNullOfOrNull { network ->
            val caps = manager.getNetworkCapabilities(network) ?: return@firstNotNullOfOrNull null
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return@firstNotNullOfOrNull null
            manager.getLinkProperties(network)?.linkAddresses?.map { it.address }
                ?.filterIsInstance<Inet4Address>()?.firstOrNull { it.isSiteLocalAddress && !it.isLoopbackAddress }?.hostAddress
        }
    }

    private fun webVtt(caption: Caption): ByteArray? {
        val cues = runCatching { SubText.parse(caption.file.readText()) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        fun time(ms: Long): String {
            val seconds = ms / 1000
            return "%02d:%02d:%02d.%03d".format(Locale.ROOT, seconds / 3600, seconds / 60 % 60, seconds % 60, ms % 1000)
        }
        return buildString {
            append("WEBVTT\n\n")
            for (cue in cues) {
                val end = cue.end + caption.offset
                if (end <= 0) continue
                val start = (cue.start + caption.offset).coerceAtLeast(0)
                append(time(start)).append(" --> ").append(time(end)).append('\n')
                append(cue.text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")).append("\n\n")
            }
        }.toByteArray(Charsets.UTF_8)
    }

    private fun notice(text: String) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
}
