package com.example.interpretassist.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.interpretassist.AppContainer
import com.example.interpretassist.ui.glossary.GlossaryScreen
import com.example.interpretassist.ui.glossary.GlossaryViewModel
import com.example.interpretassist.ui.interpreter.InterpreterScreen
import com.example.interpretassist.ui.interpreter.InterpreterViewModel
import com.example.interpretassist.ui.models.ModelManagerScreen
import com.example.interpretassist.ui.models.ModelManagerViewModel
import com.example.interpretassist.ui.settings.SettingsScreen
import com.example.interpretassist.ui.settings.SettingsViewModel

object InterpretRoutes {
    const val INTERPRETER = "interpreter"
    const val GLOSSARY = "glossary"
    const val MODELS = "models"
    const val SETTINGS = "settings"
}

@Composable
fun InterpretNavHost(
    appContainer: AppContainer,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController()
) {
    NavHost(
        navController = navController,
        startDestination = InterpretRoutes.INTERPRETER,
        modifier = modifier
    ) {
        composable(InterpretRoutes.INTERPRETER) {
            val viewModel: InterpreterViewModel = viewModel(
                factory = InterpreterViewModel.Factory(
                    interpreterRepository = appContainer.interpreterRepository,
                    glossaryRepository = appContainer.glossaryRepository,
                    translationRepository = appContainer.translationRepository,
                    userSettingsDataStore = appContainer.userSettingsDataStore,
                    modelStorageManager = appContainer.modelStorageManager,
                    pcmAudioRecorder = appContainer.pcmAudioRecorder,
                    audioInputDeviceManager = appContainer.audioInputDeviceManager,
                    speechToTextEngine = appContainer.speechToTextEngine,
                    liteRtLmEngineOwner = appContainer.liteRtLmEngineOwner,
                    deviceMemoryMonitor = appContainer.deviceMemoryMonitor,
                    deviceCapabilityChecker = appContainer.deviceCapabilityChecker,
                    apiKeyStore = appContainer.apiKeyStore,
                    geminiLiveClient = appContainer.geminiLiveClient,
                    geminiAudioFileClient = appContainer.geminiAudioFileClient,
                    translationPromptBuilder = appContainer.translationPromptBuilder
                )
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            InterpreterScreen(
                uiState = uiState,
                onStartRecording = viewModel::onStartRecording,
                onStopRecordingAndTranslate = viewModel::onStopRecordingAndTranslate,
                onRunDemoTurn = viewModel::onRunDemoTurn,
                onToggleRecordMode = viewModel::toggleRecordMode,
                onSelectExecutionMode = viewModel::setExecutionMode,
                onSelectInterpretationMode = viewModel::setInterpretationMode,
                onSwitchToOfflineFallback = viewModel::switchToOfflineFallback,
                onDismissLiveFallbackBanner = viewModel::dismissLiveFallbackBanner,
                onSelectAudioCaptureMode = viewModel::setAudioCaptureMode,
                onSelectPreferredMic = viewModel::setPreferredMicDevice,
                onRefreshInputDevices = viewModel::refreshInputDevices,
                onSwapLanguages = viewModel::onSwapLanguages,
                onSelectLanguagePair = viewModel::onSelectLanguagePair,
                onCloudPolishLatestTurn = viewModel::onCloudPolishLatestTurn,
                onNextTurnOrClear = viewModel::onNextTurnOrClear,
                onAudioFileSelected = viewModel::onAudioFileSelected,
                onConfirmAudioImport = viewModel::onConfirmAudioFileImport,
                onDismissAudioImportPrompt = viewModel::onDismissAudioImportPrompt,
                onCancelAudioImport = viewModel::onCancelAudioFileImport,
                onDismissAudioAnalysisResult = viewModel::onDismissAudioAnalysisResult,
                onNavigateToGlossary = { navController.navigate(InterpretRoutes.GLOSSARY) },
                onNavigateToModels = { navController.navigate(InterpretRoutes.MODELS) },
                onNavigateToSettings = { navController.navigate(InterpretRoutes.SETTINGS) },
                onConsumeStatusMessage = viewModel::consumeStatusMessage
            )
        }

        composable(InterpretRoutes.GLOSSARY) {
            val viewModel: GlossaryViewModel = viewModel(
                factory = GlossaryViewModel.Factory(
                    glossaryRepository = appContainer.glossaryRepository,
                    userSettingsDataStore = appContainer.userSettingsDataStore,
                    glossaryFileParser = appContainer.glossaryFileParser,
                    contentResolver = appContainer.appContentResolver
                )
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            GlossaryScreen(
                uiState = uiState,
                onBack = { navController.popBackStack() },
                onOpenCollection = viewModel::openCollection,
                onCloseCollection = viewModel::closeCollection,
                onCreateCollection = viewModel::createCollection,
                onToggleCollectionActive = viewModel::toggleCollectionActive,
                onRenameCollection = viewModel::renameCollection,
                onDeleteCollection = viewModel::deleteCollection,
                onUpsertEntry = viewModel::upsertEntry,
                onDeleteEntry = viewModel::deleteEntry,
                onImportFileSelected = viewModel::parseImportedFile,
                onConfirmImport = viewModel::confirmImport,
                onDismissImportPreview = viewModel::dismissImportPreview,
                onExportCsv = viewModel::exportCsv,
                onImportCsv = viewModel::importCsv,
                onDismissCsvDialog = viewModel::dismissCsvDialog,
                onConsumeStatusMessage = viewModel::consumeStatusMessage
            )
        }

        composable(InterpretRoutes.MODELS) {
            val viewModel: ModelManagerViewModel = viewModel(
                factory = ModelManagerViewModel.Factory(
                    storageManager = appContainer.modelStorageManager,
                    downloadManager = appContainer.modelDownloadManager,
                    speechToTextEngine = appContainer.speechToTextEngine,
                    liteRtLmEngineOwner = appContainer.liteRtLmEngineOwner,
                    deviceMemoryMonitor = appContainer.deviceMemoryMonitor,
                    deviceCapabilityChecker = appContainer.deviceCapabilityChecker,
                    userSettingsDataStore = appContainer.userSettingsDataStore
                )
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            ModelManagerScreen(
                uiState = uiState,
                onBack = { navController.popBackStack() },
                onToggleWifiOnly = viewModel::setWifiOnly,
                onToggleSequentialMode = viewModel::setSequentialLowRamMode,
                onDownloadPack = viewModel::onDownloadPack,
                onConfirmHighRamDownload = viewModel::onConfirmHighRamDownload,
                onDismissHighRamDownload = viewModel::onDismissHighRamDownload,
                onCancelDownload = viewModel::onCancelDownload,
                onVerifyPack = viewModel::onVerifyPack,
                onDeletePack = viewModel::onDeletePack,
                onLoadSttEngine = viewModel::onLoadSttEngine,
                onLoadLlmEngine = viewModel::onLoadLlmEngine,
                onConsumeStatusMessage = viewModel::consumeStatusMessage
            )
        }

        composable(InterpretRoutes.SETTINGS) {
            val viewModel: SettingsViewModel = viewModel(
                factory = SettingsViewModel.Factory(
                    userSettingsDataStore = appContainer.userSettingsDataStore,
                    audioInputDeviceManager = appContainer.audioInputDeviceManager,
                    apiKeyStore = appContainer.apiKeyStore,
                    apiKeyValidator = appContainer.geminiApiKeyValidator
                )
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            SettingsScreen(
                uiState = uiState,
                onBack = { navController.popBackStack() },
                onSelectAudioMode = viewModel::setAudioCaptureMode,
                onChangeMicSensitivity = viewModel::setMicSensitivityMaxGain,
                onSelectPreferredMic = viewModel::setPreferredMicDevice,
                onRefreshDevices = viewModel::refreshInputDevices,
                onToggleHoldToRecord = viewModel::setHoldToRecordMode,
                onToggleSequentialMode = viewModel::setSequentialLowRamMode,
                onApiKeyInputChange = viewModel::onApiKeyInputChange,
                onToggleApiKeyVisibility = viewModel::toggleApiKeyVisibility,
                onSaveApiKey = viewModel::saveApiKey,
                onTestApiKeyConnection = viewModel::testApiKeyConnection,
                onClearApiKey = viewModel::clearApiKey,
                onConsumeStatusMessage = viewModel::consumeStatusMessage
            )
        }
    }
}
