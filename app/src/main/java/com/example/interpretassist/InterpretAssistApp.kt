package com.example.interpretassist

import android.app.Application
import com.example.interpretassist.data.audio.AudioDspProcessor
import com.example.interpretassist.data.audio.AudioInputDeviceManager
import com.example.interpretassist.data.audio.PcmAudioRecorder
import com.example.interpretassist.data.download.ModelDownloadManager
import com.example.interpretassist.data.llm.LiteRtLmEngineOwner
import com.example.interpretassist.data.local.db.InterpretDatabase
import com.example.interpretassist.data.local.prefs.UserSettingsDataStore
import com.example.interpretassist.data.memory.DeviceCapabilityChecker
import com.example.interpretassist.data.memory.DeviceMemoryMonitor
import com.example.interpretassist.data.memory.RamTier
import com.example.interpretassist.data.models.ModelStorageManager
import com.example.interpretassist.data.remote.GeminiApiKeyValidator
import com.example.interpretassist.data.remote.GeminiLiveClient
import com.example.interpretassist.data.repository.CloudGeminiTranslator
import com.example.interpretassist.data.repository.GlossaryRepositoryImpl
import com.example.interpretassist.data.repository.HybridTranslationRepository
import com.example.interpretassist.data.repository.InterpreterRepositoryImpl
import com.example.interpretassist.data.repository.OfflineLiteRtTranslator
import com.example.interpretassist.data.security.ApiKeyStore
import com.example.interpretassist.data.security.GeminiApiKeyStore
import com.example.interpretassist.data.stt.ShenavaPersianSttEngine
import com.example.interpretassist.data.stt.SileroVadSegmenter
import com.example.interpretassist.data.stt.SmartSttRouter
import com.example.interpretassist.data.stt.WhisperSttEngine
import com.example.interpretassist.domain.prompt.TranslationPromptBuilder
import com.example.interpretassist.domain.repository.GlossaryRepository
import com.example.interpretassist.domain.repository.InterpreterRepository
import com.example.interpretassist.domain.repository.TranslationRepository
import com.example.interpretassist.domain.stt.SpeechToTextEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(application: Application) {
    private val database: InterpretDatabase by lazy {
        InterpretDatabase.create(application)
    }

    val userSettingsDataStore: UserSettingsDataStore by lazy {
        UserSettingsDataStore(application)
    }

    val apiKeyStore: ApiKeyStore by lazy {
        GeminiApiKeyStore(application)
    }

    val geminiApiKeyValidator: GeminiApiKeyValidator by lazy {
        GeminiApiKeyValidator()
    }

    val geminiLiveClient: GeminiLiveClient by lazy {
        GeminiLiveClient()
    }

    val geminiAudioFileClient: com.example.interpretassist.data.remote.GeminiAudioFileClient by lazy {
        com.example.interpretassist.data.remote.GeminiAudioFileClient(
            apiKeyStore = apiKeyStore,
            contentResolver = application.contentResolver,
            promptBuilder = translationPromptBuilder
        )
    }

    val translationPromptBuilder: TranslationPromptBuilder by lazy {
        TranslationPromptBuilder()
    }

    val deviceMemoryMonitor: DeviceMemoryMonitor by lazy {
        DeviceMemoryMonitor(application)
    }

    val deviceCapabilityChecker: DeviceCapabilityChecker by lazy {
        DeviceCapabilityChecker(deviceMemoryMonitor)
    }

    val modelStorageManager: ModelStorageManager by lazy {
        ModelStorageManager(application)
    }

    val modelDownloadManager: ModelDownloadManager by lazy {
        ModelDownloadManager(
            context = application,
            storageManager = modelStorageManager
        )
    }

    val audioDspProcessor: AudioDspProcessor by lazy {
        AudioDspProcessor()
    }

    val audioInputDeviceManager: AudioInputDeviceManager by lazy {
        AudioInputDeviceManager(application)
    }

    val pcmAudioRecorder: PcmAudioRecorder by lazy {
        PcmAudioRecorder(dspProcessor = audioDspProcessor)
    }

    val shenavaPersianSttEngine: ShenavaPersianSttEngine by lazy {
        ShenavaPersianSttEngine(storageManager = modelStorageManager)
    }

    val whisperSttEngine: WhisperSttEngine by lazy {
        WhisperSttEngine(storageManager = modelStorageManager)
    }

    val sileroVadSegmenter: SileroVadSegmenter by lazy {
        SileroVadSegmenter(storageManager = modelStorageManager)
    }

    val speechToTextEngine: SpeechToTextEngine by lazy {
        SmartSttRouter(
            shenavaEngine = shenavaPersianSttEngine,
            whisperEngine = whisperSttEngine,
            speechSegmenter = sileroVadSegmenter,
            isConstrainedMemory = {
                val caps = deviceCapabilityChecker.detectCapabilities()
                caps.ramTier == RamTier.STANDARD_TIER || caps.isSequentialGuardTriggered
            }
        )
    }

    val liteRtLmEngineOwner: LiteRtLmEngineOwner by lazy {
        LiteRtLmEngineOwner(context = application)
    }

    val offlineLiteRtTranslator: OfflineLiteRtTranslator by lazy {
        OfflineLiteRtTranslator(
            storageManager = modelStorageManager,
            engineOwner = liteRtLmEngineOwner
        )
    }

    val cloudGeminiTranslator: CloudGeminiTranslator by lazy {
        CloudGeminiTranslator(
            context = application,
            apiKeyStore = apiKeyStore,
            promptBuilder = translationPromptBuilder
        )
    }

    val interpreterRepository: InterpreterRepository by lazy {
        InterpreterRepositoryImpl(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao()
        )
    }

    val glossaryFileParser: com.example.interpretassist.data.glossary.GlossaryFileParser by lazy {
        com.example.interpretassist.data.glossary.GlossaryFileParser()
    }

    val appContentResolver: android.content.ContentResolver = application.contentResolver

    val glossaryRepository: GlossaryRepository by lazy {
        GlossaryRepositoryImpl(
            glossaryDao = database.glossaryDao()
        )
    }

    val translationRepository: TranslationRepository by lazy {
        HybridTranslationRepository(
            offlineTranslator = offlineLiteRtTranslator,
            cloudTranslator = cloudGeminiTranslator
        )
    }
}

class InterpretAssistApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        appScope.launch {
            val recommendedSequential = container.deviceMemoryMonitor.shouldDefaultToSequentialMode()
            container.userSettingsDataStore.initSequentialModeDefaultIfUnset(recommendedSequential)
        }
    }

    override fun onTerminate() {
        container.liteRtLmEngineOwner.shutdown()
        super.onTerminate()
    }
}
