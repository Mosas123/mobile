package st.monochrome.app

import android.content.Context
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.Cache
import okhttp3.OkHttpClient
import st.monochrome.app.data.Account
import st.monochrome.app.data.CatalogApi
import st.monochrome.app.data.CloudSync
import st.monochrome.app.data.CoreBridge
import st.monochrome.app.data.Downloads
import st.monochrome.app.data.HomeFeed
import st.monochrome.app.data.Library
import st.monochrome.app.data.LyricsApi
import st.monochrome.app.data.PlaybackSession
import st.monochrome.app.data.Playlists
import st.monochrome.app.data.Recommendations
import st.monochrome.app.data.StreamResolver
import st.monochrome.app.data.createCore
import st.monochrome.app.playback.DownloadService

class AppContainer(private val context: Context) {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .cache(Cache(File(context.cacheDir, "http"), 64L * 1024 * 1024))
        .addInterceptor { chain ->
            val req = chain.request()
            chain.proceed(if (req.header("User-Agent") == null) req.newBuilder().header("User-Agent", USER_AGENT).build() else req)
        }
        .build()

    private val bridge = CoreBridge()
    private val core = createCore(context, USER_AGENT, bridge)

    val apiRoot: StateFlow<String> = bridge.apiRoot
    val catalog = CatalogApi(core.catalog())
    val session = PlaybackSession(core.session(), bridge.challenge)
    val resolver = StreamResolver(core.streams())
    val lyrics = LyricsApi(core.lyrics())
    val library = Library(core.library(), bridge.library.flow)
    val recommendations = Recommendations(core.recommendations())
    val account = Account(core.account(), bridge.user, bridge.profile, bridge.messages, bridge.authEvents)
    val playlists = Playlists(core.playlists(), bridge.playlists.flow)
    val sync = CloudSync(core.sync(), bridge.sync)
    val home = HomeFeed(core.home(), bridge)
    val downloads = Downloads(core.downloads(), bridge.downloads.flow, bridge.progress)

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            downloads.state.map { it.pending > 0 }.distinctUntilChanged().collect { if (it) DownloadService.start(context) }
        }
    }
    val openPlaylist = MutableStateFlow<String?>(null)

    val audioCache: SimpleCache by lazy {
        SimpleCache(
            File(context.cacheDir, "audio"),
            LeastRecentlyUsedCacheEvictor(768L * 1024 * 1024),
            StandaloneDatabaseProvider(context),
        )
    }

    companion object {
        const val USER_AGENT = "Monochrome-Android/${BuildConfig.VERSION_NAME}"
    }

    fun setApiRoot(root: String?) = core.setApiRoot(root)
}
