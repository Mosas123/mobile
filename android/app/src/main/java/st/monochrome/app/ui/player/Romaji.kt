package st.monochrome.app.ui.player

import android.icu.text.Transliterator
import android.os.Build
import java.text.Normalizer

internal object Romaji {
    val available = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    private val latin: Any? by lazy { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Transliterator.getInstance("Any-Latin; Latin-ASCII") else null }

    fun hasJapanese(s: String): Boolean = s.any { c ->
        when (c.code) {
            in 0x3040..0x30FF, in 0x31F0..0x31FF, in 0x3400..0x4DBF, in 0x4E00..0x9FFF, in 0xF900..0xFAFF, in 0xFF66..0xFF9F, in 0x2E80..0x2FDF -> true
            else -> false
        }
    }

    fun convert(s: String): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !hasJapanese(s)) return s
        val t = latin as? Transliterator ?: return s
        return t.transliterate(Normalizer.normalize(s, Normalizer.Form.NFKC)).replace(Regex("\\s+"), " ").trim()
    }
}
