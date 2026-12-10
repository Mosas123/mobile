package st.monochrome.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

class Offline(context: Context, private val downloads: Downloads) {
    private val prefs = context.getSharedPreferences("downloads", Context.MODE_PRIVATE)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val _mode = MutableStateFlow(prefs.getBoolean("offline", false))
    private val _reachable = MutableStateFlow(hasInternet(connectivity?.activeNetwork))

    val mode: StateFlow<Boolean> = _mode.asStateFlow()
    val reachable: StateFlow<Boolean> = _reachable.asStateFlow()
    val offline: StateFlow<Boolean> = combine(_mode, _reachable) { m, r -> m || !r }
        .stateIn(CoroutineScope(SupervisorJob() + Dispatchers.Main), SharingStarted.Eagerly, _mode.value || !_reachable.value)

    init {
        connectivity?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                _reachable.value = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }

            override fun onLost(network: Network) {
                _reachable.value = hasInternet(connectivity.activeNetwork)
            }
        })
    }

    val isOffline: Boolean get() = _mode.value || !_reachable.value

    fun setMode(on: Boolean) {
        prefs.edit().putBoolean("offline", on).apply()
        _mode.value = on
    }

    fun canPlay(track: Track): Boolean = track.playable && (!isOffline || downloads.state.value.byId[track.id]?.done == true)

    private fun hasInternet(network: Network?): Boolean {
        val caps = network?.let { connectivity?.getNetworkCapabilities(it) } ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
