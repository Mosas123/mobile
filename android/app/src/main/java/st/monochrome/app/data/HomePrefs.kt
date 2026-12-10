package st.monochrome.app.data

import android.content.Context
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class HomePrefs(context: Context) {
    private val prefs = context.getSharedPreferences("home", Context.MODE_PRIVATE)
    private val flows = ConcurrentHashMap<String, MutableStateFlow<Boolean>>()

    private fun state(key: String) = flows.getOrPut(key) { MutableStateFlow(prefs.getBoolean(key, true)) }

    fun flow(key: String): StateFlow<Boolean> = state(key)

    fun set(key: String, on: Boolean) {
        prefs.edit().putBoolean(key, on).apply()
        state(key).value = on
    }

    companion object {
        const val SONGS = "home-show-recommended-songs"
        const val ALBUMS = "home-show-recommended-albums"
        const val ARTISTS = "home-show-recommended-artists"
        const val JUMP = "home-show-jump-back-in"
        const val PICKS = "home-show-editors-picks"
        const val SHUFFLE = "home-shuffle-editors-picks"
    }
}
