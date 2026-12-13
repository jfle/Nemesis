package gr.fletouris.nemesis

import android.util.AtomicFile
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.TimeUnit

/** Bounded, device-local history. Callers supply fixed event names and diagnostic codes. */
internal class Diagnostics(dir: File) {
    val translations = Journal(File(dir, "translation-history.json"), 100)
    val errors = Journal(File(dir, "error-log.json"), 200)
    /** 5.3.2: every step of automatic subtitle timing (Settings > Subtitle sync log, /api/diagnostics/sync). */
    val syncs = Journal(File(dir, "subtitle-sync-log.json"), 400)

    /** Records one subtitle-timing step in the Subtitle sync log, and in logcat ("NemesisSync"). */
    fun sync(engine: String, step: String, details: Map<String, Any?> = emptyMap()) {
        val entry = JSONObject().put("date", System.currentTimeMillis()).put("version", BuildConfig.VERSION_NAME)
            .put("engine", engine).put("step", step)
        val text = StringBuilder()
        for ((k, v) in details) if (v != null) {
            entry.put(k, if (v is Double) Math.round(v * 100) / 100.0 else v)
            text.append(' ').append(k).append('=').append(if (v is Double) "%.2f".format(java.util.Locale.ROOT, v) else v.toString())
        }
        Log.i("NemesisSync", "$engine $step$text")
        syncs.add(entry)
    }

    fun error(event: String, cause: Throwable? = null, code: Int? = null) {
        NativeControl.lastError = event.take(80) + (code?.let { " ($it)" } ?: "")
        val entry = JSONObject().put("date", System.currentTimeMillis()).put("event", event)
            .put("version", BuildConfig.VERSION_NAME)
        if (code != null) entry.put("code", code)
        if (cause != null) {
            val root = generateSequence(cause) { it.cause }.take(8).last()
            entry.put("type", root.javaClass.simpleName)
            entry.put("frames", JSONArray(root.stackTrace.take(8).map { it.toString() }))
        }
        errors.add(entry)
    }

    fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, cause ->
            try { error("App crash", cause) }
            finally { previous?.uncaughtException(thread, cause) }
        }
    }

    class Journal(file: File, private val limit: Int) {
        private val storage = AtomicFile(file)

        private fun read(): JSONArray = try {
            JSONArray(storage.readFully().toString(Charsets.UTF_8))
        } catch (_: FileNotFoundException) {
            JSONArray()
        }

        @Synchronized fun snapshot(): JSONArray = read()

        @Synchronized fun add(entry: JSONObject) {
            try {
                val old = read()
                val next = JSONArray().put(entry)
                for (i in 0 until minOf(old.length(), limit - 1)) next.put(old.getJSONObject(i))
                val stream = storage.startWrite()
                try {
                    stream.write(next.toString().toByteArray(Charsets.UTF_8))
                    storage.finishWrite(stream)
                } catch (e: Exception) {
                    storage.failWrite(stream)
                    throw e
                }
            } catch (e: Exception) {
                Log.e("NemesisDiagnostics", "Could not write diagnostic history", e)
            }
        }
    }

    class TranslationRun(private val total: Int) {
        private val date = System.currentTimeMillis()
        private val start = System.nanoTime()
        private class Usage(var attempts: Int = 0, var cues: Int = 0, var ms: Long = 0)
        private val local = Usage()
        private val cloud = Usage()

        @Synchronized fun attempt(isLocal: Boolean, cues: Int, elapsedNanos: Long) {
            val usage = if (isLocal) local else cloud
            usage.attempts++
            usage.cues += cues
            usage.ms += TimeUnit.NANOSECONDS.toMillis(elapsedNanos)
        }

        @Synchronized fun entry(status: String): JSONObject {
            fun Usage.json() = JSONObject().put("attempts", attempts).put("cues", cues).put("ms", ms)
            return JSONObject().put("date", date).put("ms", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start))
                .put("status", status).put("cues", total).put("local", local.json()).put("cloud", cloud.json())
        }
    }
}
