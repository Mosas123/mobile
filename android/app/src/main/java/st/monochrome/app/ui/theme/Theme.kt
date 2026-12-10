package st.monochrome.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object Mono {
    val Black = Color(0xFF000000)
    val Surface = Color(0xFF0C0C0C)
    val Raised = Color(0xFF151515)
    val Elevated = Color(0xFF1E1E1E)
    val Line = Color(0xFF262626)
    val Text = Color(0xFFF5F5F5)
    val Muted = Color(0xFF9B9B9B)
    val Faint = Color(0xFF5E5E5E)
    val DefaultAccent = Color(0xFFBDBDBD)
}

val LocalAccent = staticCompositionLocalOf { Mono.DefaultAccent }

private val scheme = darkColorScheme(
    primary = Mono.Text,
    onPrimary = Mono.Black,
    secondary = Mono.Muted,
    onSecondary = Mono.Black,
    background = Mono.Black,
    onBackground = Mono.Text,
    surface = Mono.Surface,
    onSurface = Mono.Text,
    surfaceVariant = Mono.Raised,
    onSurfaceVariant = Mono.Muted,
    surfaceContainerLowest = Mono.Black,
    surfaceContainerLow = Mono.Surface,
    surfaceContainer = Mono.Raised,
    surfaceContainerHigh = Mono.Elevated,
    surfaceContainerHighest = Color(0xFF262626),
    outline = Mono.Line,
    outlineVariant = Mono.Line,
    secondaryContainer = Mono.Elevated,
    onSecondaryContainer = Mono.Text,
    error = Color(0xFFFF6B6B),
)

private fun style(size: Int, weight: FontWeight, tracking: Double = 0.0, line: Int = (size * 1.3).toInt()) = TextStyle(
    fontSize = size.sp,
    fontWeight = weight,
    letterSpacing = tracking.sp,
    lineHeight = line.sp,
)

private val type = Typography(
    displayLarge = style(44, FontWeight.Black, -1.6, 46),
    displayMedium = style(36, FontWeight.Black, -1.2, 40),
    headlineLarge = style(30, FontWeight.Bold, -0.9, 34),
    headlineMedium = style(26, FontWeight.Bold, -0.7, 30),
    headlineSmall = style(22, FontWeight.Bold, -0.5, 26),
    titleLarge = style(20, FontWeight.Bold, -0.4, 24),
    titleMedium = style(16, FontWeight.SemiBold, -0.15, 21),
    titleSmall = style(14, FontWeight.SemiBold, -0.1, 18),
    bodyLarge = style(16, FontWeight.Normal, -0.1, 22),
    bodyMedium = style(14, FontWeight.Normal, 0.0, 19),
    bodySmall = style(12, FontWeight.Normal, 0.1, 16),
    labelLarge = style(14, FontWeight.SemiBold, 0.0, 18),
    labelMedium = style(12, FontWeight.SemiBold, 0.2, 16),
    labelSmall = style(10, FontWeight.Bold, 0.8, 14),
)

@Composable
fun MonoTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = type) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides Mono.Text,
            content = content,
        )
    }
}
