package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.repository.VisionPreferences
import com.example.model.VisionMode
import com.example.ui.components.AnalysisResultPanel
import com.example.ui.components.CameraControlPillButton
import com.example.ui.components.CameraViewfinder
import com.example.ui.viewmodel.AnalysisStatus
import com.example.ui.viewmodel.ScannerUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannerScreen(
    state: ScannerUiState,
    preferences: VisionPreferences,
    onSelectMode: (VisionMode) -> Unit,
    onCustomPromptChange: (String) -> Unit,
    onCaptureBitmap: (android.graphics.Bitmap) -> Unit,
    onPickImageUri: (android.net.Uri) -> Unit,
    onRetryAnalysis: () -> Unit,
    onClearSession: () -> Unit,
    onSaveScanManually: () -> Unit,
    onSendFollowUp: (String) -> Unit,
    onToggleReticleGrid: (Boolean) -> Unit,
    onToggleAutoSave: (Boolean) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var showSettingsSheet by remember { mutableStateOf(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            onShowMessage("Camera permission denied. You can still analyze photos from Gallery.")
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onPickImageUri(uri)
        }
    }

    val launchGalleryPicker = {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    val isShowingResultOrLoading = state.status !is AnalysisStatus.Idle
    if (isShowingResultOrLoading) {
        BackHandler { onClearSession() }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (isShowingResultOrLoading) {
            ScannerAnalysisView(
                state = state,
                onBackToViewfinder = onClearSession,
                onRetry = onRetryAnalysis,
                onSaveManual = onSaveScanManually,
                onSendFollowUp = onSendFollowUp,
                onShowMessage = onShowMessage
            )
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                CameraViewfinder(
                    hasCameraPermission = hasCameraPermission,
                    showReticleGrid = preferences.showReticleGrid,
                    onRequestPermission = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                    onPickFromGallery = launchGalleryPicker,
                    onImageCaptured = onCaptureBitmap,
                    onCaptureError = onShowMessage,
                    modifier = Modifier.fillMaxSize()
                ) { canCapture, isTorchOn, hasTorch, onToggleTorch, onSwitchLens, onCaptureClick ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.72f),
                                        Color.Black.copy(alpha = 0.92f)
                                    )
                                )
                            )
                            .padding(top = 24.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AnimatedVisibility(visible = state.selectedMode == VisionMode.CUSTOM || state.activePresetTitle != null) {
                            OutlinedTextField(
                                value = state.customPrompt,
                                onValueChange = onCustomPromptChange,
                                placeholder = {
                                    Text(
                                        text = "Type a visual question before capturing…",
                                        color = Color.White.copy(alpha = 0.7f)
                                    )
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .background(
                                        Color.Black.copy(alpha = 0.55f),
                                        RoundedCornerShape(16.dp)
                                    )
                                    .testTag("custom_prompt_input")
                            )
                        }

                        ModeSelectorStrip(
                            selectedMode = state.selectedMode,
                            onSelectMode = onSelectMode,
                            darkBackdrop = true
                        )

                        // Bottom shutter dock
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilledTonalIconButton(
                                onClick = launchGalleryPicker,
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = Color.White.copy(alpha = 0.16f),
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .size(52.dp)
                                    .testTag("pick_photo_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PhotoLibrary,
                                    contentDescription = stringResource(R.string.action_pick_photo)
                                )
                            }

                            // Precision shutter trigger
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(76.dp)
                                    .clip(CircleShape)
                                    .border(3.dp, MaterialTheme.colorScheme.primary, CircleShape)
                                    .padding(6.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (canCapture) Color.White else Color.White.copy(alpha = 0.4f)
                                    )
                                    .clickable(enabled = canCapture, onClick = onCaptureClick)
                                    .testTag("capture_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AutoAwesome,
                                    contentDescription = stringResource(R.string.action_capture),
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(26.dp)
                                )
                            }

                            CameraControlPillButton(
                                isTorchOn = isTorchOn,
                                hasTorch = hasTorch,
                                onToggleTorch = onToggleTorch,
                                onSwitchLens = onSwitchLens
                            )
                        }
                    }
                }

                // Top floating brand & mode bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .align(Alignment.TopCenter),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondary)
                            )
                            Text(
                                text = state.activePresetTitle ?: "ULTRA VISION",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!hasCameraPermission) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable(onClick = launchGalleryPicker)
                                    .testTag("top_gallery_chip")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.PhotoLibrary,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Pick Photo",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }

                        FilledTonalIconButton(
                            onClick = { showSettingsSheet = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("scanner_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Tune,
                                contentDescription = stringResource(R.string.action_settings)
                            )
                        }
                    }
                }

                // If camera permission is not granted, place mode selector neatly at bottom
                if (!hasCameraPermission) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
                            .padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AnimatedVisibility(visible = state.selectedMode == VisionMode.CUSTOM || state.activePresetTitle != null) {
                            OutlinedTextField(
                                value = state.customPrompt,
                                onValueChange = onCustomPromptChange,
                                placeholder = { Text("Ask a question before picking a photo…") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                            )
                        }
                        ModeSelectorStrip(
                            selectedMode = state.selectedMode,
                            onSelectMode = onSelectMode,
                            darkBackdrop = false
                        )
                    }
                }
            }
        }
    }

    if (showSettingsSheet) {
        ModalBottomSheet(onDismissRequest = { showSettingsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Optical & Vault Settings",
                    style = MaterialTheme.typography.headlineSmall
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Optical Reticle Grid", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Show precision corner brackets and rule-of-thirds overlay",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = preferences.showReticleGrid,
                        onCheckedChange = onToggleReticleGrid,
                        modifier = Modifier.testTag("reticle_toggle")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Save to Vault", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Store every completed scan locally for offline review",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = preferences.autoSaveVault,
                        onCheckedChange = onToggleAutoSave,
                        modifier = Modifier.testTag("autosave_toggle")
                    )
                }
            }
        }
    }
}

@Composable
private fun ScannerAnalysisView(
    state: ScannerUiState,
    onBackToViewfinder: () -> Unit,
    onRetry: () -> Unit,
    onSaveManual: () -> Unit,
    onSendFollowUp: (String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBackToViewfinder,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("back_to_scanner_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back to scanner"
                    )
                }
                Text(
                    text = state.selectedMode.label,
                    style = MaterialTheme.typography.titleLarge
                )
            }

            TextButton(
                onClick = onBackToViewfinder,
                modifier = Modifier.testTag("new_scan_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.action_new_scan))
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(modifier = Modifier.widthIn(max = 680.dp)) {
                when (val status = state.status) {
                    is AnalysisStatus.Idle -> Unit
                    is AnalysisStatus.Analyzing -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            state.capturedBitmap?.let { bmp ->
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Analyzing frame",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(240.dp)
                                        .clip(RoundedCornerShape(22.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            }
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                                ),
                                shape = MaterialTheme.shapes.large,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            strokeWidth = 2.5.dp,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Text(
                                            text = if (status.streamedChars > 0) {
                                                "Synthesizing structured vision report (${status.streamedChars} chars)…"
                                            } else {
                                                "Inspecting image with Gemini Vision…"
                                            },
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                    }
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    Text(
                                        text = "Mode: ${state.selectedMode.label} · ${state.selectedMode.description}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    is AnalysisStatus.Success -> {
                        AnalysisResultPanel(
                            result = status.result,
                            mode = state.selectedMode,
                            previewBitmap = state.capturedBitmap,
                            previewImagePath = state.savedImagePath,
                            isSaved = state.isSavedToVault,
                            onSaveOrStarClick = if (state.isSavedToVault) null else onSaveManual,
                            followUpTurns = state.followUpTurns,
                            isFollowUpLoading = state.isFollowUpLoading,
                            followUpError = state.followUpError,
                            onSendFollowUp = onSendFollowUp,
                            onCopiedFeedback = onShowMessage
                        )
                    }

                    is AnalysisStatus.Error -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            state.capturedBitmap?.let { bmp ->
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Captured image",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(200.dp)
                                        .clip(RoundedCornerShape(22.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            }
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer
                                ),
                                shape = MaterialTheme.shapes.large,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ErrorOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                        Text(
                                            text = "Analysis Unavailable",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                    Text(
                                        text = status.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Button(
                                            onClick = onRetry,
                                            modifier = Modifier.testTag("retry_analysis_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Refresh,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text("Retry")
                                        }
                                        OutlinedButton(onClick = onBackToViewfinder) {
                                            Text("Cancel")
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
}

@Composable
private fun ModeSelectorStrip(
    selectedMode: VisionMode,
    onSelectMode: (VisionMode) -> Unit,
    darkBackdrop: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        VisionMode.entries.forEach { mode ->
            val selected = mode == selectedMode
            val containerColor = when {
                selected -> MaterialTheme.colorScheme.primary
                darkBackdrop -> Color.White.copy(alpha = 0.14f)
                else -> MaterialTheme.colorScheme.surfaceContainerHigh
            }
            val contentColor = when {
                selected -> MaterialTheme.colorScheme.onPrimary
                darkBackdrop -> Color.White
                else -> MaterialTheme.colorScheme.onSurface
            }

            Surface(
                color = containerColor,
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .height(40.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable { onSelectMode(mode) }
                    .testTag("mode_chip_${mode.id}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = modeIcon(mode),
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = mode.shortLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = contentColor
                    )
                }
            }
        }
    }
}

private fun modeIcon(mode: VisionMode) = when (mode) {
    VisionMode.IDENTIFY -> Icons.Outlined.AutoAwesome
    VisionMode.OCR -> Icons.Outlined.DocumentScanner
    VisionMode.INSPECT -> Icons.Outlined.Science
    VisionMode.SCENE -> Icons.Outlined.Palette
    VisionMode.CUSTOM -> Icons.AutoMirrored.Outlined.HelpOutline
}
