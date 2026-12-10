package st.monochrome.app.playback

import android.content.Context
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import st.monochrome.core.replayGainInfo
import st.monochrome.core.replayGainScale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class ReplayGainMode(val key: String, val label: String) {
    Off("off", "Off"),
    Track("track", "Track"),
    Album("album", "Album"),
}

data class PlaybackConfig(
    val speed: Float = 1f,
    val preservePitch: Boolean = true,
    val crossfade: Boolean = false,
    val crossfadeSeconds: Int = 5,
    val gapless: Boolean = true,
    val replayGain: ReplayGainMode = ReplayGainMode.Track,
    val preamp: Float = 3f,
)

class PlaybackSettings private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<PlaybackConfig> = _state.asStateFlow()

    private fun load() = PlaybackConfig(
        speed = prefs.getFloat("speed", 1f).coerceIn(MIN_SPEED, MAX_SPEED),
        preservePitch = prefs.getBoolean("preservePitch", true),
        crossfade = prefs.getBoolean("crossfade", false),
        crossfadeSeconds = prefs.getInt("crossfadeSeconds", 5),
        gapless = prefs.getBoolean("gapless", true),
        replayGain = ReplayGainMode.entries.firstOrNull { it.key == prefs.getString("replayGain", null) } ?: ReplayGainMode.Track,
        preamp = prefs.getFloat("preamp", 3f),
    )

    fun update(change: (PlaybackConfig) -> PlaybackConfig) {
        val c = change(_state.value)
        _state.value = c
        prefs.edit()
            .putFloat("speed", c.speed)
            .putBoolean("preservePitch", c.preservePitch)
            .putBoolean("crossfade", c.crossfade)
            .putInt("crossfadeSeconds", c.crossfadeSeconds)
            .putBoolean("gapless", c.gapless)
            .putString("replayGain", c.replayGain.key)
            .putFloat("preamp", c.preamp)
            .apply()
    }

    companion object {
        const val MIN_SPEED = 0.25f
        const val MAX_SPEED = 4f
        val CROSSFADE_OPTIONS = listOf(1, 2, 3, 4, 5, 6, 8, 10, 12)

        @Volatile private var instance: PlaybackSettings? = null

        fun get(context: Context): PlaybackSettings =
            instance ?: synchronized(this) { instance ?: PlaybackSettings(context.applicationContext).also { instance = it } }

        fun speedLabel(s: Float): String {
            val r = Math.round(s * 100) / 100f
            return (if (r == r.toInt().toFloat()) r.toInt().toString() else r.toString().trimEnd('0')) + "x"
        }
    }
}

object SleepTimer {
    const val FADE_MS = 20_000L
    val PRESETS = listOf(15 to "15 min", 30 to "30 min", 45 to "45 min", 60 to "1 hour", 90 to "1.5 hours", 120 to "2 hours")

    data class State(val endsAt: Long? = null, val atTrackEnd: Boolean = false) {
        val active get() = endsAt != null || atTrackEnd
        fun remainingMs(now: Long = SystemClock.elapsedRealtime()) = endsAt?.let { (it - now).coerceAtLeast(0) } ?: 0
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun set(minutes: Int) {
        _state.value = State(endsAt = SystemClock.elapsedRealtime() + minutes * 60_000L)
    }

    fun setTrackEnd() {
        _state.value = State(atTrackEnd = true)
    }

    fun extend(minutes: Int) {
        val e = _state.value.endsAt ?: return set(minutes)
        _state.value = State(endsAt = e + minutes * 60_000L)
    }

    fun cancel() {
        _state.value = State()
    }

    fun consumeTrackEnd(): Boolean {
        if (!_state.value.atTrackEnd) return false
        cancel()
        return true
    }

    fun label(s: State, now: Long = SystemClock.elapsedRealtime()): String? {
        if (s.atTrackEnd) return "END"
        if (s.endsAt == null) return null
        val secs = (s.remainingMs(now) + 999) / 1000
        return if (secs >= 3600) "%d:%02d".format(secs / 3600, (secs % 3600) / 60) else "%d:%02d".format(secs / 60, secs % 60)
    }

    fun minutesLabel(m: Int): String {
        if (m < 60) return "$m minute${if (m == 1) "" else "s"}"
        val h = m / 60
        val r = m % 60
        return if (r == 0) "$h hour${if (h == 1) "" else "s"}" else "${h}h ${r}m"
    }
}

class PlaybackAudio(
    private val context: Context,
    private val player: ExoPlayer,
    private val sources: MediaSource.Factory,
    private val scope: CoroutineScope,
) {
    private val settings = PlaybackSettings.get(context)
    private var config = settings.state.value
    private var gain = 1f
    private var sleepFade = 1f
    private var fadeIn = 1f
    private var fader: ExoPlayer? = null
    private var faderUid: String? = null
    private var faderGain = 1f
    private var fading = false
    private var selfSeek = false
    private var fadeJob: Job? = null
    private var gapJob: Job? = null
    private val jobs = ArrayList<Job>()

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (!selfSeek) finishFade()
            selfSeek = false
            dropFader()
            refreshGain()
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_READY) refreshGain()
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK && !selfSeek) {
                finishFade()
                dropFader()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            gapJob?.cancel()
            if (!playWhenReady) finishFade()
            if (playWhenReady || reason != Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) return
            if (SleepTimer.consumeTrackEnd()) {
                if (player.hasNextMediaItem()) player.seekToNextMediaItem()
            } else if (!config.gapless) {
                gapJob = scope.launch {
                    delay(GAP_MS)
                    player.play()
                }
            }
        }
    }

    init {
        player.addListener(listener)
        jobs += scope.launch {
            settings.state.collect {
                config = it
                apply()
            }
        }
        jobs += scope.launch { SleepTimer.state.collectLatest(::runSleep) }
        jobs += scope.launch {
            while (isActive) {
                tick()
                delay(if (faderUid != null) 20 else 250)
            }
        }
    }

    private fun apply() {
        val c = config
        val params = PlaybackParameters(c.speed, if (c.preservePitch) 1f else c.speed)
        if (player.playbackParameters != params) player.playbackParameters = params
        fader?.playbackParameters = params
        player.pauseAtEndOfMediaItems = SleepTimer.state.value.atTrackEnd || !c.gapless
        if (!c.crossfade) {
            finishFade()
            dropFader()
        }
        refreshGain()
    }

    private suspend fun runSleep(s: SleepTimer.State) {
        player.pauseAtEndOfMediaItems = s.atTrackEnd || !config.gapless
        if (s.atTrackEnd) {
            finishFade()
            dropFader()
        }
        val end = s.endsAt
        if (end == null) {
            sleepFade = 1f
            applyVolume()
            return
        }
        while (true) {
            val left = end - SystemClock.elapsedRealtime()
            sleepFade = if (left < SleepTimer.FADE_MS) left.coerceAtLeast(0) / SleepTimer.FADE_MS.toFloat() else 1f
            applyVolume()
            if (left <= 0) {
                player.pause()
                SleepTimer.cancel()
                return
            }
            delay(100)
        }
    }

    private fun refreshGain() {
        val id = player.currentMediaItem?.mediaId
        gain = if (id == null || config.replayGain == ReplayGainMode.Off) 1f else runCatching {
            replayGainScale(replayGainInfo(id), config.replayGain.key, config.preamp.toDouble()).toFloat()
        }.getOrDefault(1f)
        applyVolume()
    }

    private fun applyVolume() {
        player.volume = (gain * sleepFade * fadeIn).coerceIn(0f, 1f)
    }

    private fun tick() {
        if (fading) return
        val c = config
        val item = player.currentMediaItem
        val dur = player.duration
        if (!c.crossfade || item == null || !player.isPlaying || SleepTimer.state.value.atTrackEnd ||
            player.repeatMode == Player.REPEAT_MODE_ONE || !player.hasNextMediaItem() || dur == C.TIME_UNSET
        ) return dropFader()
        val fadeMs = (c.crossfadeSeconds * 1000L * c.speed).toLong()
        if (dur < fadeMs * 2) return dropFader()
        val start = dur - fadeMs
        val pos = player.currentPosition
        val f = fader
        when {
            pos < start - PREWARM_MS -> dropFader()
            pos < start -> if (faderUid != item.uid) prewarm(item, start)
            f != null && faderUid == item.uid && f.playbackState == Player.STATE_READY && pos - start < 400 -> begin(f, fadeMs / c.speed)
            else -> dropFader()
        }
    }

    private fun prewarm(item: MediaItem, at: Long) {
        dropFader()
        val f = ExoPlayer.Builder(context, DspRenderersFactory(context))
            .setMediaSourceFactory(sources)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), false)
            .build()
        f.playbackParameters = player.playbackParameters
        f.volume = 0f
        f.setMediaItem(item, at)
        f.prepare()
        fader = f
        faderUid = item.uid
    }

    private fun begin(f: ExoPlayer, durationMs: Float) {
        fading = true
        faderGain = gain * sleepFade
        f.volume = faderGain
        f.play()
        fadeIn = 0f
        applyVolume()
        selfSeek = true
        player.seekToNextMediaItem()
        val started = SystemClock.elapsedRealtime()
        fadeJob = scope.launch {
            while (isActive) {
                val t = ((SystemClock.elapsedRealtime() - started) / durationMs).coerceIn(0f, 1f)
                fadeIn = sin(t * PI / 2).toFloat()
                f.volume = (faderGain * sleepFade * cos(t * PI / 2)).toFloat().coerceIn(0f, 1f)
                applyVolume()
                if (t >= 1f) break
                delay(30)
            }
            finishFade()
        }
    }

    private fun finishFade() {
        selfSeek = false
        if (!fading) return
        fading = false
        fadeJob?.cancel()
        fadeJob = null
        fadeIn = 1f
        releaseFader()
        applyVolume()
    }

    private fun dropFader() {
        if (fading) return
        releaseFader()
    }

    private fun releaseFader() {
        fader?.release()
        fader = null
        faderUid = null
    }

    fun release() {
        jobs.forEach { it.cancel() }
        gapJob?.cancel()
        fading = false
        fadeJob?.cancel()
        releaseFader()
        player.removeListener(listener)
    }

    private companion object {
        const val PREWARM_MS = 5_000L
        const val GAP_MS = 400L
    }
}
