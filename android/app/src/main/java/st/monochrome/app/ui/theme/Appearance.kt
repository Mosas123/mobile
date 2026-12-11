package st.monochrome.app.ui.theme

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import st.monochrome.core.AccentOption
import st.monochrome.core.ThemeOption
import st.monochrome.core.accentOptions
import st.monochrome.core.ThemePalette
import st.monochrome.core.themeOptions
import st.monochrome.core.themePalette

class MonoColors(p: ThemePalette) {
    val light = p.light
    val black = p.background.color()
    val surface = p.surface.color()
    val raised = p.raised.color()
    val elevated = p.elevated.color()
    val line = p.line.color()
    val text = p.text.color()
    val muted = p.muted.color()
    val faint = p.faint.color()
    val accent = p.accent.color()
    val onText = p.onText.color()
    val error = p.error.color()
}

fun UInt.color() = Color(0xFF000000.toInt() or toInt())

object Appearance {
    val FONT_SCALES = 0.85f..1.3f

    private var prefs: SharedPreferences? = null
    val themes: List<ThemeOption> by lazy { themeOptions() }
    val accents: List<AccentOption> by lazy { accentOptions() }

    var theme by mutableStateOf("monochrome")
        private set
    var accent by mutableStateOf("")
        private set
    var dynamicColors by mutableStateOf(true)
        private set
    var fontScale by mutableFloatStateOf(1f)
        private set
    var squareCover by mutableStateOf(false)
        private set
    var systemDark by mutableStateOf(true)
        private set
    var colors by mutableStateOf(MonoColors(themePalette("monochrome", true, "")))
        private set

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
        prefs = p
        theme = p.getString("theme", "monochrome") ?: "monochrome"
        accent = p.getString("accent", "") ?: ""
        dynamicColors = p.getBoolean("dynamic_colors", true)
        fontScale = p.getFloat("font_scale", 1f).coerceIn(FONT_SCALES)
        squareCover = p.getBoolean("square_cover", false)
        resolve()
    }

    fun updateTheme(id: String) {
        theme = id
        prefs?.edit()?.putString("theme", id)?.apply()
        resolve()
    }

    fun updateAccent(value: String) {
        accent = value
        prefs?.edit()?.putString("accent", value)?.apply()
        if (value.isNotEmpty()) updateDynamicColors(false)
        resolve()
    }

    fun themeAccent() = themePalette(theme, systemDark, "").accent.color()

    fun updateDynamicColors(on: Boolean) {
        dynamicColors = on
        prefs?.edit()?.putBoolean("dynamic_colors", on)?.apply()
    }

    fun updateFontScale(scale: Float) {
        fontScale = scale.coerceIn(FONT_SCALES)
        prefs?.edit()?.putFloat("font_scale", fontScale)?.apply()
    }

    fun updateSquareCover(on: Boolean) {
        squareCover = on
        prefs?.edit()?.putBoolean("square_cover", on)?.apply()
    }

    fun updateSystemDark(dark: Boolean) {
        if (dark == systemDark) return
        systemDark = dark
        if (theme == "system") resolve()
    }

    private fun resolve() {
        colors = MonoColors(themePalette(theme, systemDark, accent))
    }
}
