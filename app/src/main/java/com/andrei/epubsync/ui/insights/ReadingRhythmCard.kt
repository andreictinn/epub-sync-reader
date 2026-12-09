package com.andrei.epubsync.ui.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.andrei.epubsync.analytics.BookPaceForecast
import com.andrei.epubsync.analytics.PaceDisplayStyle
import com.andrei.epubsync.analytics.PaceForecastEngine
import com.andrei.epubsync.analytics.PacePlannerPrefsState
import com.andrei.epubsync.analytics.ReadingRhythmProfile
import com.andrei.epubsync.data.db.BookEntity
import java.time.LocalDate
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReadingRhythmCard(
    rhythm: ReadingRhythmProfile,
    activeBookForecasts: List<Pair<BookEntity, BookPaceForecast>>,
    prefsState: PacePlannerPrefsState,
    onSetDisplayStyle: (PaceDisplayStyle) -> Unit,
    onSetUseDevicePace: (Boolean) -> Unit
) {
    val today = remember { LocalDate.now() }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Reading Rhythm & Horizons",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    val summary = if (rhythm.recentActiveDaysCount > 0) {
                        val daysPerWeek = rhythm.activeDaysPerWeek.roundToInt().coerceIn(1, 7)
                        "Typical session ~${rhythm.medianSessionMinutes}m · ~$daysPerWeek days/week"
                    } else {
                        "Read a couple of quiet sessions to calibrate your rhythm"
                    }
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (prefsState.mindfulSessionsCompleted > 0) {
                    Text(
                        text = "${prefsState.mindfulSessionsCompleted} mindful",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // Active books calm horizons
            if (activeBookForecasts.isNotEmpty() && prefsState.displayStyle != PaceDisplayStyle.HIDDEN) {
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Currently Reading Horizons",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    activeBookForecasts.take(4).forEach { (book, forecast) ->
                        val hint = PaceForecastEngine.formatCardHint(
                            forecast = forecast,
                            style = prefsState.displayStyle,
                            today = today
                        ) ?: "Learning your pace…"
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = book.title,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 10.dp)
                            )
                            Text(
                                text = hint,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Pace by Device
            if (rhythm.deviceProfiles.isNotEmpty()) {
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Pace by Device",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Use current device speed & session length for forecasts",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = prefsState.useDeviceSpecificPace,
                            onCheckedChange = onSetUseDevicePace
                        )
                    }
                    rhythm.deviceProfiles.forEach { profile ->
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
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            )
                            val detail = buildList {
                                profile.averageWpm?.let { add("$it WPM") }
                                add("~${profile.medianSessionMinutes}m/session")
                            }.joinToString(" · ")
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Display style selector
            HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Forecast Display Style",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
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
        }
    }
}
