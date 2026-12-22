package com.example.ui.components

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.BookmarkAdded
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.model.AiExecutionMetadata
import com.example.model.AiProcessingMode
import com.example.model.CountingSnapshot
import com.example.model.DetectedObject
import com.example.model.ObjectCategory
import com.example.model.OnlineMatchResult
import com.example.model.OnlineServiceStatus
import com.example.model.PlantDetailInfo

fun categoryColor(category: ObjectCategory): Color = when (category) {
    ObjectCategory.PERSON, ObjectCategory.FACE -> Color(0xFF38BDF8)
    ObjectCategory.CAR, ObjectCategory.BICYCLE, ObjectCategory.MOTORCYCLE,
    ObjectCategory.BUS, ObjectCategory.TRUCK, ObjectCategory.VEHICLE -> Color(0xFFFBBF24)
    ObjectCategory.TREE, ObjectCategory.FLOWER, ObjectCategory.GRASS,
    ObjectCategory.BUSH, ObjectCategory.PLANT -> Color(0xFF34D399)
    ObjectCategory.UNKNOWN -> Color(0xFFF87171)
    else -> Color(0xFFA78BFA)
}

@Composable
fun OnlineStatusBadge(
    status: OnlineServiceStatus,
    modifier: Modifier = Modifier
) {
    val (dotColor, bgColor, textColor) = when (status) {
        OnlineServiceStatus.ONLINE,
        OnlineServiceStatus.DETECTION_ACTIVE -> Triple(
            Color(0xFF10B981),
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f),
            MaterialTheme.colorScheme.onSecondaryContainer
        )
        OnlineServiceStatus.OFFLINE_ACTIVE -> Triple(
            Color(0xFF38BDF8),
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
            MaterialTheme.colorScheme.onPrimaryContainer
        )
        OnlineServiceStatus.CONNECTING,
        OnlineServiceStatus.AI_PROCESSING -> Triple(
            Color(0xFFF59E0B),
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.8f),
            MaterialTheme.colorScheme.onTertiaryContainer
        )
        OnlineServiceStatus.INTERNET_DISCONNECTED,
        OnlineServiceStatus.AI_SERVICE_UNAVAILABLE -> Triple(
            Color(0xFFEF4444),
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer
        )
    }

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(50),
        modifier = modifier.testTag("online_status_badge")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Icon(
                imageVector = when (status) {
                    OnlineServiceStatus.INTERNET_DISCONNECTED -> Icons.Outlined.CloudOff
                    OnlineServiceStatus.OFFLINE_ACTIVE -> Icons.Outlined.Memory
                    else -> Icons.Outlined.Wifi
                },
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = status.label,
                style = MaterialTheme.typography.labelMedium,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun AiExecutionTelemetryBar(
    meta: AiExecutionMetadata,
    processingMode: AiProcessingMode,
    resolutionLabel: String,
    onSelectMode: ((AiProcessingMode) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val resShort = if (resolutionLabel.contains("1080")) "HD 1080P" else "HD 720P"
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Memory,
                        contentDescription = null,
                        tint = if (meta.isOffline) Color(0xFF38BDF8) else MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "${meta.providerName} · ${meta.modelName}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = resShort,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
            Text(
                text = "Engine: ${meta.acceleratorLabel} · Workers AI: ${meta.workersAiStatus}" +
                    if (meta.usedFallback) " · Backup Fallback Active" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (onSelectMode != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AiProcessingMode.entries.forEach { mode ->
                        val shortLabel = when (mode) {
                            AiProcessingMode.AUTO -> "Auto"
                            AiProcessingMode.ONLINE_PRIORITY -> "Online"
                            AiProcessingMode.OFFLINE_ONLY -> "Offline Only"
                        }
                        FilterChip(
                            selected = processingMode == mode,
                            onClick = { onSelectMode(mode) },
                            label = { Text(shortLabel, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("mode_chip_${mode.name.lowercase()}")
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DedicatedTopBar(
    title: String,
    status: OnlineServiceStatus,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("screen_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back"
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OnlineStatusBadge(status = status)
        }
    }
}

@Composable
fun CornerCountingOverlayCard(
    counting: CountingSnapshot,
    onOpenCountingWorkspace: () -> Unit,
    onTogglePause: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.testTag("corner_counting_card")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Calculate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (counting.isPaused) "COUNTING (PAUSED)" else "LIVE COUNTING",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = if (expanded) "Collapse counting" else "Expand counting",
                    modifier = Modifier.size(18.dp)
                )
            }

            if (counting.selectedCategories.isEmpty()) {
                Text(
                    text = "No categories selected",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val displayItems = counting.selectedCategories.take(if (expanded) 12 else 3)
                displayItems.forEach { cat ->
                    val count = counting.countsByCategory[cat] ?: 0
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = cat.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = count.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onTogglePause) {
                            Icon(
                                imageVector = if (counting.isPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (counting.isPaused) "Resume" else "Pause")
                        }
                        TextButton(onClick = onOpenCountingWorkspace) {
                            Text("Configure")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ObjectDetailsSheet(
    detectedObject: DetectedObject,
    cropBitmap: Bitmap?,
    plantDetail: PlantDetailInfo?,
    onlineMatches: List<OnlineMatchResult>,
    isLoadingPlant: Boolean,
    isLoadingMatches: Boolean,
    onSaveEvidence: () -> Unit,
    onRunOnlineMatch: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isPlant = detectedObject.category in setOf(
        ObjectCategory.TREE,
        ObjectCategory.FLOWER,
        ObjectCategory.GRASS,
        ObjectCategory.BUSH,
        ObjectCategory.PLANT
    )

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (cropBitmap != null) {
                    Image(
                        bitmap = cropBitmap.asImageBitmap(),
                        contentDescription = detectedObject.label,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = detectedObject.label,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${detectedObject.category.label} · Track ${detectedObject.trackingId} · ${(detectedObject.confidence * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (detectedObject.isUncertain) {
                        Text(
                            text = "Possible match — low confidence",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DetailLine("Position", detectedObject.positionLabel)
                    DetailLine("Motion", detectedObject.motionStatus)
                    DetailLine(
                        "Distance",
                        if (detectedObject.estimatedDistanceMeters != null && detectedObject.isCalibratedEstimate) {
                            "${"%.1f".format(detectedObject.estimatedDistanceMeters)} m (Calibrated Estimate)"
                        } else {
                            detectedObject.distanceBand
                        }
                    )
                    DetailLine(
                        "Speed",
                        if (detectedObject.estimatedSpeedMps != null && detectedObject.isCalibratedEstimate) {
                            "${"%.2f".format(detectedObject.estimatedSpeedMps)} m/s (Calibrated Estimate)"
                        } else {
                            detectedObject.motionStatus
                        }
                    )
                    if (!detectedObject.speciesHint.isNullOrBlank()) {
                        DetailLine("Species Hint", detectedObject.speciesHint)
                    }
                    if (!detectedObject.visualPresentation.isNullOrBlank()) {
                        DetailLine("Presentation Estimate", detectedObject.visualPresentation)
                    }
                    if (detectedObject.notes.isNotBlank()) {
                        DetailLine("Notes", detectedObject.notes)
                    }
                }
            }

            if (isPlant) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Spa, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Text("Botanical Identification", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                        if (isLoadingPlant) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text("Analyzing leaf, bark & petal details online…", style = MaterialTheme.typography.bodySmall)
                            }
                        } else if (plantDetail != null) {
                            DetailLine("Common Name", plantDetail.commonName)
                            DetailLine("Possible Species", plantDetail.possibleSpecies)
                            if (plantDetail.scientificName.isNotBlank()) DetailLine("Scientific Name", plantDetail.scientificName)
                            if (plantDetail.plantFamily.isNotBlank()) DetailLine("Plant Family", plantDetail.plantFamily)
                            DetailLine("Confidence", plantDetail.identificationConfidence)
                            if (plantDetail.characteristics.isNotEmpty()) {
                                DetailLine("Characteristics", plantDetail.characteristics.joinToString(" • "))
                            }
                            if (plantDetail.similarSpecies.isNotEmpty()) {
                                DetailLine("Similar Species", plantDetail.similarSpecies.joinToString(", "))
                            }
                            Text(
                                text = "${plantDetail.sourceNote} — ${plantDetail.uncertaintyNote}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (isLoadingMatches) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Searching online reference matches…", style = MaterialTheme.typography.bodySmall)
                }
            } else if (onlineMatches.isNotEmpty()) {
                Text(
                    text = "Online Reference Matches",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                onlineMatches.forEach { match ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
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
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!match.thumbnailUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = match.thumbnailUrl,
                                    contentDescription = match.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(match.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = "${match.sourceName} · ${match.subtitle}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = match.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open source link")
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onSaveEvidence,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("object_save_evidence_btn")
                ) {
                    Icon(Icons.Outlined.BookmarkAdded, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save Evidence")
                }
                OutlinedButton(
                    onClick = onRunOnlineMatch,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("object_online_match_btn")
                ) {
                    Icon(Icons.Outlined.ImageSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Find Matches")
                }
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(120.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
    }
}
