package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.data.local.EvidenceEntity
import com.example.data.local.ImageStorageHelper
import com.example.data.repository.VisionPreferences
import com.example.ui.components.AiExecutionTelemetryBar
import com.example.ui.components.CameraActionBridge
import com.example.ui.components.DedicatedTopBar
import com.example.ui.components.EmbeddedVisionCameraPanel
import com.example.ui.viewmodel.LiveVisionUiState
import com.example.ui.viewmodel.OcrModuleUiState
import com.example.ui.viewmodel.PhotoEvidenceUiState
import com.example.ui.viewmodel.UploadModuleUiState
import com.example.ui.viewmodel.VideoModuleUiState
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun PhotoEvidenceScreen(
    photoState: PhotoEvidenceUiState,
    liveState: LiveVisionUiState,
    preferences: VisionPreferences,
    hasCameraPermission: Boolean,
    cameraBridge: CameraActionBridge,
    onBack: () -> Unit,
    onRequestPermission: () -> Unit,
    onToggleCameraEnabled: () -> Unit,
    onTogglePause: () -> Unit,
    onSwitchCamera: () -> Unit,
    onCameraStatusChanged: (String) -> Unit,
    onSetAiOverlayMode: (Boolean) -> Unit,
    onPhotoCaptured: (Bitmap) -> Unit,
    onUpdateNotes: (String) -> Unit,
    onSavePhoto: () -> Unit,
    onClearPhoto: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val bitmap = ImageStorageHelper.loadScaledBitmapFromUri(context, uri)
                if (bitmap != null) {
                    onPhotoCaptured(bitmap)
                } else {
                    onShowMessage("Unable to decode the selected photo.")
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(title = "Photo Evidence", status = liveState.serviceStatus, onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AiExecutionTelemetryBar(
                meta = photoState.executionMeta,
                processingMode = preferences.aiProcessingMode,
                resolutionLabel = preferences.cameraResolutionLabel
            )

            // Mode selector: AI Evidence Photo vs Clean Photo (independent of Video)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = photoState.includeAiOverlay,
                    onClick = { onSetAiOverlayMode(true) },
                    label = { Text("AI Evidence Photo") },
                    modifier = Modifier.testTag("photo_mode_ai_chip")
                )
                FilterChip(
                    selected = !photoState.includeAiOverlay,
                    onClick = { onSetAiOverlayMode(false) },
                    label = { Text("Clean Photo (No Overlay)") },
                    modifier = Modifier.testTag("photo_mode_clean_chip")
                )
            }

            if (photoState.previewBitmap == null) {
                EmbeddedVisionCameraPanel(
                    isCameraEnabled = liveState.isCameraEnabled,
                    isLiveAnalysisPaused = true,
                    hasCameraPermission = hasCameraPermission,
                    preferFrontCamera = liveState.preferFrontCamera,
                    frameIntervalMs = preferences.frameIntervalMs,
                    showReticleGrid = preferences.showReticleGrid,
                    showOverlay = false,
                    detectedObjects = emptyList(),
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
                    onPickFromGallery = {
                        galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onLiveFrameCaptured = {},
                    onObjectTapped = {},
                    onVideoRecordingStarted = {},
                    onVideoRecordingPaused = {},
                    onVideoRecorded = {},
                    onCameraStatusChanged = onCameraStatusChanged,
                    onShowMessage = onShowMessage,
                    compactControls = false,
                    resolutionLabel = preferences.cameraResolutionLabel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp)
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            if (!cameraBridge.captureStill(onPhotoCaptured)) {
                                onShowMessage("Enable camera first or pick a photo.")
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("photo_evidence_capture_btn")
                    ) {
                        Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (photoState.includeAiOverlay) "Capture AI Photo" else "Capture Clean Photo")
                    }
                    OutlinedButton(
                        onClick = {
                            galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.testTag("photo_evidence_gallery_btn")
                    ) {
                        Icon(Icons.Outlined.PhotoLibrary, contentDescription = "Pick photo from gallery", modifier = Modifier.size(18.dp))
                    }
                }
            } else {
                Image(
                    bitmap = photoState.previewBitmap.asImageBitmap(),
                    contentDescription = "Captured photo evidence preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .clip(RoundedCornerShape(16.dp))
                )

                if (photoState.isProcessing) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Detecting objects and generating AI evidence overlays…", style = MaterialTheme.typography.bodySmall)
                    }
                }

                if (photoState.capturedObjects.isNotEmpty()) {
                    Text(
                        text = "Detected Objects (${photoState.capturedObjects.size}) · Original & Annotated copies preserved on save",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (photoState.reportSummary.isNotBlank()) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                        Text(photoState.reportSummary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                    }
                }

                photoState.error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }

                OutlinedTextField(
                    value = photoState.notes,
                    onValueChange = onUpdateNotes,
                    label = { Text("Evidence Notes (optional)") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("photo_evidence_notes_input")
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onSavePhoto,
                        enabled = !photoState.isProcessing,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("photo_evidence_save_btn")
                    ) {
                        Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (photoState.savedFilePath != null) "Saved" else "Save")
                    }
                    OutlinedButton(
                        onClick = onClearPhoto,
                        modifier = Modifier.testTag("photo_evidence_retake_btn")
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Retake")
                    }
                    if (photoState.savedFilePath != null) {
                        OutlinedButton(
                            onClick = {
                                val uri = ImageStorageHelper.createShareableUri(context, photoState.savedFilePath)
                                if (uri != null) {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "image/jpeg"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "Share Photo Evidence"))
                                }
                            }
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = "Share photo")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun VideoRecordingScreen(
    videoState: VideoModuleUiState,
    liveState: LiveVisionUiState,
    preferences: VisionPreferences,
    recordedVideos: List<EvidenceEntity>,
    hasCameraPermission: Boolean,
    cameraBridge: CameraActionBridge,
    onBack: () -> Unit,
    onRequestPermission: () -> Unit,
    onToggleCameraEnabled: () -> Unit,
    onSwitchCamera: () -> Unit,
    onCameraStatusChanged: (String) -> Unit,
    onVideoStarted: () -> Unit,
    onVideoPaused: (Boolean) -> Unit,
    onVideoRecorded: (String) -> Unit,
    onImportVideoUri: (Uri) -> Unit = {},
    onAnalyzeVideo: (String) -> Unit,
    onDeleteVideo: (EvidenceEntity) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var hasAudioPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val audioPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasAudioPerm = granted
        onShowMessage(if (granted) "Microphone enabled for video recording." else "Recording video without audio track.")
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onImportVideoUri(uri)
    }
    var selectedPlaybackPath by remember(videoState.latestVideoPath) { mutableStateOf(videoState.latestVideoPath) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(title = "Video Recording & Tracking", status = liveState.serviceStatus, onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AiExecutionTelemetryBar(
                meta = videoState.executionMeta,
                processingMode = preferences.aiProcessingMode,
                resolutionLabel = preferences.cameraResolutionLabel
            )

            if (!hasAudioPerm) {
                OutlinedButton(
                    onClick = { audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Enable Microphone Audio (Optional)")
                }
            }

            EmbeddedVisionCameraPanel(
                isCameraEnabled = liveState.isCameraEnabled,
                isLiveAnalysisPaused = true,
                hasCameraPermission = hasCameraPermission,
                preferFrontCamera = liveState.preferFrontCamera,
                frameIntervalMs = preferences.frameIntervalMs,
                showReticleGrid = preferences.showReticleGrid,
                showOverlay = false,
                detectedObjects = emptyList(),
                countingZoneMode = liveState.counting.zoneMode,
                isVideoMode = true,
                isRecordingVideo = videoState.isRecording,
                isRecordingPaused = videoState.isPaused,
                recordingElapsedSec = videoState.elapsedSeconds,
                bridge = cameraBridge,
                onToggleCameraEnabled = onToggleCameraEnabled,
                onTogglePause = {},
                onSwitchCamera = onSwitchCamera,
                onRequestPermission = onRequestPermission,
                onPickFromGallery = {
                    videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                },
                onLiveFrameCaptured = {},
                onObjectTapped = {},
                onVideoRecordingStarted = onVideoStarted,
                onVideoRecordingPaused = onVideoPaused,
                onVideoRecorded = onVideoRecorded,
                onCameraStatusChanged = onCameraStatusChanged,
                onShowMessage = onShowMessage,
                compactControls = true,
                resolutionLabel = preferences.cameraResolutionLabel,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp)
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!videoState.isRecording) {
                    Button(
                        onClick = {
                            if (!cameraBridge.startVideoRecording()) {
                                onShowMessage("Enable camera permission to record video.")
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("video_start_btn")
                    ) {
                        Icon(Icons.Outlined.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Record")
                    }
                    OutlinedButton(
                        onClick = {
                            videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("video_pick_gallery_btn")
                    ) {
                        Icon(Icons.Outlined.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Pick Video")
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            if (videoState.isPaused) cameraBridge.resumeVideoRecording()
                            else cameraBridge.pauseVideoRecording()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("video_pause_resume_btn")
                    ) {
                        Icon(
                            if (videoState.isPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (videoState.isPaused) "Resume" else "Pause")
                    }
                    Button(
                        onClick = { cameraBridge.stopVideoRecording() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("video_stop_btn")
                    ) {
                        Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Stop & Save")
                    }
                }
            }

            selectedPlaybackPath?.takeIf { File(it).exists() }?.let { path ->
                Text("Video Playback Preview", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            val controller = MediaController(ctx)
                            controller.setAnchorView(this)
                            setMediaController(controller)
                            setVideoURI(Uri.fromFile(File(path)))
                        }
                    },
                    update = { view ->
                        view.setVideoURI(Uri.fromFile(File(path)))
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(14.dp))
                )

                Button(
                    onClick = { onAnalyzeVideo(path) },
                    enabled = !videoState.isAnalyzingVideo,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("video_ai_analyze_btn")
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (videoState.isAnalyzingVideo) "Analyzing Key Frames…" else "Run AI Frame Tracking & Summary")
                }
            }

            if (videoState.analysisText.isNotBlank()) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Text(videoState.analysisText, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                }
            }
            videoState.error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            Text("Recorded & Imported Videos (${recordedVideos.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            recordedVideos.forEach { item ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall)
                            Text(item.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { selectedPlaybackPath = item.filePath }) {
                                Text("Play")
                            }
                            IconButton(
                                onClick = { onDeleteVideo(item) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Delete video")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun OcrScannerScreen(
    ocrState: OcrModuleUiState,
    liveState: LiveVisionUiState,
    preferences: VisionPreferences,
    hasCameraPermission: Boolean,
    cameraBridge: CameraActionBridge,
    onBack: () -> Unit,
    onRequestPermission: () -> Unit,
    onToggleCameraEnabled: () -> Unit,
    onSwitchCamera: () -> Unit,
    onCameraStatusChanged: (String) -> Unit,
    onCaptureOcrBitmap: (Bitmap) -> Unit,
    onPickOcrUri: (Uri) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onPickOcrUri(uri)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(title = "OCR & Text Scanner", status = liveState.serviceStatus, onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AiExecutionTelemetryBar(
                meta = ocrState.executionMeta,
                processingMode = preferences.aiProcessingMode,
                resolutionLabel = preferences.cameraResolutionLabel
            )

            EmbeddedVisionCameraPanel(
                isCameraEnabled = liveState.isCameraEnabled,
                isLiveAnalysisPaused = true,
                hasCameraPermission = hasCameraPermission,
                preferFrontCamera = liveState.preferFrontCamera,
                frameIntervalMs = preferences.frameIntervalMs,
                showReticleGrid = preferences.showReticleGrid,
                showOverlay = false,
                detectedObjects = emptyList(),
                countingZoneMode = liveState.counting.zoneMode,
                isVideoMode = false,
                isRecordingVideo = false,
                isRecordingPaused = false,
                recordingElapsedSec = 0L,
                bridge = cameraBridge,
                onToggleCameraEnabled = onToggleCameraEnabled,
                onTogglePause = {},
                onSwitchCamera = onSwitchCamera,
                onRequestPermission = onRequestPermission,
                onPickFromGallery = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                onLiveFrameCaptured = {},
                onObjectTapped = {},
                onVideoRecordingStarted = {},
                onVideoRecordingPaused = {},
                onVideoRecorded = {},
                onCameraStatusChanged = onCameraStatusChanged,
                onShowMessage = onShowMessage,
                compactControls = false,
                resolutionLabel = preferences.cameraResolutionLabel,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(215.dp)
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        if (!cameraBridge.captureStill(onCaptureOcrBitmap)) {
                            liveState.latestFrameBitmap?.let(onCaptureOcrBitmap)
                                ?: onShowMessage("Enable camera or select an image from Gallery.")
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ocr_capture_btn")
                ) {
                    Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Scan Scene Text")
                }
                OutlinedButton(
                    onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ocr_pick_btn")
                ) {
                    Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Pick Image")
                }
            }

            ocrState.sourceBitmap?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "OCR source image",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
            }

            if (ocrState.isProcessing) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Extracting printed text, signs, numbers & labels…", style = MaterialTheme.typography.bodySmall)
                }
            }
            ocrState.error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            if (ocrState.extractedText.isNotBlank()) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Extracted Text", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(ocrState.extractedText, style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    clipboard.setText(AnnotatedString(ocrState.extractedText))
                                    onShowMessage("Extracted text copied to clipboard.")
                                },
                                modifier = Modifier.testTag("ocr_copy_btn")
                            ) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Copy")
                            }
                            OutlinedButton(
                                onClick = {
                                    val shareUri = ImageStorageHelper.writeReportShareFile(context, "ocr_scan", ocrState.extractedText)
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, ocrState.extractedText)
                                        if (shareUri != null) {
                                            putExtra(Intent.EXTRA_STREAM, shareUri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Export OCR Text"))
                                }
                            ) {
                                Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Export")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FileUploadScreen(
    uploadState: UploadModuleUiState,
    liveState: LiveVisionUiState,
    preferences: VisionPreferences,
    onBack: () -> Unit,
    onUploadSelected: (Uri) -> Unit
) {
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onUploadSelected(uri)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(title = "File Upload & AI Analysis", status = liveState.serviceStatus, onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AiExecutionTelemetryBar(
                meta = uploadState.executionMeta,
                processingMode = preferences.aiProcessingMode,
                resolutionLabel = preferences.cameraResolutionLabel
            )

            Button(
                onClick = { filePicker.launch(arrayOf("image/*", "video/*", "text/*")) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("upload_open_picker_btn")
            ) {
                Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Select Photo, Video, or Text Document")
            }

            if (uploadState.fileName.isNotBlank()) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Selected: ${uploadState.fileName}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text("Type: ${uploadState.fileTypeLabel}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            uploadState.previewBitmap?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Uploaded media preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
            }

            if (uploadState.documentPreviewText.isNotBlank()) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Text(
                        text = uploadState.documentPreviewText,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (uploadState.isProcessing) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Running AI media & document analysis…", style = MaterialTheme.typography.bodySmall)
                }
            }

            uploadState.error?.let {
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp)) {
                    Text(it, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                }
            }

            if (uploadState.analysisResult.isNotBlank()) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Analysis Result", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(uploadState.analysisResult, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

