package com.andrei.epubsync.reader

import android.content.Context
import androidx.compose.ui.graphics.Color
import kotlinx.serialization.Serializable

enum class ReaderTheme(
    val label: String,
    val surfaceColor: Color,
    val contentColor: Color,
    val bgArgbInt: Int,
    val fgArgbInt: Int
) {
    LIGHT(
        label = "Light",
        surfaceColor = Color(0xFFFAFAFA),
        contentColor = Color(0xFF1A1A1A),
        bgArgbInt = 0xFFFAFAFA.toInt(),
        fgArgbInt = 0xFF1A1A1A.toInt()
    ),
    SEPIA(
        label = "Sepia",
        surfaceColor = Color(0xFFF4ECD8),
        contentColor = Color(0xFF3B2F2F),
        bgArgbInt = 0xFFF4ECD8.toInt(),
        fgArgbInt = 0xFF3B2F2F.toInt()
    ),
    DARK(
        label = "Night",
        surfaceColor = Color(0xFF121212),
        contentColor = Color(0xFFE0E0E0),
        bgArgbInt = 0xFF121212.toInt(),
        fgArgbInt = 0xFFE0E0E0.toInt()
    )
}

enum class ReadingLayoutMode(val label: String) {
    PAGINATED("Paged"),
    SCROLL("Scroll")
}

@Serializable
data class ReaderPrefsState(
    val theme: ReaderTheme = ReaderTheme.LIGHT,
    val layoutMode: ReadingLayoutMode = ReadingLayoutMode.PAGINATED,
    val fontSize: Double = 1.0
)

class ReaderPrefsStore(context: Context) {
    private val prefs = context.getSharedPreferences("reader_prefs", Context.MODE_PRIVATE)

    fun load(): ReaderPrefsState {
        val themeName = prefs.getString("theme", ReaderTheme.LIGHT.name) ?: ReaderTheme.LIGHT.name
        val modeName = prefs.getString("layout_mode", ReadingLayoutMode.PAGINATED.name)
            ?: ReadingLayoutMode.PAGINATED.name
        val fontSize = prefs.getFloat("font_size", 1.0f).toDouble().coerceIn(0.75, 2.0)

        return ReaderPrefsState(
            theme = runCatching { ReaderTheme.valueOf(themeName) }.getOrDefault(ReaderTheme.LIGHT),
            layoutMode = runCatching { ReadingLayoutMode.valueOf(modeName) }
                .getOrDefault(ReadingLayoutMode.PAGINATED),
            fontSize = fontSize
        )
    }

    fun save(state: ReaderPrefsState) {
        prefs.edit()
            .putString("theme", state.theme.name)
            .putString("layout_mode", state.layoutMode.name)
            .putFloat("font_size", state.fontSize.toFloat())
            .apply()
    }
}
