package com.example.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.Note
import com.example.data.NoteRepository
import com.example.data.CategoryPrefs
import com.example.sync.SyncManager
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

enum class SortOrder {
    MANUAL,
    LAST_UPDATED,
    FIRST_UPDATED
}

class NoteViewModel(val repository: NoteRepository, private val context: Context) : ViewModel() {

    private val layoutPrefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    val searchQuery = MutableStateFlow("")
    val selectedCategory = MutableStateFlow<String?>(null)
    val isGridLayout = MutableStateFlow(layoutPrefs.getBoolean("is_grid_layout", true))
    val sortOrder = MutableStateFlow(SortOrder.LAST_UPDATED)
    val includedTags = MutableStateFlow<Set<String>>(emptySet())
    val excludedTags = MutableStateFlow<Set<String>>(emptySet())
    val selectedTagFilter = MutableStateFlow<String?>(null)
    val hiddenCategories = MutableStateFlow<Set<String>>(emptySet())
    val sessionUnlockedCategories = MutableStateFlow<Set<String>>(emptySet())

    fun unlockCategoryForSession(categoryName: String) {
        sessionUnlockedCategories.value = sessionUnlockedCategories.value + categoryName
    }

    fun isCategoryUnlockedInSession(categoryName: String): Boolean {
        return sessionUnlockedCategories.value.contains(categoryName)
    }

    val allRawNotes: StateFlow<List<Note>> = repository.allNotes.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    fun filterNotes(
        allNotes: List<Note>,
        category: String?,
        query: String,
        incTags: Set<String>,
        excTags: Set<String>,
        hiddenCats: Set<String>,
        sessionUnlocked: Set<String>,
        order: SortOrder
    ): List<Note> {
        // If viewing a category that is locked and not unlocked in current session, immediately return empty list
        if (category != null) {
            val isLocked = hiddenCats.any { it.equals(category, ignoreCase = true) } &&
                    com.example.data.CategoryPrefs.isPasscodeEnabled(context) &&
                    sessionUnlocked.none { it.equals(category, ignoreCase = true) }
            if (isLocked) {
                return emptyList()
            }
        }

        val filtered = allNotes.filter { note ->
            val noteTags = note.tagList.map { it.trim().removePrefix("#").trim() }
            val matchesInc = incTags.isEmpty() || incTags.all { inc ->
                noteTags.any { it.equals(inc, ignoreCase = true) }
            }
            val matchesExc = excTags.isEmpty() || excTags.none { exc ->
                noteTags.any { it.equals(exc, ignoreCase = true) }
            }

            !note.isArchived &&
            (query.isEmpty() || note.title.contains(query, ignoreCase = true) || note.content.contains(query, ignoreCase = true)) &&
            matchesInc &&
            matchesExc &&
            if (category != null) {
                note.category.equals(category, ignoreCase = true)
            } else {
                hiddenCats.none { it.equals(note.category, ignoreCase = true) }
            }
        }
        return when (order) {
            SortOrder.MANUAL -> {
                filtered.sortedWith(compareByDescending<Note> { it.isPinned }.thenBy { it.position }.thenByDescending { it.timestamp })
            }
            SortOrder.LAST_UPDATED -> {
                filtered.sortedWith(compareByDescending<Note> { it.isPinned }.thenByDescending { it.updatedAt }.thenByDescending { it.timestamp })
            }
            SortOrder.FIRST_UPDATED -> {
                filtered.sortedWith(compareByDescending<Note> { it.isPinned }.thenBy { it.updatedAt }.thenBy { it.timestamp })
            }
        }
    }

    val notesState: StateFlow<List<Note>> = combine(
        repository.allNotes,
        searchQuery,
        selectedCategory,
        sortOrder,
        includedTags,
        excludedTags,
        hiddenCategories,
        sessionUnlockedCategories
    ) { flows ->
        @Suppress("UNCHECKED_CAST")
        val allNotes = flows[0] as List<Note>
        @Suppress("UNCHECKED_CAST")
        val query = flows[1] as String
        @Suppress("UNCHECKED_CAST")
        val category = flows[2] as String?
        @Suppress("UNCHECKED_CAST")
        val order = flows[3] as SortOrder
        @Suppress("UNCHECKED_CAST")
        val incTags = flows[4] as Set<String>
        @Suppress("UNCHECKED_CAST")
        val excTags = flows[5] as Set<String>
        @Suppress("UNCHECKED_CAST")
        val hiddenCats = flows[6] as Set<String>
        @Suppress("UNCHECKED_CAST")
        val sessionUnlocked = flows[7] as Set<String>

        filterNotes(allNotes, category, query, incTags, excTags, hiddenCats, sessionUnlocked, order)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    val archivedNotesState: StateFlow<List<Note>> = combine(
        repository.allNotes,
        searchQuery
    ) { allNotes, query ->
        allNotes.filter { note ->
            note.isArchived &&
            (query.isEmpty() || note.title.contains(query, ignoreCase = true) || note.content.contains(query, ignoreCase = true))
        }.sortedByDescending { it.updatedAt }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _categories = MutableStateFlow<List<String>>(emptyList())
    val categories: StateFlow<List<String>> = _categories.asStateFlow()

    private val _tags = MutableStateFlow<List<String>>(emptyList())
    val tagsState: StateFlow<List<String>> = _tags.asStateFlow()

    init {
        _categories.value = CategoryPrefs.getCategories(context)
        _tags.value = CategoryPrefs.getTags(context)
        hiddenCategories.value = CategoryPrefs.getHiddenCategories(context)
    }

    fun toggleCategoryHidden(categoryName: String) {
        val current = hiddenCategories.value.toMutableSet()
        if (current.contains(categoryName)) {
            current.remove(categoryName)
        } else {
            current.add(categoryName)
        }
        hiddenCategories.value = current
        CategoryPrefs.saveHiddenCategories(context, current)
    }

    fun renameCategory(oldName: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed == oldName) return
        val currentList = _categories.value.toMutableList()
        val index = currentList.indexOf(oldName)
        if (index != -1) {
            currentList[index] = trimmed
            _categories.value = currentList
            CategoryPrefs.saveCategories(context, currentList)

            val currentHidden = hiddenCategories.value.toMutableSet()
            if (currentHidden.remove(oldName)) {
                currentHidden.add(trimmed)
                hiddenCategories.value = currentHidden
                CategoryPrefs.saveHiddenCategories(context, currentHidden)
            }

            if (selectedCategory.value == oldName) {
                selectedCategory.value = trimmed
            }

            viewModelScope.launch {
                repository.updateCategoryName(oldName, trimmed)
                SyncManager.triggerSyncNow(context, repository)
            }
        }
    }

    fun addTag(tagName: String) {
        val trimmed = tagName.trim().removePrefix("#").trim()
        if (trimmed.isEmpty()) return
        val currentList = _tags.value.toMutableList()
        if (!currentList.contains(trimmed)) {
            currentList.add(trimmed)
            _tags.value = currentList
            CategoryPrefs.saveTags(context, currentList)
            SyncManager.triggerSyncNow(context, repository)
        }
    }

    fun addCategory(categoryName: String) {
        val trimmed = categoryName.trim()
        if (trimmed.isEmpty()) return
        val currentList = _categories.value.toMutableList()
        if (!currentList.contains(trimmed)) {
            currentList.add(trimmed)
            _categories.value = currentList
            CategoryPrefs.saveCategories(context, currentList)
            SyncManager.triggerSyncNow(context, repository)
        }
    }

    fun saveNewCategoryOrder(newOrder: List<String>) {
        _categories.value = newOrder
        CategoryPrefs.saveCategories(context, newOrder)
        SyncManager.triggerSyncNow(context, repository)
    }

    fun deleteCategory(categoryName: String) {
        val currentList = _categories.value.toMutableList()
        if (currentList.remove(categoryName)) {
            _categories.value = currentList
            CategoryPrefs.saveCategories(context, currentList)
            if (selectedCategory.value == categoryName) {
                selectedCategory.value = null
            }
            SyncManager.triggerSyncNow(context, repository)
        }
    }

    fun setSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun setSelectedCategory(category: String?) {
        selectedCategory.value = category
    }

    fun toggleTagFilter(tag: String) {
        val cleanTag = tag.trim().removePrefix("#").trim()
        if (cleanTag.isEmpty()) return
        val currentInc = includedTags.value.toMutableSet()
        val currentExc = excludedTags.value.toMutableSet()

        val incMatch = currentInc.find { it.equals(cleanTag, ignoreCase = true) }
        val excMatch = currentExc.find { it.equals(cleanTag, ignoreCase = true) }

        if (incMatch != null) {
            // Included -> Excluded
            currentInc.remove(incMatch)
            currentExc.add(cleanTag)
        } else if (excMatch != null) {
            // Excluded -> None
            currentExc.remove(excMatch)
        } else {
            // None -> Included
            currentInc.add(cleanTag)
        }

        includedTags.value = currentInc
        excludedTags.value = currentExc
    }

    fun clearTagFilters() {
        includedTags.value = emptySet()
        excludedTags.value = emptySet()
        selectedTagFilter.value = null
    }

    fun setSelectedTagFilter(tag: String?) {
        if (tag == null) {
            clearTagFilters()
        } else {
            toggleTagFilter(tag)
        }
    }

    fun toggleLayout() {
        val next = !isGridLayout.value
        isGridLayout.value = next
        layoutPrefs.edit().putBoolean("is_grid_layout", next).apply()
    }

    fun archiveNote(note: Note) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val updated = note.copy(isArchived = true, isPinned = false, updatedAt = now)
            repository.updateFromSync(updated)
            SyncManager.syncSingleNoteFast(context, updated)
        }
    }

    fun unarchiveNote(note: Note) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val updated = note.copy(isArchived = false, updatedAt = now)
            repository.updateFromSync(updated)
            SyncManager.syncSingleNoteFast(context, updated)
        }
    }

    fun archiveSelectedNotes(selectedIds: Set<Int>) {
        viewModelScope.launch {
            val all = repository.allNotes.first()
            val now = System.currentTimeMillis()
            val updatedNotes = all.filter { it.id in selectedIds }.map { note ->
                note.copy(isArchived = true, isPinned = false, updatedAt = now).also {
                    repository.updateFromSync(it)
                }
            }
            SyncManager.syncBatchNotesFast(context, updatedNotes)
        }
    }

    fun refreshCategoriesAndTags() {
        _categories.value = CategoryPrefs.getCategories(context)
        _tags.value = CategoryPrefs.getTags(context)
    }

    fun insertNote(
        title: String,
        content: String,
        category: String,
        colorIndex: Int,
        isPinned: Boolean,
        imageUri: String? = null,
        isTaskList: Boolean = false,
        webUrl: String? = null,
        isScheduled: Boolean = false,
        scheduledTime: Long? = null,
        repeatFrequency: String? = null,
        repeatIntervalMinutes: Int? = null,
        repeatUntilTime: Long? = null,
        tags: String? = null,
        autoTags: String? = null,
        attachmentUri: String? = null,
        imageUrl: String? = null,
        imageStoragePath: String? = null,
        isPersistentNotification: Boolean = false,
        onSuccess: ((Note) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val note = Note(
                title = title,
                content = content,
                category = category.trim().ifEmpty { "General" },
                colorIndex = colorIndex,
                isPinned = isPinned,
                timestamp = now,
                createdAt = now,
                updatedAt = now,
                imageUri = imageUri,
                isTaskList = isTaskList,
                webUrl = webUrl,
                isScheduled = isScheduled,
                scheduledTime = scheduledTime,
                repeatFrequency = repeatFrequency,
                repeatIntervalMinutes = repeatIntervalMinutes,
                repeatUntilTime = repeatUntilTime,
                tags = tags,
                autoTags = autoTags,
                attachmentUri = attachmentUri,
                imageUrl = imageUrl,
                imageStoragePath = imageStoragePath,
                isPersistentNotification = isPersistentNotification
            )
            val generatedId = repository.insert(note)
            val insertedNote = note.copy(id = generatedId.toInt())
            onSuccess?.invoke(insertedNote)
            SyncManager.syncSingleNoteFast(context, insertedNote)
        }
    }

    fun updateNote(note: Note) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val updated = note.copy(timestamp = now, updatedAt = now)
            repository.updateFromSync(updated)
            SyncManager.syncSingleNoteFast(context, updated)
        }
    }

    fun updateNoteRaw(note: Note) {
        viewModelScope.launch {
            val updated = note.copy(updatedAt = System.currentTimeMillis())
            repository.updateFromSync(updated)
            SyncManager.syncSingleNoteFast(context, updated)
        }
    }

    fun updateNotePositions(newOrderList: List<Note>) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val changedNotes = mutableListOf<Note>()
            newOrderList.forEachIndexed { index, note ->
                if (note.position != index) {
                    val updated = note.copy(position = index, updatedAt = now)
                    repository.updateFromSync(updated)
                    changedNotes.add(updated)
                }
            }
            if (changedNotes.isNotEmpty()) {
                SyncManager.syncBatchNotesFast(context, changedNotes)
            }
        }
    }

    fun reorderNoteUp(note: Note) {
        val currentList = notesState.value.toMutableList()
        val index = currentList.indexOfFirst { it.id == note.id }
        if (index > 0) {
            val prev = currentList[index - 1]
            currentList[index - 1] = note
            currentList[index] = prev
            updateNotePositions(currentList)
        }
    }

    fun reorderNoteDown(note: Note) {
        val currentList = notesState.value.toMutableList()
        val index = currentList.indexOfFirst { it.id == note.id }
        if (index >= 0 && index < currentList.size - 1) {
            val next = currentList[index + 1]
            currentList[index + 1] = note
            currentList[index] = next
            updateNotePositions(currentList)
        }
    }

    fun togglePin(note: Note) {
        viewModelScope.launch {
            val updated = note.copy(isPinned = !note.isPinned, updatedAt = System.currentTimeMillis())
            repository.updateFromSync(updated)
            SyncManager.syncSingleNoteFast(context, updated)
        }
    }

    fun deleteNote(note: Note) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val softDeletedNote = note.copy(
                deletedAt = now,
                updatedAt = now
            )
            repository.updateFromSync(softDeletedNote)
            try {
                com.example.NotificationScheduler.cancel(context, note.id)
                androidx.core.app.NotificationManagerCompat.from(context).cancel(note.id)
            } catch (e: Exception) {
                e.printStackTrace()
            }
            SyncManager.syncNoteDeletionFast(context, softDeletedNote)
        }
    }
}

class NoteViewModelFactory(private val repository: NoteRepository, private val context: Context) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(NoteViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return NoteViewModel(repository, context) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
