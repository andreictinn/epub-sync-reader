package com.andrei.epubsync.analytics

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

data class PacePlannerPrefsState(
    val displayStyle: PaceDisplayStyle = PaceDisplayStyle.MINDFUL,
    val useDeviceSpecificPace: Boolean = true,
    val targetEpochDaysByBookHash: Map<String, Long> = emptyMap(),
    val mindfulSessionsCompleted: Int = 0
) {
    fun targetDateFor(bookHash: String): LocalDate? =
        targetEpochDaysByBookHash[bookHash]?.let { LocalDate.ofEpochDay(it) }
}

class PacePlannerPrefsStore(
    private val prefs: SharedPreferences
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    private val _state = MutableStateFlow(load())
    val state: StateFlow<PacePlannerPrefsState> = _state.asStateFlow()

    fun setDisplayStyle(style: PaceDisplayStyle) {
        prefs.edit().putString(KEY_DISPLAY_STYLE, style.name).apply()
        _state.value = _state.value.copy(displayStyle = style)
    }

    fun setUseDeviceSpecificPace(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_USE_DEVICE_PACE, enabled).apply()
        _state.value = _state.value.copy(useDeviceSpecificPace = enabled)
    }

    fun setTargetDate(bookHash: String, targetDate: LocalDate?) {
        val updated = _state.value.targetEpochDaysByBookHash.toMutableMap()
        if (targetDate == null) {
            updated.remove(bookHash)
        } else {
            updated[bookHash] = targetDate.toEpochDay()
        }
        prefs.edit().putString(KEY_TARGET_DATES, encodeTargets(updated)).apply()
        _state.value = _state.value.copy(targetEpochDaysByBookHash = updated)
    }

    fun recordMindfulSessionCompleted(): Int {
        val next = _state.value.mindfulSessionsCompleted + 1
        prefs.edit().putInt(KEY_MINDFUL_SESSIONS_COMPLETED, next).apply()
        _state.value = _state.value.copy(mindfulSessionsCompleted = next)
        return next
    }

    private fun load(): PacePlannerPrefsState {
        val styleName = prefs.getString(KEY_DISPLAY_STYLE, PaceDisplayStyle.MINDFUL.name)
        val style = PaceDisplayStyle.entries.firstOrNull { it.name == styleName }
            ?: PaceDisplayStyle.MINDFUL
        val useDevicePace = prefs.getBoolean(KEY_USE_DEVICE_PACE, true)
        val targets = decodeTargets(prefs.getString(KEY_TARGET_DATES, null))
        val mindfulCount = prefs.getInt(KEY_MINDFUL_SESSIONS_COMPLETED, 0).coerceAtLeast(0)
        return PacePlannerPrefsState(
            displayStyle = style,
            useDeviceSpecificPace = useDevicePace,
            targetEpochDaysByBookHash = targets,
            mindfulSessionsCompleted = mindfulCount
        )
    }

    companion object {
        private const val PREFS_NAME = "pace_planner_prefs"
        private const val KEY_DISPLAY_STYLE = "pace_display_style"
        private const val KEY_USE_DEVICE_PACE = "use_device_specific_pace"
        private const val KEY_TARGET_DATES = "target_dates_v1"
        private const val KEY_MINDFUL_SESSIONS_COMPLETED = "mindful_sessions_completed"

        internal fun encodeTargets(map: Map<String, Long>): String =
            map.entries.joinToString(";") { (hash, epochDay) -> "$hash=$epochDay" }

        internal fun decodeTargets(raw: String?): Map<String, Long> {
            if (raw.isNullOrBlank()) return emptyMap()
            return raw.split(";")
                .mapNotNull { entry ->
                    val idx = entry.indexOf('=')
                    if (idx <= 0) return@mapNotNull null
                    val hash = entry.substring(0, idx).trim()
                    val day = entry.substring(idx + 1).trim().toLongOrNull() ?: return@mapNotNull null
                    if (hash.isBlank()) null else hash to day
                }
                .toMap()
        }
    }
}
