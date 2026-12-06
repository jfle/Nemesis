package gr.fletouris.stremioffline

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

    fun error(event: String, cause: Throwable? = null, code: Int? = null) {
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
