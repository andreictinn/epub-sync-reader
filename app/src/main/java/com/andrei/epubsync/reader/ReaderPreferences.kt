package com.andrei.epubsync.reader

import android.content.Context
import androidx.compose.ui.graphics.Color
import kotlinx.serialization.Serializable

enum class ReaderTheme(
    val label: String,
    val surfaceColor: Color,
    val contentColor: Color,
    val chromeBgColor: Color,
    val chromeFgColor: Color,
    val isDarkChrome: Boolean,
    val bgArgbInt: Int,
    val fgArgbInt: Int
) {
    LIGHT(
        label = "Light",
        surfaceColor = Color(0xFFFAFAFA),
        contentColor = Color(0xFF1A1A1A),
        chromeBgColor = Color(0xFFF2F2F4),
        chromeFgColor = Color(0xFF1A1A1A),
        isDarkChrome = false,
        bgArgbInt = 0xFFFAFAFA.toInt(),
        fgArgbInt = 0xFF1A1A1A.toInt()
    ),
    SEPIA(
        label = "Sepia",
        surfaceColor = Color(0xFFF4ECD8),
        contentColor = Color(0xFF3B2F2F),
        chromeBgColor = Color(0xFFEADFC6),
        chromeFgColor = Color(0xFF3B2F2F),
        isDarkChrome = false,
        bgArgbInt = 0xFFF4ECD8.toInt(),
        fgArgbInt = 0xFF3B2F2F.toInt()
    ),
    DARK(
        label = "Night",
        surfaceColor = Color(0xFF121212),
        contentColor = Color(0xFFE0E0E0),
        chromeBgColor = Color(0xFF1E1E22),
        chromeFgColor = Color(0xFFE5E5EA),
        isDarkChrome = true,
        bgArgbInt = 0xFF121212.toInt(),
        fgArgbInt = 0xFFE0E0E0.toInt()
    )
}

enum class ReadingLayoutMode(val label: String) {
    SCROLL("Scroll"),
    PAGINATED("Paged")
}

enum class ReaderFontChoice(
    val label: String,
    val cssFamilyName: String?
) {
    LITERATA("Literata", "Literata"),
    ATKINSON("Atkinson", "Atkinson Hyperlegible"),
    SERIF("Serif", "serif"),
    SANS("Roboto Sans", "sans-serif"),
    PUBLISHER("Book Default", null)
}

@Serializable
data class ReaderPrefsState(
    val theme: ReaderTheme = ReaderTheme.LIGHT,
    val layoutMode: ReadingLayoutMode = ReadingLayoutMode.SCROLL,
    val fontChoice: ReaderFontChoice = ReaderFontChoice.LITERATA,
    val fontSize: Double = 1.0,
    val keepScreenOn: Boolean = true,
    val customBrightness: Float = -1f
)

class ReaderPrefsStore(context: Context) {
    private val prefs = context.getSharedPreferences("reader_prefs", Context.MODE_PRIVATE)

    fun load(): ReaderPrefsState {
        val themeName = prefs.getString("theme", ReaderTheme.LIGHT.name) ?: ReaderTheme.LIGHT.name
        val modeName = prefs.getString("layout_mode", ReadingLayoutMode.SCROLL.name)
            ?: ReadingLayoutMode.SCROLL.name
        val fontName = prefs.getString("font_choice", ReaderFontChoice.LITERATA.name)
            ?: ReaderFontChoice.LITERATA.name
        val fontSize = prefs.getFloat("font_size", 1.0f).toDouble().coerceIn(0.75, 2.0)
        val keepAwake = prefs.getBoolean("keep_screen_on", true)
        val brightness = prefs.getFloat("custom_brightness", -1f)

        return ReaderPrefsState(
            theme = runCatching { ReaderTheme.valueOf(themeName) }.getOrDefault(ReaderTheme.LIGHT),
            layoutMode = runCatching { ReadingLayoutMode.valueOf(modeName) }
                .getOrDefault(ReadingLayoutMode.SCROLL),
            fontChoice = runCatching { ReaderFontChoice.valueOf(fontName) }
                .getOrDefault(ReaderFontChoice.LITERATA),
            fontSize = fontSize,
            keepScreenOn = keepAwake,
            customBrightness = if (brightness < 0f) -1f else brightness.coerceIn(0.04f, 1.0f)
        )
    }

    fun save(state: ReaderPrefsState) {
        prefs.edit()
            .putString("theme", state.theme.name)
            .putString("layout_mode", state.layoutMode.name)
            .putString("font_choice", state.fontChoice.name)
            .putFloat("font_size", state.fontSize.toFloat())
            .putBoolean("keep_screen_on", state.keepScreenOn)
            .putFloat("custom_brightness", state.customBrightness)
            .apply()
    }
}
