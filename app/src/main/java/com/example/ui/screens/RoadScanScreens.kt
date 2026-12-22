package com.example.ui.screens

import android.content.Intent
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
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.GpsFixed
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.ImageStorageHelper
import com.example.data.local.RoadDamageEntity
import com.example.data.repository.VisionPreferences
import com.example.model.GpsTrackingStatus
import com.example.model.OnlineServiceStatus
import com.example.model.RoadDamageSeverity
import com.example.model.RoadDamageType
import com.example.model.RoadVerificationStatus
import com.example.ui.components.CameraActionBridge
import com.example.ui.components.DedicatedTopBar
import com.example.ui.components.EmbeddedVisionCameraPanel
import com.example.ui.viewmodel.RoadScanUiState
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RoadScanAiScreen(
    roadState: RoadScanUiState,
    preferences: VisionPreferences,
    serviceStatus: OnlineServiceStatus,
    roadDamages: List<RoadDamageEntity>,
    hasCameraPermission: Boolean,
    hasLocationPermission: Boolean,
    preferFrontCamera: Boolean,
    cameraBridge: CameraActionBridge,
    onBack: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onToggleRoadScanEnabled: (Boolean) -> Unit,
    onStartTrip: () -> Unit,
    onPauseTrip: () -> Unit,
    onResumeTrip: () -> Unit,
    onStopTrip: () -> Unit,
    onToggleCameraEnabled: () -> Unit,
    onSwitchCamera: () -> Unit,
    onProcessRoadFrame: (Bitmap) -> Unit,
    onCorrectDamage: (RoadDamageEntity, RoadDamageType, Boolean) -> Unit,
    onDeleteDamage: (Long) -> Unit,
    onToggleMajorOnly: (Boolean) -> Unit,
    onSyncPending: () -> Unit,
    onOpenMap: () -> Unit,
    onOpenComplaintCenter: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var cameraActive by remember { mutableStateOf(true) }
    var reviewTarget by remember { mutableStateOf<RoadDamageEntity?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(title = "ROAD SCAN AI", status = serviceStatus, onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Independent Master Switch & Safety Notice
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (roadState.isRoadScanEnabled) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ROAD SCAN AI: ${if (roadState.isRoadScanEnabled) "ON" else "OFF"}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (roadState.isRoadScanEnabled) {
                                    "Independent road inspection active. Potholes, pavement failures & manhole hazards monitored."
                                } else {
                                    "Inactive — camera & GPS tracking are off until you turn ROAD SCAN AI ON."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = roadState.isRoadScanEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled && !hasLocationPermission) {
                                    onRequestLocationPermission()
                                }
                                onToggleRoadScanEnabled(enabled)
                            },
                            modifier = Modifier.testTag("road_scan_master_switch")
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.DirectionsCar, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(
                                text = "Mount device securely. Operate hands-free while driving.",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }

            // GPS Telemetry Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(
                                Icons.Outlined.GpsFixed,
                                contentDescription = null,
                                tint = when (roadState.gpsStatus) {
                                    GpsTrackingStatus.GPS_ACTIVE -> Color(0xFF10B981)
                                    GpsTrackingStatus.GPS_SIGNAL_WEAK -> Color(0xFFF59E0B)
                                    else -> MaterialTheme.colorScheme.error
                                },
                                modifier = Modifier.size(18.dp)
                            )
                            Text(roadState.gpsStatus.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        }
                        if (roadState.gpsStatus == GpsTrackingStatus.GPS_PERMISSION_REQUIRED || !hasLocationPermission) {
                            OutlinedButton(
                                onClick = onRequestLocationPermission,
                                modifier = Modifier.testTag("road_grant_location_btn")
                            ) {
                                Text("Grant GPS")
                            }
                        }
                    }
                    val gps = roadState.latestGps
                    if (gps != null) {
                        Text(
                            text = "Coords: ${"%.6f".format(gps.latitude)}, ${"%.6f".format(gps.longitude)} (±${gps.accuracyMeters.toInt()}m)",
                            style = MaterialTheme.typography.bodySmall
                        )
                        val locText = listOf(gps.roadName, gps.cityRegion, gps.country)
                            .filter { it.isNotBlank() }
                            .joinToString(", ")
                            .ifBlank { "Resolving street name…" }
                        Text("Location: $locText", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text(
                            text = if (roadState.isRoadScanEnabled) "Waiting for real GPS lock (GPS points never simulated)." else "GPS idle while Road Scan is OFF.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (roadState.isRoadScanEnabled) {
                EmbeddedVisionCameraPanel(
                    isCameraEnabled = cameraActive,
                    isLiveAnalysisPaused = !roadState.isTripActive || roadState.isTripPaused,
                    hasCameraPermission = hasCameraPermission,
                    preferFrontCamera = preferFrontCamera,
                    frameIntervalMs = preferences.frameIntervalMs,
                    showReticleGrid = preferences.showReticleGrid,
                    showOverlay = true,
                    detectedObjects = emptyList(),
                    countingZoneMode = com.example.model.CountingZoneMode.FULL_FRAME,
                    isVideoMode = false,
                    isRecordingVideo = false,
                    isRecordingPaused = false,
                    recordingElapsedSec = 0L,
                    bridge = cameraBridge,
                    onToggleCameraEnabled = {
                        cameraActive = !cameraActive
                        onToggleCameraEnabled()
                    },
                    onTogglePause = {
                        if (roadState.isTripPaused) onResumeTrip() else onPauseTrip()
                    },
                    onSwitchCamera = onSwitchCamera,
                    onRequestPermission = onRequestCameraPermission,
                    onPickFromGallery = {},
                    onLiveFrameCaptured = onProcessRoadFrame,
                    onObjectTapped = {},
                    onVideoRecordingStarted = {},
                    onVideoRecordingPaused = {},
                    onVideoRecorded = {},
                    onCameraStatusChanged = {},
                    onShowMessage = onShowMessage,
                    resolutionLabel = preferences.cameraResolutionLabel,
                    roadOverlayBoxes = roadState.liveRoadBoxes,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(235.dp)
                )

                // Road Trip Controls
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(roadState.liveRoadCondition, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Distance: ${"%.2f".format(roadState.tripDistanceKm)} km", style = MaterialTheme.typography.bodySmall)
                            Text("Major: ${roadState.tripMajorCount} · Minor: ${roadState.tripMinorCount}", style = MaterialTheme.typography.bodySmall)
                        }
                        Text(
                            text = "Trip Est. Repair Value: ${roadState.currencySymbol}${"%,.2f".format(roadState.tripEstimatedCost)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!roadState.isTripActive) {
                                Button(
                                    onClick = onStartTrip,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("road_start_trip_btn")
                                ) {
                                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Start Road Trip")
                                }
                            } else {
                                OutlinedButton(
                                    onClick = if (roadState.isTripPaused) onResumeTrip else onPauseTrip,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = if (roadState.isTripPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (roadState.isTripPaused) "Resume" else "Pause")
                                }
                                Button(
                                    onClick = onStopTrip,
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("road_stop_trip_btn")
                                ) {
                                    Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Stop & Report")
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Log Qualifying Major Damage Only", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = preferences.roadTripMajorOnly, onCheckedChange = onToggleMajorOnly)
                        }
                    }
                }
            }

            roadState.lastSavedPinMessage?.let { msg ->
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                }
            }
            roadState.complaintStatusBanner?.let { banner ->
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(banner, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                }
            }
            roadState.lastError?.let { err ->
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(10.dp))
                }
            }

            // Quick Actions Row
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onOpenMap, modifier = Modifier.weight(1f).testTag("road_open_map_btn")) {
                    Icon(Icons.Outlined.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Damage Map")
                }
                OutlinedButton(onClick = onOpenComplaintCenter, modifier = Modifier.weight(1f).testTag("road_open_complaints_btn")) {
                    Icon(Icons.Outlined.Gavel, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Complaints")
                }
                OutlinedButton(onClick = onSyncPending, enabled = !roadState.isSyncingOffline) {
                    Icon(Icons.Outlined.Sync, contentDescription = "Sync offline records", modifier = Modifier.size(16.dp))
                }
            }

            roadState.lastCompiledPdfPath?.let { pdfPath ->
                OutlinedButton(
                    onClick = {
                        val shareUri = ImageStorageHelper.createShareableUri(context, pdfPath)
                        if (shareUri != null) {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/pdf"
                                putExtra(Intent.EXTRA_STREAM, shareUri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "Share Road Inspection PDF"))
                        } else {
                            onShowMessage("Compiled PDF unavailable.")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share Latest Trip PDF Report")
                }
            }

            Text("Detected Road Hazards (${roadDamages.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (roadDamages.isEmpty()) {
                Text(
                    text = "No verified road hazards logged yet. Start a Road Trip with ROAD SCAN AI ON to capture GPS-tagged hazards.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                roadDamages.take(25).forEach { item ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { reviewTarget = item }
                            .testTag("road_damage_card_${item.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val imgFile = File(item.originalImagePath)
                            if (imgFile.exists()) {
                                AsyncImage(
                                    model = imgFile,
                                    contentDescription = item.damageLabel,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(10.dp))
                                )
                            } else {
                                Icon(Icons.Outlined.ReportProblem, contentDescription = null, modifier = Modifier.size(32.dp), tint = Color(0xFFF59E0B))
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("${item.damageLabel} [${item.severity}]", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = "${"%.5f".format(item.latitude)}, ${"%.5f".format(item.longitude)} · ${item.roadName.ifBlank { "Road Unresolved" }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Est. ${item.currencySymbol}${"%,.0f".format(item.estimatedCost)} · ${item.verificationStatus} · ${SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(item.detectedAtMillis))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    reviewTarget?.let { target ->
        var selectedType by remember(target.id) {
            mutableStateOf(RoadDamageType.entries.find { it.name == target.damageType } ?: RoadDamageType.MEDIUM_POTHOLE)
        }
        var typeDropdownExpanded by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { reviewTarget = null },
            title = { Text("Verify / Reclassify Hazard") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${target.damageLabel} · Severity: ${target.severity}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    Text(target.description, style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { typeDropdownExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Category: ${selectedType.label}")
                    }
                    DropdownMenu(expanded = typeDropdownExpanded, onDismissRequest = { typeDropdownExpanded = false }) {
                        RoadDamageType.entries.forEach { t ->
                            DropdownMenuItem(
                                text = { Text(t.label) },
                                onClick = {
                                    selectedType = t
                                    typeDropdownExpanded = false
                                }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                onCorrectDamage(target, selectedType, false)
                                reviewTarget = null
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Confirm")
                        }
                        OutlinedButton(
                            onClick = {
                                onCorrectDamage(target, selectedType, true)
                                reviewTarget = null
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Dismiss False")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { reviewTarget = null }) { Text("Close") }
            },
            dismissButton = {
                TextButton(onClick = {
                    onDeleteDamage(target.id)
                    reviewTarget = null
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            }
        )
    }
}
