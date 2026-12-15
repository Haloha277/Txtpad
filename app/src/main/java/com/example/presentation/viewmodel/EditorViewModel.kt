package com.example.presentation.viewmodel

import android.net.Uri
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.repository.TxtPadRepository
import com.example.domain.editor.UndoRedoManager
import com.example.domain.model.AppSettings
import com.example.domain.model.SaveStatus
import com.example.domain.model.TxtDocument
import com.example.storage.StorageFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

data class EditorUiState(
    val document: TxtDocument? = null,
    val title: String = "Untitled",
    val textFieldValue: TextFieldValue = TextFieldValue(""),
    val saveStatus: SaveStatus = SaveStatus.DRAFT,
    val statusMessage: String? = null,
    val warningMessage: String? = null,
    val isLoading: Boolean = true,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val showFindBar: Boolean = false,
    val findQuery: String = "",
    val replaceQuery: String = "",
    val caseSensitive: Boolean = false,
    val wholeWord: Boolean = false,
    val matchRanges: List<IntRange> = emptyList(),
    val currentMatchIndex: Int = -1
)

class EditorViewModel(
    private val documentId: String,
    private val repository: TxtPadRepository
) : ViewModel() {

    private val undoRedoManager = UndoRedoManager()
    private var autosaveJob: Job? = null
    private var matchJob: Job? = null
    private var undoDebounceJob: Job? = null
    private var isInitialized = false

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    val settings: StateFlow<AppSettings> = repository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    init {
        loadDocument()
        viewModelScope.launch {
            repository.observeDocument(documentId).collect { doc ->
                if (doc != null && isInitialized) {
                    _uiState.value = _uiState.value.copy(document = doc)
                }
            }
        }
    }

    private fun loadDocument() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            val result = repository.loadDocumentContent(documentId)
            result.onSuccess { loaded ->
                undoRedoManager.reset(loaded.content)
                isInitialized = true
                _uiState.value = _uiState.value.copy(
                    document = loaded.document,
                    title = loaded.document.title,
                    textFieldValue = TextFieldValue(
                        text = loaded.content,
                        selection = TextRange(loaded.content.length)
                    ),
                    saveStatus = when {
                        loaded.document.isLocked -> SaveStatus.SAVED
                        loaded.document.hasExternalUri && !loaded.document.isDirty -> SaveStatus.SAVED
                        else -> SaveStatus.DRAFT
                    },
                    warningMessage = loaded.warningMessage,
                    isLoading = false,
                    canUndo = false,
                    canRedo = false
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    saveStatus = SaveStatus.ERROR,
                    statusMessage = (err as? StorageFailure)?.userMessage
                        ?: err.message
                        ?: "Failed to load document"
                )
            }
        }
    }

    fun onTitleChanged(newTitle: String) {
        _uiState.value = _uiState.value.copy(title = newTitle)
        scheduleAutosave()
    }

    fun onTextFieldValueChanged(newValue: TextFieldValue) {
        val oldText = _uiState.value.textFieldValue.text
        val textChanged = newValue.text.length != oldText.length || newValue.text != oldText

        _uiState.value = _uiState.value.copy(textFieldValue = newValue)

        if (textChanged) {
            val isBulkEdit = abs(newValue.text.length - oldText.length) > 1
            if (isBulkEdit) {
                undoDebounceJob?.cancel()
                undoRedoManager.recordChange(newValue.text)
                _uiState.value = _uiState.value.copy(
                    canUndo = undoRedoManager.canUndo(),
                    canRedo = undoRedoManager.canRedo()
                )
            } else {
                undoDebounceJob?.cancel()
                undoDebounceJob = viewModelScope.launch {
                    delay(220L)
                    undoRedoManager.recordChange(_uiState.value.textFieldValue.text)
                    _uiState.value = _uiState.value.copy(
                        canUndo = undoRedoManager.canUndo(),
                        canRedo = undoRedoManager.canRedo()
                    )
                }
            }

            if (_uiState.value.findQuery.isNotEmpty()) {
                scheduleMatchRecompute()
            }
            scheduleAutosave()
        }
    }

    private fun scheduleAutosave() {
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch {
            val currentSettings = repository.settingsFlow.first()
            val delayMs = currentSettings.autosaveIntervalMs.coerceIn(500L, 1200L)
            if (!currentSettings.autosaveEnabled) {
                delay(delayMs)
                persistChanges(writeExternal = false)
                return@launch
            }
            _uiState.value = _uiState.value.copy(saveStatus = SaveStatus.SAVING)
            delay(delayMs)
            persistChanges(writeExternal = true)
        }
    }

    private suspend fun persistChanges(writeExternal: Boolean) {
        val state = _uiState.value
        val result = repository.saveDocumentChanges(
            documentId = documentId,
            title = state.title,
            content = state.textFieldValue.text,
            writeExternalIfLinked = writeExternal
        )
        result.onSuccess { doc ->
            _uiState.value = _uiState.value.copy(
                document = doc,
                saveStatus = if (doc.hasExternalUri || doc.isLocked) SaveStatus.SAVED else SaveStatus.DRAFT,
                statusMessage = null
            )
        }.onFailure { err ->
            _uiState.value = _uiState.value.copy(
                saveStatus = SaveStatus.ERROR,
                statusMessage = (err as? StorageFailure)?.userMessage
                    ?: err.message
                    ?: "Save failed — draft preserved locally"
            )
        }
    }

    fun flushPendingSave() {
        if (!isInitialized) return
        autosaveJob?.cancel()
        undoDebounceJob?.cancel()
        undoRedoManager.recordChange(_uiState.value.textFieldValue.text)
        viewModelScope.launch {
            val currentSettings = repository.settingsFlow.first()
            persistChanges(writeExternal = currentSettings.autosaveEnabled)
        }
    }

    fun manualSave(requestCreateDocumentPicker: (suggestedFileName: String) -> Unit) {
        autosaveJob?.cancel()
        val state = _uiState.value
        val doc = state.document
        if (doc == null || (!doc.hasExternalUri && !doc.isLocked)) {
            val suggested = state.title.trim().ifEmpty { "Untitled" }
            val withExt = if (suggested.endsWith(".txt", ignoreCase = true)) suggested else "$suggested.txt"
            requestCreateDocumentPicker(withExt)
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(saveStatus = SaveStatus.SAVING)
            persistChanges(writeExternal = true)
        }
    }

    fun onExternalDocumentCreated(uri: Uri) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(saveStatus = SaveStatus.SAVING)
            val state = _uiState.value
            val result = repository.bindExternalUriAndSave(
                documentId = documentId,
                targetUri = uri,
                title = state.title,
                content = state.textFieldValue.text
            )
            result.onSuccess { doc ->
                _uiState.value = _uiState.value.copy(
                    document = doc,
                    title = doc.title,
                    saveStatus = SaveStatus.SAVED,
                    statusMessage = "Saved to ${doc.fullFileName}"
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    saveStatus = SaveStatus.ERROR,
                    statusMessage = (err as? StorageFailure)?.userMessage
                        ?: err.message
                        ?: "Failed to save to selected location"
                )
            }
        }
    }

    fun undo() {
        undoDebounceJob?.cancel()
        undoRedoManager.recordChange(_uiState.value.textFieldValue.text)
        val prev = undoRedoManager.undo() ?: return
        applyProgrammaticText(prev)
    }

    fun redo() {
        val next = undoRedoManager.redo() ?: return
        applyProgrammaticText(next)
    }

    fun selectAll() {
        val current = _uiState.value.textFieldValue
        _uiState.value = _uiState.value.copy(
            textFieldValue = current.copy(selection = TextRange(0, current.text.length))
        )
    }

    fun getSelectedOrAllText(): String {
        val tfv = _uiState.value.textFieldValue
        return if (!tfv.selection.collapsed) {
            tfv.text.substring(tfv.selection.min, tfv.selection.max)
        } else {
            tfv.text
        }
    }

    fun cutSelection(): String? {
        val tfv = _uiState.value.textFieldValue
        if (tfv.selection.collapsed) return null
        val min = tfv.selection.min
        val max = tfv.selection.max
        val cutText = tfv.text.substring(min, max)
        val newText = tfv.text.removeRange(min, max)
        undoRedoManager.recordChange(newText)
        applyProgrammaticText(newText, TextRange(min))
        return cutText
    }

    fun pasteText(clipboardText: String) {
        if (clipboardText.isEmpty()) return
        val tfv = _uiState.value.textFieldValue
        val min = tfv.selection.min
        val max = tfv.selection.max
        val newText = buildString(tfv.text.length - (max - min) + clipboardText.length) {
            append(tfv.text, 0, min)
            append(clipboardText)
            append(tfv.text, max, tfv.text.length)
        }
        val cursor = min + clipboardText.length
        undoRedoManager.recordChange(newText)
        applyProgrammaticText(newText, TextRange(cursor))
    }

    fun insertTab(tabWidth: Int) {
        val spaces = " ".repeat(tabWidth.coerceIn(2, 8))
        pasteText(spaces)
    }

    fun toggleFindBar(show: Boolean? = null) {
        val next = show ?: !_uiState.value.showFindBar
        _uiState.value = _uiState.value.copy(showFindBar = next)
    }

    fun updateFindQuery(query: String) {
        _uiState.value = _uiState.value.copy(findQuery = query)
        scheduleMatchRecompute()
    }

    fun updateReplaceQuery(query: String) {
        _uiState.value = _uiState.value.copy(replaceQuery = query)
    }

    fun toggleCaseSensitive() {
        _uiState.value = _uiState.value.copy(caseSensitive = !_uiState.value.caseSensitive)
        scheduleMatchRecompute()
    }

    fun toggleWholeWord() {
        _uiState.value = _uiState.value.copy(wholeWord = !_uiState.value.wholeWord)
        scheduleMatchRecompute()
    }

    fun nextMatch() {
        val matches = _uiState.value.matchRanges
        if (matches.isEmpty()) return
        val nextIdx = (_uiState.value.currentMatchIndex + 1) % matches.size
        focusMatch(nextIdx)
    }

    fun previousMatch() {
        val matches = _uiState.value.matchRanges
        if (matches.isEmpty()) return
        val prevIdx = if (_uiState.value.currentMatchIndex <= 0) matches.lastIndex else _uiState.value.currentMatchIndex - 1
        focusMatch(prevIdx)
    }

    fun replaceCurrent() {
        val state = _uiState.value
        val matches = state.matchRanges
        val idx = state.currentMatchIndex
        if (matches.isEmpty() || idx !in matches.indices) return
        val range = matches[idx]
        val text = state.textFieldValue.text
        val newText = text.replaceRange(range.first, range.last + 1, state.replaceQuery)
        undoRedoManager.recordChange(newText)
        val afterCursor = range.first + state.replaceQuery.length
        applyProgrammaticText(newText, TextRange(afterCursor))
    }

    fun replaceAll() {
        val state = _uiState.value
        val query = state.findQuery
        if (query.isEmpty()) return
        viewModelScope.launch {
            val text = state.textFieldValue.text
            val (newText, count) = withContext(Dispatchers.Default) {
                val escaped = Regex.escape(query)
                val pattern = if (state.wholeWord) "\\b$escaped\\b" else escaped
                val options = if (state.caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
                val regex = Regex(pattern, options)
                var replacedCount = 0
                val result = regex.replace(text) {
                    replacedCount++
                    Regex.escapeReplacement(state.replaceQuery)
                }
                result to replacedCount
            }
            if (count > 0) {
                undoRedoManager.recordChange(newText)
                _uiState.value = _uiState.value.copy(
                    textFieldValue = TextFieldValue(newText, TextRange(newText.length)),
                    canUndo = undoRedoManager.canUndo(),
                    canRedo = undoRedoManager.canRedo(),
                    matchRanges = emptyList(),
                    currentMatchIndex = -1,
                    statusMessage = "Replaced $count occurrence(s)"
                )
                scheduleAutosave()
            }
        }
    }

    fun clearStatusMessage() {
        _uiState.value = _uiState.value.copy(statusMessage = null, warningMessage = null)
    }

    private fun focusMatch(index: Int) {
        val range = _uiState.value.matchRanges.getOrNull(index) ?: return
        _uiState.value = _uiState.value.copy(
            currentMatchIndex = index,
            textFieldValue = _uiState.value.textFieldValue.copy(
                selection = TextRange(range.first, range.last + 1)
            )
        )
    }

    private fun applyProgrammaticText(
        newText: String,
        selection: TextRange = TextRange(newText.length)
    ) {
        _uiState.value = _uiState.value.copy(
            textFieldValue = TextFieldValue(newText, selection),
            canUndo = undoRedoManager.canUndo(),
            canRedo = undoRedoManager.canRedo()
        )
        if (_uiState.value.findQuery.isNotEmpty()) {
            scheduleMatchRecompute()
        }
        scheduleAutosave()
    }

    private fun scheduleMatchRecompute() {
        matchJob?.cancel()
        val snapshot = _uiState.value
        val query = snapshot.findQuery
        if (query.isEmpty()) {
            _uiState.value = snapshot.copy(matchRanges = emptyList(), currentMatchIndex = -1)
            return
        }
        val text = snapshot.textFieldValue.text
        matchJob = viewModelScope.launch {
            if (text.length > 25_000) {
                delay(120L)
            }
            val matches = withContext(Dispatchers.Default) {
                val escaped = Regex.escape(query)
                val pattern = if (snapshot.wholeWord) "\\b$escaped\\b" else escaped
                val options = if (snapshot.caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
                val regex = Regex(pattern, options)
                regex.findAll(text).take(500).map { it.range }.toList()
            }
            val latest = _uiState.value
            val nextIdx = if (matches.isEmpty()) -1 else latest.currentMatchIndex.coerceIn(0, matches.lastIndex)
            _uiState.value = latest.copy(matchRanges = matches, currentMatchIndex = nextIdx)
        }
    }

    class Factory(
        private val documentId: String,
        private val repository: TxtPadRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return EditorViewModel(documentId, repository) as T
        }
    }
}
