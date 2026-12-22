package com.example.ui.viewmodel

import android.graphics.Bitmap
import com.example.ai.offline.OfflineCapabilityStatus
import com.example.data.local.RoadTripEntity
import com.example.engine.Spatial3DObject
import com.example.model.AiExecutionMetadata
import com.example.model.BoundingBox
import com.example.model.CalibrationProfile
import com.example.model.ChatTurn
import com.example.model.CountingSnapshot
import com.example.model.DetectedFaceInfo
import com.example.model.DetectedObject
import com.example.model.GpsReading
import com.example.model.GpsTrackingStatus
import com.example.model.OnlineMatchResult
import com.example.model.OnlineServiceStatus
import com.example.model.PlantDetailInfo
import com.example.model.ProcessingTask
import com.example.model.RoadDamageSeverity
import com.example.model.SceneUnderstandingSnapshot
import com.example.model.VisionAnalysisResult
import com.example.model.VisionMode

sealed interface AnalysisStatus {
    data object Idle : AnalysisStatus
    data class Analyzing(val streamedChars: Int = 0) : AnalysisStatus
    data class Success(val result: VisionAnalysisResult) : AnalysisStatus
    data class Error(val message: String) : AnalysisStatus
}

data class ScannerUiState(
    val selectedMode: VisionMode = VisionMode.IDENTIFY,
    val customPrompt: String = "",
    val activePresetTitle: String? = null,
    val capturedBitmap: Bitmap? = null,
    val savedImagePath: String? = null,
    val savedRecordId: Long? = null,
    val isSavedToVault: Boolean = false,
    val status: AnalysisStatus = AnalysisStatus.Idle,
    val followUpTurns: List<ChatTurn> = emptyList(),
    val isFollowUpLoading: Boolean = false,
    val followUpError: String? = null,
    val executionMeta: AiExecutionMetadata = AiExecutionMetadata()
)

sealed interface CompareStatus {
    data object Idle : CompareStatus
    data object Loading : CompareStatus
    data class Streaming(val text: String) : CompareStatus
    data class Success(val text: String) : CompareStatus
    data class Error(val message: String) : CompareStatus
}

data class CompareUiState(
    val firstBitmap: Bitmap? = null,
    val secondBitmap: Bitmap? = null,
    val prompt: String = "",
    val status: CompareStatus = CompareStatus.Idle
)

data class DetailChatState(
    val turns: List<ChatTurn> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

data class LiveVisionUiState(
    val isOnline: Boolean = true,
    val serviceStatus: OnlineServiceStatus = OnlineServiceStatus.ONLINE,
    val executionMeta: AiExecutionMetadata = AiExecutionMetadata(),
    val offlineCapabilities: OfflineCapabilityStatus? = null,
    val cameraStatusLabel: String = "Standby",
    val isCameraEnabled: Boolean = true,
    val isLivePaused: Boolean = false,
    val preferFrontCamera: Boolean = false,
    val latestFrameBitmap: Bitmap? = null,
    val detectedObjects: List<DetectedObject> = emptyList(),
    val detectedFaces: List<DetectedFaceInfo> = emptyList(),
    val spatial3DObjects: List<Spatial3DObject> = emptyList(),
    val scene: SceneUnderstandingSnapshot = SceneUnderstandingSnapshot(),
    val counting: CountingSnapshot = CountingSnapshot(),
    val calibration: CalibrationProfile = CalibrationProfile(),
    val selectedObject: DetectedObject? = null,
    val selectedObjectCrop: Bitmap? = null,
    val selectedPlantDetail: PlantDetailInfo? = null,
    val selectedOnlineMatches: List<OnlineMatchResult> = emptyList(),
    val isLoadingPlantDetail: Boolean = false,
    val isLoadingMatches: Boolean = false,
    val lastError: String? = null,
    val activeFocusHint: String = ""
)

data class RoadLiveOverlayBox(
    val detectionId: String,
    val label: String,
    val severity: RoadDamageSeverity,
    val confidence: Float,
    val box: BoundingBox,
    val isMajorHazard: Boolean,
    val isUncertain: Boolean
)

data class RoadScanUiState(
    val isRoadScanEnabled: Boolean = false,
    val isTripActive: Boolean = false,
    val isTripPaused: Boolean = false,
    val activeTrip: RoadTripEntity? = null,
    val gpsStatus: GpsTrackingStatus = GpsTrackingStatus.GPS_INACTIVE,
    val latestGps: GpsReading? = null,
    val routePoints: List<GpsReading> = emptyList(),
    val liveRoadBoxes: List<RoadLiveOverlayBox> = emptyList(),
    val liveRoadCondition: String = "Road Scan Inactive",
    val isAnalyzingFrame: Boolean = false,
    val tripDistanceKm: Double = 0.0,
    val tripMajorCount: Int = 0,
    val tripMinorCount: Int = 0,
    val tripEstimatedCost: Double = 0.0,
    val currencySymbol: String = "₹",
    val lastSavedPinMessage: String? = null,
    val lastError: String? = null,
    val isSyncingOffline: Boolean = false,
    val lastCompiledPdfPath: String? = null,
    val complaintStatusBanner: String? = null
)

data class ImageMatchingUiState(
    val queryText: String = "",
    val targetBitmap: Bitmap? = null,
    val isLoading: Boolean = false,
    val aiIdentificationNote: String = "",
    val matches: List<OnlineMatchResult> = emptyList(),
    val error: String? = null
)

data class SceneVqaUiState(
    val questionInput: String = "",
    val answerText: String = "",
    val isAsking: Boolean = false,
    val error: String? = null
)

data class PhotoEvidenceUiState(
    val includeAiOverlay: Boolean = true,
    val originalBitmap: Bitmap? = null,
    val previewBitmap: Bitmap? = null,
    val capturedObjects: List<DetectedObject> = emptyList(),
    val reportSummary: String = "",
    val notes: String = "",
    val isProcessing: Boolean = false,
    val savedFilePath: String? = null,
    val error: String? = null,
    val executionMeta: AiExecutionMetadata = AiExecutionMetadata()
)

data class VideoModuleUiState(
    val isRecording: Boolean = false,
    val isPaused: Boolean = false,
    val elapsedSeconds: Long = 0L,
    val latestVideoPath: String? = null,
    val isAnalyzingVideo: Boolean = false,
    val analysisText: String = "",
    val error: String? = null,
    val executionMeta: AiExecutionMetadata = AiExecutionMetadata()
)

data class OcrModuleUiState(
    val sourceBitmap: Bitmap? = null,
    val extractedText: String = "",
    val summary: String = "",
    val isProcessing: Boolean = false,
    val error: String? = null,
    val executionMeta: AiExecutionMetadata = AiExecutionMetadata()
)

data class UploadModuleUiState(
    val fileName: String = "",
    val fileTypeLabel: String = "",
    val localFilePath: String? = null,
    val previewBitmap: Bitmap? = null,
    val documentPreviewText: String = "",
    val analysisResult: String = "",
    val isProcessing: Boolean = false,
    val error: String? = null,
    val executionMeta: AiExecutionMetadata = AiExecutionMetadata()
)

data class ProcessingCenterUiState(
    val tasks: List<ProcessingTask> = emptyList()
)
