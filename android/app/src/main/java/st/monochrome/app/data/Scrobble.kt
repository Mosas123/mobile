package st.monochrome.app.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import st.monochrome.app.AppContainer
import st.monochrome.core.ScrobbleService
import st.monochrome.core.ScrobbleState
import st.monochrome.core.Scrobbler
import st.monochrome.core.SecureStorage
import st.monochrome.core.scrobbleCallbackService

val ScrobbleService.label: String
    get() = when (this) {
        ScrobbleService.LAST_FM -> "Last.fm"
        ScrobbleService.LIBRE_FM -> "Libre.fm"
        ScrobbleService.SONOSPHERE -> "Sonosphere"
        ScrobbleService.LISTEN_BRAINZ -> "ListenBrainz"
        ScrobbleService.MALOJA -> "Maloja"
    }

object ScrobbleHook {
    private lateinit var scrobbler: Scrobbler
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow<ScrobbleState?>(null)
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    private var last: Pair<String, Boolean>? = null

    val state: StateFlow<ScrobbleState?> = _state
    val messages: SharedFlow<String> = _messages
    val core: Scrobbler get() = scrobbler

    fun init(context: Context) {
        if (::scrobbler.isInitialized) return
        scrobbler = Scrobbler(context.filesDir.absolutePath, AppContainer.USER_AGENT, ScrobbleVault(context.applicationContext))
        refresh()
    }

    fun refresh() {
        if (::scrobbler.isInitialized) _state.value = scrobbler.state()
    }

    @Synchronized
    fun playback(track: Track?, session: String, playing: Boolean) {
        if (!::scrobbler.isInitialized) return
        if (track == null) {
            if (last != null) scrobbler.playback(null, "", false)
            last = null
            return
        }
        if (last == session to playing) return
        last = session to playing
        scrobbler.playback(track, session, playing)
    }

    fun liked(track: Track, liked: Boolean) {
        if (::scrobbler.isInitialized) scrobbler.love(track, liked)
    }

    fun handleCallback(uri: Uri): Boolean {
        val service = scrobbleCallbackService(uri.toString()) ?: return false
        complete(service, uri.toString())
        return true
    }

    fun resumePending() {
        val service = scrobbler.pendingAuth() ?: return
        complete(service, null)
    }

    private fun complete(service: ScrobbleService, callback: String?) {
        scope.launch {
            try {
                val name = scrobbler.completeAuth(service, callback)
                _messages.tryEmit("Connected to ${service.label} as $name")
            } catch (e: Exception) {
                val connected = scrobbler.state().accounts.any { it.service == service && it.connected }
                if (callback != null && !connected) _messages.tryEmit(e.message ?: "Couldn't connect to ${service.label}")
            }
            refresh()
        }
    }
}

private class ScrobbleVault(context: Context) : SecureStorage {
    private val store = SecureStore(context, "scrobble.bin", "monochrome_scrobble")

    override fun read(key: String): String? = if (key == "scrobble") store.read() else null

    override fun write(key: String, value: String?) {
        if (key == "scrobble") store.write(value)
    }
}
