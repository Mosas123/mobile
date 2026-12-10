package st.monochrome.app.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke

private val PauseL = floatArrayOf(0.25f, 0.2f, 0.42f, 0.2f, 0.42f, 0.8f, 0.25f, 0.8f)
private val PauseR = floatArrayOf(0.58f, 0.2f, 0.75f, 0.2f, 0.75f, 0.8f, 0.58f, 0.8f)
private val PlayL = floatArrayOf(0.3f, 0.18f, 0.57f, 0.335f, 0.57f, 0.665f, 0.3f, 0.82f)
private val PlayR = floatArrayOf(0.57f, 0.335f, 0.84f, 0.5f, 0.84f, 0.5f, 0.57f, 0.665f)

@Composable
fun PlayPauseIcon(playing: Boolean, color: Color, modifier: Modifier = Modifier) {
    val t = animateFloatAsState(if (playing) 1f else 0f, spring(dampingRatio = 0.72f, stiffness = 380f), label = "pp")
    val path = remember { Path() }
    Canvas(modifier) {
        val p = t.value
        val w = size.width
        val h = size.height
        val round = Stroke(width = w * 0.07f, join = StrokeJoin.Round)
        fun quad(a: FloatArray, b: FloatArray) {
            path.reset()
            for (i in 0 until 4) {
                val x = (a[i * 2] + (b[i * 2] - a[i * 2]) * p) * w
                val y = (a[i * 2 + 1] + (b[i * 2 + 1] - a[i * 2 + 1]) * p) * h
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path, color)
            drawPath(path, color, style = round)
        }
        quad(PlayL, PauseL)
        quad(PlayR, PauseR)
    }
}
