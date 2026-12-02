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
    val fgArgbInt: Int,
    val unlockLevel: Int = 1
) {
    LIGHT(
        label = "Light",
        surfaceColor = Color(0xFFFAFAFA),
        contentColor = Color(0xFF1A1A1A),
        chromeBgColor = Color(0xFFF2F2F4),
        chromeFgColor = Color(0xFF1A1A1A),
        isDarkChrome = false,
        bgArgbInt = 0xFFFAFAFA.toInt(),
        fgArgbInt = 0xFF1A1A1A.toInt(),
        unlockLevel = 1
    ),
    SEPIA(
        label = "Sepia",
        surfaceColor = Color(0xFFF4ECD8),
        contentColor = Color(0xFF3B2F2F),
        chromeBgColor = Color(0xFFEADFC6),
        chromeFgColor = Color(0xFF3B2F2F),
        isDarkChrome = false,
        bgArgbInt = 0xFFF4ECD8.toInt(),
        fgArgbInt = 0xFF3B2F2F.toInt(),
        unlockLevel = 1
    ),
    DARK(
        label = "Night",
        surfaceColor = Color(0xFF121212),
        contentColor = Color(0xFFE0E0E0),
        chromeBgColor = Color(0xFF1E1E22),
        chromeFgColor = Color(0xFFE5E5EA),
        isDarkChrome = true,
        bgArgbInt = 0xFF121212.toInt(),
        fgArgbInt = 0xFFE0E0E0.toInt(),
        unlockLevel = 1
    ),
    PARCHMENT(
        label = "Warm Parchment",
        surfaceColor = Color(0xFFF5EBD6),
        contentColor = Color(0xFF3A2C22),
        chromeBgColor = Color(0xFFE9DBC0),
        chromeFgColor = Color(0xFF3A2C22),
        isDarkChrome = false,
        bgArgbInt = 0xFFF5EBD6.toInt(),
        fgArgbInt = 0xFF3A2C22.toInt(),
        unlockLevel = 3
    ),
    NORDIC_SLATE(
        label = "Nordic Slate",
        surfaceColor = Color(0xFF1C2128),
        contentColor = Color(0xFFD8DEE9),
        chromeBgColor = Color(0xFF252C35),
        chromeFgColor = Color(0xFFE5E9F0),
        isDarkChrome = true,
        bgArgbInt = 0xFF1C2128.toInt(),
        fgArgbInt = 0xFFD8DEE9.toInt(),
        unlockLevel = 6
    ),
    AMOLED_MIDNIGHT(
        label = "AMOLED Midnight",
        surfaceColor = Color(0xFF000000),
        contentColor = Color(0xFFD4D4D8),
        chromeBgColor = Color(0xFF111114),
        chromeFgColor = Color(0xFFE4E4E7),
        isDarkChrome = true,
        bgArgbInt = 0xFF000000.toInt(),
        fgArgbInt = 0xFFD4D4D8.toInt(),
        unlockLevel = 10
    ),
    SHIRE_MOSS(
        label = "Shire Moss",
        surfaceColor = Color(0xFF111C16),
        contentColor = Color(0xFFE6E1D3),
        chromeBgColor = Color(0xFF1A2920),
        chromeFgColor = Color(0xFFEFECE0),
        isDarkChrome = true,
        bgArgbInt = 0xFF111C16.toInt(),
        fgArgbInt = 0xFFE6E1D3.toInt(),
        unlockLevel = 15
    ),
    STORMLIGHT_SAPPHIRE(
        label = "Stormlight Sapphire",
        surfaceColor = Color(0xFF0E1726),
        contentColor = Color(0xFFDCE8F7),
        chromeBgColor = Color(0xFF16243A),
        chromeFgColor = Color(0xFFE8F1FC),
        isDarkChrome = true,
        bgArgbInt = 0xFF0E1726.toInt(),
        fgArgbInt = 0xFFDCE8F7.toInt(),
        unlockLevel = 25
    ),
    CORUSCANT_DUSK(
        label = "Coruscant Dusk",
        surfaceColor = Color(0xFF1A161A),
        contentColor = Color(0xFFEFE0C9),
        chromeBgColor = Color(0xFF262026),
        chromeFgColor = Color(0xFFF5E8D3),
        isDarkChrome = true,
        bgArgbInt = 0xFF1A161A.toInt(),
        fgArgbInt = 0xFFEFE0C9.toInt(),
        unlockLevel = 35
    );

    fun isUnlockedAt(level: Int, gamificationEnabled: Boolean): Boolean =
        !gamificationEnabled || level >= unlockLevel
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

enum class ReaderFooterMode(val label: String) {
    ALL("Page + % + Time"),
    PAGE_ONLY("Page Only"),
    PERCENT_AND_TIME("% + Time");

    fun next(): ReaderFooterMode {
        val list = entries
        return list[(ordinal + 1) % list.size]
    }
}

@Serializable
data class ReaderPrefsState(
    val theme: ReaderTheme = ReaderTheme.LIGHT,
    val layoutMode: ReadingLayoutMode = ReadingLayoutMode.SCROLL,
    val fontChoice: ReaderFontChoice = ReaderFontChoice.LITERATA,
    val fontSize: Double = 1.0,
    val keepScreenOn: Boolean = true,
    val customBrightness: Float = -1f,
    val distractionFreeMode: Boolean = true,
    val footerMode: ReaderFooterMode = ReaderFooterMode.ALL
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
        val distractionFree = prefs.getBoolean("distraction_free_mode", true)
        val footerModeName = prefs.getString("footer_mode", ReaderFooterMode.ALL.name)
            ?: ReaderFooterMode.ALL.name

        return ReaderPrefsState(
            theme = runCatching { ReaderTheme.valueOf(themeName) }.getOrDefault(ReaderTheme.LIGHT),
            layoutMode = runCatching { ReadingLayoutMode.valueOf(modeName) }
                .getOrDefault(ReadingLayoutMode.SCROLL),
            fontChoice = runCatching { ReaderFontChoice.valueOf(fontName) }
                .getOrDefault(ReaderFontChoice.LITERATA),
            fontSize = fontSize,
            keepScreenOn = keepAwake,
            customBrightness = if (brightness < 0f) -1f else brightness.coerceIn(0.04f, 1.0f),
            distractionFreeMode = distractionFree,
            footerMode = runCatching { ReaderFooterMode.valueOf(footerModeName) }
                .getOrDefault(ReaderFooterMode.ALL)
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
            .putBoolean("distraction_free_mode", state.distractionFreeMode)
            .putString("footer_mode", state.footerMode.name)
            .apply()
    }
}
