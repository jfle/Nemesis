package gr.fletouris.nemesis

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Requests originate on this player's command topic. Never retain a profile's media on the broker. */
internal object HomeAssistantBrowse {
    private val worker = ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, ArrayBlockingQueue(8))
    private val imdb = Regex("tt[0-9]{1,10}")

    fun request(command: JSONObject, reply: (String) -> Unit) {
        val nonce = command.optString("request")
        if (!nonce.matches(Regex("[a-f0-9]{32}"))) return
        val owner = Core.account.accountId
        worker.execute {
            val result = JSONObject().put("request", nonce)
            runCatching {
                require(owner != null && owner == Core.account.accountId)
                val entries = browse(command.optString("folder"))
                require(owner == Core.account.accountId)
                result.put("items", entries)
            }.onFailure { result.put("error", true) }
            runCatching { reply(result.toString()) }
        }
    }

    private fun browse(folder: String): JSONArray {
        val out = JSONArray()
        fun add(id: String, kind: String, title: String, poster: String? = null) {
            out.put(JSONObject().put("id", id).put("kind", kind).put("title", title.take(160))
                .put("poster", poster?.takeIf { it.startsWith("https://") && it.length < 512 }))
        }
        fun titles(items: List<JSONObject>) {
            items.forEach { item ->
                val id = item.optString("id")
                val type = item.optString("type")
                if (imdb.matches(id) && type in setOf("movie", "series"))
                    add(id, type, item.optString("name", id), item.str("poster"))
            }
        }
        fun JSONArray.rows() = (0 until length()).mapNotNull { optJSONObject(it) }
        val parts = folder.split('/')
        when (parts.first()) {
            "library" -> {
                Core.history.all()
                val items = Core.browse.accountLibraryPreview().rows().filter { it.optBoolean("inLibrary") }
                    .sortedBy { it.optString("name").lowercase() }
                val offset = parts.getOrNull(1)?.toIntOrNull() ?: 0
                titles(items.drop(offset).take(60))
                if (items.size > offset + 60) add("library/" + (offset + 60), "folder", "More titles")
            }
            "discover" -> {
                val rows = Core.browse.discover().rows()
                if (parts.size == 1) rows.forEachIndexed { index, row ->
                    add("discover/$index", "folder", row.optString("title"))
                } else titles(rows[parts[1].toInt()].getJSONArray("items").rows())
            }
            "series" -> {
                val id = parts[1]
                require(imdb.matches(id))
                val episodes = Core.client.meta("series", id)?.optJSONArray("videos")?.rows().orEmpty()
                fun number(v: JSONObject) = v.optInt("episode", v.optInt("number"))
                if (parts.size == 2) {
                    add(id, "resume", "Play or resume")
                    episodes.map { it.optInt("season") }.distinct().sorted().forEach {
                        add("series/$id/$it", "folder", if (it == 0) "Specials" else "Season $it")
                    }
                } else {
                    val season = parts[2].toInt()
                    episodes.filter { it.optInt("season") == season && number(it) > 0 }.sortedBy(::number).forEach {
                        val n = number(it)
                        add("$id:$season:$n", "episode", "E$n · " + it.optString("title", "Episode $n"))
                    }
                }
            }
            else -> error("Unknown folder")
        }
        return out
    }
}
