package com.example.model

enum class RoadDamageSeverity(val label: String, val priorityWeight: Int) {
    LOW("Low (Minor Observation)", 1),
    MEDIUM("Medium (Qualifying Damage)", 2),
    HIGH("High (Hazardous)", 3),
    CRITICAL("Critical (Accident Risk)", 4)
}

enum class RoadDamageGroup(val label: String) {
    POTHOLE("Potholes"),
    SURFACE("Road Surface Damage"),
    INFRASTRUCTURE("Infrastructure Problems"),
    UNCERTAIN("Unconfirmed / Screening")
}

enum class RoadDamageType(
    val label: String,
    val group: RoadDamageGroup,
    val defaultMajorEligible: Boolean,
    val defaultAreaSqM: Float,
    val assumedDepthMeters: Float
) {
    // A. Potholes
    SMALL_POTHOLE("Small Pothole", RoadDamageGroup.POTHOLE, false, 0.18f, 0.04f),
    MEDIUM_POTHOLE("Medium Pothole", RoadDamageGroup.POTHOLE, true, 0.55f, 0.08f),
    LARGE_POTHOLE("Large Pothole", RoadDamageGroup.POTHOLE, true, 1.35f, 0.12f),
    DEEP_POTHOLE("Deep Pothole", RoadDamageGroup.POTHOLE, true, 1.60f, 0.18f),
    WATER_FILLED_POTHOLE("Water-Filled Pothole", RoadDamageGroup.POTHOLE, true, 1.25f, 0.12f),
    PARTIALLY_WATER_HIDDEN_POTHOLE("Water-Partially Hidden Pothole", RoadDamageGroup.POTHOLE, true, 1.05f, 0.10f),

    // B. Road Surface Damage
    BROKEN_ROAD_SURFACE("Broken Road Surface", RoadDamageGroup.SURFACE, true, 2.40f, 0.08f),
    CRACKED_ASPHALT("Cracked Asphalt", RoadDamageGroup.SURFACE, false, 1.10f, 0.03f),
    LONGITUDINAL_CRACK("Longitudinal Crack", RoadDamageGroup.SURFACE, true, 1.80f, 0.04f),
    TRANSVERSE_CRACK("Transverse Crack", RoadDamageGroup.SURFACE, true, 1.50f, 0.04f),
    ALLIGATOR_CRACKING("Alligator Cracking", RoadDamageGroup.SURFACE, true, 2.80f, 0.06f),
    MISSING_PAVEMENT("Broken / Missing Pavement", RoadDamageGroup.SURFACE, true, 3.20f, 0.10f),
    EXPOSED_SUBBASE("Exposed Underlying Road Layers", RoadDamageGroup.SURFACE, true, 3.50f, 0.12f),
    UNEVEN_SURFACE("Uneven Road Surface", RoadDamageGroup.SURFACE, false, 1.80f, 0.04f),
    DAMAGED_ROAD_EDGE("Damaged Road Edge", RoadDamageGroup.SURFACE, true, 2.00f, 0.08f),
    ROAD_DEPRESSION("Depression / Sinking Road Section", RoadDamageGroup.SURFACE, true, 3.00f, 0.11f),
    DAMAGED_SPEED_BREAKER("Damaged Speed Breaker", RoadDamageGroup.SURFACE, true, 1.90f, 0.09f),
    ROAD_EROSION("Large Road Erosion", RoadDamageGroup.SURFACE, true, 3.80f, 0.14f),

    // C. Road Infrastructure Problems
    BROKEN_MANHOLE("Broken / Missing Manhole Cover", RoadDamageGroup.INFRASTRUCTURE, true, 0.85f, 0.15f),
    OPEN_MANHOLE("Open Manhole Hazard", RoadDamageGroup.INFRASTRUCTURE, true, 0.90f, 0.20f),
    DAMAGED_DRAINAGE_COVER("Damaged Drainage Cover", RoadDamageGroup.INFRASTRUCTURE, true, 1.10f, 0.12f),
    BROKEN_ROADSIDE_DRAIN("Broken Roadside Drain", RoadDamageGroup.INFRASTRUCTURE, true, 2.10f, 0.15f),
    DAMAGED_ROAD_BARRIER("Damaged Road Barrier", RoadDamageGroup.INFRASTRUCTURE, true, 2.00f, 0.06f),

    // Uncertain / Unsupported
    UNCONFIRMED_SURFACE_ANOMALY("Unconfirmed Surface Anomaly", RoadDamageGroup.UNCERTAIN, false, 0.60f, 0.05f),
    MINOR_SURFACE_WEAR("Minor Cosmetic Surface Wear", RoadDamageGroup.SURFACE, false, 0.12f, 0.02f);

    companion object {
        fun fromRawLabel(raw: String): RoadDamageType {
            val l = raw.lowercase()
            return when {
                "open manhole" in l -> OPEN_MANHOLE
                "manhole" in l -> BROKEN_MANHOLE
                "drainage cover" in l || "drain grate" in l -> DAMAGED_DRAINAGE_COVER
                "roadside drain" in l || "drain" in l -> BROKEN_ROADSIDE_DRAIN
                "barrier" in l || "guardrail" in l -> DAMAGED_ROAD_BARRIER
                "speed breaker" in l || "speed bump" in l -> DAMAGED_SPEED_BREAKER
                "partially hidden" in l && "water" in l -> PARTIALLY_WATER_HIDDEN_POTHOLE
                "water" in l && "pothole" in l -> WATER_FILLED_POTHOLE
                "deep pothole" in l -> DEEP_POTHOLE
                "large pothole" in l -> LARGE_POTHOLE
                "medium pothole" in l -> MEDIUM_POTHOLE
                "small pothole" in l -> SMALL_POTHOLE
                "pothole" in l -> MEDIUM_POTHOLE
                "alligator" in l -> ALLIGATOR_CRACKING
                "longitudinal" in l -> LONGITUDINAL_CRACK
                "transverse" in l -> TRANSVERSE_CRACK
                "crack" in l -> CRACKED_ASPHALT
                "exposed" in l || "sub-base" in l || "subbase" in l -> EXPOSED_SUBBASE
                "missing pavement" in l || "missing asphalt" in l -> MISSING_PAVEMENT
                "erosion" in l -> ROAD_EROSION
                "depression" in l || "sinking" in l -> ROAD_DEPRESSION
                "edge" in l -> DAMAGED_ROAD_EDGE
                "uneven" in l -> UNEVEN_SURFACE
                "broken" in l -> BROKEN_ROAD_SURFACE
                "minor" in l || "cosmetic" in l || "scratch" in l || "stone" in l || "brick" in l -> MINOR_SURFACE_WEAR
                else -> UNCONFIRMED_SURFACE_ANOMALY
            }
        }
    }
}

enum class GpsTrackingStatus(val label: String) {
    GPS_INACTIVE("GPS INACTIVE (Road Scan OFF)"),
    GPS_PERMISSION_REQUIRED("GPS PERMISSION REQUIRED"),
    GPS_ACTIVE("GPS ACTIVE"),
    GPS_SIGNAL_WEAK("GPS SIGNAL WEAK"),
    GPS_UNAVAILABLE("GPS UNAVAILABLE")
}

enum class RoadVerificationStatus(val label: String) {
    AI_DETECTED("AI Detected"),
    UNVERIFIED_OFFLINE("Pending Verification"),
    USER_CONFIRMED("User Confirmed"),
    FALSE_POSITIVE_DISMISSED("Dismissed (False Detection)")
}

enum class RoadSyncStatus(val label: String) {
    PENDING_SYNC("PENDING SYNC"),
    SYNCED("SYNCED"),
    SYNC_FAILED("SYNC FAILED")
}

enum class ComplaintStatus(val label: String) {
    PREPARED("PREPARED"),
    SUBMITTED("SUBMITTED"),
    RECEIVED("RECEIVED"),
    UNDER_REVIEW("UNDER REVIEW"),
    ACTION_REQUIRED("ACTION REQUIRED"),
    REPAIR_IN_PROGRESS("REPAIR IN PROGRESS"),
    RESOLVED("RESOLVED"),
    REJECTED("REJECTED")
}

data class GpsReading(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val timestampMillis: Long,
    val provider: String = "fused",
    val roadName: String = "",
    val cityRegion: String = "",
    val country: String = "",
    val countryCode: String = ""
)

data class RawRoadDamageDetection(
    val damageType: RoadDamageType,
    val severity: RoadDamageSeverity,
    val confidence: Float,
    val box: BoundingBox,
    val description: String,
    val estimatedDimensionsNote: String,
    val safetyRiskNote: String,
    val isMajorHazard: Boolean,
    val isUncertain: Boolean = false
)

data class RoadRepairCostEstimate(
    val areaSqM: Float,
    val assumedDepthM: Float,
    val volumeCuM: Float,
    val asphaltKg: Float,
    val bitumenKg: Float,
    val aggregateCuM: Float,
    val materialCost: Double,
    val labourCost: Double,
    val machineryCost: Double,
    val transportCost: Double,
    val totalEstimatedCost: Double,
    val currencyCode: String,
    val currencySymbol: String,
    val benchmarkSource: String,
    val calculationTimestamp: Long,
    val estimateDisclaimer: String = "AI Engineering Estimate Only — NOT an official government tender, invoice, or approved expenditure."
)

data class GovernmentAuthorityInfo(
    val authorityId: String,
    val departmentName: String,
    val jurisdictionLevel: String,
    val officialWebsite: String,
    val complaintPortalUrl: String,
    val officialEmail: String,
    val apiEndpoint: String,
    val geographicJurisdiction: String,
    val acceptedFormats: String,
    val isOwnershipVerified: Boolean,
    val verificationNote: String
)

data class FinancialSummarySnapshot(
    val estimatedRoadRepairValue: Double = 0.0,
    val vehicleDamageClaimsTotal: Double = 0.0,
    val pendingCompensation: Double = 0.0,
    val approvedCompensation: Double = 0.0,
    val receivedCompensation: Double = 0.0,
    val withdrawableBalance: Double = 0.0,
    val currencySymbol: String = "₹",
    val payoutGatewayNotice: String = "No external bank/payment payout provider credentials configured. Only verified received payouts appear in withdrawable balance."
)
