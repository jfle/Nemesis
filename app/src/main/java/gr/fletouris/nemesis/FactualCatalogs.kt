package gr.fletouris.nemesis

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * A named category. Categories overlap on purpose: Baggage Battles is Reality and Auctions, Pimp My Ride is
 * Reality and Speed. [titles] are curated IMDb ids; [keywords] and [genreMatches] let TMDB/Cinemeta add more.
 */
data class CategoryDef(
    val id: String,
    val name: String,
    val description: String,
    val titles: List<String> = emptyList(),
    val keywords: List<String> = emptyList(),
    val genreMatches: List<String> = emptyList(),
    val builtIn: Boolean = false,
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("name", name).put("description", description)
        .put("titles", JSONArray(titles)).put("keywords", JSONArray(keywords)).put("builtIn", builtIn)

    private val patterns = keywords.map { Regex("\\b" + Regex.escape(it) + "\\b", RegexOption.IGNORE_CASE) }
    fun matches(imdbId: String, name: String, genres: List<String>): Boolean {
        if (imdbId.isNotEmpty() && imdbId in titles) return true
        if (genreMatches.any { wanted -> genres.any { it.equals(wanted, true) } }) return true
        return keywords.indices.any { i ->
            (name.contains(keywords[i], ignoreCase = true) && patterns[i].containsMatchIn(name)) ||
                genres.any { it.contains(keywords[i], ignoreCase = true) }
        }
    }
}

/**
 * Your categories. There are no fixed ones: every category is created (or seeded once, below) as your own, can be
 * edited and deleted, and gets titles from a title page or from the category's own title list in Settings.
 * A title can belong to any number of categories.
 */
object Categories {
    private lateinit var file: File
    private val custom = mutableListOf<CategoryDef>()

    /**
     * Starting points, copied once into your own categories on a player that has none yet (earlier versions showed
     * them as fixed "built-in" categories). After that they are ordinary categories you can edit or delete.
     */
    internal val seeds = listOf(
        CategoryDef(
            id = "reality",
            name = "Reality",
            description = "Storage, auctions, restoration, makeovers and competitions.",
            titles = listOf(
                "tt2128828", // Baggage Battles
                "tt1785123", // Storage Wars
                "tt1742340", // Auction Hunters
                "tt1883671", // Storage Hunters
                "tt1492088", // Pawn Stars
                "tt1596786", // American Pickers
                "tt6685272", // The Repair Shop
                "tt3247786", // Restoration Garage
                "tt0395891", // Pimp My Ride
                "tt2346169", // Fast N' Loud
                "tt9498102", // Rust Valley Restorers
            ),
            keywords = listOf("reality", "storage", "auction", "pawn", "restoration", "makeover", "competition"),
            genreMatches = listOf("Reality-TV", "Reality"),
        ),
        CategoryDef(
            id = "speed",
            name = "Speed",
            description = "Cars, bikes, racing, builds and repairs.",
            titles = listOf(
                "tt0395891", // Pimp My Ride
                "tt1549918", // Wheeler Dealers
                "tt3110590", // Car S.O.S.
                "tt2346169", // Fast N' Loud
                "tt0408409", // Overhaulin'
                "tt4574700", // Bitchin' Rides
                "tt5696762", // Iron Resurrection
                "tt2338096", // Counting Cars
                "tt9498102", // Rust Valley Restorers
                "tt3247786", // Restoration Garage
                "tt11058052", // Goblin Works Garage
                "tt3646104", // Full Custom Garage
                "tt1628033", // Top Gear
                "tt5712554", // The Grand Tour
                "tt8289930", // Formula 1: Drive to Survive
            ),
            keywords = listOf("car", "cars", "automobile", "motorsport", "racing", "hot rod", "custom car", "motorcycle"),
        ),
        CategoryDef(
            id = "restoration",
            name = "Restoration",
            description = "Restorations, repairs, rebuilds and salvage.",
            titles = listOf(
                "tt3247786", // Restoration Garage
                "tt6685272", // The Repair Shop
                "tt13405620", // Salvage Hunters: The Restorers
                "tt3646104", // Full Custom Garage
                "tt3110590", // Car S.O.S.
            ),
            keywords = listOf("restoration", "restore", "repair", "rebuild", "salvage"),
        ),
        CategoryDef(
            id = "auctions",
            name = "Auctions & storage",
            description = "Storage lockers, auctions, antiques and finds.",
            titles = listOf(
                "tt1785123", // Storage Wars
                "tt1742340", // Auction Hunters
                "tt1883671", // Storage Hunters
                "tt2128828", // Baggage Battles
                "tt2738100", // Container Wars
                "tt1772447", // Auction Kings
                "tt2128211", // Storage Wars: Texas
                "tt3155428", // Storage Wars Canada
                "tt2611472", // Storage Wars: New York
                "tt1492088", // Pawn Stars
                "tt1596786", // American Pickers
                "tt2223298", // Salvage Hunters
            ),
            keywords = listOf("auction", "storage unit", "antique", "pawn shop", "collector", "picker"),
        ),
        CategoryDef(
            id = "science",
            name = "Science & nature",
            description = "Science, engineering and wildlife documentaries.",
            titles = listOf(
                "tt0383126", // MythBusters
                "tt0835010", // How It's Made
                "tt12824750", // Secrets of the Whales
                "tt7651892", // One Strange Rock
                "tt2395695", // Cosmos: A Spacetime Odyssey
                "tt8676618", // Drain the Oceans
                "tt9253866", // Our Planet
                "tt2078690", // Brain Games
                "tt13891702", // America the Beautiful
                "tt13623992", // Welcome to Earth
                "tt9805678", // Frozen Planet II
                "tt27205918", // Chimp Empire
                "tt13919000", // A Real Bug's Life
                "tt27739990", // The Americas
            ),
            keywords = listOf("nature documentary", "wildlife", "ocean", "space exploration", "engineering"),
            genreMatches = listOf("Sci-Fi", "Science Fiction"),
        ),
    )

    @Synchronized
    fun init(dir: File) {
        file = File(dir, "categories.json")
        custom.clear()
        val seeded = File(dir, "categories.seeded")
        val array = U.readJsonArray(file)
        if (array == null || array.length() == 0) {
            if (!seeded.exists()) {
                custom += seeds.map { it.copy(id = "c_${it.id}", builtIn = false) }
                persist()
                runCatching { seeded.writeText("1") }
            }
            return
        }
        runCatching { if (!seeded.exists()) seeded.writeText("1") }
        for (i in 0 until array.length()) {
            val j = array.optJSONObject(i) ?: continue
            val id = j.str("id")?.takeIf { it.startsWith("c_") } ?: continue
            val name = j.optString("name").trim().take(40).takeIf { it.isNotEmpty() } ?: continue
            custom += CategoryDef(
                id = id,
                name = name,
                description = j.optString("description").take(200),
                titles = strings(j.optJSONArray("titles")).filter { it.matches(Regex("^tt\\d+$")) }.distinct().take(500),
                keywords = strings(j.optJSONArray("keywords")).map { it.take(40) }.distinct().take(12),
            )
        }
    }

    @Synchronized
    fun all(): List<CategoryDef> = custom.toList()

    @Synchronized
    fun customCategories(): List<CategoryDef> = custom.toList()

    @Synchronized
    fun find(id: String): CategoryDef? = all().firstOrNull { it.id == id }

    /** Creates or updates a category. */
    @Synchronized
    fun save(id: String?, name: String, description: String, keywords: List<String>, titles: List<String>? = null): CategoryDef {
        val cleanName = name.trim().take(40)
        require(cleanName.isNotEmpty()) { "Give the category a name." }
        val cleanKeywords = keywords.map { it.trim().take(40) }.filter { it.isNotEmpty() }.distinct().take(12)
        val cleanTitles = titles?.map { it.trim() }?.filter { it.matches(Regex("^tt\\d+$")) }?.distinct()?.take(500)
        val old = id?.let { wanted -> custom.firstOrNull { it.id == wanted } }
        val category = CategoryDef(
            id = old?.id ?: ("c_" + UUID.randomUUID().toString().replace("-", "").take(12)),
            name = cleanName,
            description = description.trim().take(200),
            titles = cleanTitles ?: old?.titles.orEmpty(),
            keywords = cleanKeywords,
        )
        if (old == null) custom += category else custom[custom.indexOf(old)] = category
        persist()
        return category
    }

    @Synchronized
    fun delete(id: String): Boolean {
        val removed = custom.removeAll { it.id == id }
        if (removed) persist()
        return removed
    }

    @Synchronized
    fun addTitle(id: String, imdbId: String): Boolean {
        if (!Regex("^tt\\d+$").matches(imdbId)) return false
        val index = custom.indexOfFirst { it.id == id }
        if (index < 0) return false
        val current = custom[index]
        if (imdbId in current.titles) return true
        custom[index] = current.copy(titles = (current.titles + imdbId).take(500))
        persist()
        return true
    }

    @Synchronized
    fun removeTitle(id: String, imdbId: String): Boolean {
        val index = custom.indexOfFirst { it.id == id }
        if (index < 0) return false
        val current = custom[index]
        custom[index] = current.copy(titles = current.titles - imdbId)
        persist()
        return true
    }

    /** Category ids for a title; a title can be in several. */
    @Synchronized
    fun forTitle(imdbId: String, name: String, genres: List<String>): List<String> =
        all().filter { it.matches(imdbId, name, genres) }.map { it.id }

    private fun persist() {
        U.writeAtomic(file, JSONArray(custom.map { it.json() }).toString())
    }

    private fun strings(array: JSONArray?): List<String> =
        (0 until (array?.length() ?: 0)).mapNotNull { array?.optString(it) }
}
