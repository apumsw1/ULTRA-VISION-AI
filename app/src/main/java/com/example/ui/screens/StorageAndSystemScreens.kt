package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.UltraVisionApplication
import com.example.ai.offline.OfflineCapabilityStatus
import com.example.data.local.EvidenceEntity
import com.example.data.local.ImageStorageHelper
import com.example.data.local.ReportEntity
import com.example.data.repository.VisionPreferences
import com.example.model.AiProcessingMode
import com.example.model.AiResponseDetail
import com.example.model.AppThemeMode
import com.example.model.EvidenceCategory
import com.example.model.OnlineServiceStatus
import com.example.model.ReportCategory
import com.example.model.TaskState
import com.example.ui.components.DedicatedTopBar
import com.example.ui.viewmodel.ProcessingCenterUiState
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun EvidenceGalleryScreen(
    evidenceList: List<EvidenceEntity>,
    serviceStatus: OnlineServiceStatus,
    onBack: () -> Unit,
    onRenameEvidence: (Long, String) -> Unit,
    onUpdateEvidenceNotes: (Long, String) -> Unit = { _, _ -> },
    onDeleteEvidence: (EvidenceEntity) -> Unit,
    onOpenVault: () -> Unit = {},
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var selectedCategory by remember { mutableStateOf<EvidenceCategory?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var inspectItem by remember { mutableStateOf<EvidenceEntity?>(null) }
    var renameTarget by remember { mutableStateOf<EvidenceEntity?>(null) }
    var renameText by remember { mutableStateOf("") }

    val filtered = evidenceList.filter { item ->
        val matchesCat = selectedCategory == null || item.categoryName == selectedCategory?.name
        val q = searchQuery.trim().lowercase()
        val matchesQuery = q.isEmpty() ||
            item.title.lowercase().contains(q) ||
            item.summary.lowercase().contains(q) ||
            item.detectedObjectsSummary.lowercase().contains(q) ||
            item.notes.lowercase().contains(q)
        matchesCat && matchesQuery
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(title = "Old Files & Evidence Gallery", status = serviceStatus, onBack = onBack)

        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search evidence & tags…") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("evidence_search_input")
                )
                OutlinedButton(
                    onClick = onOpenVault,
                    modifier = Modifier.testTag("evidence_open_vault_btn")
                ) {
                    Icon(Icons.Outlined.FolderSpecial, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Vault")
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { selectedCategory = null },
                    label = { Text("All (${evidenceList.size})") }
                )
                EvidenceCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                        label = { Text(cat.label) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("No saved files match this filter.", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Capture AI/Clean Photos, Road Hazards, Record Video, run OCR, or Upload files to store evidence.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)
            ) {
                items(filtered, key = { it.id }) { item ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { inspectItem = item }
                            .testTag("evidence_card_${item.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val thumb = File(item.thumbnailPath.ifBlank { item.filePath })
                            if (thumb.exists() && !item.mimeType.startsWith("text/")) {
                                AsyncImage(
                                    model = thumb,
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = "${EvidenceCategory.entries.find { it.name == item.categoryName }?.label ?: item.categoryName} · ${item.cloudSyncStatus}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = item.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (item.modelName.isNotBlank()) {
                                    Text(
                                        text = "${item.providerName.ifBlank { "AI" }} · ${item.modelName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                                Text(
                                    text = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(item.createdAtMillis)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column {
                                IconButton(
                                    onClick = {
                                        renameTarget = item
                                        renameText = item.title
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Outlined.Edit, contentDescription = "Rename")
                                }
                                IconButton(
                                    onClick = {
                                        val shareUri = ImageStorageHelper.createShareableUri(context, item.filePath)
                                        if (shareUri != null) {
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = item.mimeType
                                                putExtra(Intent.EXTRA_STREAM, shareUri)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(intent, "Share Evidence"))
                                        } else {
                                            onShowMessage("File unavailable on disk to share.")
                                        }
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Outlined.Share, contentDescription = "Share")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    inspectItem?.let { item ->
        var showOriginal by remember(item.id) { mutableStateOf(false) }
        var notesDraft by remember(item.id) { mutableStateOf(item.notes) }
        val hasOriginal = item.originalFilePath.isNotBlank() && File(item.originalFilePath).exists()
        val activePath = if (showOriginal && hasOriginal) item.originalFilePath else item.filePath
        val activeFile = File(activePath)

        AlertDialog(
            onDismissRequest = { inspectItem = null },
            title = { Text(item.title) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (hasOriginal && item.mimeType.startsWith("image/")) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = !showOriginal,
                                onClick = { showOriginal = false },
                                label = { Text("Annotated") }
                            )
                            FilterChip(
                                selected = showOriginal,
                                onClick = { showOriginal = true },
                                label = { Text("Original Clean") }
                            )
                        }
                    }
                    if (item.mimeType.startsWith("video/") && activeFile.exists()) {
                        AndroidView(
                            factory = { ctx ->
                                VideoView(ctx).apply {
                                    val mc = MediaController(ctx)
                                    mc.setAnchorView(this)
                                    setMediaController(mc)
                                    setVideoURI(Uri.fromFile(activeFile))
                                    start()
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                        )
                    } else if (activeFile.exists() && item.mimeType.startsWith("image/")) {
                        AsyncImage(
                            model = activeFile,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                    } else if (!activeFile.exists()) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Media file is missing from local storage (${activeFile.name}). Metadata preserved below.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    if (item.detectedObjectsSummary.isNotBlank()) {
                        Text("Detected Objects: ${item.detectedObjectsSummary}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    if (item.confidenceSummary.isNotBlank()) {
                        Text("Confidence: ${item.confidenceSummary}", style = MaterialTheme.typography.labelSmall)
                    }
                    if (item.providerName.isNotBlank() || item.modelName.isNotBlank()) {
                        Text(
                            text = "Engine: ${item.providerName} · ${item.modelName} (${item.processingMode})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    Text(item.reportDetails.ifBlank { item.summary }, style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = notesDraft,
                        onValueChange = { notesDraft = it },
                        label = { Text("User Notes") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (notesDraft != item.notes) {
                        OutlinedButton(onClick = {
                            onUpdateEvidenceNotes(item.id, notesDraft)
                            onShowMessage("Notes updated.")
                        }) {
                            Text("Save Notes")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectItem = null }) { Text("Close") }
            },
            dismissButton = {
                TextButton(onClick = {
                    onDeleteEvidence(item)
                    inspectItem = null
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            }
        )
    }

    renameTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename Evidence File") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text("Title") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (renameText.isNotBlank()) onRenameEvidence(item.id, renameText.trim())
                    renameTarget = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun ReportsHistoryScreen(
    reports: List<ReportEntity>,
    serviceStatus: OnlineServiceStatus,
    onBack: () -> Unit,
    onDeleteReport: (Long) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var selectedCategory by remember { mutableStateOf<ReportCategory?>(null) }
    val filtered = reports.filter { selectedCategory == null || it.categoryName == selectedCategory?.name }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(title = "Reports & History", status = serviceStatus, onBack = onBack)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = selectedCategory == null,
                onClick = { selectedCategory = null },
                label = { Text("All (${reports.size})") }
            )
            ReportCategory.entries.forEach { cat ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                    label = { Text(cat.label) }
                )
            }
        }

        if (filtered.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("No reports recorded yet.", style = MaterialTheme.typography.titleMedium)
                Text("Counting exports, plant IDs, OCR, photo evidence & Road Inspection logs appear here.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)
            ) {
                items(filtered, key = { it.id }) { rep ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(rep.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                Text(
                                    text = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(rep.createdAtMillis)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(rep.detailsBody.ifBlank { rep.summary }, style = MaterialTheme.typography.bodySmall)
                            if (rep.sourceReferences.isNotBlank()) {
                                Text("Sources: ${rep.sourceReferences}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedButton(onClick = {
                                    val shareContent = "${rep.title}\n\n${rep.detailsBody}\n\nSources:\n${rep.sourceReferences}"
                                    val uri = ImageStorageHelper.writeReportShareFile(context, rep.title, shareContent)
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, shareContent)
                                        if (uri != null) {
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Export Report"))
                                    onShowMessage("Exporting report…")
                                }) {
                                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Export")
                                }
                                IconButton(
                                    onClick = { onDeleteReport(rep.id) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "Delete report")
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
fun ProcessingCenterScreen(
    processingState: ProcessingCenterUiState,
    serviceStatus: OnlineServiceStatus,
    onBack: () -> Unit,
    onRetryTask: (String) -> Unit,
    onClearCompleted: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(title = "Processing Center", status = serviceStatus, onBack = onBack)

        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Real AI & Media Tasks (${processingState.tasks.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                TextButton(onClick = onClearCompleted) { Text("Clear Finished") }
            }

            if (processingState.tasks.isEmpty()) {
                Text("No tasks have run in this session yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(processingState.tasks, key = { it.id }) { task ->
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(task.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Surface(
                                        color = when (task.state) {
                                            TaskState.RUNNING -> MaterialTheme.colorScheme.tertiaryContainer
                                            TaskState.COMPLETED -> MaterialTheme.colorScheme.secondaryContainer
                                            TaskState.FAILED -> MaterialTheme.colorScheme.errorContainer
                                        },
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Text(
                                            text = task.state.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                Text(task.stageDescription, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                task.errorMessage?.let { err ->
                                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                                if (task.state == TaskState.FAILED) {
                                    OutlinedButton(onClick = { onRetryTask(task.id) }) {
                                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Retry Task")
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
fun SettingsScreen(
    preferences: VisionPreferences,
    serviceStatus: OnlineServiceStatus,
    offlineCapabilities: OfflineCapabilityStatus? = null,
    onBack: () -> Unit,
    onToggleCameraPreview: (Boolean) -> Unit,
    onToggleFrontCamera: (Boolean) -> Unit,
    onSetResolution: (String) -> Unit,
    onToggleReticleGrid: (Boolean) -> Unit,
    onToggleOverlay: (Boolean) -> Unit,
    onConfidenceThresholdChange: (Float) -> Unit,
    onFrameIntervalChange: (Int) -> Unit,
    onResponseDetailChange: (AiResponseDetail) -> Unit,
    onSelectAiMode: (AiProcessingMode) -> Unit = {},
    onToggleOnlineMatching: (Boolean) -> Unit,
    onToggleSaveOriginal: (Boolean) -> Unit,
    onToggleSaveAnnotated: (Boolean) -> Unit,
    onToggleSaveReports: (Boolean) -> Unit,
    onToggleCloudConsent: (Boolean) -> Unit,
    onToggleFaceConsent: (Boolean) -> Unit,
    onToggleRoadMajorOnly: (Boolean) -> Unit = {},
    onToggleAutoGovComplaint: (Boolean) -> Unit = {},
    onUpdateVerifiedApiUrl: (String) -> Unit = {},
    onExportBackupJson: () -> Unit = {},
    onSetThemeMode: (AppThemeMode) -> Unit,
    onToggleNotifications: (Boolean) -> Unit
) {
    var apiUrlInput by remember(preferences.verifiedComplaintApiUrl) {
        mutableStateOf(preferences.verifiedComplaintApiUrl)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(title = "Settings", status = serviceStatus, onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Firebase & On-Device AI Status Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Cloud & Offline AI Diagnostics", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        text = if (UltraVisionApplication.isFirebaseConfigured) {
                            "Firebase AI Logic + App Check: Initialized & Connected"
                        } else {
                            "Firebase Config Error: ${UltraVisionApplication.firebaseConfigError ?: "Not initialized"}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (UltraVisionApplication.isFirebaseConfigured) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                    )
                    offlineCapabilities?.let { cap ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.Memory, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = "Offline LiteRT COCO-SSD: ${if (cap.isCocoModelReady) "Ready (${cap.cocoClassCount} classes, ${cap.activeAccelerator})" else "Unavailable"} · ML Kit Face & OCR: Ready · Free RAM: ${cap.availableMemoryMb} MB",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.CloudOff, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = "Workers AI / External Municipal Gateway: Not Configured unless user provides verified endpoint below.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            SettingsSectionTitle("AI Processing Mode")
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AiProcessingMode.entries.forEach { mode ->
                    FilterChip(
                        selected = preferences.aiProcessingMode == mode,
                        onClick = { onSelectAiMode(mode) },
                        label = { Text("${mode.label} — ${mode.subtitle}", maxLines = 2) }
                    )
                }
            }

            SettingsSectionTitle("Camera")
            SettingsSwitchRow("Embedded Camera Preview", "Show compact live camera on Dashboard", preferences.cameraPreviewEnabled, onToggleCameraPreview)
            SettingsSwitchRow("Prefer Front Camera", "Default to front lens when switching", preferences.preferFrontCamera, onToggleFrontCamera)
            SettingsSwitchRow("Optical Reticle Grid", "Show rule-of-thirds overlay", preferences.showReticleGrid, onToggleReticleGrid)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("HD (720p)", "Full HD (1080p)").forEach { res ->
                    FilterChip(
                        selected = preferences.cameraResolutionLabel == res,
                        onClick = { onSetResolution(res) },
                        label = { Text(res) }
                    )
                }
            }

            SettingsSectionTitle("Vision & Recognition")
            SettingsSwitchRow("Show Detection Boxes Overlay", "Draw tracking boxes and IDs", preferences.showDetectionOverlay, onToggleOverlay)
            SettingsSwitchRow("Online Reference Image Matching", "Query iNaturalist & Wikipedia references", preferences.enableOnlineImageMatching, onToggleOnlineMatching)
            Text("Confidence Threshold: ${(preferences.confidenceThreshold * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = preferences.confidenceThreshold,
                onValueChange = onConfidenceThresholdChange,
                valueRange = 0.25f..0.90f
            )
            Text("Live Frame Sampling Interval: ${preferences.frameIntervalMs / 1000f}s", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = preferences.frameIntervalMs.toFloat(),
                onValueChange = { onFrameIntervalChange(it.toInt()) },
                valueRange = 1500f..10000f
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AiResponseDetail.entries.forEach { detail ->
                    FilterChip(
                        selected = preferences.responseDetail == detail,
                        onClick = { onResponseDetailChange(detail) },
                        label = { Text(detail.label) }
                    )
                }
            }

            SettingsSectionTitle("Road Inspection & Complaint Automation")
            SettingsSwitchRow(
                "Qualifying Major Damage Filter Only",
                "Restrict official complaint inclusion to Medium/High/Critical qualifying damage",
                preferences.roadTripMajorOnly,
                onToggleRoadMajorOnly
            )
            SettingsSwitchRow(
                "Auto-Prepare Government Complaint",
                "Compile formal PDF & complaint package automatically when ending a Road Trip",
                preferences.autoGovernmentComplaint,
                onToggleAutoGovComplaint
            )
            OutlinedTextField(
                value = apiUrlInput,
                onValueChange = { apiUrlInput = it },
                label = { Text("Verified Municipal Complaint API URL (HTTPS, Optional)") },
                placeholder = { Text("https://api.municipality.gov/v1/road-complaints") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (apiUrlInput != preferences.verifiedComplaintApiUrl) {
                OutlinedButton(onClick = { onUpdateVerifiedApiUrl(apiUrlInput.trim()) }) {
                    Text("Save Verified Endpoint")
                }
            }

            SettingsSectionTitle("Evidence, Privacy & Backup")
            SettingsSwitchRow("Keep Clean Original Photo Backup", "Save unannotated copy with AI Evidence", preferences.saveOriginalEvidence, onToggleSaveOriginal)
            SettingsSwitchRow("Include Annotated AI Overlay", "Render boxes onto AI Evidence photos", preferences.saveAnnotatedOverlay, onToggleSaveAnnotated)
            SettingsSwitchRow("Auto-Save Reports", "Log OCR, Plant ID & Evidence summaries", preferences.saveReportsAutomatically, onToggleSaveReports)
            SettingsSwitchRow("Cloud Vision Processing Consent", "Allow sending frames to online Gemini Vision", preferences.cloudDataConsent, onToggleCloudConsent)
            SettingsSwitchRow("Authorized Face Recognition Consent", "Allow on-device ML Kit face landmark matching", preferences.faceRecognitionConsent, onToggleFaceConsent)

            Button(
                onClick = onExportBackupJson,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_export_backup_btn")
            ) {
                Icon(Icons.Outlined.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Export Local Database Backup (JSON)")
            }

            SettingsSectionTitle("Application")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = preferences.themeMode == mode,
                        onClick = { onSetThemeMode(mode) },
                        label = { Text(mode.label) }
                    )
                }
            }
            SettingsSwitchRow("Status Notifications & Feedback", "Show capture and export confirmation banners", preferences.notificationsEnabled, onToggleNotifications)
        }
    }
}

@Composable
private fun SettingsSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold
    )
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

