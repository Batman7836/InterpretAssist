package com.example.interpretassist.ui.glossary

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.data.glossary.GlossaryFileParser
import com.example.interpretassist.data.local.prefs.UserSettingsDataStore
import com.example.interpretassist.domain.repository.GlossaryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class GlossaryViewModel(
    private val glossaryRepository: GlossaryRepository,
    private val userSettingsDataStore: UserSettingsDataStore,
    private val glossaryFileParser: GlossaryFileParser,
    private val contentResolver: ContentResolver
) : ViewModel() {

    private val _uiState = MutableStateFlow(GlossaryUiState())
    val uiState: StateFlow<GlossaryUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            glossaryRepository.seedDefaultEntriesIfEmpty()
            glossaryRepository.observeCollections().collectLatest { collections ->
                _uiState.update { state ->
                    val validSelectedId = state.selectedCollectionId?.takeIf { id ->
                        collections.any { it.id == id }
                    }
                    state.copy(
                        collections = collections,
                        selectedCollectionId = validSelectedId
                    )
                }
            }
        }

        viewModelScope.launch {
            userSettingsDataStore.settingsFlow.collectLatest { settings ->
                _uiState.update {
                    it.copy(
                        sourceLanguage = settings.sourceLanguage,
                        targetLanguage = settings.targetLanguage
                    )
                }
            }
        }

        viewModelScope.launch {
            _uiState
                .map { it.selectedCollectionId }
                .distinctUntilChanged()
                .flatMapLatest { selectedId ->
                    if (selectedId == null) {
                        flowOf(emptyList())
                    } else {
                        glossaryRepository.observeEntriesForCollection(selectedId)
                    }
                }
                .collectLatest { entries ->
                    _uiState.update { it.copy(entries = entries) }
                }
        }
    }

    fun openCollection(collectionId: Long) {
        _uiState.update { it.copy(selectedCollectionId = collectionId) }
    }

    fun closeCollection() {
        _uiState.update { it.copy(selectedCollectionId = null) }
    }

    fun createCollection(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val newId = glossaryRepository.createCollection(name = trimmed, isActive = true)
            _uiState.update {
                it.copy(
                    selectedCollectionId = newId,
                    statusMessage = "Created glossary \"$trimmed\""
                )
            }
        }
    }

    fun toggleCollectionActive(collectionId: Long, isActive: Boolean) {
        viewModelScope.launch {
            glossaryRepository.setCollectionActive(collectionId, isActive)
        }
    }

    fun renameCollection(collectionId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            glossaryRepository.renameCollection(collectionId, trimmed)
            _uiState.update { it.copy(statusMessage = "Renamed glossary to \"$trimmed\"") }
        }
    }

    fun deleteCollection(collectionId: Long) {
        val name = _uiState.value.collections.firstOrNull { it.id == collectionId }?.name
        viewModelScope.launch {
            glossaryRepository.deleteCollection(collectionId)
            _uiState.update { state ->
                state.copy(
                    selectedCollectionId = if (state.selectedCollectionId == collectionId) null else state.selectedCollectionId,
                    statusMessage = name?.let { "Deleted glossary \"$it\"" } ?: "Glossary deleted"
                )
            }
        }
    }

    fun upsertEntry(
        entryId: Long = 0L,
        sourceTerm: String,
        targetTerm: String,
        sourceLanguage: AppLanguage,
        targetLanguage: AppLanguage,
        notes: String
    ) {
        if (sourceTerm.isBlank() || targetTerm.isBlank()) return
        val collectionId = _uiState.value.selectedCollectionId
        viewModelScope.launch {
            glossaryRepository.upsertEntry(
                sourceTerm = sourceTerm,
                targetTerm = targetTerm,
                sourceLanguageCode = sourceLanguage.code,
                targetLanguageCode = targetLanguage.code,
                notes = notes,
                collectionId = collectionId,
                entryId = entryId
            )
            _uiState.update {
                it.copy(
                    statusMessage = if (entryId > 0L) "Updated \"$sourceTerm\"" else "Saved \"$sourceTerm\""
                )
            }
        }
    }

    fun deleteEntry(id: Long) {
        viewModelScope.launch {
            glossaryRepository.deleteEntry(id)
        }
    }

    fun parseImportedFile(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingFile = true) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val fileName = resolveDisplayName(uri) ?: "Imported Glossary"
                    val mimeType = contentResolver.getType(uri)
                    val parsed = contentResolver.openInputStream(uri)?.use { stream ->
                        glossaryFileParser.parse(
                            inputStream = stream,
                            mimeType = mimeType,
                            fileName = fileName
                        )
                    } ?: error("Could not open selected file.")
                    fileName to parsed
                }
            }

            result.fold(
                onSuccess = { (fileName, parsed) ->
                    if (parsed.terms.isEmpty()) {
                        _uiState.update {
                            it.copy(
                                isImportingFile = false,
                                statusMessage = "No valid glossary pairs found in \"$fileName\"."
                            )
                        }
                    } else {
                        val suggestedName = fileName
                            .substringBeforeLast('.')
                            .trim()
                            .ifEmpty { "Imported Glossary" }
                        _uiState.update { state ->
                            state.copy(
                                isImportingFile = false,
                                importPreview = GlossaryImportPreview(
                                    fileName = fileName,
                                    format = parsed.format,
                                    terms = parsed.terms,
                                    suggestedCollectionName = suggestedName,
                                    sourceLanguage = state.sourceLanguage,
                                    targetLanguage = state.targetLanguage
                                )
                            )
                        }
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isImportingFile = false,
                            statusMessage = "Import failed: ${err.message ?: "unsupported or unreadable file"}"
                        )
                    }
                }
            )
        }
    }

    fun confirmImport(
        createNewCollection: Boolean,
        newCollectionName: String,
        targetCollectionId: Long?,
        sourceLanguage: AppLanguage,
        targetLanguage: AppLanguage
    ) {
        val preview = _uiState.value.importPreview ?: return
        viewModelScope.launch {
            val resolvedCollectionId = if (createNewCollection || targetCollectionId == null) {
                val name = newCollectionName.trim().ifEmpty { preview.suggestedCollectionName }
                glossaryRepository.createCollection(name = name, isActive = true)
            } else {
                targetCollectionId
            }

            val importedCount = glossaryRepository.importTermsIntoCollection(
                collectionId = resolvedCollectionId,
                terms = preview.terms,
                defaultSourceCode = sourceLanguage.code,
                defaultTargetCode = targetLanguage.code
            )

            _uiState.update {
                it.copy(
                    importPreview = null,
                    selectedCollectionId = resolvedCollectionId,
                    statusMessage = "Imported $importedCount term(s) from ${preview.fileName}"
                )
            }
        }
    }

    fun dismissImportPreview() {
        _uiState.update { it.copy(importPreview = null) }
    }

    fun exportCsv() {
        val csv = glossaryRepository.exportToCsv(_uiState.value.entries)
        _uiState.update { it.copy(csvPreview = csv) }
    }

    fun importCsv(csvText: String) {
        viewModelScope.launch {
            val state = _uiState.value
            val importedCount = glossaryRepository.importFromCsv(
                csvContent = csvText,
                defaultSourceCode = state.sourceLanguage.code,
                defaultTargetCode = state.targetLanguage.code,
                collectionId = state.selectedCollectionId
            )
            _uiState.update {
                it.copy(
                    csvPreview = null,
                    statusMessage = "Imported $importedCount glossary term(s)"
                )
            }
        }
    }

    fun dismissCsvDialog() {
        _uiState.update { it.copy(csvPreview = null) }
    }

    fun consumeStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            return cursor.getString(idx)
                        }
                    }
                }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    class Factory(
        private val glossaryRepository: GlossaryRepository,
        private val userSettingsDataStore: UserSettingsDataStore,
        private val glossaryFileParser: GlossaryFileParser,
        private val contentResolver: ContentResolver
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return GlossaryViewModel(
                glossaryRepository = glossaryRepository,
                userSettingsDataStore = userSettingsDataStore,
                glossaryFileParser = glossaryFileParser,
                contentResolver = contentResolver
            ) as T
        }
    }
}
