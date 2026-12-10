package st.monochrome.app.ui.components

import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import st.monochrome.app.ui.theme.Mono

@Composable
fun monoSwitchColors(): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = Mono.OnText,
    checkedTrackColor = Mono.Text,
    checkedBorderColor = Mono.Text,
    uncheckedThumbColor = Mono.Text.copy(alpha = 0.72f),
    uncheckedTrackColor = Mono.Text.copy(alpha = 0.08f),
    uncheckedBorderColor = Mono.Text.copy(alpha = 0.38f),
)
