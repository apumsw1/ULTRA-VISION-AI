package com.example.engine

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import com.example.data.local.RoadDamageEntity
import com.example.data.local.RoadTripEntity
import com.example.model.GpsReading
import com.example.model.GovernmentAuthorityInfo
import com.example.model.RoadDamageGroup
import com.example.model.RoadDamageSeverity
import com.example.model.RoadDamageType
import com.example.model.RoadRepairCostEstimate
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object RoadGeoUtils {
    private const val EARTH_RADIUS_M = 6_371_000.0

    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_M * c
    }

    fun computeRouteDistanceKm(points: List<GpsReading>): Double {
        if (points.size < 2) return 0.0
        var totalMeters = 0.0
        for (i in 1 until points.size) {
            val prev = points[i - 1]
            val cur = points[i]
            val seg = distanceMeters(prev.latitude, prev.longitude, cur.latitude, cur.longitude)
            if (seg in 0.5..5_000.0) {
                totalMeters += seg
            }
        }
        return totalMeters / 1000.0
    }

    fun isDuplicateHazard(
        existing: List<RoadDamageEntity>,
        candidateLat: Double,
        candidateLon: Double,
        damageType: RoadDamageType,
        radiusMeters: Double = 15.0
    ): Boolean {
        return existing.any { item ->
            val sameFamily = item.damageType == damageType.name ||
                (item.damageGroup == damageType.group.name && damageType.group == RoadDamageGroup.POTHOLE)
            if (!sameFamily) return@any false
            distanceMeters(item.latitude, item.longitude, candidateLat, candidateLon) <= radiusMeters
        }
    }
}

object RoadCostEstimator {

    /**
     * Produces transparent engineering estimates based on standard CPWD/PWD India Schedule
     * or FHWA regional highway maintenance benchmarks.
     */
    fun estimateRepairCost(
        damageType: RoadDamageType,
        severity: RoadDamageSeverity,
        countryCode: String,
        timestampMs: Long = System.currentTimeMillis()
    ): RoadRepairCostEstimate {
        val severityMultiplier = when (severity) {
            RoadDamageSeverity.LOW -> 0.65f
            RoadDamageSeverity.MEDIUM -> 1.0f
            RoadDamageSeverity.HIGH -> 1.45f
            RoadDamageSeverity.CRITICAL -> 1.90f
        }
        val area = (damageType.defaultAreaSqM * severityMultiplier).let { (it * 100f).roundToInt() / 100f }
        val depth = damageType.assumedDepthMeters
        val volume = (area * depth).let { (it * 1000f).roundToInt() / 1000f }

        // Dense asphalt concrete density ~2,350 kg/m3, bitumen ~5.5% by weight, aggregate ~0.92 m3 per m3 compacted
        val asphaltKg = (volume * 2350f).roundToInt().toFloat()
        val bitumenKg = (asphaltKg * 0.058f).let { (it * 10f).roundToInt() / 10f }
        val aggregateCuM = (volume * 0.92f).let { (it * 1000f).roundToInt() / 1000f }

        val useInr = countryCode.equals("IN", ignoreCase = true) || countryCode.isBlank()
        val currencyCode = if (useInr) "INR" else "USD"
        val currencySymbol = if (useInr) "₹" else "$"
        val benchmark = if (useInr) {
            "CPWD / State PWD Schedule of Rates (DSR Reference Benchmark)"
        } else {
            "FHWA / Regional Municipal Pavement Patching Reference Benchmark"
        }

        val rates = if (useInr) {
            listOf(6.8, 62.0, 1450.0, 1200.0, 1650.0, 750.0)
        } else {
            listOf(0.14, 0.95, 42.0, 125.0, 140.0, 65.0)
        }
        val materialRatePerKgAsphalt = rates[0]
        val bitumenRatePerKg = rates[1]
        val aggRatePerCuM = rates[2]
        val labourBase = rates[3]
        val machineBase = rates[4]
        val transportBase = rates[5]

        val rawMat = asphaltKg * materialRatePerKgAsphalt + bitumenKg * bitumenRatePerKg + aggregateCuM * aggRatePerCuM
        val materialCost = (rawMat * 100.0).roundToInt() / 100.0
        val labourCost = ((labourBase * severityMultiplier) * 100.0).roundToInt() / 100.0
        val machineMult = if (severity >= RoadDamageSeverity.HIGH) 1.35 else 1.0
        val machineryCost = ((machineBase * machineMult) * 100.0).roundToInt() / 100.0
        val transportCost = transportBase
        val total = ((materialCost + labourCost + machineryCost + transportCost) * 100.0).roundToInt() / 100.0

        return RoadRepairCostEstimate(
            areaSqM = area,
            assumedDepthM = depth,
            volumeCuM = volume,
            asphaltKg = asphaltKg,
            bitumenKg = bitumenKg,
            aggregateCuM = aggregateCuM,
            materialCost = materialCost,
            labourCost = labourCost,
            machineryCost = machineryCost,
            transportCost = transportCost,
            totalEstimatedCost = total,
            currencyCode = currencyCode,
            currencySymbol = currencySymbol,
            benchmarkSource = benchmark,
            calculationTimestamp = timestampMs
        )
    }
}

object GovernmentAuthorityResolver {

    fun directory(): List<GovernmentAuthorityInfo> = listOf(
        GovernmentAuthorityInfo(
            authorityId = "IN_NHAI",
            departmentName = "National Highways Authority of India (NHAI / MoRTH)",
            jurisdictionLevel = "National Highway",
            officialWebsite = "https://nhai.gov.in",
            complaintPortalUrl = "https://pgportal.gov.in",
            officialEmail = "", // No assumed email unless user-verified
            apiEndpoint = "",
            geographicJurisdiction = "India — National Highways (NH corridors)",
            acceptedFormats = "PDF Report, JPEG Photos, GPS Coordinates",
            isOwnershipVerified = true,
            verificationNote = "Official MoRTH / CPGRAMS public grievance portal for National Highways. Road ownership on corridor requires confirmation."
        ),
        GovernmentAuthorityInfo(
            authorityId = "IN_PWD",
            departmentName = "State Public Works Department (PWD)",
            jurisdictionLevel = "State Highway / District Road",
            officialWebsite = "https://cpgrams-pgportal.gov.in",
            complaintPortalUrl = "https://pgportal.gov.in",
            officialEmail = "",
            apiEndpoint = "",
            geographicJurisdiction = "India — State Highways & PWD Arterial Roads",
            acceptedFormats = "PDF Report, JPEG Evidence, GPS Pin",
            isOwnershipVerified = false,
            verificationNote = "Ownership unverified automatically — submit via verified State PWD / CPGRAMS portal after confirming road jurisdiction."
        ),
        GovernmentAuthorityInfo(
            authorityId = "IN_MUNICIPAL",
            departmentName = "Local Municipal Corporation / Urban Road Dept",
            jurisdictionLevel = "Municipal Street / Urban Drain / Manhole",
            officialWebsite = "https://pgportal.gov.in",
            complaintPortalUrl = "https://pgportal.gov.in",
            officialEmail = "",
            apiEndpoint = "",
            geographicJurisdiction = "India — Urban Streets, Manholes & Roadside Drains",
            acceptedFormats = "PDF Report, JPEG Photos, Ward/GPS Location",
            isOwnershipVerified = false,
            verificationNote = "City Municipal 311 / Swachhata / State Grievance Portal — confirm local municipal division before submission."
        ),
        GovernmentAuthorityInfo(
            authorityId = "US_DOT",
            departmentName = "State DOT / Municipal 311 Road Maintenance",
            jurisdictionLevel = "Highway / Municipal Street",
            officialWebsite = "https://www.transportation.gov",
            complaintPortalUrl = "https://www.usa.gov/local-governments",
            officialEmail = "",
            apiEndpoint = "",
            geographicJurisdiction = "United States — Interstate, State & City Streets",
            acceptedFormats = "PDF Summary, JPEG, Geo Coordinates",
            isOwnershipVerified = false,
            verificationNote = "Select local State DOT or Municipal 311 portal for your county/city."
        ),
        GovernmentAuthorityInfo(
            authorityId = "UK_COUNCIL",
            departmentName = "Local Highway Council (GOV.UK Road Defects)",
            jurisdictionLevel = "Council Highway",
            officialWebsite = "https://www.gov.uk/report-pothole",
            complaintPortalUrl = "https://www.gov.uk/report-pothole",
            officialEmail = "",
            apiEndpoint = "",
            geographicJurisdiction = "United Kingdom — Public Highways & Potholes",
            acceptedFormats = "Online Portal Form, Photos, Postcode/GPS",
            isOwnershipVerified = true,
            verificationNote = "Official GOV.UK pothole council lookup service."
        ),
        GovernmentAuthorityInfo(
            authorityId = "GENERIC_MANUAL",
            departmentName = "Regional Road Maintenance Authority (Manual Confirmation)",
            jurisdictionLevel = "Unverified Road Ownership",
            officialWebsite = "",
            complaintPortalUrl = "",
            officialEmail = "",
            apiEndpoint = "",
            geographicJurisdiction = "Region-Specific — Requires Ownership Confirmation",
            acceptedFormats = "PDF Package, JPEG Photos, GPS Coordinates",
            isOwnershipVerified = false,
            verificationNote = "Ownership could not be verified automatically. Complete formal package prepared for verified official channel."
        )
    )

    fun resolveForRoad(
        roadName: String,
        cityRegion: String,
        countryCode: String,
        dominantDamageGroup: RoadDamageGroup?
    ): GovernmentAuthorityInfo {
        val roadLower = roadName.lowercase()
        val cc = countryCode.uppercase()
        val all = directory()

        return when {
            cc == "IN" || cc.isBlank() && ("nh" in roadLower || "highway" in roadLower || "india" in cityRegion.lowercase()) -> {
                when {
                    roadLower.startsWith("nh") || "national highway" in roadLower ->
                        all.first { it.authorityId == "IN_NHAI" }
                    dominantDamageGroup == RoadDamageGroup.INFRASTRUCTURE ||
                        "street" in roadLower || "lane" in roadLower || "colony" in roadLower || "nagar" in roadLower ->
                        all.first { it.authorityId == "IN_MUNICIPAL" }.copy(
                            geographicJurisdiction = cityRegion.ifBlank { "Urban Municipal Zone" }
                        )
                    else ->
                        all.first { it.authorityId == "IN_PWD" }.copy(
                            geographicJurisdiction = cityRegion.ifBlank { "State / District Road Network" }
                        )
                }
            }
            cc == "US" -> all.first { it.authorityId == "US_DOT" }.copy(
                geographicJurisdiction = cityRegion.ifBlank { "United States" }
            )
            cc == "GB" || cc == "UK" -> all.first { it.authorityId == "UK_COUNCIL" }
            else -> all.first { it.authorityId == "GENERIC_MANUAL" }.copy(
                geographicJurisdiction = listOf(cityRegion, cc).filter { it.isNotBlank() }.joinToString(", ").ifBlank { "Regional" }
            )
        }
    }
}

object RoadPdfReportGenerator {

    fun generateTripPdfReport(
        context: Context,
        trip: RoadTripEntity,
        damages: List<RoadDamageEntity>,
        routePoints: List<GpsReading>,
        authority: GovernmentAuthorityInfo
    ): String {
        val dir = File(context.filesDir, "road_reports").apply { mkdirs() }
        val outFile = File(dir, "road_inspection_${trip.tripId}_${System.currentTimeMillis()}.pdf")

        val doc = PdfDocument()
        val pageW = 595
        val pageH = 842
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

        val majorDamages = damages.filter { it.isMajorDamage }
        val potholeCount = damages.count { it.damageGroup == RoadDamageGroup.POTHOLE.name }
        val waterPotholeCount = damages.count {
            it.damageType == RoadDamageType.WATER_FILLED_POTHOLE.name ||
                it.damageType == RoadDamageType.PARTIALLY_WATER_HIDDEN_POTHOLE.name
        }
        val manholeCount = damages.count {
            it.damageType == RoadDamageType.BROKEN_MANHOLE.name || it.damageType == RoadDamageType.OPEN_MANHOLE.name
        }
        val crackSurfaceCount = damages.count { it.damageGroup == RoadDamageGroup.SURFACE.name }
        val criticalCount = damages.count { it.severity == RoadDamageSeverity.CRITICAL.name }
        val totalCost = majorDamages.sumOf { it.estimatedCost }
        val currency = damages.firstOrNull()?.currencySymbol ?: "₹"

        try {
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(15, 23, 42)
                textSize = 18f
                isFakeBoldText = true
            }
            val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(2, 132, 199)
                textSize = 13f
                isFakeBoldText = true
            }
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(30, 41, 59)
                textSize = 10f
            }
            val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(100, 116, 139)
                textSize = 9f
            }

            // Page 1: Summary, Route Minimap, Severity Counts & Cost Breakdown
            var pageNum = 1
            var page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
            var canvas: Canvas = page.canvas
            var y = 40f

            canvas.drawText("ULTRA VISION AI — ROAD INSPECTION & COST REPORT", 36f, y, titlePaint)
            y += 18f
            canvas.drawText("Trip ID: ${trip.tripId} · Generated: ${df.format(Date())}", 36f, y, mutedPaint)
            y += 22f

            canvas.drawText("1. Inspection Summary", 36f, y, headingPaint); y += 16f
            canvas.drawText("Route Window: ${df.format(Date(trip.startedAtMillis))} — ${trip.endedAtMillis?.let { df.format(Date(it)) } ?: "Active"}", 36f, y, bodyPaint); y += 14f
            canvas.drawText("Distance Inspected: ${"%.2f".format(trip.distanceKm)} km · GPS Samples: ${routePoints.size}", 36f, y, bodyPaint); y += 14f
            canvas.drawText("Total Logged Detections: ${damages.size} (Major Qualifying: ${majorDamages.size} · Critical: $criticalCount)", 36f, y, bodyPaint); y += 14f
            canvas.drawText("Potholes: $potholeCount (Water-Filled: $waterPotholeCount) · Broken Manholes: $manholeCount · Cracks/Surface: $crackSurfaceCount", 36f, y, bodyPaint); y += 18f

            canvas.drawText("2. Responsible Government Authority Identification", 36f, y, headingPaint); y += 15f
            canvas.drawText("Department: ${authority.departmentName}", 36f, y, bodyPaint); y += 13f
            canvas.drawText("Jurisdiction: ${authority.geographicJurisdiction} · Verification: ${if (authority.isOwnershipVerified) "Portal Verified" else "Manual Confirmation Required"}", 36f, y, bodyPaint); y += 13f
            if (authority.complaintPortalUrl.isNotBlank()) {
                canvas.drawText("Official Portal: ${authority.complaintPortalUrl}", 36f, y, mutedPaint); y += 16f
            } else {
                y += 6f
            }

            // Route Minimap Box
            canvas.drawText("3. GPS Route & Hazard Pin Map (Verified GPS Coordinates Only)", 36f, y, headingPaint); y += 10f
            val mapRect = RectF(36f, y, pageW - 36f, y + 170f)
            val mapBg = Paint().apply { color = Color.rgb(241, 245, 249) }
            val mapBorder = Paint().apply { color = Color.rgb(148, 163, 184); style = Paint.Style.STROKE; strokeWidth = 1.5f }
            canvas.drawRect(mapRect, mapBg)
            canvas.drawRect(mapRect, mapBorder)
            drawPdfMinimap(canvas, mapRect, routePoints, damages)
            y = mapRect.bottom + 20f

            canvas.drawText("4. Estimated Road Repair Budget (AI Engineering Estimate)", 36f, y, headingPaint); y += 15f
            canvas.drawText("Total Estimated Major Damage Repair Value: $currency${"%,.2f".format(totalCost)}", 36f, y, bodyPaint); y += 13f
            canvas.drawText("Disclaimer: Values use CPWD/FHWA benchmark rates & category assumptions, not official tenders.", 36f, y, mutedPaint); y += 22f

            canvas.drawText("5. Damage Locations & Evidence Index", 36f, y, headingPaint); y += 16f

            damages.forEachIndexed { idx, d ->
                if (y > pageH - 115f) {
                    doc.finishPage(page)
                    pageNum++
                    page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
                    canvas = page.canvas
                    y = 42f
                    canvas.drawText("Damage Evidence Log (Continued) — Page $pageNum", 36f, y, headingPaint)
                    y += 18f
                }

                val boxRect = RectF(36f, y, pageW - 36f, y + 78f)
                val cardBorder = Paint().apply { color = Color.rgb(203, 213, 225); style = Paint.Style.STROKE; strokeWidth = 1f }
                canvas.drawRect(boxRect, cardBorder)

                val thumbFile = File(d.originalImagePath)
                if (thumbFile.exists()) {
                    runCatching {
                        val bmp = BitmapFactory.decodeFile(thumbFile.absolutePath)
                        if (bmp != null) {
                            canvas.drawBitmap(bmp, null, RectF(42f, y + 6f, 112f, y + 72f), null)
                            bmp.recycle()
                        }
                    }
                }
                val textX = 122f
                canvas.drawText("${idx + 1}. ${d.damageLabel} [${d.detectionId}] · Severity: ${d.severity} (${(d.confidence * 100).toInt()}%)", textX, y + 18f, bodyPaint)
                canvas.drawText("GPS: ${"%.6f".format(d.latitude)}, ${"%.6f".format(d.longitude)} (±${d.gpsAccuracyMeters.toInt()}m) · ${d.roadName.ifBlank { "Road Unresolved" }}", textX, y + 34f, bodyPaint)
                canvas.drawText("Time: ${df.format(Date(d.detectedAtMillis))} · Est. Repair: ${d.currencySymbol}${"%,.2f".format(d.estimatedCost)}", textX, y + 50f, bodyPaint)
                canvas.drawText(d.description.take(78), textX, y + 66f, mutedPaint)
                y += 88f
            }

            doc.finishPage(page)
            FileOutputStream(outFile).use { fos -> doc.writeTo(fos) }
            return outFile.absolutePath
        } catch (_: Throwable) {
            // Minimal PDF-1.4 writer fallback when native Skia PdfDocument is unavailable (e.g. Robolectric JVM)
            writeFallbackPdf14(outFile, trip, damages, authority, totalCost, currency)
            return outFile.absolutePath
        } finally {
            runCatching { doc.close() }
        }
    }

    private fun writeFallbackPdf14(
        outFile: File,
        trip: RoadTripEntity,
        damages: List<RoadDamageEntity>,
        authority: GovernmentAuthorityInfo,
        totalCost: Double,
        currency: String
    ) {
        val textLines = buildList {
            add("ULTRA VISION AI - ROAD INSPECTION REPORT")
            add("Trip: ${trip.tripId} | Distance: ${"%.2f".format(trip.distanceKm)} km")
            add("Authority: ${authority.departmentName}")
            add("Major Hazards: ${damages.count { it.isMajorDamage }} | Est. Total: $currency${"%,.2f".format(totalCost)}")
            damages.take(12).forEachIndexed { idx, d ->
                add("${idx + 1}. ${d.damageLabel} [${d.severity}] GPS ${"%.5f".format(d.latitude)},${"%.5f".format(d.longitude)}")
            }
        }
        val streamBody = buildString {
            append("BT\n/F1 11 Tf\n40 780 Td\n")
            textLines.forEachIndexed { i, line ->
                val esc = line.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
                if (i > 0) append("0 -16 Td\n")
                append("($esc) Tj\n")
            }
            append("ET\n")
        }
        val pdfBytes = buildString {
            append("%PDF-1.4\n")
            append("1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n")
            append("2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj\n")
            append("3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >> endobj\n")
            append("4 0 obj << /Length ${streamBody.toByteArray().size} >>\nstream\n$streamBody\nendstream\nendobj\n")
            append("5 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj\n")
            append("trailer << /Root 1 0 R >>\n%%EOF\n")
        }
        FileOutputStream(outFile).use { it.write(pdfBytes.toByteArray()) }
    }

    private fun drawPdfMinimap(
        canvas: Canvas,
        rect: RectF,
        routePoints: List<GpsReading>,
        damages: List<RoadDamageEntity>
    ) {
        val allLats = routePoints.map { it.latitude } + damages.map { it.latitude }
        val allLons = routePoints.map { it.longitude } + damages.map { it.longitude }
        if (allLats.isEmpty() || allLons.isEmpty()) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(100, 116, 139); textSize = 11f }
            canvas.drawText("No verified GPS coordinates recorded for this trip.", rect.left + 16f, rect.centerY(), p)
            return
        }
        val minLat = allLats.min()
        val maxLat = allLats.max()
        val minLon = allLons.min()
        val maxLon = allLons.max()
        val spanLat = (maxLat - minLat).coerceAtLeast(0.002)
        val spanLon = (maxLon - minLon).coerceAtLeast(0.002)

        fun mapX(lon: Double): Float = rect.left + 20f + (((lon - minLon) / spanLon).toFloat() * (rect.width() - 40f))
        fun mapY(lat: Double): Float = rect.bottom - 20f - (((lat - minLat) / spanLat).toFloat() * (rect.height() - 40f))

        if (routePoints.size >= 2) {
            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(2, 132, 199)
                strokeWidth = 3f
            }
            for (i in 1 until routePoints.size) {
                canvas.drawLine(
                    mapX(routePoints[i - 1].longitude),
                    mapY(routePoints[i - 1].latitude),
                    mapX(routePoints[i].longitude),
                    mapY(routePoints[i].latitude),
                    linePaint
                )
            }
        }
        damages.forEach { d ->
            val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = when (d.severity) {
                    RoadDamageSeverity.CRITICAL.name -> Color.rgb(220, 38, 38)
                    RoadDamageSeverity.HIGH.name -> Color.rgb(234, 88, 12)
                    RoadDamageSeverity.MEDIUM.name -> Color.rgb(217, 119, 6)
                    else -> Color.rgb(59, 130, 246)
                }
            }
            canvas.drawCircle(mapX(d.longitude), mapY(d.latitude), 5.5f, pinPaint)
        }
    }
}
