package com.example.interpretassist.ui.interpreter

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.interpretassist.R
import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.core.model.AudioCaptureMode
import com.example.interpretassist.core.model.ExecutionMode
import com.example.interpretassist.core.model.InterpretationOutputMode
import com.example.interpretassist.core.ui.AssistantNotesText
import com.example.interpretassist.core.ui.BidiIsolatedText
import com.example.interpretassist.core.ui.LanguageIsolatedPanel
import com.example.interpretassist.data.remote.AudioFileAnalysisResult
import com.example.interpretassist.data.remote.AudioFileMetadata
import com.example.interpretassist.data.remote.GeminiAudioFileClient
import com.example.interpretassist.domain.model.InterpreterTurn
import com.example.interpretassist.domain.model.TranslationSource
import com.example.interpretassist.ui.theme.CloudBlue
import com.example.interpretassist.ui.theme.InterpretAssistTheme
import com.example.interpretassist.ui.theme.RecordingRed
import com.example.interpretassist.ui.theme.SourcePanelDark
import com.example.interpretassist.ui.theme.SourcePanelLight
import com.example.interpretassist.ui.theme.TargetPanelDark
import com.example.interpretassist.ui.theme.TargetPanelLight

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InterpreterScreen(
    uiState: InterpreterUiState,
    onStartRecording: () -> Unit,
    onStopRecordingAndTranslate: () -> Unit,
    onRunDemoTurn: () -> Unit,
    onToggleRecordMode: (Boolean) -> Unit,
    onSelectExecutionMode: (ExecutionMode) -> Unit,
    onSelectInterpretationMode: (InterpretationOutputMode) -> Unit,
    onSwitchToOfflineFallback: () -> Unit,
    onDismissLiveFallbackBanner: () -> Unit,
    onSelectAudioCaptureMode: (AudioCaptureMode) -> Unit,
    onSelectPreferredMic: (Int?) -> Unit,
    onRefreshInputDevices: () -> Unit,
    onSwapLanguages: () -> Unit,
    onSelectLanguagePair: (AppLanguage, AppLanguage) -> Unit,
    onCloudPolishLatestTurn: () -> Unit,
    onNextTurnOrClear: () -> Unit,
    onAudioFileSelected: (Uri) -> Unit,
    onConfirmAudioImport: (InterpretationOutputMode) -> Unit,
    onDismissAudioImportPrompt: () -> Unit,
    onCancelAudioImport: () -> Unit,
    onDismissAudioAnalysisResult: () -> Unit,
    onNavigateToGlossary: () -> Unit,
    onNavigateToModels: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onConsumeStatusMessage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showPairMenu by remember { mutableStateOf(false) }
    var showMicMenu by remember { mutableStateOf(false) }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onAudioFileSelected(uri)
        }
    }

    val micPermissionRationale = stringResource(R.string.mic_permission_rationale)
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted) {
            onStartRecording()
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        val message = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onConsumeStatusMessage()
    }

    val ensureMicThenStart: () -> Unit = {
        val currentlyGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        hasMicPermission = currentlyGranted
        if (currentlyGranted) {
            onStartRecording()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.interpreter_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Box {
                            AssistChip(
                                onClick = { showPairMenu = true },
                                label = {
                                    Text(
                                        text = "${uiState.sourceLanguage.nativeName} → ${uiState.targetLanguage.nativeName}",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                modifier = Modifier.height(28.dp),
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                                )
                            )
                            DropdownMenu(
                                expanded = showPairMenu,
                                onDismissRequest = { showPairMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("English ↔ فارسی (Persian)") },
                                    onClick = {
                                        showPairMenu = false
                                        onSelectLanguagePair(AppLanguage.ENGLISH, AppLanguage.PERSIAN)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("English ↔ Español (Spanish)") },
                                    onClick = {
                                        showPairMenu = false
                                        onSelectLanguagePair(AppLanguage.ENGLISH, AppLanguage.SPANISH)
                                    }
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                        enabled = !uiState.isRecording && !uiState.isTranslating && !uiState.isImportingAudio
                    ) {
                        Icon(
                            imageVector = Icons.Default.AudioFile,
                            contentDescription = "Import Audio"
                        )
                    }
                    IconButton(onClick = onNavigateToGlossary) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.MenuBook,
                            contentDescription = stringResource(R.string.glossary_title)
                        )
                    }
                    IconButton(onClick = onNavigateToModels) {
                        Icon(
                            imageVector = Icons.Default.DownloadForOffline,
                            contentDescription = stringResource(R.string.models_title)
                        )
                    }
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = stringResource(R.string.settings_title)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Execution Mode Switch: Offline vs Online Live (Gemini 3.8 Live)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = uiState.executionMode == ExecutionMode.OFFLINE,
                    onClick = { onSelectExecutionMode(ExecutionMode.OFFLINE) },
                    enabled = !uiState.isRecording && !uiState.isTranslating,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.PhoneAndroid,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                    },
                    label = {
                        Text(
                            text = "Offline",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    },
                    modifier = Modifier.height(30.dp)
                )
                FilterChip(
                    selected = uiState.executionMode == ExecutionMode.ONLINE_LIVE,
                    onClick = { onSelectExecutionMode(ExecutionMode.ONLINE_LIVE) },
                    enabled = !uiState.isRecording && !uiState.isTranslating,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Cloud,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                    },
                    label = {
                        Text(
                            text = "Online Live",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CloudBlue.copy(alpha = 0.16f),
                        selectedLabelColor = CloudBlue,
                        selectedLeadingIconColor = CloudBlue
                    ),
                    modifier = Modifier.height(30.dp)
                )
                Spacer(modifier = Modifier.weight(1f))
                if (uiState.liveConnectionStatus != null) {
                    Surface(
                        color = CloudBlue.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = uiState.liveConnectionStatus,
                            style = MaterialTheme.typography.labelSmall,
                            color = CloudBlue,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                } else if (!uiState.hasSavedGeminiKey) {
                    AssistChip(
                        onClick = onNavigateToSettings,
                        label = {
                            Text(
                                text = "Add API Key",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        },
                        modifier = Modifier.height(28.dp)
                    )
                }
            }

            // Output Mode Segmented Toggle: Full Translation vs. Assistant Mode
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
            ) {
                InterpretationOutputMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = InterpretationOutputMode.entries.size
                        ),
                        selected = uiState.interpretationMode == mode,
                        onClick = { onSelectInterpretationMode(mode) },
                        enabled = !uiState.isRecording && !uiState.isTranslating,
                        label = {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }

            // Audio Capture & Microphone Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = uiState.audioCaptureMode == AudioCaptureMode.CLOSE_TALK,
                    onClick = { onSelectAudioCaptureMode(AudioCaptureMode.CLOSE_TALK) },
                    enabled = !uiState.isRecording,
                    label = {
                        Text(
                            text = "Close-Talk",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    },
                    modifier = Modifier.height(30.dp)
                )
                FilterChip(
                    selected = uiState.audioCaptureMode == AudioCaptureMode.MEETING_ROOM,
                    onClick = { onSelectAudioCaptureMode(AudioCaptureMode.MEETING_ROOM) },
                    enabled = !uiState.isRecording,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                    },
                    label = {
                        Text(
                            text = "Meeting Room",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    },
                    modifier = Modifier.height(30.dp)
                )
                Spacer(modifier = Modifier.weight(1f))
                Box {
                    AssistChip(
                        onClick = {
                            onRefreshInputDevices()
                            showMicMenu = true
                        },
                        enabled = !uiState.isRecording,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Mic,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                        },
                        label = {
                            Text(
                                text = uiState.selectedMicShortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.height(30.dp)
                    )
                    DropdownMenu(
                        expanded = showMicMenu,
                        onDismissRequest = { showMicMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Auto (System Default)") },
                            trailingIcon = if (uiState.preferredMicDeviceId == null) {
                                { Icon(Icons.Default.Check, contentDescription = null) }
                            } else null,
                            onClick = {
                                showMicMenu = false
                                onSelectPreferredMic(null)
                            }
                        )
                        uiState.availableInputDevices.forEach { device ->
                            DropdownMenuItem(
                                text = { Text(device.displayLabel) },
                                trailingIcon = if (uiState.preferredMicDeviceId == device.id) {
                                    { Icon(Icons.Default.Check, contentDescription = null) }
                                } else null,
                                onClick = {
                                    showMicMenu = false
                                    onSelectPreferredMic(device.id)
                                }
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Refresh Mics") },
                            leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                            onClick = { onRefreshInputDevices() }
                        )
                        DropdownMenuItem(
                            text = { Text("Audio & Sensitivity Settings...") },
                            leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
                            onClick = {
                                showMicMenu = false
                                onNavigateToSettings()
                            }
                        )
                    }
                }
            }

            if (uiState.liveFallbackErrorMessage != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = uiState.liveFallbackErrorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = onDismissLiveFallbackBanner,
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Dismiss",
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (uiState.isOnlineLiveMode) {
                                FilledTonalButton(
                                    onClick = onSwitchToOfflineFallback,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Text("Switch to Offline", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            if (uiState.liveFallbackIsAuthError) {
                                OutlinedButton(
                                    onClick = {
                                        onDismissLiveFallbackBanner()
                                        onNavigateToSettings()
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Text("Settings", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            } else if (!hasMicPermission) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = micPermissionRationale,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        FilledTonalButton(
                            onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text("Grant", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            } else if (!uiState.isOnlineLiveMode &&
                (!uiState.areSttModelsReady || !uiState.isLlmModelReady || uiState.sttRouterStatus.shouldPromptShenavaDownload)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val setupMessage = when {
                            uiState.sttRouterStatus.shouldPromptShenavaDownload && uiState.isWhisperReady ->
                                "Using Whisper (fa) fallback. Download Shenava Persian for better Persian accuracy."
                            uiState.sttRouterStatus.shouldPromptShenavaDownload ->
                                "Download Shenava Persian for offline Persian STT."
                            !uiState.areSttModelsReady && !uiState.isLlmModelReady ->
                                "Download STT & LLM models for full offline use."
                            !uiState.areSttModelsReady ->
                                "STT models not downloaded yet for ${uiState.sourceLanguage.displayName}."
                            else ->
                                "On-device LLM not downloaded (using mock/cloud translation)."
                        }
                        Text(
                            text = setupMessage,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        OutlinedButton(
                            onClick = onRunDemoTurn,
                            enabled = !uiState.isTranslating,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("Demo", style = MaterialTheme.typography.labelMedium)
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        FilledTonalButton(
                            onClick = onNavigateToModels,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("Models", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            if (uiState.isImportingAudio) {
                Surface(
                    color = CloudBlue.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = CloudBlue
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = uiState.audioImportStageText ?: "Analyzing audio...",
                                style = MaterialTheme.typography.labelMedium,
                                color = CloudBlue,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onCancelAudioImport,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("Cancel", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp),
                            color = CloudBlue
                        )
                    }
                }
            }

            // TOP HALF: Source Transcript Panel (isolated to source script direction)
            SourceTranscriptPanel(
                uiState = uiState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )

            // MIDDLE QUICK ACTIONS BAR
            QuickActionBar(
                canPolish = uiState.latestTurn != null && !uiState.isRecording && !uiState.isTranslating,
                isCloudPolishing = uiState.isCloudPolishing,
                onSwapLanguages = onSwapLanguages,
                onCloudPolish = onCloudPolishLatestTurn,
                onNextTurnOrClear = onNextTurnOrClear
            )

            // BOTTOM HALF: Live-Streamed Translation Panel (isolated to target script direction)
            TranslationPanel(
                uiState = uiState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )

            // PRIMARY RECORDING CONTROL DOCK
            PrimaryRecordingDock(
                isRecording = uiState.isRecording,
                isTranslating = uiState.isTranslating,
                holdToRecordMode = uiState.holdToRecordMode,
                isOnlineLiveMode = uiState.isOnlineLiveMode,
                onToggleRecordMode = onToggleRecordMode,
                onPressStart = ensureMicThenStart,
                onPressReleaseOrStop = onStopRecordingAndTranslate
            )
        }
    }

    uiState.pendingAudioImport?.let { metadata ->
        AudioImportConfirmDialog(
            metadata = metadata,
            targetLanguage = uiState.targetLanguage,
            defaultMode = uiState.interpretationMode,
            onDismiss = onDismissAudioImportPrompt,
            onConfirm = onConfirmAudioImport
        )
    }

    uiState.audioAnalysisResult?.let { analysis ->
        AudioAnalysisResultDialog(
            result = analysis,
            sourceLanguage = uiState.sourceLanguage,
            targetLanguage = uiState.targetLanguage,
            onDismiss = onDismissAudioAnalysisResult
        )
    }
}

@Composable
private fun SourceTranscriptPanel(
    uiState: InterpreterUiState,
    modifier: Modifier = Modifier
) {
    val isDark = isSystemInDarkTheme()
    val containerColor = if (isDark) SourcePanelDark else SourcePanelLight
    val listState = rememberLazyListState()

    LaunchedEffect(uiState.turns.size, uiState.activeSourceTranscript) {
        val lastIndex = uiState.turns.size + if (uiState.activeSourceTranscript.isNotEmpty()) 1 else 0
        if (lastIndex > 0) {
            listState.animateScrollToItem(lastIndex - 1)
        }
    }

    LanguageIsolatedPanel(language = uiState.sourceLanguage) {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(18.dp),
            color = containerColor,
            border = BorderStroke(
                width = if (uiState.isRecording) 2.dp else 1.dp,
                color = if (uiState.isRecording) {
                    RecordingRed
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                }
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${stringResource(R.string.source_transcript_label)} • ${uiState.sourceLanguage.nativeName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = if (uiState.isOnlineLiveMode) {
                                CloudBlue.copy(alpha = 0.14f)
                            } else {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                            },
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = uiState.activeSttBadgeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.isOnlineLiveMode) {
                                    CloudBlue
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                        Surface(
                            color = if (uiState.isRecording) {
                                RecordingRed.copy(alpha = 0.14f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = when {
                                    uiState.isRecording && uiState.isSpeechDetected -> "REC • SPEECH"
                                    uiState.isRecording -> "REC • LISTENING"
                                    uiState.sourceLanguage.isRtl -> "RTL"
                                    else -> "LTR"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.isRecording) RecordingRed else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                if (uiState.isRecording) {
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { (uiState.audioRmsLevel * 4.0f).coerceIn(0.05f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp),
                        color = if (uiState.isSpeechDetected) RecordingRed else MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(8.dp))

                if (uiState.turns.isEmpty() && uiState.activeSourceTranscript.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (uiState.isOnlineLiveMode) {
                                "Tap Start Turn or Hold to stream speech live to Gemini 3.8 Live."
                            } else {
                                "Tap Start Turn or Hold to Record to transcribe the speaker."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(uiState.turns, key = { "src-${it.id}" }) { turn ->
                            val isLatest = turn.id == uiState.latestTurn?.id && uiState.activeSourceTranscript.isEmpty()
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = "#${turn.turnIndex} • ${turn.sourceLanguage.code.uppercase()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                BidiIsolatedText(
                                    text = turn.sourceText,
                                    language = turn.sourceLanguage,
                                    modifier = Modifier.fillMaxWidth(),
                                    style = if (isLatest) {
                                        MaterialTheme.typography.headlineSmall
                                    } else {
                                        MaterialTheme.typography.bodyLarge
                                    },
                                    color = if (isLatest) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
                                    }
                                )
                            }
                        }

                        if (uiState.activeSourceTranscript.isNotEmpty()) {
                            item(key = "active-src") {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = "ACTIVE TURN",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = RecordingRed
                                    )
                                    BidiIsolatedText(
                                        text = uiState.activeSourceTranscript,
                                        language = uiState.sourceLanguage,
                                        modifier = Modifier.fillMaxWidth(),
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TranslationPanel(
    uiState: InterpreterUiState,
    modifier: Modifier = Modifier
) {
    val isDark = isSystemInDarkTheme()
    val containerColor = if (isDark) TargetPanelDark else TargetPanelLight
    val listState = rememberLazyListState()

    LaunchedEffect(uiState.turns.size, uiState.activeTranslationText) {
        val lastIndex = uiState.turns.size +
            if (uiState.isTranslating || uiState.activeTranslationText.isNotEmpty()) 1 else 0
        if (lastIndex > 0) {
            listState.animateScrollToItem(lastIndex - 1)
        }
    }

    LanguageIsolatedPanel(language = uiState.targetLanguage) {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(18.dp),
            color = containerColor,
            border = BorderStroke(
                width = if (uiState.isTranslating) 2.dp else 1.dp,
                color = if (uiState.isTranslating) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                }
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val panelTitle = if (uiState.isAssistantMode) {
                        "Assistant Notes"
                    } else {
                        stringResource(R.string.translation_label)
                    }
                    Text(
                        text = "$panelTitle • ${uiState.targetLanguage.nativeName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )

                    val badgeText = when {
                        uiState.isOnlineLiveMode && (uiState.isRecording || uiState.isTranslating) ->
                            "LIVE • GEMINI 3.8"
                        uiState.isTranslating && uiState.activeTranslationSource == TranslationSource.OFFLINE_LITERT ->
                            "STREAMING • LITE-RT"
                        uiState.isTranslating && uiState.activeTranslationSource == TranslationSource.CLOUD_GEMINI ->
                            "STREAMING • GEMINI"
                        uiState.isTranslating -> "STREAMING..."
                        uiState.latestTurn?.isCloudPolished == true -> "CLOUD POLISHED"
                        uiState.latestTurn?.translationSource == TranslationSource.OFFLINE_LITERT ->
                            "ON-DEVICE (LiteRT-LM)"
                        uiState.latestTurn?.translationSource == TranslationSource.CLOUD_GEMINI ->
                            "CLOUD GEMINI"
                        uiState.isOnlineLiveMode -> "READY • GEMINI LIVE"
                        else -> "MOCK FALLBACK"
                    }
                    val decoratedBadge = if (uiState.isAssistantMode) {
                        "$badgeText • NOTES"
                    } else {
                        badgeText
                    }
                    val isCloudBadge = uiState.isOnlineLiveMode ||
                        uiState.latestTurn?.isCloudPolished == true ||
                        uiState.latestTurn?.translationSource == TranslationSource.CLOUD_GEMINI ||
                        (uiState.isTranslating && uiState.activeTranslationSource == TranslationSource.CLOUD_GEMINI)
                    Surface(
                        color = if (isCloudBadge) {
                            CloudBlue.copy(alpha = 0.14f)
                        } else {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                        },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = if (uiState.isMemoryPressure && !uiState.isOnlineLiveMode) {
                                "$decoratedBadge • LOW RAM"
                            } else {
                                decoratedBadge
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isCloudBadge) {
                                CloudBlue
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(8.dp))

                val showActiveTranslation = uiState.isTranslating || uiState.activeTranslationText.isNotEmpty()
                if (uiState.turns.isEmpty() && !showActiveTranslation) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (uiState.isAssistantMode) {
                                "Concise memory-aid bullets with bolded numbers & proper nouns will appear here."
                            } else {
                                "Spoken-register translation will stream here for easy read-aloud."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(uiState.turns, key = { "tgt-${it.id}" }) { turn ->
                            val isLatest = turn.id == uiState.latestTurn?.id && !showActiveTranslation
                            val turnTextStyle = if (isLatest) {
                                MaterialTheme.typography.headlineSmall
                            } else {
                                MaterialTheme.typography.bodyLarge
                            }
                            val turnTextColor = if (isLatest) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.74f)
                            }
                            val renderAsAssistantNotes = turn.displayTranslation.contains("**") ||
                                uiState.isAssistantMode

                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = buildString {
                                        append("#${turn.turnIndex} • ${turn.targetLanguage.code.uppercase()}")
                                        if (turn.isCloudPolished) append(" • Polished")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (turn.isCloudPolished) {
                                        CloudBlue
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                if (renderAsAssistantNotes) {
                                    AssistantNotesText(
                                        text = turn.displayTranslation,
                                        language = turn.targetLanguage,
                                        modifier = Modifier.fillMaxWidth(),
                                        style = turnTextStyle,
                                        color = turnTextColor
                                    )
                                } else {
                                    BidiIsolatedText(
                                        text = turn.displayTranslation,
                                        language = turn.targetLanguage,
                                        modifier = Modifier.fillMaxWidth(),
                                        style = turnTextStyle,
                                        color = turnTextColor
                                    )
                                }
                            }
                        }

                        if (showActiveTranslation) {
                            item(key = "active-tgt") {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = when {
                                            uiState.isOnlineLiveMode && uiState.isAssistantMode -> "GEMINI LIVE NOTES"
                                            uiState.isOnlineLiveMode -> "GEMINI LIVE STREAM"
                                            uiState.isAssistantMode -> "STREAMING NOTES"
                                            else -> "STREAMING TRANSLATION"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (uiState.isOnlineLiveMode) {
                                            CloudBlue
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        }
                                    )
                                    val streamingText = uiState.activeTranslationText.ifEmpty { "..." } + " ▌"
                                    if (uiState.isAssistantMode || uiState.activeTranslationText.contains("**")) {
                                        AssistantNotesText(
                                            text = streamingText,
                                            language = uiState.targetLanguage,
                                            modifier = Modifier.fillMaxWidth(),
                                            style = MaterialTheme.typography.headlineSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    } else {
                                        BidiIsolatedText(
                                            text = streamingText,
                                            language = uiState.targetLanguage,
                                            modifier = Modifier.fillMaxWidth(),
                                            style = MaterialTheme.typography.headlineSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionBar(
    canPolish: Boolean,
    isCloudPolishing: Boolean,
    onSwapLanguages: () -> Unit,
    onCloudPolish: () -> Unit,
    onNextTurnOrClear: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = onSwapLanguages,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.SwapVert,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "Swap",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        FilledTonalButton(
            onClick = onCloudPolish,
            enabled = canPolish && !isCloudPolishing,
            modifier = Modifier.weight(1.25f),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
        ) {
            if (isCloudPolishing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.cloud_polish),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        OutlinedButton(
            onClick = onNextTurnOrClear,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.CleaningServices,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "Clear",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PrimaryRecordingDock(
    isRecording: Boolean,
    isTranslating: Boolean,
    holdToRecordMode: Boolean,
    isOnlineLiveMode: Boolean,
    onToggleRecordMode: (Boolean) -> Unit,
    onPressStart: () -> Unit,
    onPressReleaseOrStop: () -> Unit
) {
    val buttonColor by animateColorAsState(
        targetValue = when {
            isRecording -> RecordingRed
            isTranslating -> MaterialTheme.colorScheme.secondary
            isOnlineLiveMode -> CloudBlue
            else -> MaterialTheme.colorScheme.primary
        },
        label = "recordButtonColor"
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = !holdToRecordMode,
                onClick = { onToggleRecordMode(false) },
                label = { Text("Tap Start/Stop", style = MaterialTheme.typography.labelMedium) }
            )
            Spacer(modifier = Modifier.width(8.dp))
            FilterChip(
                selected = holdToRecordMode,
                onClick = { onToggleRecordMode(true) },
                label = { Text("Hold to Record", style = MaterialTheme.typography.labelMedium) }
            )
        }

        if (holdToRecordMode) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .pointerInput(isTranslating) {
                        detectTapGestures(
                            onPress = {
                                if (!isTranslating) {
                                    onPressStart()
                                    tryAwaitRelease()
                                    onPressReleaseOrStop()
                                }
                            }
                        )
                    },
                shape = RoundedCornerShape(16.dp),
                color = buttonColor,
                contentColor = Color.White
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = when {
                            isRecording -> stringResource(R.string.recording_release)
                            isTranslating -> "Translating..."
                            else -> stringResource(R.string.hold_to_record)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        } else {
            Button(
                onClick = {
                    if (isRecording) onPressReleaseOrStop() else onPressStart()
                },
                enabled = !isTranslating,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = buttonColor,
                    contentColor = Color.White
                )
            ) {
                Icon(
                    imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = when {
                        isRecording -> stringResource(R.string.stop_turn)
                        isTranslating -> "Translating..."
                        else -> stringResource(R.string.start_turn)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Preview(showBackground = true, heightDp = 780)
@Composable
private fun InterpreterScreenPreview() {
    val sampleTurns = listOf(
        InterpreterTurn(
            id = 1L,
            sessionId = 1L,
            turnIndex = 1,
            sourceLanguage = AppLanguage.ENGLISH,
            targetLanguage = AppLanguage.PERSIAN,
            sourceText = "Good morning. Did you check your blood pressure this morning?",
            translatedText = "صبح بخیر. امروز صبح فشار خونتان را چک کردید؟",
            translationSource = TranslationSource.MOCK,
            createdAtEpochMs = 0L
        ),
        InterpreterTurn(
            id = 2L,
            sessionId = 1L,
            turnIndex = 2,
            sourceLanguage = AppLanguage.PERSIAN,
            targetLanguage = AppLanguage.ENGLISH,
            sourceText = "بله، روی 135 بود و دکتر گفت آزمایش MRI لازم است.",
            translatedText = "Yes, it was 135, and the doctor said an MRI scan is needed.",
            translationSource = TranslationSource.MOCK,
            createdAtEpochMs = 1L
        )
    )

    InterpretAssistTheme {
        InterpreterScreen(
            uiState = InterpreterUiState(
                sourceLanguage = AppLanguage.ENGLISH,
                targetLanguage = AppLanguage.PERSIAN,
                areSttModelsReady = true,
                isLlmModelReady = true,
                turns = sampleTurns
            ),
            onStartRecording = {},
            onStopRecordingAndTranslate = {},
            onRunDemoTurn = {},
            onToggleRecordMode = {},
            onSelectExecutionMode = {},
            onSelectInterpretationMode = {},
            onSwitchToOfflineFallback = {},
            onDismissLiveFallbackBanner = {},
            onSelectAudioCaptureMode = {},
            onSelectPreferredMic = {},
            onRefreshInputDevices = {},
            onSwapLanguages = {},
            onSelectLanguagePair = { _, _ -> },
            onCloudPolishLatestTurn = {},
            onNextTurnOrClear = {},
            onAudioFileSelected = {},
            onConfirmAudioImport = {},
            onDismissAudioImportPrompt = {},
            onCancelAudioImport = {},
            onDismissAudioAnalysisResult = {},
            onNavigateToGlossary = {},
            onNavigateToModels = {},
            onNavigateToSettings = {},
            onConsumeStatusMessage = {}
        )
    }
}

@Composable
private fun AudioImportConfirmDialog(
    metadata: AudioFileMetadata,
    targetLanguage: AppLanguage,
    defaultMode: InterpretationOutputMode,
    onDismiss: () -> Unit,
    onConfirm: (InterpretationOutputMode) -> Unit
) {
    var selectedMode by remember(metadata) { mutableStateOf(defaultMode) }
    val sizeLabel = metadata.sizeBytes?.let { bytes ->
        val mb = bytes / (1024.0 * 1024.0)
        val routeHint = if (bytes > GeminiAudioFileClient.INLINE_THRESHOLD_BYTES) {
            "Files API upload"
        } else {
            "Direct inline"
        }
        String.format(java.util.Locale.US, "%.2f MB • %s", mb, routeHint)
    } ?: "Size checked on stream"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import Audio for Gemini") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = metadata.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${metadata.mimeType} • $sizeLabel • Target: ${targetLanguage.displayName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider()
                Text(
                    text = "Output mode (uses active glossaries):",
                    style = MaterialTheme.typography.labelMedium
                )
                InterpretationOutputMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedMode = mode },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedMode == mode,
                            onClick = { selectedMode = mode }
                        )
                        Column {
                            Text(mode.label, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = mode.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(selectedMode) }) {
                Text("Analyze")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun AudioAnalysisResultDialog(
    result: AudioFileAnalysisResult,
    sourceLanguage: AppLanguage,
    targetLanguage: AppLanguage,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val combinedExport = remember(result) {
        buildString {
            appendLine("File: ${result.fileName}")
            appendLine()
            appendLine("## Transcript")
            appendLine(result.transcript)
            appendLine()
            appendLine(
                if (result.outputMode == InterpretationOutputMode.ASSISTANT_NOTES) {
                    "## Assistant Notes"
                } else {
                    "## Translation (${targetLanguage.displayName})"
                }
            )
            appendLine(result.outputText)
        }.trim()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    text = result.fileName,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${result.outputMode.label} • " +
                        if (result.usedFilesApi) "Gemini Files API" else "Inline Audio",
                    style = MaterialTheme.typography.labelSmall,
                    color = CloudBlue
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Transcript",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                LanguageIsolatedPanel(language = sourceLanguage) {
                    BidiIsolatedText(
                        text = result.transcript,
                        language = sourceLanguage,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                HorizontalDivider()

                Text(
                    text = if (result.outputMode == InterpretationOutputMode.ASSISTANT_NOTES) {
                        "Assistant Notes (${targetLanguage.nativeName})"
                    } else {
                        "Translation (${targetLanguage.nativeName})"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                LanguageIsolatedPanel(language = targetLanguage) {
                    if (result.outputMode == InterpretationOutputMode.ASSISTANT_NOTES ||
                        result.outputText.contains("**")
                    ) {
                        AssistantNotesText(
                            text = result.outputText,
                            language = targetLanguage,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        BidiIsolatedText(
                            text = result.outputText,
                            language = targetLanguage,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = {
                        val cm = context.getSystemService(ClipboardManager::class.java)
                        cm?.setPrimaryClip(
                            ClipData.newPlainText("audio_analysis", combinedExport)
                        )
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Copy")
                }
                TextButton(
                    onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, result.fileName)
                            putExtra(Intent.EXTRA_TEXT, combinedExport)
                        }
                        context.startActivity(
                            Intent.createChooser(shareIntent, "Export Audio Transcript & Notes")
                        )
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Export")
                }
                TextButton(onClick = onDismiss) {
                    Text("Done")
                }
            }
        }
    )
}
