package gr.fletouris.stremioffline

import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.util.Locale

internal object AudioLanguages {
    val options = linkedMapOf(
        "eng" to "English", "ell" to "Greek", "fra" to "French", "deu" to "German",
        "spa" to "Spanish", "ita" to "Italian", "por" to "Portuguese", "nld" to "Dutch",
        "pol" to "Polish", "ron" to "Romanian", "tur" to "Turkish", "ara" to "Arabic",
        "bul" to "Bulgarian", "srp" to "Serbian", "hrv" to "Croatian", "sqi" to "Albanian",
        "rus" to "Russian", "ukr" to "Ukrainian", "jpn" to "Japanese", "kor" to "Korean",
        "hin" to "Hindi", "zho" to "Chinese"
    )

    fun code(value: String?): String {
        val base = value.orEmpty().trim().lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')
        if (base == "chi" || base == "cmn" || base == "yue") return "zho"
        val known = U.normLang(base)
        if (known != "und" || base.length != 2) return known
        return runCatching { Locale.forLanguageTag(base).getISO3Language() }.getOrDefault("und")
    }

    fun preference(value: String?): String = code(value).takeIf(options::containsKey) ?: "eng"

    fun allowed(preference: String): List<String> = listOf(preference, "eng").distinct()

    /**
     * The audio tracks of a file in the order the player would pick them: the audio language the user chose, then English,
     * then whatever is left. Everything that listens to a file (opening detection, subtitle timing) uses this, so it
     * analyses the same sound that is played.
     */
    fun audioTracks(extractor: MediaExtractor): List<Int> {
        val audio = (0 until extractor.trackCount).filter { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        fun language(i: Int) = extractor.getTrackFormat(i).let { f -> if (f.containsKey(MediaFormat.KEY_LANGUAGE)) code(f.getString(MediaFormat.KEY_LANGUAGE)) else "und" }
        val wanted = allowed(Core.cfg.audioLanguage)
        return audio.sortedBy { i -> wanted.indexOf(language(i)).let { if (it < 0) wanted.size else it } }
    }

    fun display(value: String?): String {
        val code = code(value)
        return options[code] ?: if (code == "und") "Unknown language"
            else Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).replaceFirstChar { it.titlecase(Locale.ROOT) }
    }

    fun tags(value: String): List<String> = listOf(value, U.lang2(value)).distinct()

    fun verify(file: File, preference: String) {
        val languages = runCatching {
            val extractor = MediaExtractor()
            try {
                file.inputStream().use { input -> extractor.setDataSource(input.fd, 0, file.length()) }
                (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
                    .filter { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                    .map { code(it.getString(MediaFormat.KEY_LANGUAGE)) }
            } finally {
                extractor.release()
            }
        }.getOrElse { emptyList() }
        if (languages.any { it in allowed(preference) }) return
        val wanted = allowed(preference).joinToString(" or ") { display(it) }
        val found = languages.distinct().joinToString(", ") { display(it) }
        throw IllegalArgumentException(if (found.isEmpty() || languages.all { it == "und" })
            "Could not verify $wanted audio. Choose a stream with labeled audio tracks."
            else "This file has $found audio. Choose a stream with $wanted audio.")
    }
}
