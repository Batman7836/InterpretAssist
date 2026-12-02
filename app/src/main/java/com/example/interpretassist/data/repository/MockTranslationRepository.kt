package com.example.interpretassist.data.repository

import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.core.model.InterpretationOutputMode
import com.example.interpretassist.domain.model.TranslationSource
import com.example.interpretassist.domain.repository.TranslationEvent
import com.example.interpretassist.domain.repository.TranslationRepository
import com.example.interpretassist.domain.repository.TranslationRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Fallback/demo implementation of [TranslationRepository] used when neither local LiteRT-LM
 * weights nor cloud Gemini credentials are available.
 */
class MockTranslationRepository : TranslationRepository {

    override fun translateStream(request: TranslationRequest): Flow<TranslationEvent> = flow {
        val targetText = buildMockTranslation(request)
        val tokens = targetText.split(" ")
        val builder = StringBuilder()
        tokens.forEachIndexed { index, token ->
            if (index > 0) builder.append(' ')
            builder.append(token)
            delay(55L)
            emit(TranslationEvent.Partial(builder.toString(), TranslationSource.MOCK))
        }
        emit(TranslationEvent.Completed(targetText, TranslationSource.MOCK))
    }

    override suspend fun polishWithCloud(request: TranslationRequest): String {
        delay(450L)
        if (request.outputMode == InterpretationOutputMode.ASSISTANT_NOTES) {
            return buildMockAssistantNotes(request)
        }
        return when (request.targetLanguage) {
            AppLanguage.PERSIAN ->
                "لطفاً توجه کنید: علائم شما را با دقت ثبت کردیم و پرونده برای بررسی پزشک متخصص ارسال شد."
            AppLanguage.SPANISH ->
                "Por favor tenga en cuenta que registramos sus síntomas con precisión y los enviamos al especialista."
            AppLanguage.ENGLISH ->
                "Please rest assured, we noted your symptoms accurately and forwarded everything to the attending physician."
        }
    }

    private fun buildMockTranslation(request: TranslationRequest): String {
        if (request.outputMode == InterpretationOutputMode.ASSISTANT_NOTES) {
            return buildMockAssistantNotes(request)
        }
        val base = when (request.sourceLanguage to request.targetLanguage) {
            AppLanguage.ENGLISH to AppLanguage.PERSIAN ->
                "متوجه شدم. لطفاً دقیقاً بگویید این مشکل از چه زمانی شروع شد و آیا دارویی مصرف می‌کنید؟"
            AppLanguage.PERSIAN to AppLanguage.ENGLISH ->
                "I understand. Could you tell me when this started and whether you're currently taking any medication?"
            AppLanguage.ENGLISH to AppLanguage.SPANISH ->
                "Entiendo. ¿Me puede decir exactamente cuándo comenzó esto y si está tomando algún medicamento?"
            AppLanguage.SPANISH to AppLanguage.ENGLISH ->
                "Got it. Can you tell me when that started and if you are taking any medication right now?"
            else ->
                "[${request.targetLanguage.nativeName}] ${request.sourceText}"
        }

        val matchedGlossary = request.glossaryEntries.firstOrNull { entry ->
            entry.isCollectionActive && request.sourceText.contains(entry.sourceTerm, ignoreCase = true)
        }
        return if (matchedGlossary != null) {
            "$base (${matchedGlossary.targetTerm})"
        } else {
            base
        }
    }

    private fun buildMockAssistantNotes(request: TranslationRequest): String {
        val matchedGlossary = request.glossaryEntries.firstOrNull { entry ->
            entry.isCollectionActive && request.sourceText.contains(entry.sourceTerm, ignoreCase = true)
        }
        val glossarySuffix = matchedGlossary?.let { "\n- **${it.targetTerm}** بررسی شود" } ?: ""
        return when (request.targetLanguage) {
            AppLanguage.PERSIAN ->
                "- نوبت بعدی: **سه‌شنبه** ساعت **10:30**\n- فشار خون زیر **100** گزارش شد$glossarySuffix"
            AppLanguage.SPANISH ->
                "- Próxima cita: **martes** a las **10:30**\n- Presión arterial bajo **100**" +
                    (matchedGlossary?.let { "\n- Revisar **${it.targetTerm}**" } ?: "")
            AppLanguage.ENGLISH ->
                "- Follow-up: **Tuesday** at **10:30 AM**\n- BP below **100**; **Dr. Reza** reviewing" +
                    (matchedGlossary?.let { "\n- Apply **${it.targetTerm}**" } ?: "")
        }
    }
}
