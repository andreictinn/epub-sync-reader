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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import com.andrei.epubsync.data.model.BookGenres
import java.time.LocalDate

enum class BulkYearAction {
    UNCHANGED,
    SET_YEAR,
    SET_UNDATED,
    MARK_UNFINISHED
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BulkOrganizeSheet(
    selectedCount: Int,
    presentGenresOnSelection: List<String>,
    customGenres: List<String>,
    onDismiss: () -> Unit,
    onApply: (
        addGenres: List<String>,
        removeGenres: List<String>,
        yearAction: BulkYearAction,
        targetYear: Int?
    ) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val currentYear = remember { LocalDate.now().year }

    var addGenres by remember { mutableStateOf<List<String>>(emptyList()) }
    var removeGenres by remember { mutableStateOf<List<String>>(emptyList()) }
    var yearAction by remember { mutableStateOf(BulkYearAction.UNCHANGED) }
    var targetYear by remember { mutableStateOf<Int?>(null) }

    var showCustomYear by remember { mutableStateOf(false) }
    var customYearText by remember { mutableStateOf("") }
    var customYearError by remember { mutableStateOf<String?>(null) }
    var customGenreText by remember { mutableStateOf("") }

    val catalogGenres = remember(customGenres, addGenres) {
        BookGenres.dedupeGenres(BookGenres.STARTER_GENRES + customGenres + addGenres)
    }

    val quickYears = remember(currentYear, targetYear) {
        val list = (currentYear downTo (currentYear - 5)).toMutableList()
        val chosen = targetYear
        if (chosen != null && chosen !in list) {
            list.add(chosen)
            list.sortDescending()
        }
        list
    }

    fun toggleAddGenre(genre: String) {
        val exists = addGenres.any { it.equals(genre, ignoreCase = true) }
        addGenres = if (exists) {
            addGenres.filterNot { it.equals(genre, ignoreCase = true) }
        } else {
            removeGenres = removeGenres.filterNot { it.equals(genre, ignoreCase = true) }
            BookGenres.dedupeGenres(addGenres + genre)
        }
    }

    fun toggleRemoveGenre(genre: String) {
        val exists = removeGenres.any { it.equals(genre, ignoreCase = true) }
        removeGenres = if (exists) {
            removeGenres.filterNot { it.equals(genre, ignoreCase = true) }
        } else {
            addGenres = addGenres.filterNot { it.equals(genre, ignoreCase = true) }
            BookGenres.dedupeGenres(removeGenres + genre)
        }
    }

    fun addCustomGenre() {
        val normalized = BookGenres.normalizeGenreInput(customGenreText, catalogGenres) ?: return
        removeGenres = removeGenres.filterNot { it.equals(normalized, ignoreCase = true) }
        addGenres = BookGenres.dedupeGenres(addGenres + normalized)
        customGenreText = ""
    }

    fun applyCustomYear() {
        val parsed = customYearText.trim().toIntOrNull()
        if (parsed == null || parsed !in 1950..(currentYear + 1)) {
            customYearError = "Enter a year between 1950 and ${currentYear + 1}"
            return
        }
        yearAction = BulkYearAction.SET_YEAR
        targetYear = parsed
        customYearError = null
        customYearText = ""
        showCustomYear = false
    }

    val hasAnyChange = addGenres.isNotEmpty() ||
        removeGenres.isNotEmpty() ||
        yearAction != BulkYearAction.UNCHANGED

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
                    text = "Bulk Organize ($selectedCount ${if (selectedCount == 1) "book" else "books"})",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Apply genre or Year Read changes to all selected books at once.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider()

            // Section 1: Year Read
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Year Read",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = yearAction == BulkYearAction.UNCHANGED,
                        onClick = {
                            yearAction = BulkYearAction.UNCHANGED
                            targetYear = null
                        },
                        label = { Text("Don't change") }
                    )
                    quickYears.forEach { y ->
                        val selected = yearAction == BulkYearAction.SET_YEAR && targetYear == y
                        FilterChip(
                            selected = selected,
                            onClick = {
                                yearAction = BulkYearAction.SET_YEAR
                                targetYear = y
                            },
                            label = { Text(y.toString()) },
                            leadingIcon = if (selected) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else {
                                null
                            }
                        )
                    }
                    AssistChip(
                        onClick = { showCustomYear = !showCustomYear },
                        label = { Text(if (showCustomYear) "Hide custom" else "Other year...") }
                    )
                    FilterChip(
                        selected = yearAction == BulkYearAction.SET_UNDATED,
                        onClick = {
                            yearAction = BulkYearAction.SET_UNDATED
                            targetYear = null
                        },
                        label = { Text("Finished (Undated)") }
                    )
                    FilterChip(
                        selected = yearAction == BulkYearAction.MARK_UNFINISHED,
                        onClick = {
                            yearAction = BulkYearAction.MARK_UNFINISHED
                            targetYear = null
                        },
                        label = { Text("Mark Unfinished") }
                    )
                }

                if (showCustomYear) {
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
            }

            HorizontalDivider()

            // Section 2: Add Genres
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Add Genres",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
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
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    catalogGenres.forEach { genre ->
                        val selected = addGenres.any { it.equals(genre, ignoreCase = true) }
                        FilterChip(
                            selected = selected,
                            onClick = { toggleAddGenre(genre) },
                            label = { Text(genre) }
                        )
                    }
                }
            }

            // Section 3: Remove Genres (only if selected books have genres)
            if (presentGenresOnSelection.isNotEmpty()) {
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Remove Genres",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        presentGenresOnSelection.forEach { genre ->
                            val selected = removeGenres.any { it.equals(genre, ignoreCase = true) }
                            FilterChip(
                                selected = selected,
                                onClick = { toggleRemoveGenre(genre) },
                                label = { Text("Remove $genre") }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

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
                        onApply(addGenres, removeGenres, yearAction, targetYear)
                        onDismiss()
                    },
                    enabled = hasAnyChange,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Apply to $selectedCount")
                }
            }
        }
    }
}
