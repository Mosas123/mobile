package st.monochrome.app.ui.components

import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

@Composable
fun monoSwitchColors(): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = Color.Black,
    checkedTrackColor = Color.White,
    checkedBorderColor = Color.White,
    uncheckedThumbColor = Color.White.copy(alpha = 0.72f),
    uncheckedTrackColor = Color.White.copy(alpha = 0.08f),
    uncheckedBorderColor = Color.White.copy(alpha = 0.38f),
)
