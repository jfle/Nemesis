package gr.fletouris.stremioffline

/**
 * Where playback starts: StremiOffline's own saved position, or the one Stremio has when it was saved later
 * (watched in Stremio or on another device). Returns ms, 0 = from the start.
 */
internal object Resume {
    fun startMs(id: String): Long {
        val local = Core.progress.get(id)
        val localPos = local?.takeIf { !it.optBoolean("finished") }?.let { pr ->
            val pos = pr.optDouble("pos", 0.0); val dur = pr.optDouble("dur", 0.0)
            if (pos > 30 && (dur <= 0 || pos < dur - 20)) (pos * 1000).toLong() else 0L
        } ?: 0L
        val localAt = local?.optLong("updatedAt") ?: 0L
        val remote = runCatching { Core.history.remoteResume(id) }.getOrNull()
        if (remote != null && remote.second > localAt + 60_000) return remote.first
        return localPos
    }
}
