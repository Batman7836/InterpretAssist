package com.example.interpretassist.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.interpretassist.domain.model.GlossaryEntry

@Entity(
    tableName = "glossary_entries",
    foreignKeys = [
        ForeignKey(
            entity = GlossaryCollectionEntity::class,
            parentColumns = ["id"],
            childColumns = ["collection_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["collection_id"]),
        Index(value = ["source_language_code", "target_language_code"])
    ]
)
data class GlossaryEntryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "collection_id")
    val collectionId: Long,
    @ColumnInfo(name = "source_term")
    val sourceTerm: String,
    @ColumnInfo(name = "target_term")
    val targetTerm: String,
    @ColumnInfo(name = "source_language_code")
    val sourceLanguageCode: String,
    @ColumnInfo(name = "target_language_code")
    val targetLanguageCode: String,
    val notes: String? = null,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long
) {
    fun toDomain(isCollectionActive: Boolean = true): GlossaryEntry = GlossaryEntry(
        id = id,
        sourceTerm = sourceTerm,
        targetTerm = targetTerm,
        sourceLanguageCode = sourceLanguageCode,
        targetLanguageCode = targetLanguageCode,
        notes = notes,
        createdAtEpochMs = createdAtEpochMs,
        collectionId = collectionId,
        isCollectionActive = isCollectionActive
    )
}
