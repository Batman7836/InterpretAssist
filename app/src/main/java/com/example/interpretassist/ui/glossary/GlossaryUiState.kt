package com.example.interpretassist.ui.glossary

import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.data.glossary.GlossaryFileFormat
import com.example.interpretassist.domain.model.GlossaryCollection
import com.example.interpretassist.domain.model.GlossaryEntry
import com.example.interpretassist.domain.repository.ImportedGlossaryTerm

data class GlossaryImportPreview(
    val fileName: String,
    val format: GlossaryFileFormat,
    val terms: List<ImportedGlossaryTerm>,
    val suggestedCollectionName: String,
    val sourceLanguage: AppLanguage,
    val targetLanguage: AppLanguage
)

data class GlossaryUiState(
    val collections: List<GlossaryCollection> = emptyList(),
    val selectedCollectionId: Long? = null,
    val entries: List<GlossaryEntry> = emptyList(),
    val sourceLanguage: AppLanguage = AppLanguage.ENGLISH,
    val targetLanguage: AppLanguage = AppLanguage.PERSIAN,
    val importPreview: GlossaryImportPreview? = null,
    val isImportingFile: Boolean = false,
    val csvPreview: String? = null,
    val statusMessage: String? = null
) {
    val selectedCollection: GlossaryCollection?
        get() = selectedCollectionId?.let { id -> collections.firstOrNull { it.id == id } }
}
