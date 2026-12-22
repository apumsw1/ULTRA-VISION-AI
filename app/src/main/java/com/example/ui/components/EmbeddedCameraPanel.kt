package com.example.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import android.util.Size as AndroidSize
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.ImageStorageHelper
import com.example.model.BoundingBox
import com.example.model.CountingZoneMode
import com.example.model.DetectedObject
import com.example.model.RoadDamageSeverity
import com.example.ui.viewmodel.RoadLiveOverlayBox
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

private const val TAG = "EmbeddedCameraPanel"

internal object CameraSessionOwner {
    @Volatile
    var activeToken: String? = null
}

class CameraActionBridge {
    internal var capturePhotoAction: (((Bitmap) -> Unit) -> Unit)? = null
    internal var startVideoAction: (() -> Unit)? = null
    internal var pauseVideoAction: (() -> Unit)? = null
    internal var resumeVideoAction: (() -> Unit)? = null
    internal var stopVideoAction: (() -> Unit)? = null

    fun captureStill(onBitmap: (Bitmap) -> Unit): Boolean {
        val action = capturePhotoAction ?: return false
        action(onBitmap)
        return true
    }

    fun startVideoRecording(): Boolean {
        val action = startVideoAction ?: return false
        action()
        return true
    }

    fun pauseVideoRecording() {
        pauseVideoAction?.invoke()
    }

    fun resumeVideoRecording() {
        resumeVideoAction?.invoke()
    }

    fun stopVideoRecording() {
        stopVideoAction?.invoke()
    }
}

@Composable
fun EmbeddedVisionCameraPanel(
    isCameraEnabled: Boolean,
    isLiveAnalysisPaused: Boolean,
    hasCameraPermission: Boolean,
    preferFrontCamera: Boolean,
    frameIntervalMs: Int,
    showReticleGrid: Boolean,
    showOverlay: Boolean,
    detectedObjects: List<DetectedObject>,
    countingZoneMode: CountingZoneMode,
    isVideoMode: Boolean,
    isRecordingVideo: Boolean,
    isRecordingPaused: Boolean,
    recordingElapsedSec: Long,
    bridge: CameraActionBridge,
    onToggleCameraEnabled: () -> Unit,
    onTogglePause: () -> Unit,
    onSwitchCamera: () -> Unit,
    onRequestPermission: () -> Unit,
    onPickFromGallery: () -> Unit,
    onLiveFrameCaptured: (Bitmap) -> Unit,
    onObjectTapped: (DetectedObject) -> Unit,
    onVideoRecordingStarted: () -> Unit,
    onVideoRecordingPaused: (Boolean) -> Unit,
    onVideoRecorded: (String) -> Unit,
    onCameraStatusChanged: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    compactControls: Boolean = true,
    resolutionLabel: String = "HD (720p)",
    roadOverlayBoxes: List<RoadLiveOverlayBox> = emptyList()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val panelToken = remember { UUID.randomUUID().toString() }

    val currentPaused by rememberUpdatedState(isLiveAnalysisPaused)
    val currentIntervalMs by rememberUpdatedState(frameIntervalMs)
    val currentVideoMode by rememberUpdatedState(isVideoMode)
    val currentOnLiveFrame by rememberUpdatedState(onLiveFrameCaptured)
    val currentOnVideoRecorded by rememberUpdatedState(onVideoRecorded)
    val currentOnVideoStarted by rememberUpdatedState(onVideoRecordingStarted)
    val currentOnVideoPaused by rememberUpdatedState(onVideoRecordingPaused)
    val currentOnShowMessage by rememberUpdatedState(onShowMessage)

    var lastSampleTimestamp by remember { mutableLongStateOf(0L) }
    var isTorchOn by remember { mutableStateOf(false) }
    var cameraAvailable by remember { mutableStateOf(true) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var currentRecordingFile by remember { mutableStateOf<File?>(null) }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { activeRecording?.stop() }
            if (CameraSessionOwner.activeToken == panelToken) {
                runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
                CameraSessionOwner.activeToken = null
            }
            analysisExecutor.shutdown()
        }
    }

    LaunchedEffect(
        isCameraEnabled,
        hasCameraPermission,
        preferFrontCamera,
        isVideoMode,
        resolutionLabel
    ) {
        if (!isCameraEnabled) {
            if (CameraSessionOwner.activeToken == panelToken) {
                runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
                CameraSessionOwner.activeToken = null
            }
            boundCamera = null
            imageCapture = null
            videoCapture = null
            onCameraStatusChanged("Camera OFF")
            return@LaunchedEffect
        }
        if (!hasCameraPermission) {
            onCameraStatusChanged("Permission Required")
            return@LaunchedEffect
        }

        try {
            val provider = getCameraProviderSuspend(context)
            val backAvailable = provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
            val frontAvailable = provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
            if (!backAvailable && !frontAvailable) {
                cameraAvailable = false
                onCameraStatusChanged("No Camera Sensor")
                return@LaunchedEffect
            }

            val resolvedFacing = when {
                preferFrontCamera && frontAvailable -> CameraSelector.LENS_FACING_FRONT
                !preferFrontCamera && backAvailable -> CameraSelector.LENS_FACING_BACK
                backAvailable -> CameraSelector.LENS_FACING_BACK
                else -> CameraSelector.LENS_FACING_FRONT
            }
            val targetSize = if (resolutionLabel.contains("1080")) {
                AndroidSize(1920, 1080)
            } else {
                AndroidSize(1280, 720)
            }
            val resSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        targetSize,
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                    )
                )
                .build()

            val selector = CameraSelector.Builder().requireLensFacing(resolvedFacing).build()
            val preview = Preview.Builder()
                .setResolutionSelector(resSelector)
                .build()
                .also {
                    it.surfaceProvider = previewView.surfaceProvider
                }

            CameraSessionOwner.activeToken = panelToken
            provider.unbindAll()
            if (currentVideoMode) {
                val quality = if (resolutionLabel.contains("1080")) Quality.FHD else Quality.HD
                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(quality))
                    .build()
                val vCapture = VideoCapture.withOutput(recorder)
                val camera = provider.bindToLifecycle(lifecycleOwner, selector, preview, vCapture)
                boundCamera = camera
                videoCapture = vCapture
                imageCapture = null
                cameraAvailable = true
                onCameraStatusChanged(
                    if (resolvedFacing == CameraSelector.LENS_FACING_FRONT) "Video Front Ready" else "Video Back Ready"
                )
            } else {
                val iCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setResolutionSelector(resSelector)
                    .build()
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setResolutionSelector(resSelector)
                    .build()
                    .apply {
                        setAnalyzer(analysisExecutor) { image ->
                            try {
                                val now = System.currentTimeMillis()
                                if (!currentPaused && !currentVideoMode &&
                                    now - lastSampleTimestamp >= currentIntervalMs
                                ) {
                                    lastSampleTimestamp = now
                                    val bmp = imageProxyToScaledBitmap(image)
                                    currentOnLiveFrame(bmp)
                                }
                            } catch (e: Exception) {
                                Log.w(TAG, "Frame sampling error: ${e.message}")
                            } finally {
                                image.close()
                            }
                        }
                    }

                val camera = provider.bindToLifecycle(lifecycleOwner, selector, preview, iCapture, analysis)
                boundCamera = camera
                imageCapture = iCapture
                videoCapture = null
                cameraAvailable = true
                isTorchOn = false
                val lensLabel = if (resolvedFacing == CameraSelector.LENS_FACING_FRONT) "Front" else "Back"
                onCameraStatusChanged(if (currentPaused) "$lensLabel · Paused" else "$lensLabel · Active")
            }
        } catch (e: Exception) {
            Log.e(TAG, "CameraX bind error", e)
            cameraAvailable = false
            onCameraStatusChanged("Camera Unavailable")
        }
    }

    // Wire actions into CameraActionBridge
    DisposableEffect(imageCapture, videoCapture, activeRecording) {
        bridge.capturePhotoAction = { onBitmap ->
            val cap = imageCapture
            if (cap == null) {
                currentOnShowMessage("Camera capture is not ready.")
            } else {
                cap.takePicture(
                    ContextCompat.getMainExecutor(context),
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            try {
                                val bmp = imageProxyToUprightBitmap(image)
                                onBitmap(bmp)
                            } catch (e: Exception) {
                                currentOnShowMessage(e.localizedMessage ?: "Capture decode failed")
                            } finally {
                                image.close()
                            }
                        }

                        override fun onError(exception: ImageCaptureException) {
                            currentOnShowMessage(exception.localizedMessage ?: "Capture failed")
                        }
                    }
                )
            }
        }

        bridge.startVideoAction = {
            val vCap = videoCapture
            if (vCap == null) {
                currentOnShowMessage("Video recorder is initializing.")
            } else if (activeRecording == null) {
                val outFile = ImageStorageHelper.createVideoFile(context)
                currentRecordingFile = outFile
                val outputOptions = FileOutputOptions.Builder(outFile).build()
                val hasAudioPerm = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                val pending = vCap.output.prepareRecording(context, outputOptions).let { rec ->
                    if (hasAudioPerm) rec.withAudioEnabled() else rec
                }
                activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
                    when (event) {
                        is VideoRecordEvent.Start -> currentOnVideoStarted()
                        is VideoRecordEvent.Pause -> currentOnVideoPaused(true)
                        is VideoRecordEvent.Resume -> currentOnVideoPaused(false)
                        is VideoRecordEvent.Finalize -> {
                            activeRecording = null
                            if (!event.hasError()) {
                                val path = currentRecordingFile?.absolutePath
                                if (path != null) currentOnVideoRecorded(path)
                            } else {
                                currentRecordingFile?.delete()
                                currentOnShowMessage("Video recording error (${event.error}).")
                            }
                        }
                    }
                }
            }
        }

        bridge.pauseVideoAction = { activeRecording?.pause() }
        bridge.resumeVideoAction = { activeRecording?.resume() }
        bridge.stopVideoAction = { activeRecording?.stop() }

        onDispose {
            bridge.capturePhotoAction = null
            bridge.startVideoAction = null
            bridge.pauseVideoAction = null
            bridge.resumeVideoAction = null
            bridge.stopVideoAction = null
        }
    }

    val textMeasurer = rememberTextMeasurer()

    Surface(
        modifier = modifier.clip(RoundedCornerShape(18.dp)),
        color = Color(0xFF0A101E),
        shape = RoundedCornerShape(18.dp)
    ) {
        if (!isCameraEnabled) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.VideocamOff,
                        contentDescription = "Camera off",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = "Camera OFF",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onToggleCameraEnabled,
                            modifier = Modifier.testTag("camera_turn_on_btn")
                        ) {
                            Text("Turn ON")
                        }
                        OutlinedButton(
                            onClick = onPickFromGallery,
                            modifier = Modifier.testTag("camera_off_upload_btn")
                        ) {
                            Text("Upload")
                        }
                    }
                }
            }
        } else if (!hasCameraPermission) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PhotoCamera,
                        contentDescription = "Camera permission needed",
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Camera Permission Needed",
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onRequestPermission,
                            modifier = Modifier.testTag("grant_camera_btn")
                        ) {
                            Text("Allow")
                        }
                        OutlinedButton(
                            onClick = onPickFromGallery,
                            modifier = Modifier.testTag("permission_upload_btn")
                        ) {
                            Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Upload")
                        }
                    }
                }
            }
        } else if (!cameraAvailable) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "No Active Camera Sensor",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Button(
                        onClick = onPickFromGallery,
                        modifier = Modifier.testTag("no_sensor_upload_btn")
                    ) {
                        Text("Analyze Photo")
                    }
                }
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize()
                )

                // Interactive Detection Overlay + Zones + Reticle + Road Damage
                DetectionBoxesCanvas(
                    objects = if (showOverlay) detectedObjects else emptyList(),
                    roadBoxes = if (showOverlay) roadOverlayBoxes else emptyList(),
                    isFrontCamera = preferFrontCamera,
                    showReticleGrid = showReticleGrid,
                    countingZoneMode = countingZoneMode,
                    textMeasurer = textMeasurer,
                    onObjectTapped = onObjectTapped,
                    modifier = Modifier.fillMaxSize()
                )

                // Live / REC status pill (top-left)
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isRecordingVideo && !isRecordingPaused -> Color(0xFFEF4444)
                                        isLiveAnalysisPaused -> Color(0xFFFBBF24)
                                        else -> Color(0xFF34D399)
                                    }
                                )
                        )
                        Text(
                            text = when {
                                isRecordingVideo && isRecordingPaused -> "REC PAUSED"
                                isRecordingVideo -> "REC ${formatElapsed(recordingElapsedSec)}"
                                isLiveAnalysisPaused -> "PAUSED"
                                else -> "LIVE"
                            },
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // Compact camera controls overlay with 48.dp touch targets and 34.dp visual pills
                val hasTorch = boundCamera?.cameraInfo?.hasFlashUnit() == true
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    if (!compactControls && hasTorch) {
                        IconButton(
                            onClick = {
                                val cam = boundCamera ?: return@IconButton
                                if (cam.cameraInfo.hasFlashUnit()) {
                                    val next = !isTorchOn
                                    cam.cameraControl.enableTorch(next)
                                    isTorchOn = next
                                }
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("embedded_torch_btn")
                        ) {
                            Surface(
                                color = Color.Black.copy(alpha = 0.62f),
                                shape = CircleShape,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isTorchOn) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff,
                                        contentDescription = "Toggle torch",
                                        tint = if (isTorchOn) Color(0xFFFBBF24) else Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (!isVideoMode) {
                        IconButton(
                            onClick = onTogglePause,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("embedded_pause_btn")
                        ) {
                            Surface(
                                color = Color.Black.copy(alpha = 0.62f),
                                shape = CircleShape,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isLiveAnalysisPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                                        contentDescription = if (isLiveAnalysisPaused) "Resume detection" else "Pause detection",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    IconButton(
                        onClick = onSwitchCamera,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("embedded_switch_btn")
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.62f),
                            shape = CircleShape,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Cameraswitch,
                                    contentDescription = "Switch front or back camera",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = onToggleCameraEnabled,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("embedded_power_btn")
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.62f),
                            shape = CircleShape,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.VideocamOff,
                                    contentDescription = "Turn camera off",
                                    tint = Color(0xFFFCA5A5),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetectionBoxesCanvas(
    objects: List<DetectedObject>,
    roadBoxes: List<RoadLiveOverlayBox>,
    isFrontCamera: Boolean,
    showReticleGrid: Boolean,
    countingZoneMode: CountingZoneMode,
    textMeasurer: TextMeasurer,
    onObjectTapped: (DetectedObject) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentObjects by rememberUpdatedState(objects)
    val currentRoadBoxes by rememberUpdatedState(roadBoxes)
    val currentFront by rememberUpdatedState(isFrontCamera)
    val labelStyle = remember {
        TextStyle(
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }

    Canvas(
        modifier = modifier.pointerInput(Unit) {
            detectTapGestures { tap ->
                if (size.width <= 0 || size.height <= 0) return@detectTapGestures
                val nx = tap.x / size.width
                val ny = tap.y / size.height
                val tapped = currentObjects.firstOrNull { obj ->
                    val box = mirrorIfFront(obj.box, currentFront)
                    val margin = 0.04f
                    nx in (box.left - margin)..(box.right + margin) &&
                        ny in (box.top - margin)..(box.bottom + margin)
                }
                if (tapped != null) {
                    onObjectTapped(tapped)
                }
            }
        }
    ) {
        val w = size.width
        val h = size.height

        if (showReticleGrid) {
            val reticlePaintColor = Color.White.copy(alpha = 0.16f)
            drawLine(reticlePaintColor, Offset(w / 3f, 0f), Offset(w / 3f, h), 1.dp.toPx())
            drawLine(reticlePaintColor, Offset(2f * w / 3f, 0f), Offset(2f * w / 3f, h), 1.dp.toPx())
            drawLine(reticlePaintColor, Offset(0f, h / 3f), Offset(w, h / 3f), 1.dp.toPx())
            drawLine(reticlePaintColor, Offset(0f, 2f * h / 3f), Offset(w, 2f * h / 3f), 1.dp.toPx())
        }

        when (countingZoneMode) {
            CountingZoneMode.CENTER_ZONE -> {
                drawRoundRect(
                    color = Color(0xFF38BDF8).copy(alpha = 0.7f),
                    topLeft = Offset(w * 0.2f, h * 0.2f),
                    size = Size(w * 0.6f, h * 0.6f),
                    cornerRadius = CornerRadius(12f, 12f),
                    style = Stroke(
                        width = 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))
                    )
                )
            }
            CountingZoneMode.VIRTUAL_LINE -> {
                drawLine(
                    color = Color(0xFFFBBF24).copy(alpha = 0.85f),
                    start = Offset(0f, h * 0.5f),
                    end = Offset(w, h * 0.5f),
                    strokeWidth = 2.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 10f))
                )
            }
            CountingZoneMode.FULL_FRAME -> Unit
        }

        currentObjects.forEach { obj ->
            val box = mirrorIfFront(obj.box, currentFront)
            val color = categoryColor(obj.category)
            val left = (box.left * w).coerceIn(0f, w)
            val top = (box.top * h).coerceIn(0f, h)
            val boxW = (box.width * w).coerceAtLeast(18f).coerceAtMost(w - left)
            val boxH = (box.height * h).coerceAtLeast(18f).coerceAtMost(h - top)

            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(boxW, boxH),
                cornerRadius = CornerRadius(10f, 10f),
                style = Stroke(width = 2.2.dp.toPx())
            )

            // Draw trajectory tail + directional arrowhead if moving
            if (obj.trajectory.size >= 2) {
                for (i in 1 until obj.trajectory.size) {
                    val prev = obj.trajectory[i - 1]
                    val curr = obj.trajectory[i]
                    val px = if (currentFront) (1f - prev.x) * w else prev.x * w
                    val cx = if (currentFront) (1f - curr.x) * w else curr.x * w
                    drawLine(
                        color = color.copy(alpha = 0.78f),
                        start = Offset(px, prev.y * h),
                        end = Offset(cx, curr.y * h),
                        strokeWidth = 2.dp.toPx()
                    )
                }
                val last = obj.trajectory.last()
                val prev = obj.trajectory[obj.trajectory.lastIndex - 1]
                val lx = (if (currentFront) (1f - last.x) else last.x) * w
                val ly = last.y * h
                val px = (if (currentFront) (1f - prev.x) else prev.x) * w
                val py = prev.y * h
                val dx = lx - px
                val dy = ly - py
                if (dx * dx + dy * dy > 16f) {
                    val angle = atan2(dy.toDouble(), dx.toDouble())
                    val headLen = 10.dp.toPx()
                    val a1 = angle + Math.toRadians(150.0)
                    val a2 = angle - Math.toRadians(150.0)
                    drawLine(
                        color = color,
                        start = Offset(lx, ly),
                        end = Offset((lx + headLen * cos(a1)).toFloat(), (ly + headLen * sin(a1)).toFloat()),
                        strokeWidth = 2.2.dp.toPx()
                    )
                    drawLine(
                        color = color,
                        start = Offset(lx, ly),
                        end = Offset((lx + headLen * cos(a2)).toFloat(), (ly + headLen * sin(a2)).toFloat()),
                        strokeWidth = 2.2.dp.toPx()
                    )
                }
            }

            val speedTag = if (obj.estimatedSpeedMps != null && obj.isCalibratedEstimate) {
                " · ${"%.1f".format(obj.estimatedSpeedMps)}m/s"
            } else ""
            val labelText = "${obj.label} ${(obj.confidence * 100).toInt()}% · ${obj.trackingId}$speedTag"
            val measured = textMeasurer.measure(labelText, style = labelStyle)
            val tagW = measured.size.width + 12f
            val tagH = measured.size.height + 8f
            val tagY = (top - tagH).coerceAtLeast(2f)
            val tagX = left.coerceAtMost((w - tagW).coerceAtLeast(0f))

            drawRoundRect(
                color = color.copy(alpha = 0.88f),
                topLeft = Offset(tagX, tagY),
                size = Size(tagW, tagH),
                cornerRadius = CornerRadius(6f, 6f)
            )
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(tagX + 6f, tagY + 4f)
            )
        }

        // Draw Road Scan AI boxes when active
        currentRoadBoxes.forEach { rb ->
            val box = mirrorIfFront(rb.box, currentFront)
            val roadColor = when (rb.severity) {
                RoadDamageSeverity.CRITICAL -> Color(0xFFEF4444)
                RoadDamageSeverity.HIGH -> Color(0xFFF97316)
                RoadDamageSeverity.MEDIUM -> Color(0xFFFBBF24)
                RoadDamageSeverity.LOW -> Color(0xFF38BDF8)
            }
            val left = (box.left * w).coerceIn(0f, w)
            val top = (box.top * h).coerceIn(0f, h)
            val boxW = (box.width * w).coerceAtLeast(22f).coerceAtMost(w - left)
            val boxH = (box.height * h).coerceAtLeast(22f).coerceAtMost(h - top)

            drawRoundRect(
                color = roadColor,
                topLeft = Offset(left, top),
                size = Size(boxW, boxH),
                cornerRadius = CornerRadius(8f, 8f),
                style = Stroke(
                    width = 2.6.dp.toPx(),
                    pathEffect = if (rb.isUncertain) PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) else null
                )
            )

            val uncertainPrefix = if (rb.isUncertain) "? " else ""
            val tag = "$uncertainPrefix${rb.label} ${(rb.confidence * 100).toInt()}% [${rb.severity.name}]"
            val measured = textMeasurer.measure(tag, style = labelStyle)
            val tagW = measured.size.width + 12f
            val tagH = measured.size.height + 8f
            val tagY = (top - tagH).coerceAtLeast(2f)
            val tagX = left.coerceAtMost((w - tagW).coerceAtLeast(0f))

            drawRoundRect(
                color = roadColor.copy(alpha = 0.92f),
                topLeft = Offset(tagX, tagY),
                size = Size(tagW, tagH),
                cornerRadius = CornerRadius(6f, 6f)
            )
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(tagX + 6f, tagY + 4f)
            )
        }
    }
}

private fun mirrorIfFront(box: BoundingBox, isFront: Boolean): BoundingBox =
    if (!isFront) box else box.copy(left = 1f - box.right, right = 1f - box.left)

private fun formatElapsed(sec: Long): String {
    val m = sec / 60
    val s = sec % 60
    return "%02d:%02d".format(m, s)
}

private suspend fun getCameraProviderSuspend(context: Context): ProcessCameraProvider =
    suspendCancellableCoroutine { cont ->
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            {
                runCatching { future.get() }
                    .onSuccess { if (cont.isActive) cont.resume(it) }
                    .onFailure { if (cont.isActive) cont.cancel(it) }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

private fun imageProxyToUprightBitmap(image: ImageProxy): Bitmap {
    val raw = image.toBitmap()
    val rotation = image.imageInfo.rotationDegrees
    if (rotation == 0) return raw
    val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
    val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
    if (rotated != raw) raw.recycle()
    return rotated
}

private fun imageProxyToScaledBitmap(image: ImageProxy): Bitmap {
    val upright = imageProxyToUprightBitmap(image)
    val scaled = ImageStorageHelper.scaleForLiveInference(upright)
    if (scaled != upright) upright.recycle()
    return scaled
}
