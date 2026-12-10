package st.monochrome.app.playback

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import st.monochrome.app.MainActivity
import st.monochrome.app.MonoApp
import st.monochrome.app.data.SessionRequiredException

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val retries = HashMap<String, Int>()
    private val reported = HashSet<String>()
    private var autoJob: Job? = null
    private var autoFailedFor: String? = null

    override fun onCreate() {
        super.onCreate()
        val container = (application as MonoApp).container
        val resolver = container.resolver

        val upstream = ResolvingDataSource.Factory(OkHttpDataSource.Factory(container.http)) { spec ->
            if (spec.uri.scheme != SCHEME) return@Factory spec
            val id = spec.uri.lastPathSegment ?: return@Factory spec
            val q = spec.uri.getQueryParameter("q") ?: "lossless"
            spec.withUri(Uri.parse(resolver.resolve(id, q).url))
        }
        val dataSource = CacheDataSource.Factory()
            .setCache(container.audioCache)
            .setUpstreamDataSourceFactory(upstream)
            .setCacheKeyFactory { spec -> spec.key ?: spec.uri.toString() }
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        val downloads = container.downloads
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(LocalFirstDataSource.Factory(dataSource, downloads::localPath)))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                mediaItem?.track?.let { container.library.recordPlay(it) }
                topUp()
            }

            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = topUp()

            override fun onRepeatModeChanged(repeatMode: Int) = topUp()

            override fun onPlaybackStateChanged(state: Int) {
                if (state != Player.STATE_READY) return
                val id = player.currentMediaItem?.mediaId ?: return
                retries.remove(id)
                if (downloads.localPath(id) == null && reported.add(id)) scope.launch(Dispatchers.IO) { resolver.report(id, true) }
            }

            override fun onPlayerError(error: PlaybackException) {
                val item = player.currentMediaItem ?: return
                val id = item.mediaId
                if (error.isSessionError()) {
                    resolver.forget(id)
                    container.session.invalidate()
                    scope.launch {
                        container.session.ensure()
                        if (container.session.isFresh()) {
                            player.prepare()
                            player.play()
                        }
                    }
                    return
                }
                val attempt = retries.getOrDefault(id, 0)
                scope.launch(Dispatchers.IO) { resolver.report(id, false) }
                if (attempt < 2) {
                    retries[id] = attempt + 1
                    val pos = player.currentPosition
                    player.prepare()
                    player.seekTo(pos)
                    player.play()
                } else if (player.hasNextMediaItem()) {
                    retries.remove(id)
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                }
            }
        })

        val intent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(MainActivity.EXTRA_OPEN_PLAYER, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        scope.launch {
            container.library.state.map { it.autoplay }.distinctUntilChanged().collect { on ->
                autoFailedFor = null
                if (on) topUp()
            }
        }
        session = MediaSession.Builder(this, player).setSessionActivity(intent).build()
    }

    private fun remaining(): Int {
        val tl = player.currentTimeline
        if (tl.isEmpty) return 0
        var n = 0
        var i = tl.getNextWindowIndex(player.currentMediaItemIndex, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
        while (i != C.INDEX_UNSET && n < 5) {
            n++
            i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
        }
        return n
    }

    private fun topUp() {
        val container = (application as MonoApp).container
        if (!container.library.state.value.autoplay) return
        if (player.mediaItemCount == 0 || player.repeatMode != Player.REPEAT_MODE_OFF) return
        if (autoJob?.isActive == true || remaining() > 4) return
        val current = player.currentMediaItem?.track ?: return
        if (autoFailedFor == current.id) return
        val items = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }
        val seeds = buildList {
            add(current)
            items.subList(0, player.currentMediaItemIndex).asReversed().mapNotNull { it.track }.take(4).forEach(::add)
        }
        val exclude = items.mapNotNullTo(HashSet()) { it.track?.id } +
            container.library.state.value.history.take(40).map { it.track.id }
        autoJob = scope.launch {
            val q = container.library.quality
            val recs = runCatching {
                container.recommendations.similarTo(seeds, exclude, 10) { batch ->
                    withContext(Dispatchers.Main) {
                        if (container.library.state.value.autoplay && player.mediaItemCount > 0)
                            player.addMediaItems(batch.map { it.toMediaItem(q, QueueSource.Auto, "Autoplay") })
                    }
                }
            }.getOrDefault(emptyList())
            if (recs.isEmpty()) autoFailedFor = current.id
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    private fun PlaybackException.isSessionError(): Boolean {
        var c: Throwable? = this
        while (c != null) {
            if (c is SessionRequiredException) return true
            if (c is HttpDataSource.InvalidResponseCodeException && c.responseCode == 401) return true
            c = c.cause
        }
        return false
    }
}
