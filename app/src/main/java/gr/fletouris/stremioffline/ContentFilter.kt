package gr.fletouris.stremioffline

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Classifies titles using production metadata, independently of available audio tracks. */
internal object ContentFilter {
    private val asianCountries = setOf(
        "AF", "AM", "AZ", "BH", "BD", "BT", "BN", "KH", "CN", "CY", "GE", "HK", "IN", "ID",
        "IR", "IQ", "IL", "JP", "JO", "KZ", "KW", "KG", "LA", "LB", "MO", "MY", "MV", "MN",
        "MM", "NP", "KP", "OM", "PK", "PS", "PH", "QA", "SA", "SG", "KR", "LK", "SY", "TW",
        "TJ", "TH", "TL", "TR", "TM", "AE", "UZ", "VN", "YE",
    )
    private val isoCountries = Locale.getISOCountries().toSet()
    private val countryCodes = isoCountries.associateBy {
        Locale.Builder().setRegion(it).build().getDisplayCountry(Locale.ENGLISH).lowercase(Locale.ROOT)
    } + mapOf(
        "korea" to "KR", "south korea" to "KR", "north korea" to "KP", "republic of korea" to "KR",
        "democratic people's republic of korea" to "KP", "hong kong sar china" to "HK",
        "macau" to "MO", "macau sar china" to "MO", "burma" to "MM", "vietnam" to "VN",
        "palestine" to "PS", "turkiye" to "TR", "türkiye" to "TR",
    )
    private val asianLanguages = setOf(
        "asm", "aze", "ben", "bod", "bur", "ceb", "dzo", "fas", "fil", "guj", "heb", "hin",
        "ind", "jav", "jpn", "kan", "kas", "kaz", "khm", "kir", "kor", "kur", "lao", "mal",
        "mar", "mon", "msa", "may", "mya", "nep", "ori", "pan", "per", "pus", "san", "sin",
        "snd", "tam", "tel", "tgk", "tgl", "tha", "tib", "tur", "tuk", "uig", "urd", "uzb",
        "vie", "zho",
    )
    private val hentai = Regex("\\bhentai\\b", RegexOption.IGNORE_CASE)

    fun excluded(title: JSONObject): Boolean {
        val countryNames = title.optString("country").split(',', ';', '/')
        val production = title.optJSONArray("production_countries")
        val countries = countryNames + strings(title.optJSONArray("origin_country")) +
            (0 until (production?.length() ?: 0)).mapNotNull { production?.optJSONObject(it)?.str("iso_3166_1") }
        val genres = genreNames(title.optJSONArray("genres")) + genreNames(title.optJSONArray("genre"))
        return title.optBoolean("adult") ||
            countries.mapNotNull(::countryCode).any { it in asianCountries } ||
            AudioLanguages.code(title.optString("original_language")) in asianLanguages ||
            genres.any { it.equals("anime", ignoreCase = true) || hentai.containsMatchIn(it) } ||
            listOf("name", "title", "original_name", "original_title").any { hentai.containsMatchIn(title.optString(it)) }
    }

    fun hasCountry(title: JSONObject): Boolean =
        title.optString("country").split(',', ';', '/').any { countryCode(it) != null }

    private fun countryCode(value: String): String? {
        val country = value.trim()
        return countryCodes[country.lowercase(Locale.ROOT)]
            ?: country.uppercase(Locale.ROOT).takeIf { it in isoCountries }
    }

    private fun strings(array: JSONArray?): List<String> =
        (0 until (array?.length() ?: 0)).mapNotNull { array?.opt(it) as? String }

    private fun genreNames(array: JSONArray?): List<String> =
        (0 until (array?.length() ?: 0)).mapNotNull { index ->
            val genre = array?.opt(index)
            (genre as? JSONObject)?.str("name") ?: genre as? String
        }
}
