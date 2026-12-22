package com.example.data.repository

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.local.EnrolledFaceDao
import com.example.data.local.EnrolledFaceEntity
import com.example.data.local.EvidenceDao
import com.example.data.local.EvidenceEntity
import com.example.data.local.ImageStorageHelper
import com.example.data.local.ReportDao
import com.example.data.local.ReportEntity
import com.example.data.local.ScanDao
import com.example.data.local.ScanRecord
import com.example.model.AiProcessingMode
import com.example.model.AiResponseDetail
import com.example.model.AppThemeMode
import com.example.model.EvidenceCategory
import com.example.model.ReportCategory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.visionPrefsDataStore by preferencesDataStore(name = "ultra_vision_prefs")

data class VisionPreferences(
    val showReticleGrid: Boolean = true,
    val showDetectionOverlay: Boolean = true,
    val cameraPreviewEnabled: Boolean = true,
    val preferFrontCamera: Boolean = false,
    val cameraResolutionLabel: String = "HD (720p)",
    val autoSaveVault: Boolean = true,
    val saveOriginalEvidence: Boolean = true,
    val saveAnnotatedOverlay: Boolean = true,
    val saveReportsAutomatically: Boolean = true,
    val confidenceThreshold: Float = 0.55f,
    val frameIntervalMs: Int = 3000,
    val responseDetail: AiResponseDetail = AiResponseDetail.BALANCED,
    val aiProcessingMode: AiProcessingMode = AiProcessingMode.AUTO,
    val enableOnlineImageMatching: Boolean = true,
    val cloudDataConsent: Boolean = true,
    val faceRecognitionConsent: Boolean = false,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val notificationsEnabled: Boolean = true,
    val roadScanEnabled: Boolean = false,
    val roadTripMajorOnly: Boolean = true,
    val autoGovernmentComplaint: Boolean = false,
    val verifiedComplaintApiUrl: String = ""
)

class ScanRepository(
    private val context: Context,
    private val scanDao: ScanDao,
    private val evidenceDao: EvidenceDao,
    private val reportDao: ReportDao,
    private val enrolledFaceDao: EnrolledFaceDao? = null
) {
    private object PrefKeys {
        val SHOW_RETICLE_GRID = booleanPreferencesKey("show_reticle_grid")
        val SHOW_OVERLAY = booleanPreferencesKey("show_detection_overlay")
        val CAMERA_PREVIEW = booleanPreferencesKey("camera_preview_enabled")
        val PREFER_FRONT_CAMERA = booleanPreferencesKey("prefer_front_camera")
        val CAMERA_RESOLUTION = stringPreferencesKey("camera_resolution")
        val AUTO_SAVE_VAULT = booleanPreferencesKey("auto_save_vault")
        val SAVE_ORIGINAL = booleanPreferencesKey("save_original_evidence")
        val SAVE_ANNOTATED = booleanPreferencesKey("save_annotated_overlay")
        val SAVE_REPORTS = booleanPreferencesKey("save_reports_auto")
        val CONFIDENCE_THRESHOLD = floatPreferencesKey("confidence_threshold")
        val FRAME_INTERVAL_MS = intPreferencesKey("frame_interval_ms")
        val RESPONSE_DETAIL = stringPreferencesKey("response_detail")
        val AI_PROCESSING_MODE = stringPreferencesKey("ai_processing_mode")
        val IMAGE_MATCHING = booleanPreferencesKey("enable_image_matching")
        val CLOUD_CONSENT = booleanPreferencesKey("cloud_data_consent")
        val FACE_CONSENT = booleanPreferencesKey("face_recognition_consent")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        val ROAD_SCAN_ENABLED = booleanPreferencesKey("road_scan_enabled")
        val ROAD_TRIP_MAJOR_ONLY = booleanPreferencesKey("road_trip_major_only")
        val AUTO_GOV_COMPLAINT = booleanPreferencesKey("auto_gov_complaint")
        val VERIFIED_COMPLAINT_API_URL = stringPreferencesKey("verified_complaint_api_url")
    }

    val allScans: Flow<List<ScanRecord>> = scanDao.getAllScans()
    val allEvidence: Flow<List<EvidenceEntity>> = evidenceDao.getAllEvidence()
    val allReports: Flow<List<ReportEntity>> = reportDao.getAllReports()
    val allEnrolledFaces: Flow<List<EnrolledFaceEntity>> =
        enrolledFaceDao?.getAllEnrolledFaces() ?: kotlinx.coroutines.flow.flowOf(emptyList())

    val preferences: Flow<VisionPreferences> = context.visionPrefsDataStore.data.map { prefs ->
        VisionPreferences(
            showReticleGrid = prefs[PrefKeys.SHOW_RETICLE_GRID] ?: true,
            showDetectionOverlay = prefs[PrefKeys.SHOW_OVERLAY] ?: true,
            cameraPreviewEnabled = prefs[PrefKeys.CAMERA_PREVIEW] ?: true,
            preferFrontCamera = prefs[PrefKeys.PREFER_FRONT_CAMERA] ?: false,
            cameraResolutionLabel = prefs[PrefKeys.CAMERA_RESOLUTION] ?: "HD (720p)",
            autoSaveVault = prefs[PrefKeys.AUTO_SAVE_VAULT] ?: true,
            saveOriginalEvidence = prefs[PrefKeys.SAVE_ORIGINAL] ?: true,
            saveAnnotatedOverlay = prefs[PrefKeys.SAVE_ANNOTATED] ?: true,
            saveReportsAutomatically = prefs[PrefKeys.SAVE_REPORTS] ?: true,
            confidenceThreshold = prefs[PrefKeys.CONFIDENCE_THRESHOLD] ?: 0.55f,
            frameIntervalMs = prefs[PrefKeys.FRAME_INTERVAL_MS] ?: 3000,
            responseDetail = runCatching {
                AiResponseDetail.valueOf(prefs[PrefKeys.RESPONSE_DETAIL] ?: AiResponseDetail.BALANCED.name)
            }.getOrDefault(AiResponseDetail.BALANCED),
            aiProcessingMode = runCatching {
                AiProcessingMode.valueOf(prefs[PrefKeys.AI_PROCESSING_MODE] ?: AiProcessingMode.AUTO.name)
            }.getOrDefault(AiProcessingMode.AUTO),
            enableOnlineImageMatching = prefs[PrefKeys.IMAGE_MATCHING] ?: true,
            cloudDataConsent = prefs[PrefKeys.CLOUD_CONSENT] ?: true,
            faceRecognitionConsent = prefs[PrefKeys.FACE_CONSENT] ?: false,
            themeMode = runCatching {
                AppThemeMode.valueOf(prefs[PrefKeys.THEME_MODE] ?: AppThemeMode.DARK.name)
            }.getOrDefault(AppThemeMode.DARK),
            notificationsEnabled = prefs[PrefKeys.NOTIFICATIONS] ?: true,
            roadScanEnabled = prefs[PrefKeys.ROAD_SCAN_ENABLED] ?: false,
            roadTripMajorOnly = prefs[PrefKeys.ROAD_TRIP_MAJOR_ONLY] ?: true,
            autoGovernmentComplaint = prefs[PrefKeys.AUTO_GOV_COMPLAINT] ?: false,
            verifiedComplaintApiUrl = prefs[PrefKeys.VERIFIED_COMPLAINT_API_URL] ?: ""
        )
    }

    fun observeScan(id: Long): Flow<ScanRecord?> = scanDao.getScanById(id)

    suspend fun saveScan(record: ScanRecord): Long = scanDao.insertScan(record)

    suspend fun toggleStarred(id: Long, currentlyStarred: Boolean) {
        scanDao.updateStarred(id, !currentlyStarred)
    }

    suspend fun deleteScan(record: ScanRecord) {
        ImageStorageHelper.deleteImageFile(record.imagePath)
        scanDao.deleteScanById(record.id)
    }

    suspend fun saveEvidence(
        title: String,
        category: EvidenceCategory,
        filePath: String,
        thumbnailPath: String = filePath,
        mimeType: String = "image/jpeg",
        summary: String,
        reportDetails: String,
        notes: String = "",
        originalFilePath: String = "",
        detectedObjectsSummary: String = "",
        objectCountsJson: String = "",
        confidenceSummary: String = "",
        providerName: String = "",
        modelName: String = "",
        processingMode: String = ""
    ): Long {
        return evidenceDao.insertEvidence(
            EvidenceEntity(
                title = title,
                categoryName = category.name,
                filePath = filePath,
                thumbnailPath = thumbnailPath,
                mimeType = mimeType,
                summary = summary,
                reportDetails = reportDetails,
                notes = notes,
                originalFilePath = originalFilePath,
                detectedObjectsSummary = detectedObjectsSummary,
                objectCountsJson = objectCountsJson,
                confidenceSummary = confidenceSummary,
                providerName = providerName,
                modelName = modelName,
                processingMode = processingMode
            )
        )
    }

    suspend fun renameEvidence(id: Long, newTitle: String) {
        evidenceDao.renameEvidence(id, newTitle)
    }

    suspend fun updateEvidenceNotes(id: Long, notes: String) {
        evidenceDao.updateEvidenceNotes(id, notes)
    }

    suspend fun deleteEvidence(item: EvidenceEntity) {
        ImageStorageHelper.deleteImageFile(item.filePath)
        if (item.thumbnailPath != item.filePath) {
            ImageStorageHelper.deleteImageFile(item.thumbnailPath)
        }
        if (item.originalFilePath.isNotBlank() && item.originalFilePath != item.filePath) {
            ImageStorageHelper.deleteImageFile(item.originalFilePath)
        }
        evidenceDao.deleteEvidenceById(item.id)
    }

    suspend fun saveReport(
        category: ReportCategory,
        title: String,
        summary: String,
        detailsBody: String,
        sourceReferences: String = ""
    ): Long {
        return reportDao.insertReport(
            ReportEntity(
                categoryName = category.name,
                title = title,
                summary = summary,
                detailsBody = detailsBody,
                sourceReferences = sourceReferences
            )
        )
    }

    suspend fun deleteReport(id: Long) {
        reportDao.deleteReportById(id)
    }

    suspend fun enrollAuthorizedFace(face: EnrolledFaceEntity): Long {
        return enrolledFaceDao?.insertEnrolledFace(face) ?: -1L
    }

    suspend fun deleteEnrolledFace(face: EnrolledFaceEntity) {
        if (face.thumbnailPath.isNotBlank()) {
            ImageStorageHelper.deleteImageFile(face.thumbnailPath)
        }
        enrolledFaceDao?.deleteEnrolledFaceById(face.id)
    }

    suspend fun getEnrolledFacesSnapshot(): List<EnrolledFaceEntity> =
        enrolledFaceDao?.getAllEnrolledFacesSnapshot() ?: emptyList()

    suspend fun updatePrefs(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.visionPrefsDataStore.edit(block)
    }

    suspend fun setShowReticleGrid(enabled: Boolean) = updatePrefs { it[PrefKeys.SHOW_RETICLE_GRID] = enabled }
    suspend fun setShowDetectionOverlay(enabled: Boolean) = updatePrefs { it[PrefKeys.SHOW_OVERLAY] = enabled }
    suspend fun setCameraPreviewEnabled(enabled: Boolean) = updatePrefs { it[PrefKeys.CAMERA_PREVIEW] = enabled }
    suspend fun setPreferFrontCamera(enabled: Boolean) = updatePrefs { it[PrefKeys.PREFER_FRONT_CAMERA] = enabled }
    suspend fun setCameraResolutionLabel(label: String) = updatePrefs { it[PrefKeys.CAMERA_RESOLUTION] = label }
    suspend fun setAutoSaveVault(enabled: Boolean) = updatePrefs { it[PrefKeys.AUTO_SAVE_VAULT] = enabled }
    suspend fun setSaveOriginalEvidence(enabled: Boolean) = updatePrefs { it[PrefKeys.SAVE_ORIGINAL] = enabled }
    suspend fun setSaveAnnotatedOverlay(enabled: Boolean) = updatePrefs { it[PrefKeys.SAVE_ANNOTATED] = enabled }
    suspend fun setSaveReportsAutomatically(enabled: Boolean) = updatePrefs { it[PrefKeys.SAVE_REPORTS] = enabled }
    suspend fun setConfidenceThreshold(value: Float) = updatePrefs { it[PrefKeys.CONFIDENCE_THRESHOLD] = value.coerceIn(0.25f, 0.95f) }
    suspend fun setFrameIntervalMs(ms: Int) = updatePrefs { it[PrefKeys.FRAME_INTERVAL_MS] = ms.coerceIn(1500, 12000) }
    suspend fun setResponseDetail(detail: AiResponseDetail) = updatePrefs { it[PrefKeys.RESPONSE_DETAIL] = detail.name }
    suspend fun setAiProcessingMode(mode: AiProcessingMode) = updatePrefs { it[PrefKeys.AI_PROCESSING_MODE] = mode.name }
    suspend fun setEnableOnlineImageMatching(enabled: Boolean) = updatePrefs { it[PrefKeys.IMAGE_MATCHING] = enabled }
    suspend fun setCloudDataConsent(enabled: Boolean) = updatePrefs { it[PrefKeys.CLOUD_CONSENT] = enabled }
    suspend fun setFaceRecognitionConsent(enabled: Boolean) = updatePrefs { it[PrefKeys.FACE_CONSENT] = enabled }
    suspend fun setThemeMode(mode: AppThemeMode) = updatePrefs { it[PrefKeys.THEME_MODE] = mode.name }
    suspend fun setNotificationsEnabled(enabled: Boolean) = updatePrefs { it[PrefKeys.NOTIFICATIONS] = enabled }
    suspend fun setRoadScanEnabled(enabled: Boolean) = updatePrefs { it[PrefKeys.ROAD_SCAN_ENABLED] = enabled }
    suspend fun setRoadTripMajorOnly(enabled: Boolean) = updatePrefs { it[PrefKeys.ROAD_TRIP_MAJOR_ONLY] = enabled }
    suspend fun setAutoGovernmentComplaint(enabled: Boolean) = updatePrefs { it[PrefKeys.AUTO_GOV_COMPLAINT] = enabled }
    suspend fun setVerifiedComplaintApiUrl(url: String) = updatePrefs { it[PrefKeys.VERIFIED_COMPLAINT_API_URL] = url.trim() }
}
