package com.andrei.epubsync.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.model.BookRatingTags
import com.andrei.epubsync.data.model.ratingTagList

val RatingStarGold = Color(0xFFE0A100)

@Composable
fun StarRatingRow(
    rating: Int?,
    onRatingChange: (Int?) -> Unit,
    modifier: Modifier = Modifier,
    starSize: Dp = 36.dp
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        for (star in 1..5) {
            val isFilled = rating != null && star <= rating
            IconButton(
                onClick = {
                    // Tapping the active star again clears the rating back to unrated
                    onRatingChange(if (rating == star) null else star)
                }
            ) {
                Icon(
                    imageVector = if (isFilled) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    contentDescription = if (rating == star) "Clear $star star rating" else "Rate $star stars",
                    tint = if (isFilled) RatingStarGold else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(starSize)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RatingTagPicker(
    selectedTags: List<String>,
    onToggleTag: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedLower = remember(selectedTags) { selectedTags.map { it.lowercase() }.toSet() }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "What worked",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                BookRatingTags.POSITIVE_TAGS.forEach { tag ->
                    val isSelected = tag.lowercase() in selectedLower
                    FilterChip(
                        selected = isSelected,
                        onClick = { onToggleTag(tag) },
                        label = { Text(tag) }
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Friction / Mismatch",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                BookRatingTags.FRICTION_TAGS.forEach { tag ->
                    val isSelected = tag.lowercase() in selectedLower
                    FilterChip(
                        selected = isSelected,
                        onClick = { onToggleTag(tag) },
                        label = { Text(tag) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.errorContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickRateSheet(
    book: BookEntity,
    headline: String = "Finished this book?",
    primaryActionLabel: String = "Save Rating",
    skipActionLabel: String = "Skip",
    onDismiss: () -> Unit,
    onSkip: () -> Unit = onDismiss,
    onSave: (rating: Int?, ratingTags: List<String>) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var rating by remember(book.bookHash) { mutableStateOf(BookRatingTags.normalizeRating(book.rating)) }
    var selectedTags by remember(book.bookHash) { mutableStateOf(book.ratingTagList()) }

    fun toggleTag(tag: String) {
        val exists = selectedTags.any { it.equals(tag, ignoreCase = true) }
        selectedTags = if (exists) {
            selectedTags.filterNot { it.equals(tag, ignoreCase = true) }
        } else {
            BookRatingTags.sanitizeTags(selectedTags + tag)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                StarRatingRow(
                    rating = rating,
                    onRatingChange = { rating = it },
                    starSize = 40.dp
                )
                Text(
                    text = when (rating) {
                        1 -> "1 / 5 — Not for me"
                        2 -> "2 / 5 — Didn't click"
                        3 -> "3 / 5 — Mixed / OK"
                        4 -> "4 / 5 — Enjoyed it"
                        5 -> "5 / 5 — Loved it"
                        else -> "Tap a star to rate (optional)"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (rating != null) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Why? (optional)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                RatingTagPicker(
                    selectedTags = selectedTags,
                    onToggleTag = ::toggleTag
                )
            }

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onSkip,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(skipActionLabel)
                }
                Button(
                    onClick = {
                        onSave(rating, selectedTags)
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(primaryActionLabel)
                }
            }
        }
    }
}
