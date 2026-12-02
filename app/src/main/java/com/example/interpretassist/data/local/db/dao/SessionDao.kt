package com.example.interpretassist.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.interpretassist.data.local.db.entity.SessionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {
    @Query("SELECT * FROM sessions ORDER BY updated_at_epoch_ms DESC")
    fun observeAllSessions(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM sessions ORDER BY updated_at_epoch_ms DESC LIMIT 1")
    fun observeLatestSession(): Flow<SessionEntity?>

    @Query("SELECT * FROM sessions ORDER BY updated_at_epoch_ms DESC LIMIT 1")
    suspend fun getLatestSession(): SessionEntity?

    @Query("SELECT COUNT(*) FROM sessions")
    suspend fun countSessions(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: SessionEntity): Long

    @Query(
        """
        UPDATE sessions
        SET source_language_code = :sourceCode,
            target_language_code = :targetCode,
            updated_at_epoch_ms = :updatedAtEpochMs
        WHERE id = :sessionId
        """
    )
    suspend fun updateSessionLanguages(
        sessionId: Long,
        sourceCode: String,
        targetCode: String,
        updatedAtEpochMs: Long
    )

    @Query("UPDATE sessions SET updated_at_epoch_ms = :updatedAtEpochMs WHERE id = :sessionId")
    suspend fun touchSession(sessionId: Long, updatedAtEpochMs: Long)
}
