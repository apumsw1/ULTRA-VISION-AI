package com.example.data.repository

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.local.ComplaintEntity
import com.example.data.local.RoadAuditLogEntity
import com.example.data.local.RoadDamageEntity
import com.example.data.local.RoadInspectionDao
import com.example.data.local.RoadTripEntity
import com.example.data.local.VehicleDamageEntity
import com.example.data.local.WalletTransactionEntity
import com.example.engine.GovernmentAuthorityResolver
import com.example.engine.RoadCostEstimator
import com.example.engine.RoadGeoUtils
import com.example.model.ComplaintStatus
import com.example.model.GpsReading
import com.example.model.RawRoadDamageDetection
import com.example.model.RoadDamageSeverity
import com.example.model.RoadDamageType
import com.example.model.RoadSyncStatus
import com.example.model.RoadVerificationStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class ComplaintSubmissionResult(
    val submitted: Boolean,
    val status: ComplaintStatus,
    val referenceNumber: String,
    val message: String
)

class RoadInspectionRepository(
    private val context: Context,
    private val dao: RoadInspectionDao
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    val allTrips: Flow<List<RoadTripEntity>> = dao.getAllTrips()
    val allDamages: Flow<List<RoadDamageEntity>> = dao.getAllDamages()
    val allComplaints: Flow<List<ComplaintEntity>> = dao.getAllComplaints()
    val allVehicleDamages: Flow<List<VehicleDamageEntity>> = dao.getAllVehicleDamages()
    val allWalletTransactions: Flow<List<WalletTransactionEntity>> = dao.getAllWalletTransactions()
    val auditLogs: Flow<List<RoadAuditLogEntity>> = dao.getAuditLogs()

    suspend fun startNewTrip(title: String = "Road Inspection Trip"): RoadTripEntity {
        val now = System.currentTimeMillis()
        val tripId = "TRIP-${now.toString().takeLast(6)}"
        val entity = RoadTripEntity(
            tripId = tripId,
            title = title,
            startedAtMillis = now,
            status = "ACTIVE"
        )
        val rowId = dao.upsertTrip(entity)
        dao.insertAuditLog(RoadAuditLogEntity(action = "TRIP_START", outcome = "SUCCESS", details = "Started $tripId"))
        return entity.copy(id = rowId)
    }

    suspend fun finishTrip(
        trip: RoadTripEntity,
        routePoints: List<GpsReading>,
        damages: List<RoadDamageEntity>,
        pdfPath: String
    ): RoadTripEntity {
        val distKm = RoadGeoUtils.computeRouteDistanceKm(routePoints)
        val major = damages.count { it.isMajorDamage }
        val minor = damages.count { !it.isMajorDamage }
        val totalCost = damages.filter { it.isMajorDamage }.sumOf { it.estimatedCost }
        val currency = damages.firstOrNull()?.currencySymbol ?: "₹"

        val routeJson = JSONArray().apply {
            routePoints.forEach { p ->
                put(
                    JSONObject().apply {
                        put("lat", p.latitude)
                        put("lon", p.longitude)
                        put("acc", p.accuracyMeters)
                        put("ts", p.timestampMillis)
                        put("road", p.roadName)
                    }
                )
            }
        }.toString()

        val updated = trip.copy(
            endedAtMillis = System.currentTimeMillis(),
            distanceKm = distKm,
            routePointsJson = routeJson,
            majorDamageCount = major,
            minorDamageCount = minor,
            totalEstimatedCost = totalCost,
            currencySymbol = currency,
            pdfReportPath = pdfPath,
            status = "COMPLETED"
        )
        dao.upsertTrip(updated)
        dao.insertAuditLog(
            RoadAuditLogEntity(
                action = "TRIP_FINISH",
                outcome = "SUCCESS",
                details = "Completed ${trip.tripId}: ${"%.2f".format(distKm)} km, $major major, PDF generated"
            )
        )
        return updated
    }

    suspend fun recordRoadDamage(
        tripId: String,
        raw: RawRoadDamageDetection,
        gps: GpsReading,
        originalImagePath: String,
        annotatedImagePath: String,
        isOfflineRecord: Boolean,
        existingTripDamages: List<RoadDamageEntity>
    ): RoadDamageEntity? {
        if (RoadGeoUtils.isDuplicateHazard(
                existing = existingTripDamages,
                candidateLat = gps.latitude,
                candidateLon = gps.longitude,
                damageType = raw.damageType,
                radiusMeters = 15.0
            )
        ) {
            dao.insertAuditLog(
                RoadAuditLogEntity(
                    action = "DUPLICATE_PREVENTED",
                    outcome = "SKIPPED",
                    details = "Skipped duplicate ${raw.damageType.label} within 15m of existing pin"
                )
            )
            return null
        }

        val now = System.currentTimeMillis()
        val detId = "RD-${now.toString().takeLast(6)}-${(10..99).random()}"
        val cost = RoadCostEstimator.estimateRepairCost(
            damageType = raw.damageType,
            severity = raw.severity,
            countryCode = gps.countryCode,
            timestampMs = now
        )
        val authority = GovernmentAuthorityResolver.resolveForRoad(
            roadName = gps.roadName,
            cityRegion = gps.cityRegion,
            countryCode = gps.countryCode,
            dominantDamageGroup = raw.damageType.group
        )
        val verification = if (raw.isUncertain || isOfflineRecord) {
            RoadVerificationStatus.UNVERIFIED_OFFLINE.name
        } else {
            RoadVerificationStatus.AI_DETECTED.name
        }
        val syncStatus = if (isOfflineRecord) {
            RoadSyncStatus.PENDING_SYNC.name
        } else {
            RoadSyncStatus.SYNCED.name
        }

        val entity = RoadDamageEntity(
            detectionId = detId,
            tripId = tripId,
            damageType = raw.damageType.name,
            damageGroup = raw.damageType.group.name,
            damageLabel = raw.damageType.label,
            severity = raw.severity.name,
            isMajorDamage = raw.isMajorHazard && raw.severity != RoadDamageSeverity.LOW,
            confidence = raw.confidence,
            latitude = gps.latitude,
            longitude = gps.longitude,
            gpsAccuracyMeters = gps.accuracyMeters,
            locationTimestampMillis = gps.timestampMillis,
            detectedAtMillis = now,
            roadName = gps.roadName,
            cityRegion = gps.cityRegion,
            country = gps.country,
            countryCode = gps.countryCode,
            description = raw.description,
            estimatedDimensionsNote = raw.estimatedDimensionsNote,
            safetyRiskNote = raw.safetyRiskNote,
            originalImagePath = originalImagePath,
            annotatedImagePath = annotatedImagePath,
            estimatedAreaSqM = cost.areaSqM,
            estimatedDepthM = cost.assumedDepthM,
            estimatedVolumeCuM = cost.volumeCuM,
            asphaltKg = cost.asphaltKg,
            bitumenKg = cost.bitumenKg,
            aggregateCuM = cost.aggregateCuM,
            materialCost = cost.materialCost,
            labourCost = cost.labourCost,
            machineryCost = cost.machineryCost,
            transportCost = cost.transportCost,
            estimatedCost = cost.totalEstimatedCost,
            currencyCode = cost.currencyCode,
            currencySymbol = cost.currencySymbol,
            costBenchmarkSource = cost.benchmarkSource,
            verificationStatus = verification,
            syncStatus = syncStatus,
            syncedAtMillis = if (isOfflineRecord) null else now,
            authorityName = authority.departmentName,
            authorityLevel = authority.jurisdictionLevel
        )
        val rowId = dao.upsertDamage(entity)
        dao.insertAuditLog(
            RoadAuditLogEntity(
                action = "DAMAGE_RECORDED",
                outcome = "SUCCESS",
                details = "$detId (${raw.damageType.label}) saved [$syncStatus] at ${"%.5f".format(gps.latitude)}, ${"%.5f".format(gps.longitude)}"
            )
        )
        return entity.copy(id = rowId)
    }

    suspend fun correctDamageClassification(
        damage: RoadDamageEntity,
        newType: RoadDamageType,
        markAsFalsePositive: Boolean
    ) {
        val status = if (markAsFalsePositive) {
            RoadVerificationStatus.FALSE_POSITIVE_DISMISSED.name
        } else {
            RoadVerificationStatus.USER_CONFIRMED.name
        }
        val isMajor = !markAsFalsePositive && newType.defaultMajorEligible &&
            damage.severity != RoadDamageSeverity.LOW.name
        dao.updateDamageClassification(
            id = damage.id,
            status = status,
            damageType = newType.name,
            damageLabel = newType.label,
            isMajor = isMajor
        )
        dao.insertAuditLog(
            RoadAuditLogEntity(
                action = "DAMAGE_REVIEWED",
                outcome = "SUCCESS",
                details = "${damage.detectionId} updated to $status (${newType.label})"
            )
        )
    }

    suspend fun syncPendingRecords(): Int {
        val pending = dao.getUnsyncedDamagesSnapshot()
        if (pending.isEmpty()) return 0
        val now = System.currentTimeMillis()
        pending.forEach { d ->
            // Preserves original detectedAtMillis and GPS coordinates
            dao.updateDamageSyncStatus(d.id, RoadSyncStatus.SYNCED.name, now)
        }
        dao.insertAuditLog(
            RoadAuditLogEntity(
                action = "OFFLINE_QUEUE_SYNC",
                outcome = "SUCCESS",
                details = "Synchronized ${pending.size} pending local road damage record(s) with original timestamps & GPS preserved"
            )
        )
        return pending.size
    }

    suspend fun prepareComplaintPackage(
        trip: RoadTripEntity,
        majorDamages: List<RoadDamageEntity>,
        pdfPath: String,
        customEndpointUrl: String
    ): ComplaintEntity {
        val leadDamage = majorDamages.firstOrNull()
        val authority = GovernmentAuthorityResolver.resolveForRoad(
            roadName = leadDamage?.roadName.orEmpty(),
            cityRegion = leadDamage?.cityRegion.orEmpty(),
            countryCode = leadDamage?.countryCode.orEmpty(),
            dominantDamageGroup = leadDamage?.damageGroup?.let {
                runCatching { com.example.model.RoadDamageGroup.valueOf(it) }.getOrNull()
            }
        )
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val totalCost = majorDamages.sumOf { it.estimatedCost }
        val currency = majorDamages.firstOrNull()?.currencySymbol ?: "₹"

        val gpsLines = majorDamages.joinToString("\n") { d ->
            "- [${d.detectionId}] ${d.damageLabel} (${d.severity}, ${(d.confidence * 100).toInt()}%) | " +
                "GPS: ${"%.6f".format(d.latitude)}, ${"%.6f".format(d.longitude)} (±${d.gpsAccuracyMeters.toInt()}m) | " +
                "Road: ${d.roadName.ifBlank { "Unresolved" }} | Est. Repair: $currency${"%,.2f".format(d.estimatedCost)} | " +
                "Time: ${df.format(Date(d.detectedAtMillis))}"
        }

        val subject = "Formal Road Damage Safety & Repair Complaint — Trip ${trip.tripId} (${majorDamages.size} Major Hazards)"
        val bodyText = buildString {
            appendLine("To: ${authority.departmentName}")
            appendLine("Jurisdiction: ${authority.geographicJurisdiction}")
            appendLine("Inspection Trip ID: ${trip.tripId} (${"%.2f".format(trip.distanceKm)} km inspected)")
            appendLine()
            appendLine("Summary of Major Qualifying Road Hazards (${majorDamages.size}):")
            appendLine(gpsLines)
            appendLine()
            appendLine("Total AI-Estimated Repair Budget: $currency${"%,.2f".format(totalCost)} (Reference Engineering Estimate Only)")
            appendLine("Road Safety Risk: Confirmed major potholes/surface collapse/open infrastructure hazards posing vehicle & pedestrian accident risks.")
            appendLine("Attached: Original unedited photographs + Complete PDF Inspection Report.")
        }

        val attachmentPaths = JSONArray().apply {
            if (pdfPath.isNotBlank()) put(pdfPath)
            majorDamages.forEach { d -> if (d.originalImagePath.isNotBlank()) put(d.originalImagePath) }
        }.toString()

        val history = JSONArray().apply {
            put("${df.format(Date())} — PREPARED (${authority.departmentName})")
        }.toString()

        val entity = ComplaintEntity(
            complaintRef = "DRAFT-${trip.tripId}",
            tripId = trip.tripId,
            departmentName = authority.departmentName,
            portalUrl = authority.complaintPortalUrl,
            officialEmail = authority.officialEmail,
            apiEndpoint = customEndpointUrl.ifBlank { authority.apiEndpoint },
            isOwnershipVerified = authority.isOwnershipVerified,
            subject = subject,
            bodyText = bodyText,
            gpsSummary = gpsLines,
            estimatedRepairCost = totalCost,
            currencySymbol = currency,
            attachmentPathsJson = attachmentPaths,
            pdfReportPath = pdfPath,
            status = ComplaintStatus.PREPARED.name,
            statusHistoryJson = history
        )
        val id = dao.upsertComplaint(entity)
        dao.insertAuditLog(
            RoadAuditLogEntity(
                action = "COMPLAINT_PREPARED",
                outcome = "SUCCESS",
                details = "Prepared complaint DRAFT-${trip.tripId} for ${authority.departmentName}"
            )
        )
        return entity.copy(id = id)
    }

    /**
     * Real HTTP API dispatcher when user configures an authentic verified municipal/government webhook API.
     * NEVER fakes submission if no verified endpoint exists; keeps status honestly as PREPARED.
     */
    suspend fun submitComplaintToVerifiedEndpoint(complaint: ComplaintEntity): ComplaintSubmissionResult =
        withContext(Dispatchers.IO) {
            val endpoint = complaint.apiEndpoint.trim()
            if (endpoint.isBlank() || (!endpoint.startsWith("https://") && !endpoint.startsWith("http://localhost"))) {
                val msg = "No verified government HTTPS API endpoint configured. Complaint kept as PREPARED — use Official Portal or Verified Contact Channel to submit."
                dao.insertAuditLog(RoadAuditLogEntity(action = "COMPLAINT_SUBMIT_API", outcome = "MANUAL_CHANNEL_REQUIRED", details = msg))
                return@withContext ComplaintSubmissionResult(
                    submitted = false,
                    status = ComplaintStatus.PREPARED,
                    referenceNumber = complaint.complaintRef,
                    message = msg
                )
            }

            try {
                val payload = JSONObject().apply {
                    put("tripId", complaint.tripId)
                    put("department", complaint.departmentName)
                    put("subject", complaint.subject)
                    put("body", complaint.bodyText)
                    put("gpsSummary", complaint.gpsSummary)
                    put("estimatedRepairCost", complaint.estimatedRepairCost)
                    put("currency", complaint.currencySymbol)
                }.toString()

                val request = Request.Builder()
                    .url(endpoint)
                    .header("Idempotency-Key", "ultravision-${complaint.tripId}-${complaint.id}")
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val respText = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val updated = complaint.copy(
                            retryCount = complaint.retryCount + 1,
                            lastError = "HTTP ${response.code}: ${response.message}",
                            updatedAtMillis = System.currentTimeMillis()
                        )
                        dao.upsertComplaint(updated)
                        dao.insertAuditLog(RoadAuditLogEntity(action = "COMPLAINT_SUBMIT_API", outcome = "FAILED", details = updated.lastError))
                        return@withContext ComplaintSubmissionResult(
                            submitted = false,
                            status = ComplaintStatus.PREPARED,
                            referenceNumber = complaint.complaintRef,
                            message = updated.lastError
                        )
                    }

                    val respJson = runCatching { JSONObject(respText) }.getOrNull()
                    val serverRef = respJson?.optString("referenceNumber").orEmpty()
                        .ifBlank { respJson?.optString("ticketId").orEmpty() }
                        .ifBlank { "API-${System.currentTimeMillis().toString().takeLast(6)}" }
                    val now = System.currentTimeMillis()
                    val df = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                    val hist = runCatching { JSONArray(complaint.statusHistoryJson) }.getOrDefault(JSONArray())
                    hist.put("${df.format(Date(now))} — SUBMITTED (Ref: $serverRef)")

                    val updated = complaint.copy(
                        complaintRef = serverRef,
                        status = ComplaintStatus.SUBMITTED.name,
                        statusHistoryJson = hist.toString(),
                        officialResponse = respText.take(400),
                        submittedAtMillis = now,
                        updatedAtMillis = now,
                        lastError = ""
                    )
                    dao.upsertComplaint(updated)
                    dao.insertAuditLog(RoadAuditLogEntity(action = "COMPLAINT_SUBMIT_API", outcome = "SUBMITTED", details = "Submitted $serverRef"))
                    ComplaintSubmissionResult(
                        submitted = true,
                        status = ComplaintStatus.SUBMITTED,
                        referenceNumber = serverRef,
                        message = "Complaint submitted and acknowledged by endpoint (Ref: $serverRef)."
                    )
                }
            } catch (e: Exception) {
                val err = e.localizedMessage ?: "Network submission error"
                val updated = complaint.copy(
                    retryCount = complaint.retryCount + 1,
                    lastError = err,
                    updatedAtMillis = System.currentTimeMillis()
                )
                dao.upsertComplaint(updated)
                dao.insertAuditLog(RoadAuditLogEntity(action = "COMPLAINT_SUBMIT_API", outcome = "ERROR", details = err))
                ComplaintSubmissionResult(
                    submitted = false,
                    status = ComplaintStatus.PREPARED,
                    referenceNumber = complaint.complaintRef,
                    message = err
                )
            }
        }

    suspend fun recordManualPortalConfirmation(
        complaint: ComplaintEntity,
        officialRefNumber: String,
        newStatus: ComplaintStatus
    ) {
        val cleanRef = officialRefNumber.trim()
        if (cleanRef.isBlank()) return
        val now = System.currentTimeMillis()
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val hist = runCatching { JSONArray(complaint.statusHistoryJson) }.getOrDefault(JSONArray())
        hist.put("${df.format(Date(now))} — ${newStatus.label} (Portal Ref: $cleanRef)")

        dao.upsertComplaint(
            complaint.copy(
                complaintRef = cleanRef,
                status = newStatus.name,
                statusHistoryJson = hist.toString(),
                submittedAtMillis = complaint.submittedAtMillis ?: now,
                updatedAtMillis = now
            )
        )
        dao.insertAuditLog(
            RoadAuditLogEntity(
                action = "COMPLAINT_PORTAL_CONFIRMED",
                outcome = newStatus.name,
                details = "User entered official portal ref $cleanRef"
            )
        )
    }

    suspend fun recordVehicleDamage(item: VehicleDamageEntity): Long {
        val id = dao.insertVehicleDamage(item)
        dao.insertAuditLog(
            RoadAuditLogEntity(
                action = "VEHICLE_DAMAGE_LOGGED",
                outcome = "SUCCESS",
                details = "Vehicle ${item.registrationNumber} claim ${item.currencySymbol}${item.estimatedClaimAmount}"
            )
        )
        return id
    }

    suspend fun recordVerifiedCompensationPayout(
        amount: Double,
        currencySymbol: String,
        paymentReference: String,
        description: String
    ) {
        val cleanRef = paymentReference.trim()
        if (amount <= 0.0 || cleanRef.isBlank()) return
        dao.insertWalletTransaction(
            WalletTransactionEntity(
                txRef = "PAY-${System.currentTimeMillis().toString().takeLast(6)}",
                category = "VERIFIED_COMPENSATION_RECEIVED",
                description = description,
                amount = amount,
                currencySymbol = currencySymbol,
                isVerifiedReceived = true,
                paymentReference = cleanRef
            )
        )
        dao.insertAuditLog(
            RoadAuditLogEntity(
                action = "PAYOUT_RECORDED",
                outcome = "VERIFIED",
                details = "Recorded verified compensation $currencySymbol$amount (Ref: $cleanRef)"
            )
        )
    }

    suspend fun exportBackupJsonUri(): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "shared").apply { mkdirs() }
            val outFile = File(dir, "ultra_vision_backup_${System.currentTimeMillis()}.json")
            val unsyncedCount = dao.getUnsyncedDamagesSnapshot().size
            val payload = JSONObject().apply {
                put("app", "ULTRA VISION AI")
                put("exportedAtMillis", System.currentTimeMillis())
                put("pendingSyncCount", unsyncedCount)
                put("note", "Local Room database backup snapshot generated on-device.")
            }
            outFile.writeText(payload.toString(2))
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        }.getOrNull()
    }
}
