package st.monochrome.app.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import st.monochrome.app.data.LyricLine
import st.monochrome.app.data.LyricWord
import st.monochrome.app.data.Lyrics
import st.monochrome.app.data.Track
import st.monochrome.app.ui.LocalMono
import st.monochrome.app.ui.components.Loadable
import st.monochrome.app.ui.components.LoadingState
import st.monochrome.app.ui.components.MessageState
import kotlin.math.abs

private val Dim = Color.White.copy(alpha = 0.34f)
private const val GAP_MS = 5500L

private sealed interface Entry {
    val start: Long
    val end: Long

    data class Line(val index: Int, val line: LyricLine, override val start: Long, override val end: Long) : Entry
    data class Gap(override val start: Long, override val end: Long) : Entry
}

@Composable
fun LyricsPanel(track: Track, modifier: Modifier = Modifier) {
    val mono = LocalMono.current
    val lyrics by produceState(mono.container.lyrics.peek(track)?.let { Loadable.Ready(it) } ?: Loadable.Loading, track.id) {
        if (value !is Loadable.Ready) value = Loadable.Ready(mono.container.lyrics.get(track))
    }
    Box(modifier.fillMaxSize()) {
        when (val l = lyrics) {
            Loadable.Loading -> LoadingState()
            is Loadable.Failed -> {}
            is Loadable.Ready -> {
                val v = l.value
                when {
                    v.synced != null -> SyncedLyrics(track.id, v.synced)
                    v.plain != null -> Text(
                        v.plain,
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold, lineHeight = 36.sp),
                        color = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 24.dp),
                    )
                    v.instrumental -> MessageState("Instrumental", "Sit back and enjoy.", icon = Icons.Rounded.Lyrics)
                    else -> MessageState("No lyrics for this song", "lrc.red doesn't have this one yet.", icon = Icons.Rounded.Lyrics)
                }
            }
        }
    }
}

private fun buildEntries(lines: List<LyricLine>): List<Entry> {
    val out = ArrayList<Entry>()
    lines.firstOrNull()?.let { if (it.timeMs >= GAP_MS) out.add(Entry.Gap(0, it.timeMs)) }
    lines.forEachIndexed { i, line ->
        val next = lines.getOrNull(i + 1)?.timeMs ?: Long.MAX_VALUE
        val end = if (line.endMs > line.timeMs) line.endMs else next
        out.add(Entry.Line(i, line, line.timeMs, end))
        if (line.endMs > 0 && next != Long.MAX_VALUE && next - line.endMs >= GAP_MS) out.add(Entry.Gap(line.endMs, next))
    }
    return out
}

@Composable
private fun rememberSmoothPosition(): MutableLongState {
    val mono = LocalMono.current
    val state by mono.player.state.collectAsStateWithLifecycle()
    val pos = remember { mutableLongStateOf(mono.player.positionNow()) }
    LaunchedEffect(state.isPlaying) {
        pos.longValue = mono.player.positionNow()
        if (!state.isPlaying) return@LaunchedEffect
        while (true) withFrameMillis { pos.longValue = mono.player.positionNow() }
    }
    val coarse by mono.player.position.collectAsStateWithLifecycle(pos.longValue)
    LaunchedEffect(coarse) { if (!state.isPlaying) pos.longValue = coarse }
    return pos
}

@Composable
private fun SyncedLyrics(key: String, lines: List<LyricLine>) {
    val mono = LocalMono.current
    val entries = remember(lines) { buildEntries(lines) }
    val smooth = rememberSmoothPosition()
    val active by remember(entries) {
        derivedStateOf {
            val p = smooth.longValue + 120
            var a = -1
            for (i in entries.indices) {
                val e = entries[i]
                if (e.start <= p) {
                    if (e is Entry.Gap && p >= e.end) continue
                    a = i
                } else break
            }
            a
        }
    }
    val listState = rememberLazyListState()
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    var lastDrag by remember { mutableLongStateOf(0L) }
    var settled by remember(key) { mutableStateOf(false) }
    val density = LocalDensity.current
    val wordSynced = remember(lines) { lines.any { it.words.isNotEmpty() } }

    LaunchedEffect(dragged) { if (dragged) lastDrag = System.currentTimeMillis() }
    LaunchedEffect(active, dragged) {
        if (active < 0 || dragged || System.currentTimeMillis() - lastDrag < 3000) return@LaunchedEffect
        val anchor = (listState.layoutInfo.viewportSize.height * 0.24f).toInt()
        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == active }
        when {
            !settled -> {
                listState.scrollToItem(active, -anchor)
                settled = true
            }
            item != null -> listState.animateScrollBy(
                (item.offset - anchor).toFloat(),
                spring(dampingRatio = 1f, stiffness = 90f),
            )
            else -> listState.animateScrollToItem(active, -anchor)
        }
    }

    val userScrolling = dragged || System.currentTimeMillis() - lastDrag < 3000
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 24.dp, bottom = with(density) { 360.dp }),
    ) {
        itemsIndexed(entries, key = { i, e -> "$i-${e.start}" }) { i, entry ->
            val distance = if (active < 0) i + 1 else abs(i - active)
            when (entry) {
                is Entry.Gap -> GapDots(entry, i == active, smooth)
                is Entry.Line -> LineItem(
                    entry,
                    isActive = i == active,
                    distance = if (userScrolling) 0 else distance,
                    wordSynced = wordSynced,
                    smooth = smooth,
                    onClick = { mono.player.seekTo(entry.start) },
                )
            }
        }
        item {
            Text(
                "Lyrics from lrc.red",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.4f),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 28.dp),
            )
        }
    }
}

private val LineStyle = TextStyle(fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp)
private val BgStyle = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)

@Composable
private fun LineItem(
    entry: Entry.Line,
    isActive: Boolean,
    distance: Int,
    wordSynced: Boolean,
    smooth: MutableLongState,
    onClick: () -> Unit,
) {
    val line = entry.line
    val scale = animateFloatAsState(if (isActive) 1f else 0.95f, spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow), label = "s")
    val fade = animateFloatAsState(if (isActive || distance == 0) 1f else (0.75f - distance.coerceAtMost(4) * 0.1f), tween(450), label = "f")
    val lit = animateFloatAsState(if (isActive) 1f else 0f, tween(if (isActive) 120 else 600), label = "l")
    val align = if (line.alignEnd) Alignment.End else Alignment.Start
    val showLit = isActive || lit.value > 0f
    Column(
        Modifier.fillMaxWidth()
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                alpha = fade.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
                transformOrigin = TransformOrigin(if (line.alignEnd) 1f else 0f, 0.5f)
            }
            .clip(RoundedCornerShape(14.dp))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalAlignment = align,
    ) {
        if (line.words.isNotEmpty()) {
            Words(line.words, LineStyle, line.alignEnd, showLit, { lit.value }, smooth)
        } else if (line.text.isNotBlank()) {
            val color by animateColorAsState(if (isActive) Color.White else if (wordSynced) Dim else Color.White.copy(alpha = 0.4f), tween(400), label = "c")
            Text(line.text, style = LineStyle, color = color)
        }
        if (line.background.isNotEmpty()) {
            Box(Modifier.padding(top = 6.dp)) { Words(line.background, BgStyle, line.alignEnd, showLit, { lit.value * 0.85f }, smooth) }
        }
    }
}

private fun groups(words: List<LyricWord>): List<List<LyricWord>> {
    val out = ArrayList<MutableList<LyricWord>>()
    var cur = ArrayList<LyricWord>()
    for (w in words) {
        cur.add(w)
        if (w.text.endsWith(" ")) {
            out.add(cur)
            cur = ArrayList()
        }
    }
    if (cur.isNotEmpty()) out.add(cur)
    return out
}

@Composable
private fun Words(words: List<LyricWord>, style: TextStyle, end: Boolean, showLit: Boolean, lit: () -> Float, smooth: MutableLongState) {
    val grouped = remember(words) { groups(words) }
    FlowRow(horizontalArrangement = if (end) Arrangement.End else Arrangement.Start) {
        grouped.forEach { group ->
            Row {
                group.forEach { w -> if (showLit) LitWord(w, style, lit, smooth) else Text(w.text, style = style, color = Dim) }
            }
        }
    }
}

@Composable
private fun LitWord(word: LyricWord, style: TextStyle, lit: () -> Float, smooth: MutableLongState) {
    val edge = with(LocalDensity.current) { 22.dp.toPx() }
    val lift = with(LocalDensity.current) { 2.5.dp.toPx() }
    val span = (word.endMs - word.startMs).coerceAtLeast(1)
    fun progress(): Float = ((smooth.longValue - word.startMs).toFloat() / span).coerceIn(0f, 1f)
    Box(Modifier.graphicsLayer { translationY = -lift * progress() * lit() }) {
        Text(word.text, style = style, color = Dim)
        Text(
            word.text,
            style = style,
            color = Color.White,
            modifier = Modifier
                .graphicsLayer {
                    alpha = lit()
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    val p = progress()
                    if (p <= 0f) return@drawWithContent
                    if (p >= 1f) {
                        drawContent()
                        return@drawWithContent
                    }
                    drawContent()
                    val x = (size.width + edge) * p
                    drawRect(
                        Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = x - edge, endX = x),
                        blendMode = BlendMode.DstIn,
                    )
                },
        )
    }
}

@Composable
private fun GapDots(gap: Entry.Gap, active: Boolean, smooth: MutableLongState) {
    AnimatedVisibility(
        active,
        enter = fadeIn(tween(300)) + expandVertically(tween(350)),
        exit = fadeOut(tween(250)) + shrinkVertically(tween(350)),
    ) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val span = (gap.end - gap.start).coerceAtLeast(1).toFloat()
            repeat(3) { i ->
                Box(
                    Modifier.size(14.dp)
                        .graphicsLayer {
                            val p = ((smooth.longValue - gap.start) / span).coerceIn(0f, 1f)
                            val local = ((p * 3f) - i).coerceIn(0f, 1f)
                            val breathe = 1f + 0.12f * kotlin.math.sin(smooth.longValue / 260.0).toFloat()
                            alpha = 0.3f + 0.7f * local
                            scaleX = breathe * (0.85f + 0.15f * local)
                            scaleY = scaleX
                        }
                        .clip(CircleShape)
                        .background(Color.White),
                )
            }
        }
    }
}
