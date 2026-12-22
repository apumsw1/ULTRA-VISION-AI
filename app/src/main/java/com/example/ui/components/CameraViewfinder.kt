package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import android.util.Size as AndroidSize
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.UUID
import kotlin.coroutines.resume

private const val TAG = "CameraViewfinder"

@Composable
fun CameraViewfinder(
    hasCameraPermission: Boolean,
    showReticleGrid: Boolean,
    onRequestPermission: () -> Unit,
    onPickFromGallery: () -> Unit,
    onImageCaptured: (Bitmap) -> Unit,
    onCaptureError: (String) -> Unit,
    modifier: Modifier = Modifier,
    resolutionLabel: String = "HD (720p)",
    captureDockOverlay: @Composable (
        canCapture: Boolean,
        isTorchOn: Boolean,
        hasTorch: Boolean,
        onToggleTorch: () -> Unit,
        onSwitchLens: () -> Unit,
        onCaptureClick: () -> Unit
    ) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val panelToken = remember { UUID.randomUUID().toString() }

    if (!hasCameraPermission) {
        CameraPermissionFallback(
            onRequestPermission = onRequestPermission,
            onPickFromGallery = onPickFromGallery,
            modifier = modifier
        )
        return
    }

    var lensFacing by remember { mutableStateOf(CameraSelector.LENS_FACING_BACK) }
    var isTorchOn by remember { mutableStateOf(false) }
    var cameraAvailable by remember { mutableStateOf(true) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    LaunchedEffect(lensFacing, hasCameraPermission, resolutionLabel) {
        try {
            val provider = getCameraProvider(context)
            val backAvailable = provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
            val frontAvailable = provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)

            if (!backAvailable && !frontAvailable) {
                cameraAvailable = false
                return@LaunchedEffect
            }

            val resolvedFacing = when {
                lensFacing == CameraSelector.LENS_FACING_BACK && backAvailable -> CameraSelector.LENS_FACING_BACK
                lensFacing == CameraSelector.LENS_FACING_FRONT && frontAvailable -> CameraSelector.LENS_FACING_FRONT
                backAvailable -> CameraSelector.LENS_FACING_BACK
                else -> CameraSelector.LENS_FACING_FRONT
            }
            if (resolvedFacing != lensFacing) {
                lensFacing = resolvedFacing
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

            val selector = CameraSelector.Builder()
                .requireLensFacing(resolvedFacing)
                .build()

            val preview = Preview.Builder()
                .setResolutionSelector(resSelector)
                .build()
                .also {
                    it.surfaceProvider = previewView.surfaceProvider
                }

            val capture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setResolutionSelector(resSelector)
                .build()

            CameraSessionOwner.activeToken = panelToken
            provider.unbindAll()
            val camera = provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
            boundCamera = camera
            imageCapture = capture
            cameraAvailable = true
            isTorchOn = false
        } catch (e: Exception) {
            Log.e(TAG, "Failed to bind CameraX use cases", e)
            cameraAvailable = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (CameraSessionOwner.activeToken == panelToken) {
                runCatching {
                    ProcessCameraProvider.getInstance(context).get().unbindAll()
                }
                CameraSessionOwner.activeToken = null
            }
        }
    }

    if (!cameraAvailable) {
        CameraUnavailableFallback(
            onPickFromGallery = onPickFromGallery,
            modifier = modifier
        )
        return
    }

    val hasTorch = boundCamera?.cameraInfo?.hasFlashUnit() == true
    val reticleColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )

        // Precision optical reticle overlay
        if (showReticleGrid) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val frameSize = minOf(w, h) * 0.72f
                val left = (w - frameSize) / 2f
                val top = (h - frameSize) / 2f - h * 0.04f
                val right = left + frameSize
                val bottom = top + frameSize
                val cornerLen = frameSize * 0.14f
                val stroke = 2.5.dp.toPx()

                // Subtle rule-of-thirds grid
                val gridColor = Color.White.copy(alpha = 0.12f)
                val gridStroke = 1.dp.toPx()
                drawLine(gridColor, Offset(w / 3f, 0f), Offset(w / 3f, h), gridStroke)
                drawLine(gridColor, Offset(2f * w / 3f, 0f), Offset(2f * w / 3f, h), gridStroke)
                drawLine(gridColor, Offset(0f, h / 3f), Offset(w, h / 3f), gridStroke)
                drawLine(gridColor, Offset(0f, 2f * h / 3f), Offset(w, 2f * h / 3f), gridStroke)

                // Corner brackets
                val bracketColor = reticleColor.copy(alpha = 0.9f)
                // Top-left
                drawLine(bracketColor, Offset(left, top), Offset(left + cornerLen, top), stroke, StrokeCap.Round)
                drawLine(bracketColor, Offset(left, top), Offset(left, top + cornerLen), stroke, StrokeCap.Round)
                // Top-right
                drawLine(bracketColor, Offset(right, top), Offset(right - cornerLen, top), stroke, StrokeCap.Round)
                drawLine(bracketColor, Offset(right, top), Offset(right, top + cornerLen), stroke, StrokeCap.Round)
                // Bottom-left
                drawLine(bracketColor, Offset(left, bottom), Offset(left + cornerLen, bottom), stroke, StrokeCap.Round)
                drawLine(bracketColor, Offset(left, bottom), Offset(left, bottom - cornerLen), stroke, StrokeCap.Round)
                // Bottom-right
                drawLine(bracketColor, Offset(right, bottom), Offset(right - cornerLen, bottom), stroke, StrokeCap.Round)
                drawLine(bracketColor, Offset(right, bottom), Offset(right, bottom - cornerLen), stroke, StrokeCap.Round)

                // Center optical crosshair
                val cx = (left + right) / 2f
                val cy = (top + bottom) / 2f
                val cross = 10.dp.toPx()
                drawLine(bracketColor.copy(alpha = 0.55f), Offset(cx - cross, cy), Offset(cx + cross, cy), 1.5.dp.toPx())
                drawLine(bracketColor.copy(alpha = 0.55f), Offset(cx, cy - cross), Offset(cx, cy + cross), 1.5.dp.toPx())
            }
        }

        // Top subtle gradient scrim for controls legibility
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(100.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)
                    )
                )
        )

        // Bottom dock overlay supplied by ScannerScreen
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
        ) {
            captureDockOverlay(
                imageCapture != null,
                isTorchOn,
                hasTorch,
                {
                    val cam = boundCamera ?: return@captureDockOverlay
                    if (cam.cameraInfo.hasFlashUnit()) {
                        val next = !isTorchOn
                        cam.cameraControl.enableTorch(next)
                        isTorchOn = next
                    }
                },
                {
                    lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                        CameraSelector.LENS_FACING_FRONT
                    } else {
                        CameraSelector.LENS_FACING_BACK
                    }
                },
                {
                    val capture = imageCapture ?: return@captureDockOverlay
                    val executor = ContextCompat.getMainExecutor(context)
                    capture.takePicture(
                        executor,
                        object : ImageCapture.OnImageCapturedCallback() {
                            override fun onCaptureSuccess(image: ImageProxy) {
                                try {
                                    val bitmap = imageProxyToUprightBitmap(image)
                                    onImageCaptured(bitmap)
                                } catch (e: Exception) {
                                    Log.e(TAG, "Failed to process captured frame", e)
                                    onCaptureError(e.localizedMessage ?: "Failed to process captured frame.")
                                } finally {
                                    image.close()
                                }
                            }

                            override fun onError(exception: ImageCaptureException) {
                                Log.e(TAG, "Image capture failed", exception)
                                onCaptureError(exception.localizedMessage ?: "Camera capture failed.")
                            }
                        }
                    )
                }
            )
        }
    }
}

@Composable
private fun CameraPermissionFallback(
    onRequestPermission: () -> Unit,
    onPickFromGallery: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(24.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_vision_hero),
                    contentDescription = "Ultra Vision optical prism",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f))
                            )
                        )
                )
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f),
                    shape = CircleShape,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(64.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.PhotoCamera,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
            }

            Text(
                text = stringResource(R.string.camera_permission_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.camera_permission_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("enable_camera_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PhotoCamera,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.action_enable_camera))
                }
                OutlinedButton(
                    onClick = onPickFromGallery,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("fallback_gallery_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.action_pick_photo))
                }
            }
        }
    }
}

@Composable
private fun CameraUnavailableFallback(
    onPickFromGallery: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_vision_hero),
                contentDescription = "Ultra Vision optical artwork",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .clip(RoundedCornerShape(24.dp)),
                contentScale = ContentScale.Crop
            )
            Text(
                text = "Import Any Photo to Analyze",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )
            Text(
                text = "No active camera sensor was detected on this device. Select an image from your gallery to run Ultra Vision AI.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onPickFromGallery,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .height(52.dp)
                    .testTag("unavailable_gallery_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.PhotoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Select Photo from Gallery")
            }
        }
    }
}

@Composable
fun CameraControlPillButton(
    isTorchOn: Boolean,
    hasTorch: Boolean,
    onToggleTorch: () -> Unit,
    onSwitchLens: () -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (hasTorch) {
            FilledTonalIconButton(
                onClick = onToggleTorch,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = Color.Black.copy(alpha = 0.55f),
                    contentColor = if (isTorchOn) MaterialTheme.colorScheme.tertiary else Color.White
                ),
                modifier = Modifier
                    .size(48.dp)
                    .testTag("torch_button")
            ) {
                Icon(
                    imageVector = if (isTorchOn) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff,
                    contentDescription = if (isTorchOn) "Turn flash off" else "Turn flash on"
                )
            }
        }
        FilledTonalIconButton(
            onClick = onSwitchLens,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = Color.Black.copy(alpha = 0.55f),
                contentColor = Color.White
            ),
            modifier = Modifier
                .size(48.dp)
                .testTag("switch_camera_button")
        ) {
            Icon(
                imageVector = Icons.Outlined.Cameraswitch,
                contentDescription = "Switch camera lens"
            )
        }
    }
}

private suspend fun getCameraProvider(context: Context): ProcessCameraProvider =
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
