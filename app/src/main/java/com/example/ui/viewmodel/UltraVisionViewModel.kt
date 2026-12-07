package com.example.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.FirebaseConfigUnavailableException
import com.example.ai.VisionAiRepository
import com.example.data.local.AppDatabase
import com.example.data.local.EvidenceEntity
import com.example.data.local.ImageStorageHelper
import com.example.data.local.ReportEntity
import com.example.data.local.ScanRecord
import com.example.data.repository.ScanRepository
import com.example.data.repository.VisionPreferences
import com.example.engine.CountingEngine
import com.example.engine.ObjectTrackingEngine
import com.example.engine.SpeedDistanceAnalyzer
import com.example.model.AiResponseDetail
import com.example.model.AppThemeMode
import com.example.model.CalibrationProfile
import com.example.model.ChatTurn
import com.example.model.CountingZoneMode
import com.example.model.DetectedObject
import com.example.model.EvidenceCategory
import com.example.model.ObjectCategory
import com.example.model.OnlineServiceStatus
import com.example.model.ProcessingTask
import com.example.model.ReportCategory
import com.example.model.TaskState
import com.example.model.VisionMode
import com.example.model.VisionPreset
import com.example.network.ConnectivityMonitor
import com.example.network.ImageMatchingService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "UltraVisionViewModel"

class UltraVisionViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getInstance(application)
    private val scanRepository = ScanRepository(
        application,
        database.scanDao(),
        database.evidenceDao(),
        database.reportDao()
    )
    private val aiRepository = VisionAiRepository(application)
    private val connectivityMonitor = ConnectivityMonitor(application)
    private val imageMatchingService = ImageMatchingService()
    private val trackingEngine = ObjectTrackingEngine()
    private val countingEngine = CountingEngine()
    private val speedDistanceAnalyzer = SpeedDistanceAnalyzer()

    private var activeLiveJob: Job? = null
    private var activeScanJob: Job? = null
    private var activeCompareJob: Job? = null
    private val retryRegistry = mutableMapOf<String, suspend () -> Unit>()

    private val _liveState = MutableStateFlow(LiveVisionUiState())
    val liveState: StateFlow<LiveVisionUiState> = _liveState.asStateFlow()

    private val _processingState = MutableStateFlow(ProcessingCenterUiState())
    val processingState: StateFlow<ProcessingCenterUiState> = _processingState.asStateFlow()

    private val _scannerState = MutableStateFlow(ScannerUiState())
    val scannerState: StateFlow<ScannerUiState> = _scannerState.asStateFlow()

    private val _compareState = MutableStateFlow(CompareUiState())
    val compareState: StateFlow<CompareUiState> = _compareState.asStateFlow()

    private val _vaultQuery = MutableStateFlow("")
    val vaultQuery: StateFlow<String> = _vaultQuery.asStateFlow()

    private val _vaultModeFilter = MutableStateFlow<VisionMode?>(null)
    val vaultModeFilter: StateFlow<VisionMode?> = _vaultModeFilter.asStateFlow()

    private val _detailChatByScanId = MutableStateFlow<Map<Long, DetailChatState>>(emptyMap())
    val detailChatByScanId: StateFlow<Map<Long, DetailChatState>> = _detailChatByScanId.asStateFlow()

    val preferences: StateFlow<VisionPreferences> = scanRepository.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VisionPreferences())

    val allScans: StateFlow<List<ScanRecord>> = scanRepository.allScans
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allEvidence: StateFlow<List<EvidenceEntity>> = scanRepository.allEvidence
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allReports: StateFlow<List<ReportEntity>> = scanRepository.allReports
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val filteredVaultScans: StateFlow<List<ScanRecord>> = combine(
        scanRepository.allScans,
        _vaultQuery,
        _vaultModeFilter
    ) { scans, query, filterMode ->
        val normalized = query.trim().lowercase()
        scans.filter { record ->
            val matchesMode = filterMode == null || record.modeId == filterMode.id
            val matchesQuery = normalized.isEmpty() ||
                record.title.lowercase().contains(normalized) ||
                record.summary.lowercase().contains(normalized) ||
                record.category.lowercase().contains(normalized) ||
                record.extractedText.lowercase().contains(normalized)
            matchesMode && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val mediaCoordinator = VisionMediaCoordinator(
        app = application,
        scope = viewModelScope,
        scanRepository = scanRepository,
        aiRepository = aiRepository,
        imageMatchingService = imageMatchingService,
        isOnlineProvider = { _liveState.value.isOnline },
        prefsProvider = { preferences.value },
        trackTaskStart = ::startTask,
        trackTaskSuccess = ::completeTask,
        trackTaskFail = ::failTask
    )

    val imageMatchingState: StateFlow<ImageMatchingUiState> = mediaCoordinator.imageMatchingState.asStateFlow()
    val sceneVqaState: StateFlow<SceneVqaUiState> = mediaCoordinator.sceneVqaState.asStateFlow()
    val photoEvidenceState: StateFlow<PhotoEvidenceUiState> = mediaCoordinator.photoEvidenceState.asStateFlow()
    val videoState: StateFlow<VideoModuleUiState> = mediaCoordinator.videoState.asStateFlow()
    val ocrState: StateFlow<OcrModuleUiState> = mediaCoordinator.ocrState.asStateFlow()
    val uploadState: StateFlow<UploadModuleUiState> = mediaCoordinator.uploadState.asStateFlow()

    init {
        viewModelScope.launch {
            connectivityMonitor.snapshot.collect { net ->
                _liveState.update { current ->
                    val status = when {
                        !net.isConnected -> OnlineServiceStatus.INTERNET_DISCONNECTED
                        current.serviceStatus == OnlineServiceStatus.AI_PROCESSING -> OnlineServiceStatus.AI_PROCESSING
                        current.detectedObjects.isNotEmpty() && !current.isLivePaused -> OnlineServiceStatus.DETECTION_ACTIVE
                        else -> OnlineServiceStatus.ONLINE
                    }
                    current.copy(isOnline = net.isConnected, serviceStatus = status)
                }
                if (!net.isConnected) {
                    activeLiveJob?.cancel()
                }
            }
        }
        viewModelScope.launch {
            preferences.collect { prefs ->
                _liveState.update {
                    it.copy(
                        isCameraEnabled = prefs.cameraPreviewEnabled,
                        preferFrontCamera = prefs.preferFrontCamera
                    )
                }
            }
        }
    }

    // --- Live Vision & Tracking ---

    fun toggleCameraEnabled() {
        val next = !_liveState.value.isCameraEnabled
        _liveState.update { it.copy(isCameraEnabled = next) }
        viewModelScope.launch { scanRepository.setCameraPreviewEnabled(next) }
    }

    fun toggleLivePaused() {
        val next = !_liveState.value.isLivePaused
        _liveState.update {
            it.copy(
                isLivePaused = next,
                serviceStatus = when {
                    !it.isOnline -> OnlineServiceStatus.INTERNET_DISCONNECTED
                    next -> OnlineServiceStatus.ONLINE
                    it.detectedObjects.isNotEmpty() -> OnlineServiceStatus.DETECTION_ACTIVE
                    else -> OnlineServiceStatus.ONLINE
                }
            )
        }
    }

    fun switchCameraLens() {
        val next = !_liveState.value.preferFrontCamera
        _liveState.update { it.copy(preferFrontCamera = next) }
        viewModelScope.launch { scanRepository.setPreferFrontCamera(next) }
    }

    fun updateCameraStatusLabel(label: String) {
        _liveState.update { it.copy(cameraStatusLabel = label) }
    }

    fun setLiveFocusHint(hint: String) {
        _liveState.update { it.copy(activeFocusHint = hint) }
    }

    fun processLiveFrame(bitmap: Bitmap) {
        val current = _liveState.value
        val prefs = preferences.value
        if (!current.isOnline || current.isLivePaused || !prefs.cloudDataConsent) return
        if (activeLiveJob?.isActive == true) return

        activeLiveJob = viewModelScope.launch {
            val taskId = startTask("Live Scene Recognition", "Sending sampled frame to Gemini Vision") {
                processLiveFrame(bitmap)
            }
            _liveState.update {
                it.copy(
                    latestFrameBitmap = bitmap,
                    serviceStatus = OnlineServiceStatus.AI_PROCESSING,
                    lastError = null
                )
            }
            try {
                val payload = aiRepository.detectLiveSceneObjects(
                    bitmap = bitmap,
                    confidenceThreshold = prefs.confidenceThreshold,
                    responseDetail = prefs.responseDetail,
                    includePersonPresentation = current.counting.personPresentationEstimateEnabled,
                    focusHint = current.activeFocusHint
                )
                val now = System.currentTimeMillis()
                val analyzed = trackingEngine.updateTracks(
                    detections = payload.detections,
                    timestampMs = now,
                    calibration = current.calibration,
                    speedDistanceAnalyzer = speedDistanceAnalyzer
                )
                val countingSnap = countingEngine.processDetections(analyzed, now)

                _liveState.update {
                    it.copy(
                        detectedObjects = analyzed,
                        scene = payload.scene,
                        counting = countingSnap,
                        serviceStatus = if (analyzed.isNotEmpty()) {
                            OnlineServiceStatus.DETECTION_ACTIVE
                        } else {
                            OnlineServiceStatus.ONLINE
                        }
                    )
                }
                completeTask(taskId, "Tracked ${analyzed.size} objects in ${payload.scene.sceneType}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: FirebaseConfigUnavailableException) {
                val msg = e.message ?: "Firebase configuration error"
                failTask(taskId, msg)
                _liveState.update {
                    it.copy(
                        serviceStatus = OnlineServiceStatus.AI_SERVICE_UNAVAILABLE,
                        lastError = msg
                    )
                }
            } catch (e: Exception) {
                val msg = VisionMediaCoordinator.formatAiError(e)
                Log.w(TAG, "Live frame AI error: $msg")
                failTask(taskId, msg)
                _liveState.update {
                    it.copy(
                        serviceStatus = if (it.isOnline) {
                            OnlineServiceStatus.AI_SERVICE_UNAVAILABLE
                        } else {
                            OnlineServiceStatus.INTERNET_DISCONNECTED
                        },
                        lastError = msg
                    )
                }
            }
        }
    }

    fun inspectDetectedObject(obj: DetectedObject) {
        val frame = _liveState.value.latestFrameBitmap
        val crop = frame?.let { ImageStorageHelper.cropNormalizedRegion(it, obj.box) }
        val isPlant = obj.category in setOf(
            ObjectCategory.TREE,
            ObjectCategory.FLOWER,
            ObjectCategory.GRASS,
            ObjectCategory.BUSH,
            ObjectCategory.PLANT
        )
        _liveState.update {
            it.copy(
                selectedObject = obj,
                selectedObjectCrop = crop,
                selectedPlantDetail = null,
                selectedOnlineMatches = emptyList(),
                isLoadingPlantDetail = isPlant && it.isOnline,
                isLoadingMatches = preferences.value.enableOnlineImageMatching && it.isOnline
            )
        }
        if (!_liveState.value.isOnline) return

        viewModelScope.launch {
            var matchQuery = obj.speciesHint ?: obj.label
            if (isPlant && crop != null) {
                runCatching { aiRepository.identifyPlantDetails(crop) }
                    .onSuccess { detail ->
                        matchQuery = detail.scientificName.ifBlank {
                            detail.possibleSpecies.ifBlank { detail.commonName }
                        }
                        _liveState.update {
                            it.copy(selectedPlantDetail = detail, isLoadingPlantDetail = false)
                        }
                        if (preferences.value.saveReportsAutomatically) {
                            scanRepository.saveReport(
                                category = ReportCategory.PLANT_IDENTIFICATION,
                                title = detail.commonName,
                                summary = "${detail.possibleSpecies} (${detail.identificationConfidence})",
                                detailsBody = "${detail.scientificName} · ${detail.plantFamily}\n${detail.characteristics.joinToString("\n")}",
                                sourceReferences = detail.sourceNote
                            )
                        }
                    }
                    .onFailure {
                        _liveState.update { s -> s.copy(isLoadingPlantDetail = false) }
                    }
            } else {
                _liveState.update { it.copy(isLoadingPlantDetail = false) }
            }

            if (preferences.value.enableOnlineImageMatching) {
                val matches = runCatching {
                    imageMatchingService.searchOnlineReferences(matchQuery, preferBotanical = isPlant)
                }.getOrDefault(emptyList())
                _liveState.update {
                    it.copy(selectedOnlineMatches = matches, isLoadingMatches = false)
                }
            } else {
                _liveState.update { it.copy(isLoadingMatches = false) }
            }
        }
    }

    fun runManualMatchForSelectedObject() {
        val obj = _liveState.value.selectedObject ?: return
        val isPlant = obj.category in setOf(
            ObjectCategory.TREE,
            ObjectCategory.FLOWER,
            ObjectCategory.GRASS,
            ObjectCategory.BUSH,
            ObjectCategory.PLANT
        )
        val query = _liveState.value.selectedPlantDetail?.scientificName?.ifBlank { null }
            ?: obj.speciesHint
            ?: obj.label
        _liveState.update { it.copy(isLoadingMatches = true) }
        viewModelScope.launch {
            val matches = runCatching {
                imageMatchingService.searchOnlineReferences(query, preferBotanical = isPlant)
            }.getOrDefault(emptyList())
            _liveState.update { it.copy(selectedOnlineMatches = matches, isLoadingMatches = false) }
        }
    }

    fun saveSelectedObjectAsEvidence() {
        val state = _liveState.value
        val obj = state.selectedObject ?: return
        val bitmap = state.selectedObjectCrop ?: state.latestFrameBitmap ?: return
        viewModelScope.launch {
            val path = ImageStorageHelper.saveBitmapToEvidence(getApplication(), bitmap, "obj_${obj.trackingId}")
            val isPlant = obj.category in setOf(
                ObjectCategory.TREE,
                ObjectCategory.FLOWER,
                ObjectCategory.GRASS,
                ObjectCategory.BUSH,
                ObjectCategory.PLANT
            )
            val category = if (isPlant) EvidenceCategory.PLANT_ID else EvidenceCategory.OBJECT_DETECTION
            scanRepository.saveEvidence(
                title = "${obj.label} (${obj.trackingId})",
                category = category,
                filePath = path,
                summary = "Confidence ${(obj.confidence * 100).toInt()}% · ${obj.positionLabel} · ${obj.distanceBand}",
                reportDetails = buildString {
                    appendLine("Object: ${obj.label} (${obj.category.label})")
                    appendLine("Tracking ID: ${obj.trackingId}")
                    appendLine("Position: ${obj.positionLabel}")
                    appendLine("Motion: ${obj.motionStatus}")
                    state.selectedPlantDetail?.let {
                        appendLine("Species: ${it.possibleSpecies} (${it.scientificName})")
                        appendLine("Family: ${it.plantFamily}")
                    }
                }
            )
        }
    }

    fun dismissSelectedObject() {
        _liveState.update {
            it.copy(selectedObject = null, selectedObjectCrop = null, selectedPlantDetail = null, selectedOnlineMatches = emptyList())
        }
    }

    // --- Counting & Calibration ---

    fun toggleCountCategory(category: ObjectCategory) {
        val selected = category in countingEngine.currentSnapshot().selectedCategories
        _liveState.update { it.copy(counting = countingEngine.setCategorySelected(category, !selected)) }
    }

    fun setCountingZoneMode(mode: CountingZoneMode) {
        _liveState.update { it.copy(counting = countingEngine.setZoneMode(mode)) }
    }

    fun toggleDuplicatePrevention(enabled: Boolean) {
        _liveState.update { it.copy(counting = countingEngine.setDuplicatePrevention(enabled)) }
    }

    fun togglePersonPresentationEstimate(enabled: Boolean) {
        _liveState.update { it.copy(counting = countingEngine.setPersonPresentationEstimate(enabled)) }
    }

    fun toggleCountingPaused() {
        val currentlyPaused = _liveState.value.counting.isPaused
        val snap = if (currentlyPaused) countingEngine.resume() else countingEngine.pause()
        _liveState.update { it.copy(counting = snap) }
    }

    fun resetCurrentCounts() {
        _liveState.update { it.copy(counting = countingEngine.reset()) }
    }

    fun clearAllCounts() {
        _liveState.update { it.copy(counting = countingEngine.clearSession()) }
    }

    fun saveCountingReportSnapshot() {
        val snap = _liveState.value.counting
        viewModelScope.launch {
            val summary = snap.selectedCategories.joinToString(", ") { "${it.label}: ${snap.countsByCategory[it] ?: 0}" }
            val details = buildString {
                appendLine("Zone Mode: ${snap.zoneMode.label}")
                appendLine("Duplicate Prevention: ${snap.duplicatePreventionEnabled}")
                appendLine("Unique Tracks Counted: ${snap.uniqueTracksCounted}")
                snap.selectedCategories.forEach { cat ->
                    appendLine("- ${cat.label}: ${snap.countsByCategory[cat] ?: 0}")
                }
                if (snap.personPresentationEstimateEnabled) {
                    appendLine("Person Breakdown (Optional Visual Estimate):")
                    appendLine("  Total Persons: ${snap.personStats.totalCount}")
                    appendLine("  Male Presentation Estimate: ${snap.personStats.malePresentationEstimate}")
                    appendLine("  Female Presentation Estimate: ${snap.personStats.femalePresentationEstimate}")
                    appendLine("  Unclassified: ${snap.personStats.unclassifiedCount}")
                }
            }
            scanRepository.saveReport(
                category = ReportCategory.COUNTING,
                title = "Object Counting Report (${snap.uniqueTracksCounted} tracked)",
                summary = summary.ifBlank { "Counting Snapshot" },
                detailsBody = details
            )
        }
    }

    fun updateCalibrationProfile(profile: CalibrationProfile) {
        _liveState.update { it.copy(calibration = profile) }
    }

    // --- Coordinator Delegations ---

    fun setPhotoOverlayMode(includeAi: Boolean) = mediaCoordinator.setPhotoOverlayMode(includeAi)
    fun updatePhotoNotes(notes: String) = mediaCoordinator.updatePhotoNotes(notes)
    fun clearPhotoEvidence() = mediaCoordinator.clearPhotoEvidence()
    fun processCapturedPhoto(bitmap: Bitmap) = mediaCoordinator.processCapturedPhoto(bitmap)
    fun saveCurrentPhotoEvidence(onSaved: () -> Unit) {
        viewModelScope.launch {
            if (mediaCoordinator.saveCurrentPhotoEvidence()) onSaved()
        }
    }

    fun onVideoRecordingStarted() = mediaCoordinator.onVideoRecordingStarted()
    fun onVideoRecordingPaused(paused: Boolean) = mediaCoordinator.onVideoRecordingPaused(paused)
    fun onVideoSaved(path: String) = mediaCoordinator.onVideoSaved(path)
    fun analyzeRecordedVideo(path: String) = mediaCoordinator.analyzeRecordedVideo(path)

    fun analyzeOcrBitmap(bitmap: Bitmap) = mediaCoordinator.analyzeOcrBitmap(bitmap)
    fun analyzeOcrUri(uri: Uri) {
        viewModelScope.launch {
            val bmp = ImageStorageHelper.loadScaledBitmapFromUri(getApplication(), uri) ?: return@launch
            mediaCoordinator.analyzeOcrBitmap(bmp)
        }
    }

    fun searchImageMatches(query: String) = mediaCoordinator.searchImageMatchesByQuery(query)
    fun analyzeAndMatchImageUri(uri: Uri) = mediaCoordinator.analyzeAndMatchImageUri(uri)
    fun askSceneQuestion(question: String) =
        mediaCoordinator.askSceneQuestion(_liveState.value.latestFrameBitmap, _liveState.value.scene, question)

    fun handleUploadedFile(uri: Uri) = mediaCoordinator.handleUploadedFile(uri)

    // --- Evidence & Reports Management ---

    fun renameEvidence(id: Long, title: String) {
        viewModelScope.launch { scanRepository.renameEvidence(id, title) }
    }

    fun updateEvidenceNotes(id: Long, notes: String) {
        viewModelScope.launch { scanRepository.updateEvidenceNotes(id, notes) }
    }

    fun deleteEvidence(item: EvidenceEntity) {
        viewModelScope.launch { scanRepository.deleteEvidence(item) }
    }

    fun deleteReport(id: Long) {
        viewModelScope.launch { scanRepository.deleteReport(id) }
    }

    // --- Processing Center ---

    private fun startTask(title: String, stage: String, retryBlock: suspend () -> Unit): String {
        val id = "task_${System.currentTimeMillis()}_${(100..999).random()}"
        retryRegistry[id] = retryBlock
        val task = ProcessingTask(id = id, title = title, stageDescription = stage, state = TaskState.RUNNING)
        _processingState.update { state ->
            state.copy(tasks = (listOf(task) + state.tasks).take(40))
        }
        return id
    }

    private fun completeTask(id: String, stage: String) {
        _processingState.update { state ->
            state.copy(
                tasks = state.tasks.map {
                    if (it.id == id) {
                        it.copy(
                            state = TaskState.COMPLETED,
                            stageDescription = stage,
                            completedAtMillis = System.currentTimeMillis()
                        )
                    } else it
                }
            )
        }
    }

    private fun failTask(id: String, error: String) {
        _processingState.update { state ->
            state.copy(
                tasks = state.tasks.map {
                    if (it.id == id) {
                        it.copy(
                            state = TaskState.FAILED,
                            errorMessage = error,
                            completedAtMillis = System.currentTimeMillis()
                        )
                    } else it
                }
            )
        }
    }

    fun retryProcessingTask(taskId: String) {
        val block = retryRegistry[taskId] ?: return
        viewModelScope.launch { block() }
    }

    fun clearCompletedTasks() {
        _processingState.update { state ->
            state.copy(tasks = state.tasks.filter { it.state == TaskState.RUNNING })
        }
    }

    // --- Existing Scanner, Vault & Compare Workflows ---

    fun selectMode(mode: VisionMode) {
        _scannerState.update { it.copy(selectedMode = mode, activePresetTitle = null) }
    }

    fun updateCustomPrompt(prompt: String) {
        _scannerState.update { it.copy(customPrompt = prompt) }
    }

    fun applyPreset(preset: VisionPreset) {
        activeScanJob?.cancel()
        _scannerState.value = ScannerUiState(
            selectedMode = preset.mode,
            customPrompt = preset.prompt,
            activePresetTitle = preset.title
        )
    }

    fun clearScannerSession() {
        activeScanJob?.cancel()
        _scannerState.update {
            ScannerUiState(
                selectedMode = it.selectedMode,
                customPrompt = if (it.selectedMode == VisionMode.CUSTOM) it.customPrompt else ""
            )
        }
    }

    fun analyzeCapturedBitmap(bitmap: Bitmap) = runVisionAnalysis(bitmap)

    fun analyzePickedImageUri(uri: Uri) {
        viewModelScope.launch {
            _scannerState.update {
                it.copy(
                    status = AnalysisStatus.Analyzing(0),
                    followUpTurns = emptyList(),
                    followUpError = null,
                    savedRecordId = null,
                    isSavedToVault = false
                )
            }
            val bitmap = ImageStorageHelper.loadScaledBitmapFromUri(getApplication(), uri)
            if (bitmap == null) {
                _scannerState.update {
                    it.copy(status = AnalysisStatus.Error("Unable to decode the selected image."))
                }
                return@launch
            }
            runVisionAnalysis(bitmap)
        }
    }

    fun retryCurrentAnalysis() {
        val currentBitmap = _scannerState.value.capturedBitmap ?: return
        runVisionAnalysis(currentBitmap)
    }

    private fun runVisionAnalysis(bitmap: Bitmap) {
        if (!_liveState.value.isOnline) {
            _scannerState.update {
                it.copy(
                    capturedBitmap = bitmap,
                    status = AnalysisStatus.Error("Internet disconnected. Online vision analysis requires internet.")
                )
            }
            return
        }
        activeScanJob?.cancel()
        val currentMode = _scannerState.value.selectedMode
        val promptSnapshot = _scannerState.value.customPrompt

        activeScanJob = viewModelScope.launch {
            val taskId = startTask("Image Analysis (${currentMode.label})", "Running Gemini Vision inspection") {
                runVisionAnalysis(bitmap)
            }
            _scannerState.update {
                it.copy(
                    capturedBitmap = bitmap,
                    savedImagePath = null,
                    savedRecordId = null,
                    isSavedToVault = false,
                    status = AnalysisStatus.Analyzing(0),
                    followUpTurns = emptyList(),
                    followUpError = null
                )
            }
            try {
                val result = aiRepository.analyzeImage(
                    bitmap = bitmap,
                    mode = currentMode,
                    customPrompt = promptSnapshot,
                    onCharCountProgress = { chars ->
                        _scannerState.update { state ->
                            if (state.status is AnalysisStatus.Analyzing) {
                                state.copy(status = AnalysisStatus.Analyzing(chars))
                            } else state
                        }
                    }
                )
                var savedId: Long? = null
                var imagePath: String? = null
                if (preferences.value.autoSaveVault) {
                    imagePath = ImageStorageHelper.saveBitmapToVault(getApplication(), bitmap)
                    val record = ScanRecord.fromAnalysisResult(
                        result = result,
                        modeId = currentMode.id,
                        promptUsed = promptSnapshot.ifBlank { currentMode.defaultPrompt },
                        imagePath = imagePath
                    )
                    savedId = scanRepository.saveScan(record)
                }
                _scannerState.update {
                    it.copy(
                        status = AnalysisStatus.Success(result),
                        savedImagePath = imagePath,
                        savedRecordId = savedId,
                        isSavedToVault = savedId != null
                    )
                }
                completeTask(taskId, "Analyzed: ${result.title}")
            } catch (e: TimeoutCancellationException) {
                val msg = "Vision analysis timed out. Please retry."
                failTask(taskId, msg)
                _scannerState.update { it.copy(status = AnalysisStatus.Error(msg)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = VisionMediaCoordinator.formatAiError(e)
                failTask(taskId, msg)
                _scannerState.update { it.copy(status = AnalysisStatus.Error(msg)) }
            }
        }
    }

    fun saveCurrentScanManually() {
        val state = _scannerState.value
        val bitmap = state.capturedBitmap ?: return
        val success = state.status as? AnalysisStatus.Success ?: return
        if (state.isSavedToVault) return
        viewModelScope.launch {
            val path = state.savedImagePath ?: ImageStorageHelper.saveBitmapToVault(getApplication(), bitmap)
            val record = ScanRecord.fromAnalysisResult(
                result = success.result,
                modeId = state.selectedMode.id,
                promptUsed = state.customPrompt.ifBlank { state.selectedMode.defaultPrompt },
                imagePath = path
            )
            val id = scanRepository.saveScan(record)
            _scannerState.update { it.copy(savedImagePath = path, savedRecordId = id, isSavedToVault = true) }
        }
    }

    fun sendScannerFollowUp(question: String) {
        val trimmed = question.trim()
        if (trimmed.isEmpty()) return
        val state = _scannerState.value
        val bitmap = state.capturedBitmap ?: return
        val analysis = (state.status as? AnalysisStatus.Success)?.result ?: return
        if (state.isFollowUpLoading) return

        val userTurn = ChatTurn("u_${System.currentTimeMillis()}", true, trimmed)
        val assistantTurnId = "m_${System.currentTimeMillis() + 1}"
        val priorTurns = state.followUpTurns
        _scannerState.update {
            it.copy(
                followUpTurns = priorTurns + userTurn + ChatTurn(assistantTurnId, false, "", isStreaming = true),
                isFollowUpLoading = true,
                followUpError = null
            )
        }
        viewModelScope.launch {
            try {
                val reply = aiRepository.sendFollowUpStream(bitmap, analysis, priorTurns, trimmed) { partial ->
                    _scannerState.update { current ->
                        current.copy(
                            followUpTurns = current.followUpTurns.map { t ->
                                if (t.id == assistantTurnId) t.copy(text = partial, isStreaming = true) else t
                            }
                        )
                    }
                }
                _scannerState.update { current ->
                    current.copy(
                        followUpTurns = current.followUpTurns.map { t ->
                            if (t.id == assistantTurnId) t.copy(text = reply, isStreaming = false) else t
                        },
                        isFollowUpLoading = false
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _scannerState.update { current ->
                    current.copy(
                        followUpTurns = current.followUpTurns.filterNot { it.id == assistantTurnId },
                        isFollowUpLoading = false,
                        followUpError = VisionMediaCoordinator.formatAiError(e)
                    )
                }
            }
        }
    }

    fun observeScan(id: Long) = scanRepository.observeScan(id)

    fun sendDetailFollowUp(record: ScanRecord, question: String) {
        val trimmed = question.trim()
        if (trimmed.isEmpty()) return
        val existing = _detailChatByScanId.value[record.id] ?: DetailChatState()
        if (existing.isLoading) return
        val userTurn = ChatTurn("du_${System.currentTimeMillis()}", true, trimmed)
        val assistantTurnId = "dm_${System.currentTimeMillis() + 1}"
        val priorTurns = existing.turns

        _detailChatByScanId.update { map ->
            map + (record.id to existing.copy(
                turns = priorTurns + userTurn + ChatTurn(assistantTurnId, false, "", isStreaming = true),
                isLoading = true,
                error = null
            ))
        }
        viewModelScope.launch {
            try {
                val bitmap = ImageStorageHelper.loadScaledBitmapFromFile(record.imagePath)
                    ?: throw IllegalStateException("Saved image file is unavailable.")
                val reply = aiRepository.sendFollowUpStream(bitmap, record.toAnalysisResult(), priorTurns, trimmed) { partial ->
                    _detailChatByScanId.update { map ->
                        val cur = map[record.id] ?: DetailChatState()
                        map + (record.id to cur.copy(
                            turns = cur.turns.map { t -> if (t.id == assistantTurnId) t.copy(text = partial) else t }
                        ))
                    }
                }
                _detailChatByScanId.update { map ->
                    val cur = map[record.id] ?: DetailChatState()
                    map + (record.id to cur.copy(
                        turns = cur.turns.map { t -> if (t.id == assistantTurnId) t.copy(text = reply, isStreaming = false) else t },
                        isLoading = false
                    ))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _detailChatByScanId.update { map ->
                    val cur = map[record.id] ?: DetailChatState()
                    map + (record.id to cur.copy(
                        turns = cur.turns.filterNot { it.id == assistantTurnId },
                        isLoading = false,
                        error = VisionMediaCoordinator.formatAiError(e)
                    ))
                }
            }
        }
    }

    fun updateVaultQuery(query: String) {
        _vaultQuery.value = query
    }

    fun updateVaultModeFilter(mode: VisionMode?) {
        _vaultModeFilter.value = mode
    }

    fun toggleStarred(record: ScanRecord) {
        viewModelScope.launch { scanRepository.toggleStarred(record.id, record.isStarred) }
    }

    fun deleteScan(record: ScanRecord) {
        viewModelScope.launch { scanRepository.deleteScan(record) }
    }

    fun setCompareImageUri(slot: Int, uri: Uri) {
        viewModelScope.launch {
            val bitmap = ImageStorageHelper.loadScaledBitmapFromUri(getApplication(), uri)
            if (bitmap == null) {
                _compareState.update { it.copy(status = CompareStatus.Error("Unable to decode selected image.")) }
                return@launch
            }
            _compareState.update { state ->
                if (slot == 1) state.copy(firstBitmap = bitmap, status = CompareStatus.Idle)
                else state.copy(secondBitmap = bitmap, status = CompareStatus.Idle)
            }
        }
    }

    fun updateComparePrompt(prompt: String) {
        _compareState.update { it.copy(prompt = prompt) }
    }

    fun runImageComparison() {
        val state = _compareState.value
        val first = state.firstBitmap ?: return
        val second = state.secondBitmap ?: return
        activeCompareJob?.cancel()
        activeCompareJob = viewModelScope.launch {
            _compareState.update { it.copy(status = CompareStatus.Loading) }
            try {
                val full = aiRepository.compareImagesStream(first, second, state.prompt) { partial ->
                    _compareState.update { it.copy(status = CompareStatus.Streaming(partial)) }
                }
                _compareState.update { it.copy(status = CompareStatus.Success(full)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _compareState.update { it.copy(status = CompareStatus.Error(VisionMediaCoordinator.formatAiError(e))) }
            }
        }
    }

    fun clearCompare() {
        activeCompareJob?.cancel()
        _compareState.value = CompareUiState()
    }

    // --- Settings Preferences ---
    fun setShowReticleGrid(enabled: Boolean) = viewModelScope.launch { scanRepository.setShowReticleGrid(enabled) }
    fun setShowDetectionOverlay(enabled: Boolean) = viewModelScope.launch { scanRepository.setShowDetectionOverlay(enabled) }
    fun setCameraPreviewEnabled(enabled: Boolean) = viewModelScope.launch { scanRepository.setCameraPreviewEnabled(enabled) }
    fun setPreferFrontCamera(enabled: Boolean) = viewModelScope.launch { scanRepository.setPreferFrontCamera(enabled) }
    fun setCameraResolutionLabel(label: String) = viewModelScope.launch { scanRepository.setCameraResolutionLabel(label) }
    fun setAutoSaveVault(enabled: Boolean) = viewModelScope.launch { scanRepository.setAutoSaveVault(enabled) }
    fun setSaveOriginalEvidence(enabled: Boolean) = viewModelScope.launch { scanRepository.setSaveOriginalEvidence(enabled) }
    fun setSaveAnnotatedOverlay(enabled: Boolean) = viewModelScope.launch { scanRepository.setSaveAnnotatedOverlay(enabled) }
    fun setSaveReportsAutomatically(enabled: Boolean) = viewModelScope.launch { scanRepository.setSaveReportsAutomatically(enabled) }
    fun setConfidenceThreshold(value: Float) = viewModelScope.launch { scanRepository.setConfidenceThreshold(value) }
    fun setFrameIntervalMs(ms: Int) = viewModelScope.launch { scanRepository.setFrameIntervalMs(ms) }
    fun setResponseDetail(detail: AiResponseDetail) = viewModelScope.launch { scanRepository.setResponseDetail(detail) }
    fun setEnableOnlineImageMatching(enabled: Boolean) = viewModelScope.launch { scanRepository.setEnableOnlineImageMatching(enabled) }
    fun setCloudDataConsent(enabled: Boolean) = viewModelScope.launch { scanRepository.setCloudDataConsent(enabled) }
    fun setFaceRecognitionConsent(enabled: Boolean) = viewModelScope.launch { scanRepository.setFaceRecognitionConsent(enabled) }
    fun setThemeMode(mode: AppThemeMode) = viewModelScope.launch { scanRepository.setThemeMode(mode) }
    fun setNotificationsEnabled(enabled: Boolean) = viewModelScope.launch { scanRepository.setNotificationsEnabled(enabled) }

    override fun onCleared() {
        super.onCleared()
        connectivityMonitor.unregister()
    }
}
