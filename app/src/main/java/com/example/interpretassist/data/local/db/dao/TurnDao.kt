package com.example.interpretassist.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.interpretassist.data.local.db.entity.TurnEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TurnDao {
    @Query("SELECT * FROM turns WHERE session_id = :sessionId ORDER BY turn_index ASC, id ASC")
    fun observeTurnsForSession(sessionId: Long): Flow<List<TurnEntity>>

    @Query("SELECT COALESCE(MAX(turn_index), 0) FROM turns WHERE session_id = :sessionId")
    suspend fun getMaxTurnIndex(sessionId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTurn(turn: TurnEntity): Long

    @Query("UPDATE turns SET polished_text = :polishedText, translation_source = :source WHERE id = :turnId")
    suspend fun updatePolishedText(turnId: Long, polishedText: String, source: String)

    @Query("DELETE FROM turns WHERE session_id = :sessionId")
    suspend fun deleteTurnsForSession(sessionId: Long)
}
