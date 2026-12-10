package st.monochrome.app.data

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import st.monochrome.core.TrackBatchListener
import st.monochrome.core.Recommendations as CoreRecommendations

class Recommendations internal constructor(private val core: CoreRecommendations) {
    suspend fun similarTo(seeds: List<Track>, exclude: Set<String>, limit: Int = 10, onBatch: suspend (List<Track>) -> Unit = {}): List<Track> = coroutineScope {
        val batches = Channel<List<Track>>(Channel.UNLIMITED)
        val pump = launch { for (b in batches) onBatch(b) }
        val listener = object : TrackBatchListener {
            override fun onBatch(tracks: List<Track>) {
                batches.trySend(tracks)
            }
        }
        try {
            core.similarTo(seeds, exclude.toList(), limit.toUInt(), listener)
        } finally {
            batches.close()
        }.also { pump.join() }
    }

    suspend fun genres(): List<Genre> = core.genres()
}
