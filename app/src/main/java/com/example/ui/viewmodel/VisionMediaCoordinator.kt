package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.example.ai.FirebaseConfigUnavailableException
import com.example.ai.VisionAiRepository
import com.example.ai.offline.OfflineOcrEngine
import com.example.ai.offline.OfflineVisionCoordinator
import com.example.data.local.ImageStorageHelper
import com.example.data.repository.ScanRepository
import com.example.data.repository.VisionPreferences
import com.example.model.AiExecutionMetadata
import com.example.model.AiProcessingMode
import com.example.model.DetectedObject
import com.example.model.EvidenceCategory
import com.example.model.ReportCategory
import com.example.model.SceneUnderstandingSnapshot
import com.example.model.VisionMode
import com.example.network.ImageMatchingService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

private const val TAG = "VisionMediaCoordinator"

internal class VisionMediaCoordinator(
    private val app: Application,
    private val scope: CoroutineScope,
    private val scanRepository: ScanRepository,
    private val aiRepository: VisionAiRepository,
    private val offlineCoordinator: OfflineVisionCoordinator,
    private val imageMatchingService: ImageMatchingService,
    private val isOnlineProvider: () -> Boolean,
    private val prefsProvider: () -> VisionPreferences,
    private val trackTaskStart: (title: String, stage: String, retryBlock: suspend () -> Unit) -> String,
    private val trackTaskSuccess: (id: String, stage: String) -> Unit,
    private val trackTaskFail: (id: String, error: String) -> Unit
) {
    private var videoTimerJob: Job? = null
    private var activePhotoJob: Job? = null
    private var activeUploadJob: Job? = null

    val imageMatchingState = MutableStateFlow(ImageMatchingUiState())
    val sceneVqaState = MutableStateFlow(SceneVqaUiState())
    val photoEvidenceState = MutableStateFlow(PhotoEvidenceUiState())
    val videoState = MutableStateFlow(VideoModuleUiState())
    val ocrState = MutableStateFlow(OcrModuleUiState())
    val uploadState = MutableStateFlow(UploadModuleUiState())

    private fun offlineMeta(modelLabel: String): AiExecutionMetadata = AiExecutionMetadata(
        providerName = "On-Device Offline AI",
        modelName = modelLabel,
        isOffline = true,
        usedFallback = false,
        workersAiStatus = "Not Configured",
        acceleratorLabel = offlineCoordinator.cocoDetector.activeAcceleratorLabel
    )

    private fun shouldRunOffline(prefs: VisionPreferences): Boolean {
        val online = isOnlineProvider()
        return when (prefs.aiProcessingMode) {
            AiProcessingMode.OFFLINE_ONLY -> true
            AiProcessingMode.ONLINE_PRIORITY -> false
            AiProcessingMode.AUTO -> !online || !prefs.cloudDataConsent
        }
    }

    fun setPhotoOverlayMode(includeAiOverlay: Boolean) {
        photoEvidenceState.update { state ->
            val updatedPreview = if (state.originalBitmap != null) {
                if (includeAiOverlay && state.capturedObjects.isNotEmpty()) {
                    ImageStorageHelper.renderAnnotatedEvidenceBitmap(state.originalBitmap, state.capturedObjects)
                } else {
                    state.originalBitmap
                }
            } else {
                null
            }
            state.copy(includeAiOverlay = includeAiOverlay, previewBitmap = updatedPreview)
        }
    }

    fun updatePhotoNotes(notes: String) {
        photoEvidenceState.update { it.copy(notes = notes) }
    }

    fun clearPhotoEvidence() {
        activePhotoJob?.cancel()
        photoEvidenceState.value = PhotoEvidenceUiState(includeAiOverlay = photoEvidenceState.value.includeAiOverlay)
    }

    fun processCapturedPhoto(bitmap: Bitmap) {
        activePhotoJob?.cancel()
        val includeAi = photoEvidenceState.value.includeAiOverlay
        val prefs = prefsProvider()

        if (!includeAi) {
            photoEvidenceState.update {
                it.copy(
                    originalBitmap = bitmap,
                    previewBitmap = bitmap,
                    capturedObjects = emptyList(),
                    reportSummary = "Clean Photo captured without AI overlay annotations.",
                    isProcessing = false,
                    savedFilePath = null,
                    error = null
                )
            }
            return
        }

        val runOffline = shouldRunOffline(prefs)
        if (!runOffline && (!isOnlineProvider() || !prefs.cloudDataConsent)) {
            photoEvidenceState.update {
                it.copy(
                    originalBitmap = bitmap,
                    previewBitmap = bitmap,
                    isProcessing = false,
                    error = if (!isOnlineProvider()) "Online Priority mode selected, but internet is disconnected." else "Cloud AI consent is disabled in Settings."
                )
            }
            return
        }

        activePhotoJob = scope.launch {
            val taskId = trackTaskStart(
                "AI Photo Evidence",
                if (runOffline) "Detecting objects offline (LiteRT COCO-SSD)" else "Detecting objects via Gemini Vision"
            ) {
                processCapturedPhoto(bitmap)
            }
            photoEvidenceState.update {
                it.copy(
                    originalBitmap = bitmap,
                    previewBitmap = bitmap,
                    capturedObjects = emptyList(),
                    isProcessing = true,
                    savedFilePath = null,
                    error = null
                )
            }
            try {
                val (scene, rawDetections, meta) = if (runOffline) {
                    val offlineRes = offlineCoordinator.analyzeLiveScene(
                        bitmap = ImageStorageHelper.scaleForLiveInference(bitmap),
                        confidenceThreshold = prefs.confidenceThreshold,
                        faceConsentEnabled = prefs.faceRecognitionConsent,
                        enrolledFaces = scanRepository.getEnrolledFacesSnapshot()
                    )
                    Triple(offlineRes.scene, offlineRes.rawDetections, offlineMeta("LiteRT COCO-SSD v1 + ML Kit"))
                } else {
                    val payload = aiRepository.detectLiveSceneObjects(
                        bitmap = ImageStorageHelper.scaleForLiveInference(bitmap),
                        confidenceThreshold = prefs.confidenceThreshold,
                        responseDetail = prefs.responseDetail,
                        includePersonPresentation = false
                    )
                    Triple(payload.scene, payload.detections, aiRepository.lastExecutionMetadata.value)
                }

                val detected = rawDetections.mapIndexed { idx, raw ->
                    DetectedObject(
                        trackingId = "EV-${idx + 1}",
                        label = raw.label,
                        category = raw.category,
                        confidence = raw.confidence,
                        box = raw.box,
                        positionLabel = raw.box.positionLabel(),
                        motionStatus = "Captured Frame",
                        distanceBand = "Frame Snapshot",
                        estimatedDistanceMeters = null,
                        estimatedSpeedMps = null,
                        isCalibratedEstimate = false,
                        isUncertain = raw.confidence < prefs.confidenceThreshold,
                        speciesHint = raw.speciesHint,
                        notes = raw.notes
                    )
                }
                val annotated = if (detected.isNotEmpty()) {
                    ImageStorageHelper.renderAnnotatedEvidenceBitmap(bitmap, detected)
                } else {
                    bitmap
                }
                val summary = buildString {
                    append("${scene.sceneType}: ${scene.description}")
                    if (detected.isNotEmpty()) {
                        append("\nDetected (${detected.size}): ")
                        append(detected.joinToString(", ") { "${it.label} ${(it.confidence * 100).toInt()}%" })
                    }
                }
                photoEvidenceState.update {
                    it.copy(
                        previewBitmap = annotated,
                        capturedObjects = detected,
                        reportSummary = summary,
                        isProcessing = false,
                        executionMeta = meta
                    )
                }
                trackTaskSuccess(taskId, "Photo evidence ready (${detected.size} detections via ${meta.modelName})")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Photo evidence AI failed", e)
                val msg = formatAiError(e)
                trackTaskFail(taskId, msg)
                photoEvidenceState.update {
                    it.copy(isProcessing = false, error = msg)
                }
            }
        }
    }

    suspend fun saveCurrentPhotoEvidence(): Boolean {
        val state = photoEvidenceState.value
        val preview = state.previewBitmap ?: return false
        val original = state.originalBitmap ?: preview
        val prefs = prefsProvider()

        // Always save original unannotated image alongside annotated evidence
        val originalPath = ImageStorageHelper.saveBitmapToEvidence(app, original, "orig_photo")
        val primaryPath = if (state.includeAiOverlay && state.capturedObjects.isNotEmpty()) {
            ImageStorageHelper.saveBitmapToEvidence(app, preview, "ai_evidence")
        } else {
            originalPath
        }

        val countsMap = state.capturedObjects.groupBy { it.label }.mapValues { it.value.size }
        val countsJson = JSONObject().apply {
            countsMap.forEach { (k, v) -> put(k, v) }
        }.toString()
        val objectsSummary = state.capturedObjects.joinToString(", ") {
            "${it.label} (${(it.confidence * 100).toInt()}%)"
        }
        val avgConf = if (state.capturedObjects.isNotEmpty()) {
            val avg = state.capturedObjects.map { it.confidence }.average()
            "Avg ${(avg * 100).toInt()}% (${state.capturedObjects.size} objects)"
        } else {
            "Clean capture"
        }

        val category = if (state.includeAiOverlay) {
            EvidenceCategory.AI_EVIDENCE_PHOTO
        } else {
            EvidenceCategory.CLEAN_PHOTO
        }
        val title = if (state.includeAiOverlay) {
            "AI Evidence (${state.capturedObjects.size} detections)"
        } else {
            "Clean Photo Capture"
        }

        scanRepository.saveEvidence(
            title = title,
            category = category,
            filePath = primaryPath,
            thumbnailPath = primaryPath,
            summary = state.reportSummary.ifBlank { title },
            reportDetails = buildString {
                appendLine(state.reportSummary)
                if (state.notes.isNotBlank()) appendLine("User notes: ${state.notes}")
            },
            notes = state.notes,
            originalFilePath = originalPath,
            detectedObjectsSummary = objectsSummary,
            objectCountsJson = countsJson,
            confidenceSummary = avgConf,
            providerName = state.executionMeta.providerName,
            modelName = state.executionMeta.modelName,
            processingMode = prefs.aiProcessingMode.label
        )
        if (prefs.saveReportsAutomatically) {
            scanRepository.saveReport(
                category = ReportCategory.PHOTO_EVIDENCE,
                title = title,
                summary = state.reportSummary.take(160),
                detailsBody = buildString {
                    appendLine(state.reportSummary)
                    if (objectsSummary.isNotBlank()) appendLine("Detected: $objectsSummary")
                    appendLine("Original File: $originalPath")
                    if (state.notes.isNotBlank()) appendLine("Notes: ${state.notes}")
                },
                sourceReferences = primaryPath
            )
        }
        photoEvidenceState.update { it.copy(savedFilePath = primaryPath) }
        return true
    }

    fun onVideoRecordingStarted() {
        videoTimerJob?.cancel()
        videoState.update {
            it.copy(isRecording = true, isPaused = false, elapsedSeconds = 0L, error = null)
        }
        videoTimerJob = scope.launch {
            while (isActive) {
                delay(1000L)
                if (!videoState.value.isPaused && videoState.value.isRecording) {
                    videoState.update { it.copy(elapsedSeconds = it.elapsedSeconds + 1L) }
                }
            }
        }
    }

    fun onVideoRecordingPaused(paused: Boolean) {
        videoState.update { it.copy(isPaused = paused) }
    }

    fun onVideoSaved(videoPath: String) {
        videoTimerJob?.cancel()
        val duration = videoState.value.elapsedSeconds
        videoState.update {
            it.copy(
                isRecording = false,
                isPaused = false,
                latestVideoPath = videoPath,
                error = null
            )
        }
        scope.launch {
            val thumb = ImageStorageHelper.extractVideoThumbnail(app, videoPath) ?: videoPath
            scanRepository.saveEvidence(
                title = "Recorded Video (${duration}s)",
                category = EvidenceCategory.RECORDED_VIDEO,
                filePath = videoPath,
                thumbnailPath = thumb,
                mimeType = "video/mp4",
                summary = "MP4 recording (${duration}s)",
                reportDetails = "Saved locally in application evidence storage.",
                originalFilePath = videoPath
            )
        }
    }

    fun importVideoFromGallery(uri: Uri) {
        scope.launch {
            val copiedPath = ImageStorageHelper.copyUploadedFileToLocal(app, uri, "mp4")
            if (copiedPath == null) {
                videoState.update { it.copy(error = "Unable to copy selected video into local storage.") }
                return@launch
            }
            val thumb = ImageStorageHelper.extractVideoThumbnail(app, copiedPath) ?: copiedPath
            videoState.update {
                it.copy(latestVideoPath = copiedPath, analysisText = "", error = null)
            }
            scanRepository.saveEvidence(
                title = "Imported Video (${java.io.File(copiedPath).name})",
                category = EvidenceCategory.RECORDED_VIDEO,
                filePath = copiedPath,
                thumbnailPath = thumb,
                mimeType = "video/mp4",
                summary = "Imported MP4 video for AI frame tracking",
                reportDetails = "Imported into local evidence storage: $copiedPath",
                originalFilePath = copiedPath
            )
            analyzeRecordedVideo(copiedPath)
        }
    }

    fun analyzeRecordedVideo(videoPath: String) {
        val prefs = prefsProvider()
        val runOffline = shouldRunOffline(prefs)
        if (!runOffline && (!isOnlineProvider() || !prefs.cloudDataConsent)) {
            videoState.update { it.copy(error = "Internet disconnected. Switch AI Mode to Auto or Offline Only for on-device video tracking.") }
            return
        }
        scope.launch {
            val taskId = trackTaskStart(
                "Video Frame Analysis",
                if (runOffline) "Tracking objects across video frames offline" else "Extracting key frames for Gemini"
            ) {
                analyzeRecordedVideo(videoPath)
            }
            videoState.update { it.copy(isAnalyzingVideo = true, analysisText = "", error = null) }
            try {
                val uri = Uri.fromFile(java.io.File(videoPath))
                val frames = ImageStorageHelper.extractVideoFrames(app, uri, maxFrames = 6)
                if (frames.isEmpty()) throw IllegalStateException("No video frames could be decoded from this file.")

                val (reply, meta) = if (runOffline) {
                    val (report, _) = offlineCoordinator.analyzeVideoFramesOffline(frames, prefs.confidenceThreshold)
                    report to offlineMeta("LiteRT COCO-SSD v1 Video Tracker")
                } else {
                    val text = aiRepository.analyzeVideoFramesStream(
                        frames = frames,
                        promptText = "Analyze this recorded video. Describe the scene, moving objects, vehicles, plants, people, visible text, and any changes across frames."
                    ) { partial ->
                        videoState.update { it.copy(analysisText = partial) }
                    }
                    text to aiRepository.lastExecutionMetadata.value
                }

                videoState.update { it.copy(isAnalyzingVideo = false, analysisText = reply, executionMeta = meta) }
                if (prefs.saveReportsAutomatically) {
                    scanRepository.saveReport(
                        category = ReportCategory.VIDEO_ANALYSIS,
                        title = "Video AI Analysis (${meta.modelName})",
                        summary = reply.take(180),
                        detailsBody = reply,
                        sourceReferences = videoPath
                    )
                }
                trackTaskSuccess(taskId, "Video analyzed (${frames.size} frames · ${meta.modelName})")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = formatAiError(e)
                trackTaskFail(taskId, msg)
                videoState.update { it.copy(isAnalyzingVideo = false, error = msg) }
            }
        }
    }

    fun analyzeOcrBitmap(bitmap: Bitmap) {
        val prefs = prefsProvider()
        val runOffline = shouldRunOffline(prefs)
        if (!runOffline && (!isOnlineProvider() || !prefs.cloudDataConsent)) {
            ocrState.update { it.copy(sourceBitmap = bitmap, error = "Online Priority mode selected, but internet is disconnected.") }
            return
        }
        scope.launch {
            val taskId = trackTaskStart(
                "OCR & Text Scan",
                if (runOffline) "Running on-device ML Kit OCR" else "Extracting text via Gemini Vision"
            ) {
                analyzeOcrBitmap(bitmap)
            }
            ocrState.update {
                it.copy(sourceBitmap = bitmap, extractedText = "", summary = "", isProcessing = true, error = null)
            }
            try {
                val (text, summary, meta) = if (runOffline) {
                    val recognized = OfflineOcrEngine.recognizeText(bitmap)
                    Triple(
                        recognized.ifBlank { "(No printed Latin text detected on-device)" },
                        if (recognized.isBlank()) "Offline ML Kit OCR found no legible printed text." else "Offline ML Kit extracted ${recognized.length} characters.",
                        offlineMeta("ML Kit Text Recognition v2")
                    )
                } else {
                    val result = aiRepository.analyzeImage(
                        bitmap = bitmap,
                        mode = VisionMode.OCR,
                        customPrompt = "Extract all visible printed text, documents, signs, labels, plates, and numbers accurately verbatim."
                    )
                    Triple(
                        result.extractedText.ifBlank { result.summary },
                        result.summary,
                        aiRepository.lastExecutionMetadata.value
                    )
                }
                ocrState.update {
                    it.copy(extractedText = text, summary = summary, isProcessing = false, executionMeta = meta)
                }
                val savedPath = ImageStorageHelper.saveBitmapToEvidence(app, bitmap, "ocr")
                scanRepository.saveEvidence(
                    title = if (meta.isOffline) "Offline OCR Scan" else "OCR Scan",
                    category = EvidenceCategory.OCR_RESULT,
                    filePath = savedPath,
                    originalFilePath = savedPath,
                    summary = text.take(140),
                    reportDetails = text,
                    providerName = meta.providerName,
                    modelName = meta.modelName,
                    processingMode = prefs.aiProcessingMode.label
                )
                if (prefs.saveReportsAutomatically) {
                    scanRepository.saveReport(
                        category = ReportCategory.OCR,
                        title = "OCR Text Extraction (${meta.modelName})",
                        summary = summary,
                        detailsBody = text,
                        sourceReferences = savedPath
                    )
                }
                trackTaskSuccess(taskId, "Text extracted (${text.length} chars)")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = formatAiError(e)
                trackTaskFail(taskId, msg)
                ocrState.update { it.copy(isProcessing = false, error = msg) }
            }
        }
    }

    fun searchImageMatchesByQuery(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        if (!isOnlineProvider()) {
            imageMatchingState.update { it.copy(queryText = clean, error = "Internet disconnected. Online visual reference search requires connectivity.") }
            return
        }
        scope.launch {
            val taskId = trackTaskStart("Online Image Matching", "Searching online visual references for '$clean'") {
                searchImageMatchesByQuery(clean)
            }
            imageMatchingState.update { it.copy(queryText = clean, isLoading = true, error = null) }
            try {
                val matches = imageMatchingService.searchOnlineReferences(clean)
                imageMatchingState.update {
                    it.copy(
                        isLoading = false,
                        matches = matches,
                        error = if (matches.isEmpty()) "No public visual reference matches found for '$clean'." else null
                    )
                }
                trackTaskSuccess(taskId, "Found ${matches.size} reference matches")
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Online image search failed"
                trackTaskFail(taskId, msg)
                imageMatchingState.update { it.copy(isLoading = false, error = msg) }
            }
        }
    }

    fun analyzeAndMatchImageUri(uri: Uri) {
        scope.launch {
            val bmp = ImageStorageHelper.loadScaledBitmapFromUri(app, uri)
            if (bmp == null) {
                imageMatchingState.update { it.copy(error = "Could not decode selected image.") }
                return@launch
            }
            if (!isOnlineProvider()) {
                imageMatchingState.update {
                    it.copy(targetBitmap = bmp, error = "Internet disconnected. Online matching unavailable.")
                }
                return@launch
            }
            val taskId = trackTaskStart("Visual Reverse Search", "Identifying image & searching online matches") {
                analyzeAndMatchImageUri(uri)
            }
            imageMatchingState.update {
                it.copy(targetBitmap = bmp, isLoading = true, aiIdentificationNote = "", matches = emptyList(), error = null)
            }
            try {
                val res = aiRepository.analyzeImage(
                    bitmap = bmp,
                    mode = VisionMode.IDENTIFY,
                    customPrompt = "Identify the primary object, plant, flower, product, or landmark concisely so it can be matched against online visual databases."
                )
                val queryTerm = res.title.ifBlank { res.category }
                val matches = imageMatchingService.searchOnlineReferences(queryTerm)
                imageMatchingState.update {
                    it.copy(
                        queryText = queryTerm,
                        aiIdentificationNote = "${res.title} (${res.confidenceNote}): ${res.summary}",
                        matches = matches,
                        isLoading = false
                    )
                }
                if (prefsProvider().saveReportsAutomatically) {
                    scanRepository.saveReport(
                        category = ReportCategory.IMAGE_MATCHING,
                        title = "Image Match: $queryTerm",
                        summary = res.summary,
                        detailsBody = buildString {
                            appendLine(res.summary)
                            matches.forEach { m -> appendLine("- ${m.title} (${m.sourceName}): ${m.sourceUrl}") }
                        },
                        sourceReferences = matches.joinToString("\n") { it.sourceUrl }
                    )
                }
                trackTaskSuccess(taskId, "Matched '$queryTerm' (${matches.size} sources)")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = formatAiError(e)
                trackTaskFail(taskId, msg)
                imageMatchingState.update { it.copy(isLoading = false, error = msg) }
            }
        }
    }

    fun askSceneQuestion(
        bitmap: Bitmap?,
        scene: SceneUnderstandingSnapshot,
        question: String
    ) {
        val clean = question.trim()
        if (clean.isEmpty()) return
        if (bitmap == null) {
            sceneVqaState.update { it.copy(error = "Capture, pick an image, or enable live camera first to ask about the scene.") }
            return
        }
        val prefs = prefsProvider()
        val runOffline = shouldRunOffline(prefs)
        if (runOffline) {
            scope.launch {
                sceneVqaState.update { it.copy(questionInput = clean, isAsking = true, answerText = "", error = null) }
                val offRes = offlineCoordinator.analyzeStillImageOffline(bitmap, VisionMode.INSPECT, prefs.confidenceThreshold)
                val honestOfflineReply = buildString {
                    appendLine("[Offline Scene Summary — Open-ended conversational VQA requires Online Gemini]")
                    appendLine("Scene Snapshot: ${scene.sceneType} — ${scene.description}")
                    appendLine("Local Findings:")
                    offRes.keyFindings.forEach { appendLine("• $it") }
                    if (offRes.extractedText.isNotBlank()) {
                        appendLine("Extracted Text: ${offRes.extractedText.take(240)}")
                    }
                }
                sceneVqaState.update { it.copy(isAsking = false, answerText = honestOfflineReply) }
            }
            return
        }
        if (!isOnlineProvider()) {
            sceneVqaState.update { it.copy(error = "Internet disconnected. Online Scene Q&A unavailable.") }
            return
        }
        scope.launch {
            val taskId = trackTaskStart("Scene Understanding VQA", "Answering '$clean'") {
                askSceneQuestion(bitmap, scene, clean)
            }
            sceneVqaState.update { it.copy(questionInput = clean, isAsking = true, answerText = "", error = null) }
            try {
                val reply = aiRepository.answerSceneQuestionStream(bitmap, scene, clean) { partial ->
                    sceneVqaState.update { it.copy(answerText = partial) }
                }
                sceneVqaState.update { it.copy(isAsking = false, answerText = reply) }
                trackTaskSuccess(taskId, "Scene question answered")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = formatAiError(e)
                trackTaskFail(taskId, msg)
                sceneVqaState.update { it.copy(isAsking = false, error = msg) }
            }
        }
    }

    fun handleUploadedFile(uri: Uri) {
        activeUploadJob?.cancel()
        val mime = app.contentResolver.getType(uri).orEmpty()
        val name = queryFileName(app, uri)
        val prefs = prefsProvider()
        val runOffline = shouldRunOffline(prefs)

        activeUploadJob = scope.launch {
            if (!runOffline && (!isOnlineProvider() || !prefs.cloudDataConsent)) {
                uploadState.update {
                    it.copy(fileName = name, fileTypeLabel = mime, error = "Internet disconnected. Switch AI Mode to Auto or Offline Only.")
                }
                return@launch
            }
            val taskId = trackTaskStart("File Upload Analysis", "Processing $name") {
                handleUploadedFile(uri)
            }
            uploadState.update {
                UploadModuleUiState(
                    fileName = name,
                    fileTypeLabel = mime.ifBlank { "Document/Media" },
                    isProcessing = true
                )
            }
            try {
                when {
                    mime.startsWith("image/") -> {
                        val bmp = ImageStorageHelper.loadScaledBitmapFromUri(app, uri)
                            ?: throw IllegalStateException("Unable to decode image file.")
                        val path = ImageStorageHelper.saveBitmapToEvidence(app, bmp, "upload_img")
                        uploadState.update { it.copy(previewBitmap = bmp, localFilePath = path) }
                        val (res, meta) = if (runOffline) {
                            offlineCoordinator.analyzeStillImageOffline(bmp, VisionMode.INSPECT, prefs.confidenceThreshold) to
                                offlineMeta("LiteRT COCO-SSD v1 + ML Kit")
                        } else {
                            aiRepository.analyzeImage(bmp, VisionMode.INSPECT, "Analyze this uploaded image thoroughly.") to
                                aiRepository.lastExecutionMetadata.value
                        }
                        val body = buildString {
                            appendLine(res.title)
                            appendLine(res.summary)
                            if (res.extractedText.isNotBlank()) appendLine("\nText:\n${res.extractedText}")
                            if (res.keyFindings.isNotEmpty()) {
                                appendLine("\nKey Findings:")
                                res.keyFindings.forEach { appendLine("• $it") }
                            }
                        }
                        scanRepository.saveEvidence(
                            title = name,
                            category = EvidenceCategory.UPLOADED_FILE,
                            filePath = path,
                            originalFilePath = path,
                            mimeType = mime,
                            summary = res.summary,
                            reportDetails = body,
                            providerName = meta.providerName,
                            modelName = meta.modelName,
                            processingMode = prefs.aiProcessingMode.label
                        )
                        uploadState.update { it.copy(analysisResult = body, isProcessing = false, executionMeta = meta) }
                        trackTaskSuccess(taskId, "Uploaded image analyzed (${meta.modelName})")
                    }

                    mime.startsWith("video/") -> {
                        val localPath = ImageStorageHelper.copyUploadedFileToLocal(app, uri, "mp4")
                            ?: throw IllegalStateException("Could not copy uploaded video.")
                        val frames = ImageStorageHelper.extractVideoFrames(app, uri, maxFrames = 5)
                        val thumb = frames.firstOrNull()?.let { ImageStorageHelper.saveBitmapToEvidence(app, it, "vthumb") }
                            ?: localPath
                        uploadState.update { it.copy(previewBitmap = frames.firstOrNull(), localFilePath = localPath) }
                        val (reply, meta) = if (runOffline) {
                            val (rep, _) = offlineCoordinator.analyzeVideoFramesOffline(frames, prefs.confidenceThreshold)
                            rep to offlineMeta("LiteRT COCO-SSD v1 Video Tracker")
                        } else {
                            val text = aiRepository.analyzeVideoFramesStream(
                                frames = frames,
                                promptText = "Analyze this uploaded video ($name). Summarize objects, scenes, motion, and text."
                            ) { partial ->
                                uploadState.update { it.copy(analysisResult = partial) }
                            }
                            text to aiRepository.lastExecutionMetadata.value
                        }
                        scanRepository.saveEvidence(
                            title = name,
                            category = EvidenceCategory.UPLOADED_FILE,
                            filePath = localPath,
                            originalFilePath = localPath,
                            thumbnailPath = thumb,
                            mimeType = mime,
                            summary = reply.take(150),
                            reportDetails = reply,
                            providerName = meta.providerName,
                            modelName = meta.modelName,
                            processingMode = prefs.aiProcessingMode.label
                        )
                        uploadState.update { it.copy(analysisResult = reply, isProcessing = false, executionMeta = meta) }
                        trackTaskSuccess(taskId, "Uploaded video analyzed")
                    }

                    else -> {
                        val textPreview = ImageStorageHelper.readDocumentTextPreview(app, uri)
                            ?: throw IllegalStateException("Unsupported or unreadable text document ($mime).")
                        val localPath = ImageStorageHelper.copyUploadedFileToLocal(app, uri, "txt")
                        uploadState.update {
                            it.copy(documentPreviewText = textPreview.take(1500), localFilePath = localPath)
                        }
                        val (reply, meta) = if (runOffline) {
                            val words = textPreview.split(Regex("\\s+")).filter { it.isNotBlank() }.size
                            val lines = textPreview.lines().size
                            val offSummary = "Offline Document Preview ($name)\n" +
                                "Words: $words · Lines: $lines · Characters: ${textPreview.length}\n\n" +
                                "Online LLM summarization requires internet; full extracted text preserved locally."
                            offSummary to offlineMeta("Local Document Reader")
                        } else {
                            val r = aiRepository.analyzeDocumentTextStream(name, textPreview) { partial ->
                                uploadState.update { it.copy(analysisResult = partial) }
                            }
                            r to aiRepository.lastExecutionMetadata.value
                        }
                        if (localPath != null) {
                            scanRepository.saveEvidence(
                                title = name,
                                category = EvidenceCategory.UPLOADED_FILE,
                                filePath = localPath,
                                originalFilePath = localPath,
                                mimeType = mime.ifBlank { "text/plain" },
                                summary = reply.take(150),
                                reportDetails = reply,
                                providerName = meta.providerName,
                                modelName = meta.modelName,
                                processingMode = prefs.aiProcessingMode.label
                            )
                        }
                        uploadState.update { it.copy(analysisResult = reply, isProcessing = false, executionMeta = meta) }
                        trackTaskSuccess(taskId, "Uploaded document analyzed")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = formatAiError(e)
                trackTaskFail(taskId, msg)
                uploadState.update { it.copy(isProcessing = false, error = msg) }
            }
        }
    }

    private fun queryFileName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx) ?: "uploaded_file"
                }
            }
        return uri.lastPathSegment ?: "uploaded_file"
    }

    companion object {
        fun formatAiError(e: Exception): String = when (e) {
            is FirebaseConfigUnavailableException -> e.message ?: "Firebase configuration error."
            is TimeoutCancellationException -> "AI service timed out. Please retry."
            else -> e.localizedMessage ?: "AI service error."
        }
    }
}
