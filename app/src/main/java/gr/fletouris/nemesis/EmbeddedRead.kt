package gr.fletouris.nemesis

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal fun batchReady(pending: List<Cue>, published: Boolean, scanned: Long, now: Long): Boolean {
    val first = pending.firstOrNull() ?: return false
    val horizon = if (!published || first.start <= now + 30_000) 12_000 else 40_000
    return pending.size >= 20 || scanned - first.start >= horizon || pending.last().start - first.start >= horizon
}

/** Scan from resume to EOF, then fill earlier dialogue. A sparse/missing seek index may
 * land before resume: always advance, never infer a viewer seek from a cluster timestamp.
 * Only text is queued. Backpressure bounds memory even when the provider stalls. */
internal fun Mkv.Stream.embeddedBatches(startMs: Long, scannedTo: (Long) -> Unit = {}): Flow<List<Cue>> = flow {
    val start = startMs.coerceAtLeast(0L)
    val cutoff = (start - 10_000).coerceAtLeast(0L)
    var published = false
    val pending = mutableListOf<Cue>()
    val earlier = mutableListOf<Cue>()
    seek(cutoff)
    var firstCluster: Long? = null
    suspend fun flush() {
        if (pending.isEmpty()) return
        emit(pending.sortedBy { it.start })
        pending.clear()
        published = true
    }
    suspend fun readCluster(): Pair<List<Cue>, Long>? {
        var failures = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            // next() restores the exact cluster offset on IO failure. HttpBytes reopens
            // there. Seeking to the viewer instead would silently discard unread dialogue.
            try { return runInterruptible { next() } }
            catch (e: java.io.IOException) {
                currentCoroutineContext().ensureActive()
                if (++failures >= 3) throw e
                delay(1_500L * failures)
            }
        }
    }
    while (true) {
        val (lines, at) = readCluster() ?: break
        if (firstCluster == null) firstCluster = at
        scannedTo(at)
        for (line in lines) if (line.start >= cutoff) pending += line else earlier += line
        if (batchReady(pending, published, at, start)) flush()
    }
    flush()
    // When the index missed, the prefix is already in memory. Otherwise read only
    // clusters before the first one processed above.
    val boundary = firstCluster ?: 0L
    if (cutoff > 0 && boundary > 0) {
        seek(0)
        while (true) {
            val (lines, at) = readCluster() ?: break
            if (at >= boundary) break
            earlier += lines
        }
    }
    for (batch in earlier.sortedBy { it.start }.chunked(20)) emit(batch)
}.buffer(128).flowOn(Dispatchers.IO)
