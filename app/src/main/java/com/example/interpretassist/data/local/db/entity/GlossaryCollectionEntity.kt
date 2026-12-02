package com.example.interpretassist.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.interpretassist.domain.model.GlossaryCollection

@Entity(tableName = "glossary_collections")
data class GlossaryCollectionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
    @ColumnInfo(name = "created_at")
    val createdAt: Long
) {
    fun toDomain(entryCount: Int = 0): GlossaryCollection = GlossaryCollection(
        id = id,
        name = name,
        isActive = isActive,
        createdAt = createdAt,
        entryCount = entryCount
    )
}
