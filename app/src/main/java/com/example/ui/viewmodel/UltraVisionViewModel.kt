package com.example.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.VisionAiRepository
import com.example.data.local.AppDatabase
import com.example.data.local.ImageStorageHelper
import com.example.data.local.ScanRecord
import com.example.data.repository.ScanRepository
import com.example.data.repository.VisionPreferences
import com.example.model.ChatTurn
import com.example.model.VisionAnalysisResult
import com.example.model.VisionMode
import com.example.model.VisionPreset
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
    val followUpError: String? = null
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

class UltraVisionViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getInstance(application)
    private val scanRepository = ScanRepository(application, database.scanDao())
    private val aiRepository = VisionAiRepository()

    private var activeScanJob: Job? = null
    private var activeCompareJob: Job? = null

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

    val filteredVaultScans: StateFlow<List<ScanRecord>> = combine(
        scanRepository.allScans,
        _vaultQuery,
        _vaultModeFilter
    ) { scans, query, filterMode ->
        val normalizedQuery = query.trim().lowercase()
        scans.filter { record ->
            val matchesMode = filterMode == null || record.modeId == filterMode.id
            val matchesQuery = normalizedQuery.isEmpty() ||
                record.title.lowercase().contains(normalizedQuery) ||
                record.summary.lowercase().contains(normalizedQuery) ||
                record.category.lowercase().contains(normalizedQuery) ||
                record.extractedText.lowercase().contains(normalizedQuery)
            matchesMode && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun selectMode(mode: VisionMode) {
        _scannerState.update {
            it.copy(
                selectedMode = mode,
                activePresetTitle = null
            )
        }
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

    fun analyzeCapturedBitmap(bitmap: Bitmap) {
        runVisionAnalysis(bitmap)
    }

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
                    it.copy(
                        status = AnalysisStatus.Error("Unable to decode the selected image. Please try another photo.")
                    )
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
        activeScanJob?.cancel()
        val currentMode = _scannerState.value.selectedMode
        val promptSnapshot = _scannerState.value.customPrompt

        activeScanJob = viewModelScope.launch {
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
                            } else {
                                state
                            }
                        }
                    }
                )

                var savedId: Long? = null
                var imagePath: String? = null
                val autoSave = preferences.value.autoSaveVault
                if (autoSave) {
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
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Vision analysis timed out", e)
                _scannerState.update {
                    it.copy(
                        status = AnalysisStatus.Error(
                            "Vision analysis timed out after waiting for a response. Please check your connection and retry."
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Vision analysis failed", e)
                _scannerState.update {
                    it.copy(
                        status = AnalysisStatus.Error(
                            e.localizedMessage ?: "Failed to analyze image."
                        )
                    )
                }
            }
        }
    }

    fun saveCurrentScanManually() {
        val state = _scannerState.value
        val bitmap = state.capturedBitmap ?: return
        val success = state.status as? AnalysisStatus.Success ?: return
        if (state.isSavedToVault) return

        viewModelScope.launch {
            try {
                val path = state.savedImagePath
                    ?: ImageStorageHelper.saveBitmapToVault(getApplication(), bitmap)
                val record = ScanRecord.fromAnalysisResult(
                    result = success.result,
                    modeId = state.selectedMode.id,
                    promptUsed = state.customPrompt.ifBlank { state.selectedMode.defaultPrompt },
                    imagePath = path
                )
                val id = scanRepository.saveScan(record)
                _scannerState.update {
                    it.copy(savedImagePath = path, savedRecordId = id, isSavedToVault = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save scan manually", e)
            }
        }
    }

    fun sendScannerFollowUp(question: String) {
        val trimmed = question.trim()
        if (trimmed.isEmpty()) return
        val state = _scannerState.value
        val bitmap = state.capturedBitmap ?: return
        val analysis = (state.status as? AnalysisStatus.Success)?.result ?: return
        if (state.isFollowUpLoading) return

        val userTurn = ChatTurn(id = "u_${System.currentTimeMillis()}", isUser = true, text = trimmed)
        val assistantTurnId = "m_${System.currentTimeMillis() + 1}"
        val priorTurns = state.followUpTurns

        _scannerState.update {
            it.copy(
                followUpTurns = priorTurns + userTurn + ChatTurn(
                    id = assistantTurnId,
                    isUser = false,
                    text = "",
                    isStreaming = true
                ),
                isFollowUpLoading = true,
                followUpError = null
            )
        }

        viewModelScope.launch {
            try {
                val reply = aiRepository.sendFollowUpStream(
                    bitmap = bitmap,
                    initialAnalysis = analysis,
                    historyTurns = priorTurns,
                    question = trimmed,
                    onPartialText = { partial ->
                        _scannerState.update { current ->
                            current.copy(
                                followUpTurns = current.followUpTurns.map { turn ->
                                    if (turn.id == assistantTurnId) {
                                        turn.copy(text = partial, isStreaming = true)
                                    } else {
                                        turn
                                    }
                                }
                            )
                        }
                    }
                )
                _scannerState.update { current ->
                    current.copy(
                        followUpTurns = current.followUpTurns.map { turn ->
                            if (turn.id == assistantTurnId) {
                                turn.copy(text = reply, isStreaming = false)
                            } else {
                                turn
                            }
                        },
                        isFollowUpLoading = false
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Follow-up chat timed out", e)
                _scannerState.update { current ->
                    current.copy(
                        followUpTurns = current.followUpTurns.filterNot { it.id == assistantTurnId },
                        isFollowUpLoading = false,
                        followUpError = "Follow-up request timed out. Please try again."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Follow-up chat failed", e)
                _scannerState.update { current ->
                    current.copy(
                        followUpTurns = current.followUpTurns.filterNot { it.id == assistantTurnId },
                        isFollowUpLoading = false,
                        followUpError = e.localizedMessage ?: "Failed to answer follow-up."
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

        val userTurn = ChatTurn(id = "du_${System.currentTimeMillis()}", isUser = true, text = trimmed)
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
                    ?: throw IllegalStateException("Saved image file is no longer available.")
                val reply = aiRepository.sendFollowUpStream(
                    bitmap = bitmap,
                    initialAnalysis = record.toAnalysisResult(),
                    historyTurns = priorTurns,
                    question = trimmed,
                    onPartialText = { partial ->
                        _detailChatByScanId.update { map ->
                            val current = map[record.id] ?: DetailChatState()
                            map + (record.id to current.copy(
                                turns = current.turns.map { t ->
                                    if (t.id == assistantTurnId) t.copy(text = partial, isStreaming = true) else t
                                }
                            ))
                        }
                    }
                )
                _detailChatByScanId.update { map ->
                    val current = map[record.id] ?: DetailChatState()
                    map + (record.id to current.copy(
                        turns = current.turns.map { t ->
                            if (t.id == assistantTurnId) t.copy(text = reply, isStreaming = false) else t
                        },
                        isLoading = false
                    ))
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Detail follow-up timed out", e)
                _detailChatByScanId.update { map ->
                    val current = map[record.id] ?: DetailChatState()
                    map + (record.id to current.copy(
                        turns = current.turns.filterNot { it.id == assistantTurnId },
                        isLoading = false,
                        error = "Request timed out. Please try again."
                    ))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Detail follow-up failed", e)
                _detailChatByScanId.update { map ->
                    val current = map[record.id] ?: DetailChatState()
                    map + (record.id to current.copy(
                        turns = current.turns.filterNot { it.id == assistantTurnId },
                        isLoading = false,
                        error = e.localizedMessage ?: "Follow-up failed."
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
        viewModelScope.launch {
            scanRepository.toggleStarred(record.id, record.isStarred)
        }
    }

    fun deleteScan(record: ScanRecord) {
        viewModelScope.launch {
            scanRepository.deleteScan(record)
        }
    }

    fun setCompareImageUri(slot: Int, uri: Uri) {
        viewModelScope.launch {
            val bitmap = ImageStorageHelper.loadScaledBitmapFromUri(getApplication(), uri)
            if (bitmap == null) {
                _compareState.update {
                    it.copy(status = CompareStatus.Error("Unable to decode selected image."))
                }
                return@launch
            }
            _compareState.update { state ->
                if (slot == 1) {
                    state.copy(firstBitmap = bitmap, status = CompareStatus.Idle)
                } else {
                    state.copy(secondBitmap = bitmap, status = CompareStatus.Idle)
                }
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
                val full = aiRepository.compareImagesStream(
                    firstBitmap = first,
                    secondBitmap = second,
                    comparisonPrompt = state.prompt,
                    onPartialText = { partial ->
                        _compareState.update { it.copy(status = CompareStatus.Streaming(partial)) }
                    }
                )
                _compareState.update { it.copy(status = CompareStatus.Success(full)) }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Image comparison timed out", e)
                _compareState.update {
                    it.copy(status = CompareStatus.Error("Comparison timed out. Please try again."))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Image comparison failed", e)
                _compareState.update {
                    it.copy(status = CompareStatus.Error(e.localizedMessage ?: "Comparison failed."))
                }
            }
        }
    }

    fun clearCompare() {
        activeCompareJob?.cancel()
        _compareState.value = CompareUiState()
    }

    fun setShowReticleGrid(enabled: Boolean) {
        viewModelScope.launch { scanRepository.setShowReticleGrid(enabled) }
    }

    fun setAutoSaveVault(enabled: Boolean) {
        viewModelScope.launch { scanRepository.setAutoSaveVault(enabled) }
    }
}
