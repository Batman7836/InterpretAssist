package com.example.interpretassist.data.repository

import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.data.local.db.dao.SessionDao
import com.example.interpretassist.data.local.db.dao.TurnDao
import com.example.interpretassist.data.local.db.entity.SessionEntity
import com.example.interpretassist.data.local.db.entity.TurnEntity
import com.example.interpretassist.domain.model.InterpreterTurn
import com.example.interpretassist.domain.model.Session
import com.example.interpretassist.domain.model.TranslationSource
import com.example.interpretassist.domain.repository.InterpreterRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class InterpreterRepositoryImpl(
    private val sessionDao: SessionDao,
    private val turnDao: TurnDao
) : InterpreterRepository {

    override fun observeSessions(): Flow<List<Session>> =
        sessionDao.observeAllSessions().map { list -> list.map { it.toDomain() } }

    override fun observeActiveSession(): Flow<Session?> =
        sessionDao.observeLatestSession().map { it?.toDomain() }

    override fun observeTurns(sessionId: Long): Flow<List<InterpreterTurn>> =
        turnDao.observeTurnsForSession(sessionId).map { list -> list.map { it.toDomain() } }

    override suspend fun ensureActiveSession(
        sourceLanguage: AppLanguage,
        targetLanguage: AppLanguage
    ): Session {
        val existing = sessionDao.getLatestSession()
        if (existing != null) return existing.toDomain()

        val now = System.currentTimeMillis()
        val newEntity = SessionEntity(
            title = "Live Session",
            sourceLanguageCode = sourceLanguage.code,
            targetLanguageCode = targetLanguage.code,
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        val id = sessionDao.insertSession(newEntity)
        return newEntity.copy(id = id).toDomain()
    }

    override suspend fun updateSessionLanguages(
        sessionId: Long,
        sourceLanguage: AppLanguage,
        targetLanguage: AppLanguage
    ) {
        sessionDao.updateSessionLanguages(
            sessionId = sessionId,
            sourceCode = sourceLanguage.code,
            targetCode = targetLanguage.code,
            updatedAtEpochMs = System.currentTimeMillis()
        )
    }

    override suspend fun addTurn(
        sessionId: Long,
        sourceLanguage: AppLanguage,
        targetLanguage: AppLanguage,
        sourceText: String,
        translatedText: String,
        translationSource: TranslationSource
    ): InterpreterTurn {
        val nextIndex = turnDao.getMaxTurnIndex(sessionId) + 1
        val now = System.currentTimeMillis()
        val entity = TurnEntity(
            sessionId = sessionId,
            turnIndex = nextIndex,
            sourceLanguageCode = sourceLanguage.code,
            targetLanguageCode = targetLanguage.code,
            sourceText = sourceText,
            translatedText = translatedText,
            polishedText = null,
            translationSource = translationSource.name,
            createdAtEpochMs = now
        )
        val id = turnDao.insertTurn(entity)
        sessionDao.touchSession(sessionId, now)
        return entity.copy(id = id).toDomain()
    }

    override suspend fun updateTurnPolishedText(turnId: Long, polishedText: String) {
        turnDao.updatePolishedText(
            turnId = turnId,
            polishedText = polishedText,
            source = TranslationSource.CLOUD_GEMINI.name
        )
    }

    override suspend fun clearSessionTurns(sessionId: Long) {
        turnDao.deleteTurnsForSession(sessionId)
        sessionDao.touchSession(sessionId, System.currentTimeMillis())
    }

    override suspend fun seedDemoSessionIfEmpty() {
        if (sessionDao.countSessions() > 0) return
        val now = System.currentTimeMillis()
        val sessionId = sessionDao.insertSession(
            SessionEntity(
                title = "Clinic Consultation (Demo)",
                sourceLanguageCode = AppLanguage.ENGLISH.code,
                targetLanguageCode = AppLanguage.PERSIAN.code,
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
        )
        val demoTurns = listOf(
            TurnEntity(
                sessionId = sessionId,
                turnIndex = 1,
                sourceLanguageCode = AppLanguage.ENGLISH.code,
                targetLanguageCode = AppLanguage.PERSIAN.code,
                sourceText = "Good morning. Can you describe where the pain started and whether you checked your blood pressure at home?",
                translatedText = "صبح بخیر. می‌شود توضیح بدهید درد از کجا شروع شد و آیا فشار خونتان را در خانه چک کردید؟",
                translationSource = TranslationSource.MOCK.name,
                createdAtEpochMs = now - 90_000
            ),
            TurnEntity(
                sessionId = sessionId,
                turnIndex = 2,
                sourceLanguageCode = AppLanguage.PERSIAN.code,
                targetLanguageCode = AppLanguage.ENGLISH.code,
                sourceText = "دیشب فشارم روی 145 بود و دکتر گفت شاید نیاز به آزمایش MRI هم داشته باشم.",
                translatedText = "Last night my blood pressure was around 145, and the doctor said I might also need an MRI scan.",
                translationSource = TranslationSource.MOCK.name,
                createdAtEpochMs = now - 45_000
            )
        )
        demoTurns.forEach { turnDao.insertTurn(it) }
    }
}
