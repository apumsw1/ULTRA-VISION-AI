package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.repository.VisionPreferences
import com.example.model.DetectedObject
import com.example.model.ObjectCategory
import com.example.ui.components.CameraActionBridge
import com.example.ui.components.DedicatedTopBar
import com.example.ui.components.EmbeddedVisionCameraPanel
import com.example.ui.components.categoryColor
import com.example.ui.viewmodel.LiveVisionUiState

@Composable
fun LiveVisionScreen(
    liveState: LiveVisionUiState,
    preferences: VisionPreferences,
    hasCameraPermission: Boolean,
    cameraBridge: CameraActionBridge,
    onBack: () -> Unit,
    onRequestPermission: () -> Unit,
    onPickFromGallery: () -> Unit,
    onToggleCameraEnabled: () -> Unit,
    onTogglePause: () -> Unit,
    onSwitchCamera: () -> Unit,
    onLiveFrameCaptured: (Bitmap) -> Unit,
    onCameraStatusChanged: (String) -> Unit,
    onObjectTapped: (DetectedObject) -> Unit,
    onCaptureEvidencePhoto: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(title = "Live Vision", status = liveState.serviceStatus, onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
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
                onRequestPermission = onRequestPermission,
                onPickFromGallery = onPickFromGallery,
                onLiveFrameCaptured = onLiveFrameCaptured,
                onObjectTapped = onObjectTapped,
                onVideoRecordingStarted = {},
                onVideoRecordingPaused = {},
                onVideoRecorded = {},
                onCameraStatusChanged = onCameraStatusChanged,
                onShowMessage = onShowMessage,
                compactControls = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(270.dp)
                    .testTag("live_vision_camera")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onTogglePause,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("live_pause_resume_btn")
                ) {
                    Icon(
                        if (liveState.isLivePaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (liveState.isLivePaused) "Resume AI" else "Pause AI")
                }
                OutlinedButton(
                    onClick = onCaptureEvidencePhoto,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("live_capture_evidence_btn")
                ) {
                    Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Capture Photo")
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Scene: ${liveState.scene.sceneType}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(liveState.scene.description, style = MaterialTheme.typography.bodySmall)
                }
            }

            Text(
                text = "Tracked Objects (${liveState.detectedObjects.size}) — tap any item for details",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )

            if (liveState.detectedObjects.isEmpty()) {
                Text(
                    text = "Waiting for detections. Sampling every ${preferences.frameIntervalMs / 1000f}s when online.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                liveState.detectedObjects.forEach { obj ->
                    DetectedObjectRowCard(obj = obj, onClick = { onObjectTapped(obj) })
                }
            }
        }
    }
}

@Composable
fun ObjectDetectionScreen(
    liveState: LiveVisionUiState,
    preferences: VisionPreferences,
    hasCameraPermission: Boolean,
    cameraBridge: CameraActionBridge,
    onBack: () -> Unit,
    onRequestPermission: () -> Unit,
    onPickFromGallery: () -> Unit,
    onToggleCameraEnabled: () -> Unit,
    onTogglePause: () -> Unit,
    onSwitchCamera: () -> Unit,
    onLiveFrameCaptured: (Bitmap) -> Unit,
    onCameraStatusChanged: (String) -> Unit,
    onObjectTapped: (DetectedObject) -> Unit,
    onConfidenceThresholdChange: (Float) -> Unit,
    onShowMessage: (String) -> Unit
) {
    var selectedGroup by remember { mutableStateOf<String?>(null) }
    val groups = listOf("People & Animals", "Vehicles", "Nature & Plants", "Environment", "Objects")
    val filtered = liveState.detectedObjects.filter {
        selectedGroup == null || it.category.group == selectedGroup
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(title = "Object Detection", status = liveState.serviceStatus, onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            EmbeddedVisionCameraPanel(
                isCameraEnabled = liveState.isCameraEnabled,
                isLiveAnalysisPaused = liveState.isLivePaused,
                hasCameraPermission = hasCameraPermission,
                preferFrontCamera = liveState.preferFrontCamera,
                frameIntervalMs = preferences.frameIntervalMs,
                showReticleGrid = preferences.showReticleGrid,
                showOverlay = true,
                detectedObjects = filtered,
                countingZoneMode = liveState.counting.zoneMode,
                isVideoMode = false,
                isRecordingVideo = false,
                isRecordingPaused = false,
                recordingElapsedSec = 0L,
                bridge = cameraBridge,
                onToggleCameraEnabled = onToggleCameraEnabled,
                onTogglePause = onTogglePause,
                onSwitchCamera = onSwitchCamera,
                onRequestPermission = onRequestPermission,
                onPickFromGallery = onPickFromGallery,
                onLiveFrameCaptured = onLiveFrameCaptured,
                onObjectTapped = onObjectTapped,
                onVideoRecordingStarted = {},
                onVideoRecordingPaused = {},
                onVideoRecorded = {},
                onCameraStatusChanged = onCameraStatusChanged,
                onShowMessage = onShowMessage,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
            )

            Text("Filter Categories", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = selectedGroup == null,
                    onClick = { selectedGroup = null },
                    label = { Text("All") }
                )
                groups.take(3).forEach { grp ->
                    FilterChip(
                        selected = selectedGroup == grp,
                        onClick = { selectedGroup = if (selectedGroup == grp) null else grp },
                        label = { Text(grp.substringBefore(" ")) }
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                groups.drop(3).forEach { grp ->
                    FilterChip(
                        selected = selectedGroup == grp,
                        onClick = { selectedGroup = if (selectedGroup == grp) null else grp },
                        label = { Text(grp) }
                    )
                }
                FilterChip(
                    selected = preferences.confidenceThreshold >= 0.7f,
                    onClick = {
                        onConfidenceThresholdChange(if (preferences.confidenceThreshold >= 0.7f) 0.55f else 0.75f)
                    },
                    label = { Text("Strict ${(preferences.confidenceThreshold * 100).toInt()}%+") }
                )
            }

            if (filtered.isEmpty()) {
                Text(
                    text = "No objects in this filter currently visible.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                filtered.forEach { obj ->
                    DetectedObjectRowCard(obj = obj, onClick = { onObjectTapped(obj) })
                }
            }
        }
    }
}

@Composable
fun PlantNatureScreen(
    liveState: LiveVisionUiState,
    preferences: VisionPreferences,
    hasCameraPermission: Boolean,
    cameraBridge: CameraActionBridge,
    onBack: () -> Unit,
    onRequestPermission: () -> Unit,
    onPickPlantPhoto: () -> Unit,
    onToggleCameraEnabled: () -> Unit,
    onTogglePause: () -> Unit,
    onSwitchCamera: () -> Unit,
    onLiveFrameCaptured: (Bitmap) -> Unit,
    onCameraStatusChanged: (String) -> Unit,
    onObjectTapped: (DetectedObject) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val plantObjects = liveState.detectedObjects.filter {
        it.category in setOf(
            ObjectCategory.TREE,
            ObjectCategory.FLOWER,
            ObjectCategory.GRASS,
            ObjectCategory.BUSH,
            ObjectCategory.PLANT
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(title = "Plant & Nature Recognition", status = liveState.serviceStatus, onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            EmbeddedVisionCameraPanel(
                isCameraEnabled = liveState.isCameraEnabled,
                isLiveAnalysisPaused = liveState.isLivePaused,
                hasCameraPermission = hasCameraPermission,
                preferFrontCamera = liveState.preferFrontCamera,
                frameIntervalMs = preferences.frameIntervalMs,
                showReticleGrid = preferences.showReticleGrid,
                showOverlay = true,
                detectedObjects = plantObjects.ifEmpty { liveState.detectedObjects },
                countingZoneMode = liveState.counting.zoneMode,
                isVideoMode = false,
                isRecordingVideo = false,
                isRecordingPaused = false,
                recordingElapsedSec = 0L,
                bridge = cameraBridge,
                onToggleCameraEnabled = onToggleCameraEnabled,
                onTogglePause = onTogglePause,
                onSwitchCamera = onSwitchCamera,
                onRequestPermission = onRequestPermission,
                onPickFromGallery = onPickPlantPhoto,
                onLiveFrameCaptured = onLiveFrameCaptured,
                onObjectTapped = onObjectTapped,
                onVideoRecordingStarted = {},
                onVideoRecordingPaused = {},
                onVideoRecorded = {},
                onCameraStatusChanged = onCameraStatusChanged,
                onShowMessage = onShowMessage,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
            )

            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Spa, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                    Text(
                        text = "Multiple trees, grass patches, flowers, and bushes are boxed & tracked separately. Tap any plant to inspect species, family & online photo matches.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            OutlinedButton(
                onClick = onPickPlantPhoto,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("plant_pick_photo_btn")
            ) {
                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Upload Plant / Flower Photo for Botanical Match")
            }

            Text(
                text = "Detected Vegetation (${plantObjects.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            if (plantObjects.isEmpty()) {
                Text(
                    text = "Point the camera at trees, gardens, fields, grass, or flowers to separate and identify each plant.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                plantObjects.forEach { plant ->
                    DetectedObjectRowCard(obj = plant, onClick = { onObjectTapped(plant) })
                }
            }
        }
    }
}

@Composable
fun FacePersonScreen(
    liveState: LiveVisionUiState,
    preferences: VisionPreferences,
    hasCameraPermission: Boolean,
    cameraBridge: CameraActionBridge,
    onBack: () -> Unit,
    onRequestPermission: () -> Unit,
    onPickFromGallery: () -> Unit,
    onToggleCameraEnabled: () -> Unit,
    onTogglePause: () -> Unit,
    onSwitchCamera: () -> Unit,
    onLiveFrameCaptured: (Bitmap) -> Unit,
    onCameraStatusChanged: (String) -> Unit,
    onObjectTapped: (DetectedObject) -> Unit,
    onToggleFaceConsent: (Boolean) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val people = liveState.detectedObjects.filter {
        it.category == ObjectCategory.PERSON || it.category == ObjectCategory.FACE
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(title = "Face & Person Detection", status = liveState.serviceStatus, onBack = onBack)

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
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.PrivacyTip, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Privacy & Consent Safeguard", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = "Detects visible people and face regions without unauthorized private identity lookup.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Allow Face Region Analysis", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        Switch(
                            checked = preferences.faceRecognitionConsent,
                            onCheckedChange = onToggleFaceConsent,
                            modifier = Modifier.testTag("face_consent_switch")
                        )
                    }
                }
            }

            if (preferences.faceRecognitionConsent) {
                EmbeddedVisionCameraPanel(
                    isCameraEnabled = liveState.isCameraEnabled,
                    isLiveAnalysisPaused = liveState.isLivePaused,
                    hasCameraPermission = hasCameraPermission,
                    preferFrontCamera = liveState.preferFrontCamera,
                    frameIntervalMs = preferences.frameIntervalMs,
                    showReticleGrid = preferences.showReticleGrid,
                    showOverlay = true,
                    detectedObjects = people,
                    countingZoneMode = liveState.counting.zoneMode,
                    isVideoMode = false,
                    isRecordingVideo = false,
                    isRecordingPaused = false,
                    recordingElapsedSec = 0L,
                    bridge = cameraBridge,
                    onToggleCameraEnabled = onToggleCameraEnabled,
                    onTogglePause = onTogglePause,
                    onSwitchCamera = onSwitchCamera,
                    onRequestPermission = onRequestPermission,
                    onPickFromGallery = onPickFromGallery,
                    onLiveFrameCaptured = onLiveFrameCaptured,
                    onObjectTapped = onObjectTapped,
                    onVideoRecordingStarted = {},
                    onVideoRecordingPaused = {},
                    onVideoRecorded = {},
                    onCameraStatusChanged = onCameraStatusChanged,
                    onShowMessage = onShowMessage,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                )
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.Face, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Visible People & Faces", style = MaterialTheme.typography.titleSmall)
                    }
                    Text(
                        text = "${people.size} detected",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            people.forEach { person ->
                DetectedObjectRowCard(obj = person, onClick = { onObjectTapped(person) })
            }
        }
    }
}

@Composable
fun DetectedObjectRowCard(
    obj: DetectedObject,
    onClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, categoryColor(obj.category).copy(alpha = 0.45f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("detected_row_${obj.trackingId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${obj.label} · ${obj.trackingId}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${obj.category.label} · ${obj.positionLabel} · ${obj.distanceBand} · ${obj.motionStatus}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!obj.speciesHint.isNullOrBlank()) {
                    Text(
                        text = "Hint: ${obj.speciesHint}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
            Surface(
                color = categoryColor(obj.category).copy(alpha = 0.18f),
                shape = RoundedCornerShape(50)
            ) {
                Text(
                    text = "${(obj.confidence * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = categoryColor(obj.category),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}
