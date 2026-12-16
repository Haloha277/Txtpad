package com.example.presentation.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.LockCredentialsState
import com.example.data.repository.RestoreSummary
import com.example.data.repository.TxtPadRepository
import com.example.domain.model.AppSettings
import com.example.domain.model.BackupConflictResolution
import com.example.domain.model.BackupPreview
import com.example.domain.model.DisplayMode
import com.example.domain.model.FolderItem
import com.example.domain.model.HomeFilter
import com.example.domain.model.SortOption
import com.example.domain.model.TagItem
import com.example.domain.model.TxtDocument
import com.example.storage.ParsedBackupArchive
import com.example.storage.SafStorageManager
import com.example.storage.StorageFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val searchQuery: String = "",
    val activeFilter: HomeFilter = HomeFilter.ALL,
    val selectedTagId: String? = null,
    val currentFolderId: String? = null,
    val snackbarMessage: String? = null,
    val backupPreview: BackupPreview? = null,
    val pendingRestoreArchive: ParsedBackupArchive? = null,
    val isBusy: Boolean = false
)

@OptIn(FlowPreview::class)
class MainViewModel(
    val repository: TxtPadRepository,
    val safStorageManager: SafStorageManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    val documents: StateFlow<List<TxtDocument>> = repository.documentsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val folders: StateFlow<List<FolderItem>> = repository.foldersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val tags: StateFlow<List<TagItem>> = repository.tagsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<AppSettings> = repository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val lockCredentials: StateFlow<LockCredentialsState> = repository.lockCredentialsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LockCredentialsState())

    private val debouncedSearchFlow = _uiState
        .map { it.searchQuery.trim() }
        .distinctUntilChanged()
        .debounce(150L)

    val filteredDocuments: StateFlow<List<TxtDocument>> = combine(
        documents,
        settings,
        _uiState.map { Triple(it.activeFilter, it.selectedTagId, it.currentFolderId) }.distinctUntilChanged(),
        debouncedSearchFlow
    ) { docs, currentSettings, (activeFilter, selectedTagId, currentFolderId), query ->
        var list = when (activeFilter) {
            HomeFilter.ALL -> docs
            HomeFilter.RECENT -> docs.sortedByDescending { maxOf(it.lastOpenedAt, it.updatedAt) }
            HomeFilter.FAVORITES -> docs.filter { it.isFavorite }
            HomeFilter.LOCKED -> docs.filter { it.isLocked }
            HomeFilter.FOLDERS -> if (currentFolderId != null) {
                docs.filter { it.folderId == currentFolderId }
            } else {
                docs
            }
        }

        if (selectedTagId != null) {
            list = list.filter { doc -> doc.tags.any { it.id == selectedTagId } }
        }

        if (query.isNotEmpty()) {
            list = list.filter { doc ->
                doc.fullFileName.contains(query, ignoreCase = true) ||
                    (!doc.isLocked && (
                        doc.localDraftContent.contains(query, ignoreCase = true) ||
                            doc.contentPreview.contains(query, ignoreCase = true)
                        )) ||
                    doc.tags.any { it.name.contains(query, ignoreCase = true) }
            }
        }

        sortDocuments(list, currentSettings.sortOption)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun sortDocuments(list: List<TxtDocument>, sortOption: SortOption): List<TxtDocument> {
        return when (sortOption) {
            SortOption.MODIFIED_DESC -> list.sortedByDescending { it.updatedAt }
            SortOption.CREATED_DESC -> list.sortedByDescending { it.createdAt }
            SortOption.NAME_ASC -> list.sortedBy { it.fullFileName.lowercase() }
            SortOption.NAME_DESC -> list.sortedByDescending { it.fullFileName.lowercase() }
            SortOption.SIZE_DESC -> list.sortedByDescending { it.sizeBytes }
            SortOption.SIZE_ASC -> list.sortedBy { it.sizeBytes }
        }
    }

    fun setSearchQuery(query: String) {
        _uiState.value = _uiState.value.copy(searchQuery = query)
    }

    fun setFilter(filter: HomeFilter) {
        _uiState.value = _uiState.value.copy(activeFilter = filter)
    }

    fun toggleTagFilter(tagId: String?) {
        val current = _uiState.value.selectedTagId
        _uiState.value = _uiState.value.copy(selectedTagId = if (current == tagId) null else tagId)
    }

    fun setCurrentFolder(folderId: String?) {
        _uiState.value = _uiState.value.copy(currentFolderId = folderId)
    }

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(snackbarMessage = null)
    }

    fun showMessage(msg: String) {
        _uiState.value = _uiState.value.copy(snackbarMessage = msg)
    }

    fun createNewDocument(
        title: String = "Untitled",
        folderId: String? = _uiState.value.currentFolderId,
        onCreated: (TxtDocument) -> Unit
    ) {
        viewModelScope.launch {
            val doc = repository.createNewDocument(title = title, folderId = folderId)
            onCreated(doc)
        }
    }

    fun importFromUri(uri: Uri, folderId: String? = null, onImported: (TxtDocument) -> Unit = {}) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true)
            val result = repository.importFromUri(uri, folderId)
            _uiState.value = _uiState.value.copy(isBusy = false)
            result.onSuccess { doc ->
                showMessage("Imported ${doc.fullFileName}")
                onImported(doc)
            }.onFailure { err ->
                showMessage((err as? StorageFailure)?.userMessage ?: err.message ?: "Import failed")
            }
        }
    }

    fun renameDocument(documentId: String, newTitle: String) {
        viewModelScope.launch {
            repository.renameDocument(documentId, newTitle)
                .onSuccess { showMessage("Renamed to ${it.fullFileName}") }
                .onFailure { showMessage(it.message ?: "Rename failed") }
        }
    }

    fun duplicateDocument(documentId: String) {
        viewModelScope.launch {
            repository.duplicateDocument(documentId)
                .onSuccess { showMessage("Duplicated as ${it.fullFileName}") }
                .onFailure { showMessage(it.message ?: "Duplicate failed") }
        }
    }

    fun moveDocument(documentId: String, targetFolderId: String?) {
        viewModelScope.launch {
            repository.moveDocument(documentId, targetFolderId)
            showMessage("Document moved")
        }
    }

    fun toggleFavorite(documentId: String) {
        viewModelScope.launch {
            repository.toggleFavorite(documentId)
        }
    }

    fun deleteDocument(documentId: String, deleteExternalFile: Boolean) {
        viewModelScope.launch {
            repository.deleteDocument(documentId, deleteExternalFile)
            showMessage("Document deleted")
        }
    }

    fun lockDocument(documentId: String, onNeedPinSetup: () -> Unit) {
        viewModelScope.launch {
            if (!repository.hasPinConfigured()) {
                onNeedPinSetup()
                return@launch
            }
            repository.lockDocument(documentId)
                .onSuccess { showMessage("${it.fullFileName} encrypted & locked") }
                .onFailure { showMessage(it.message ?: "Could not lock document") }
        }
    }

    fun unlockDocument(documentId: String) {
        viewModelScope.launch {
            repository.unlockDocument(documentId)
                .onSuccess { showMessage("${it.fullFileName} unlocked") }
                .onFailure { showMessage(it.message ?: "Could not unlock document") }
        }
    }

    fun exportDocumentToUri(documentId: String, targetUri: Uri) {
        viewModelScope.launch {
            repository.exportDecryptedCopyToUri(documentId, targetUri)
                .onSuccess { bytes -> showMessage("Exported plain TXT ($bytes bytes)") }
                .onFailure { err ->
                    showMessage((err as? StorageFailure)?.userMessage ?: err.message ?: "Export failed")
                }
        }
    }

    fun createFolder(name: String, parentId: String? = null, colorIndex: Int = 0) {
        viewModelScope.launch {
            val folder = repository.createFolder(name, parentId, colorIndex)
            showMessage("Folder '${folder.name}' created")
        }
    }

    fun renameFolder(folderId: String, newName: String) {
        viewModelScope.launch {
            repository.renameFolder(folderId, newName)
            showMessage("Folder renamed")
        }
    }

    fun deleteFolder(folderId: String) {
        viewModelScope.launch {
            if (_uiState.value.currentFolderId == folderId) {
                _uiState.value = _uiState.value.copy(currentFolderId = null)
            }
            repository.deleteFolder(folderId)
            showMessage("Folder deleted (documents preserved)")
        }
    }

    fun createTag(name: String, colorIndex: Int = 0, onCreated: (TagItem) -> Unit = {}) {
        viewModelScope.launch {
            if (name.isBlank()) return@launch
            val tag = repository.createTag(name, colorIndex)
            onCreated(tag)
        }
    }

    fun setDocumentTags(documentId: String, tagIds: Set<String>) {
        viewModelScope.launch {
            repository.setDocumentTags(documentId, tagIds)
            showMessage("Tags updated")
        }
    }

    fun deleteTag(tagId: String) {
        viewModelScope.launch {
            repository.deleteTag(tagId)
        }
    }

    fun setDisplayMode(mode: DisplayMode) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(displayMode = mode) }
        }
    }

    fun setSortOption(option: SortOption) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(sortOption = option) }
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            repository.updateSettings(transform)
        }
    }

    fun setDefaultTreeUri(uri: Uri) {
        safStorageManager.takePersistablePermission(uri, write = true)
        viewModelScope.launch {
            repository.updateSettings { it.copy(defaultTreeUri = uri.toString()) }
            showMessage("Default save folder updated")
        }
    }

    fun clearDefaultTreeUri() {
        viewModelScope.launch {
            repository.updateSettings { it.copy(defaultTreeUri = null) }
            showMessage("Default save folder cleared")
        }
    }

    fun clearTemporaryDrafts() {
        viewModelScope.launch {
            val count = repository.clearSyncedTemporaryDrafts()
            showMessage("Cleared $count synced temporary draft(s)")
        }
    }

    fun setPin(newPin: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.setOrChangePin(newPin)
            showMessage("Security PIN updated")
            onDone()
        }
    }

    fun exportBackupZip(targetZipUri: Uri, selectedIds: Set<String>) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true)
            val result = repository.exportBackupZip(targetZipUri, selectedIds)
            _uiState.value = _uiState.value.copy(isBusy = false)
            result.onSuccess { bytes ->
                showMessage("ZIP backup saved ($bytes bytes)")
            }.onFailure { err ->
                showMessage((err as? StorageFailure)?.userMessage ?: err.message ?: "Backup failed")
            }
        }
    }

    fun inspectBackupZip(sourceZipUri: Uri) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true)
            val result = repository.inspectBackupZip(sourceZipUri)
            _uiState.value = _uiState.value.copy(isBusy = false)
            result.onSuccess { (preview, archive) ->
                _uiState.value = _uiState.value.copy(
                    backupPreview = preview,
                    pendingRestoreArchive = archive
                )
            }.onFailure { err ->
                showMessage((err as? StorageFailure)?.userMessage ?: err.message ?: "Invalid backup archive")
            }
        }
    }

    fun confirmRestoreBackup(resolution: BackupConflictResolution, onDone: (RestoreSummary) -> Unit = {}) {
        val archive = _uiState.value.pendingRestoreArchive ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true)
            val summary = repository.restoreFromBackup(archive, resolution)
            _uiState.value = _uiState.value.copy(
                isBusy = false,
                backupPreview = null,
                pendingRestoreArchive = null
            )
            showMessage("Restored ${summary.restoredCount} document(s), skipped ${summary.skippedCount}")
            onDone(summary)
        }
    }

    fun dismissBackupPreview() {
        _uiState.value = _uiState.value.copy(backupPreview = null, pendingRestoreArchive = null)
    }

    class Factory(
        private val repository: TxtPadRepository,
        private val safStorageManager: SafStorageManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(repository, safStorageManager) as T
        }
    }
}
