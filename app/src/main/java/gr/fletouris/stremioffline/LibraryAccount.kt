package gr.fletouris.stremioffline

import org.json.JSONArray
import org.json.JSONObject

/**
 * The library account behind the player's library and watch history: the paired Nemesis Server. The Stremio
 * account is no longer used for identity, library or history (PLAYER_MIGRATION.md); this class keeps the shape
 * History expects (Stremio-shaped libraryItems) and hands the work to [NemesisAccount].
 */
class LibraryAccount(private val server: NemesisAccount) {
    /** Changes when the device is paired with another server or profile; null when not paired. */
    val accountId: String? get() = server.accountId
    val signedIn: Boolean get() = server.signedIn

    /** The library and watch history as Stremio-shaped libraryItems. */
    fun libraryItems(onLibrary: ((JSONArray) -> Unit)? = null): JSONArray = server.libraryItems(onLibrary)

    /** Writes changed library items. Offline changes are queued and sent once, in order, when the server is back. */
    fun putLibraryItems(items: List<JSONObject>, account: String? = accountId) {
        if (account == null) return
        if (accountId != account) throw ApiError(409, "The library account changed.")
        server.putLibraryItems(items)
    }
}
