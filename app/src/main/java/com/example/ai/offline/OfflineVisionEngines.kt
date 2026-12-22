package com.example.ai.offline

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import com.example.data.local.EnrolledFaceEntity
import com.example.engine.ObjectTrackingEngine
import com.example.engine.SpeedDistanceAnalyzer
import com.example.model.BoundingBox
import com.example.model.CalibrationProfile
import com.example.model.DetectedFaceInfo
import com.example.model.DetectedObject
import com.example.model.ObjectCategory
import com.example.model.RawDetection
import com.example.model.SceneUnderstandingSnapshot
import com.example.model.VisionAnalysisResult
import com.example.model.VisionMode
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.TensorBuffer
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAG = "OfflineVisionEngines"
private const val COCO_ASSET_NAME = "coco_ssd_mobilenet_v1.tflite"
private const val COCO_LABELS_NAME = "coco_labelmap.txt"
private const val COCO_MODEL_VERSION = "v1"
private const val COCO_INPUT_DIM = 300
private const val COCO_INPUT_ELEMENTS = COCO_INPUT_DIM * COCO_INPUT_DIM * 3
private const val MIN_REQUIRED_FREE_MB = 48L

data class OfflineCapabilityStatus(
    val isCocoModelReady: Boolean,
    val activeAccelerator: String,
    val cocoClassCount: Int,
    val isFaceDetectorReady: Boolean,
    val isOcrReady: Boolean,
    val isImageLabelerReady: Boolean,
    val availableMemoryMb: Long,
    val statusDetail: String
)

private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { result ->
        if (cont.isActive) cont.resume(result)
    }
    addOnFailureListener { ex ->
        if (cont.isActive) cont.resumeWithException(ex)
    }
    addOnCanceledListener {
        if (cont.isActive) cont.cancel()
    }
}

class OfflineCocoObjectDetector(private val context: Context) : AutoCloseable {

    private val inferenceDispatcher = Executors.newSingleThreadExecutor { r ->
        Thread(r, "LiteRT-Coco-Thread").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    private var environment: Environment? = null
    private var compiledModel: CompiledModel? = null
    private val inputBuffers = mutableListOf<TensorBuffer>()
    private val outputBuffers = mutableListOf<TensorBuffer>()
    private val reusablePixels = IntArray(COCO_INPUT_DIM * COCO_INPUT_DIM)
    private val reusableRgbBytes = ByteArray(COCO_INPUT_ELEMENTS)

    @Volatile
    var activeAcceleratorLabel: String = "Initializing"
        private set

    @Volatile
    var initError: String? = null
        private set

    private val labels: List<String> by lazy { loadLabels(context) }

    suspend fun detect(bitmap: Bitmap, confidenceThreshold: Float): List<RawDetection> =
        withContext(inferenceDispatcher) {
            if (!ensureInitialized()) return@withContext emptyList()
            val model = compiledModel ?: return@withContext emptyList()
            if (inputBuffers.isEmpty() || outputBuffers.size < 4) return@withContext emptyList()

            val scaled = if (bitmap.width == COCO_INPUT_DIM && bitmap.height == COCO_INPUT_DIM) {
                bitmap
            } else {
                Bitmap.createScaledBitmap(bitmap, COCO_INPUT_DIM, COCO_INPUT_DIM, true)
            }
            try {
                scaled.getPixels(reusablePixels, 0, COCO_INPUT_DIM, 0, 0, COCO_INPUT_DIM, COCO_INPUT_DIM)
                var outIdx = 0
                for (px in reusablePixels) {
                    reusableRgbBytes[outIdx++] = ((px shr 16) and 0xFF).toByte()
                    reusableRgbBytes[outIdx++] = ((px shr 8) and 0xFF).toByte()
                    reusableRgbBytes[outIdx++] = (px and 0xFF).toByte()
                }
                inputBuffers[0].writeInt8(reusableRgbBytes)
                model.run(inputBuffers, outputBuffers)

                val locations = outputBuffers[0].readFloat()
                val classes = outputBuffers[1].readFloat()
                val scores = outputBuffers[2].readFloat()
                val countRaw = outputBuffers[3].readFloat().firstOrNull()?.toInt() ?: 0
                val maxDetections = minOf(countRaw.coerceIn(0, 10), scores.size, classes.size, locations.size / 4)

                val results = mutableListOf<RawDetection>()
                val effectiveFloor = (confidenceThreshold * 0.85f).coerceIn(0.32f, 0.85f)
                for (i in 0 until maxDetections) {
                    val score = scores[i].coerceIn(0f, 1f)
                    if (score < effectiveFloor) continue

                    val rawClassIdx = classes[i].toInt()
                    val labelIdx = rawClassIdx + 1
                    val rawLabel = labels.getOrNull(labelIdx)?.takeIf { it != "???" } ?: "Object #$rawClassIdx"
                    val formattedLabel = formatCocoLabel(rawLabel)
                    val category = mapCocoLabelToCategory(rawLabel)

                    val ymin = locations[i * 4].coerceIn(0f, 0.98f)
                    val xmin = locations[i * 4 + 1].coerceIn(0f, 0.98f)
                    val ymax = locations[i * 4 + 2].coerceIn((ymin + 0.02f).coerceAtMost(1f), 1f)
                    val xmax = locations[i * 4 + 3].coerceIn((xmin + 0.02f).coerceAtMost(1f), 1f)

                    results.add(
                        RawDetection(
                            label = formattedLabel,
                            category = category,
                            confidence = score,
                            box = BoundingBox(top = ymin, left = xmin, bottom = ymax, right = xmax),
                            notes = "Offline LiteRT COCO-SSD v1 ($activeAcceleratorLabel)"
                        )
                    )
                }
                results
            } catch (e: OutOfMemoryError) {
                Log.e(TAG, "Low memory during offline inference", e)
                initError = "Insufficient memory for on-device frame inference."
                emptyList()
            } catch (e: Exception) {
                Log.w(TAG, "Offline COCO inference failed: ${e.message}")
                emptyList()
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        }

    fun isReady(): Boolean = compiledModel != null

    fun supportedClassCount(): Int = labels.count { it.isNotBlank() && it != "???" }

    private fun ensureInitialized(): Boolean {
        if (compiledModel != null) return true
        val freeMb = availableMemoryMb(context)
        if (freeMb in 1 until MIN_REQUIRED_FREE_MB) {
            initError = "Low available RAM (${freeMb}MB) — skipping LiteRT load."
            activeAcceleratorLabel = "Low Memory"
            return false
        }

        val stagedFile = stageModelFile(context) ?: run {
            initError = "Offline asset $COCO_ASSET_NAME missing or unreadable."
            activeAcceleratorLabel = "Model Missing"
            return false
        }

        val env = environment ?: Environment.create().also { environment = it }

        if (tryCreateWithAccelerator(stagedFile.absolutePath, env, Accelerator.GPU, "GPU Delegate")) {
            return true
        }
        return tryCreateWithAccelerator(stagedFile.absolutePath, env, Accelerator.CPU, "CPU Fallback")
    }

    private fun tryCreateWithAccelerator(
        modelPath: String,
        env: Environment,
        accelerator: Accelerator,
        label: String
    ): Boolean {
        return try {
            val model = CompiledModel.create(modelPath, CompiledModel.Options(accelerator), env)
            val ins = model.createInputBuffers()
            val outs = model.createOutputBuffers()
            ins[0].writeInt8(ByteArray(COCO_INPUT_ELEMENTS))
            model.run(ins, outs)
            outs.firstOrNull()?.readFloat()

            compiledModel = model
            inputBuffers.addAll(ins)
            outputBuffers.addAll(outs)
            activeAcceleratorLabel = label
            initError = null
            true
        } catch (t: Throwable) {
            Log.w(TAG, "LiteRT $label init failed: ${t.message}")
            closeBuffersAndModel()
            initError = t.localizedMessage ?: "$label unavailable"
            false
        }
    }

    private fun closeBuffersAndModel() {
        (inputBuffers + outputBuffers).forEach { runCatching { it.close() } }
        inputBuffers.clear()
        outputBuffers.clear()
        runCatching { compiledModel?.close() }
        compiledModel = null
    }

    override fun close() {
        inferenceDispatcher.close()
        closeBuffersAndModel()
    }

    companion object {
        fun hasBundledAsset(context: Context): Boolean =
            runCatching { context.assets.open(COCO_ASSET_NAME).use { true } }.getOrDefault(false)

        fun availableMemoryMb(context: Context): Long = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0L
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            info.availMem / (1024L * 1024L)
        }.getOrDefault(0L)

        private fun stageModelFile(context: Context): File? = runCatching {
            val target = File(context.noBackupFilesDir, "$COCO_MODEL_VERSION-$COCO_ASSET_NAME")
            if (target.isFile && target.length() > 100_000L) return@runCatching target
            context.noBackupFilesDir.listFiles()?.forEach { old ->
                if (old.name.endsWith("-$COCO_ASSET_NAME")) old.delete()
            }
            val tmp = File("${target.path}.tmp")
            context.assets.open(COCO_ASSET_NAME).use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            target
        }.getOrNull()

        private fun loadLabels(context: Context): List<String> = runCatching {
            context.assets.open(COCO_LABELS_NAME).bufferedReader().useLines { seq ->
                seq.map { it.trim() }.toList()
            }
        }.getOrDefault(emptyList())

        fun formatCocoLabel(raw: String): String =
            raw.split(" ").filter { it.isNotBlank() }
                .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }

        fun mapCocoLabelToCategory(raw: String): ObjectCategory {
            val lower = raw.lowercase()
            return when (lower) {
                "person" -> ObjectCategory.PERSON
                "bicycle" -> ObjectCategory.BICYCLE
                "car" -> ObjectCategory.CAR
                "motorcycle" -> ObjectCategory.MOTORCYCLE
                "bus" -> ObjectCategory.BUS
                "truck" -> ObjectCategory.TRUCK
                "bird" -> ObjectCategory.BIRD
                "cat" -> ObjectCategory.CAT
                "dog" -> ObjectCategory.DOG
                "horse", "sheep", "cow", "elephant", "bear", "zebra", "giraffe" -> ObjectCategory.ANIMAL
                "traffic light" -> ObjectCategory.TRAFFIC_LIGHT
                "stop sign", "parking meter", "fire hydrant" -> ObjectCategory.ROAD_SIGN
                "potted plant" -> ObjectCategory.PLANT
                "tv", "laptop", "mouse", "remote", "keyboard", "cell phone" -> ObjectCategory.ELECTRONICS
                "chair", "couch", "bed", "dining table", "bench" -> ObjectCategory.FURNITURE
                else -> ObjectCategory.fromLabel(lower, lower)
            }
        }
    }
}

object OfflineFaceEngine {

    private val detector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .enableTracking()
            .setMinFaceSize(0.08f)
            .build()
        FaceDetection.getClient(options)
    }

    suspend fun detectFaces(
        bitmap: Bitmap,
        enrolledFaces: List<EnrolledFaceEntity>,
        allowEnrolledMatching: Boolean
    ): List<DetectedFaceInfo> = runCatching {
        val input = InputImage.fromBitmap(bitmap, 0)
        val faces = detector.process(input).awaitResult()
        val w = bitmap.width.toFloat().coerceAtLeast(1f)
        val h = bitmap.height.toFloat().coerceAtLeast(1f)

        faces.mapIndexed { idx, face ->
            val rect = face.boundingBox
            val box = BoundingBox(
                top = (rect.top / h).coerceIn(0f, 0.98f),
                left = (rect.left / w).coerceIn(0f, 0.98f),
                bottom = (rect.bottom / h).coerceIn(0.02f, 1f),
                right = (rect.right / w).coerceIn(0.02f, 1f)
            )
            val descriptor = computeFaceDescriptor(face)
            val match = if (allowEnrolledMatching && descriptor != null && enrolledFaces.isNotEmpty()) {
                matchDescriptorAgainstEnrolled(descriptor, enrolledFaces)
            } else {
                null
            }
            val smile = face.smilingProbability?.takeIf { it >= 0f }
            val trackId = face.trackingId?.let { "FACE-$it" } ?: "FACE-U${idx + 1}"

            DetectedFaceInfo(
                trackingId = trackId,
                box = box,
                enrolledIdentityName = match?.first,
                matchSimilarity = match?.second,
                isAuthorizedEnrolledMatch = match != null,
                smilingProbability = smile,
                landmarkSignatureJson = descriptor?.joinToString(",") { "%.5f".format(it) }.orEmpty()
            )
        }
    }.getOrDefault(emptyList())

    fun computeFaceDescriptor(face: Face): List<Float>? {
        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position ?: return null
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position ?: return null
        val dx = rightEye.x - leftEye.x
        val dy = rightEye.y - leftEye.y
        val interOcular = hypot(dx, dy)
        if (interOcular < 8f) return null

        val midX = (leftEye.x + rightEye.x) / 2f
        val midY = (leftEye.y + rightEye.y) / 2f
        val angle = atan2(dy, dx)
        val cosA = cos(-angle)
        val sinA = sin(-angle)

        val landmarkTypes = listOf(
            FaceLandmark.NOSE_BASE,
            FaceLandmark.MOUTH_LEFT,
            FaceLandmark.MOUTH_RIGHT,
            FaceLandmark.MOUTH_BOTTOM,
            FaceLandmark.LEFT_CHEEK,
            FaceLandmark.RIGHT_CHEEK
        )

        val coords = mutableListOf<Float>()
        landmarkTypes.forEach { type ->
            val pt = face.getLandmark(type)?.position
            if (pt != null) {
                val tx = (pt.x - midX) / interOcular
                val ty = (pt.y - midY) / interOcular
                coords.add(tx * cosA - ty * sinA)
                coords.add(tx * sinA + ty * cosA)
            } else {
                coords.add(0f)
                coords.add(0f)
            }
        }
        val box = face.boundingBox
        val aspect = (box.width().toFloat() / box.height().coerceAtLeast(1).toFloat()).coerceIn(0.4f, 1.8f)
        coords.add(aspect)
        coords.add((interOcular / box.width().coerceAtLeast(1)).coerceIn(0.15f, 0.85f))

        val norm = sqrt(coords.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(1e-4f)
        return coords.map { it / norm }
    }

    /**
     * Conservative geometric similarity check ONLY against user-enrolled local identities.
     * Never guesses or invents identities for unenrolled people.
     */
    fun matchDescriptorAgainstEnrolled(
        probe: List<Float>,
        enrolled: List<EnrolledFaceEntity>,
        minSimilarity: Float = 0.91f
    ): Pair<String, Float>? {
        if (enrolled.isEmpty()) return null
        val scored = enrolled.mapNotNull { entity ->
            val stored = entity.landmarkSignatureJson
                .split(",")
                .mapNotNull { it.trim().toFloatOrNull() }
            if (stored.size != probe.size || stored.isEmpty()) null
            else entity.displayName to cosineSimilarity(probe, stored)
        }.sortedByDescending { it.second }

        val best = scored.firstOrNull() ?: return null
        if (best.second < minSimilarity) return null
        val runnerUp = scored.getOrNull(1)
        if (runnerUp != null && (best.second - runnerUp.second) < 0.025f && runnerUp.second >= minSimilarity) {
            return null // Ambiguous match: refuse to guess identity
        }
        return best
    }

    private fun cosineSimilarity(a: List<Float>, b: List<Float>): Float {
        var dot = 0f
        var magA = 0f
        var magB = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            magA += a[i] * a[i]
            magB += b[i] * b[i]
        }
        val denom = sqrt(magA) * sqrt(magB)
        return if (denom <= 1e-5f) 0f else (dot / denom).coerceIn(-1f, 1f)
    }
}

object OfflineOcrEngine {
    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun recognizeText(bitmap: Bitmap): String = runCatching {
        val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).awaitResult()
        result.text.trim()
    }.getOrDefault("")
}

object OfflineImageLabeler {
    private val labeler by lazy {
        ImageLabeling.getClient(
            ImageLabelerOptions.Builder()
                .setConfidenceThreshold(0.55f)
                .build()
        )
    }

    suspend fun labelImage(bitmap: Bitmap): List<Pair<String, Float>> = runCatching {
        val labels = labeler.process(InputImage.fromBitmap(bitmap, 0)).awaitResult()
        labels.map { it.text to it.confidence }
    }.getOrDefault(emptyList())
}

data class OfflineLiveResult(
    val scene: SceneUnderstandingSnapshot,
    val rawDetections: List<RawDetection>,
    val detectedFaces: List<DetectedFaceInfo>,
    val sceneTags: List<String>
)

class OfflineVisionCoordinator(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    val cocoDetector = OfflineCocoObjectDetector(appContext)

    suspend fun capabilityStatus(): OfflineCapabilityStatus = withContext(kotlinx.coroutines.Dispatchers.Default) {
        val hasAsset = OfflineCocoObjectDetector.hasBundledAsset(appContext)
        val memMb = OfflineCocoObjectDetector.availableMemoryMb(appContext)
        OfflineCapabilityStatus(
            isCocoModelReady = hasAsset,
            activeAccelerator = if (cocoDetector.isReady()) cocoDetector.activeAcceleratorLabel else if (hasAsset) "Ready (Lazy Load)" else "Missing Asset",
            cocoClassCount = cocoDetector.supportedClassCount(),
            isFaceDetectorReady = true,
            isOcrReady = true,
            isImageLabelerReady = true,
            availableMemoryMb = memMb,
            statusDetail = cocoDetector.initError ?: "LiteRT COCO-SSD + Bundled ML Kit Face/OCR/Labeler Ready"
        )
    }

    suspend fun analyzeLiveScene(
        bitmap: Bitmap,
        confidenceThreshold: Float,
        faceConsentEnabled: Boolean,
        enrolledFaces: List<EnrolledFaceEntity>
    ): OfflineLiveResult {
        val cocoDetections = cocoDetector.detect(bitmap, confidenceThreshold)
        val faceInfos = if (faceConsentEnabled) {
            OfflineFaceEngine.detectFaces(
                bitmap = bitmap,
                enrolledFaces = enrolledFaces,
                allowEnrolledMatching = true
            )
        } else {
            emptyList()
        }
        val imageLabels = OfflineImageLabeler.labelImage(bitmap)

        // Merge enrolled/unenrolled face detections only if no duplicate overlap or append as Face category
        val combinedRaw = cocoDetections.toMutableList()
        faceInfos.forEach { f ->
            val label = if (f.isAuthorizedEnrolledMatch && !f.enrolledIdentityName.isNullOrBlank()) {
                "${f.enrolledIdentityName} (Enrolled)"
            } else {
                "Unenrolled Face"
            }
            combinedRaw.add(
                RawDetection(
                    label = label,
                    category = ObjectCategory.FACE,
                    confidence = f.matchSimilarity ?: 0.86f,
                    box = f.box,
                    notes = if (f.isAuthorizedEnrolledMatch) {
                        "Matched authorized local profile (${((f.matchSimilarity ?: 0f) * 100).toInt()}%)"
                    } else {
                        "Unenrolled face — unknown identities are never guessed"
                    }
                )
            )
        }

        val tagList = imageLabels.take(5).map { "${it.first} (${(it.second * 100).toInt()}%)" }
        val sceneType = imageLabels.firstOrNull()?.first ?: "Offline On-Device View"
        val summaryText = buildString {
            append("Offline On-Device Analysis (${cocoDetector.activeAcceleratorLabel}): ")
            if (combinedRaw.isNotEmpty()) {
                append("${combinedRaw.size} localized object(s)/face(s) detected. ")
            } else {
                append("No supported COCO object class crossed ${(confidenceThreshold * 100).toInt()}% confidence. ")
            }
            if (tagList.isNotEmpty()) {
                append("Scene tags: ${tagList.joinToString(", ")}.")
            }
        }

        val scene = SceneUnderstandingSnapshot(
            sceneType = sceneType,
            description = summaryText,
            relationships = buildList {
                if (combinedRaw.size >= 2) {
                    add("Localized ${combinedRaw.size} separate tracks in frame on-device")
                }
                if (imageLabels.isNotEmpty()) {
                    add("Top ML Kit context labels: ${imageLabels.take(3).joinToString(", ") { it.first }}")
                }
            },
            warnings = emptyList(),
            visibleText = "",
            updatedAtMillis = System.currentTimeMillis()
        )
        return OfflineLiveResult(
            scene = scene,
            rawDetections = combinedRaw,
            detectedFaces = faceInfos,
            sceneTags = imageLabels.map { it.first }
        )
    }

    suspend fun analyzeStillImageOffline(
        bitmap: Bitmap,
        mode: VisionMode,
        confidenceThreshold: Float
    ): VisionAnalysisResult {
        val detections = cocoDetector.detect(bitmap, confidenceThreshold)
        val labels = OfflineImageLabeler.labelImage(bitmap)
        val ocrText = if (mode == VisionMode.OCR || mode == VisionMode.INSPECT) {
            OfflineOcrEngine.recognizeText(bitmap)
        } else {
            runCatching { OfflineOcrEngine.recognizeText(bitmap) }.getOrDefault("")
        }
        val palette = extractDominantHexColors(bitmap)
        val findings = buildList {
            if (detections.isNotEmpty()) {
                val grouped = detections.groupBy { it.label }.map { (lbl, list) -> "$lbl ×${list.size}" }
                add("On-Device COCO Objects: ${grouped.joinToString(", ")}")
            } else {
                add("No COCO object classes above ${(confidenceThreshold * 100).toInt()}% threshold.")
            }
            if (labels.isNotEmpty()) {
                add("On-Device Scene Labels: ${labels.take(5).joinToString(", ") { "${it.first} (${(it.second * 100).toInt()}%)" }}")
            }
            if (ocrText.isNotBlank()) {
                add("Offline OCR extracted ${ocrText.length} characters.")
            }
            add("Runtime: LiteRT COCO-SSD v1 (${cocoDetector.activeAcceleratorLabel}) + ML Kit Offline")
        }

        val title = when {
            mode == VisionMode.OCR && ocrText.isNotBlank() -> "Offline OCR Scan"
            detections.isNotEmpty() -> detections.first().label
            labels.isNotEmpty() -> labels.first().first
            else -> "Offline Visual Inspection"
        }

        return VisionAnalysisResult(
            title = title,
            category = labels.firstOrNull()?.first ?: "Offline On-Device",
            confidenceNote = "Offline Mode · ${cocoDetector.activeAcceleratorLabel}",
            summary = if (mode == VisionMode.OCR && ocrText.isNotBlank()) {
                "Extracted visible text completely offline using on-device ML Kit Text Recognition."
            } else {
                "Analyzed locally without network access using LiteRT COCO-SSD (${cocoDetector.supportedClassCount()} supported object classes) and ML Kit Image Labeling."
            },
            keyFindings = findings,
            extractedText = ocrText,
            colorHexes = palette,
            suggestedFollowUps = listOf(
                "Switch to Auto or Online Priority for open-world Gemini Q&A"
            )
        )
    }

    suspend fun analyzeVideoFramesOffline(
        frames: List<Bitmap>,
        confidenceThreshold: Float
    ): Pair<String, List<DetectedObject>> {
        if (frames.isEmpty()) return "No video frames could be decoded." to emptyList()
        val tracker = ObjectTrackingEngine()
        val speedAnalyzer = SpeedDistanceAnalyzer()
        val calibration = CalibrationProfile(isCalibrated = false)
        val allTracks = linkedMapOf<String, DetectedObject>()
        val perFrameSummaries = mutableListOf<String>()

        frames.forEachIndexed { idx, frame ->
            val raw = cocoDetector.detect(frame, confidenceThreshold)
            val tracked = tracker.updateTracks(
                detections = raw,
                timestampMs = (idx + 1) * 1000L,
                calibration = calibration,
                speedDistanceAnalyzer = speedAnalyzer
            )
            tracked.forEach { allTracks[it.trackingId] = it }
            val summaryLine = if (tracked.isEmpty()) {
                "Frame ${idx + 1}: No COCO objects above threshold"
            } else {
                "Frame ${idx + 1}: " + tracked.joinToString(", ") {
                    "${it.label} [${it.trackingId}] ${(it.confidence * 100).toInt()}% (${it.motionStatus})"
                }
            }
            perFrameSummaries.add(summaryLine)
        }

        val report = buildString {
            appendLine("Offline Video Frame Tracking Summary (${frames.size} sampled frames)")
            appendLine("Engine: LiteRT COCO-SSD v1 (${cocoDetector.activeAcceleratorLabel}) · Network: Offline")
            appendLine("Unique Tracked Objects Across Frames: ${allTracks.size}")
            appendLine()
            perFrameSummaries.forEach { appendLine(it) }
        }
        return report to allTracks.values.toList()
    }

    override fun close() {
        cocoDetector.close()
    }

    companion object {
        fun extractDominantHexColors(bitmap: Bitmap, maxColors: Int = 5): List<String> {
            val w = bitmap.width
            val h = bitmap.height
            if (w <= 0 || h <= 0) return emptyList()
            val buckets = mutableMapOf<Int, Int>()
            val stepX = (w / 18).coerceAtLeast(1)
            val stepY = (h / 18).coerceAtLeast(1)
            for (y in 0 until h step stepY) {
                for (x in 0 until w step stepX) {
                    val px = bitmap.getPixel(x, y)
                    val r = (Color.red(px) / 32) * 32 + 16
                    val g = (Color.green(px) / 32) * 32 + 16
                    val b = (Color.blue(px) / 32) * 32 + 16
                    val key = Color.rgb(r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))
                    buckets[key] = (buckets[key] ?: 0) + 1
                }
            }
            return buckets.entries.sortedByDescending { it.value }
                .take(maxColors)
                .map { "#%06X".format(0xFFFFFF and it.key) }
        }
    }
}

/**
 * Lightweight on-device road surface anomaly pre-screener.
 * Explicitly honest: flags suspicious sunken dark regions with edge disruption as UNCONFIRMED offline anomalies;
 * never labels shadows or lane markings as confirmed potholes or claims metric depth from pixels.
 */
object OfflineRoadSurfaceAnalyzer {

    data class SurfaceAnomalyBox(
        val box: BoundingBox,
        val anomalyScore: Float,
        val contrastRatio: Float,
        val edgeDensity: Float,
        val note: String
    )

    fun scanLowerRoadRoi(bitmap: Bitmap): List<SurfaceAnomalyBox> {
        val sampleW = 160
        val sampleH = 120
        val scaled = Bitmap.createScaledBitmap(bitmap, sampleW, sampleH, true)
        return try {
            val pixels = IntArray(sampleW * sampleH)
            scaled.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
            val luma = FloatArray(pixels.size)
            for (i in pixels.indices) {
                val p = pixels[i]
                luma[i] = 0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)
            }

            // Road surface typically occupies lower 55% of frame (rows 54..114)
            val yStart = (sampleH * 0.45f).toInt()
            val roadPixels = luma.sliceArray((yStart * sampleW) until (sampleH * sampleW))
            val roadMean = roadPixels.average().toFloat().coerceAtLeast(10f)

            val gridCols = 4
            val gridRows = 2
            val cellW = sampleW / gridCols
            val cellH = (sampleH - yStart) / gridRows
            val candidates = mutableListOf<SurfaceAnomalyBox>()

            for (gr in 0 until gridRows) {
                for (gc in 0 until gridCols) {
                    val x0 = gc * cellW
                    val y0 = yStart + gr * cellH
                    var darkCount = 0
                    var brightCount = 0
                    var edgeSum = 0f
                    var cellSum = 0f
                    val total = cellW * cellH

                    for (y in y0 until (y0 + cellH - 1)) {
                        for (x in x0 until (x0 + cellW - 1)) {
                            val idx = y * sampleW + x
                            val cur = luma[idx]
                            cellSum += cur
                            if (cur < roadMean * 0.62f) darkCount++
                            if (cur > 210f) brightCount++ // Exclude bright glare / road paint lines
                            val gx = abs(luma[idx + 1] - cur)
                            val gy = abs(luma[idx + sampleW] - cur)
                            if (gx + gy > 32f) edgeSum += 1f
                        }
                    }

                    val darkFraction = darkCount.toFloat() / total
                    val brightFraction = brightCount.toFloat() / total
                    val edgeFraction = edgeSum / total
                    val cellMean = cellSum / total

                    // Require localized dark basin AND rough fractured edges while filtering uniform shadows (low edges)
                    // and white road lane paint (high brightFraction)
                    if (darkFraction in 0.14f..0.68f &&
                        edgeFraction > 0.16f &&
                        brightFraction < 0.22f &&
                        cellMean < roadMean * 0.88f
                    ) {
                        val score = (0.40f + darkFraction * 0.35f + edgeFraction * 0.25f).coerceIn(0.40f, 0.64f)
                        candidates.add(
                            SurfaceAnomalyBox(
                                box = BoundingBox(
                                    top = (y0.toFloat() / sampleH).coerceIn(0f, 0.95f),
                                    left = (x0.toFloat() / sampleW).coerceIn(0f, 0.95f),
                                    bottom = ((y0 + cellH).toFloat() / sampleH).coerceIn(0.05f, 1f),
                                    right = ((x0 + cellW).toFloat() / sampleW).coerceIn(0.05f, 1f)
                                ),
                                anomalyScore = score,
                                contrastRatio = darkFraction,
                                edgeDensity = edgeFraction,
                                note = "Offline surface texture/basin anomaly — unconfirmed; sync online or inspect manually to verify pothole/crack."
                            )
                        )
                    }
                }
            }
            candidates.sortedByDescending { it.anomalyScore }.take(3)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }
}
