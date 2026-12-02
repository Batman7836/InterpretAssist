package com.example.interpretassist.data.repository

import com.example.interpretassist.domain.repository.CloudTranslator
import com.example.interpretassist.domain.repository.OfflineTranslator
import com.example.interpretassist.domain.repository.TranslationEvent
import com.example.interpretassist.domain.repository.TranslationRepository
import com.example.interpretassist.domain.repository.TranslationRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll

/**
 * Hybrid translation router:
 * - Defaults to [OfflineTranslator] (LiteRT-LM) whenever a local `.litertlm` model is downloaded.
 * - Falls back to [CloudTranslator] (`gemini-3.5-flash-lite` via Firebase AI Logic) when offline
 *   models are not yet downloaded or fail, or when [TranslationRequest.preferCloudPolish] is set.
 * - Falls back to [fallbackMockTranslator] if neither offline nor cloud is available (e.g. demo mode
 *   without downloaded weights or internet).
 */
class HybridTranslationRepository(
    private val offlineTranslator: OfflineTranslator,
    private val cloudTranslator: CloudTranslator,
    private val fallbackMockTranslator: TranslationRepository = MockTranslationRepository()
) : TranslationRepository {

    override fun translateStream(request: TranslationRequest): Flow<TranslationEvent> {
        if (request.preferCloudPolish && cloudTranslator.isAvailable()) {
            return cloudTranslator.translateStream(request).catch {
                if (offlineTranslator.isModelAvailable()) {
                    emitAll(
                        offlineTranslator.translateStream(request).catch {
                            emitAll(fallbackMockTranslator.translateStream(request))
                        }
                    )
                } else {
                    emitAll(fallbackMockTranslator.translateStream(request))
                }
            }
        }

        if (offlineTranslator.isModelAvailable()) {
            return offlineTranslator.translateStream(request).catch {
                if (cloudTranslator.isAvailable()) {
                    emitAll(
                        cloudTranslator.translateStream(request).catch {
                            emitAll(fallbackMockTranslator.translateStream(request))
                        }
                    )
                } else {
                    emitAll(fallbackMockTranslator.translateStream(request))
                }
            }
        }

        if (cloudTranslator.isAvailable()) {
            return cloudTranslator.translateStream(request).catch {
                emitAll(fallbackMockTranslator.translateStream(request))
            }
        }

        return fallbackMockTranslator.translateStream(request)
    }

    override suspend fun polishWithCloud(request: TranslationRequest): String {
        return cloudTranslator.polishWithCloud(request)
    }
}
