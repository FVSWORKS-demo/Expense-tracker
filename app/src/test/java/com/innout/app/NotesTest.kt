package com.innout.app

import com.innout.app.data.Note
import com.innout.app.data.NoteBucket
import com.innout.app.data.NoteReminders
import com.innout.app.data.NotesOrganizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Covers note ordering/grouping and the yearly reminder rollover that keeps occasions
 * firing across years.
 */
class NotesTest {

    private val zone: ZoneId = ZoneId.systemDefault()

    private fun note(
        id: String,
        date: LocalDate,
        title: String = id,
        isDone: Boolean = false,
        isYearly: Boolean = false,
        reminderAt: LocalDateTime? = null,
        createdAtMillis: Long = 0L,
    ) = Note(
        id = id,
        title = title,
        body = null,
        dateEpochDay = date.toEpochDay(),
        reminderMillis = reminderAt?.atZone(zone)?.toInstant()?.toEpochMilli(),
        isYearly = isYearly,
        isDone = isDone,
        colorHex = Note.DEFAULT_COLOR,
        iconKey = Note.DEFAULT_ICON,
        createdAtMillis = createdAtMillis,
    )

    // ---------------------------------------------------------------- ordering & buckets

    @Test
    fun bucketsReflectDistanceFromToday() {
        val today = LocalDate.of(2026, 6, 15)
        assertEquals(NoteBucket.OVERDUE, NotesOrganizer.bucketOf(note("a", today.minusDays(3)), today))
        assertEquals(NoteBucket.TODAY, NotesOrganizer.bucketOf(note("b", today), today))
        assertEquals(NoteBucket.UPCOMING, NotesOrganizer.bucketOf(note("c", today.plusDays(3)), today))
        assertEquals(NoteBucket.LATER, NotesOrganizer.bucketOf(note("d", today.plusDays(30)), today))
        assertEquals(NoteBucket.DONE, NotesOrganizer.bucketOf(note("e", today, isDone = true), today))
    }

    @Test
    fun sortPutsNearestFirstAndSinksDoneNotes() {
        val today = LocalDate.of(2026, 6, 15)
        val notes = listOf(
            note("later", today.plusDays(30)),
            note("done", today.plusDays(1), isDone = true),
            note("overdue", today.minusDays(2)),
            note("today", today),
        )
        val ordered = NotesOrganizer.sort(notes, today).map { it.id }
        assertEquals(listOf("overdue", "today", "later", "done"), ordered)
    }

    @Test
    fun groupedSkipsEmptyBucketsAndKeepsOrder() {
        val today = LocalDate.of(2026, 6, 15)
        val notes = listOf(
            note("today", today),
            note("far", today.plusDays(40)),
        )
        val grouped = NotesOrganizer.grouped(notes, today)
        assertEquals(listOf(NoteBucket.TODAY, NoteBucket.LATER), grouped.map { it.first })
        assertEquals(listOf("today"), grouped[0].second.map { it.id })
        assertEquals(listOf("far"), grouped[1].second.map { it.id })
    }

    // ---------------------------------------------------------------- yearly occasions

    @Test
    fun yearlyOccasionRollsForwardOnceItHasPassed() {
        val today = LocalDate.of(2026, 12, 26)
        val birthday = note("bday", LocalDate.of(2026, 3, 15), isYearly = true)
        // March 2026 is gone, so the next occurrence is March 2027.
        assertEquals(LocalDate.of(2027, 3, 15), birthday.effectiveDate(today))
    }

    @Test
    fun yearlyOccasionStillThisYearHasNotPassed() {
        val today = LocalDate.of(2026, 1, 10)
        val birthday = note("bday", LocalDate.of(2026, 3, 15), isYearly = true)
        assertEquals(LocalDate.of(2026, 3, 15), birthday.effectiveDate(today))
    }

    @Test
    fun nonYearlyNoteKeepsItsOwnDate() {
        val today = LocalDate.of(2026, 12, 26)
        val oneShot = note("once", LocalDate.of(2026, 3, 15), isYearly = false)
        assertEquals(LocalDate.of(2026, 3, 15), oneShot.effectiveDate(today))
    }

    // ---------------------------------------------------------------- reminder scheduling

    @Test
    fun pastOneShotReminderDoesNotReschedule() {
        val note = note(
            "once",
            LocalDate.of(2026, 3, 15),
            isYearly = false,
            reminderAt = LocalDateTime.of(2026, 3, 15, 9, 0),
        )
        val after = LocalDateTime.of(2026, 3, 15, 10, 0).atZone(zone).toInstant().toEpochMilli()
        assertNull(NoteReminders.nextReminderAtMillis(note, after))
    }

    @Test
    fun futureReminderIsReturnedUnchanged() {
        val at = LocalDateTime.of(2026, 3, 15, 9, 0)
        val note = note("once", at.toLocalDate(), isYearly = false, reminderAt = at)
        val before = LocalDateTime.of(2026, 3, 14, 9, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(at.atZone(zone).toInstant().toEpochMilli(), NoteReminders.nextReminderAtMillis(note, before))
    }

    @Test
    fun yearlyReminderRollsToTheNextYear() {
        val at = LocalDateTime.of(2026, 3, 15, 9, 0)
        val note = note("bday", at.toLocalDate(), isYearly = true, reminderAt = at)
        val after = LocalDateTime.of(2026, 3, 15, 10, 0).atZone(zone).toInstant().toEpochMilli()

        val next = NoteReminders.nextReminderAtMillis(note, after)
        assertNotNull(next)
        val nextDate = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(next!!), zone).toLocalDate()
        assertEquals(LocalDate.of(2027, 3, 15), nextDate)
    }

    @Test
    fun noteWithoutReminderReturnsNull() {
        val note = note("plain", LocalDate.of(2026, 3, 15), reminderAt = null)
        assertNull(NoteReminders.nextReminderAtMillis(note, 0L))
    }

    // ---------------------------------------------------------------- reminders listing

    @Test
    fun upcomingRemindersAreSortedSoonestFirst() {
        val first = LocalDateTime.of(2026, 3, 15, 9, 0)
        val second = LocalDateTime.of(2026, 3, 15, 10, 0)
        val past = LocalDateTime.of(2026, 3, 14, 7, 0)
        val notes = listOf(
            note("later", second.toLocalDate(), reminderAt = second),
            note("sooner", first.toLocalDate(), reminderAt = first),
            note("stale", past.toLocalDate(), reminderAt = past),
        )
        val from = LocalDateTime.of(2026, 3, 14, 8, 0).atZone(zone).toInstant().toEpochMilli()
        val upcoming = NotesOrganizer.upcomingReminders(notes, from).map { it.id }
        assertEquals(listOf("sooner", "later"), upcoming)
    }

    @Test
    fun daysFromMeasuresAgainstToday() {
        val today = LocalDate.of(2026, 6, 15)
        assertEquals(5L, note("a", today.plusDays(5)).daysFrom(today))
        assertEquals(-2L, note("b", today.minusDays(2)).daysFrom(today))
        assertTrue(note("c", today).daysFrom(today) == 0L)
    }
}
