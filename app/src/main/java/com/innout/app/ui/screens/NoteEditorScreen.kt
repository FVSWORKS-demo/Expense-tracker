package com.innout.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.innout.app.MainViewModel
import com.innout.app.data.Note
import com.innout.app.ui.components.AppIcons
import com.innout.app.ui.components.SectionCard
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID

private val editorDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)

/**
 * Create or edit one note / dated occasion.
 *
 * A note is always tied to a date. Turning on "Remind me" attaches a time to that date, and
 * "Repeats every year" makes it an occasion that keeps coming back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorScreen(
    vm: MainViewModel,
    noteId: String?,
    onClose: () -> Unit,
) {
    val notes by vm.notes.collectAsStateWithLifecycle()
    val existing = noteId?.let { id -> notes.firstOrNull { it.id == id } }

    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var dateEpochDay by rememberSaveable { mutableStateOf(LocalDate.now().toEpochDay()) }
    var reminderEnabled by rememberSaveable { mutableStateOf(false) }
    var reminderHour by rememberSaveable { mutableIntStateOf(9) }
    var reminderMinute by rememberSaveable { mutableIntStateOf(0) }
    var isYearly by rememberSaveable { mutableStateOf(false) }
    var colorHex by rememberSaveable { mutableStateOf(Note.DEFAULT_COLOR) }
    var iconKey by rememberSaveable { mutableStateOf(Note.DEFAULT_ICON) }
    var isDone by rememberSaveable { mutableStateOf(false) }

    // The notes flow is async, so fill the form in once the note actually arrives.
    LaunchedEffect(existing?.id) {
        val note = existing ?: return@LaunchedEffect
        title = note.title
        body = note.body ?: ""
        dateEpochDay = note.dateEpochDay
        reminderEnabled = note.hasReminder
        note.reminderMillis?.let { millis ->
            val time = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
            reminderHour = time.hour
            reminderMinute = time.minute
        }
        isYearly = note.isYearly
        colorHex = note.colorHex
        iconKey = note.iconKey
        isDone = note.isDone
    }

    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var showError by remember { mutableStateOf(false) }

    val date = LocalDate.ofEpochDay(dateEpochDay)

    fun reminderMillisOrNull(): Long? {
        if (!reminderEnabled) return null
        return date.atTime(reminderHour, reminderMinute)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (noteId == null) "New Note" else "Edit Note") },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Close")
                    }
                },
                actions = {
                    if (noteId != null && existing != null) {
                        IconButton(onClick = {
                            vm.deleteNote(existing.id)
                            onClose()
                        }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete note")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SectionCard {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Note (optional)") },
                    minLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                )
            }

            SectionCard(title = "Date") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text(date.format(editorDateFormatter), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (isYearly) "Repeats every year" else "One-time date",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { showDatePicker = true }) { Text("Change") }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Repeats every year", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "For birthdays and anniversaries — the reminder rolls forward automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = isYearly, onCheckedChange = { isYearly = it })
                }
            }

            SectionCard(title = "Reminder") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Remind me", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (reminderEnabled) {
                                "At %02d:%02d on the note's date".format(reminderHour, reminderMinute)
                            } else {
                                "No notification for this note"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = reminderEnabled, onCheckedChange = { reminderEnabled = it })
                }
                if (reminderEnabled) {
                    TextButton(onClick = { showTimePicker = true }) { Text("Change reminder time") }
                }
            }

            SectionCard(title = "Colour") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Note.colorChoices.forEach { hex ->
                        val colour = parseNoteColor(hex)
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .background(colour, CircleShape)
                                .border(
                                    width = if (hex == colorHex) 2.5.dp else 0.dp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    shape = CircleShape,
                                )
                                .clickable { colorHex = hex },
                        )
                    }
                }
            }

            SectionCard(title = "Icon") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Note.iconChoices.forEach { key ->
                        val selected = key == iconKey
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .background(
                                    if (selected) parseNoteColor(colorHex).copy(alpha = 0.18f)
                                    else MaterialTheme.colorScheme.surfaceContainerHighest,
                                    RoundedCornerShape(12.dp),
                                )
                                .clickable { iconKey = key },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                AppIcons.vector(key),
                                contentDescription = key,
                                tint = if (selected) parseNoteColor(colorHex)
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            if (noteId != null) {
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Mark as done", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Done notes sink to the bottom of the list.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = isDone, onCheckedChange = { isDone = it })
                    }
                }
            }

            Button(
                onClick = {
                    if (title.isBlank()) {
                        showError = true
                    } else {
                        vm.saveNote(
                            Note(
                                id = existing?.id ?: UUID.randomUUID().toString(),
                                title = title.trim(),
                                body = body.trim().ifEmpty { null },
                                dateEpochDay = dateEpochDay,
                                reminderMillis = reminderMillisOrNull(),
                                isYearly = isYearly,
                                isDone = isDone,
                                colorHex = colorHex,
                                iconKey = iconKey,
                                createdAtMillis = existing?.createdAtMillis ?: System.currentTimeMillis(),
                            )
                        )
                        onClose()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (existing == null) "Save note" else "Save changes")
            }

            if (showError) {
                Text(
                    "Give the note a title first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    if (showDatePicker) {
        // Material 3 DatePicker works in UTC-midnight milliseconds, not the device time zone.
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        dateEpochDay = Instant.ofEpochMilli(millis)
                            .atZone(ZoneOffset.UTC)
                            .toLocalDate()
                            .toEpochDay()
                    }
                    showDatePicker = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (showTimePicker) {
        val timeState = rememberTimePickerState(initialHour = reminderHour, initialMinute = reminderMinute)
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Reminder time") },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                TextButton(onClick = {
                    reminderHour = timeState.hour
                    reminderMinute = timeState.minute
                    showTimePicker = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("Cancel") }
            },
        )
    }
}
