package com.andrei.epubsync.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.andrei.epubsync.analytics.BookPaceForecast
import com.andrei.epubsync.analytics.ForecastCalibration
import com.andrei.epubsync.analytics.PaceDisplayStyle
import com.andrei.epubsync.analytics.PaceForecastEngine
import com.andrei.epubsync.analytics.PacePlannerPrefsState
import com.andrei.epubsync.reader.formatVerboseMinutesRemaining
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReadingRhythmSheet(
    bookTitle: String,
    forecast: BookPaceForecast,
    prefsState: PacePlannerPrefsState,
    activeAnchorMinutes: Int? = null,
    onStartMindfulAnchor: ((Int) -> Unit)? = null,
    onCancelMindfulAnchor: (() -> Unit)? = null,
    onSetTargetDate: (LocalDate?) -> Unit,
    onSetDisplayStyle: (PaceDisplayStyle) -> Unit,
    onSetUseDevicePace: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val today = remember { LocalDate.now() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val remainingMins = forecast.estimatedMinutesRemaining

    var explorerSessionMins by remember(forecast.typicalSessionMinutes) {
        mutableFloatStateOf(forecast.typicalSessionMinutes.coerceIn(10, 60).toFloat())
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Reading Rhythm",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = bookTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // 1. Natural Rhythm Card
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Your Natural Rhythm",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )

                    if (remainingMins == null || forecast.calibration == ForecastCalibration.LEARNING) {
                        Text(
                            text = "Learning your natural pace…",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "After a couple of quiet reading sessions, Vellum will estimate how many sessions remain and your natural finish horizon.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (remainingMins == 0) {
                        Text(
                            text = "Right at the finish line",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium
                        )
                    } else {
                        val sessions = forecast.estimatedSessionsRemaining ?: 1
                        val headline = if (sessions == 1) {
                            "About 1 quiet session left"
                        } else {
                            "About $sessions quiet sessions left"
                        }
                        Text(
                            text = headline,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )

                        val horizonText = forecast.projectedFinishDate?.let { finish ->
                            val horizon = PaceForecastEngine.formatCalmHorizon(
                                start = finish,
                                windowEnd = forecast.projectedFinishWindowEnd,
                                today = today
                            )
                            val daysPerWeek = forecast.rhythm.activeDaysPerWeek.roundToInt().coerceIn(1, 7)
                            "At your usual ~${forecast.typicalSessionMinutes} min rhythm (~$daysPerWeek days/week), you'll finish $horizon."
                        } ?: "Based on your usual ~${forecast.typicalSessionMinutes} min sessions (${formatVerboseMinutesRemaining(remainingMins)})."

                        Text(
                            text = horizonText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        val calibrationLine = buildList {
                            add(formatVerboseMinutesRemaining(remainingMins))
                            forecast.effectiveWpm?.let { add("~$it WPM") }
                            if (forecast.bookWeightFraction >= 0.25 && forecast.bookSpecificWpm != null) {
                                add("adapted to this book")
                            }
                        }.joinToString(" · ")

                        Text(
                            text = calibrationLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                        )
                    }
                }
            }

            // 2. Mindful Session Anchor (Reader only)
            if (onStartMindfulAnchor != null) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Mindful Session Anchor",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Sit with this book — no ticking clock, just a gentle completion note.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (prefsState.mindfulSessionsCompleted > 0) {
                                Text(
                                    text = "${prefsState.mindfulSessionsCompleted} done",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        if (activeAnchorMinutes != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${activeAnchorMinutes}m quiet anchor active",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                TextButton(onClick = { onCancelMindfulAnchor?.invoke() }) {
                                    Text("End quietly")
                                }
                            }
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(10, 15, 20, 30).forEach { mins ->
                                    FilterChip(
                                        selected = false,
                                        onClick = {
                                            onStartMindfulAnchor(mins)
                                            onDismiss()
                                        },
                                        label = { Text("${mins} min") }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Gentle Pace Explorer & Optional Target Date
            if (remainingMins != null && remainingMins > 0) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Gentle Pace Explorer",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )

                    val chosenMins = ((explorerSessionMins / 5f).roundToInt() * 5).coerceIn(10, 60)
                    val activeDaysPerWeek = forecast.rhythm.activeDaysPerWeek.coerceAtLeast(3.0)
                    val sim = PaceForecastEngine.simulatePace(
                        remainingMinutes = remainingMins,
                        minutesPerSession = chosenMins,
                        readingDaysPerWeek = activeDaysPerWeek,
                        today = today
                    )
                    val simDateStr = PaceForecastEngine.formatSingleDate(sim.projectedFinishDate, today)
                    Text(
                        text = "If I read ~$chosenMins min on reading days → ${sim.sessionsRemaining} sessions, around $simDateStr",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Slider(
                        value = explorerSessionMins,
                        onValueChange = { explorerSessionMins = it },
                        valueRange = 10f..60f,
                        steps = 9
                    )

                    // Optional Gentle Target Date
                    val currentTarget = forecast.targetDate
                    if (currentTarget != null) {
                        val targetLabel = PaceForecastEngine.formatSingleDate(currentTarget, today)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val msg = if (forecast.isTargetPast) {
                                "Gentle target ($targetLabel) passed — no rush, adjust or return to natural rhythm."
                            } else {
                                "Target $targetLabel · ~${forecast.requiredMinutesPerReadingDay ?: 15} min on reading days"
                            }
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            TextButton(onClick = { onSetTargetDate(null) }) {
                                Text("Clear")
                            }
                        }
                    }

                    Text(
                        text = "Optional gentle target (book club, trip, etc.):",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val nextSunday = today.with(TemporalAdjusters.next(DayOfWeek.SUNDAY))
                    val targetPresets = listOf(
                        "This Sun" to nextSunday,
                        "+1 week" to today.plusDays(7),
                        "+2 weeks" to today.plusDays(14),
                        "End of month" to today.withDayOfMonth(today.lengthOfMonth())
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        targetPresets.forEach { (label, date) ->
                            FilterChip(
                                selected = currentTarget == date,
                                onClick = {
                                    onSetTargetDate(if (currentTarget == date) null else date)
                                },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }

            // 4. Pace by Device
            if (forecast.rhythm.deviceProfiles.isNotEmpty()) {
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Pace by Device",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Calibrate forecasts to the device you're holding",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = prefsState.useDeviceSpecificPace,
                            onCheckedChange = onSetUseDevicePace
                        )
                    }

                    forecast.rhythm.deviceProfiles.forEach { profile ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (profile.isCurrentDevice) "${profile.deviceLabel} (this device)" else profile.deviceLabel,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (profile.isCurrentDevice) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            val stats = buildList {
                                profile.averageWpm?.let { add("$it WPM") }
                                add("~${profile.medianSessionMinutes}m/session")
                            }.joinToString(" · ")
                            Text(
                                text = stats,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 5. Display Style
            HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Forecast Display Style",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PaceDisplayStyle.entries.forEach { style ->
                        FilterChip(
                            selected = prefsState.displayStyle == style,
                            onClick = { onSetDisplayStyle(style) },
                            label = { Text(style.label) }
                        )
                    }
                }
                Text(
                    text = prefsState.displayStyle.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Done")
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
