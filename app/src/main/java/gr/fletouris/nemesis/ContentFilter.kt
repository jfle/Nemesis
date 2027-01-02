package gr.fletouris.nemesis

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Uses production origin and original language. Dubbed audio and availability region are independent. */
internal object ContentFilter {
    val DEFAULT_COUNTRIES = setOf(
        "AF", "AM", "AZ", "BH", "BD", "BT", "BN", "KH", "CN", "GE", "HK", "IN", "ID", "IR", "IQ",
        "IL", "JP", "JO", "KZ", "KW", "KG", "LA", "LB", "MO", "MY", "MV", "MN", "MM", "NP", "KP",
        "OM", "PK", "PS", "PH", "QA", "SA", "SG", "KR", "LK", "SY", "TW", "TJ", "TH", "TL", "TR",
        "TM", "AE", "UZ", "VN", "YE",
    )
    private val isoCountries = Locale.getISOCountries().toSet()
    private val countryCodes = isoCountries.associateBy {
        Locale.Builder().setRegion(it).build().getDisplayCountry(Locale.ENGLISH).lowercase(Locale.ROOT)
    } + mapOf(
        "korea" to "KR", "south korea" to "KR", "north korea" to "KP", "republic of korea" to "KR",
        "democratic people's republic of korea" to "KP", "hong kong sar china" to "HK", "macau" to "MO",
        "macau sar china" to "MO", "burma" to "MM", "vietnam" to "VN", "palestine" to "PS",
        "turkiye" to "TR", "türkiye" to "TR", "soviet union" to "SU", "yugoslavia" to "YU",
        "czechoslovakia" to "CS", "west germany" to "DE", "east germany" to "DE", "czech republic" to "CZ",
        "uk" to "GB", "usa" to "US", "united states of america" to "US",
    )
    val DEFAULT_LANGUAGES = setOf(
        "asm", "aze", "ben", "bod", "bur", "ceb", "dzo", "fas", "fil", "guj", "heb", "hin", "ind",
        "jav", "jpn", "kan", "kas", "kat", "kaz", "khm", "kir", "kor", "kur", "lao", "mal", "mar", "mon",
        "msa", "may", "mya", "nep", "ori", "pan", "per", "pus", "san", "sin", "snd", "tam", "tel",
        "tgk", "tgl", "tha", "tib", "tur", "tuk", "uig", "urd", "uzb", "vie", "zho",
    )

    /** Settings › Stream rules › Catalogue content (defaults above until changed). */
    private fun rules(): ContentRules = runCatching { Core.cfg.contentRules }.getOrDefault(ContentRules())

    fun excluded(title: JSONObject): Boolean {
        val r = rules()
        return title.optBoolean("adult") ||
            countries(title).any { it in r.countries } ||
            AudioLanguages.code(title.str("original_language")) in r.languages ||
            (values(title.optJSONArray("genres")) + values(title.optJSONArray("genre"))).any { genre ->
                val name = (genre as? JSONObject)?.str("name") ?: genre as? String
                (r.hideAnime && name.equals("anime", ignoreCase = true)) || name.equals("hentai", ignoreCase = true)
            }
    }

    /** Applies [excluded] to every title card of a Search 2.0 answer. */
    fun cleanExplore(answer: JSONObject): JSONObject {
        fun hidden(card: JSONObject) = excluded(JSONObject().put("origin_country", card.optJSONArray("countries") ?: JSONArray())
            .put("original_language", card.optString("language")))
        fun clean(owner: JSONObject, key: String) {
            val cards = owner.optJSONArray(key) ?: return
            owner.put(key, JSONArray(values(cards).filter { it !is JSONObject || !hidden(it) }))
        }
        clean(answer, "results")
        clean(answer, "titles")
        clean(answer, "picks")
        values(answer.optJSONArray("rows")).filterIsInstance<JSONObject>().forEach { clean(it, "items") }
        answer.optJSONObject("hero")?.let { if (hidden(it)) answer.put("hero", JSONObject.NULL) }
        return answer
    }

    fun hasCountry(title: JSONObject): Boolean = countries(title).isNotEmpty()

    private fun countries(title: JSONObject): Set<String> = (
        title.optString("country").split(',', ';', '/') +
            values(title.optJSONArray("origin_country")).filterIsInstance<String>() +
            values(title.optJSONArray("production_countries")).filterIsInstance<JSONObject>()
                .mapNotNull { it.str("iso_3166_1") }
        ).mapNotNull { value ->
        val name = value.trim()
        countryCodes[name.lowercase(Locale.ROOT)] ?: name.uppercase(Locale.ROOT).takeIf { it in isoCountries }
    }.toSet()

    private fun values(array: JSONArray?): List<Any> =
        (0 until (array?.length() ?: 0)).mapNotNull { array?.opt(it) }
}
