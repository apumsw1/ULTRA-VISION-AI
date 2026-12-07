package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.EvidenceEntity
import com.example.data.repository.VisionPreferences
import com.example.model.DetectedObject
import com.example.model.VisionMenu
import com.example.ui.components.CameraActionBridge
import com.example.ui.components.CornerCountingOverlayCard
import com.example.ui.components.EmbeddedVisionCameraPanel
import com.example.ui.components.OnlineStatusBadge
import com.example.ui.components.categoryColor
import com.example.ui.viewmodel.LiveVisionUiState
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(
    liveState: LiveVisionUiState,
    preferences: VisionPreferences,
    recentEvidence: List<EvidenceEntity>,
    hasCameraPermission: Boolean,
    cameraBridge: CameraActionBridge,
    onRequestCameraPermission: () -> Unit,
    onPickFromGallery: () -> Unit,
    onToggleCameraEnabled: () -> Unit,
    onTogglePause: () -> Unit,
    onSwitchCamera: () -> Unit,
    onLiveFrameCaptured: (Bitmap) -> Unit,
    onCameraStatusChanged: (String) -> Unit,
    onObjectTapped: (DetectedObject) -> Unit,
    onToggleCountingPause: () -> Unit,
    onQuickCapturePhoto: () -> Unit,
    onOpenMenu: (VisionMenu) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top Header: Brand + Online/AI/Camera status + Settings shortcut
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "ULTRA VISION AI",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Online Visual Intelligence · Camera: ${liveState.cameraStatusLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OnlineStatusBadge(status = liveState.serviceStatus)
                FilledTonalIconButton(
                    onClick = { onOpenMenu(VisionMenu.SETTINGS) },
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("dashboard_settings_btn")
                ) {
                    Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                }
            }
        }

        // Offline / AI Unavailable Banner
        if (!liveState.isOnline || liveState.lastError != null) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (!liveState.isOnline) {
                        "Internet disconnected — cloud AI detection paused. Local gallery, saved reports & camera preview remain available."
                    } else {
                        "AI Notice: ${liveState.lastError}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // Upper Corner Embedded Live Camera Preview + Compact Expandable Corner Counting Panel
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            EmbeddedVisionCameraPanel(
                isCameraEnabled = liveState.isCameraEnabled,
                isLiveAnalysisPaused = liveState.isLivePaused,
                hasCameraPermission = hasCameraPermission,
                preferFrontCamera = liveState.preferFrontCamera,
                frameIntervalMs = preferences.frameIntervalMs,
                showReticleGrid = preferences.showReticleGrid,
                showOverlay = preferences.showDetectionOverlay,
                detectedObjects = liveState.detectedObjects,
                countingZoneMode = liveState.counting.zoneMode,
                isVideoMode = false,
                isRecordingVideo = false,
                isRecordingPaused = false,
                recordingElapsedSec = 0L,
                bridge = cameraBridge,
                onToggleCameraEnabled = onToggleCameraEnabled,
                onTogglePause = onTogglePause,
                onSwitchCamera = onSwitchCamera,
                onRequestPermission = onRequestCameraPermission,
                onPickFromGallery = onPickFromGallery,
                onLiveFrameCaptured = onLiveFrameCaptured,
                onObjectTapped = onObjectTapped,
                onVideoRecordingStarted = {},
                onVideoRecordingPaused = {},
                onVideoRecorded = {},
                onCameraStatusChanged = onCameraStatusChanged,
                onShowMessage = onShowMessage,
                compactControls = true,
                modifier = Modifier
                    .weight(1.1f)
                    .height(180.dp)
                    .testTag("dashboard_compact_camera")
            )

            Column(
                modifier = Modifier.weight(0.9f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CornerCountingOverlayCard(
                    counting = liveState.counting,
                    onOpenCountingWorkspace = { onOpenMenu(VisionMenu.OBJECT_COUNTING) },
                    onTogglePause = onToggleCountingPause,
                    modifier = Modifier.fillMaxWidth()
                )

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenMenu(VisionMenu.SCENE_UNDERSTANDING) }
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = liveState.scene.sceneType,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = liveState.scene.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Quick Action Bar (Upload, Photo Capture, Evidence Gallery, Reports)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onOpenMenu(VisionMenu.FILE_UPLOAD) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("dash_upload_btn")
            ) {
                Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Upload", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
            FilledTonalButton(
                onClick = {
                    if (liveState.isCameraEnabled && hasCameraPermission) {
                        onQuickCapturePhoto()
                    } else {
                        onOpenMenu(VisionMenu.PHOTO_EVIDENCE)
                    }
                },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("dash_capture_btn")
            ) {
                Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Photo", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
            OutlinedButton(
                onClick = { onOpenMenu(VisionMenu.EVIDENCE_GALLERY) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("dash_gallery_btn")
            ) {
                Icon(Icons.Outlined.Collections, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Gallery", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
            OutlinedButton(
                onClick = { onOpenMenu(VisionMenu.REPORTS_HISTORY) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("dash_reports_btn")
            ) {
                Icon(Icons.Outlined.Assessment, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Reports", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }

        // Live Detection Results Section
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.Visibility, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Detection Results (${liveState.detectedObjects.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    TextButton(onClick = { onOpenMenu(VisionMenu.LIVE_VISION) }) {
                        Text("Live Vision")
                    }
                }

                if (liveState.detectedObjects.isEmpty()) {
                    Text(
                        text = if (liveState.isLivePaused) {
                            "Live detection is paused. Resume detection or open Image Analysis / Upload."
                        } else {
                            "Point the compact live camera at a street, garden, room, or object to inspect detections."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(liveState.detectedObjects, key = { it.trackingId }) { obj ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, categoryColor(obj.category).copy(alpha = 0.7f)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .clickable { onObjectTapped(obj) }
                                    .testTag("dash_detected_${obj.trackingId}")
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                    Text(
                                        text = "${obj.label} · ${(obj.confidence * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "${obj.trackingId} · ${obj.positionLabel} · ${obj.distanceBand}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Quick Access 17-Menu Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Vision Workspaces (17)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            TextButton(onClick = { onOpenMenu(VisionMenu.PROCESSING_CENTER) }) {
                Text("Queue & Tasks")
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            VisionMenu.entries.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    pair.forEach { menu ->
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onOpenMenu(menu) }
                                .testTag("dash_menu_${menu.id}")
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = menu.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = menu.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        // Recent Evidence Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Recent Evidence (${recentEvidence.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            TextButton(onClick = { onOpenMenu(VisionMenu.EVIDENCE_GALLERY) }) {
                Text("Open All")
            }
        }

        if (recentEvidence.isEmpty()) {
            Text(
                text = "No evidence files saved yet. Capture a photo or record video to populate Recent Evidence.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(recentEvidence.take(6), key = { it.id }) { item ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .width(170.dp)
                            .clickable { onOpenMenu(VisionMenu.EVIDENCE_GALLERY) }
                    ) {
                        Column {
                            val thumbFile = File(item.thumbnailPath.ifBlank { item.filePath })
                            if (thumbFile.exists()) {
                                AsyncImage(
                                    model = thumbFile,
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(84.dp)
                                        .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                                )
                            } else {
                                liveState.latestFrameBitmap?.let { bmp ->
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = item.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(84.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.padding(8.dp)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
                                        .format(Date(item.createdAtMillis)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
