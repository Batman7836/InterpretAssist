package com.example.interpretassist.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.domain.model.InterpreterTurn
import com.example.interpretassist.domain.model.TranslationSource

@Entity(
    tableName = "turns",
    foreignKeys = [
        ForeignKey(
            entity = SessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["session_id"])
    ]
)
data class TurnEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "session_id")
    val sessionId: Long,
    @ColumnInfo(name = "turn_index")
    val turnIndex: Int,
    @ColumnInfo(name = "source_language_code")
    val sourceLanguageCode: String,
    @ColumnInfo(name = "target_language_code")
    val targetLanguageCode: String,
    @ColumnInfo(name = "source_text")
    val sourceText: String,
    @ColumnInfo(name = "translated_text")
    val translatedText: String,
    @ColumnInfo(name = "polished_text")
    val polishedText: String? = null,
    @ColumnInfo(name = "translation_source")
    val translationSource: String,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long
) {
    fun toDomain(): InterpreterTurn = InterpreterTurn(
        id = id,
        sessionId = sessionId,
        turnIndex = turnIndex,
        sourceLanguage = AppLanguage.fromCode(sourceLanguageCode),
        targetLanguage = AppLanguage.fromCode(targetLanguageCode),
        sourceText = sourceText,
        translatedText = translatedText,
        polishedText = polishedText,
        translationSource = TranslationSource.fromStoredName(translationSource),
        createdAtEpochMs = createdAtEpochMs
    )
}
