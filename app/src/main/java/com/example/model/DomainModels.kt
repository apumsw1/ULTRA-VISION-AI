package com.example.model

import kotlin.math.max
import kotlin.math.min

enum class OnlineServiceStatus(val label: String) {
    ONLINE("Online"),
    CONNECTING("Connecting"),
    AI_PROCESSING("AI Processing"),
    DETECTION_ACTIVE("Detection Active"),
    OFFLINE_ACTIVE("Offline AI Active"),
    INTERNET_DISCONNECTED("Internet Disconnected"),
    AI_SERVICE_UNAVAILABLE("AI Service Unavailable")
}

enum class AiProcessingMode(val label: String, val subtitle: String) {
    AUTO("Auto (Online + Offline)", "Use Gemini online when connected; LiteRT + ML Kit offline otherwise"),
    ONLINE_PRIORITY("Online Priority", "Require Gemini cloud multimodal AI"),
    OFFLINE_ONLY("Offline Only", "Strict on-device LiteRT + ML Kit — zero network uploads")
}

data class AiExecutionMetadata(
    val providerName: String = "Gemini AI Logic",
    val modelName: String = "gemini-4-hydrogen",
    val isOffline: Boolean = false,
    val usedFallback: Boolean = false,
    val workersAiStatus: String = "Not Configured",
    val acceleratorLabel: String = "Cloud",
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class DetectedFaceInfo(
    val trackingId: String,
    val box: BoundingBox,
    val enrolledIdentityName: String? = null,
    val matchSimilarity: Float? = null,
    val isAuthorizedEnrolledMatch: Boolean = false,
    val smilingProbability: Float? = null,
    val landmarkSignatureJson: String = ""
) {
    val displayLabel: String
        get() = if (isAuthorizedEnrolledMatch && !enrolledIdentityName.isNullOrBlank()) {
            enrolledIdentityName
        } else {
            "Unenrolled Face"
        }
}

enum class VisionMenu(
    val id: String,
    val title: String,
    val shortTitle: String,
    val subtitle: String,
    val group: String
) {
    LIVE_VISION("live_vision", "Live Vision", "Live Vision", "Real-time embedded detection & tracking", "Core Vision"),
    OBJECT_DETECTION("object_detection", "Object Detection", "Objects", "Multi-category detection & confidence filter", "Core Vision"),
    ROAD_SCAN_AI("road_scan_ai", "Road Scan AI", "Road Scan", "Live road damage, GPS & Road Trip Inspection", "Road Inspection & Complaint Center"),
    ROAD_DAMAGE_MAP("road_damage_map", "GPS Road Damage Map", "Road Map", "Map pins, route path, filters & navigation", "Road Inspection & Complaint Center"),
    ROAD_COMPLAINT_CENTER("road_complaint_center", "Road Inspection & Complaint Center", "Complaints", "Repair costs, PDF, govt complaints, vehicle claims & wallet", "Road Inspection & Complaint Center"),
    PLANT_NATURE("plant_nature", "Plant & Nature Recognition", "Plants", "Multi-tree, flower & botanical ID", "Nature & People"),
    FACE_PERSON("face_person", "Face & Person Detection", "People", "Authorized enrolled face matching & privacy", "Nature & People"),
    OBJECT_COUNTING("object_counting", "Object Counting", "Counting", "Category counters, zones & entry/exit flow", "Analytics"),
    SPEED_DISTANCE("speed_distance", "Speed & Distance Analysis", "Speed/Dist", "Calibrated range & trajectory estimates", "Analytics"),
    SPATIAL_3D("spatial_3d", "3D Spatial Visualization", "3D View", "Interactive 3D estimated scene projection", "Analytics"),
    IMAGE_MATCHING("image_matching", "Image Matching & Search", "Matching", "Online reference photos & source links", "Search & Scene"),
    SCENE_UNDERSTANDING("scene_understanding", "Scene Understanding", "Scene VQA", "Full scene relationships & visual Q&A", "Search & Scene"),
    PHOTO_EVIDENCE("photo_evidence", "Photo Evidence", "Photo", "Clean & AI-annotated photo capture", "Capture"),
    VIDEO_RECORDING("video_recording", "Video Recording", "Video", "Video recorder, gallery import & frame AI", "Capture"),
    OCR_SCANNER("ocr_scanner", "OCR & Text Scanner", "OCR Text", "Camera & offline/online text extraction", "Inspect"),
    IMAGE_ANALYSIS("image_analysis", "Image Analysis", "Analyze", "Deep inspection, palette & follow-up chat", "Inspect"),
    FILE_UPLOAD("file_upload", "File Upload", "Upload", "Analyze photos, videos & documents", "Inspect"),
    EVIDENCE_GALLERY("evidence_gallery", "Old Files & Evidence Gallery", "Gallery", "Browse original & annotated files + Vault", "Storage"),
    REPORTS_HISTORY("reports_history", "Reports & History", "Reports", "Exportable detection, count, OCR & road logs", "Storage"),
    PROCESSING_CENTER("processing_center", "Processing Center", "Queue", "Live tasks, failures & retry controls", "System"),
    SETTINGS("settings", "Settings", "Settings", "Camera, Offline AI, Auto Complaint & privacy", "System")
}

enum class ObjectCategory(
    val label: String,
    val group: String,
    val countableByDefault: Boolean = true,
    val defaultRealHeightMeters: Float = 1.0f
) {
    PERSON("Person", "People & Animals", true, 1.7f),
    FACE("Face", "People & Animals", false, 0.24f),
    DOG("Dog", "People & Animals", true, 0.55f),
    CAT("Cat", "People & Animals", true, 0.30f),
    BIRD("Bird", "People & Animals", true, 0.22f),
    ANIMAL("Animal", "People & Animals", true, 0.90f),
    CAR("Car", "Vehicles", true, 1.50f),
    BICYCLE("Bicycle", "Vehicles", true, 1.05f),
    MOTORCYCLE("Motorcycle", "Vehicles", true, 1.15f),
    BUS("Bus", "Vehicles", true, 3.10f),
    TRUCK("Truck", "Vehicles", true, 2.80f),
    VEHICLE("Vehicle", "Vehicles", true, 1.60f),
    TREE("Tree", "Nature & Plants", true, 4.50f),
    FLOWER("Flower", "Nature & Plants", true, 0.35f),
    GRASS("Grass", "Nature & Plants", false, 0.25f),
    BUSH("Bush", "Nature & Plants", true, 1.20f),
    PLANT("Plant", "Nature & Plants", true, 0.60f),
    BUILDING("Building", "Environment", false, 9.0f),
    ROAD_SIGN("Road Sign", "Environment", true, 0.75f),
    TRAFFIC_LIGHT("Traffic Light", "Environment", true, 0.90f),
    ELECTRONICS("Electronics", "Objects", true, 0.25f),
    FURNITURE("Furniture", "Objects", true, 0.85f),
    OBJECT("Object", "Objects", true, 0.50f),
    UNKNOWN("Unknown Object", "Uncertain", false, 1.0f);

    companion object {
        fun fromLabel(rawCategory: String?, rawLabel: String?): ObjectCategory {
            val combined = "${rawCategory.orEmpty()} ${rawLabel.orEmpty()}".lowercase()
            return when {
                "face" in combined -> FACE
                "person" in combined || "pedestrian" in combined || "human" in combined || "man" in combined || "woman" in combined -> PERSON
                "dog" in combined || "puppy" in combined -> DOG
                "cat" in combined || "kitten" in combined -> CAT
                "bird" in combined || "pigeon" in combined || "crow" in combined -> BIRD
                "elephant" in combined || "horse" in combined || "cow" in combined || "sheep" in combined || "zebra" in combined || "giraffe" in combined || "bear" in combined || "animal" in combined -> ANIMAL
                "bicycle" in combined || ("bike" in combined && "motor" !in combined) -> BICYCLE
                "motorcycle" in combined || "motorbike" in combined || "scooter" in combined -> MOTORCYCLE
                "bus" in combined -> BUS
                "truck" in combined || "lorry" in combined -> TRUCK
                "car" in combined || "sedan" in combined || "suv" in combined || "van" in combined -> CAR
                "vehicle" in combined -> VEHICLE
                "tree" in combined || "oak" in combined || "pine" in combined || "palm" in combined -> TREE
                "flower" in combined || "rose" in combined || "daisy" in combined || "blossom" in combined -> FLOWER
                "grass" in combined || "lawn" in combined || "turf" in combined -> GRASS
                "bush" in combined || "shrub" in combined || "hedge" in combined -> BUSH
                "plant" in combined || "leaf" in combined || "crop" in combined || "mushroom" in combined || "fruit" in combined || "vegetable" in combined -> PLANT
                "traffic light" in combined -> TRAFFIC_LIGHT
                "sign" in combined || "hydrant" in combined -> ROAD_SIGN
                "building" in combined || "house" in combined || "structure" in combined -> BUILDING
                "phone" in combined || "laptop" in combined || "screen" in combined || "monitor" in combined || "camera" in combined || "keyboard" in combined || "tv" in combined -> ELECTRONICS
                "chair" in combined || "table" in combined || "desk" in combined || "sofa" in combined || "couch" in combined || "bench" in combined || "bed" in combined -> FURNITURE
                "unknown" in combined -> UNKNOWN
                else -> OBJECT
            }
        }
    }
}

data class BoundingBox(
    val top: Float,
    val left: Float,
    val bottom: Float,
    val right: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0.01f)
    val height: Float get() = (bottom - top).coerceAtLeast(0.01f)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val area: Float get() = width * height

    fun iou(other: BoundingBox): Float {
        val interLeft = max(left, other.left)
        val interTop = max(top, other.top)
        val interRight = min(right, other.right)
        val interBottom = min(bottom, other.bottom)
        val interW = max(0f, interRight - interLeft)
        val interH = max(0f, interBottom - interTop)
        val interArea = interW * interH
        val union = area + other.area - interArea
        return if (union <= 0f) 0f else interArea / union
    }

    fun positionLabel(): String {
        val v = when {
            centerY < 0.33f -> "Upper"
            centerY > 0.67f -> "Lower"
            else -> "Center"
        }
        val h = when {
            centerX < 0.33f -> "Left"
            centerX > 0.67f -> "Right"
            else -> "Middle"
        }
        return if (v == "Center" && h == "Middle") "Center" else "$v-$h"
    }
}

data class RawDetection(
    val label: String,
    val category: ObjectCategory,
    val confidence: Float,
    val box: BoundingBox,
    val visualPresentation: String? = null,
    val speciesHint: String? = null,
    val notes: String = ""
)

data class TrackPoint(
    val x: Float,
    val y: Float,
    val timestampMs: Long
)

data class DetectedObject(
    val trackingId: String,
    val label: String,
    val category: ObjectCategory,
    val confidence: Float,
    val box: BoundingBox,
    val positionLabel: String,
    val motionStatus: String,
    val distanceBand: String,
    val estimatedDistanceMeters: Float?,
    val estimatedSpeedMps: Float?,
    val isCalibratedEstimate: Boolean,
    val isUncertain: Boolean,
    val visualPresentation: String? = null,
    val speciesHint: String? = null,
    val notes: String = "",
    val trajectory: List<TrackPoint> = emptyList()
)

data class SceneUnderstandingSnapshot(
    val sceneType: String = "Standby",
    val description: String = "Point the camera or capture a frame to inspect the scene.",
    val relationships: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val visibleText: String = "",
    val updatedAtMillis: Long = 0L
)

data class PlantDetailInfo(
    val commonName: String,
    val possibleSpecies: String,
    val scientificName: String,
    val plantFamily: String,
    val characteristics: List<String>,
    val similarSpecies: List<String>,
    val identificationConfidence: String,
    val uncertaintyNote: String,
    val sourceNote: String,
    val searchQueries: List<String>
)

data class OnlineMatchResult(
    val title: String,
    val subtitle: String,
    val scientificName: String = "",
    val family: String = "",
    val description: String,
    val thumbnailUrl: String? = null,
    val sourceUrl: String,
    val sourceName: String,
    val similarityNote: String
)

enum class CountingZoneMode(val label: String) {
    FULL_FRAME("Full Frame"),
    CENTER_ZONE("Center Counting Zone"),
    VIRTUAL_LINE("Virtual Crossing Line")
}

data class PersonCountingStats(
    val totalCount: Int = 0,
    val malePresentationEstimate: Int = 0,
    val femalePresentationEstimate: Int = 0,
    val unclassifiedCount: Int = 0
)

data class CountingSnapshot(
    val selectedCategories: Set<ObjectCategory> = setOf(
        ObjectCategory.PERSON,
        ObjectCategory.CAR,
        ObjectCategory.TREE
    ),
    val countsByCategory: Map<ObjectCategory, Int> = emptyMap(),
    val personStats: PersonCountingStats = PersonCountingStats(),
    val isCountingActive: Boolean = true,
    val isPaused: Boolean = false,
    val zoneMode: CountingZoneMode = CountingZoneMode.FULL_FRAME,
    val duplicatePreventionEnabled: Boolean = true,
    val personPresentationEstimateEnabled: Boolean = false,
    val uniqueTracksCounted: Int = 0,
    val entriesCount: Int = 0,
    val exitsCount: Int = 0
)

data class CalibrationProfile(
    val isCalibrated: Boolean = false,
    val referenceCategory: ObjectCategory = ObjectCategory.PERSON,
    val referenceHeightMeters: Float = 1.7f,
    val focalFactor: Float = 1.15f
)

enum class TaskState(val label: String) {
    RUNNING("Running"),
    COMPLETED("Completed"),
    FAILED("Failed")
}

data class ProcessingTask(
    val id: String,
    val title: String,
    val stageDescription: String,
    val state: TaskState,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val completedAtMillis: Long? = null,
    val errorMessage: String? = null
)

enum class EvidenceCategory(val label: String) {
    CAPTURED_PHOTO("Captured Photos"),
    AI_EVIDENCE_PHOTO("AI Evidence Photos"),
    CLEAN_PHOTO("Clean Photos"),
    RECORDED_VIDEO("Recorded Videos"),
    ROAD_DAMAGE("Road Damage Evidence"),
    VEHICLE_DAMAGE("Vehicle Damage Photos"),
    PLANT_ID("Plant Identification"),
    OBJECT_DETECTION("Object Detection Reports"),
    COUNTING_REPORT("Counting Reports"),
    OCR_RESULT("OCR Results"),
    UPLOADED_FILE("Uploaded Files")
}

enum class ReportCategory(val label: String) {
    OBJECT_DETECTION("Object Detection"),
    COUNTING("Counting"),
    PLANT_IDENTIFICATION("Plant Identification"),
    IMAGE_MATCHING("Image Matching"),
    OCR("OCR"),
    PHOTO_EVIDENCE("Photo Evidence"),
    VIDEO_ANALYSIS("Video Analysis"),
    ROAD_INSPECTION("Road Inspection Reports")
}

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Obsidian Dark"),
    LIGHT("Daylight")
}

enum class AiResponseDetail(val label: String) {
    CONCISE("Concise"),
    BALANCED("Balanced"),
    DETAILED("Detailed")
}
