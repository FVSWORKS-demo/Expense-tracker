package com.innout.app.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.innout.app.MainViewModel
import com.innout.app.data.Note
import com.innout.app.data.NotesOrganizer
import com.innout.app.ui.components.AppIcons
import com.innout.app.ui.components.EmptyNote
import com.innout.app.ui.components.SectionCard
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val noteDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

/** Parses `#RRGGBB`, falling back to a neutral tone for anything unexpected. */
internal fun parseNoteColor(hex: String): Color {
    val clean = hex.removePrefix("#")
    if (clean.length != 6) return Color(0xFF4A74C4)
    return runCatching { Color(clean.toLong(16) or 0xFF000000) }.getOrDefault(Color(0xFF4A74C4))
}

/**
 * The centred Notes tab: dated notes, occasions and reminders, grouped by urgency so the
 * nearest thing is always at the top.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(
    vm: MainViewModel,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
) {
    val notes by vm.notes.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    val grouped = remember(notes, today) { NotesOrganizer.grouped(notes, today) }
    val pendingReminders = remember(notes) {
        notes.count { it.hasReminder && !it.isDone }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Notes") },
                actions = {
                    IconButton(onClick = onAdd) {
                        Icon(Icons.Rounded.Add, contentDescription = "Add note")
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
            if (notes.isEmpty()) {
                SectionCard {
                    EmptyNote("No notes yet — tap + to add one")
                    Text(
                        "Keep birthdays, bill dates, reminders and anything else you want to remember on a particular day.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            } else {
                if (pendingReminders > 0) {
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.Notifications,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                "  $pendingReminders reminder${if (pendingReminders == 1) "" else "s"} scheduled",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                grouped.forEach { (bucket, items) ->
                    SectionCard(title = bucket.displayName) {
                        items.forEachIndexed { index, note ->
                            if (index > 0) {
                                androidx.compose.material3.HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 4.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                )
                            }
                            NoteRow(
                                note = note,
                                today = today,
                                onClick = { onEdit(note.id) },
                                onToggleDone = { vm.setNoteDone(note.id, !note.isDone) },
                                onDelete = { vm.deleteNote(note.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NoteRow(
    note: Note,
    today: LocalDate,
    onClick: () -> Unit,
    onToggleDone: () -> Unit,
    onDelete: () -> Unit,
) {
    val accent = parseNoteColor(note.colorHex)
    val effective = note.effectiveDate(today)
    val days = effective.toEpochDay() - today.toEpochDay()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .background(accent.copy(alpha = 0.16f), RoundedCornerShape(11.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                AppIcons.vector(note.iconKey),
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp),
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                note.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (note.isDone) TextDecoration.LineThrough else null,
                color = if (note.isDone) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.onSurface,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    effective.format(noteDateFormatter),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (note.isYearly) {
                    Text("· yearly", style = MaterialTheme.typography.bodySmall, color = accent)
                }
                if (note.hasReminder && !note.isDone) {
                    Icon(
                        Icons.Rounded.Notifications,
                        contentDescription = "Reminder set",
                        tint = accent,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
            if (!note.body.isNullOrBlank()) {
                Text(
                    note.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (!note.isDone && days in -3..3) {
            Surface(
                shape = CircleShape,
                color = accent.copy(alpha = 0.14f),
            ) {
                Text(
                    when {
                        days == 0L -> "today"
                        days == 1L -> "tomorrow"
                        days == -1L -> "yesterday"
                        days > 0 -> "in ${days}d"
                        else -> "${-days}d ago"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }

        IconButton(onClick = onToggleDone, modifier = Modifier.size(34.dp)) {
            Icon(
                Icons.Rounded.CheckCircle,
                contentDescription = if (note.isDone) "Mark as not done" else "Mark as done",
                tint = if (note.isDone) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
            Icon(
                Icons.Rounded.Delete,
                contentDescription = "Delete note",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

