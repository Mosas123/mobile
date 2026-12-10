package st.monochrome.app.ui.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import st.monochrome.app.ui.components.formatDuration
import st.monochrome.app.ui.theme.Mono

@Composable
fun SeekBar(position: Long, buffered: Long, duration: Long, onSeek: (Long) -> Unit, modifier: Modifier = Modifier, center: @Composable () -> Unit = {}) {
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val fraction = if (dragging) dragFraction else if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val bufferedFraction = if (duration > 0) (buffered.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val trackHeight by animateDpAsState(if (dragging) 7.dp else 4.dp, label = "track")
    val thumb by animateDpAsState(if (dragging) 9.dp else 6.dp, label = "thumb")

    Column(modifier) {
        Canvas(
            Modifier.fillMaxWidth().height(28.dp)
                .pointerInput(duration) {
                    detectTapGestures { o ->
                        if (duration > 0) onSeek(((o.x / size.width).coerceIn(0f, 1f) * duration).toLong())
                    }
                }
                .pointerInput(duration) {
                    detectHorizontalDragGestures(
                        onDragStart = { o ->
                            dragging = true
                            dragFraction = (o.x / size.width).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            if (duration > 0) onSeek((dragFraction * duration).toLong())
                            dragging = false
                        },
                        onDragCancel = { dragging = false },
                    ) { change, _ ->
                        change.consume()
                        dragFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                    }
                },
        ) {
            val h = trackHeight.toPx()
            val y = size.height / 2
            val r = CornerRadius(h / 2, h / 2)
            drawRoundRect(Color.White.copy(alpha = 0.18f), Offset(0f, y - h / 2), Size(size.width, h), r)
            drawRoundRect(Color.White.copy(alpha = 0.28f), Offset(0f, y - h / 2), Size(size.width * bufferedFraction, h), r)
            drawRoundRect(Color.White, Offset(0f, y - h / 2), Size(size.width * fraction, h), r)
            drawCircle(Color.White, thumb.toPx(), Offset(size.width * fraction, y))
        }
        Row(Modifier.fillMaxWidth()) {
            Text(
                formatDuration(if (dragging) (dragFraction * duration).toLong() else position),
                style = MaterialTheme.typography.labelMedium,
                color = Mono.Muted,
            )
            Spacer(Modifier.weight(1f))
            center()
            Spacer(Modifier.weight(1f))
            Text("-" + formatDuration((duration - if (dragging) (dragFraction * duration).toLong() else position).coerceAtLeast(0)), style = MaterialTheme.typography.labelMedium, color = Mono.Muted)
        }
    }
}
