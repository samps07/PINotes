package com.example.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.util.Log
import com.example.data.Note
import com.example.data.NoteRepository
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import com.google.firebase.storage.FirebaseStorage
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class SyncStatus {
    SYNCED, SYNCING, OFFLINE, ERROR
}

// Custom await extension to cleanly turn Firebase Task to suspend function without play-services-coroutines jar issues
suspend fun <T> com.google.android.gms.tasks.Task<T>.await(): T {
    return kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
        this.addOnCompleteListener { task ->
            if (task.isSuccessful) {
                continuation.resume(task.result)
            } else {
                continuation.resumeWithException(task.exception ?: RuntimeException("Task failed"))
            }
        }
    }
}

object SyncManager {
    private const val PREFS_NAME = "firebase_sync_prefs"
    private const val KEY_PURGED_STORAGE_NOTES_PREFIX = "purged_storage_notes_"

    val syncStatus = MutableStateFlow(SyncStatus.OFFLINE)
    val isUserLoggedIn = MutableStateFlow(false)
    val loggedInUserEmail = MutableStateFlow<String?>(null)
    val lastAuthError = MutableStateFlow<String?>(null)
    val lastAuthNeedsConfigCode = MutableStateFlow(false)

    private var activeListener: ListenerRegistration? = null
    private var activeListenerUserId: String? = null
    private val syncMutex = Mutex()
    private val pendingFullSync = AtomicBoolean(false)

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e("SyncManager", "Uncaught coroutine exception in SyncManager: ${throwable.message}", throwable)
        syncStatus.value = SyncStatus.ERROR
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)

    private fun getPurgedStorageNoteIds(context: Context, userId: String): MutableSet<String> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getStringSet("$KEY_PURGED_STORAGE_NOTES_PREFIX$userId", null)
        return saved?.toMutableSet() ?: mutableSetOf()
    }

    private fun markStorageNotePurged(context: Context, userId: String, noteId: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val set = prefs.getStringSet("$KEY_PURGED_STORAGE_NOTES_PREFIX$userId", null)?.toMutableSet() ?: mutableSetOf()
        if (set.add(noteId)) {
            prefs.edit().putStringSet("$KEY_PURGED_STORAGE_NOTES_PREFIX$userId", set).apply()
        }
    }

    private fun deleteNoteStorageInBackground(context: Context, storage: FirebaseStorage?, userId: String, note: Note) {
        val purged = getPurgedStorageNoteIds(context, userId)
        if (purged.contains(note.noteId)) return

        val pathsToDelete = mutableSetOf<String>()
        AttachmentCacheManager.deserializeAttachments(note.attachmentsJson).forEach { att ->
            if (att.storagePath.isNotBlank()) pathsToDelete.add(att.storagePath)
        }
        if (!note.imageStoragePath.isNullOrEmpty()) {
            note.imageStoragePath.split("|").filter { it.isNotBlank() }.forEach { pathsToDelete.add(it) }
        }

        // Remove local cached attachment files immediately
        try {
            val dir = java.io.File(context.cacheDir, "attachments/${note.noteId}")
            if (dir.exists()) dir.deleteRecursively()
        } catch (_: Exception) {
        }

        if (pathsToDelete.isEmpty() || storage == null) {
            markStorageNotePurged(context, userId, note.noteId)
            return
        }

        // Mark purged right away so repeated syncs never spam 404 Storage deletes
        markStorageNotePurged(context, userId, note.noteId)

        scope.launch {
            pathsToDelete.forEach { path ->
                launch {
                    try {
                        storage.reference.child(path).delete().await()
                    } catch (e: Exception) {
                        Log.w("SyncManager", "Storage deletion warning for $path: ${e.message}")
                    }
                }
            }
        }
    }

    fun isNetworkAvailable(context: Context): Boolean {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = connectivityManager.activeNetwork ?: return false
        val activeNetwork = connectivityManager.getNetworkCapabilities(network) ?: return false
        return when {
            activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> true
            activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> true
            activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> true
            else -> false
        }
    }

    // Dynamic Firebase Auth login / signup with automatic per-account config attachment
    suspend fun loginOrRegisterUser(
        context: Context,
        email: String,
        password: String,
        preferCreateAccount: Boolean = false,
        explicitConfig: FirebaseConfig? = null
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim()
        val cleanPassword = password
        lastAuthError.value = null
        lastAuthNeedsConfigCode.value = false

        val resolvedConfig: FirebaseConfig? = if (preferCreateAccount) {
            val candidate = explicitConfig?.takeIf { it.isValid() } ?: FirebaseConfig.load(context).takeIf { it.isValid() }
            if (candidate == null) {
                lastAuthError.value = "Please enter valid Firebase Project ID, App ID, and Web API Key to create a new account."
                syncStatus.value = SyncStatus.ERROR
                return@withContext false
            }
            candidate
        } else {
            // Log In: Never require manual Firebase config upfront; resolve automatically from
            // explicit code -> account vault -> current local config -> encrypted cloud directory -> build-time default project.
            val fromExplicit = explicitConfig?.takeIf { it.isValid() }
            val fromVault = AccountConfigStore.getConfigForEmail(context, cleanEmail)
            val fromLocal = FirebaseConfig.load(context).takeIf { it.isValid() }
            fromExplicit
                ?: fromVault
                ?: fromLocal
                ?: AccountConfigStore.lookupEncryptedConfigFromDirectory(context, cleanEmail, cleanPassword)
                ?: AccountConfigStore.getDefaultFirebaseConfig()
        }

        if (resolvedConfig == null || !resolvedConfig.isValid()) {
            lastAuthNeedsConfigCode.value = true
            lastAuthError.value = "No saved Firebase config found for this email on this device. Paste your Account Code (PINOTES1:...) below or switch to Create Account."
            syncStatus.value = SyncStatus.OFFLINE
            return@withContext false
        }

        val activeConfig = FirebaseConfig.sanitized(resolvedConfig.copy(isEnabled = true))
        val app = try {
            FirebaseConfig.initialize(context, activeConfig)
        } catch (t: Throwable) {
            Log.e("SyncManager", "Firebase initialize error during login: ${t.message}", t)
            lastAuthError.value = t.localizedMessage ?: "Failed to initialize Firebase client."
            syncStatus.value = SyncStatus.ERROR
            return@withContext false
        }

        if (app == null) {
            lastAuthError.value = "Failed to initialize Firebase app. Check Project ID, App ID, and Web API Key."
            syncStatus.value = SyncStatus.ERROR
            return@withContext false
        }

        val auth = try {
            FirebaseAuth.getInstance(app)
        } catch (t: Throwable) {
            Log.e("SyncManager", "FirebaseAuth.getInstance failed: ${t.message}", t)
            lastAuthError.value = t.localizedMessage ?: "Failed to initialize Firebase Authentication."
            syncStatus.value = SyncStatus.ERROR
            return@withContext false
        }

        try {
            syncStatus.value = SyncStatus.SYNCING
            val authResult = if (preferCreateAccount) {
                try {
                    auth.createUserWithEmailAndPassword(cleanEmail, cleanPassword).await()
                } catch (createEx: Exception) {
                    if (createEx is com.google.firebase.auth.FirebaseAuthUserCollisionException) {
                        auth.signInWithEmailAndPassword(cleanEmail, cleanPassword).await()
                    } else {
                        throw createEx
                    }
                }
            } else {
                try {
                    auth.signInWithEmailAndPassword(cleanEmail, cleanPassword).await()
                } catch (signInEx: Exception) {
                    if (signInEx is com.google.firebase.auth.FirebaseAuthInvalidUserException) {
                        lastAuthError.value = "No account found for this email. Switch to Create Account to sign up."
                        syncStatus.value = SyncStatus.OFFLINE
                        return@withContext false
                    } else {
                        throw signInEx
                    }
                }
            }

            val user = authResult.user
            if (user != null) {
                val finalEmail = user.email ?: cleanEmail
                val attachedConfig = activeConfig.copy(
                    isEnabled = true,
                    userEmail = finalEmail,
                    userPassword = cleanPassword
                )
                FirebaseConfig.save(context, attachedConfig)
                AccountConfigStore.saveConfigForEmail(context, finalEmail, attachedConfig)

                // Back up config to authenticated user doc + optional encrypted directory in background
                scope.launch {
                    val existingRemote = AccountConfigStore.loadAccountConfigFromUserDoc(app, user.uid)
                    if (existingRemote != null && existingRemote.projectId == attachedConfig.projectId) {
                        AccountConfigStore.saveConfigForEmail(context, finalEmail, existingRemote)
                    }
                    AccountConfigStore.saveAccountConfigToUserDoc(app, user.uid, finalEmail, attachedConfig)
                    AccountConfigStore.saveEncryptedConfigToDirectory(context, finalEmail, cleanPassword, attachedConfig)
                }

                isUserLoggedIn.value = true
                loggedInUserEmail.value = finalEmail
                syncStatus.value = SyncStatus.SYNCED
                lastAuthError.value = null
                lastAuthNeedsConfigCode.value = false
                return@withContext true
            }
            lastAuthError.value = "Authentication returned no user."
        } catch (t: Throwable) {
            Log.e("SyncManager", "Login/register failed: ${t.message}", t)
            lastAuthError.value = t.localizedMessage ?: "Authentication failed. Check your credentials and Firebase settings."
        }
        syncStatus.value = SyncStatus.ERROR
        false
    }

    fun logout(context: Context) {
        val app = FirebaseConfig.getApp()
        if (app != null) {
            try {
                FirebaseAuth.getInstance(app).signOut()
            } catch (e: Throwable) {
                e.printStackTrace()
            }
        }
        try {
            activeListener?.remove()
        } catch (_: Throwable) {
        }
        activeListener = null
        activeListenerUserId = null

        isUserLoggedIn.value = false
        loggedInUserEmail.value = null
        lastAuthError.value = null
        lastAuthNeedsConfigCode.value = false

        val config = FirebaseConfig.load(context)
        // Preserve attached config in per-email vault so future Log Ins auto-attach seamlessly
        if (config.isValid() && config.userEmail.isNotBlank()) {
            AccountConfigStore.saveConfigForEmail(context, config.userEmail, config)
        }
        FirebaseConfig.save(context, config.copy(isEnabled = false, userEmail = "", userPassword = ""))
        syncStatus.value = SyncStatus.OFFLINE
    }

    private suspend fun ensureAuthenticatedContext(context: Context): Pair<FirebaseApp, String>? {
        val config = FirebaseConfig.load(context)
        if (!config.isValid() || !config.isEnabled) {
            syncStatus.value = SyncStatus.OFFLINE
            return null
        }
        if (!isNetworkAvailable(context)) {
            syncStatus.value = SyncStatus.OFFLINE
            return null
        }
        val app = FirebaseConfig.getApp() ?: FirebaseConfig.initialize(context, config) ?: run {
            syncStatus.value = SyncStatus.ERROR
            return null
        }
        val auth = FirebaseAuth.getInstance(app)
        val uid = auth.uid
        if (uid != null) {
            isUserLoggedIn.value = true
            loggedInUserEmail.value = auth.currentUser?.email ?: config.userEmail
            return app to uid
        }
        if (config.userEmail.isNotBlank() && config.userPassword.isNotBlank()) {
            val authResult = auth.signInWithEmailAndPassword(config.userEmail, config.userPassword).await()
            val user = authResult.user
            if (user != null) {
                val email = user.email ?: config.userEmail
                AccountConfigStore.saveConfigForEmail(context, email, config)
                isUserLoggedIn.value = true
                loggedInUserEmail.value = email
                return app to user.uid
            }
        }
        return null
    }

    fun initializeSync(context: Context, noteRepository: NoteRepository) {
        scope.launch {
            try {
                val pair = ensureAuthenticatedContext(context)
                if (pair != null) {
                    val (app, uid) = pair
                    startRealtimeListener(context, app, uid, noteRepository)
                    triggerSyncNow(context, app, uid, noteRepository)
                }
            } catch (t: Throwable) {
                Log.e("SyncManager", "initializeSync failed safely: ${t.message}", t)
                syncStatus.value = SyncStatus.ERROR
            }
        }
    }

    /**
     * Ultra-fast single-note deletion sync: immediately writes the deletion tombstone
     * to Firestore (one tiny merge call) and cleans up Storage in the background without blocking.
     */
    fun syncNoteDeletionFast(context: Context, note: Note) {
        scope.launch {
            try {
                val pair = ensureAuthenticatedContext(context) ?: return@launch
                val (app, uid) = pair
                syncStatus.value = SyncStatus.SYNCING
                val firestore = FirebaseFirestore.getInstance(app)
                val deletedTime = note.deletedAt ?: System.currentTimeMillis()
                val updatedTime = maxOf(note.updatedAt, deletedTime)
                val tombstone = mapOf(
                    "noteId" to note.noteId,
                    "deletedAt" to deletedTime,
                    "updatedAt" to updatedTime
                )
                firestore.collection("users").document(uid)
                    .collection("notes").document(note.noteId)
                    .set(tombstone, SetOptions.merge())
                    .await()

                val storage = try {
                    FirebaseStorage.getInstance(app)
                } catch (_: Throwable) {
                    null
                }
                deleteNoteStorageInBackground(context, storage, uid, note)
                syncStatus.value = SyncStatus.SYNCED
            } catch (t: Throwable) {
                Log.e("SyncManager", "syncNoteDeletionFast failed safely: ${t.message}", t)
                syncStatus.value = SyncStatus.ERROR
            }
        }
    }

    /**
     * Fast single-note create/update sync: pushes metadata to Firestore immediately via merge,
     * then uploads any un-synced local attachments asynchronously so UI edits sync in milliseconds.
     */
    fun syncSingleNoteFast(context: Context, note: Note) {
        scope.launch {
            try {
                val pair = ensureAuthenticatedContext(context) ?: return@launch
                val (app, uid) = pair
                syncStatus.value = SyncStatus.SYNCING
                val firestore = FirebaseFirestore.getInstance(app)
                firestore.collection("users").document(uid)
                    .collection("notes").document(note.noteId)
                    .set(note.toFirestoreMap(), SetOptions.merge())
                    .await()
                syncStatus.value = SyncStatus.SYNCED

                // Upload local attachments in the background if any exist
                val hasLocalImage = !note.imageUri.isNullOrBlank() && note.imageUri.split("|").any { uri ->
                    uri.isNotBlank() && !uri.startsWith("http://") && !uri.startsWith("https://") && !uri.startsWith("data:", ignoreCase = true)
                }
                val hasLocalFile = !note.attachmentUri.isNullOrBlank() && note.attachmentUri.split("|").any { uri ->
                    uri.isNotBlank() && !uri.startsWith("http://") && !uri.startsWith("https://") && !uri.startsWith("data:", ignoreCase = true)
                }
                if (hasLocalImage || hasLocalFile) {
                    val repo = NoteRepository(com.example.data.AppDatabase.getDatabase(context).noteDao())
                    triggerSyncNow(context, app, uid, repo)
                }
            } catch (t: Throwable) {
                Log.e("SyncManager", "syncSingleNoteFast failed safely: ${t.message}", t)
                syncStatus.value = SyncStatus.ERROR
            }
        }
    }

    /**
     * Fast batched push for multi-note operations (e.g., reordering or bulk archiving).
     */
    fun syncBatchNotesFast(context: Context, notes: List<Note>) {
        if (notes.isEmpty()) return
        scope.launch {
            try {
                val pair = ensureAuthenticatedContext(context) ?: return@launch
                val (app, uid) = pair
                syncStatus.value = SyncStatus.SYNCING
                val firestore = FirebaseFirestore.getInstance(app)
                val notesCol = firestore.collection("users").document(uid).collection("notes")
                notes.chunked(400).forEach { chunk ->
                    val batch = firestore.batch()
                    chunk.forEach { n ->
                        batch.set(notesCol.document(n.noteId), n.toFirestoreMap(), SetOptions.merge())
                    }
                    batch.commit().await()
                }
                syncStatus.value = SyncStatus.SYNCED
            } catch (t: Throwable) {
                Log.e("SyncManager", "syncBatchNotesFast failed safely: ${t.message}", t)
                syncStatus.value = SyncStatus.ERROR
            }
        }
    }

    // Force run full reconciliation sync right now (coalesced so overlapping calls never stall)
    fun triggerSyncNow(context: Context, noteRepository: NoteRepository) {
        scope.launch {
            try {
                val pair = ensureAuthenticatedContext(context) ?: return@launch
                val (app, uid) = pair
                startRealtimeListener(context, app, uid, noteRepository)
                triggerSyncNow(context, app, uid, noteRepository)
            } catch (t: Throwable) {
                Log.e("SyncManager", "triggerSyncNow failed safely: ${t.message}", t)
                syncStatus.value = SyncStatus.ERROR
            }
        }
    }

    private suspend fun triggerSyncNow(context: Context, app: FirebaseApp, userId: String, noteRepository: NoteRepository) {
        if (!isNetworkAvailable(context)) {
            syncStatus.value = SyncStatus.OFFLINE
            return
        }
        if (!syncMutex.tryLock()) {
            pendingFullSync.set(true)
            return
        }
        try {
            do {
                pendingFullSync.set(false)
                syncStatus.value = SyncStatus.SYNCING
                val success = performFullSync(context, app, userId, noteRepository)
                syncStatus.value = if (success) SyncStatus.SYNCED else SyncStatus.ERROR
            } while (pendingFullSync.get() && isNetworkAvailable(context))
        } finally {
            syncMutex.unlock()
        }
    }

    /**
     * Upload helper for storage attachments / image attachments
     */
    private suspend fun uploadAndCreateAttachment(
        context: Context,
        noteId: String,
        localUriStr: String,
        storage: FirebaseStorage,
        userId: String
    ): SyncAttachment? {
        if (localUriStr.isBlank()) return null
        
        // Detailed Logging: Upload start
        Log.d("SyncManager", "Upload/Download starting: Upload start for path = $localUriStr, noteId = $noteId")
        
        return try {
            val uri = when {
                localUriStr.startsWith("content://") || localUriStr.startsWith("file://") -> Uri.parse(localUriStr)
                else -> Uri.fromFile(java.io.File(localUriStr))
            }
            val contentResolver = context.contentResolver
            
            // Reconstruct / read file metadata
            var name = "img_${System.currentTimeMillis()}.jpg"
            var size = 0L
            if (localUriStr.startsWith("content://")) {
                try {
                    val cursor = contentResolver.query(uri, null, null, null, null)
                    if (cursor != null && cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        val sizeIndex = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                        if (nameIndex != -1) {
                            name = cursor.getString(nameIndex) ?: name
                        }
                        if (sizeIndex != -1) {
                            size = cursor.getLong(sizeIndex)
                        }
                        cursor.close()
                    }
                } catch (e: Exception) {
                    val file = java.io.File(uri.path ?: localUriStr)
                    if (file.exists()) {
                        name = file.name
                        size = file.length()
                    }
                }
            } else {
                val filePath = if (localUriStr.startsWith("file://")) localUriStr.removePrefix("file://") else (uri.path ?: localUriStr)
                val file = java.io.File(filePath)
                if (file.exists()) {
                    name = file.name
                    size = file.length()
                }
            }
            
            val mimeType = try { contentResolver.getType(uri) } catch (e: Exception) { null } ?: when {
                name.endsWith(".jpg", true) || name.endsWith(".jpeg", true) -> "image/jpeg"
                name.endsWith(".png", true) -> "image/png"
                name.endsWith(".webp", true) -> "image/webp"
                name.endsWith(".pdf", true) -> "application/pdf"
                name.endsWith(".txt", true) -> "text/plain"
                else -> "application/octet-stream"
            }
            
            val inputStream: java.io.InputStream = try {
                if (localUriStr.startsWith("file://") || !localUriStr.startsWith("content://")) {
                    val filePath = if (localUriStr.startsWith("file://")) localUriStr.removePrefix("file://") else (uri.path ?: localUriStr)
                    val f = java.io.File(filePath)
                    if (f.exists() && f.length() > 0) f.inputStream() else contentResolver.openInputStream(uri)
                } else {
                    contentResolver.openInputStream(uri)
                }
            } catch (e: Exception) {
                val f = java.io.File(uri.path ?: localUriStr.removePrefix("file://"))
                if (f.exists()) f.inputStream() else null
            } ?: return null
            
            // Target storage path requirement: users/{uid}/attachments/{noteId}/
            val storagePath = "users/$userId/attachments/$noteId/$name"
            val storageRef = storage.reference.child(storagePath)
            
            storageRef.putStream(inputStream).await()
            val downloadUrl = storageRef.downloadUrl.await().toString()
            
            // Detailed Logging: Upload success & Download URL creation
            Log.d("SyncManager", "Upload/Download success: Upload successful for $name in noteId $noteId")
            Log.d("SyncManager", "Upload/Download starting: Download URL created for $name -> $downloadUrl")
            
            SyncAttachment(
                fileName = name,
                mimeType = mimeType,
                fileSize = if (size > 0) size else 1000L,
                storagePath = storagePath,
                downloadUrl = downloadUrl
            )
        } catch (e: Exception) {
            // Detailed Logging: Upload failure
            Log.e("SyncManager", "Upload/Download failure: Failed to upload $localUriStr: ${e.message}", e)
            null
        }
    }

    /**
     * Immediately upload attached image to Firebase Storage (if setup in settings).
     * Path format: users/{uid}/notes/{noteId}/images/{filename}
     */
    suspend fun uploadAttachedImageImmediately(
        context: Context,
        noteId: String,
        localUriStr: String
    ): Pair<String, String>? {
        if (localUriStr.isBlank()) return null
        
        val config = FirebaseConfig.load(context)
        if (!config.isValid() || !config.isEnabled) {
            Log.d("SyncManager", "Immediate upload skipped: Firebase setup is not enabled or invalid")
            return null
        }
        
        val app = FirebaseConfig.getApp() ?: return null
        return try {
            val auth = FirebaseAuth.getInstance(app)
            val uid = auth.currentUser?.uid ?: return null
            val storage = FirebaseStorage.getInstance(app)
            val firestore = FirebaseFirestore.getInstance(app)
            val uri = when {
                localUriStr.startsWith("content://") || localUriStr.startsWith("file://") -> Uri.parse(localUriStr)
                else -> Uri.fromFile(java.io.File(localUriStr))
            }
            val contentResolver = context.contentResolver
            
            // Reconstruct / read file name
            var name = "img_${System.currentTimeMillis()}.jpg"
            if (localUriStr.startsWith("content://")) {
                try {
                    val cursor = contentResolver.query(uri, null, null, null, null)
                    if (cursor != null && cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (nameIndex != -1) {
                            name = cursor.getString(nameIndex) ?: name
                        }
                        cursor.close()
                    }
                } catch (e: Exception) {
                    val file = java.io.File(uri.path ?: localUriStr)
                    if (file.exists()) {
                        name = file.name
                    }
                }
            } else {
                val filePath = if (localUriStr.startsWith("file://")) localUriStr.removePrefix("file://") else (uri.path ?: localUriStr)
                val file = java.io.File(filePath)
                if (file.exists()) {
                    name = file.name
                }
            }
            
            // Ensure unique filename inside folder
            val filename = "${System.currentTimeMillis()}_$name"
            val storagePath = "users/$uid/notes/$noteId/images/$filename"
            
            // Detailed Logging: Image upload start
            Log.d("SyncManager", "Image upload start: Path format users/$uid/notes/$noteId/images/$filename starting for noteId $noteId")
            
            val inputStream = try {
                if (localUriStr.startsWith("file://") || !localUriStr.startsWith("content://")) {
                    val filePath = if (localUriStr.startsWith("file://")) localUriStr.removePrefix("file://") else (uri.path ?: localUriStr)
                    val f = java.io.File(filePath)
                    if (f.exists() && f.length() > 0) f.inputStream() else contentResolver.openInputStream(uri)
                } else {
                    contentResolver.openInputStream(uri)
                }
            } catch (e: Exception) {
                val f = java.io.File(uri.path ?: localUriStr.removePrefix("file://"))
                if (f.exists()) f.inputStream() else null
            } ?: return null
            val storageRef = storage.reference.child(storagePath)
            
            storageRef.putStream(inputStream).await()
            
            // Detailed Logging: Upload success
            Log.d("SyncManager", "Upload success: Successfully uploaded to Firebase Storage path $storagePath")
            
            // Retrieve Firebase Storage download URL
            val downloadUrl = storageRef.downloadUrl.await().toString()
            
            // Detailed Logging: URL generation
            Log.d("SyncManager", "URL generation: Generated download URL -> $downloadUrl")
            
            // Save download URL and storage path in Firestore document immediately
            val noteDocRef = firestore.collection("users").document(uid).collection("notes").document(noteId)
            
            var finalImageUrl = downloadUrl
            var finalImageStoragePath = storagePath
            try {
                val doc = noteDocRef.get().await()
                if (doc.exists()) {
                    val existingUrl = doc.getString("imageUrl")
                    if (!existingUrl.isNullOrEmpty() && !existingUrl.contains(downloadUrl)) {
                        finalImageUrl = "$existingUrl|$downloadUrl"
                    }
                    val existingPath = doc.getString("imageStoragePath")
                    if (!existingPath.isNullOrEmpty() && !existingPath.contains(storagePath)) {
                        finalImageStoragePath = "$existingPath|$storagePath"
                    }
                }
            } catch (e: Exception) {
                // Non-existing document is fine
            }
            
            val fieldsToUpdate = mapOf(
                "imageUrl" to finalImageUrl,
                "imageStoragePath" to finalImageStoragePath
            )
            noteDocRef.set(fieldsToUpdate, com.google.firebase.firestore.SetOptions.merge()).await()
            
            // Detailed Logging: Firestore update
            Log.d("SyncManager", "Firestore update: Saved imageUrl and imageStoragePath in Firestore immediately for noteId $noteId")
            
            Pair(downloadUrl, storagePath)
        } catch (e: Exception) {
            // Detailed Logging: Upload failure
            Log.e("SyncManager", "Upload failure: Failed to immediately upload attached image: ${e.message}", e)
            null
        }
    }

    /**
     * Bidirectional dynamic Sync core method
     */
    private suspend fun performFullSync(context: Context, app: FirebaseApp, userId: String, noteRepository: NoteRepository): Boolean {
        return try {
            val firestore = FirebaseFirestore.getInstance(app)
            val storage: FirebaseStorage? = try {
                FirebaseStorage.getInstance(app)
            } catch (storageEx: Throwable) {
                Log.w("SyncManager", "FirebaseStorage unavailable (${storageEx.message}); continuing Firestore sync without Storage")
                null
            }
            val notesCol = firestore.collection("users").document(userId).collection("notes")
            val configRef = firestore.collection("users").document(userId).collection("config").document("preferences")

            // Fetch local DB, remote notes, and remote category config in parallel
            val (localNotes, remoteNotesSnapshot, remoteConfigSnapshot) = coroutineScope {
                val localDeferred = async { noteRepository.getAllNotesDirect() }
                val remoteNotesDeferred = async { notesCol.get().await() }
                val remoteConfigDeferred = async {
                    try {
                        configRef.get().await()
                    } catch (_: Throwable) {
                        null
                    }
                }
                Triple(localDeferred.await(), remoteNotesDeferred.await(), remoteConfigDeferred.await())
            }

            val remoteNotesMap = remoteNotesSnapshot.documents.associateBy { it.id }
            val localNotesMap = localNotes.associateBy { it.noteId }
            val pendingBatchWrites = mutableListOf<Pair<String, Map<String, Any?>>>()
            val purgedNoteIds = getPurgedStorageNoteIds(context, userId)

            for (localNote in localNotes) {
                // Fast path for soft-deleted notes: skip attachment uploads and skip already-purged Storage deletes
                if (localNote.deletedAt != null) {
                    if (!purgedNoteIds.contains(localNote.noteId)) {
                        deleteNoteStorageInBackground(context, storage, userId, localNote)
                    }
                    val remoteDoc = remoteNotesMap[localNote.noteId]
                    if (remoteDoc == null) {
                        val tombstone = mapOf(
                            "noteId" to localNote.noteId,
                            "deletedAt" to localNote.deletedAt,
                            "updatedAt" to localNote.updatedAt
                        )
                        pendingBatchWrites.add(localNote.noteId to tombstone)
                    } else {
                        val remoteData = remoteDoc.data
                        val remoteDeletedAt = (remoteData?.get("deletedAt") as? Number)?.toLong()
                        val remoteUpdatedAt = (remoteData?.get("updatedAt") as? Number)?.toLong() ?: 0L
                        val localDeletionTime = localNote.deletedAt
                        if (remoteDeletedAt == null) {
                            if (remoteUpdatedAt > localDeletionTime) {
                                // Remote was edited after local deletion -> restore locally
                                val remoteNote = remoteData?.toNote(context, localId = localNote.id)
                                if (remoteNote != null) {
                                    noteRepository.updateFromSync(remoteNote.copy(id = localNote.id))
                                }
                            } else {
                                // Propagate deletion tombstone to Firestore
                                val tombstone = mapOf(
                                    "noteId" to localNote.noteId,
                                    "deletedAt" to localDeletionTime,
                                    "updatedAt" to maxOf(localNote.updatedAt, localDeletionTime)
                                )
                                pendingBatchWrites.add(localNote.noteId to tombstone)
                            }
                        }
                        // If both local and remote are already deleted, skip redundant upload completely!
                    }
                    continue
                }

                var updatedLocalNote = localNote
                var attachmentsChanged = false

                // Read current local attachments
                val currentLocalAttachments = AttachmentCacheManager.deserializeAttachments(localNote.attachmentsJson).toMutableList()
                val newAttachments = mutableListOf<SyncAttachment>()

                // 1. Image Uri check
                val imageUrisToSync = if (!localNote.imageUri.isNullOrEmpty()) {
                    localNote.imageUri.split("|").filter { it.isNotBlank() }
                } else emptyList()

                val finalImageUris = mutableListOf<String>()
                for (imgUri in imageUrisToSync) {
                    if (imgUri.startsWith("http://") || imgUri.startsWith("https://") || imgUri.startsWith("data:", ignoreCase = true)) {
                        finalImageUris.add(imgUri)
                        val existing = currentLocalAttachments.find { it.downloadUrl == imgUri }
                        if (existing != null) {
                            newAttachments.add(existing)
                        } else if (!imgUri.startsWith("data:", ignoreCase = true)) {
                            val fallbackName = AttachmentCacheManager.sanitizeFileName(Uri.parse(imgUri).lastPathSegment ?: "image.jpg", "jpg")
                            newAttachments.add(
                                SyncAttachment(
                                    fileName = fallbackName,
                                    mimeType = "image/jpeg",
                                    fileSize = 0L,
                                    storagePath = "users/$userId/attachments/${localNote.noteId}/$fallbackName",
                                    downloadUrl = imgUri
                                )
                            )
                        }
                    } else {
                        val fileNameHint = imgUri.substringAfterLast('/')
                        val existing = currentLocalAttachments.find {
                            it.downloadUrl == imgUri ||
                                (it.fileName.isNotBlank() && (imgUri.endsWith(it.fileName) || fileNameHint == AttachmentCacheManager.sanitizeFileName(it.fileName)))
                        }
                        if (existing != null && existing.downloadUrl.isNotBlank()) {
                            finalImageUris.add(existing.downloadUrl)
                            newAttachments.add(existing)
                        } else if (storage != null) {
                            val att = uploadAndCreateAttachment(context, localNote.noteId, imgUri, storage, userId)
                            if (att != null) {
                                newAttachments.add(att)
                                finalImageUris.add(att.downloadUrl)
                                attachmentsChanged = true
                            } else {
                                finalImageUris.add(imgUri)
                            }
                        } else {
                            finalImageUris.add(imgUri)
                        }
                    }
                }

                // 2. Attachment Uri check
                val attachmentsToSync = if (!localNote.attachmentUri.isNullOrEmpty()) {
                    localNote.attachmentUri.split("|").filter { it.isNotBlank() }
                } else emptyList()

                val finalAttachmentUris = mutableListOf<String>()
                for (attUri in attachmentsToSync) {
                    if (!attUri.startsWith("http://") && !attUri.startsWith("https://") && !attUri.startsWith("data:", ignoreCase = true)) {
                        val att = if (storage != null) uploadAndCreateAttachment(context, localNote.noteId, attUri, storage, userId) else null
                        if (att != null) {
                            newAttachments.add(att)
                            finalAttachmentUris.add(att.downloadUrl)
                            attachmentsChanged = true
                        } else {
                            finalAttachmentUris.add(attUri)
                        }
                    } else {
                        finalAttachmentUris.add(attUri)
                        val existing = currentLocalAttachments.find { it.downloadUrl == attUri }
                        if (existing != null) {
                            newAttachments.add(existing)
                        } else if (!attUri.startsWith("data:", ignoreCase = true)) {
                            val fallbackName = AttachmentCacheManager.sanitizeFileName(Uri.parse(attUri).lastPathSegment ?: "document.bin")
                            newAttachments.add(
                                SyncAttachment(
                                    fileName = fallbackName,
                                    mimeType = "application/octet-stream",
                                    fileSize = 0L,
                                    storagePath = "users/$userId/attachments/${localNote.noteId}/$fallbackName",
                                    downloadUrl = attUri
                                )
                            )
                        }
                    }
                }

                if (attachmentsChanged || (localNote.attachmentsJson.isNullOrBlank() && newAttachments.isNotEmpty())) {
                    val serialized = AttachmentCacheManager.serializeAttachments(newAttachments)
                    updatedLocalNote = updatedLocalNote.copy(
                        attachmentsJson = serialized,
                        imageUri = finalImageUris.joinToString("|"),
                        attachmentUri = finalAttachmentUris.joinToString("|")
                    )
                }

                val imageAtts = newAttachments.filter { it.mimeType.startsWith("image/") }
                var finalImageUrl = if (imageAtts.isNotEmpty()) {
                    imageAtts.joinToString("|") { it.downloadUrl }
                } else {
                    localNote.imageUrl
                }
                var finalImageStoragePath = if (imageAtts.isNotEmpty()) {
                    imageAtts.joinToString("|") { it.storagePath }
                } else {
                    localNote.imageStoragePath
                }

                if (finalImageUrl.isNullOrEmpty() && !localNote.imageUrl.isNullOrEmpty()) {
                    finalImageUrl = localNote.imageUrl
                }
                if (finalImageStoragePath.isNullOrEmpty() && !localNote.imageStoragePath.isNullOrEmpty()) {
                    finalImageStoragePath = localNote.imageStoragePath
                }

                updatedLocalNote = updatedLocalNote.copy(
                    imageUrl = finalImageUrl,
                    imageStoragePath = finalImageStoragePath
                )

                if (attachmentsChanged) {
                    updatedLocalNote = updatedLocalNote.copy(updatedAt = System.currentTimeMillis())
                    noteRepository.update(updatedLocalNote)
                }

                val remoteDoc = remoteNotesMap[localNote.noteId]
                if (remoteDoc == null) {
                    pendingBatchWrites.add(localNote.noteId to updatedLocalNote.toFirestoreMap())
                } else {
                    val remoteNote = remoteDoc.data?.toNote(context, localId = localNote.id)
                    if (remoteNote != null) {
                        val remoteIsDeleted = remoteNote.deletedAt != null
                        if (remoteIsDeleted) {
                            val remoteDeletionTime = remoteNote.deletedAt ?: remoteNote.updatedAt
                            if (updatedLocalNote.updatedAt > remoteDeletionTime) {
                                pendingBatchWrites.add(localNote.noteId to updatedLocalNote.toFirestoreMap())
                            } else {
                                noteRepository.updateFromSync(updatedLocalNote.copy(deletedAt = remoteNote.deletedAt, updatedAt = remoteNote.updatedAt))
                                markStorageNotePurged(context, userId, updatedLocalNote.noteId)
                                try {
                                    com.example.NotificationScheduler.cancel(context, updatedLocalNote.id)
                                    androidx.core.app.NotificationManagerCompat.from(context).cancel(updatedLocalNote.id)
                                } catch (e: Exception) {
                                    e.printStackTrace()
                                }
                            }
                        } else {
                            // Both active
                            if (updatedLocalNote.updatedAt > remoteNote.updatedAt) {
                                val finalLocalNote = if (updatedLocalNote.imageUrl.isNullOrEmpty() && !remoteNote.imageUrl.isNullOrEmpty()) {
                                    updatedLocalNote.copy(
                                        imageUrl = remoteNote.imageUrl,
                                        imageStoragePath = remoteNote.imageStoragePath
                                    )
                                } else {
                                    updatedLocalNote
                                }
                                pendingBatchWrites.add(localNote.noteId to finalLocalNote.toFirestoreMap())
                            } else if (remoteNote.updatedAt > updatedLocalNote.updatedAt) {
                                val finalRemoteNote = if (remoteNote.imageUrl.isNullOrEmpty() && !updatedLocalNote.imageUrl.isNullOrEmpty()) {
                                    remoteNote.copy(
                                        imageUrl = updatedLocalNote.imageUrl,
                                        imageStoragePath = updatedLocalNote.imageStoragePath
                                    )
                                } else {
                                    remoteNote
                                }
                                val downloaded = finalRemoteNote.copy(id = localNote.id)
                                noteRepository.updateFromSync(downloaded)
                                preCacheNoteImages(context, downloaded)
                                try {
                                    if (downloaded.isScheduled && downloaded.scheduledTime != null) {
                                        com.example.NotificationScheduler.schedule(context, downloaded)
                                    } else {
                                        com.example.NotificationScheduler.cancel(context, downloaded.id)
                                    }
                                } catch (e: Throwable) {
                                    Log.w("SyncManager", "Schedule update warning: ${e.message}")
                                }
                            }
                        }
                    }
                }
            }

            // Commit all Firestore note uploads/deletions in parallel-efficient WriteBatches (max 400 per batch)
            if (pendingBatchWrites.isNotEmpty()) {
                pendingBatchWrites.chunked(400).forEach { chunk ->
                    val batch = firestore.batch()
                    for ((docId, dataMap) in chunk) {
                        batch.set(notesCol.document(docId), dataMap, SetOptions.merge())
                    }
                    batch.commit().await()
                }
            }

            // Check for notes on remote that aren't present locally at all (O(1) lookup)
            for (remoteDoc in remoteNotesSnapshot.documents) {
                val noteId = remoteDoc.id
                if (!localNotesMap.containsKey(noteId)) {
                    val remoteNote = remoteDoc.data?.toNote(context, localId = 0) ?: continue
                    if (remoteNote.deletedAt == null) {
                        val newId = noteRepository.insertFromSync(remoteNote)
                        val insertedNote = remoteNote.copy(id = newId.toInt())
                        preCacheNoteImages(context, insertedNote)
                        try {
                            if (insertedNote.isScheduled && insertedNote.scheduledTime != null) {
                                com.example.NotificationScheduler.schedule(context, insertedNote)
                            }
                        } catch (e: Throwable) {
                            Log.w("SyncManager", "Schedule insert warning: ${e.message}")
                        }
                    }
                }
            }

            // 2-Way Sync of custom Categories and Tags list
            try {
                val localConfigPrefs = context.applicationContext.getSharedPreferences("category_prefs", Context.MODE_PRIVATE)
                val localUpdatedAt = localConfigPrefs.getLong("config_updated_at", 0L)

                if (remoteConfigSnapshot != null && remoteConfigSnapshot.exists()) {
                    val remoteUpdatedAt = remoteConfigSnapshot.getLong("updatedAt") ?: 0L
                    @Suppress("UNCHECKED_CAST")
                    val remoteCategories = remoteConfigSnapshot.get("categories") as? List<String>
                    @Suppress("UNCHECKED_CAST")
                    val remoteTags = remoteConfigSnapshot.get("tags") as? List<String>

                    if (localUpdatedAt > remoteUpdatedAt) {
                        val localCategories = com.example.data.CategoryPrefs.getCategories(context)
                        val localTags = com.example.data.CategoryPrefs.getTags(context)
                        val configData = mapOf(
                            "categories" to localCategories,
                            "tags" to localTags,
                            "updatedAt" to localUpdatedAt
                        )
                        configRef.set(configData, SetOptions.merge()).await()
                    } else if (remoteUpdatedAt > localUpdatedAt) {
                        if (remoteCategories != null && remoteCategories.isNotEmpty()) {
                            com.example.data.CategoryPrefs.saveCategories(context, remoteCategories)
                        }
                        if (remoteTags != null && remoteTags.isNotEmpty()) {
                            com.example.data.CategoryPrefs.saveTags(context, remoteTags)
                        }
                        localConfigPrefs.edit().putLong("config_updated_at", remoteUpdatedAt).apply()
                    }
                } else if (remoteConfigSnapshot != null) {
                    val localCategories = com.example.data.CategoryPrefs.getCategories(context)
                    val localTags = com.example.data.CategoryPrefs.getTags(context)
                    val defaultTime = if (localUpdatedAt > 0L) localUpdatedAt else System.currentTimeMillis()
                    val configData = mapOf(
                        "categories" to localCategories,
                        "tags" to localTags,
                        "updatedAt" to defaultTime
                    )
                    configRef.set(configData, SetOptions.merge()).await()
                    localConfigPrefs.edit().putLong("config_updated_at", defaultTime).apply()
                }
            } catch (cfgEx: Exception) {
                Log.e("SyncManager", "Synced categories warning: Failed to sync categories config list: ${cfgEx.message}")
            }

            true
        } catch (e: Throwable) {
            Log.e("SyncManager", "performFullSync failed safely: ${e.message}", e)
            false
        }
    }

    /**
     * Pre-cache image attachments for downloaded notes in background
     */
    fun preCacheNoteImages(context: Context, note: Note) {
        val atts = AttachmentCacheManager.deserializeAttachments(note.attachmentsJson)
        for (att in atts) {
            if (att.mimeType.startsWith("image/") && att.downloadUrl.isNotBlank()) {
                if (att.downloadUrl.startsWith("data:", ignoreCase = true)) {
                    AttachmentCacheManager.decodeAndCacheDataUri(context, note.noteId, att.fileName, att.downloadUrl)
                } else if (att.downloadUrl.startsWith("http://") || att.downloadUrl.startsWith("https://")) {
                    val cached = AttachmentCacheManager.getLocalCacheFile(context, note.noteId, att.fileName)
                    if (!cached.exists() || cached.length() == 0L) {
                        scope.launch {
                            try {
                                AttachmentCacheManager.downloadAttachmentOnDemand(context, note.noteId, att.fileName, att.downloadUrl)
                            } catch (e: Exception) {
                                Log.w("SyncManager", "Pre-cache failed for ${att.fileName}: ${e.message}")
                            }
                        }
                    }
                }
            }
        }
        if (!note.imageUrl.isNullOrEmpty()) {
            val urls = note.imageUrl.split("|").filter { it.isNotBlank() }
            urls.forEachIndexed { idx, url ->
                if (url.startsWith("data:", ignoreCase = true)) {
                    AttachmentCacheManager.decodeAndCacheDataUri(context, note.noteId, "img_$idx.jpg", url)
                } else if (url.startsWith("http://") || url.startsWith("https://")) {
                    val fileName = AttachmentCacheManager.sanitizeFileName(Uri.parse(url).lastPathSegment ?: "img_$idx.jpg", "jpg")
                    val cached = AttachmentCacheManager.getLocalCacheFile(context, note.noteId, fileName)
                    if (!cached.exists() || cached.length() == 0L) {
                        scope.launch {
                            try {
                                AttachmentCacheManager.downloadAttachmentOnDemand(context, note.noteId, fileName, url)
                            } catch (e: Exception) {
                                // Ignore
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Set up lightweight realtime Firestore remote listener so edits and deletions sync instantly.
     */
    private fun startRealtimeListener(context: Context, app: FirebaseApp, userId: String, noteRepository: NoteRepository) {
        if (activeListener != null && activeListenerUserId == userId) return
        try {
            activeListener?.remove()
        } catch (_: Throwable) {
        }
        activeListenerUserId = userId
        val appContext = context.applicationContext
        val firestore = FirebaseFirestore.getInstance(app)
        activeListener = firestore.collection("users").document(userId).collection("notes")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null || snapshot.metadata.hasPendingWrites()) return@addSnapshotListener
                val changes = snapshot.documentChanges
                if (changes.isEmpty()) return@addSnapshotListener
                scope.launch {
                    for (change in changes) {
                        try {
                            val doc = change.document
                            val data = doc.data
                            val noteId = doc.id
                            val local = noteRepository.getNoteByNoteId(noteId)
                            val remoteDeletedAt = (data["deletedAt"] as? Number)?.toLong()
                            val remoteUpdatedAt = (data["updatedAt"] as? Number)?.toLong() ?: 0L

                            if (change.type == DocumentChange.Type.REMOVED) {
                                if (local != null && local.deletedAt == null) {
                                    val now = System.currentTimeMillis()
                                    noteRepository.updateFromSync(local.copy(deletedAt = now, updatedAt = now))
                                    try {
                                        com.example.NotificationScheduler.cancel(appContext, local.id)
                                        androidx.core.app.NotificationManagerCompat.from(appContext).cancel(local.id)
                                    } catch (_: Exception) {
                                    }
                                }
                                continue
                            }

                            if (remoteDeletedAt != null) {
                                if (local != null && local.deletedAt == null && local.updatedAt <= remoteDeletedAt) {
                                    noteRepository.updateFromSync(local.copy(deletedAt = remoteDeletedAt, updatedAt = maxOf(remoteUpdatedAt, remoteDeletedAt)))
                                    markStorageNotePurged(appContext, userId, noteId)
                                    try {
                                        com.example.NotificationScheduler.cancel(appContext, local.id)
                                        androidx.core.app.NotificationManagerCompat.from(appContext).cancel(local.id)
                                    } catch (_: Exception) {
                                    }
                                }
                                continue
                            }

                            val remoteNote = data.toNote(appContext, localId = local?.id ?: 0)
                            if (local == null) {
                                val newId = noteRepository.insertFromSync(remoteNote)
                                val inserted = remoteNote.copy(id = newId.toInt())
                                preCacheNoteImages(appContext, inserted)
                                if (inserted.isScheduled && inserted.scheduledTime != null) {
                                    try {
                                        com.example.NotificationScheduler.schedule(appContext, inserted)
                                    } catch (_: Throwable) {
                                    }
                                }
                            } else if (remoteNote.updatedAt > local.updatedAt) {
                                val merged = if (remoteNote.imageUrl.isNullOrEmpty() && !local.imageUrl.isNullOrEmpty()) {
                                    remoteNote.copy(id = local.id, imageUrl = local.imageUrl, imageStoragePath = local.imageStoragePath)
                                } else {
                                    remoteNote.copy(id = local.id)
                                }
                                noteRepository.updateFromSync(merged)
                                preCacheNoteImages(appContext, merged)
                                try {
                                    if (merged.isScheduled && merged.scheduledTime != null) {
                                        com.example.NotificationScheduler.schedule(appContext, merged)
                                    } else {
                                        com.example.NotificationScheduler.cancel(appContext, merged.id)
                                    }
                                } catch (_: Throwable) {
                                }
                            }
                        } catch (e: Throwable) {
                            Log.w("SyncManager", "Realtime change handling warning: ${e.message}")
                        }
                    }
                }
            }
    }
}

/**
 * Extension mapping utilities
 */
fun Note.toFirestoreMap(): Map<String, Any?> {
    val attachments = AttachmentCacheManager.deserializeAttachments(attachmentsJson)
    val attachmentsMapList = AttachmentCacheManager.listToMapList(attachments)
    val finalImageUrl = if (!imageUrl.isNullOrEmpty()) imageUrl else {
        val imgAtts = attachments.filter { it.mimeType.startsWith("image/") }
        if (imgAtts.isNotEmpty()) imgAtts.joinToString("|") { it.downloadUrl } else null
    }
    val finalImageStoragePath = if (!imageStoragePath.isNullOrEmpty()) imageStoragePath else {
        val imgAtts = attachments.filter { it.mimeType.startsWith("image/") }
        if (imgAtts.isNotEmpty()) imgAtts.joinToString("|") { it.storagePath } else null
    }
    return mapOf(
        "noteId" to noteId,
        "title" to title,
        "content" to content,
        "timestamp" to timestamp,
        "category" to category,
        "colorIndex" to colorIndex,
        "isPinned" to isPinned,
        "attachments" to attachmentsMapList,
        "isTaskList" to isTaskList,
        "webUrl" to webUrl,
        "isScheduled" to isScheduled,
        "scheduledTime" to scheduledTime,
        "repeatFrequency" to repeatFrequency,
        "repeatIntervalMinutes" to repeatIntervalMinutes,
        "repeatUntilTime" to repeatUntilTime,
        "position" to position,
        "tags" to tags,
        "autoTags" to autoTags,
        "createdAt" to createdAt,
        "updatedAt" to updatedAt,
        "deletedAt" to deletedAt,
        "imageUrl" to finalImageUrl,
        "imageStoragePath" to finalImageStoragePath,
        "isPersistentNotification" to isPersistentNotification,
        "isArchived" to isArchived
    )
}

fun Map<String, Any?>.toNote(context: Context, localId: Int = 0): Note {
    val attachmentsRaw = this["attachments"] as? List<*>
    val rawList = mutableListOf<Map<String, Any>>()
    if (attachmentsRaw != null) {
        for (item in attachmentsRaw) {
            if (item is Map<*, *>) {
                val m = mutableMapOf<String, Any>()
                for ((k, v) in item) {
                    if (k is String && v != null) {
                        m[k] = v
                    }
                }
                rawList.add(m)
            }
        }
    }
    
    val resolvedNoteId = (this["noteId"] as? String)?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
    val attachments = AttachmentCacheManager.mapListToList(rawList)

    // Decode any inline data:image/... URLs into local cache files so Coil renders cleanly and Room row stays small
    val cachedAttachments = attachments.mapIndexed { idx, att ->
        if (att.mimeType.startsWith("image/") && att.downloadUrl.startsWith("data:", ignoreCase = true)) {
            val file = AttachmentCacheManager.decodeAndCacheDataUri(context, resolvedNoteId, att.fileName.ifBlank { "inline_$idx.jpg" }, att.downloadUrl)
            if (file != null) {
                att.copy(downloadUrl = Uri.fromFile(file).toString())
            } else att
        } else att
    }

    val rawImageUrlSec = (this["imageUrl"] as? String) ?: (this["imageUri"] as? String)
    val imageStoragePathSec = this["imageStoragePath"] as? String

    // Reconstruct compact local imageUri and safe imageUrl without exceeding SQLite CursorWindow limits
    val imageAttachments = cachedAttachments.filter { it.mimeType.startsWith("image/") }
    val nonImageAttachments = cachedAttachments.filter { !it.mimeType.startsWith("image/") }

    val decodedRawUrls = if (!rawImageUrlSec.isNullOrEmpty()) {
        rawImageUrlSec.split("|").map { it.trim() }.filter { it.isNotEmpty() }.mapIndexed { idx, url ->
            if (url.startsWith("data:", ignoreCase = true)) {
                val file = AttachmentCacheManager.decodeAndCacheDataUri(context, resolvedNoteId, "inline_$idx.jpg", url)
                if (file != null) Uri.fromFile(file).toString() else url
            } else {
                url
            }
        }
    } else emptyList()

    // Guard Room CursorWindow (< ~750KB total inline payloads)
    val originalInlineBytes = (rawImageUrlSec?.length ?: 0) + attachments.sumOf { it.downloadUrl.length }
    val safeAttachmentsForStorage = if (originalInlineBytes > 750_000) cachedAttachments else attachments
    val attachmentsJsonStr = if (safeAttachmentsForStorage.isNotEmpty()) AttachmentCacheManager.serializeAttachments(safeAttachmentsForStorage) else null
    val safeImageUrlSec = if (originalInlineBytes > 750_000) decodedRawUrls.joinToString("|").ifBlank { null } else rawImageUrlSec

    // Detailed Logging: Attachment restoration
    if (attachments.isNotEmpty()) {
        Log.d("SyncManager", "Attachment restoration: Restored ${attachments.size} attachments from Firestore for noteId = $resolvedNoteId")
    }

    // Detailed Logging: Image restoration on another device
    if (!safeImageUrlSec.isNullOrEmpty()) {
        Log.d("SyncManager", "Image restoration on another device: Restored imageUrl (len=${safeImageUrlSec.length}), storagePath = $imageStoragePathSec for noteId = $resolvedNoteId")
    }

    val imageUriSec = if (imageAttachments.isNotEmpty()) {
        imageAttachments.map { att ->
            if (att.downloadUrl.startsWith("file://")) {
                att.downloadUrl
            } else {
                val cachedFile = AttachmentCacheManager.getLocalCacheFile(context, resolvedNoteId, att.fileName)
                if (cachedFile.exists() && cachedFile.length() > 0) {
                    Uri.fromFile(cachedFile).toString()
                } else if (att.downloadUrl.isNotBlank()) {
                    att.downloadUrl
                } else {
                    Uri.fromFile(cachedFile).toString()
                }
            }
        }.joinToString("|")
    } else if (decodedRawUrls.isNotEmpty()) {
        decodedRawUrls.joinToString("|")
    } else safeImageUrlSec

    val attachmentUriSec = if (nonImageAttachments.isNotEmpty()) {
        val att = nonImageAttachments.first()
        val cachedFile = AttachmentCacheManager.getLocalCacheFile(context, resolvedNoteId, att.fileName)
        Uri.fromFile(cachedFile).toString()
    } else null

    return Note(
        id = localId,
        noteId = resolvedNoteId,
        title = (this["title"] as? String) ?: "",
        content = (this["content"] as? String) ?: "",
        timestamp = (this["timestamp"] as? Number)?.toLong() ?: System.currentTimeMillis(),
        category = (this["category"] as? String) ?: "General",
        colorIndex = (this["colorIndex"] as? Number)?.toInt() ?: 0,
        isPinned = (this["isPinned"] as? Boolean) ?: false,
        imageUri = imageUriSec,
        isTaskList = (this["isTaskList"] as? Boolean) ?: false,
        webUrl = (this["webUrl"] as? String),
        isScheduled = (this["isScheduled"] as? Boolean) ?: false,
        scheduledTime = (this["scheduledTime"] as? Number)?.toLong(),
        repeatFrequency = (this["repeatFrequency"] as? String),
        repeatIntervalMinutes = (this["repeatIntervalMinutes"] as? Number)?.toInt(),
        repeatUntilTime = (this["repeatUntilTime"] as? Number)?.toLong(),
        position = (this["position"] as? Number)?.toInt() ?: 0,
        tags = (this["tags"] as? String),
        autoTags = (this["autoTags"] as? String),
        attachmentUri = attachmentUriSec,
        createdAt = (this["createdAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
        updatedAt = (this["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
        deletedAt = (this["deletedAt"] as? Number)?.toLong(),
        attachmentsJson = attachmentsJsonStr,
        imageUrl = safeImageUrlSec,
        imageStoragePath = imageStoragePathSec,
        isPersistentNotification = (this["isPersistentNotification"] as? Boolean) ?: false,
        isArchived = (this["isArchived"] as? Boolean) ?: false
    )
}
