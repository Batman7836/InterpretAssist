package com.example.interpretassist.ui.glossary

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.interpretassist.R
import com.example.interpretassist.core.model.AppLanguage
import com.example.interpretassist.core.ui.BidiIsolatedText
import com.example.interpretassist.domain.model.GlossaryCollection
import com.example.interpretassist.domain.model.GlossaryEntry

private val GLOSSARY_DOCUMENT_MIME_TYPES = arrayOf(
    "text/plain",
    "text/csv",
    "text/comma-separated-values",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlossaryScreen(
    uiState: GlossaryUiState,
    onBack: () -> Unit,
    onOpenCollection: (Long) -> Unit,
    onCloseCollection: () -> Unit,
    onCreateCollection: (String) -> Unit,
    onToggleCollectionActive: (Long, Boolean) -> Unit,
    onRenameCollection: (Long, String) -> Unit,
    onDeleteCollection: (Long) -> Unit,
    onUpsertEntry: (entryId: Long, sourceTerm: String, targetTerm: String, sourceLang: AppLanguage, targetLang: AppLanguage, notes: String) -> Unit,
    onDeleteEntry: (Long) -> Unit,
    onImportFileSelected: (Uri) -> Unit,
    onConfirmImport: (createNew: Boolean, newName: String, targetCollectionId: Long?, sourceLang: AppLanguage, targetLang: AppLanguage) -> Unit,
    onDismissImportPreview: () -> Unit,
    onExportCsv: () -> Unit,
    onImportCsv: (String) -> Unit,
    onDismissCsvDialog: () -> Unit,
    onConsumeStatusMessage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    var showCreateCollectionDialog by remember { mutableStateOf(false) }
    var renamingCollection by remember { mutableStateOf<GlossaryCollection?>(null) }
    var deletingCollection by remember { mutableStateOf<GlossaryCollection?>(null) }
    var editingEntry by remember { mutableStateOf<GlossaryEntry?>(null) }
    var showAddEntryDialog by remember { mutableStateOf(false) }
    var showImportCsvDialog by remember { mutableStateOf(false) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportFileSelected(uri)
        }
    }

    val selectedCollection = uiState.selectedCollection

    BackHandler(enabled = selectedCollection != null) {
        onCloseCollection()
    }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        onConsumeStatusMessage()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = selectedCollection?.name ?: stringResource(R.string.glossary_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (selectedCollection != null) {
                                onCloseCollection()
                            } else {
                                onBack()
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = { filePickerLauncher.launch(GLOSSARY_DOCUMENT_MIME_TYPES) },
                        enabled = !uiState.isImportingFile
                    ) {
                        if (uiState.isImportingFile) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.FileUpload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Import File")
                    }
                    if (selectedCollection != null) {
                        IconButton(onClick = onExportCsv) {
                            Icon(
                                imageVector = Icons.Default.FileDownload,
                                contentDescription = "Export CSV"
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    if (selectedCollection != null) {
                        editingEntry = null
                        showAddEntryDialog = true
                    } else {
                        showCreateCollectionDialog = true
                    }
                }
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = if (selectedCollection != null) "Add Glossary Term" else "New Glossary"
                )
            }
        }
    ) { innerPadding ->
        if (selectedCollection == null) {
            CollectionsListContent(
                collections = uiState.collections,
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    bottom = innerPadding.calculateBottomPadding() + 84.dp
                ),
                onOpenCollection = onOpenCollection,
                onToggleActive = onToggleCollectionActive,
                onRename = { renamingCollection = it },
                onDelete = { deletingCollection = it },
                onCreateNew = { showCreateCollectionDialog = true },
                onImportFile = { filePickerLauncher.launch(GLOSSARY_DOCUMENT_MIME_TYPES) },
                modifier = Modifier
                    .fillMaxSize()
                    .consumeWindowInsets(innerPadding)
            )
        } else {
            CollectionDetailContent(
                collection = selectedCollection,
                entries = uiState.entries,
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    bottom = innerPadding.calculateBottomPadding() + 84.dp
                ),
                onToggleActive = { active ->
                    onToggleCollectionActive(selectedCollection.id, active)
                },
                onPasteCsv = { showImportCsvDialog = true },
                onEditEntry = { entry ->
                    editingEntry = entry
                    showAddEntryDialog = true
                },
                onDeleteEntry = onDeleteEntry,
                modifier = Modifier
                    .fillMaxSize()
                    .consumeWindowInsets(innerPadding)
            )
        }
    }

    if (showCreateCollectionDialog) {
        CollectionNameDialog(
            title = "New Glossary",
            initialName = "",
            confirmLabel = "Create",
            onDismiss = { showCreateCollectionDialog = false },
            onConfirm = { name ->
                onCreateCollection(name)
                showCreateCollectionDialog = false
            }
        )
    }

    renamingCollection?.let { collection ->
        CollectionNameDialog(
            title = "Rename Glossary",
            initialName = collection.name,
            confirmLabel = "Rename",
            onDismiss = { renamingCollection = null },
            onConfirm = { newName ->
                onRenameCollection(collection.id, newName)
                renamingCollection = null
            }
        )
    }

    deletingCollection?.let { collection ->
        AlertDialog(
            onDismissRequest = { deletingCollection = null },
            title = { Text("Delete \"${collection.name}\"?") },
            text = {
                Text(
                    "This removes the glossary and its ${collection.entryCount} term(s). This action cannot be undone."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteCollection(collection.id)
                        deletingCollection = null
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingCollection = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showAddEntryDialog) {
        val targetEntry = editingEntry
        GlossaryTermDialog(
            initialEntry = targetEntry,
            defaultSource = targetEntry?.let { AppLanguage.fromCode(it.sourceLanguageCode) }
                ?: uiState.sourceLanguage,
            defaultTarget = targetEntry?.let { AppLanguage.fromCode(it.targetLanguageCode) }
                ?: uiState.targetLanguage,
            onDismiss = {
                showAddEntryDialog = false
                editingEntry = null
            },
            onSave = { src, tgt, srcLang, tgtLang, notes ->
                onUpsertEntry(
                    targetEntry?.id ?: 0L,
                    src,
                    tgt,
                    srcLang,
                    tgtLang,
                    notes
                )
                showAddEntryDialog = false
                editingEntry = null
            }
        )
    }

    uiState.importPreview?.let { preview ->
        GlossaryImportPreviewDialog(
            preview = preview,
            existingCollections = uiState.collections,
            currentCollectionId = uiState.selectedCollectionId,
            onDismiss = onDismissImportPreview,
            onConfirm = onConfirmImport
        )
    }

    if (uiState.csvPreview != null) {
        AlertDialog(
            onDismissRequest = onDismissCsvDialog,
            title = { Text("Exported Glossary CSV") },
            text = {
                OutlinedTextField(
                    value = uiState.csvPreview,
                    onValueChange = {},
                    readOnly = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cm = context.getSystemService(ClipboardManager::class.java)
                        cm?.setPrimaryClip(
                            ClipData.newPlainText("glossary_csv", uiState.csvPreview)
                        )
                        onDismissCsvDialog()
                    }
                ) {
                    Text("Copy CSV")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissCsvDialog) {
                    Text("Close")
                }
            }
        )
    }

    if (showImportCsvDialog) {
        var csvInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImportCsvDialog = false },
            title = { Text("Paste CSV into ${selectedCollection?.name ?: "Glossary"}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Paste rows formatted as: source_term,target_term,source_lang,target_lang,notes",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = csvInput,
                        onValueChange = { csvInput = it },
                        placeholder = { Text("anesthesia,بیهوشی,en,fa,Surgery") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onImportCsv(csvInput)
                        showImportCsvDialog = false
                    },
                    enabled = csvInput.isNotBlank()
                ) {
                    Text("Import")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportCsvDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun CollectionsListContent(
    collections: List<GlossaryCollection>,
    contentPadding: PaddingValues,
    onOpenCollection: (Long) -> Unit,
    onToggleActive: (Long, Boolean) -> Unit,
    onRename: (GlossaryCollection) -> Unit,
    onDelete: (GlossaryCollection) -> Unit,
    onCreateNew: () -> Unit,
    onImportFile: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Active glossaries are injected into Offline, Live, and Audio File prompts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = onImportFile) {
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Import .txt / .docx / .xlsx")
                        }
                        OutlinedButton(onClick = onCreateNew) {
                            Text("New Glossary")
                        }
                    }
                }
            }
        }

        if (collections.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No glossaries yet. Tap + to create one or Import File.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(collections, key = { it.id }) { collection ->
                GlossaryCollectionCard(
                    collection = collection,
                    onClick = { onOpenCollection(collection.id) },
                    onToggleActive = { active -> onToggleActive(collection.id, active) },
                    onRename = { onRename(collection) },
                    onDelete = { onDelete(collection) }
                )
            }
        }
    }
}

@Composable
private fun GlossaryCollectionCard(
    collection: GlossaryCollection,
    onClick: () -> Unit,
    onToggleActive: (Boolean) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (collection.isActive) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = null,
                    tint = if (collection.isActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = collection.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${collection.entryCount} term(s) • " +
                            if (collection.isActive) "Active" else "Inactive",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (collection.isActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Switch(
                    checked = collection.isActive,
                    onCheckedChange = onToggleActive
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onClick) {
                    Text("Open Terms")
                }
                IconButton(onClick = onRename) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Rename glossary"
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete glossary"
                    )
                }
            }
        }
    }
}

@Composable
private fun CollectionDetailContent(
    collection: GlossaryCollection,
    entries: List<GlossaryEntry>,
    contentPadding: PaddingValues,
    onToggleActive: (Boolean) -> Unit,
    onPasteCsv: () -> Unit,
    onEditEntry: (GlossaryEntry) -> Unit,
    onDeleteEntry: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (collection.isActive) "Active in Translation Prompts" else "Inactive (Ignored)",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (collection.isActive) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Text(
                            text = "${entries.size} term(s) in this glossary",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = onPasteCsv) {
                        Text("Paste CSV")
                    }
                    Switch(
                        checked = collection.isActive,
                        onCheckedChange = onToggleActive
                    )
                }
            }
        }

        if (entries.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No terms in \"${collection.name}\". Tap + to add or Import File.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(entries, key = { it.id }) { entry ->
                GlossaryEntryCard(
                    entry = entry,
                    onEdit = { onEditEntry(entry) },
                    onDelete = { onDeleteEntry(entry.id) }
                )
            }
        }
    }
}

@Composable
private fun GlossaryEntryCard(
    entry: GlossaryEntry,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val sourceLang = AppLanguage.fromCode(entry.sourceLanguageCode)
    val targetLang = AppLanguage.fromCode(entry.targetLanguageCode)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${sourceLang.code.uppercase()} → ${targetLang.code.uppercase()}" +
                        (entry.notes?.let { " • $it" } ?: ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(4.dp))
                BidiIsolatedText(
                    text = entry.sourceTerm,
                    language = sourceLang,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )
                BidiIsolatedText(
                    text = entry.targetTerm,
                    language = targetLang,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            IconButton(onClick = onEdit) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = "Edit term"
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = "Delete term"
                )
            }
        }
    }
}

@Composable
private fun CollectionNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Glossary Name") },
                placeholder = { Text("e.g. Cardiology, Legal, UN Summit") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name) },
                enabled = name.isNotBlank()
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlossaryTermDialog(
    initialEntry: GlossaryEntry?,
    defaultSource: AppLanguage,
    defaultTarget: AppLanguage,
    onDismiss: () -> Unit,
    onSave: (String, String, AppLanguage, AppLanguage, String) -> Unit
) {
    var sourceTerm by remember(initialEntry) { mutableStateOf(initialEntry?.sourceTerm.orEmpty()) }
    var targetTerm by remember(initialEntry) { mutableStateOf(initialEntry?.targetTerm.orEmpty()) }
    var notes by remember(initialEntry) { mutableStateOf(initialEntry?.notes.orEmpty()) }
    var selectedSource by remember(initialEntry, defaultSource) { mutableStateOf(defaultSource) }
    var selectedTarget by remember(initialEntry, defaultTarget) { mutableStateOf(defaultTarget) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialEntry == null) "Add Glossary Term" else "Edit Glossary Term") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Language pair",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AppLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = selectedSource == lang,
                            onClick = { selectedSource = lang },
                            label = { Text("Src: ${lang.code.uppercase()}") }
                        )
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AppLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = selectedTarget == lang,
                            onClick = { selectedTarget = lang },
                            label = { Text("Tgt: ${lang.code.uppercase()}") }
                        )
                    }
                }
                OutlinedTextField(
                    value = sourceTerm,
                    onValueChange = { sourceTerm = it },
                    label = { Text("Source term (${selectedSource.displayName})") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = targetTerm,
                    onValueChange = { targetTerm = it },
                    label = { Text("Target term (${selectedTarget.displayName})") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Context / Notes (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(sourceTerm, targetTerm, selectedSource, selectedTarget, notes) },
                enabled = sourceTerm.isNotBlank() && targetTerm.isNotBlank()
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlossaryImportPreviewDialog(
    preview: GlossaryImportPreview,
    existingCollections: List<GlossaryCollection>,
    currentCollectionId: Long?,
    onDismiss: () -> Unit,
    onConfirm: (createNew: Boolean, newName: String, targetCollectionId: Long?, sourceLang: AppLanguage, targetLang: AppLanguage) -> Unit
) {
    var createNew by remember(preview) { mutableStateOf(currentCollectionId == null) }
    var newCollectionName by remember(preview) { mutableStateOf(preview.suggestedCollectionName) }
    var selectedExistingId by remember(preview, existingCollections, currentCollectionId) {
        mutableStateOf(currentCollectionId ?: existingCollections.firstOrNull()?.id)
    }
    var selectedSource by remember(preview) { mutableStateOf(preview.sourceLanguage) }
    var selectedTarget by remember(preview) { mutableStateOf(preview.targetLanguage) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import Preview (${preview.terms.size} terms)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${preview.fileName} • ${preview.format.name.replace('_', ' ')}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        preview.terms.take(4).forEach { term ->
                            Text(
                                text = "${term.sourceTerm} → ${term.targetTerm}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (preview.terms.size > 4) {
                            Text(
                                text = "+ ${preview.terms.size - 4} more term(s)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                HorizontalDivider()

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { createNew = true }
                ) {
                    RadioButton(selected = createNew, onClick = { createNew = true })
                    Text("Create new glossary", style = MaterialTheme.typography.bodyMedium)
                }

                if (createNew) {
                    OutlinedTextField(
                        value = newCollectionName,
                        onValueChange = { newCollectionName = it },
                        label = { Text("New glossary name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (existingCollections.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { createNew = false }
                    ) {
                        RadioButton(selected = !createNew, onClick = { createNew = false })
                        Text("Append to existing glossary", style = MaterialTheme.typography.bodyMedium)
                    }
                    if (!createNew) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            existingCollections.forEach { collection ->
                                FilterChip(
                                    selected = selectedExistingId == collection.id,
                                    onClick = { selectedExistingId = collection.id },
                                    label = { Text(collection.name) }
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "Default language pair for imported terms:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AppLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = selectedSource == lang,
                            onClick = { selectedSource = lang },
                            label = { Text("Src: ${lang.code.uppercase()}") }
                        )
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AppLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = selectedTarget == lang,
                            onClick = { selectedTarget = lang },
                            label = { Text("Tgt: ${lang.code.uppercase()}") }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        createNew,
                        newCollectionName,
                        selectedExistingId,
                        selectedSource,
                        selectedTarget
                    )
                },
                enabled = if (createNew) newCollectionName.isNotBlank() else selectedExistingId != null
            ) {
                Text("Import ${preview.terms.size}")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
