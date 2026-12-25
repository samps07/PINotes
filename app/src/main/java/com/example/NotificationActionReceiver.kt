package com.example

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.example.data.AppDatabase
import com.example.data.parseTaskItems
import com.example.data.serializeTaskItems
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val noteId = intent.getIntExtra("note_id", -1)
        if (noteId == -1) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AppDatabase.getDatabase(context)
                val noteDao = db.noteDao()
                val note = noteDao.getNoteById(noteId)
                if (intent.action == "com.example.ACTION_DISMISS_NOTIFICATION") {
                    if (note != null) {
                        val now = System.currentTimeMillis()
                        val updatedNote = note.copy(
                            isPersistentNotification = false,
                            timestamp = now,
                            updatedAt = now
                        )
                        noteDao.updateNote(updatedNote)
                        com.example.sync.SyncManager.syncSingleNoteFast(context, updatedNote)
                    }
                    val notificationManager = androidx.core.app.NotificationManagerCompat.from(context)
                    notificationManager.cancel(noteId)
                } else if (intent.action == "com.example.ACTION_PERSISTENT_SWIPED") {
                    if (note != null && note.isPersistentNotification) {
                        MainActivity.companionPushNoteNotification(context, note)
                    }
                } else if (intent.action == "com.example.ACTION_COPY_NOTE") {
                    val hiddenCategories = com.example.data.CategoryPrefs.getHiddenCategories(context)
                    val isHidden = note != null && hiddenCategories.any { it.equals(note.category, ignoreCase = true) }
                    if (isHidden) {
                        kotlinx.coroutines.withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Hidden note content cannot be copied from notification.", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        val textToCopy = intent.getStringExtra("copy_text") ?: (if (note != null) com.example.data.formatNoteForCopying(note) else "")
                        if (textToCopy.isNotEmpty()) {
                            try {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                val clip = android.content.ClipData.newPlainText("Note", textToCopy)
                                clipboard.setPrimaryClip(clip)
                                kotlinx.coroutines.withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Note copied to clipboard", Toast.LENGTH_SHORT).show()
                                }
                            } catch (e: Exception) {
                                e.printStackTrace()
                            }
                        }
                    }
                } else if (note != null) {
                    if (intent.action == "com.example.ACTION_REPLY_EDIT") {
                        val remoteInputResults = androidx.core.app.RemoteInput.getResultsFromIntent(intent)
                        val replyText = remoteInputResults?.getCharSequence("key_note_reply")?.toString()?.trim()
                        if (!replyText.isNullOrEmpty()) {
                            val now = System.currentTimeMillis()
                            val updatedNote = if (note.isTaskList) {
                                val newContent = com.example.data.addTaskItemToContent(note.content, replyText)
                                note.copy(
                                    content = newContent,
                                    timestamp = now,
                                    updatedAt = now
                                )
                            } else {
                                note.copy(
                                    content = replyText,
                                    timestamp = now,
                                    updatedAt = now
                                )
                            }
                            noteDao.updateNote(updatedNote)
                            com.example.sync.SyncManager.syncSingleNoteFast(context, updatedNote)
                            MainActivity.companionPushNoteNotification(context, updatedNote)
                            com.example.widget.NotesWidgetProvider.updateAllWidgets(context)
                        }
                    } else if (intent.action == "com.example.ACTION_TOGGLE_ITEM" || intent.hasExtra("item_index")) {
                        val itemIndex = intent.getIntExtra("item_index", -1)
                        if (note.isTaskList && itemIndex != -1) {
                            val now = System.currentTimeMillis()
                            val newContent = com.example.data.toggleTaskItemChecked(note.content, itemIndex)
                            val updatedNote = note.copy(
                                content = newContent,
                                timestamp = now,
                                updatedAt = now
                            )
                            noteDao.updateNote(updatedNote)
                            com.example.sync.SyncManager.syncSingleNoteFast(context, updatedNote)
                            MainActivity.companionPushNoteNotification(context, updatedNote)
                            com.example.widget.NotesWidgetProvider.updateAllWidgets(context)
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                pendingResult.finish()
            }
        }
    }
}
