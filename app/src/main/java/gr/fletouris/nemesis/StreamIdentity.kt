package gr.fletouris.nemesis

import org.json.JSONObject
import java.util.Locale

/**
 * What is known about the title being played, used to recognise streams of another title with the same name
 * (Top Gear US listed under the British show, an older film under a newer one) and resolutions that the
 * original recording cannot have. Only clear contradictions count: a file that says nothing passes.
 */
data class StreamIdentity(
    val movie: Boolean,
    val name: String,
    val startYear: Int?,
    /** The year this film or episode was released. */
    val releaseYear: Int?,
    val countries: Set<String> = emptySet(),
    val genres: Set<String> = emptySet(),
) {
    private val titleWords = words(name.replace(Regex("""[\s(]+(?:USA|US|UK|AU|NZ)\)?$"""), ""))
    private val known = listOfNotNull(startYear, releaseYear)

    /** Why this stream is a different title, or null. */
    fun mismatch(filename: String?, label: String): String? {
        if (known.isEmpty() && countries.isEmpty()) return null
        return if (movie) wrongFilm(filename, label) else wrongShow(filename, label)
    }

    private fun fits(year: Int) = known.isEmpty() || year in (known.min() - 1)..(known.max() + 1)

    private fun wrongFilm(filename: String?, label: String): String? {
        if (known.isEmpty()) return null
        val named = YEAR.findAll(filename.orEmpty()).map { it.value }.filter { it !in titleWords }.map(String::toInt).toList()
        val years = named.ifEmpty { LABEL_YEAR.findAll(label).map { it.groupValues[1].toInt() }.toList() }
        if (years.isEmpty() || years.any(::fits)) return null
        // A collection such as "2002-2021" holds every film between its years.
        if (known.any { it in years.min()..years.max() }) return null
        return "another title (${years.first()})"
    }

    private fun wrongShow(filename: String?, label: String): String? {
        val file = filename.orEmpty()
        // "Top Gear - S01E01 [2002.10.20]": the date the episode aired.
        AIR_DATE.find(file)?.groupValues?.get(1)?.toInt()?.let { if (!fits(it)) return "another title ($it)" }
        // The word right after the show's name: a country ("Top.Gear.US.S01E01") or a year ("Top Gear (2002)").
        val w = words(file)
        if (titleWords.isNotEmpty() && w.size > titleWords.size && w.subList(0, titleWords.size) == titleWords) {
            val next = w[titleWords.size]
            val country = COUNTRY_WORDS[next]
            if (country != null && countries.isNotEmpty() && country !in countries) return "another title (${country})"
            if (YEAR.matches(next) && !fits(next.toInt())) return "another title ($next)"
        }
        // "(2002)" in the add-on's description. One year only: "(2009-2010)" is the span of a collection.
        LABEL_YEAR.find(label)?.groupValues?.get(1)?.toInt()?.let { if (!fits(it)) return "another title ($it)" }
        return null
    }

    /**
     * True when an HD label cannot be original: sport, talk, reality and documentary shows were recorded on SD video
     * before 2006. Drama, comedy and films were often shot on film, so their HD versions can be real scans.
     */
    val recordedInSd: Boolean
        get() = !movie && (releaseYear ?: startYear ?: 9999) < 2006 && "drama" !in genres && genres.any { it in VIDEO_GENRES }

    fun upscaled(res: String?, text: String): Boolean =
        UPSCALED.containsMatchIn(text) || (recordedInSd && res != null && res != "480p")

    companion object {
        const val UPSCALED_PENALTY = 30.0
        private val YEAR = Regex("""(?<![0-9A-Za-z])(?:19[2-9]\d|20[0-4]\d)(?![0-9A-Za-z])""")
        private val LABEL_YEAR = Regex("""\(((?:19[2-9]|20[0-4])\d)\)""")
        private val AIR_DATE = Regex("""(?<!\d)((?:19[5-9]|20[0-4])\d)[. _-](?:0[1-9]|1[0-2])[. _-](?:0[1-9]|[12]\d|3[01])(?!\d)""")
        private val UPSCALED = Regex("""(?i)(?<![a-z])(?:ai[ ._-]*)?upscaled?(?![a-z])|(?<![a-z])ai[ ._-]*enhanced(?![a-z])""")
        private val VIDEO_GENRES = setOf("sport", "talk-show", "talk", "reality", "reality-tv", "game-show", "news", "documentary")
        private val COUNTRY_WORDS = mapOf("us" to "US", "usa" to "US", "uk" to "GB", "au" to "AU", "nz" to "NZ")
        private val COUNTRY_NAMES = mapOf("united states" to "US", "usa" to "US", "united kingdom" to "GB", "uk" to "GB",
            "australia" to "AU", "new zealand" to "NZ")

        private fun words(text: String) = text.lowercase(Locale.ROOT).replace(Regex("['’]"), "")
            .split(Regex("""[^\p{L}\p{N}]+""")).filter(String::isNotEmpty)

        private fun year(text: String?) = text?.let { Regex("""\d{4}""").find(it)?.value?.toIntOrNull() }

        /** From Cinemeta's details of the title; [sid] is the film's id or "tt…:season:episode". */
        fun from(type: String, sid: String, meta: JSONObject?): StreamIdentity? {
            if (meta == null || type !in setOf("movie", "series")) return null
            val parts = sid.split(':')
            val season = parts.getOrNull(1)?.toIntOrNull(); val episode = parts.getOrNull(2)?.toIntOrNull()
            val videos = meta.optJSONArray("videos")
            val video = if (type == "movie" || season == null || episode == null) null else
                (0 until (videos?.length() ?: 0)).mapNotNull { videos?.optJSONObject(it) }.firstOrNull {
                    it.optInt("season", -1) == season && (if (it.has("episode")) it.optInt("episode", -1) else it.optInt("number", -1)) == episode
                }
            val genres = meta.optJSONArray("genres")
            return StreamIdentity(
                movie = type == "movie", name = meta.optString("name"),
                startYear = year(meta.optString("releaseInfo").ifBlank { meta.optString("year") }),
                releaseYear = year(if (type == "movie") meta.optString("released") else video?.optString("released")),
                countries = meta.optString("country").split(',').map { it.trim().lowercase(Locale.ROOT) }.filter(String::isNotEmpty)
                    .map { COUNTRY_NAMES[it] ?: it }.toSet(),
                genres = (0 until (genres?.length() ?: 0)).map { genres!!.optString(it).lowercase(Locale.ROOT) }.toSet(),
            )
        }
    }
}
