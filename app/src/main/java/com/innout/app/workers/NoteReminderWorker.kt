package com.innout.app.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.innout.app.data.InNOutRepository
import com.innout.app.data.Note
import com.innout.app.data.NoteReminders
import com.innout.app.notifications.NotificationHelper
import java.util.concurrent.TimeUnit

/**
 * Posts a note reminder and, for yearly occasions, rolls the reminder forward another year.
 *
 * Each note owns one uniquely-named work item, so saving a note replaces its old reminder
 * instead of stacking duplicates.
 */
class NoteReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val noteId = inputData.getString(KEY_NOTE_ID) ?: return Result.success()
        val repo = InNOutRepository.get(applicationContext)
        val note = repo.noteById(noteId) ?: return Result.success()

        NotificationHelper.postNoteReminder(applicationContext, note)
        NoteReminderScheduler.reschedule(applicationContext, note)
        return Result.success()
    }

    companion object {
        internal const val KEY_NOTE_ID = "noteId"
    }
}

object NoteReminderScheduler {

    /** Every note gets its own unique work name so reminders never collide. */
    private fun workName(noteId: String) = "innout_note_reminder_$noteId"

    fun cancel(context: Context, noteId: String) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(workName(noteId))
    }

    /** Installs, replaces, or clears the reminder for one note. */
    fun sync(context: Context, note: Note) {
        if (note.reminderMillis == null) {
            cancel(context, note.id)
            return
        }
        scheduleAt(context, note.id, NoteReminders.nextReminderAtMillis(note) ?: return)
    }

    /**
     * Re-arms a reminder after it has just fired. One-shot notes stop here; yearly occasions
     * keep going for as long as the note exists.
     */
    fun reschedule(context: Context, note: Note) {
        val next = NoteReminders.nextReminderAtMillis(note, System.currentTimeMillis()) ?: run {
            cancel(context, note.id)
            return
        }
        scheduleAt(context, note.id, next)
    }

    private fun scheduleAt(context: Context, noteId: String, atMillis: Long) {
        val delay = (atMillis - System.currentTimeMillis()).coerceAtLeast(60_000L)
        val request = OneTimeWorkRequestBuilder<NoteReminderWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(NoteReminderWorker.KEY_NOTE_ID to noteId))
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            workName(noteId),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }
}
