package com.andrei.epubsync.ui.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val PixelPalette: Map<Char, Color> = mapOf(
    'k' to Color(0xFF07140F), // deep outline
    'd' to Color(0xFF0E2D21), // dark forest
    'e' to Color(0xFF1E6E4D), // emerald mid
    'E' to Color(0xFF48B584), // emerald highlight
    'b' to Color(0xFF7A5416), // bronze shadow
    'g' to Color(0xFFD4A53E), // gold mid
    'G' to Color(0xFFF9E6A2), // champagne gold shine
    'p' to Color(0xFFC9BEA4), // parchment shadow
    'P' to Color(0xFFF6EFE0), // parchment cream
    'r' to Color(0xFF8C2F39), // crimson shadow
    'R' to Color(0xFFC94A54), // crimson highlight
    's' to Color(0xFF4F636E), // steel shadow
    'S' to Color(0xFFA9BDC7), // steel highlight
    'w' to Color(0xFFFFFFFF), // pure glint
    'c' to Color(0xFF2EA8C9), // stormlight cyan-blue
    'C' to Color(0xFF9CEBFF), // stormlight core
    'o' to Color(0xFF6B4423), // wood/owl shadow
    'O' to Color(0xFFA67244), // wood/owl mid
    'm' to Color(0xFFD8B47C), // warm tan
    'f' to Color(0xFFE06D2B), // flame orange
    'v' to Color(0xFF6C468E), // mystic violet
    'V' to Color(0xFFB58CE0)  // violet highlight
)

private val LockedOutline = Color(0xFF07140F)
private val LockedFill = Color(0xFF1A3C2E)

private data class BadgeFrameStyle(
    val border: Color,
    val bevel: Color,
    val innerBg: Color,
    val rivets: Boolean,
    val sparkles: Boolean
)

private fun frameStyleFor(tier: Int, isCombo: Boolean, unlocked: Boolean): BadgeFrameStyle = when {
    !unlocked -> BadgeFrameStyle(
        border = Color(0xFF214A39),
        bevel = Color(0xFF214A39),
        innerBg = Color(0xFF091E16),
        rivets = false,
        sparkles = false
    )
    isCombo -> BadgeFrameStyle(
        border = Color(0xFFF9E6A2),
        bevel = Color(0xFF9CEBFF),
        innerBg = Color(0xFF10382C),
        rivets = true,
        sparkles = true
    )
    tier >= 4 -> BadgeFrameStyle(
        border = Color(0xFFF9E6A2),
        bevel = Color(0xFF48B584),
        innerBg = Color(0xFF134430),
        rivets = true,
        sparkles = true
    )
    tier == 3 -> BadgeFrameStyle(
        border = Color(0xFFE2C275),
        bevel = Color(0xFFF9E6A2),
        innerBg = Color(0xFF113022),
        rivets = true,
        sparkles = false
    )
    tier == 2 -> BadgeFrameStyle(
        border = Color(0xFFB9CBD1),
        bevel = Color(0xFFE6F0F3),
        innerBg = Color(0xFF102A22),
        rivets = false,
        sparkles = false
    )
    else -> BadgeFrameStyle(
        border = Color(0xFFB87333),
        bevel = Color(0xFFDF9E5E),
        innerBg = Color(0xFF16241B),
        rivets = false,
        sparkles = false
    )
}

@Composable
fun AchievementPixelBadge(
    achievementId: String,
    tier: Int,
    isCombo: Boolean,
    unlocked: Boolean,
    modifier: Modifier = Modifier.size(52.dp)
) {
    val grid = remember(achievementId) { spriteForAchievement(achievementId) }
    val style = remember(tier, isCombo, unlocked) { frameStyleFor(tier, isCombo, unlocked) }

    Canvas(modifier = modifier) {
        val pxW = size.width / 20f
        val pxH = size.height / 20f

        fun rect(x: Int, y: Int, w: Int, h: Int, color: Color) {
            drawRect(
                color = color,
                topLeft = Offset(x * pxW, y * pxH),
                size = Size(w * pxW + 0.5f, h * pxH + 0.5f)
            )
        }

        // 1. Rounded-corner 20x20 retro pixel frame
        rect(1, 0, 18, 20, style.border)
        rect(0, 1, 20, 18, style.border)

        // 2. Top-left metallic bevel glint
        if (unlocked) {
            rect(2, 0, 16, 1, style.bevel)
            rect(0, 2, 1, 16, style.bevel)
        }

        // 3. Inner deep-emerald well
        rect(2, 1, 16, 18, style.innerBg)
        rect(1, 2, 18, 16, style.innerBg)

        // 4. Corner gold rivets for Tier III, Tier IV, and Combos
        if (style.rivets) {
            val rivetColor = Color(0xFFF9E6A2)
            rect(2, 2, 1, 1, rivetColor)
            rect(17, 2, 1, 1, rivetColor)
            rect(2, 17, 1, 1, rivetColor)
            rect(17, 17, 1, 1, rivetColor)
        }

        // 5. Draw 16x16 pixel sprite centered at (2, 2)
        for (y in grid.indices) {
            val row = grid[y]
            for (x in row.indices) {
                val ch = row[x]
                if (ch == '.') continue
                val color = if (!unlocked) {
                    if (ch == 'k') LockedOutline else LockedFill
                } else {
                    PixelPalette[ch] ?: continue
                }
                rect(x + 2, y + 2, 1, 1, color)
            }
        }

        // 6. Pixel sparkles for Tier IV (Maxed) and unlocked Combos
        if (style.sparkles) {
            val starCore = Color(0xFFFFFFFF)
            val starGlow = if (isCombo) Color(0xFF9CEBFF) else Color(0xFFF9E6A2)
            rect(16, 3, 1, 1, starCore)
            rect(15, 3, 1, 1, starGlow)
            rect(17, 3, 1, 1, starGlow)
            rect(16, 2, 1, 1, starGlow)
            rect(16, 4, 1, 1, starGlow)
            rect(3, 15, 1, 1, starCore)
        }
    }
}

private fun spriteForAchievement(id: String): List<String> = when (id) {
    // === VOLUME ===
    "cover_to_cover" -> listOf(
        "................",
        "....kkkkkkkk....",
        "...kRRRRRRRRk...",
        "..kRrrrrrrrPPk..",
        "..kRgggggggPPk..",
        "..kkkkkkkkkkkk..",
        "..kEEEEEEEEEk...",
        ".kEeeeeeeeePPk..",
        ".kEddddddddPPk..",
        ".kkkkkkkkkkkkk..",
        ".kggggggggggk...",
        "kGbbbbbbbbbPPk..",
        "kGbbgGbbbbbPPk..",
        "kGbbbbbbbbbPPk..",
        ".kkkkkkkkkkkkk..",
        "................"
    )
    "deep_focus" -> listOf(
        "................",
        "...kkkkkkkkkk...",
        "...kGGGGGGGGk...",
        "...kggggggggk...",
        "....kPccccPk....",
        "....kPggggPk....",
        ".....kPggPk.....",
        "......kGk.......",
        "......kGk.......",
        ".....kPgPk......",
        "....kPgGgPk.....",
        "....kgggggk.....",
        "...kGGGGGGGGk...",
        "...kbbbbbbbbk...",
        "...kkkkkkkkkk...",
        "................"
    )
    "million_word_voyager" -> listOf(
        "......kk........",
        ".....kPPk...G...",
        "....kPPPk.......",
        "...kPPgPk..k....",
        "..kPPPggk.......",
        "..kPPPPPk.......",
        "...kPPPpk.......",
        "....kPpk........",
        "..kkkkkkkkkkkk..",
        ".kOOgGGGGgOOOOk.",
        "..kOOOOOOOOOOk..",
        "...kcccccccck...",
        "..kcCccCcCccck..",
        "...kkkkkkkkkk...",
        "................",
        "................"
    )
    "brick_slayer" -> listOf(
        "...........kk...",
        "..........kSwk..",
        "...kkkkkkkSkk...",
        "..kEEEEEEEsk....",
        "..kEegGgeSkk....",
        "..kEedddSkkPPk..",
        "..kEdddgGkPPPk..",
        "..kEedgGdkPPPk..",
        "..kEegGdekPPPk..",
        "..kEeddddkPPPk..",
        "..kEeeegGkPPPk..",
        "..kEdddddkPPPk..",
        "..kggggggkpppk..",
        "..kkkkkkkkkkkk..",
        "................",
        "................"
    )

    // === HABIT / CONSISTENCY ===
    "steady_habit" -> listOf(
        ".......kk.......",
        "......kGk.......",
        ".....kGGfk......",
        "....kGffGfk.....",
        "....kfGGffk.....",
        "...kffGfffk.....",
        "...kfRGGfRk.....",
        "...kRRffRRk.....",
        "....kRRRRk......",
        "..kkkRRRRkkk....",
        ".kOOOkbbkOOOk...",
        ".kOOkOOOOOkOk...",
        "..kkOOkbOOkk....",
        "....kkkkkk......",
        "................",
        "................"
    )
    "weekly_rhythm" -> listOf(
        "................",
        "...kk......kk...",
        "..kGGkkkkkkGGk..",
        "..kRRRRRRRRRRk..",
        "..krrrrrrrrrrk..",
        "..kPPPPPPPPPPk..",
        "..kPkkPkkPkkPk..",
        "..kPkEPkEPkEPk..",
        "..kPkkPkkPkkPk..",
        "..kPkkPkkPppPk..",
        "..kPkEPkEPppPk..",
        "..kPPPPPPPPPPk..",
        "..kppppppppppk..",
        "..kkkkkkkkkkkk..",
        "................",
        "................"
    )
    "long_immersion" -> listOf(
        "....G......G....",
        ".......w........",
        ".....G...G......",
        ".......G........",
        "..kkkk...kkkk...",
        ".kPPPPkkkPPPPk..",
        ".kPppPPkPPppPk..",
        ".kPPPPPkPPPPPk..",
        ".kPppPPkPPppPk..",
        ".kPPPPPkPPPPPk..",
        "kEEppPPkPPppEEk.",
        "kEeeeeekeeeeeEk.",
        ".kgggggkgggggk..",
        "..kkkkkkkkkkk...",
        "................",
        "................"
    )
    "night_owl" -> listOf(
        "..........kk....",
        ".........kGk....",
        "........kGgk....",
        "...kk...kGgk....",
        "..kOOk...kGgk...",
        "..kOOOk...kk....",
        ".kOGkGOk........",
        ".kOkgkOk........",
        ".kOmmmOk........",
        ".kOmPmOk........",
        ".kOmmmOk........",
        "..kOmmOk........",
        "..kOOkOk........",
        "..kgk.kgk.......",
        ".kkkkkkkkk......",
        "................"
    )
    "early_bird" -> listOf(
        "......G..G......",
        ".....G....G.....",
        "....kGGGGGGk....",
        "...kGffGGffGk...",
        "...kkkkkkkkkk...",
        ".....k.k.k......",
        "...kkkkkkkk.....",
        "..kPPPPPPPPkkk..",
        "..kPooooooPkPk..",
        "..kPPPPPPPPkPk..",
        "..kPppGGppPkk...",
        "..kPppppppPk....",
        "...kppppppk.....",
        "....kkkkkk......",
        "................",
        "................"
    )

    // === BREADTH / DISCOVERY ===
    "genre_explorer" -> listOf(
        ".....kkkkkk.....",
        "...kkGGGGGGkk...",
        "..kGGddddddGGk..",
        ".kGd...kk...dGk.",
        ".kGd..kRRk..dGk.",
        "kGdd..kRRk..ddGk",
        "kGd.kkGGGGkk.dGk",
        "kGd.kGwwwwGk.dGk",
        "kGd.kkGGGGkk.dGk",
        "kGdd..kSSk..ddGk",
        ".kGd..kSSk..dGk.",
        ".kGd...kk...dGk.",
        "..kGGddddddGGk..",
        "...kkGGGGGGkk...",
        ".....kkkkkk.....",
        "................"
    )
    "author_devotee" -> listOf(
        "................",
        "..kkkkkkkkkkkk..",
        ".kPPPPPPPPPPPPk.",
        ".kPppppppppppPk.",
        ".kPppkkkkkkppPk.",
        ".kPppPPPPPPppPk.",
        ".kPppppppppppPk.",
        ".kPpppkRRkpppPk.",
        ".kPppkRRRRkppPk.",
        ".kPppkRGGRkppPk.",
        ".kPppkRRRRkppPk.",
        ".kPpppkRRkpppPk.",
        ".kppppkrrkppppk.",
        "..kkkkk..kkkkk..",
        "................",
        "................"
    )

    // === REFLECTION & CURATION ===
    "marginalia" -> listOf(
        "...........kk...",
        "..........kPPk..",
        ".........kPPpk..",
        "........kPPpk...",
        ".......kPPpk....",
        "......kPPpk.....",
        ".....kPPpk......",
        "....kGpk........",
        "...kGgk.kkkk....",
        "...kGk.kGGGGk...",
        "....k..kggggk...",
        "......kddddddk..",
        ".....kddEEddddk.",
        ".....kddddddddk.",
        "......kkkkkkkk..",
        "................"
    )
    "thoughtful_reader" -> listOf(
        "................",
        "...kkkkkkkkkk...",
        "..kOOOOOOOOOOk..",
        "..kOPPPPPPPPOk..",
        "..kOPppkkppPOk..",
        "..kOPppppppPOk..",
        "..kOPppkkppPOk..",
        "..kOPppppppPOk..",
        "..kOPppkkppPOk..",
        "..kOPPPPPPPPOk..",
        "..kOOOOkkOOOOk..",
        "..kkkkkRRkkkkk..",
        "......kRRk......",
        "......kRk.......",
        "......kk........",
        "................"
    )
    "shelf_curator" -> listOf(
        "................",
        ".kkkkkkkkkkkkkk.",
        ".kOOOOOOOOOOOOk.",
        ".kOkRRkEEkggkOk.",
        ".kOkRrkEekgbkOk.",
        ".kOkRRkEEkggkOk.",
        ".kOOOOOOOOOOOOk.",
        ".kOkcckVVkRRkOk.",
        ".kOkcckVvkRrkOk.",
        ".kOkcckVVkRRkOk.",
        ".kOOOOOOOOOOOOk.",
        ".kOkEEkggkcckOk.",
        ".kOkEekgbkcckOk.",
        ".kOOOOOOOOOOOOk.",
        ".kkkkkkkkkkkkkk.",
        "................"
    )

    // === EPUB SYNC SIGNATURE ===
    "two_screen_relay" -> listOf(
        "................",
        ".kkkkk..........",
        ".kSSSk..........",
        ".kScck....G.....",
        ".kScCk...GG.....",
        ".kScck..G..kkkk.",
        ".kSSSk.GG.kSSSSk",
        ".kSkSk....kScccS",
        ".kkkkk....kScCCS",
        "..........kScccS",
        "..........kScccS",
        "..........kSSSSk",
        "..........kSSkSk",
        "..........kkkkkk",
        "................",
        "................"
    )
    "type_scientist" -> listOf(
        "....kkkkkk......",
        "..kkGGGGGGkk....",
        ".kGGPPPPPPGGk...",
        ".kGPppkkppPGk...",
        ".kGPpkPPkpPGk...",
        ".kGPpkPPkpPGk...",
        ".kGPpkkkkpPGk...",
        ".kGPpkPPkpPGk...",
        ".kGGPPPPPPGGk...",
        "..kkGGGGGGkk....",
        "....kkkkkkGGk...",
        "..........kGGk..",
        "...........kGGk.",
        "............kbbk",
        ".............kk.",
        "................"
    )
    "library_preservationist" -> listOf(
        ".....kkkkkk.....",
        "....kGGGGGGk....",
        "...kGGkEEkGGk...",
        "...kGkEEEEkGk...",
        "...kGGkEEkGGk...",
        "....kGGGGGGk....",
        "......kGGk......",
        "......kGGk......",
        "......kGGkkk....",
        "......kGGGGk....",
        "......kGGkkk....",
        "......kGGk......",
        "......kGGkk.....",
        "......kGGgk.....",
        ".......kkk......",
        "................"
    )

    // === CROSS-GENRE COMBOS ===
    "combo_journey_before_destination" -> listOf(
        ".......kk.......",
        "......kGGk......",
        ".....kGwwGk.....",
        "....kGccccGk....",
        "...kGcCwwCcGk...",
        "..kGcCwwwwCcGk..",
        "..kGcCwwwwCcGk..",
        "..kGccCwwCccGk..",
        "...kGccccccGk...",
        "....kGccccGk....",
        ".....kGccGk.....",
        "......kGGk......",
        "....kk.kk.kk....",
        "...kGgk..kgGk...",
        "....kk....kk....",
        "................"
    )
    "combo_galaxy_far_away" -> listOf(
        "..w.........G...",
        ".......kk.......",
        "......kSSk......",
        ".....kSwwSk.....",
        "....kSSccSSk....",
        "...kSScCCcSSk...",
        "..kSSsSSSSsSSk..",
        ".kSSkSSSSSSkSSk.",
        ".kSk.kSSSSk.kSk.",
        "..k..kGffGk..k..",
        ".....kfGGfk.....",
        "......kffk......",
        ".......kk.......",
        "...G........w...",
        "................",
        "................"
    )
    "combo_renaissance_soul" -> listOf(
        ".......kk.......",
        ".....kkGGkk.....",
        "....kEEkGGgk....",
        "...kEEekGGggk...",
        "..kEEeekGGgGgk..",
        "..kEeeekGGGGgk..",
        "..kEedekGGgggk..",
        "..kEdddkGGGGgk..",
        "...kdddkGGggk...",
        "....kddkGGgk....",
        ".....kkGGkk.....",
        "......kGGk......",
        ".....kGGGGk.....",
        ".....kkkkkk.....",
        "................",
        "................"
    )
    "combo_overthinkers_trio" -> listOf(
        "..G....w....G...",
        "......kkkk......",
        ".....kGGGGk.....",
        "....kGwwwwGk....",
        "...kGwGGGGwGk...",
        "...kGwGwwGwGk...",
        "...kGwwGGwwGk...",
        "....kGGGGGGk....",
        ".....kggggk.....",
        ".....kSSSSk.....",
        ".....kssssk.....",
        "......kSSk......",
        ".......kk.......",
        "...V........c...",
        "................",
        "................"
    )
    "combo_trust_nobody" -> listOf(
        "......kkkk......",
        ".....kVVVVk.....",
        "....kVVvvVVk....",
        "...kVVvvvvVVk...",
        "..kkkkkkkkkkkk..",
        ".kVVVVVVVVVVVVk.",
        "..kkddddddddkk..",
        "...kdGddddGdk...",
        "...kdGddddGdk...",
        "...kddddddddk...",
        "....kddddddk....",
        "...kVVddddVVk...",
        "..kVVvvggvvVVk..",
        "..kkkkkkkkkkkk..",
        "................",
        "................"
    )

    "mindful_presence" -> listOf(
        ".......kk.......",
        "......kGGk......",
        ".....kGwwGk.....",
        "....kGwwwwGk....",
        "..kkkGEEEEGkkk..",
        ".kEEkGEEEEGkEEk.",
        ".kEeEkGGGGkEeEk.",
        "..kEeeEkkEeeEk..",
        "...kEEeeeeEEk...",
        "..kGGkEeeEkGGk..",
        "..kGggkkkkggGk..",
        "...kkggggggkk...",
        ".....kkkkkk.....",
        "................",
        "................",
        "................"
    )

    // Fallback emerald-gold star crest
    else -> listOf(
        ".......kk.......",
        "......kGGk......",
        ".....kGGGGk.....",
        "..kkkGwwwwGkkk..",
        ".kGGGGwwwwGGGGk.",
        "..kGGGEwwEGGGk..",
        "...kGGEEEEGGk...",
        "....kGEEEEGk....",
        "...kGGEEEEGGk...",
        "..kGGGGkkGGGGk..",
        "..kGGkk..kkGGk..",
        "...kk......kk...",
        "................",
        "................",
        "................",
        "................"
    )
}
