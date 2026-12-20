package com.example

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import com.example.data.AppDatabase
import com.example.reminder.RecurrenceRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "BootReceiver"
        val HANDLED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON"
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in HANDLED_ACTIONS) return

        Log.d(TAG, "Received system action: $action. Restoring scheduled reminders and pinned notes.")
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = powerManager?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "pinotes:boot_wakelock"
        )?.apply {
            setReferenceCounted(false)
            acquire(20_000L)
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AppDatabase.getDatabase(context)
                val noteDao = db.noteDao()
                val allNotes = noteDao.getAllNotesDirect()
                val now = System.currentTimeMillis()

                for (note in allNotes) {
                    if (note.deletedAt != null || note.isArchived) continue

                    // 1. Re-pin persistent notes if active
                    if (note.isPersistentNotification) {
                        MainActivity.companionPushNoteNotificationSuspend(context, note)
                    }

                    // 2. Re-register scheduled reminders
                    if (note.isScheduled && note.scheduledTime != null) {
                        if (note.scheduledTime > now) {
                            NotificationScheduler.scheduleAtTime(context, note.id, note.scheduledTime)
                            Log.d(TAG, "Rescheduled future alarm for note ${note.id} at ${note.scheduledTime}")
                        } else {
                            // Reminder was due while device was powered off / clock changed
                            MainActivity.companionPushNoteNotificationSuspend(context, note)
                            if (RecurrenceRule.isRepeating(note.repeatFrequency)) {
                                val updated = RecurrenceRule.advanceNoteAfterFire(note, now)
                                noteDao.updateNote(updated)
                                if (updated.isScheduled && updated.scheduledTime != null) {
                                    NotificationScheduler.scheduleAtTime(context, updated.id, updated.scheduledTime)
                                } else {
                                    NotificationScheduler.cancel(context, note.id)
                                }
                            } else {
                                // One-time reminder that expired while device was off
                                val updated = note.copy(isScheduled = false, scheduledTime = null)
                                noteDao.updateNote(updated)
                                NotificationScheduler.cancel(context, note.id)
                            }
                        }
                    }
                }
            } catch (e: Throwable) {
                Log.e(TAG, "Error in BootReceiver: ${e.message}", e)
            } finally {
                try {
                    if (wakeLock?.isHeld == true) wakeLock.release()
                } catch (_: Exception) {}
                pendingResult.finish()
            }
        }
    }
}
