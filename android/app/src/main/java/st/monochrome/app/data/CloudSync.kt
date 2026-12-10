package st.monochrome.app.data

import kotlinx.coroutines.flow.StateFlow
import st.monochrome.core.isUrl as coreIsUrl
import st.monochrome.core.CloudSync as CoreSync

object SyncShapes {
    fun isUrl(s: String?): Boolean = coreIsUrl(s)
}

class CloudSync internal constructor(private val core: CoreSync, val status: StateFlow<SyncStatus>) {
    fun syncNow() = core.syncNow()

    fun refreshIfStale() = core.refreshIfStale()

    suspend fun clearCloud(alsoLocal: Boolean) = core.clearCloud(alsoLocal)

    suspend fun publicPlaylist(id: String): UserPlaylist? = core.publicPlaylist(id)
}
