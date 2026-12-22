package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.model.CalibrationProfile
import com.example.model.CountingZoneMode
import com.example.model.ObjectCategory
import com.example.ui.components.DedicatedTopBar
import com.example.ui.viewmodel.ImageMatchingUiState
import com.example.ui.viewmodel.LiveVisionUiState
import com.example.ui.viewmodel.SceneVqaUiState

@Composable
fun ObjectCountingScreen(
    liveState: LiveVisionUiState,
    onBack: () -> Unit,
    onToggleCategory: (ObjectCategory) -> Unit,
    onSetZoneMode: (CountingZoneMode) -> Unit,
    onToggleDuplicatePrevention: (Boolean) -> Unit,
    onTogglePersonPresentation: (Boolean) -> Unit,
    onTogglePause: () -> Unit,
    onResetCounts: () -> Unit,
    onClearAll: () -> Unit,
    onExportReport: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val counting = liveState.counting
    val selectable = ObjectCategory.entries.filter { it != ObjectCategory.UNKNOWN }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(title = "Object Counting", status = liveState.serviceStatus, onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Controls row
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onTogglePause,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("counting_pause_btn")
                ) {
                    Icon(
                        if (counting.isPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (counting.isPaused) "Resume" else "Pause")
                }
                OutlinedButton(
                    onClick = onResetCounts,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("counting_reset_btn")
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Reset")
                }
                OutlinedButton(
                    onClick = onClearAll,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("counting_clear_btn")
                ) {
                    Icon(Icons.Outlined.ClearAll, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Clear")
                }
            }

            // Live Selected Counters Grid
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Active Counters (${counting.uniqueTracksCounted} tracked)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        OutlinedButton(
                            onClick = {
                                onExportReport()
                                onShowMessage("Counting report saved to Reports & History.")
                            },
                            modifier = Modifier.testTag("counting_export_btn")
                        ) {
                            Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save Report")
                        }
                    }

                    if (counting.selectedCategories.isEmpty()) {
                        Text("Check at least one category below to count simultaneously.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        counting.selectedCategories.forEach { cat ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(cat.label, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = (counting.countsByCategory[cat] ?: 0).toString(),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Virtual-Line Entries", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = counting.entriesCount.toString(),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Virtual-Line Exits", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = counting.exitsCount.toString(),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }
                    }

                    if (counting.personPresentationEstimateEnabled) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Person Breakdown (Total + Optional Visual Presentation Estimate)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Total Persons: ${counting.personStats.totalCount} · " +
                                        "Male Estimate: ${counting.personStats.malePresentationEstimate} · " +
                                        "Female Estimate: ${counting.personStats.femalePresentationEstimate} · " +
                                        "Unclassified: ${counting.personStats.unclassifiedCount}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Zone & Duplicate Prevention Settings
            Text("Counting Zone & Duplicate Prevention", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CountingZoneMode.entries.forEach { mode ->
                    FilterChip(
                        selected = counting.zoneMode == mode,
                        onClick = { onSetZoneMode(mode) },
                        label = { Text(mode.label) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Tracking ID Duplicate Prevention", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text("Prevents counting the same tracked object twice across frames", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = counting.duplicatePreventionEnabled,
                    onCheckedChange = onToggleDuplicatePrevention,
                    modifier = Modifier.testTag("counting_dedup_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Optional Person Presentation Estimate", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text("Always keeps Person Total accurate; marks uncertain as Unclassified", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = counting.personPresentationEstimateEnabled,
                    onCheckedChange = onTogglePersonPresentation,
                    modifier = Modifier.testTag("counting_person_presentation_switch")
                )
            }

            // Category Checkboxes
            Text("Select Objects to Count", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            selectable.chunked(2).forEach { pair ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { cat ->
                        val checked = cat in counting.selectedCategories
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onToggleCategory(cat) }
                                .testTag("count_checkbox_${cat.name}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = checked, onCheckedChange = { onToggleCategory(cat) })
                                Text(cat.label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
fun SpeedDistanceScreen(
    liveState: LiveVisionUiState,
    onBack: () -> Unit,
    onUpdateCalibration: (CalibrationProfile) -> Unit
) {
    val calibration = liveState.calibration

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(title = "Speed & Distance Analysis", status = liveState.serviceStatus, onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Calibrated Metric Estimation", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                text = if (calibration.isCalibrated) {
                                    "Showing calibrated estimates (labeled as estimates)"
                                } else {
                                    "Uncalibrated — showing honest relative distance bands (Near/Medium/Far)"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = calibration.isCalibrated,
                            onCheckedChange = { onUpdateCalibration(calibration.copy(isCalibrated = it)) },
                            modifier = Modifier.testTag("calibration_toggle")
                        )
                    }

                    Text("Reference Object Height: ${"%.2f".format(calibration.referenceHeightMeters)} m", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = calibration.referenceHeightMeters,
                        onValueChange = { onUpdateCalibration(calibration.copy(referenceHeightMeters = it)) },
                        valueRange = 0.3f..4.5f
                    )

                    Text("Optical Focal Factor: ${"%.2f".format(calibration.focalFactor)}", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = calibration.focalFactor,
                        onValueChange = { onUpdateCalibration(calibration.copy(focalFactor = it)) },
                        valueRange = 0.6f..2.0f
                    )
                }
            }

            Text("Tracked Telemetry (${liveState.detectedObjects.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

            if (liveState.detectedObjects.isEmpty()) {
                Text("No moving or stationary objects currently tracked.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                liveState.detectedObjects.forEach { obj ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${obj.label} [${obj.trackingId}]", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text("Motion: ${obj.motionStatus} · Samples: ${obj.trajectory.size}", style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = if (obj.estimatedDistanceMeters != null && obj.isCalibratedEstimate) {
                                    "Distance: ~${"%.1f".format(obj.estimatedDistanceMeters)} m (${obj.distanceBand}, Calibrated Estimate) · Speed: ${"%.2f".format(obj.estimatedSpeedMps ?: 0f)} m/s"
                                } else {
                                    "Relative Range: ${obj.distanceBand} (Enable Calibration above for metric estimates)"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ImageMatchingScreen(
    state: ImageMatchingUiState,
    liveState: LiveVisionUiState,
    onBack: () -> Unit,
    onSearchQuery: (String) -> Unit,
    onMatchImageUri: (Uri) -> Unit
) {
    val context = LocalContext.current
    var queryInput by remember(state.queryText) { mutableStateOf(state.queryText) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onMatchImageUri(uri)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(title = "Image Matching & Internet Search", status = liveState.serviceStatus, onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = queryInput,
                    onValueChange = { queryInput = it },
                    placeholder = { Text("Search plant, landmark, object or species…") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("image_match_query_input")
                )
                Button(
                    onClick = { onSearchQuery(queryInput) },
                    modifier = Modifier.testTag("image_match_search_btn")
                ) {
                    Icon(Icons.Outlined.Search, contentDescription = "Search")
                }
            }

            OutlinedButton(
                onClick = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("image_match_pick_btn")
            ) {
                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Select Photo & Find Online Visual Matches")
            }

            state.targetBitmap?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Query image",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(16.dp))
                )
            }

            if (state.aiIdentificationNote.isNotBlank()) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Text(
                        text = state.aiIdentificationNote,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (state.isLoading) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Querying iNaturalist & Wikipedia visual references…", style = MaterialTheme.typography.bodySmall)
                }
            }

            state.error?.let { err ->
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp)) {
                    Text(err, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                }
            }

            state.matches.forEach { match ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(match.sourceUrl)))
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!match.thumbnailUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = match.thumbnailUrl,
                                contentDescription = match.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(match.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("${match.sourceName} · ${match.subtitle}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text(match.description, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Text(match.similarityNote, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                        }
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open webpage")
                    }
                }
            }
        }
    }
}

@Composable
fun SceneUnderstandingScreen(
    liveState: LiveVisionUiState,
    vqaState: SceneVqaUiState,
    onBack: () -> Unit,
    onPickSceneImage: (Uri) -> Unit = {},
    onAskQuestion: (String) -> Unit
) {
    var question by remember { mutableStateOf("") }
    val scene = liveState.scene
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onPickSceneImage(uri)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(title = "Scene Understanding", status = liveState.serviceStatus, onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("scene_pick_image_btn")
            ) {
                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Pick Image for Scene Analysis")
            }

            liveState.latestFrameBitmap?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Latest inspected scene",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
            }

            // 1. Detected Objects Section
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Detected Objects (${liveState.detectedObjects.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    if (liveState.detectedObjects.isEmpty()) {
                        Text("No objects parsed yet for current frame.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text(
                            text = liveState.detectedObjects.joinToString(" · ") { "${it.label} (${(it.confidence * 100).toInt()}%)" },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            // 2. Scene Description & Relationships
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Scene: ${scene.sceneType}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Text(scene.description, style = MaterialTheme.typography.bodyMedium)
                    if (scene.relationships.isNotEmpty()) {
                        Text("Spatial Relationships", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        scene.relationships.forEach { rel ->
                            Text("• $rel", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (scene.warnings.isNotEmpty()) {
                        Text("Visual Warnings", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                        scene.warnings.forEach { warn ->
                            Text("⚠ $warn", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    if (scene.visibleText.isNotBlank()) {
                        Text("Visible Text: ${scene.visibleText}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                }
            }

            // 3. Visual Question Answering
            Text("Visual Question Answering", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = question,
                    onValueChange = { question = it },
                    placeholder = { Text("Ask about this scene (e.g. What hazards or plants are present?)") },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scene_vqa_input")
                )
                Button(
                    onClick = {
                        onAskQuestion(question)
                        question = ""
                    },
                    enabled = question.isNotBlank() && !vqaState.isAsking,
                    modifier = Modifier.testTag("scene_vqa_send_btn")
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Ask scene question")
                }
            }

            if (vqaState.isAsking) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp))
            }
            vqaState.error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            if (vqaState.answerText.isNotBlank()) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Text(vqaState.answerText, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(14.dp))
                }
            }
        }
    }
}
