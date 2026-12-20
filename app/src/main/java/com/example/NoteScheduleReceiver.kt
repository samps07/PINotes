package com.example

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import com.example.data.AppDatabase
import com.example.data.NoteRepository
import com.example.reminder.RecurrenceRule
import com.example.sync.SyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class NoteScheduleReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "NoteScheduleReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val noteId = intent.getIntExtra("note_id", -1)
        if (noteId == -1) return

        Log.d(TAG, "Alarm triggered for note ID $noteId")
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = powerManager?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "pinotes:reminder_wakelock_$noteId"
        )?.apply {
            setReferenceCounted(false)
            acquire(15_000L)
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AppDatabase.getDatabase(context)
                val noteDao = db.noteDao()
                val note = noteDao.getNoteById(noteId)

                if (note != null && note.deletedAt == null && !note.isArchived) {
                    val currentTime = System.currentTimeMillis()

                    // 1. Build & post notification completely BEFORE finishing the BroadcastReceiver
                    MainActivity.companionPushNoteNotificationSuspend(context, note)

                    // 2. Advance repeating rule or finalize one-time reminder
                    if (note.isScheduled && RecurrenceRule.isRepeating(note.repeatFrequency)) {
                        val updatedNote = RecurrenceRule.advanceNoteAfterFire(note, currentTime)
                        noteDao.updateNote(updatedNote)

                        if (updatedNote.isScheduled && updatedNote.scheduledTime != null) {
                            NotificationScheduler.scheduleAtTime(context, updatedNote.id, updatedNote.scheduledTime)
                            Log.d(TAG, "Scheduled next repeating alarm for note $noteId at ${updatedNote.scheduledTime}")
                        } else {
                            NotificationScheduler.cancel(context, note.id)
                            Log.d(TAG, "Completed repeating reminder series for note $noteId")
                        }
                    } else {
                        // One-time reminder finished
                        val updatedNote = note.copy(
                            isScheduled = false,
                            scheduledTime = null,
                            timestamp = currentTime
                        )
                        noteDao.updateNote(updatedNote)
                        NotificationScheduler.cancel(context, note.id)
                        Log.d(TAG, "Completed one-time reminder for note $noteId")
                    }

                    SyncManager.triggerSyncNow(context, NoteRepository(noteDao))
                    com.example.widget.NotesWidgetProvider.updateAllWidgets(context)
                }
            } catch (e: Throwable) {
                Log.e(TAG, "Error handling note schedule alarm: ${e.message}", e)
            } finally {
                try {
                    if (wakeLock?.isHeld == true) wakeLock.release()
                } catch (_: Exception) {}
                pendingResult.finish()
            }
        }
    }
}
