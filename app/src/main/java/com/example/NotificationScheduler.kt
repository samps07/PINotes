package com.example

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import com.example.data.AppDatabase
import com.example.data.Note
import com.example.reminder.RecurrenceRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

object NotificationScheduler {
    private const val TAG = "NotificationScheduler"

    private fun buildAlarmIntent(context: Context, noteId: Int, triggerTime: Long): Intent {
        return Intent(context, NoteScheduleReceiver::class.java).apply {
            action = "com.example.ACTION_NOTE_SCHEDULE_ALARM"
            data = Uri.parse("pinotes://reminder/$noteId")
            putExtra("note_id", noteId)
            putExtra("scheduled_time", triggerTime)
        }
    }

    private fun buildShowAppIntent(context: Context, noteId: Int): PendingIntent {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_note_id", noteId)
        }
        return PendingIntent.getActivity(
            context,
            noteId + 500_000,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            alarmManager?.canScheduleExactAlarms() ?: false
        } else {
            true
        }
    }

    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Error opening exact alarm settings: ${e.message}")
            }
        }
    }

    /**
     * Schedules the next alarm for [note] using [RecurrenceRule] for DST- and calendar-safe
     * calculation. Returns true if an alarm was registered with AlarmManager.
     */
    fun schedule(context: Context, note: Note): Boolean {
        if (!note.isScheduled || note.scheduledTime == null || note.deletedAt != null || note.isArchived) {
            cancel(context, note.id)
            return false
        }

        val triggerTime = note.scheduledTime
        val now = System.currentTimeMillis()

        if (triggerTime <= now) {
            val rule = RecurrenceRule.decode(
                rawFrequency = note.repeatFrequency,
                legacyIntervalMinutes = note.repeatIntervalMinutes,
                legacyUntilTime = note.repeatUntilTime,
                anchorTime = triggerTime
            )
            if (rule != null) {
                val nextTrigger = RecurrenceRule.computeNextOccurrenceAfter(
                    lastScheduledTime = triggerTime,
                    rule = rule,
                    nowMillis = now
                )
                return if (nextTrigger != null) {
                    scheduleAtTime(context, note.id, nextTrigger)
                } else {
                    cancel(context, note.id)
                    false
                }
            } else {
                cancel(context, note.id)
                return false
            }
        }

        return scheduleAtTime(context, note.id, triggerTime)
    }

    /**
     * Uses AlarmManager.setAlarmClock for exact, Doze-proof, OEM-resilient reminder delivery
     * when exact alarms are allowed. Falls back cleanly to setExactAndAllowWhileIdle, then
     * setAndAllowWhileIdle if restricted by the OS.
     */
    fun scheduleAtTime(context: Context, noteId: Int, triggerTime: Long): Boolean {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        val intent = buildAlarmIntent(context, noteId, triggerTime)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            noteId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val safeTrigger = maxOf(triggerTime, System.currentTimeMillis() + 500L)
        val canExact = canScheduleExactAlarms(context)

        return try {
            if (canExact) {
                try {
                    val showIntent = buildShowAppIntent(context, noteId)
                    val clockInfo = AlarmManager.AlarmClockInfo(safeTrigger, showIntent)
                    alarmManager.setAlarmClock(clockInfo, pendingIntent)
                    Log.d(TAG, "Scheduled AlarmClock reminder for note $noteId at $safeTrigger")
                } catch (sec: SecurityException) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        safeTrigger,
                        pendingIntent
                    )
                    Log.d(TAG, "Fallback setExactAndAllowWhileIdle for note $noteId at $safeTrigger")
                }
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    safeTrigger,
                    pendingIntent
                )
                Log.i(TAG, "Exact alarm permission missing; scheduled inexact idle alarm for note $noteId at $safeTrigger")
            }
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException on exact alarm, falling back to setAndAllowWhileIdle: ${e.message}")
            try {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    safeTrigger,
                    pendingIntent
                )
                true
            } catch (ex: Exception) {
                Log.e(TAG, "Fallback scheduling failed: ${ex.message}")
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error scheduling alarm: ${e.message}")
            false
        }
    }

    /**
     * Centralized save-time scheduler shared by MainActivity and ShareActivity.
     * Handles immediate push, future exact alarm, repeating rules, end conditions,
     * cancellation, and persistent notifications consistently.
     */
    fun scheduleFromSave(
        context: Context,
        note: Note,
        showToasts: Boolean = true,
        onUpdateNote: (Note) -> Unit
    ) {
        val now = System.currentTimeMillis()
        val schedTime = note.scheduledTime
        val rule = RecurrenceRule.decode(
            rawFrequency = note.repeatFrequency,
            legacyIntervalMinutes = note.repeatIntervalMinutes,
            legacyUntilTime = note.repeatUntilTime,
            anchorTime = schedTime
        )

        if (note.isScheduled && schedTime != null) {
            val isImmediateMode = (schedTime - now) <= 5_000L && schedTime >= (now - 10_000L)

            if (isImmediateMode) {
                MainActivity.companionPushNoteNotification(context, note)
                if (rule != null) {
                    val advanced = RecurrenceRule.advanceNoteAfterFire(note, now)
                    onUpdateNote(advanced)
                    if (advanced.isScheduled && advanced.scheduledTime != null) {
                        scheduleAtTime(context, advanced.id, advanced.scheduledTime)
                        if (showToasts) {
                            val stamp = RecurrenceRule.formatStampDateTime(advanced.scheduledTime)
                            Toast.makeText(context, "Pushed! Next reminder: $stamp", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        cancel(context, note.id)
                        if (showToasts) {
                            Toast.makeText(context, "Reminder pushed!", Toast.LENGTH_SHORT).show()
                        }
                    }
                } else {
                    val done = note.copy(isScheduled = false, scheduledTime = null)
                    onUpdateNote(done)
                    cancel(context, note.id)
                    if (showToasts) {
                        Toast.makeText(context, "Notification pushed to shade", Toast.LENGTH_SHORT).show()
                    }
                }
            } else {
                var targetTime: Long? = schedTime
                if (schedTime <= now) {
                    targetTime = if (rule != null) {
                        RecurrenceRule.computeNextOccurrenceAfter(schedTime, rule, now)
                    } else {
                        null
                    }
                }

                if (targetTime != null && targetTime > now) {
                    val normalizedNote = if (targetTime != schedTime) {
                        note.copy(
                            scheduledTime = targetTime,
                            isScheduled = true,
                            repeatFrequency = rule?.encode() ?: note.repeatFrequency,
                            repeatIntervalMinutes = rule?.legacyIntervalMinutes() ?: note.repeatIntervalMinutes,
                            repeatUntilTime = rule?.legacyUntilTime() ?: note.repeatUntilTime
                        ).also(onUpdateNote)
                    } else {
                        note
                    }
                    // Only clear existing notification if it's not a persistent pinned note
                    if (!normalizedNote.isPersistentNotification) {
                        NotificationManagerCompat.from(context).cancel(normalizedNote.id)
                    }
                    scheduleAtTime(context, normalizedNote.id, targetTime)
                    if (showToasts) {
                        val stamp = RecurrenceRule.formatStampDateTime(targetTime)
                        val msg = if (canScheduleExactAlarms(context)) {
                            "Reminder set for $stamp"
                        } else {
                            "Reminder set for $stamp (enable Exact Alarms for on-time alerts)"
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                } else {
                    // Past one-time or expired recurring rule
                    val done = note.copy(isScheduled = false, scheduledTime = null)
                    onUpdateNote(done)
                    cancel(context, note.id)
                    if (note.isPersistentNotification) {
                        MainActivity.companionPushNoteNotification(context, note)
                    }
                }
            }
        } else {
            cancel(context, note.id)
            if (note.isPersistentNotification) {
                MainActivity.companionPushNoteNotification(context, note)
                if (showToasts) {
                    Toast.makeText(context, "Persistent notification active in shade", Toast.LENGTH_SHORT).show()
                }
            } else {
                NotificationManagerCompat.from(context).cancel(note.id)
            }
        }
    }

    /**
     * Re-registers all upcoming alarms from the local Room DB. Called on app launch/resume so
     * alarms cleared by OEM task killers, updates, or permission toggles are restored.
     */
    fun rescheduleAllActiveReminders(context: Context) {
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AppDatabase.getDatabase(appContext)
                val noteDao = db.noteDao()
                val allNotes = noteDao.getAllNotesDirect()
                val now = System.currentTimeMillis()
                for (note in allNotes) {
                    if (note.deletedAt != null || note.isArchived) continue
                    if (note.isScheduled && note.scheduledTime != null) {
                        if (note.scheduledTime > now) {
                            scheduleAtTime(appContext, note.id, note.scheduledTime)
                        } else {
                            val rule = RecurrenceRule.decode(
                                rawFrequency = note.repeatFrequency,
                                legacyIntervalMinutes = note.repeatIntervalMinutes,
                                legacyUntilTime = note.repeatUntilTime,
                                anchorTime = note.scheduledTime
                            )
                            if (rule != null) {
                                val nextTrigger = RecurrenceRule.computeNextOccurrenceAfter(
                                    lastScheduledTime = note.scheduledTime,
                                    rule = rule,
                                    nowMillis = now
                                )
                                if (nextTrigger != null) {
                                    val updated = note.copy(
                                        scheduledTime = nextTrigger,
                                        repeatFrequency = rule.encode(),
                                        repeatIntervalMinutes = rule.legacyIntervalMinutes(),
                                        repeatUntilTime = rule.legacyUntilTime()
                                    )
                                    noteDao.updateNote(updated)
                                    scheduleAtTime(appContext, updated.id, nextTrigger)
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error rescheduling active reminders: ${e.message}")
            }
        }
    }

    fun cancel(context: Context, noteId: Int) {
        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = buildAlarmIntent(context, noteId, 0L)
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                noteId,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pendingIntent != null) {
                alarmManager.cancel(pendingIntent)
                pendingIntent.cancel()
                Log.d(TAG, "Cancelled alarm for note $noteId")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error cancelling alarm: ${e.message}")
        }
    }
}
