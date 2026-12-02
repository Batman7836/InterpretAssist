package com.example.interpretassist.domain.repository

import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.domain.model.InterpreterTurn
import com.example.interpretassist.domain.model.Session
import com.example.interpretassist.domain.model.TranslationSource
import kotlinx.coroutines.flow.Flow

interface InterpreterRepository {
    fun observeSessions(): Flow<List<Session>>
    fun observeActiveSession(): Flow<Session?>
    fun observeTurns(sessionId: Long): Flow<List<InterpreterTurn>>
    suspend fun ensureActiveSession(
        sourceLanguage: AppLanguage,
        targetLanguage: AppLanguage
    ): Session

    suspend fun updateSessionLanguages(
        sessionId: Long,
        sourceLanguage: AppLanguage,
        targetLanguage: AppLanguage
    )

    suspend fun addTurn(
        sessionId: Long,
        sourceLanguage: AppLanguage,
        targetLanguage: AppLanguage,
        sourceText: String,
        translatedText: String,
        translationSource: TranslationSource
    ): InterpreterTurn

    suspend fun updateTurnPolishedText(turnId: Long, polishedText: String)
    suspend fun clearSessionTurns(sessionId: Long)
    suspend fun seedDemoSessionIfEmpty()
}
