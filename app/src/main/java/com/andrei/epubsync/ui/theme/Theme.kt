package com.andrei.epubsync.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Deep Emerald Velvet palette — calibrated for Pixel OLED vibrancy (rich emerald + metallic gold)
val ForestDeep = Color(0xFF092A1D)
val ForestEmerald = Color(0xFF095235)
val ForestPine = Color(0xFF0F6342)
val AntiqueGold = Color(0xFFE2C275)
val AntiqueGoldDeep = Color(0xFF9E7722)
val ParchmentCream = Color(0xFFF6F2E8)
val ParchmentInk = Color(0xFF101D17)

// Metallic brushed gold gradients (deep bronze -> warm gold -> champagne specular highlight -> burnished gold)
val MetallicGoldBrush: Brush = Brush.linearGradient(
    colorStops = arrayOf(
        0.00f to Color(0xFF9C721D),
        0.28f to Color(0xFFD8AE4E),
        0.52f to Color(0xFFF9E6A8),
        0.76f to Color(0xFFC99834),
        1.00f to Color(0xFF8C6317)
    ),
    start = Offset(0f, 0f),
    end = Offset(Float.POSITIVE_INFINITY, 0f)
)

val MetallicGoldBorderBrush: Brush = Brush.linearGradient(
    colorStops = arrayOf(
        0.00f to Color(0xFF8F6618),
        0.30f to Color(0xFFDAB152),
        0.50f to Color(0xFFFBEBB6),
        0.75f to Color(0xFFC4922E),
        1.00f to Color(0xFF7D5712)
    )
)

private val BotanicalLightColorScheme = lightColorScheme(
    primary = ForestEmerald,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF0F6342),
    onPrimaryContainer = Color(0xFFF3F8F5),
    secondary = AntiqueGoldDeep,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF4E1AC),
    onSecondaryContainer = Color(0xFF2B1C00),
    tertiary = Color(0xFF146B49),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFCDE5D9),
    onTertiaryContainer = Color(0xFF072418),
    background = ParchmentCream,
    onBackground = ParchmentInk,
    surface = ParchmentCream,
    onSurface = ParchmentInk,
    surfaceVariant = Color(0xFFE2E6DD),
    onSurfaceVariant = Color(0xFF3E5248),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFECE7DA),
    surfaceContainer = Color(0xFFE4DECf),
    surfaceContainerHigh = Color(0xFFDCD5C4),
    surfaceContainerHighest = Color(0xFFD3CBB8),
    outline = Color(0xFF64786D),
    outlineVariant = Color(0xFFC7C4B6),
    error = Color(0xFFA63A32),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFCDAD5),
    onErrorContainer = Color(0xFF410E0B)
)

private val BotanicalDarkColorScheme = darkColorScheme(
    primary = Color(0xFF21855C),
    onPrimary = Color(0xFFF4FAF7),
    primaryContainer = Color(0xFF134A34),
    onPrimaryContainer = Color(0xFFDCF2E7),
    secondary = Color(0xFFE2C275),
    onSecondary = Color(0xFF241800),
    secondaryContainer = Color(0xFF42310E),
    onSecondaryContainer = Color(0xFFF8E7B4),
    tertiary = Color(0xFF2B9469),
    onTertiary = Color(0xFFF4FAF7),
    tertiaryContainer = Color(0xFF144F37),
    onTertiaryContainer = Color(0xFFD4F0E3),
    background = Color(0xFF071F16),
    onBackground = Color(0xFFEAF2EE),
    surface = Color(0xFF071F16),
    onSurface = Color(0xFFEAF2EE),
    surfaceVariant = Color(0xFF163D2E),
    onSurfaceVariant = Color(0xFF9BB8AA),
    surfaceContainerLowest = Color(0xFF04140E),
    surfaceContainerLow = Color(0xFF0E2F23),
    surfaceContainer = Color(0xFF133A2B),
    surfaceContainerHigh = Color(0xFF184634),
    surfaceContainerHighest = Color(0xFF1F533E),
    outline = Color(0xFF5D8070),
    outlineVariant = Color(0xFF1E4A39),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC)
)

@Composable
fun EpubSyncTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) BotanicalDarkColorScheme else BotanicalLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
