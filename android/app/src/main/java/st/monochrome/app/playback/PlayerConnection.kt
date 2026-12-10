package st.monochrome.app.playback

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import st.monochrome.app.MonoApp
import st.monochrome.app.data.Library
import st.monochrome.app.data.RadioSession
import st.monochrome.app.data.StreamQuality
import st.monochrome.app.data.Track

data class QueueEntry(val index: Int, val uid: String, val track: Track, val source: QueueSource, val from: String?)

data class PlayerState(
    val current: Track? = null,
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = false,
    val buffering: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val queue: List<Track> = emptyList(),
    val index: Int = 0,
    val durationMs: Long = 0,
    val hasNext: Boolean = false,
    val upcoming: List<QueueEntry> = emptyList(),
    val error: String? = null,
    val currentFrom: String? = null,
    val currentSource: QueueSource = QueueSource.Context,
    val previous: Track? = null,
    val next: Track? = null,
) {
    val active: Boolean get() = current != null
}

class PlayerConnection(context: Context, private val library: Library) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var controller: MediaController? = null
    private val pending = ArrayList<(MediaController) -> Unit>()
    private val radio = (context.applicationContext as MonoApp).container.radio
    private val offline by lazy { (context.applicationContext as MonoApp).container.offline }

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    init {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        scope.launch {
            val c = MediaController.Builder(context, token).buildAsync().await()
            controller = c
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = sync()
            })
            sync()
            pending.forEach { it(c) }
            pending.clear()
        }
    }

    private fun withController(block: (MediaController) -> Unit) {
        controller?.let(block) ?: pending.add(block)
    }

    private fun sync() {
        val c = controller ?: return
        val queue = (0 until c.mediaItemCount).mapNotNull { c.getMediaItemAt(it).track }
        val dur = c.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: c.currentMediaItem?.track?.durationMs ?: 0
        _state.value = PlayerState(
            current = c.currentMediaItem?.track,
            isPlaying = c.isPlaying,
            playWhenReady = c.playWhenReady,
            buffering = c.playbackState == Player.STATE_BUFFERING,
            shuffle = c.shuffleModeEnabled,
            repeat = c.repeatMode,
            queue = queue,
            index = c.currentMediaItemIndex,
            durationMs = dur,
            hasNext = c.hasNextMediaItem(),
            upcoming = upcoming(c),
            error = c.playerError?.let { friendlyError(it.errorCodeName) },
            currentFrom = c.currentMediaItem?.from,
            currentSource = c.currentMediaItem?.source ?: QueueSource.Context,
            previous = c.previousMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let { c.getMediaItemAt(it).track },
            next = c.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let { c.getMediaItemAt(it).track },
        )
    }

    private fun friendlyError(code: String) = when {
        "NETWORK" in code -> "Connection problem"
        "BAD_HTTP_STATUS" in code -> "Stream unavailable"
        "IO_UNSPECIFIED" in code -> "Couldn't load this track"
        else -> "Playback error"
    }

    val position = flow {
        while (true) {
            emit(controller?.currentPosition ?: 0L)
            delay(if (_state.value.isPlaying) 200 else 600)
        }
    }.distinctUntilChanged()

    fun positionNow(): Long = controller?.currentPosition ?: 0

    fun bufferedNow(): Long = controller?.bufferedPosition ?: 0

    fun setQuality(q: StreamQuality) {
        library.setQuality(q)
        withController { c ->
            val cur = c.currentMediaItemIndex
            for (i in 0 until c.mediaItemCount) {
                if (i == cur) continue
                val item = c.getMediaItemAt(i)
                val updated = item.withQuality(q)
                if (updated !== item) c.replaceMediaItem(i, updated)
            }
            if (cur in 0 until c.mediaItemCount) {
                val item = c.getMediaItemAt(cur)
                val updated = item.withQuality(q)
                if (updated !== item) {
                    val pos = c.currentPosition
                    c.replaceMediaItem(cur, updated)
                    c.seekTo(cur, pos)
                }
            }
        }
    }

    private fun items(tracks: List<Track>, source: QueueSource = QueueSource.Context, from: String? = null): List<MediaItem> {
        val q = library.quality
        return tracks.filter { offline.canPlay(it) }.map { it.toMediaItem(q, source, from) }
    }

    fun play(tracks: List<Track>, start: Int = 0, shuffle: Boolean = false, from: String? = null, session: RadioSession? = null) = withController { c ->
        radio.set(session)
        val playable = tracks.filter { offline.canPlay(it) }
        if (playable.isEmpty()) return@withController
        val startTrack = tracks.getOrNull(start)
        val startIndex = if (shuffle) (playable.indices).random() else playable.indexOfFirst { it.id == startTrack?.id }.coerceAtLeast(0)
        val queued = (c.currentMediaItemIndex + 1 until c.mediaItemCount)
            .map { c.getMediaItemAt(it) }
            .filter { it.source == QueueSource.Queue }
        c.shuffleModeEnabled = shuffle
        c.setMediaItems(items(playable, QueueSource.Context, from), startIndex, 0)
        if (queued.isNotEmpty()) c.addMediaItems(startIndex + 1, queued)
        c.prepare()
        c.play()
    }

    fun startRadio(seeds: List<Track>, name: String) {
        val playable = seeds.filter { it.playable }
        if (playable.isNotEmpty()) play(playable.take(5), from = name, session = RadioSession(name, playable))
    }

    fun playNext(track: Track) = withController { c ->
        if (c.mediaItemCount == 0) return@withController play(listOf(track))
        c.addMediaItems(c.currentMediaItemIndex + 1, items(listOf(track), QueueSource.Queue))
    }

    fun addToQueue(track: Track) = withController { c ->
        if (c.mediaItemCount == 0) return@withController play(listOf(track))
        var at = c.currentMediaItemIndex + 1
        while (at < c.mediaItemCount && c.getMediaItemAt(at).source == QueueSource.Queue) at++
        c.addMediaItems(at, items(listOf(track), QueueSource.Queue))
    }

    fun clearQueue() = withController { c ->
        for (i in c.mediaItemCount - 1 downTo c.currentMediaItemIndex + 1) {
            if (c.getMediaItemAt(i).source == QueueSource.Queue) c.removeMediaItem(i)
        }
    }

    fun clearAll() = withController { c ->
        val cur = c.currentMediaItemIndex
        if (cur + 1 < c.mediaItemCount) c.removeMediaItems(cur + 1, c.mediaItemCount)
        if (cur > 0) c.removeMediaItems(0, cur)
    }

    fun setAutoplay(on: Boolean) {
        library.setAutoplay(on)
        if (!on && radio.state.value == null) withController { c ->
            for (i in c.mediaItemCount - 1 downTo c.currentMediaItemIndex + 1) {
                if (c.getMediaItemAt(i).source == QueueSource.Auto) c.removeMediaItem(i)
            }
        }
    }

    fun toggle() = withController { c ->
        if (c.playerError != null) {
            c.prepare()
            c.play()
        } else if (c.isPlaying || c.playWhenReady) c.pause() else {
            if (c.playbackState == Player.STATE_ENDED) c.seekTo(c.currentMediaItemIndex, 0)
            c.play()
        }
    }

    fun next() = withController { it.seekToNext() }

    fun previous() = withController { c ->
        if (c.currentPosition > 3000 || !c.hasPreviousMediaItem()) c.seekTo(0) else c.seekToPreviousMediaItem()
    }

    fun seekTo(ms: Long) = withController { it.seekTo(ms) }

    fun skipNextItem() = withController { if (it.hasNextMediaItem()) it.seekToNextMediaItem() }

    fun skipPreviousItem() = withController { if (it.hasPreviousMediaItem()) it.seekToPreviousMediaItem() }

    fun skipTo(index: Int) = withController { c ->
        c.seekTo(index, 0)
        c.play()
    }

    fun remove(index: Int) = withController { it.removeMediaItem(index) }

    fun move(from: Int, to: Int) = withController { it.moveMediaItem(from, to) }

    fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }

    fun cycleRepeat() = withController { c ->
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    private fun upcoming(c: MediaController): List<QueueEntry> {
        val tl = c.currentTimeline
        if (tl.isEmpty) return emptyList()
        val out = ArrayList<QueueEntry>()
        var i = tl.getNextWindowIndex(c.currentMediaItemIndex, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
        while (i != C.INDEX_UNSET && out.size < 200) {
            val item = c.getMediaItemAt(i)
            item.track?.let { out.add(QueueEntry(i, item.uid, it, item.source, item.from)) }
            i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
        }
        return out
    }

    fun release() {
        controller?.release()
        controller = null
    }
}
