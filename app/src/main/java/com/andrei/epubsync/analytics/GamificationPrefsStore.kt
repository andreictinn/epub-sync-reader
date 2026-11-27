package com.andrei.epubsync.analytics

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class GamificationPrefsState(
    val gamificationEnabled: Boolean = true,
    val pinnedTitle: String? = null,
    val hasSeededBaseline: Boolean = false,
    val lastSeenLevel: Int = 1,
    val seenAchievementTiers: Map<String, Int> = emptyMap(),
    val seenGenreLevels: Map<String, Int> = emptyMap()
)

data class CelebrationBanner(
    val headline: String,
    val detail: String
)

class GamificationPrefsStore(context: Context) {
    private val prefs = context.getSharedPreferences("gamification_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _state = MutableStateFlow(load())
    val state: StateFlow<GamificationPrefsState> = _state.asStateFlow()

    private fun load(): GamificationPrefsState {
        val enabled = prefs.getBoolean("gamification_enabled", true)
        val pinned = prefs.getString("pinned_title", null)?.takeIf { it.isNotBlank() }
        val seeded = prefs.getBoolean("has_seeded_baseline", false)
        val lastLevel = prefs.getInt("last_seen_level", 1)
        val achMap = prefs.getString("seen_achievement_tiers", null)?.let { raw ->
            runCatching { json.decodeFromString<Map<String, Int>>(raw) }.getOrDefault(emptyMap())
        } ?: emptyMap()
        val genreMap = prefs.getString("seen_genre_levels", null)?.let { raw ->
            runCatching { json.decodeFromString<Map<String, Int>>(raw) }.getOrDefault(emptyMap())
        } ?: emptyMap()

        return GamificationPrefsState(
            gamificationEnabled = enabled,
            pinnedTitle = pinned,
            hasSeededBaseline = seeded,
            lastSeenLevel = lastLevel,
            seenAchievementTiers = achMap,
            seenGenreLevels = genreMap
        )
    }

    fun setGamificationEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("gamification_enabled", enabled).apply()
        _state.value = _state.value.copy(gamificationEnabled = enabled)
    }

    fun setPinnedTitle(title: String?) {
        val cleaned = title?.trim()?.takeIf { it.isNotBlank() }
        prefs.edit().apply {
            if (cleaned == null) remove("pinned_title") else putString("pinned_title", cleaned)
        }.apply()
        _state.value = _state.value.copy(pinnedTitle = cleaned)
    }

    /**
     * Records the current snapshot as seen. Called on first initialization (so initial launch
     * doesn't spam banners) and when the user dismisses or taps a celebration banner.
     */
    fun markSnapshotSeen(snapshot: GamificationSnapshot) {
        val achMap = snapshot.achievements
            .filter { it.currentTier > 0 }
            .associate { it.id to it.currentTier }
        val genreMap = snapshot.genreMasteries
            .filter { it.level > 0 }
            .associate { it.genre.lowercase() to it.level }

        prefs.edit()
            .putBoolean("has_seeded_baseline", true)
            .putInt("last_seen_level", snapshot.profile.level)
            .putString("seen_achievement_tiers", json.encodeToString(achMap))
            .putString("seen_genre_levels", json.encodeToString(genreMap))
            .apply()

        _state.value = _state.value.copy(
            hasSeededBaseline = true,
            lastSeenLevel = snapshot.profile.level,
            seenAchievementTiers = achMap,
            seenGenreLevels = genreMap
        )
    }

    fun pendingCelebration(snapshot: GamificationSnapshot): CelebrationBanner? {
        val current = _state.value
        if (!current.gamificationEnabled || !current.hasSeededBaseline) return null

        val parts = mutableListOf<String>()
        var headline: String? = null

        if (snapshot.profile.level > current.lastSeenLevel) {
            headline = "Level ${snapshot.profile.level} Unlocked — ${snapshot.profile.rankTitle}!"
            parts += "+${snapshot.profile.level - current.lastSeenLevel} reader level"
        }

        val upgradedGenres = snapshot.genreMasteries.filter { gm ->
            gm.level > (current.seenGenreLevels[gm.genre.lowercase()] ?: 0)
        }
        if (upgradedGenres.isNotEmpty()) {
            val top = upgradedGenres.first()
            if (headline == null) {
                headline = "${top.genre} Lv ${top.level}: ${top.currentRankTitle}!"
            }
            parts += if (upgradedGenres.size == 1) {
                "${top.genre} → ${top.currentRankTitle}"
            } else {
                "${upgradedGenres.size} genre ranks upgraded"
            }
        }

        val newBadges = snapshot.achievements.filter { ach ->
            ach.currentTier > (current.seenAchievementTiers[ach.id] ?: 0)
        }
        if (newBadges.isNotEmpty()) {
            val top = newBadges.first()
            if (headline == null) {
                headline = if (top.isCombo) {
                    "Combo Unlocked: ${top.title}!"
                } else {
                    "Badge Unlocked: ${top.title} (Tier ${top.currentTier})!"
                }
            }
            parts += if (newBadges.size == 1) {
                top.flavorQuip
            } else {
                "${newBadges.size} achievements upgraded"
            }
        }

        if (headline == null) return null
        return CelebrationBanner(
            headline = headline,
            detail = parts.joinToString(" • ")
        )
    }
}
