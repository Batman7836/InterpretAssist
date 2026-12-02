package com.example.interpretassist.data.local.db.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.interpretassist.data.local.db.entity.GlossaryCollectionEntity
import com.example.interpretassist.data.local.db.entity.GlossaryEntryEntity
import kotlinx.coroutines.flow.Flow

data class GlossaryCollectionWithCount(
    @Embedded val collection: GlossaryCollectionEntity,
    @ColumnInfo(name = "entry_count")
    val entryCount: Int
)

@Dao
interface GlossaryDao {
    @Query(
        """
        SELECT c.*, COUNT(e.id) AS entry_count
        FROM glossary_collections AS c
        LEFT JOIN glossary_entries AS e ON e.collection_id = c.id
        GROUP BY c.id
        ORDER BY c.created_at ASC, c.id ASC
        """
    )
    fun observeCollectionsWithCount(): Flow<List<GlossaryCollectionWithCount>>

    @Query("SELECT * FROM glossary_collections ORDER BY created_at ASC, id ASC")
    suspend fun getAllCollections(): List<GlossaryCollectionEntity>

    @Query("SELECT * FROM glossary_collections WHERE id = :id LIMIT 1")
    suspend fun getCollectionById(id: Long): GlossaryCollectionEntity?

    @Query("SELECT COUNT(*) FROM glossary_collections")
    suspend fun countCollections(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCollection(collection: GlossaryCollectionEntity): Long

    @Query("UPDATE glossary_collections SET is_active = :isActive WHERE id = :id")
    suspend fun updateCollectionActive(id: Long, isActive: Boolean)

    @Query("UPDATE glossary_collections SET name = :name WHERE id = :id")
    suspend fun renameCollection(id: Long, name: String)

    @Query("DELETE FROM glossary_collections WHERE id = :id")
    suspend fun deleteCollectionById(id: Long)

    @Query("SELECT * FROM glossary_entries ORDER BY source_term COLLATE NOCASE ASC")
    fun observeAllEntries(): Flow<List<GlossaryEntryEntity>>

    @Query(
        """
        SELECT * FROM glossary_entries
        WHERE collection_id = :collectionId
        ORDER BY source_term COLLATE NOCASE ASC
        """
    )
    fun observeEntriesForCollection(collectionId: Long): Flow<List<GlossaryEntryEntity>>

    @Query(
        """
        SELECT e.* FROM glossary_entries AS e
        INNER JOIN glossary_collections AS c ON e.collection_id = c.id
        WHERE c.is_active = 1
        ORDER BY e.source_term COLLATE NOCASE ASC
        """
    )
    fun observeActiveEntries(): Flow<List<GlossaryEntryEntity>>

    @Query(
        """
        SELECT e.* FROM glossary_entries AS e
        INNER JOIN glossary_collections AS c ON e.collection_id = c.id
        WHERE c.is_active = 1
          AND e.source_language_code = :sourceCode
          AND e.target_language_code = :targetCode
        ORDER BY e.source_term COLLATE NOCASE ASC
        """
    )
    fun observeEntriesForPair(sourceCode: String, targetCode: String): Flow<List<GlossaryEntryEntity>>

    @Query("SELECT COUNT(*) FROM glossary_entries")
    suspend fun countEntries(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntry(entry: GlossaryEntryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntries(entries: List<GlossaryEntryEntity>)

    @Query("DELETE FROM glossary_entries WHERE id = :id")
    suspend fun deleteEntryById(id: Long)
}
