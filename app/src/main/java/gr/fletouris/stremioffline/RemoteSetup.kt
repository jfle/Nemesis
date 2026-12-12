package gr.fletouris.stremioffline

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Lets a phone or computer browser on the home network open this device's screens (mainly Settings), so setup does
 * not have to be typed with a remote's D-pad.
 *
 * Nothing is reachable until a browser pairs: either by scanning the QR code shown on the TV (it carries a one-time
 * token) or by opening the plain URL and typing the 6-digit code shown next to it. A paired browser gets a cookie
 * whose SHA-256 is stored here; "Sign out all browsers" on the TV forgets every one of them. API keys are never sent
 * to any screen, so a paired browser cannot read them either (only their last four characters, as on the TV).
 */
object RemoteSetup {
    const val PORT = 7710
    private const val COOKIE = "nemesis_remote"
    private const val CODE_TTL_MS = 10 * 60_000L
    private const val MAX_SESSIONS = 20
    private const val MAX_FAILURES = 5
    private const val LOCK_MS = 60_000L

    private val rnd = SecureRandom()
    private val b64 = Base64.getUrlEncoder().withoutPadding()
    private lateinit var file: File
    private var server: NanoHTTPD? = null

    private class Sess(val id: String, val hash: String, val name: String, val created: Long, var lastSeen: Long)
    private val sessions = mutableListOf<Sess>()
    @Volatile var enabled = true; private set
    @Volatile private var code = ""
    @Volatile private var qrToken = ""
    @Volatile private var codeExpires = 0L
    private var failures = 0
    private var lockedUntil = 0L
    private var lastSave = 0L

    /** Set while ApiServer handles a request that came through this server, so it accepts the browser's origin. */
    val remoteRequest = ThreadLocal<Boolean>()
    private val currentSession = ThreadLocal<String>()

    fun init(dir: File) {
        file = File(dir, "remote-setup.json")
        load()
        if (enabled) start()
    }

    @Synchronized private fun load() {
        val j = U.readJson(file) ?: return
        enabled = j.optBoolean("enabled", true)
        val a = j.optJSONArray("sessions") ?: JSONArray()
        sessions.clear()
        for (i in 0 until a.length()) a.optJSONObject(i)?.let {
            sessions += Sess(it.optString("id"), it.optString("hash"), it.optString("name"), it.optLong("created"), it.optLong("lastSeen"))
        }
    }

    @Synchronized private fun save() {
        lastSave = System.currentTimeMillis()
        U.writeAtomic(file, JSONObject().put("enabled", enabled).put("sessions", JSONArray(sessions.map {
            JSONObject().put("id", it.id).put("hash", it.hash).put("name", it.name).put("created", it.created).put("lastSeen", it.lastSeen)
        })).toString(2))
    }

    @Synchronized private fun start() {
        if (server?.isAlive == true) return
        server = Server().also {
            runCatching { it.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true) }
                .onFailure { e -> Core.diagnostics.error("Phone & computer setup server", e) }
        }
    }

    @Synchronized private fun stop() { runCatching { server?.stop() }; server = null }

    @Synchronized fun setEnabled(on: Boolean) {
        enabled = on
        if (on) start() else { stop(); sessions.clear() }
        save()
    }

    @Synchronized fun newCode() {
        code = "%06d".format(rnd.nextInt(1_000_000))
        qrToken = token(18)
        codeExpires = System.currentTimeMillis() + CODE_TTL_MS
    }

    @Synchronized private fun ensureCode() { if (System.currentTimeMillis() >= codeExpires || code.isEmpty()) newCode() }

    @Synchronized fun revoke(id: String?) {
        if (id == null || id == "all") sessions.clear() else sessions.removeAll { it.id == id }
        save()
    }

    /** What the Settings screen shows: QR, URL, code, and the browsers that are signed in. */
    @Synchronized fun status(): JSONObject {
        ensureCode()
        val remote = remoteRequest.get() == true
        val url = lanAddress()?.let { "http://$it:$PORT" }
        val o = JSONObject().put("enabled", enabled).put("remote", remote)
            .put("deviceName", Core.cfg.homeAssistantDevice.ifBlank { android.os.Build.MODEL })
            .put("url", url ?: JSONObject.NULL)
            .put("sessions", JSONArray(sessions.sortedByDescending { it.lastSeen }.map {
                JSONObject().put("id", it.id).put("name", it.name).put("lastSeen", it.lastSeen).put("created", it.created)
                    .put("current", it.id == currentSession.get())
            }))
        // The pairing secrets are only shown on the device itself; a paired browser does not need them.
        if (!remote && enabled && url != null) {
            val pairUrl = "$url/remote/pair?t=$qrToken"
            o.put("code", code).put("expiresIn", ((codeExpires - System.currentTimeMillis()) / 1000).coerceAtLeast(0))
                .put("qr", runCatching { qrSvg(pairUrl) }.getOrNull() ?: JSONObject.NULL)
        }
        return o
    }

    private fun token(bytes: Int) = ByteArray(bytes).also { rnd.nextBytes(it) }.let { b64.encodeToString(it) }
    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun same(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    /** The device's address on the home network (Wi-Fi or Ethernet). */
    fun lanAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .sortedBy { n -> listOf("wlan", "eth").indexOfFirst { n.name.startsWith(it) }.let { if (it < 0) 9 else it } }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    internal fun qrSvg(text: String): String {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0,
            mapOf(EncodeHintType.MARGIN to 2, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
        val path = StringBuilder()
        for (y in 0 until m.height) for (x in 0 until m.width) if (m[x, y]) path.append("M$x ${y}h1v1h-1z")
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${m.width} ${m.height}" shape-rendering="crispEdges">""" +
            """<rect width="100%" height="100%" fill="#fff"/><path d="$path" fill="#000"/></svg>"""
        return "data:image/svg+xml;base64," + Base64.getEncoder().encodeToString(svg.toByteArray())
    }

    private fun deviceLabel(ua: String?): String {
        val u = ua.orEmpty()
        val os = when {
            "iPhone" in u -> "iPhone"; "iPad" in u -> "iPad"; "Android" in u -> "Android phone"
            "Windows" in u -> "Windows PC"; "Macintosh" in u -> "Mac"; "Linux" in u -> "Linux PC"; else -> "Browser"
        }
        val browser = when {
            "Edg/" in u -> "Edge"; "Firefox" in u -> "Firefox"; "CriOS" in u || "Chrome" in u -> "Chrome"; "Safari" in u -> "Safari"; else -> null
        }
        return if (browser != null) "$os · $browser" else os
    }

    /** Creates a signed-in browser and returns the cookie value. A used pairing code is replaced at once. */
    @Synchronized private fun pairNew(ua: String?): String {
        val t = token(32)
        val now = System.currentTimeMillis()
        sessions += Sess(token(6), sha(t), deviceLabel(ua), now, now)
        while (sessions.size > MAX_SESSIONS) sessions.remove(sessions.minByOrNull { it.lastSeen })
        failures = 0
        newCode()
        save()
        return t
    }

    @Synchronized private fun sessionOf(cookie: String?): Sess? {
        if (cookie.isNullOrEmpty()) return null
        val h = sha(cookie)
        val s = sessions.firstOrNull { same(it.hash, h) } ?: return null
        val now = System.currentTimeMillis()
        s.lastSeen = now
        if (now - lastSave > 3_600_000L) save()
        return s
    }

    @Synchronized private fun checkCode(entered: String): Boolean {
        val now = System.currentTimeMillis()
        if (now < lockedUntil) throw ApiError(429, "Too many wrong codes. Wait a minute and try again.")
        ensureCode()
        if (entered.length == 6 && same(entered, code)) return true
        if (++failures >= MAX_FAILURES) { failures = 0; lockedUntil = now + LOCK_MS; newCode() }
        return false
    }

    @Synchronized private fun qrValid(t: String?) = !t.isNullOrEmpty() && System.currentTimeMillis() < codeExpires && same(t, qrToken)

    private class Server : NanoHTTPD("0.0.0.0", PORT) {
        override fun serve(s: IHTTPSession): Response = try { handle(s) } catch (e: ApiError) {
            json(JSONObject().put("error", e.message ?: "error"), Response.Status.lookup(e.status) ?: Response.Status.BAD_REQUEST)
        } catch (e: Exception) {
            json(JSONObject().put("error", e.message ?: "error"), Response.Status.INTERNAL_ERROR)
        }

        private fun handle(s: IHTTPSession): Response {
            if (!enabled) return text(Response.Status.SERVICE_UNAVAILABLE, "Phone & computer setup is turned off on this device.")
            // Only plain addresses: a web page on another site cannot reach this server through its own host name.
            val host = s.headers["host"].orEmpty().substringBeforeLast(':').lowercase()
            if (!(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(host) || host.endsWith(".local") || host == "localhost"))
                return text(Response.Status.FORBIDDEN, "Open this page using the device's address, for example http://192.168.1.20:$PORT")
            val cookie = s.cookies.read(COOKIE)
            when (s.uri) {
                "/remote/pair" -> return if (s.method == Method.POST) pairPost(s) else pairGet(s)
                "/remote/logout" -> {
                    if (s.method != Method.POST || s.headers["x-stremioffline"] != "1") return text(Response.Status.METHOD_NOT_ALLOWED, "Use the Sign out button.")
                    sessionOf(cookie)?.let { revoke(it.id) }
                    return json(JSONObject().put("ok", true)).apply { addHeader("Set-Cookie", "$COOKIE=; Path=/; Max-Age=0; HttpOnly; SameSite=Lax") }
                }
            }
            val sess = sessionOf(cookie)
                ?: return if (s.uri.startsWith("/api/") || s.method != Method.GET) json(JSONObject().put("error", "Pair this browser first"), Response.Status.UNAUTHORIZED)
                else redirect("/remote/pair")
            val api = Core.api() ?: return text(Response.Status.SERVICE_UNAVAILABLE, "Nemesis Player is starting. Try again in a moment.")
            remoteRequest.set(true); currentSession.set(sess.id)
            return try { api.serve(s) } finally { remoteRequest.remove(); currentSession.remove() }
        }

        private fun pairGet(s: IHTTPSession): Response {
            val t = s.parameters["t"]?.firstOrNull()
            if (qrValid(t)) return redirect("/#/settings").apply { addHeader("Set-Cookie", cookieFor(pairNew(s.headers["user-agent"]))) }
            if (sessionOf(s.cookies.read(COOKIE)) != null) return redirect("/#/settings")
            return html(pairPage(if (t != null) "This QR code was already used or has expired. Scan the new one on the TV, or type the code shown next to it." else null))
        }

        private fun pairPost(s: IHTTPSession): Response {
            if (s.headers["x-stremioffline"] != "1") return text(Response.Status.FORBIDDEN, "Forbidden")
            val len = s.headers["content-length"]?.toIntOrNull()?.coerceIn(0, 4096) ?: 0
            val buf = ByteArray(len); var read = 0
            while (read < len) { val n = s.inputStream.read(buf, read, len - read); if (n < 0) break; read += n }
            val entered = runCatching { JSONObject(String(buf, 0, read)).optString("code") }.getOrDefault("").filter { it.isDigit() }
            if (!checkCode(entered)) throw ApiError(403, "That code is not right. Check the code on the TV (Settings › General).")
            return json(JSONObject().put("ok", true)).apply { addHeader("Set-Cookie", cookieFor(pairNew(s.headers["user-agent"]))) }
        }

        private fun cookieFor(t: String) = "$COOKIE=$t; Path=/; Max-Age=31536000; HttpOnly; SameSite=Lax"
        private fun json(o: JSONObject, st: Response.Status = Response.Status.OK) =
            newFixedLengthResponse(st, "application/json; charset=utf-8", o.toString()).apply { addHeader("Cache-Control", "no-store") }
        private fun text(st: Response.Status, msg: String) = newFixedLengthResponse(st, "text/plain; charset=utf-8", msg)
        private fun html(body: String) = newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", body).apply { addHeader("Cache-Control", "no-store") }
        private fun redirect(to: String) = newFixedLengthResponse(Response.Status.REDIRECT_SEE_OTHER, "text/plain", "").apply {
            addHeader("Location", to); addHeader("Cache-Control", "no-store")
        }
    }

    private fun pairPage(notice: String?): String = """<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Nemesis Player · Connect</title>
<link rel="icon" href="/icon-192.png"><style>
body{margin:0;min-height:100vh;display:grid;place-items:center;background:#0f0f14;color:#eee;font:16px system-ui,-apple-system,Segoe UI,Roboto,sans-serif}
main{width:min(92vw,380px);text-align:center}h1{font-size:1.4rem;margin:.6em 0 .2em}
p{color:#aaa;line-height:1.45}input{width:100%;box-sizing:border-box;font-size:2rem;letter-spacing:.4em;text-align:center;padding:.4em;border-radius:12px;border:1px solid #444;background:#1b1b24;color:#fff}
button{margin-top:14px;width:100%;padding:.8em;font-size:1.05rem;border:0;border-radius:12px;background:#7b5cff;color:#fff;font-weight:600}
.err{color:#ff8a80;min-height:1.4em}.note{background:#2a2333;border-radius:10px;padding:.7em;color:#e7d9ff}</style></head><body><main>
<h1>Connect to Nemesis Player</h1>
${if (notice != null) "<p class=\"note\">$notice</p>" else ""}
<p>On the TV, open <b>Settings › General</b>. Type the 6-digit code shown under the QR code.</p>
<form id="f"><input id="c" inputmode="numeric" autocomplete="one-time-code" maxlength="7" placeholder="000000" aria-label="6-digit code" autofocus>
<button type="submit">Connect</button><p class="err" id="e" role="alert"></p></form>
<script>
document.getElementById('f').onsubmit=async(ev)=>{ev.preventDefault();const e=document.getElementById('e');e.textContent='';
try{const r=await fetch('/remote/pair',{method:'POST',headers:{'Content-Type':'application/json','X-StremiOffline':'1'},body:JSON.stringify({code:document.getElementById('c').value})});
const j=await r.json().catch(()=>({}));if(!r.ok)throw new Error(j.error||('HTTP '+r.status));location.replace('/#/settings');}catch(x){e.textContent=x.message;}};
</script></main></body></html>"""
}
