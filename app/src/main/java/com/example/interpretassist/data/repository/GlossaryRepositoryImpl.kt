package com.example.interpretassist.data.repository

import com.example.interpretassist.data.local.db.dao.GlossaryDao
import com.example.interpretassist.data.local.db.entity.GlossaryCollectionEntity
import com.example.interpretassist.data.local.db.entity.GlossaryEntryEntity
import com.example.interpretassist.domain.model.GlossaryCollection
import com.example.interpretassist.domain.model.GlossaryEntry
import com.example.interpretassist.domain.repository.GlossaryRepository
import com.example.interpretassist.domain.repository.ImportedGlossaryTerm
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class GlossaryRepositoryImpl(
    private val glossaryDao: GlossaryDao
) : GlossaryRepository {

    override fun observeCollections(): Flow<List<GlossaryCollection>> =
        glossaryDao.observeCollectionsWithCount().map { rows ->
            rows.map { it.collection.toDomain(entryCount = it.entryCount) }
        }

    override fun observeAllEntries(): Flow<List<GlossaryEntry>> =
        glossaryDao.observeAllEntries().map { list -> list.map { it.toDomain() } }

    override fun observeActiveEntries(): Flow<List<GlossaryEntry>> =
        glossaryDao.observeActiveEntries().map { list ->
            list.map { it.toDomain(isCollectionActive = true) }
        }

    override fun observeEntriesForCollection(collectionId: Long): Flow<List<GlossaryEntry>> =
        glossaryDao.observeEntriesForCollection(collectionId).map { list ->
            list.map { it.toDomain() }
        }

    override fun observeActiveEntriesForPair(
        sourceCode: String,
        targetCode: String
    ): Flow<List<GlossaryEntry>> =
        glossaryDao.observeEntriesForPair(sourceCode, targetCode)
            .map { list -> list.map { it.toDomain(isCollectionActive = true) } }

    override suspend fun createCollection(name: String, isActive: Boolean): Long {
        val trimmed = name.trim().ifEmpty { DEFAULT_COLLECTION_NAME }
        return glossaryDao.insertCollection(
            GlossaryCollectionEntity(
                name = trimmed,
                isActive = isActive,
                createdAt = System.currentTimeMillis()
            )
        )
    }

    override suspend fun setCollectionActive(collectionId: Long, isActive: Boolean) {
        glossaryDao.updateCollectionActive(collectionId, isActive)
    }

    override suspend fun renameCollection(collectionId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        glossaryDao.renameCollection(collectionId, trimmed)
    }

    override suspend fun deleteCollection(collectionId: Long) {
        glossaryDao.deleteCollectionById(collectionId)
    }

    override suspend fun upsertEntry(
        sourceTerm: String,
        targetTerm: String,
        sourceLanguageCode: String,
        targetLanguageCode: String,
        notes: String?,
        collectionId: Long?,
        entryId: Long
    ) {
        val resolvedCollectionId = collectionId ?: ensureDefaultCollectionId()
        glossaryDao.insertEntry(
            GlossaryEntryEntity(
                id = entryId,
                collectionId = resolvedCollectionId,
                sourceTerm = sourceTerm.trim(),
                targetTerm = targetTerm.trim(),
                sourceLanguageCode = sourceLanguageCode,
                targetLanguageCode = targetLanguageCode,
                notes = notes?.trim()?.takeIf { it.isNotEmpty() },
                createdAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    override suspend fun deleteEntry(id: Long) {
        glossaryDao.deleteEntryById(id)
    }

    override suspend fun seedDefaultEntriesIfEmpty() {
        val existingCollections = glossaryDao.getAllCollections()
        val entryCount = glossaryDao.countEntries()
        if (existingCollections.isNotEmpty() || entryCount > 0) {
            return
        }

        val now = System.currentTimeMillis()
        val defaultCollectionId = glossaryDao.insertCollection(
            GlossaryCollectionEntity(
                name = DEFAULT_COLLECTION_NAME,
                isActive = true,
                createdAt = now
            )
        )
        val defaults = listOf(
            GlossaryEntryEntity(
                collectionId = defaultCollectionId,
                sourceTerm = "informed consent",
                targetTerm = "رضایت آگاهانه",
                sourceLanguageCode = "en",
                targetLanguageCode = "fa",
                notes = "Medical / Legal",
                createdAtEpochMs = now
            ),
            GlossaryEntryEntity(
                collectionId = defaultCollectionId,
                sourceTerm = "follow-up appointment",
                targetTerm = "نوبت پیگیری",
                sourceLanguageCode = "en",
                targetLanguageCode = "fa",
                notes = "Clinical",
                createdAtEpochMs = now
            ),
            GlossaryEntryEntity(
                collectionId = defaultCollectionId,
                sourceTerm = "blood pressure",
                targetTerm = "فشار خون",
                sourceLanguageCode = "en",
                targetLanguageCode = "fa",
                notes = "Vitals",
                createdAtEpochMs = now
            ),
            GlossaryEntryEntity(
                collectionId = defaultCollectionId,
                sourceTerm = "informed consent",
                targetTerm = "consentimiento informado",
                sourceLanguageCode = "en",
                targetLanguageCode = "es",
                notes = "Medical / Legal",
                createdAtEpochMs = now
            )
        )
        glossaryDao.insertEntries(defaults)
    }

    override fun exportToCsv(entries: List<GlossaryEntry>): String {
        val header = "source_term,target_term,source_lang,target_lang,notes"
        val rows = entries.joinToString("\n") { entry ->
            listOf(
                escapeCsv(entry.sourceTerm),
                escapeCsv(entry.targetTerm),
                escapeCsv(entry.sourceLanguageCode),
                escapeCsv(entry.targetLanguageCode),
                escapeCsv(entry.notes.orEmpty())
            ).joinToString(",")
        }
        return if (rows.isEmpty()) header else "$header\n$rows"
    }

    override suspend fun importTermsIntoCollection(
        collectionId: Long,
        terms: List<ImportedGlossaryTerm>,
        defaultSourceCode: String,
        defaultTargetCode: String
    ): Int {
        if (terms.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val entities = terms.mapIndexedNotNull { index, term ->
            val src = term.sourceTerm.trim()
            val tgt = term.targetTerm.trim()
            if (src.isEmpty() || tgt.isEmpty()) return@mapIndexedNotNull null
            GlossaryEntryEntity(
                collectionId = collectionId,
                sourceTerm = src,
                targetTerm = tgt,
                sourceLanguageCode = term.sourceLanguageCode?.trim()?.ifEmpty { defaultSourceCode }
                    ?: defaultSourceCode,
                targetLanguageCode = term.targetLanguageCode?.trim()?.ifEmpty { defaultTargetCode }
                    ?: defaultTargetCode,
                notes = term.notes?.trim()?.takeIf { it.isNotEmpty() },
                createdAtEpochMs = now + index
            )
        }
        if (entities.isNotEmpty()) {
            glossaryDao.insertEntries(entities)
        }
        return entities.size
    }

    override suspend fun importFromCsv(
        csvContent: String,
        defaultSourceCode: String,
        defaultTargetCode: String,
        collectionId: Long?
    ): Int {
        val lines = csvContent.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        if (lines.isEmpty()) return 0

        val resolvedCollectionId = collectionId ?: ensureDefaultCollectionId()
        val terms = mutableListOf<ImportedGlossaryTerm>()
        lines.forEachIndexed { index, line ->
            val cols = parseCsvLine(line)
            if (index == 0 && cols.firstOrNull()?.equals("source_term", ignoreCase = true) == true) {
                return@forEachIndexed
            }
            if (cols.size >= 2) {
                val sourceTerm = cols[0].trim()
                val targetTerm = cols[1].trim()
                if (sourceTerm.isNotEmpty() && targetTerm.isNotEmpty()) {
                    terms += ImportedGlossaryTerm(
                        sourceTerm = sourceTerm,
                        targetTerm = targetTerm,
                        sourceLanguageCode = cols.getOrNull(2)?.trim(),
                        targetLanguageCode = cols.getOrNull(3)?.trim(),
                        notes = cols.getOrNull(4)?.trim()
                    )
                }
            }
        }
        return importTermsIntoCollection(
            collectionId = resolvedCollectionId,
            terms = terms,
            defaultSourceCode = defaultSourceCode,
            defaultTargetCode = defaultTargetCode
        )
    }

    private suspend fun ensureDefaultCollectionId(): Long {
        val existing = glossaryDao.getAllCollections().firstOrNull()
        if (existing != null) return existing.id
        return createCollection(DEFAULT_COLLECTION_NAME, isActive = true)
    }

    private fun escapeCsv(value: String): String {
        val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n')
        return if (needsQuotes) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }

    private fun parseCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == ',' && !inQuotes -> {
                    result += current.toString()
                    current.clear()
                }
                else -> current.append(ch)
            }
            i++
        }
        result += current.toString()
        return result
    }

    companion object {
        const val DEFAULT_COLLECTION_NAME = "General"
    }
}
