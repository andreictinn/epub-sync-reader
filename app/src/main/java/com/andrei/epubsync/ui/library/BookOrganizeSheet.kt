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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.model.BookGenres
import com.andrei.epubsync.data.model.BookRatingTags
import com.andrei.epubsync.data.model.genreList
import com.andrei.epubsync.data.model.ratingTagList
import com.andrei.epubsync.data.model.suggestedGenreList
import com.andrei.epubsync.data.scanner.MetadataNormalizer
import java.time.LocalDate

data class BookOrganizationSave(
    val title: String,
    val author: String?,
    val genres: List<String>,
    val isFinished: Boolean,
    val finishedYear: Int?,
    val isDnf: Boolean,
    val rating: Int?,
    val ratingTags: List<String>
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BookOrganizeSheet(
    book: BookEntity,
    customGenres: List<String>,
    existingTitleKeys: Set<String> = emptySet(),
    onDismiss: () -> Unit,
    onSave: (BookOrganizationSave) -> Unit,
    onDeleteFromLibrary: (() -> Unit)? = null,
    onRemoveLocalFileOnly: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val currentYear = remember { LocalDate.now().year }

    var titleDraft by remember(book.bookHash) { mutableStateOf(book.title) }
    var authorDraft by remember(book.bookHash) { mutableStateOf(book.author.orEmpty()) }
    var selectedGenres by remember(book.bookHash) { mutableStateOf(book.genreList()) }
    var isFinished by remember(book.bookHash) { mutableStateOf(book.isFinished) }
    var finishedYear by remember(book.bookHash) { mutableStateOf(book.finishedYear) }
    var isDnf by remember(book.bookHash) { mutableStateOf(!book.isFinished && book.isDnf) }
    var rating by remember(book.bookHash) { mutableStateOf(BookRatingTags.normalizeRating(book.rating)) }
    var selectedRatingTags by remember(book.bookHash) { mutableStateOf(book.ratingTagList()) }
    var showDeleteDialog by remember(book.bookHash) { mutableStateOf(false) }

    val draftTitleKey = remember(titleDraft, authorDraft) {
        MetadataNormalizer.computeTitleDedupeKey(
            titleDraft.trim().ifBlank { book.title },
            authorDraft.trim().takeIf { it.isNotBlank() }
        )
    }
    val hasTitleCollision = remember(draftTitleKey, existingTitleKeys) {
        draftTitleKey != null && draftTitleKey in existingTitleKeys
    }

    var showCustomYearInput by remember(book.bookHash) { mutableStateOf(false) }
    var customYearText by remember(book.bookHash) { mutableStateOf("") }
    var customYearError by remember(book.bookHash) { mutableStateOf<String?>(null) }

    var customGenreText by remember(book.bookHash) { mutableStateOf("") }

    val catalogGenres = remember(customGenres, selectedGenres) {
        BookGenres.dedupeGenres(BookGenres.STARTER_GENRES + customGenres + selectedGenres)
    }

    val epubSuggestions = remember(book.suggestedGenresJson, selectedGenres) {
        val selectedLower = selectedGenres.map { it.lowercase() }.toSet()
        book.suggestedGenreList().filter { it.lowercase() !in selectedLower }
    }

    val quickYears = remember(currentYear, finishedYear) {
        val base = (currentYear downTo (currentYear - 5)).toMutableList()
        val assigned = finishedYear
        if (assigned != null && assigned !in base) {
            base.add(assigned)
            base.sortDescending()
        }
        base
    }

    fun toggleGenre(genre: String) {
        val exists = selectedGenres.any { it.equals(genre, ignoreCase = true) }
        selectedGenres = if (exists) {
            selectedGenres.filterNot { it.equals(genre, ignoreCase = true) }
        } else {
            BookGenres.dedupeGenres(selectedGenres + genre)
        }
    }

    fun addCustomGenre() {
        val normalized = BookGenres.normalizeGenreInput(customGenreText, catalogGenres) ?: return
        selectedGenres = BookGenres.dedupeGenres(selectedGenres + normalized)
        customGenreText = ""
    }

    fun toggleRatingTag(tag: String) {
        val exists = selectedRatingTags.any { it.equals(tag, ignoreCase = true) }
        selectedRatingTags = if (exists) {
            selectedRatingTags.filterNot { it.equals(tag, ignoreCase = true) }
        } else {
            BookRatingTags.sanitizeTags(selectedRatingTags + tag)
        }
    }

    fun applyCustomYear() {
        val parsed = customYearText.trim().toIntOrNull()
        if (parsed == null || parsed !in 1950..(currentYear + 1)) {
            customYearError = "Enter a year between 1950 and ${currentYear + 1}"
            return
        }
        finishedYear = parsed
        isFinished = true
        isDnf = false
        customYearError = null
        customYearText = ""
        showCustomYearInput = false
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
            // Header
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Edit & Organize Book",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }

            // Section 0: Rename (Title & Author)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = authorDraft,
                    onValueChange = { authorDraft = it },
                    label = { Text("Author") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (hasTitleCollision) {
                    Text(
                        text = "Another book in your library already uses this title and author. Scanning may treat one as a duplicate.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            HorizontalDivider()

            // Section 1: Rating & Impressions
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Rating",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = rating?.let { "$it / 5" } ?: "Unrated",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (rating != null) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                StarRatingRow(
                    rating = rating,
                    onRatingChange = { rating = it },
                    starSize = 32.dp
                )

                Text(
                    text = "Why? (optional)",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                RatingTagPicker(
                    selectedTags = selectedRatingTags,
                    onToggleTag = ::toggleRatingTag
                )
            }

            HorizontalDivider()

            // Section 2: Status & Year Read
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Status & Year Read",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = when {
                            isFinished && finishedYear != null -> "Finished ($finishedYear)"
                            isFinished -> "Finished (Undated)"
                            isDnf -> "Did Not Finish (DNF)"
                            else -> "Not finished"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            isFinished -> MaterialTheme.colorScheme.primary
                            isDnf -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                Text(
                    text = "Tap a year to mark finished, or mark as DNF if you stopped reading.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    quickYears.forEach { year ->
                        val isSelected = isFinished && finishedYear == year
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                finishedYear = year
                                isFinished = true
                                isDnf = false
                                customYearError = null
                            },
                            label = { Text(year.toString()) },
                            leadingIcon = if (isSelected) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else {
                                null
                            }
                        )
                    }
                    AssistChip(
                        onClick = { showCustomYearInput = !showCustomYearInput },
                        label = { Text(if (showCustomYearInput) "Hide custom" else "Other year...") }
                    )
                }

                if (showCustomYearInput) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = customYearText,
                            onValueChange = {
                                customYearText = it.filter { ch -> ch.isDigit() }.take(4)
                                customYearError = null
                            },
                            placeholder = { Text("e.g. 2019") },
                            singleLine = true,
                            isError = customYearError != null,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { applyCustomYear() }),
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(onClick = { applyCustomYear() }) {
                            Text("Set")
                        }
                    }
                    customYearError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                // Remove from year / status options
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isFinished && finishedYear != null) {
                        OutlinedButton(
                            onClick = {
                                isFinished = true
                                finishedYear = null
                            }
                        ) {
                            Text("Remove from $finishedYear (Undated)")
                        }
                    }
                    if (isFinished) {
                        TextButton(
                            onClick = {
                                isFinished = false
                                finishedYear = null
                            }
                        ) {
                            Text("Mark as Unfinished")
                        }
                    } else {
                        TextButton(
                            onClick = {
                                isFinished = true
                                isDnf = false
                                finishedYear = null
                            }
                        ) {
                            Text("Mark Finished (Undated)")
                        }
                    }
                    if (isDnf) {
                        TextButton(
                            onClick = { isDnf = false }
                        ) {
                            Text("Clear DNF")
                        }
                    } else {
                        TextButton(
                            onClick = {
                                isDnf = true
                                isFinished = false
                                finishedYear = null
                            }
                        ) {
                            Text("Mark as DNF")
                        }
                    }
                }
            }

            HorizontalDivider()

            // Section 2: Genres
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Genres",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                // Assigned genres
                if (selectedGenres.isEmpty()) {
                    Text(
                        text = "No genres assigned yet. Pick from below or add your own.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        selectedGenres.forEach { genre ->
                            InputChip(
                                selected = true,
                                onClick = { toggleGenre(genre) },
                                label = { Text(genre) },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remove $genre",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                    }
                }

                // Suggested from EPUB metadata
                if (epubSuggestions.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Suggested from EPUB",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            epubSuggestions.forEach { suggestion ->
                                AssistChip(
                                    onClick = { toggleGenre(suggestion) },
                                    label = { Text(suggestion) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Add,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                )
                            }
                        }
                    }
                }

                // Custom genre input
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = customGenreText,
                        onValueChange = { customGenreText = it },
                        placeholder = { Text("Add custom genre...") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { addCustomGenre() }),
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(
                        onClick = { addCustomGenre() },
                        enabled = customGenreText.isNotBlank()
                    ) {
                        Text("Add")
                    }
                }

                // Starter + custom catalog chips
                Text(
                    text = "Browse genres",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    catalogGenres.forEach { genre ->
                        val isSelected = selectedGenres.any { it.equals(genre, ignoreCase = true) }
                        FilterChip(
                            selected = isSelected,
                            onClick = { toggleGenre(genre) },
                            label = { Text(genre) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            // Footer buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        onSave(
                            BookOrganizationSave(
                                title = titleDraft.trim().ifBlank { book.title },
                                author = authorDraft.trim().takeIf { it.isNotBlank() },
                                genres = selectedGenres,
                                isFinished = isFinished,
                                finishedYear = finishedYear,
                                isDnf = !isFinished && isDnf,
                                rating = BookRatingTags.normalizeRating(rating),
                                ratingTags = BookRatingTags.sanitizeTags(selectedRatingTags)
                            )
                        )
                        onDismiss()
                    },
                    enabled = titleDraft.isNotBlank(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Save")
                }
            }

            if (onDeleteFromLibrary != null) {
                HorizontalDivider()
                OutlinedButton(
                    onClick = { showDeleteDialog = true },
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.size(6.dp))
                    Text("Delete Book")
                }
            }
        }
    }

    if (showDeleteDialog && onDeleteFromLibrary != null) {
        val hasLocalFile = !book.localUri.isNullOrBlank()
        val offerKeepHistory = (book.isFinished || book.isDnf) && hasLocalFile && onRemoveLocalFileOnly != null
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete “${book.title}”?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (hasLocalFile) {
                            "This moves the EPUB to /Books/.trash (kept for 30 days) and removes the book from your library across synced devices. Your reading minutes and streaks stay intact."
                        } else {
                            "This removes the book from your library across synced devices. Your reading minutes and streaks stay intact."
                        }
                    )
                    if (book.isFinished) {
                        Text(
                            text = "Note: This book is marked Finished. Deleting it completely will lower your Finished Books count." +
                                if (offerKeepHistory) " You can remove the local file only to free up storage while keeping it in your Finished history." else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (book.isDnf) {
                        Text(
                            text = "Note: This book is marked DNF." +
                                if (offerKeepHistory) " You can remove the local file only to free up storage while keeping your DNF status and rating history for future recommendations." else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    if (offerKeepHistory) {
                        TextButton(
                            onClick = {
                                showDeleteDialog = false
                                onRemoveLocalFileOnly?.invoke()
                                onDismiss()
                            }
                        ) {
                            Text("Remove File Only (Keep History)")
                        }
                    }
                    TextButton(
                        onClick = {
                            showDeleteDialog = false
                            onDeleteFromLibrary()
                            onDismiss()
                        },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Text(if (offerKeepHistory) "Delete Completely" else "Delete")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
