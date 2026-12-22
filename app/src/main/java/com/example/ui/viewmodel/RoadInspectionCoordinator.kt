package com.example.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.util.Log
import com.example.ai.VisionAiRepository
import com.example.ai.offline.OfflineRoadSurfaceAnalyzer
import com.example.data.local.ComplaintEntity
import com.example.data.local.ImageStorageHelper
import com.example.data.local.RoadDamageEntity
import com.example.data.local.RoadInspectionDao
import com.example.data.local.VehicleDamageEntity
import com.example.data.repository.RoadInspectionRepository
import com.example.data.repository.ScanRepository
import com.example.data.repository.VisionPreferences
import com.example.engine.GovernmentAuthorityResolver
import com.example.engine.RoadGeoUtils
import com.example.engine.RoadPdfReportGenerator
import com.example.model.AiProcessingMode
import com.example.model.ComplaintStatus
import com.example.model.EvidenceCategory
import com.example.model.GpsReading
import com.example.model.GpsTrackingStatus
import com.example.model.RawRoadDamageDetection
import com.example.model.ReportCategory
import com.example.model.RoadDamageSeverity
import com.example.model.RoadDamageType
import com.example.network.RoadLocationTracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "RoadInspectionCoord"

internal class RoadInspectionCoordinator(
    private val app: Application,
    private val scope: CoroutineScope,
    private val repository: RoadInspectionRepository,
    private val dao: RoadInspectionDao,
    private val scanRepository: ScanRepository,
    private val aiRepository: VisionAiRepository,
    private val locationTracker: RoadLocationTracker,
    private val isOnlineProvider: () -> Boolean,
    private val prefsProvider: () -> VisionPreferences,
    private val trackTaskStart: (title: String, stage: String, retryBlock: suspend () -> Unit) -> String,
    private val trackTaskSuccess: (id: String, stage: String) -> Unit,
    private val trackTaskFail: (id: String, error: String) -> Unit
) {
    private val _roadState = MutableStateFlow(RoadScanUiState())
    val roadState: StateFlow<RoadScanUiState> = _roadState.asStateFlow()

    private var activeFrameJob: Job? = null
    private val routeBuffer = mutableListOf<GpsReading>()

    init {
        scope.launch {
            locationTracker.gpsStatus.collect { status ->
                _roadState.update { it.copy(gpsStatus = status) }
            }
        }
        scope.launch {
            locationTracker.latestReading.collect { reading ->
                _roadState.update { it.copy(latestGps = reading) }
            }
        }
    }

    fun syncPreferences(prefs: VisionPreferences) {
        _roadState.update { state ->
            state.copy(
                isRoadScanEnabled = prefs.roadScanEnabled,
                gpsStatus = if (!prefs.roadScanEnabled) {
                    GpsTrackingStatus.GPS_INACTIVE
                } else {
                    state.gpsStatus
                }
            )
        }
        if (!prefs.roadScanEnabled && _roadState.value.isTripActive) {
            stopRoadTripAndCompile(generateComplaintIfAuto = false)
        }
    }

    fun setRoadScanEnabled(enabled: Boolean) {
        scope.launch {
            scanRepository.setRoadScanEnabled(enabled)
            if (enabled) {
                refreshGpsBindingIfPermitted()
                _roadState.update {
                    it.copy(
                        isRoadScanEnabled = true,
                        liveRoadCondition = "Road Scan Armed — Start Inspection when ready",
                        lastError = null
                    )
                }
            } else {
                locationTracker.stopTracking()
                activeFrameJob?.cancel()
                _roadState.update {
                    it.copy(
                        isRoadScanEnabled = false,
                        isTripActive = false,
                        isTripPaused = false,
                        liveRoadBoxes = emptyList(),
                        liveRoadCondition = "Road Scan OFF",
                        gpsStatus = GpsTrackingStatus.GPS_INACTIVE
                    )
                }
            }
        }
    }

    fun refreshGpsBindingIfPermitted() {
        val state = _roadState.value
        if (!state.isRoadScanEnabled) return
        if (!locationTracker.hasLocationPermission()) {
            _roadState.update { it.copy(gpsStatus = GpsTrackingStatus.GPS_PERMISSION_REQUIRED) }
            return
        }
        if (state.isTripActive && !state.isTripPaused) {
            locationTracker.startForegroundTracking { reading -> onGpsUpdate(reading) }
        } else {
            // Confirm permission is active even before trip begins
            locationTracker.startForegroundTracking { reading -> onGpsUpdate(reading) }
            if (!state.isTripActive) {
                locationTracker.stopTracking()
                _roadState.update { it.copy(gpsStatus = GpsTrackingStatus.GPS_INACTIVE) }
            }
        }
    }

    fun startRoadTrip(title: String = "Road Inspection Trip") {
        if (!_roadState.value.isRoadScanEnabled) {
            _roadState.update { it.copy(lastError = "Turn Road Scan AI ON before starting an inspection trip.") }
            return
        }
        if (!locationTracker.hasLocationPermission()) {
            _roadState.update {
                it.copy(
                    gpsStatus = GpsTrackingStatus.GPS_PERMISSION_REQUIRED,
                    lastError = "Location permission is required for GPS-pinned road damage reporting."
                )
            }
            return
        }
        scope.launch {
            routeBuffer.clear()
            val trip = repository.startNewTrip(title)
            _roadState.update {
                it.copy(
                    isTripActive = true,
                    isTripPaused = false,
                    activeTrip = trip,
                    routePoints = emptyList(),
                    liveRoadBoxes = emptyList(),
                    liveRoadCondition = "Scanning road surface…",
                    tripDistanceKm = 0.0,
                    tripMajorCount = 0,
                    tripMinorCount = 0,
                    tripEstimatedCost = 0.0,
                    lastSavedPinMessage = null,
                    lastError = null,
                    complaintStatusBanner = null
                )
            }
            locationTracker.startForegroundTracking { reading -> onGpsUpdate(reading) }
        }
    }

    fun pauseRoadTrip() {
        if (!_roadState.value.isTripActive) return
        locationTracker.stopTracking()
        _roadState.update {
            it.copy(
                isTripPaused = true,
                liveRoadCondition = "Road Inspection Paused"
            )
        }
    }

    fun resumeRoadTrip() {
        if (!_roadState.value.isTripActive) return
        _roadState.update {
            it.copy(
                isTripPaused = false,
                liveRoadCondition = "Scanning road surface…",
                lastError = null
            )
        }
        locationTracker.startForegroundTracking { reading -> onGpsUpdate(reading) }
    }

    private fun onGpsUpdate(reading: GpsReading) {
        if (!_roadState.value.isTripActive || _roadState.value.isTripPaused) return
        val last = routeBuffer.lastOrNull()
        val movedEnough = last == null ||
            RoadGeoUtils.distanceMeters(last.latitude, last.longitude, reading.latitude, reading.longitude) >= 4.0
        if (movedEnough) {
            routeBuffer.add(reading)
            val distKm = RoadGeoUtils.computeRouteDistanceKm(routeBuffer)
            _roadState.update {
                it.copy(
                    latestGps = reading,
                    routePoints = routeBuffer.toList(),
                    tripDistanceKm = distKm
                )
            }
        }
    }

    fun processRoadFrame(bitmap: Bitmap) {
        val state = _roadState.value
        val prefs = prefsProvider()
        if (!state.isRoadScanEnabled || !state.isTripActive || state.isTripPaused) return
        if (activeFrameJob?.isActive == true) return
        val activeTrip = state.activeTrip ?: return

        activeFrameJob = scope.launch {
            val useOnline = isOnlineProvider() &&
                prefs.cloudDataConsent &&
                prefs.aiProcessingMode != AiProcessingMode.OFFLINE_ONLY

            _roadState.update { it.copy(isAnalyzingFrame = true, lastError = null) }
            val taskId = trackTaskStart(
                "Road Scan AI",
                if (useOnline) "Inspecting road surface via Gemini Vision" else "Pre-screening road surface offline"
            ) {
                processRoadFrame(bitmap)
            }
            try {
                val (conditionText, hazards, isOfflineRun) = if (useOnline) {
                    val payload = aiRepository.detectRoadDamage(
                        bitmap = bitmap,
                        confidenceThreshold = prefs.confidenceThreshold,
                        majorOnly = prefs.roadTripMajorOnly
                    )
                    Triple(payload.roadSurfaceCondition, payload.hazards, false)
                } else {
                    val anomalies = OfflineRoadSurfaceAnalyzer.scanLowerRoadRoi(bitmap)
                    val mapped = anomalies.map { anom ->
                        RawRoadDamageDetection(
                            damageType = RoadDamageType.UNCONFIRMED_SURFACE_ANOMALY,
                            severity = RoadDamageSeverity.MEDIUM,
                            confidence = anom.anomalyScore,
                            box = anom.box,
                            description = anom.note,
                            estimatedDimensionsNote = "Offline pixel basin/edge anomaly — requires verification.",
                            safetyRiskNote = "Unconfirmed road surface irregularity",
                            isMajorHazard = false,
                            isUncertain = true
                        )
                    }
                    Triple(
                        if (mapped.isEmpty()) "Offline Surface Screened (No high-contrast basins)" else "Offline Surface Anomaly Pre-Screened (Unconfirmed)",
                        mapped,
                        true
                    )
                }

                val overlays = hazards.mapIndexed { idx, h ->
                    RoadLiveOverlayBox(
                        detectionId = "LIVE-${idx + 1}",
                        label = "${h.damageType.label}${if (h.isUncertain) " (?)" else ""}",
                        severity = h.severity,
                        confidence = h.confidence,
                        box = h.box,
                        isMajorHazard = h.isMajorHazard,
                        isUncertain = h.isUncertain
                    )
                }

                val gps = _roadState.value.latestGps ?: locationTracker.latestReading.value
                var newSavedCount = 0
                if (gps != null && hazards.isNotEmpty()) {
                    val existingTripDamages = dao.getDamagesForTripSnapshot(activeTrip.tripId)
                    for (hazard in hazards) {
                        val shouldSave = hazard.isMajorHazard || !prefs.roadTripMajorOnly || isOfflineRun
                        if (!shouldSave) continue
                        val originalPath = ImageStorageHelper.saveBitmapToEvidence(app, bitmap, "road_orig")
                        val annotatedBmp = renderRoadHazardBitmap(bitmap, listOf(hazard))
                        val annotatedPath = ImageStorageHelper.saveBitmapToEvidence(app, annotatedBmp, "road_ai")
                        if (annotatedBmp !== bitmap) annotatedBmp.recycle()

                        val saved = repository.recordRoadDamage(
                            tripId = activeTrip.tripId,
                            raw = hazard,
                            gps = gps,
                            originalImagePath = originalPath,
                            annotatedImagePath = annotatedPath,
                            isOfflineRecord = isOfflineRun || !isOnlineProvider(),
                            existingTripDamages = existingTripDamages
                        )
                        if (saved != null) {
                            newSavedCount++
                            scanRepository.saveEvidence(
                                title = "${saved.damageLabel} (${saved.severity})",
                                category = EvidenceCategory.ROAD_DAMAGE,
                                filePath = annotatedPath,
                                originalFilePath = originalPath,
                                mimeType = "image/jpeg",
                                summary = "GPS ${"%.5f".format(gps.latitude)}, ${"%.5f".format(gps.longitude)} · Est ${saved.currencySymbol}${"%,.0f".format(saved.estimatedCost)}",
                                reportDetails = "${saved.description}\nAuthority: ${saved.authorityName}",
                                detectedObjectsSummary = saved.damageLabel,
                                confidenceSummary = "${(saved.confidence * 100).toInt()}%",
                                providerName = if (isOfflineRun) "Offline Road Pre-Screener" else "Gemini AI Logic",
                                modelName = if (isOfflineRun) "Lower-ROI Texture Analyzer" else "gemini-4-hydrogen",
                                processingMode = prefs.aiProcessingMode.label
                            )
                        }
                    }
                } else if (hazards.isNotEmpty() && gps == null) {
                    _roadState.update {
                        it.copy(lastError = "Road damage detected visually, waiting for verified GPS lock before logging pin.")
                    }
                }

                val updatedDamages = dao.getDamagesForTripSnapshot(activeTrip.tripId)
                _roadState.update {
                    it.copy(
                        isAnalyzingFrame = false,
                        liveRoadCondition = conditionText,
                        liveRoadBoxes = overlays,
                        tripMajorCount = updatedDamages.count { d -> d.isMajorDamage },
                        tripMinorCount = updatedDamages.count { d -> !d.isMajorDamage },
                        tripEstimatedCost = updatedDamages.filter { d -> d.isMajorDamage }.sumOf { d -> d.estimatedCost },
                        currencySymbol = updatedDamages.firstOrNull()?.currencySymbol ?: "₹",
                        lastSavedPinMessage = if (newSavedCount > 0) {
                            "Pinned $newSavedCount road damage report(s) at ${"%.5f".format(gps?.latitude ?: 0.0)}, ${"%.5f".format(gps?.longitude ?: 0.0)}"
                        } else if (gps == null && hazards.isNotEmpty()) {
                            "Awaiting real GPS coordinates to save damage pin"
                        } else {
                            it.lastSavedPinMessage
                        }
                    )
                }
                trackTaskSuccess(taskId, "$conditionText (${hazards.size} box(es))")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = VisionMediaCoordinator.formatAiError(e)
                Log.w(TAG, "Road scan frame error: $msg")
                trackTaskFail(taskId, msg)
                _roadState.update { it.copy(isAnalyzingFrame = false, lastError = msg) }
            }
        }
    }

    fun stopRoadTripAndCompile(generateComplaintIfAuto: Boolean = true) {
        val activeTrip = _roadState.value.activeTrip ?: return
        locationTracker.stopTracking()
        activeFrameJob?.cancel()

        scope.launch {
            val taskId = trackTaskStart("Compile Road Inspection Report", "Generating PDF & Complaint Package") {
                stopRoadTripAndCompile(generateComplaintIfAuto)
            }
            try {
                val damages = dao.getDamagesForTripSnapshot(activeTrip.tripId)
                val majorDamages = damages.filter { it.isMajorDamage }
                val lead = majorDamages.firstOrNull() ?: damages.firstOrNull()
                val authority = GovernmentAuthorityResolver.resolveForRoad(
                    roadName = lead?.roadName.orEmpty(),
                    cityRegion = lead?.cityRegion.orEmpty(),
                    countryCode = lead?.countryCode.orEmpty(),
                    dominantDamageGroup = lead?.damageGroup?.let {
                        runCatching { com.example.model.RoadDamageGroup.valueOf(it) }.getOrNull()
                    }
                )
                val pdfPath = RoadPdfReportGenerator.generateTripPdfReport(
                    context = app,
                    trip = activeTrip.copy(distanceKm = RoadGeoUtils.computeRouteDistanceKm(routeBuffer)),
                    damages = damages,
                    routePoints = routeBuffer.toList(),
                    authority = authority
                )
                val finished = repository.finishTrip(
                    trip = activeTrip,
                    routePoints = routeBuffer.toList(),
                    damages = damages,
                    pdfPath = pdfPath
                )

                scanRepository.saveReport(
                    category = ReportCategory.ROAD_INSPECTION,
                    title = "Road Inspection ${finished.tripId} (${majorDamages.size} Major)",
                    summary = "${"%.2f".format(finished.distanceKm)} km · Est. ${finished.currencySymbol}${"%,.0f".format(finished.totalEstimatedCost)}",
                    detailsBody = "PDF Saved: $pdfPath\nAuthority: ${authority.departmentName}",
                    sourceReferences = pdfPath
                )

                var complaintNotice: String? = null
                if (majorDamages.isNotEmpty()) {
                    val prefs = prefsProvider()
                    val complaint = repository.prepareComplaintPackage(
                        trip = finished,
                        majorDamages = majorDamages,
                        pdfPath = pdfPath,
                        customEndpointUrl = prefs.verifiedComplaintApiUrl
                    )
                    if (generateComplaintIfAuto && prefs.autoGovernmentComplaint && isOnlineProvider()) {
                        val res = repository.submitComplaintToVerifiedEndpoint(complaint)
                        complaintNotice = res.message
                    } else {
                        complaintNotice = "Complaint package ${complaint.complaintRef} prepared (${majorDamages.size} major hazard(s)). Review in Complaint Center."
                    }
                } else {
                    complaintNotice = "Trip completed. No major qualifying road hazards found — PDF archived cleanly."
                }

                _roadState.update {
                    it.copy(
                        isTripActive = false,
                        isTripPaused = false,
                        activeTrip = finished,
                        lastCompiledPdfPath = pdfPath,
                        complaintStatusBanner = complaintNotice,
                        liveRoadCondition = "Inspection Completed"
                    )
                }
                trackTaskSuccess(taskId, "PDF & complaint compiled for ${finished.tripId}")
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Failed compiling road trip PDF"
                trackTaskFail(taskId, msg)
                _roadState.update { it.copy(isTripActive = false, lastError = msg) }
            }
        }
    }

    fun correctDamage(damage: RoadDamageEntity, newType: RoadDamageType, markFalsePositive: Boolean) {
        scope.launch {
            repository.correctDamageClassification(damage, newType, markFalsePositive)
        }
    }

    fun deleteDamage(damageId: Long) {
        scope.launch {
            dao.deleteDamageById(damageId)
        }
    }

    fun submitComplaintViaApi(complaint: ComplaintEntity) {
        scope.launch {
            val res = repository.submitComplaintToVerifiedEndpoint(complaint)
            _roadState.update { it.copy(complaintStatusBanner = res.message) }
        }
    }

    fun confirmPortalSubmission(complaint: ComplaintEntity, officialRef: String, status: ComplaintStatus) {
        scope.launch {
            repository.recordManualPortalConfirmation(complaint, officialRef, status)
            _roadState.update {
                it.copy(complaintStatusBanner = "Recorded official reference $officialRef (${status.label}).")
            }
        }
    }

    fun prepareManualComplaintForTrip(tripId: String) {
        scope.launch {
            val trip = dao.getTripById(tripId) ?: return@launch
            val damages = dao.getDamagesForTripSnapshot(tripId)
            val major = damages.filter { it.isMajorDamage }.ifEmpty { damages }
            if (major.isEmpty()) {
                _roadState.update { it.copy(complaintStatusBanner = "No road damage detections found for $tripId.") }
                return@launch
            }
            val prepared = repository.prepareComplaintPackage(
                trip = trip,
                majorDamages = major,
                pdfPath = trip.pdfReportPath,
                customEndpointUrl = prefsProvider().verifiedComplaintApiUrl
            )
            _roadState.update {
                it.copy(complaintStatusBanner = "Prepared ${prepared.complaintRef} for ${prepared.departmentName}.")
            }
        }
    }

    fun syncPendingOfflineRecords(onDone: (Int) -> Unit = {}) {
        if (!isOnlineProvider() || _roadState.value.isSyncingOffline) return
        scope.launch {
            _roadState.update { it.copy(isSyncingOffline = true) }
            val count = repository.syncPendingRecords()
            _roadState.update {
                it.copy(
                    isSyncingOffline = false,
                    complaintStatusBanner = if (count > 0) "Synced $count queued offline road report(s) preserving original GPS & timestamps." else it.complaintStatusBanner
                )
            }
            onDone(count)
        }
    }

    fun logVehicleDamage(
        registrationNumber: String,
        tyreDamage: String,
        rimDamage: String,
        suspensionDamage: String,
        otherNotes: String,
        claimAmount: Double,
        photoUri: Uri?,
        invoiceUri: Uri?
    ) {
        scope.launch {
            val photoPath = photoUri?.let {
                ImageStorageHelper.loadScaledBitmapFromUri(app, it)?.let { bmp ->
                    ImageStorageHelper.saveBitmapToEvidence(app, bmp, "vehicle_dmg")
                }
            }
            val invoicePath = invoiceUri?.let {
                ImageStorageHelper.copyUploadedFileToLocal(app, it, "pdf_or_img")
            }.orEmpty()
            val gps = _roadState.value.latestGps
            val photosJson = if (photoPath != null) "[\"$photoPath\"]" else "[]"

            repository.recordVehicleDamage(
                VehicleDamageEntity(
                    registrationNumber = registrationNumber.trim().ifBlank { "UNSPECIFIED" },
                    damageDateMillis = System.currentTimeMillis(),
                    latitude = gps?.latitude,
                    longitude = gps?.longitude,
                    tyreDamage = tyreDamage.trim(),
                    rimDamage = rimDamage.trim(),
                    suspensionDamage = suspensionDamage.trim(),
                    otherDamageNotes = otherNotes.trim(),
                    photoPathsJson = photosJson,
                    invoicePath = invoicePath,
                    estimatedClaimAmount = claimAmount,
                    currencySymbol = _roadState.value.currencySymbol,
                    claimStatus = "RECORDED"
                )
            )
            if (photoPath != null) {
                scanRepository.saveEvidence(
                    title = "Vehicle Damage (${registrationNumber.ifBlank { "Claim" }})",
                    category = EvidenceCategory.VEHICLE_DAMAGE,
                    filePath = photoPath,
                    summary = "Est. Claim: ${_roadState.value.currencySymbol}$claimAmount",
                    reportDetails = "Tyre: $tyreDamage | Rim: $rimDamage | Suspension: $suspensionDamage | Notes: $otherNotes"
                )
            }
        }
    }

    fun recordVerifiedCompensation(amount: Double, reference: String, note: String) {
        scope.launch {
            repository.recordVerifiedCompensationPayout(
                amount = amount,
                currencySymbol = _roadState.value.currencySymbol,
                paymentReference = reference,
                description = note.ifBlank { "Verified government/insurance claim settlement" }
            )
        }
    }

    fun exportBackupJson(onUriReady: (Uri) -> Unit) {
        scope.launch {
            val uri = repository.exportBackupJsonUri() ?: return@launch
            onUriReady(uri)
        }
    }

    fun shutdown() {
        locationTracker.stopTracking()
        activeFrameJob?.cancel()
    }

    private fun renderRoadHazardBitmap(original: Bitmap, hazards: List<RawRoadDamageDetection>): Bitmap {
        val copy = original.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(copy)
        val w = copy.width.toFloat()
        val h = copy.height.toFloat()
        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (minOf(w, h) * 0.007f).coerceAtLeast(4f)
        }
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (minOf(w, h) * 0.028f).coerceIn(22f, 40f)
            isFakeBoldText = true
        }
        hazards.forEach { hz ->
            val col = when (hz.severity) {
                RoadDamageSeverity.CRITICAL -> Color.rgb(239, 68, 68)
                RoadDamageSeverity.HIGH -> Color.rgb(249, 115, 22)
                RoadDamageSeverity.MEDIUM -> Color.rgb(245, 158, 11)
                RoadDamageSeverity.LOW -> Color.rgb(56, 189, 248)
            }
            boxPaint.color = col
            bgPaint.color = Color.argb(220, Color.red(col), Color.green(col), Color.blue(col))
            val rect = RectF(hz.box.left * w, hz.box.top * h, hz.box.right * w, hz.box.bottom * h)
            canvas.drawRoundRect(rect, 10f, 10f, boxPaint)
            val txt = "${hz.damageType.label} [${hz.severity.name}] ${(hz.confidence * 100).toInt()}%"
            val tw = textPaint.measureText(txt)
            val ty = (rect.top - textPaint.textSize - 16f).coerceAtLeast(4f)
            val bgRect = RectF(rect.left, ty, (rect.left + tw + 20f).coerceAtMost(w - 4f), ty + textPaint.textSize + 12f)
            canvas.drawRoundRect(bgRect, 6f, 6f, bgPaint)
            canvas.drawText(txt, bgRect.left + 10f, bgRect.bottom - 5f, textPaint)
        }
        return copy
    }
}
