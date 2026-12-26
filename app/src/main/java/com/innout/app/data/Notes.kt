package com.innout.app.data

import java.time.LocalDate

/**
 * A note or a dated occasion (birthday, bill due, appointment) with an optional reminder.
 *
 * [dateEpochDay] is the day it belongs to. [reminderMillis] is the exact instant to notify;
 * null means no reminder. [isYearly] makes the occasion recur every year — the reminder
 * worker rolls it forward rather than treating it as one-shot.
 */
data class Note(
    val id: String,
    val title: String,
    val body: String?,
    val dateEpochDay: Long,
    val reminderMillis: Long?,
    val isYearly: Boolean,
    val isDone: Boolean,
    val colorHex: String,
    val iconKey: String,
    val createdAtMillis: Long,
) {
    val date: LocalDate get() = LocalDate.ofEpochDay(dateEpochDay)

    val hasReminder: Boolean get() = reminderMillis != null

    /** Days from today until this note's date; negative when it is in the past. */
    fun daysFrom(today: LocalDate): Long = dateEpochDay - today.toEpochDay()

    /**
     * The occurrence of this note that is relevant on [today]: for a yearly occasion that has
     * already passed this year, that is next year's date. Otherwise the note's own date.
     */
    fun effectiveDate(today: LocalDate): LocalDate {
        if (!isYearly) return date
        val thisYear = date.withYear(today.year)
        return if (thisYear.isBefore(today)) thisYear.plusYears(1) else thisYear
    }

    /** Milliseconds until the next reminder, or null when no reminder is pending. */
    fun nextReminderMillis(fromMillis: Long): Long? {
        val at = reminderMillis ?: return null
        return if (at > fromMillis) at else null
    }

    companion object {
        const val DEFAULT_COLOR = "#4A74C4"
        const val DEFAULT_ICON = "calendar"

        /** Colour options offered when creating a note. */
        val colorChoices: List<String> = listOf(
            "#4A74C4", "#3B9E6D", "#CC8844", "#C75875", "#945EC2", "#458FAF", "#717B8A",
        )

        /** Icon options offered when creating a note. */
        val iconChoices: List<String> = listOf(
            "calendar", "gift", "heart", "bell", "cake", "work", "home", "book", "more",
        )
    }
}

/**
 * Pure-Kotlin reminder timing. Kept free of Android imports so it is unit-testable on the
 * JVM alongside [NotesOrganizer]; the WorkManager scheduler delegates to it.
 */
object NoteReminders {
    /**
     * The next instant this note should fire at.
     *
     * Returns null when a one-shot reminder is already in the past. For a yearly occasion the
     * date rolls forward year by year, so a birthday set in 2026 keeps firing every year.
     */
    fun nextReminderAtMillis(note: Note, fromMillis: Long = System.currentTimeMillis()): Long? {
        val at = note.reminderMillis ?: return null
        if (at > fromMillis) return at
        if (!note.isYearly) return null

        val zone = java.time.ZoneId.systemDefault()
        var next = java.time.Instant.ofEpochMilli(at).atZone(zone)
        // Bounded loop: 100 years is far beyond any occasion a user would set.
        repeat(100) {
            next = next.plusYears(1)
            if (next.toInstant().toEpochMilli() > fromMillis) return next.toInstant().toEpochMilli()
        }
        return null
    }
}

/** How a note is grouped on the Notes screen. */
enum class NoteBucket(val displayName: String) {
    OVERDUE("Overdue"),
    TODAY("Today"),
    UPCOMING("Upcoming"),
    LATER("Later"),
    DONE("Done"),
}

/**
 * Pure-Kotlin helpers for ordering and grouping notes. No Android dependencies, so these are
 * unit-testable on the JVM like [AnalyticsCalculator] and [BalanceCalculator].
 */
object NotesOrganizer {

    /**
     * Notes sorted the way the Notes screen shows them: overdue first, then today, then the
     * nearest upcoming date. Done notes sink to the bottom. Pinned-looking urgency is handled
     * purely by date so the ordering stays predictable.
     */
    fun sort(notes: List<Note>, today: LocalDate): List<Note> =
        notes.sortedWith(
            compareBy<Note> { if (it.isDone) 1 else 0 }
                .thenBy { it.effectiveDate(today).toEpochDay() }
                .thenByDescending { it.createdAtMillis }
                .thenBy { it.title.lowercase() }
        )

    /** Bucket for one note relative to [today]. */
    fun bucketOf(note: Note, today: LocalDate): NoteBucket = when {
        note.isDone -> NoteBucket.DONE
        note.effectiveDate(today).isBefore(today) -> NoteBucket.OVERDUE
        note.effectiveDate(today) == today -> NoteBucket.TODAY
        note.effectiveDate(today).isBefore(today.plusDays(7)) -> NoteBucket.UPCOMING
        else -> NoteBucket.LATER
    }

    /** Groups notes by bucket, preserving the order from [sort]. */
    fun grouped(notes: List<Note>, today: LocalDate): List<Pair<NoteBucket, List<Note>>> {
        val ordered = sort(notes, today)
        return NoteBucket.entries.mapNotNull { bucket ->
            val items = ordered.filter { bucketOf(it, today) == bucket }
            if (items.isEmpty()) null else bucket to items
        }
    }

    /** The next notes with a pending reminder, soonest first. */
    fun upcomingReminders(notes: List<Note>, fromMillis: Long, limit: Int = 10): List<Note> =
        notes.mapNotNull { note -> note.nextReminderMillis(fromMillis)?.let { note to it } }
            .sortedBy { it.second }
            .take(limit)
            .map { it.first }
}
