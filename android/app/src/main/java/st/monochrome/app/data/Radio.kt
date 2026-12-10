package st.monochrome.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import st.monochrome.core.MonoCore
import st.monochrome.core.mixId
import st.monochrome.core.radioTitle

typealias Mix = st.monochrome.core.Mix
typealias MixPage = st.monochrome.core.MixPage

data class RadioSession(val name: String, val seeds: List<Track>, val started: Long = System.nanoTime())

class Radio internal constructor(private val core: MonoCore) {
    private val _state = MutableStateFlow<RadioSession?>(null)
    val state: StateFlow<RadioSession?> = _state.asStateFlow()
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    fun set(session: RadioSession?) {
        _state.value = session
        _loading.value = false
    }

    fun setLoading(on: Boolean) {
        _loading.value = on
    }

    suspend fun batch(seeds: List<Track>, queue: List<String>, limit: Int = 5): List<Track> = core.radioBatch(seeds, queue, limit.toUInt())

    suspend fun seeds(kind: String, id: String): List<Track> = core.radioSeeds(kind, id)

    suspend fun mix(id: String, title: String? = null, subtitle: String? = null): MixPage = core.mix(id, title, subtitle)

    companion object {
        fun title(name: String): String = radioTitle(name)

        fun trackMix(id: String): String = mixId("track", id)

        fun artistMix(id: String): String = mixId("artist", id)
    }
}
