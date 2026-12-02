package com.example.interpretassist.ui.models

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.interpretassist.R
import com.example.interpretassist.data.llm.LlmEngineState
import com.example.interpretassist.data.memory.RamTier
import com.example.interpretassist.domain.model.ModelInstallStatus
import com.example.interpretassist.domain.model.ModelPackId
import com.example.interpretassist.domain.model.ModelPackState
import com.example.interpretassist.domain.stt.SttEngineState
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelManagerScreen(
    uiState: ModelManagerUiState,
    onBack: () -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onToggleSequentialMode: (Boolean) -> Unit,
    onDownloadPack: (ModelPackId) -> Unit,
    onConfirmHighRamDownload: () -> Unit,
    onDismissHighRamDownload: () -> Unit,
    onCancelDownload: (ModelPackId) -> Unit,
    onVerifyPack: (ModelPackId) -> Unit,
    onDeletePack: (ModelPackId) -> Unit,
    onLoadSttEngine: () -> Unit,
    onLoadLlmEngine: () -> Unit,
    onConsumeStatusMessage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        onConsumeStatusMessage()
    }

    val pendingConfirmPack = uiState.pendingHighRamConfirmPack
    if (pendingConfirmPack != null) {
        AlertDialog(
            onDismissRequest = onDismissHighRamDownload,
            icon = {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text("High RAM Requirement") },
            text = {
                Text(
                    "${pendingConfirmPack.displayName} requires ${pendingConfirmPack.recommendedRamLabel}. " +
                        "Your device (${uiState.deviceCapabilities?.ramSummaryLabel ?: "Standard Tier"}) may experience " +
                        "out-of-memory crashes unless Sequential Low-RAM Mode is enabled or a smaller pack is used."
                )
            },
            confirmButton = {
                Button(onClick = onConfirmHighRamDownload) {
                    Text("Download Anyway")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissHighRamDownload) {
                    Text("Use Smaller Pack")
                }
            }
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.models_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(innerPadding),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = innerPadding.calculateBottomPadding() + 20.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            uiState.deviceCapabilities?.let { caps ->
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (caps.ramTier == RamTier.HIGH_ACCURACY_TIER) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.tertiaryContainer
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = caps.ramTier.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Surface(
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                                    shape = MaterialTheme.shapes.small
                                ) {
                                    Text(
                                        text = caps.ramSummaryLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Text(
                                text = caps.ramTier.recommendedSummary,
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (caps.isSequentialGuardTriggered) {
                                Text(
                                    text = "Available RAM < 1.5 GB: STT automatically releases before LLM inference.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (uiState.areSttModelsReady) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (uiState.areSttModelsReady) {
                                        Icons.Default.CheckCircle
                                    } else {
                                        Icons.Default.Memory
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (uiState.areSttModelsReady) {
                                        "On-Device STT Ready"
                                    } else {
                                        "Download Shenava (FA) or Whisper STT"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (uiState.areSttModelsReady) {
                                FilledTonalButton(
                                    onClick = onLoadSttEngine,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = when (uiState.sttEngineState) {
                                            is SttEngineState.Ready -> "Reload"
                                            is SttEngineState.Loading -> "Loading..."
                                            else -> "Preload STT"
                                        },
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        val engineText = when (val stt = uiState.sttEngineState) {
                            is SttEngineState.Ready -> "Loaded: ${stt.modelName}"
                            is SttEngineState.Loading -> "Loading ONNX models into memory..."
                            is SttEngineState.Error -> "Engine error: ${stt.message}"
                            SttEngineState.Unloaded -> "Engine unloaded (loads automatically on first turn)"
                        }
                        Text(
                            text = engineText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (uiState.isLlmModelReady) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (uiState.isLlmModelReady) {
                                        Icons.Default.CheckCircle
                                    } else {
                                        Icons.Default.Memory
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (uiState.isLlmModelReady) {
                                        "On-Device LLM Ready"
                                    } else {
                                        "Download Gemma 4 or Qwen 3 (.litertlm)"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (uiState.isLlmModelReady) {
                                FilledTonalButton(
                                    onClick = onLoadLlmEngine,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = when (uiState.llmEngineState) {
                                            is LlmEngineState.Ready -> "Loaded"
                                            is LlmEngineState.Loading -> "Loading..."
                                            else -> "Preload LLM"
                                        },
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        val llmText = when (val llm = uiState.llmEngineState) {
                            is LlmEngineState.Ready -> "Loaded: ${llm.modelName} (${llm.backendName})"
                            is LlmEngineState.Loading -> "Initializing ${llm.modelName} off main thread..."
                            is LlmEngineState.Error -> "Engine error: ${llm.message}"
                            LlmEngineState.Unloaded -> "Engine unloaded (initializes automatically on first translation)"
                        }
                        Text(
                            text = llmText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                val mem = uiState.memorySnapshot
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (mem?.isMemoryPressure == true) {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sequential Low-RAM Mode",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            val ramInfo = mem?.summaryLabel ?: "Checking RAM..."
                            val hint = when {
                                mem?.isMemoryPressure == true -> "Memory pressure detected ($ramInfo)"
                                mem?.isLowerRamDevice == true -> "Recommended for 6–8 GB devices ($ramInfo)"
                                else -> "Releases STT before LLM translation ($ramInfo)"
                            }
                            Text(
                                text = hint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = uiState.sequentialLowRamMode,
                            onCheckedChange = onToggleSequentialMode
                        )
                    }
                }
            }

            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Download over Wi-Fi only",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Models saved to app storage (${uiState.storagePath.substringAfterLast('/')})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = uiState.wifiOnly,
                            onCheckedChange = onToggleWifiOnly
                        )
                    }
                }
            }

            items(uiState.packs, key = { it.spec.id.name }) { pack ->
                ModelPackCard(
                    pack = pack,
                    onDownload = { onDownloadPack(pack.spec.id) },
                    onCancel = { onCancelDownload(pack.spec.id) },
                    onVerify = { onVerifyPack(pack.spec.id) },
                    onDelete = { onDeletePack(pack.spec.id) }
                )
            }
        }
    }
}

@Composable
private fun ModelPackCard(
    pack: ModelPackState,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onVerify: () -> Unit,
    onDelete: () -> Unit
) {
    val spec = pack.spec
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = spec.type.name,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (pack.isRecommendedForDevice) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = MaterialTheme.shapes.small
                        ) {
                            Text(
                                text = "Recommended",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    } else if (pack.hasHighRamWarning) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.small
                        ) {
                            Text(
                                text = "High RAM",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                StatusPill(status = pack.status, isSupported = spec.isDownloadSupportedNow)
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = spec.displayName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = spec.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Disk: ${spec.diskSizeLabel}  •  Recommended RAM: ${spec.recommendedRamLabel}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (pack.isBusy) {
                Spacer(modifier = Modifier.height(10.dp))
                if (pack.status == ModelInstallStatus.DOWNLOADING && pack.totalBytes > 0L) {
                    LinearProgressIndicator(
                        progress = { pack.progressFraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${formatMb(pack.downloadedBytes)} / ${formatMb(pack.totalBytes)} (${(pack.progressFraction * 100).toInt()}%)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = when (pack.status) {
                            ModelInstallStatus.QUEUED -> "Waiting for network constraints (Wi-Fi)..."
                            ModelInstallStatus.EXTRACTING -> "Extracting ONNX model files..."
                            ModelInstallStatus.VERIFYING -> "Verifying SHA-256 & model integrity..."
                            else -> "Working..."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!pack.errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = pack.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when {
                    !spec.isDownloadSupportedNow -> {
                        OutlinedButton(onClick = {}, enabled = false) {
                            Text("Unavailable")
                        }
                    }

                    pack.isBusy -> {
                        OutlinedButton(onClick = onCancel) {
                            Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Cancel")
                        }
                    }

                    pack.isInstalled -> {
                        OutlinedButton(onClick = onVerify) {
                            Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Verify")
                        }
                        OutlinedButton(onClick = onDelete) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Delete")
                        }
                    }

                    else -> {
                        Button(onClick = onDownload) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Download")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(
    status: ModelInstallStatus,
    isSupported: Boolean
) {
    val label = when {
        !isSupported -> "Unavailable"
        status == ModelInstallStatus.INSTALLED -> "Installed"
        status == ModelInstallStatus.DOWNLOADING -> "Downloading"
        status == ModelInstallStatus.EXTRACTING -> "Extracting"
        status == ModelInstallStatus.VERIFYING -> "Verifying"
        status == ModelInstallStatus.QUEUED -> "Queued"
        status == ModelInstallStatus.ERROR -> "Error"
        else -> "Not Installed"
    }
    val containerColor = when {
        !isSupported -> MaterialTheme.colorScheme.surfaceContainerHighest
        status == ModelInstallStatus.INSTALLED -> MaterialTheme.colorScheme.primaryContainer
        status == ModelInstallStatus.ERROR -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    Surface(color = containerColor, shape = MaterialTheme.shapes.small) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

private fun formatMb(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
