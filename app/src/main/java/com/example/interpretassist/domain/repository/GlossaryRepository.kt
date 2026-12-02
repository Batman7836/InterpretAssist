package com.example.interpretassist.domain.repository

import com.example.interpretassist.domain.model.GlossaryCollection
import com.example.interpretassist.domain.model.GlossaryEntry
import kotlinx.coroutines.flow.Flow

data class ImportedGlossaryTerm(
    val sourceTerm: String,
    val targetTerm: String,
    val sourceLanguageCode: String? = null,
    val targetLanguageCode: String? = null,
    val notes: String? = null
)

interface GlossaryRepository {
    fun observeCollections(): Flow<List<GlossaryCollection>>
    fun observeAllEntries(): Flow<List<GlossaryEntry>>
    fun observeActiveEntries(): Flow<List<GlossaryEntry>>
    fun observeEntriesForCollection(collectionId: Long): Flow<List<GlossaryEntry>>
    fun observeActiveEntriesForPair(sourceCode: String, targetCode: String): Flow<List<GlossaryEntry>>
    fun observeEntriesForPair(sourceCode: String, targetCode: String): Flow<List<GlossaryEntry>> =
        observeActiveEntriesForPair(sourceCode, targetCode)

    suspend fun createCollection(name: String, isActive: Boolean = true): Long
    suspend fun setCollectionActive(collectionId: Long, isActive: Boolean)
    suspend fun renameCollection(collectionId: Long, newName: String)
    suspend fun deleteCollection(collectionId: Long)

    suspend fun upsertEntry(
        sourceTerm: String,
        targetTerm: String,
        sourceLanguageCode: String,
        targetLanguageCode: String,
        notes: String? = null,
        collectionId: Long? = null,
        entryId: Long = 0L
    )

    suspend fun deleteEntry(id: Long)
    suspend fun seedDefaultEntriesIfEmpty()
    fun exportToCsv(entries: List<GlossaryEntry>): String

    suspend fun importTermsIntoCollection(
        collectionId: Long,
        terms: List<ImportedGlossaryTerm>,
        defaultSourceCode: String,
        defaultTargetCode: String
    ): Int

    suspend fun importFromCsv(
        csvContent: String,
        defaultSourceCode: String,
        defaultTargetCode: String,
        collectionId: Long? = null
    ): Int
}
