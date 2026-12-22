package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.UltraVisionApplication
import com.example.model.AiExecutionMetadata
import com.example.model.AiResponseDetail
import com.example.model.BoundingBox
import com.example.model.ChatTurn
import com.example.model.ObjectCategory
import com.example.model.PlantDetailInfo
import com.example.model.RawDetection
import com.example.model.RawRoadDamageDetection
import com.example.model.RoadDamageSeverity
import com.example.model.RoadDamageType
import com.example.model.SceneUnderstandingSnapshot
import com.example.model.VisionAnalysisResult
import com.example.model.VisionMode
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "VisionAiRepository"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class LiveSceneDetectionPayload(
    val scene: SceneUnderstandingSnapshot,
    val detections: List<RawDetection>
)

data class RoadDamageDetectionPayload(
    val roadSurfaceCondition: String,
    val hazards: List<RawRoadDamageDetection>,
    val excludedHarmlessNotes: List<String> = emptyList()
)

class FirebaseConfigUnavailableException(message: String) : IllegalStateException(message)

class VisionAiRepository(private val appContext: Context) {

    private val _lastExecutionMetadata = MutableStateFlow(
        AiExecutionMetadata(
            providerName = "Gemini AI Logic",
            modelName = PRIMARY_MODEL,
            isOffline = false,
            usedFallback = false,
            workersAiStatus = "Not Configured",
            acceleratorLabel = "Cloud"
        )
    )
    val lastExecutionMetadata: StateFlow<AiExecutionMetadata> = _lastExecutionMetadata.asStateFlow()

    private val visionSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Short, clear title describing the subject (max 6 words)"),
            "category" to Schema.string(description = "Concise category label such as Botany, Electronics, Document, Architecture, Food, Code, or Everyday Object"),
            "confidenceNote" to Schema.string(description = "Brief certainty note based on visual clarity, e.g. 'Clear view · High certainty'"),
            "summary" to Schema.string(description = "2-3 sentence informative overview directly answering the visual mode or user prompt"),
            "keyFindings" to Schema.array(
                items = Schema.string(),
                description = "3 to 6 concise, factual bullet insights or step-by-step observations"
            ),
            "extractedText" to Schema.string(description = "All visible text transcribed cleanly, or empty string if none visible"),
            "colorHexes" to Schema.array(
                items = Schema.string(),
                description = "3 to 6 dominant hex color codes from the image formatted as #RRGGBB"
            ),
            "suggestedFollowUps" to Schema.array(
                items = Schema.string(),
                description = "3 short follow-up questions the user might ask next about this image"
            )
        ),
        optionalProperties = listOf("extractedText", "colorHexes", "suggestedFollowUps")
    )

    private val detectedObjectItemSchema = Schema.obj(
        properties = mapOf(
            "label" to Schema.string(description = "Clear name of the object e.g. Person, Car, Oak Tree, Rose Flower, Grass, Dog, Bicycle, Road Sign, Face, or Unknown Object"),
            "category" to Schema.string(description = "One of: Person, Face, Dog, Cat, Bird, Animal, Car, Bicycle, Motorcycle, Bus, Truck, Vehicle, Tree, Flower, Grass, Bush, Plant, Building, Road Sign, Traffic Light, Electronics, Furniture, Object, Unknown Object"),
            "confidence" to Schema.double(description = "Detection confidence from 0.0 to 1.0"),
            "ymin" to Schema.integer(description = "Normalized top coordinate 0..1000"),
            "xmin" to Schema.integer(description = "Normalized left coordinate 0..1000"),
            "ymax" to Schema.integer(description = "Normalized bottom coordinate 0..1000"),
            "xmax" to Schema.integer(description = "Normalized right coordinate 0..1000"),
            "visualPresentation" to Schema.string(description = "Only if requested for Person: 'Male Presentation Estimate', 'Female Presentation Estimate', or 'Unclassified'; empty otherwise"),
            "speciesHint" to Schema.string(description = "For plants/trees/flowers/animals: possible common or scientific species hint if visible"),
            "notes" to Schema.string(description = "Brief visual observation about this specific object")
        ),
        optionalProperties = listOf("visualPresentation", "speciesHint", "notes")
    )

    private val liveSceneSchema = Schema.obj(
        properties = mapOf(
            "sceneType" to Schema.string(description = "Environment type e.g. Street, Park, Garden, Field, Indoor Room, Traffic Scene, Building"),
            "sceneDescription" to Schema.string(description = "Clear description of the full scene and what is happening"),
            "relationships" to Schema.array(
                items = Schema.string(),
                description = "2 to 4 concise relationships between objects in the scene"
            ),
            "warnings" to Schema.array(
                items = Schema.string(),
                description = "Optional factual visual cautions only when clearly visible (empty list if none)"
            ),
            "visibleText" to Schema.string(description = "Any legible sign, plate, label, or document text visible in the scene"),
            "objects" to Schema.array(
                items = detectedObjectItemSchema,
                description = "All distinctly visible objects detected separately with individual bounding boxes. Detect multiple trees, flowers, cars, and people separately."
            )
        ),
        optionalProperties = listOf("relationships", "warnings", "visibleText")
    )

    private val plantDetailSchema = Schema.obj(
        properties = mapOf(
            "commonName" to Schema.string(description = "Common plant/tree/flower name, or 'Unconfirmed Plant' if uncertain"),
            "possibleSpecies" to Schema.string(description = "Possible species or cultivar"),
            "scientificName" to Schema.string(description = "Scientific Latin name if reasonably identifiable, else empty"),
            "plantFamily" to Schema.string(description = "Botanical family if known, else empty"),
            "characteristics" to Schema.array(
                items = Schema.string(),
                description = "Visible leaf, bark, petal, stem, and growth characteristics"
            ),
            "similarSpecies" to Schema.array(
                items = Schema.string(),
                description = "2 to 4 visually similar species to compare against"
            ),
            "identificationConfidence" to Schema.string(description = "Confidence level such as High (85%), Moderate (60%), or Low (35% - Needs Reference Match)"),
            "uncertaintyNote" to Schema.string(description = "Honest statement of visual ambiguity or missing diagnostic features"),
            "sourceNote" to Schema.string(description = "Basis of visual identification"),
            "searchQueries" to Schema.array(
                items = Schema.string(),
                description = "1 to 3 botanical search terms for online reference photo matching"
            )
        ),
        optionalProperties = listOf("scientificName", "plantFamily", "similarSpecies", "searchQueries")
    )

    private val roadDamageItemSchema = Schema.obj(
        properties = mapOf(
            "damageType" to Schema.string(description = "Specific defect: Small Pothole, Medium Pothole, Large Pothole, Deep Pothole, Water-Filled Pothole, Water-Partially Hidden Pothole, Broken Road Surface, Cracked Asphalt, Longitudinal Crack, Transverse Crack, Alligator Cracking, Broken / Missing Pavement, Exposed Underlying Road Layers, Uneven Road Surface, Damaged Road Edge, Depression / Sinking Road Section, Damaged Speed Breaker, Large Road Erosion, Broken / Missing Manhole Cover, Open Manhole Hazard, Damaged Drainage Cover, Broken Roadside Drain, Damaged Road Barrier, Minor Cosmetic Surface Wear, or Unconfirmed Surface Anomaly"),
            "severity" to Schema.string(description = "One of: LOW, MEDIUM, HIGH, CRITICAL"),
            "confidence" to Schema.double(description = "Visual confidence from 0.0 to 1.0"),
            "ymin" to Schema.integer(description = "Normalized top coordinate 0..1000"),
            "xmin" to Schema.integer(description = "Normalized left coordinate 0..1000"),
            "ymax" to Schema.integer(description = "Normalized bottom coordinate 0..1000"),
            "xmax" to Schema.integer(description = "Normalized right coordinate 0..1000"),
            "description" to Schema.string(description = "Clear factual description of visible defect, standing water, exposed edges, or broken infrastructure"),
            "estimatedDimensionsNote" to Schema.string(description = "Qualitative size/depth impression ONLY (do not invent exact cm/mm metric readings from monocular pixels)"),
            "safetyRiskNote" to Schema.string(description = "Vehicle tire/rim/suspension or pedestrian accident risk if substantial"),
            "isMajorHazard" to Schema.boolean(description = "true ONLY for substantial qualifying road damage (medium/large/deep/water-filled potholes, broken surface, deep cracks, sunken sections, open/broken manholes, barriers); false for minor stones/scratches/cosmetic wear"),
            "isUncertain" to Schema.boolean(description = "true if shadow/puddle/lighting creates visual ambiguity")
        ),
        optionalProperties = listOf("estimatedDimensionsNote", "safetyRiskNote", "isUncertain")
    )

    private val roadDamageSchema = Schema.obj(
        properties = mapOf(
            "roadSurfaceCondition" to Schema.string(description = "Brief road surface summary e.g. Clear Asphalt, Wet Hazardous Surface, Heavily Potholed"),
            "hazards" to Schema.array(
                items = roadDamageItemSchema,
                description = "Confirmed road damage defects visible in the frame. Exclude tree shadows, lane paint lines, dry harmless stains, single loose gravel stones, and harmless puddles."
            ),
            "excludedHarmlessNotes" to Schema.array(
                items = Schema.string(),
                description = "Optional note of shadows, glare, or road markings intentionally ignored"
            )
        ),
        optionalProperties = listOf("excludedHarmlessNotes")
    )

    private val sharedSystemInstruction = content {
        text(
            "You are Ultra Vision AI, an online multimodal computer vision intelligence engine. " +
                "Detect multiple visible objects separately with accurate normalized bounding boxes (0..1000). " +
                "In nature/garden scenes, detect each visible tree, flower, bush, grass patch, and plant separately. " +
                "Never fabricate certainty or identity when visual evidence is insufficient; label unclear objects as Unknown Object or Possible Match. " +
                "Never identify private individuals by name."
        )
    }

    private val roadInspectionSystemInstruction = content {
        text(
            "You are ULTRA VISION AI — Road Scan AI Infrastructure Inspector. " +
                "Analyze road surface video frames strictly for genuine structural hazards: potholes (small, medium, large, deep, water-filled, partially water-hidden), " +
                "broken/collapsed asphalt, longitudinal/transverse/alligator cracks, missing pavement, exposed sub-base, sunken depressions, damaged road edges/speed breakers/barriers, " +
                "and broken/open manholes or drainage covers. " +
                "CRITICAL ANTI-FALSE-POSITIVE RULES: Do NOT report tree/vehicle shadows, white/yellow lane paint, zebra crossings, harmless wet puddles without broken cavity walls, single loose stones, or minor cosmetic scratches as major damage. " +
                "Set isMajorHazard=true ONLY when damage poses real vehicle/road safety impact. Never claim exact millimeter depth from a single image."
        )
    }

    private fun structuredConfig(schema: Schema, maxTokens: Int, level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = schema
        maxOutputTokens = maxTokens
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun chatConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryStructuredModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = structuredConfig(visionSchema, 4096, ThinkingLevel.LOW),
            systemInstruction = sharedSystemInstruction
        )
    }

    private val fallbackStructuredModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = structuredConfig(visionSchema, 4096, ThinkingLevel.MINIMAL),
            systemInstruction = sharedSystemInstruction
        )
    }

    private val primaryLiveSceneModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = structuredConfig(liveSceneSchema, 8192, ThinkingLevel.LOW),
            systemInstruction = sharedSystemInstruction
        )
    }

    private val fallbackLiveSceneModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = structuredConfig(liveSceneSchema, 8192, ThinkingLevel.MINIMAL),
            systemInstruction = sharedSystemInstruction
        )
    }

    private val primaryPlantModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = structuredConfig(plantDetailSchema, 4096, ThinkingLevel.LOW),
            systemInstruction = sharedSystemInstruction
        )
    }

    private val fallbackPlantModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = structuredConfig(plantDetailSchema, 4096, ThinkingLevel.MINIMAL),
            systemInstruction = sharedSystemInstruction
        )
    }

    private val primaryChatModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = chatConfig(ThinkingLevel.LOW),
            systemInstruction = sharedSystemInstruction
        )
    }

    private val fallbackChatModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = chatConfig(ThinkingLevel.MINIMAL),
            systemInstruction = sharedSystemInstruction
        )
    }

    private val primaryRoadModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = structuredConfig(roadDamageSchema, 6144, ThinkingLevel.LOW),
            systemInstruction = roadInspectionSystemInstruction
        )
    }

    private val fallbackRoadModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = structuredConfig(roadDamageSchema, 6144, ThinkingLevel.MINIMAL),
            systemInstruction = roadInspectionSystemInstruction
        )
    }

    fun verifyFirebaseConfigured() {
        val apps = runCatching { FirebaseApp.getApps(appContext) }.getOrDefault(emptyList())
        if (apps.isEmpty()) {
            val detail = UltraVisionApplication.firebaseConfigError
                ?: "Default FirebaseApp is not initialized. Verify google-services.json matches ${appContext.packageName}."
            throw FirebaseConfigUnavailableException(detail)
        }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        verifyFirebaseConfigured()
        for (attempt in 0..1) {
            try {
                val res = withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
                _lastExecutionMetadata.value = AiExecutionMetadata(
                    providerName = "Gemini AI Logic",
                    modelName = PRIMARY_MODEL,
                    isOffline = false,
                    usedFallback = false,
                    workersAiStatus = "Not Configured",
                    acceleratorLabel = "Cloud"
                )
                return res
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Primary model timed out on attempt ${attempt + 1}", e)
                if (attempt == 1) break
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isTransientAiFailure(e)) {
                    throw e
                }
                Log.w(TAG, "Primary model hit transient error on attempt ${attempt + 1}", e)
                if (attempt == 0) {
                    delay(600L)
                }
            }
        }
        val fallbackResult = withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
        _lastExecutionMetadata.value = AiExecutionMetadata(
            providerName = "Gemini AI Logic",
            modelName = FALLBACK_MODEL,
            isOffline = false,
            usedFallback = true,
            workersAiStatus = "Not Configured",
            acceleratorLabel = "Cloud Fallback"
        )
        return fallbackResult
    }

    suspend fun detectLiveSceneObjects(
        bitmap: Bitmap,
        confidenceThreshold: Float,
        responseDetail: AiResponseDetail,
        includePersonPresentation: Boolean,
        focusHint: String = ""
    ): LiveSceneDetectionPayload {
        val instruction = buildString {
            append("Analyze the entire visible scene and detect all clear objects separately. ")
            append("Include People, Faces, Animals, Vehicles, Trees (each tree separately), Flowers, Grass, Bushes, Plants, Buildings, Road Signs, Traffic Lights, Electronics, Furniture, and Everyday Objects. ")
            append("Return bounding boxes in 0..1000 coordinates (ymin, xmin, ymax, xmax). ")
            append("Detail level: ${responseDetail.label}. ")
            if (includePersonPresentation) {
                append("For Person detections, include an uncertain visualPresentation estimate ('Male Presentation Estimate', 'Female Presentation Estimate', or 'Unclassified') only when clearly visible, otherwise 'Unclassified'. ")
            } else {
                append("Leave visualPresentation empty. ")
            }
            if (focusHint.isNotBlank()) {
                append("Focus hint: $focusHint")
            }
        }

        val prompt = content {
            image(bitmap)
            text(instruction)
        }

        val jsonString = runWithFallback(
            primary = primaryLiveSceneModel,
            fallback = fallbackLiveSceneModel
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) buffer.append(delta)
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("Live detection model returned an empty response.")
        }

        return parseLiveSceneJson(jsonString, confidenceThreshold)
    }

    suspend fun detectRoadDamage(
        bitmap: Bitmap,
        confidenceThreshold: Float,
        majorOnly: Boolean
    ): RoadDamageDetectionPayload {
        val instruction = buildString {
            append("Inspect this road frame for potholes, road surface collapses, deep cracks, sunken sections, damaged speed breakers, and broken/open manholes or drainage infrastructure. ")
            if (majorOnly) {
                append("Prioritize major hazardous damage (CRITICAL/HIGH/MEDIUM). Do not elevate minor stones, single bricks, hairline scratches, shadows, or lane markings to major damage.")
            } else {
                append("Include all clear potholes, cracks, and infrastructure issues, clearly distinguishing minor observations (LOW, isMajorHazard=false) from major hazards.")
            }
        }
        val prompt = content {
            image(bitmap)
            text(instruction)
        }
        val jsonString = runWithFallback(
            primary = primaryRoadModel,
            fallback = fallbackRoadModel
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) buffer.append(delta)
            }
            buffer.toString()
        }
        if (jsonString.isBlank()) {
            throw IllegalStateException("Road damage detection model returned an empty response.")
        }
        return parseRoadDamageJson(jsonString, confidenceThreshold, majorOnly)
    }

    suspend fun identifyPlantDetails(bitmap: Bitmap): PlantDetailInfo {
        val prompt = content {
            image(bitmap)
            text(
                "Perform detailed botanical and nature recognition on this plant, tree, flower, or leaf image. " +
                    "Provide common name, possible species, scientific name if reasonably clear, plant family, visible characteristics, " +
                    "similar species, identification confidence, honest uncertainty notes, and 2-3 search queries for online reference verification."
            )
        }

        val jsonString = runWithFallback(
            primary = primaryPlantModel,
            fallback = fallbackPlantModel
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) buffer.append(delta)
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("Plant identification model returned an empty response.")
        }

        val obj = JSONObject(jsonString)
        return PlantDetailInfo(
            commonName = obj.optString("commonName").ifBlank { "Unconfirmed Plant" },
            possibleSpecies = obj.optString("possibleSpecies").ifBlank { "Requires closer inspection" },
            scientificName = obj.optString("scientificName").trim(),
            plantFamily = obj.optString("plantFamily").trim(),
            characteristics = obj.optJSONArray("characteristics").toStringList(),
            similarSpecies = obj.optJSONArray("similarSpecies").toStringList(),
            identificationConfidence = obj.optString("identificationConfidence").ifBlank { "Moderate" },
            uncertaintyNote = obj.optString("uncertaintyNote").ifBlank {
                "Visual plant identification from a single image can have look-alike species; verify with reference photos."
            },
            sourceNote = obj.optString("sourceNote").ifBlank { "Gemini Vision botanical analysis" },
            searchQueries = obj.optJSONArray("searchQueries").toStringList()
        )
    }

    suspend fun analyzeImage(
        bitmap: Bitmap,
        mode: VisionMode,
        customPrompt: String,
        onCharCountProgress: (Int) -> Unit = {}
    ): VisionAnalysisResult {
        val instruction = buildString {
            append("Mode: ${mode.label}. ")
            if (customPrompt.isNotBlank()) {
                append("User request: ${customPrompt.trim()}")
            } else {
                append(mode.defaultPrompt)
            }
        }

        val prompt = content {
            image(bitmap)
            text(instruction)
        }

        val jsonString = runWithFallback(
            primary = primaryStructuredModel,
            fallback = fallbackStructuredModel
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onCharCountProgress(buffer.length)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("Vision model returned an empty response.")
        }

        val obj = JSONObject(jsonString)
        return VisionAnalysisResult(
            title = obj.optString("title").ifBlank { "Visual Analysis" },
            category = obj.optString("category").ifBlank { mode.label },
            confidenceNote = obj.optString("confidenceNote").ifBlank { "Visual inspection complete" },
            summary = obj.optString("summary").ifBlank { "Analysis complete." },
            keyFindings = obj.optJSONArray("keyFindings").toStringList(),
            extractedText = obj.optString("extractedText").trim(),
            colorHexes = obj.optJSONArray("colorHexes").toStringList()
                .filter { it.startsWith("#") && (it.length == 7 || it.length == 9) },
            suggestedFollowUps = obj.optJSONArray("suggestedFollowUps").toStringList()
        )
    }

    suspend fun sendFollowUpStream(
        bitmap: Bitmap,
        initialAnalysis: VisionAnalysisResult,
        historyTurns: List<ChatTurn>,
        question: String,
        onPartialText: (String) -> Unit
    ): String {
        val history = buildList<Content> {
            add(
                content("user") {
                    image(bitmap)
                    text("Please inspect this image carefully as context for our conversation.")
                }
            )
            add(
                content("model") {
                    text(
                        "I've analyzed the image (${initialAnalysis.title} - ${initialAnalysis.category}). " +
                            "Summary: ${initialAnalysis.summary}"
                    )
                }
            )
            historyTurns.forEach { turn ->
                add(
                    content(if (turn.isUser) "user" else "model") {
                        text(turn.text)
                    }
                )
            }
        }

        val reply = runWithFallback(
            primary = primaryChatModel,
            fallback = fallbackChatModel
        ) { model ->
            val chat = model.startChat(history = history)
            val accumulated = StringBuilder()
            chat.sendMessageStream(question).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onPartialText(accumulated.toString())
                }
            }
            accumulated.toString()
        }

        if (reply.isBlank()) {
            throw IllegalStateException("Model returned an empty reply.")
        }
        return reply
    }

    suspend fun answerSceneQuestionStream(
        bitmap: Bitmap,
        scene: SceneUnderstandingSnapshot,
        question: String,
        onPartialText: (String) -> Unit
    ): String {
        val prompt = content {
            image(bitmap)
            text(
                "Scene context: ${scene.sceneType} — ${scene.description}\n" +
                    "Answer this question directly based on what is visible in the image: $question"
            )
        }
        val reply = runWithFallback(primaryChatModel, fallbackChatModel) { model ->
            val accumulated = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onPartialText(accumulated.toString())
                }
            }
            accumulated.toString()
        }
        if (reply.isBlank()) throw IllegalStateException("Vision VQA returned an empty response.")
        return reply
    }

    suspend fun compareImagesStream(
        firstBitmap: Bitmap,
        secondBitmap: Bitmap,
        comparisonPrompt: String,
        onPartialText: (String) -> Unit
    ): String {
        val instruction = comparisonPrompt.trim().ifBlank {
            "Compare Image A and Image B carefully. Highlight key visual differences, quality/condition changes, text or spec variations, and provide a clear conclusion."
        }
        val prompt = content {
            text("Image A:")
            image(firstBitmap)
            text("Image B:")
            image(secondBitmap)
            text(instruction)
        }

        val reply = runWithFallback(
            primary = primaryChatModel,
            fallback = fallbackChatModel
        ) { model ->
            val accumulated = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onPartialText(accumulated.toString())
                }
            }
            accumulated.toString()
        }

        if (reply.isBlank()) {
            throw IllegalStateException("Comparison model returned an empty response.")
        }
        return reply
    }

    suspend fun analyzeVideoFramesStream(
        frames: List<Bitmap>,
        promptText: String,
        onPartialText: (String) -> Unit
    ): String {
        if (frames.isEmpty()) throw IllegalArgumentException("No video frames could be extracted.")
        val prompt = content {
            frames.forEachIndexed { idx, bmp ->
                text("Frame ${idx + 1} of ${frames.size}:")
                image(bmp)
            }
            text(
                promptText.ifBlank {
                    "Analyze these sequential frames from a recorded video. Describe the scene, moving objects, visible people/vehicles/plants, text/signs, and any changes across frames."
                }
            )
        }
        val reply = runWithFallback(primaryChatModel, fallbackChatModel) { model ->
            val accumulated = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onPartialText(accumulated.toString())
                }
            }
            accumulated.toString()
        }
        if (reply.isBlank()) throw IllegalStateException("Video analysis returned an empty response.")
        return reply
    }

    suspend fun analyzeDocumentTextStream(
        fileName: String,
        textContent: String,
        onPartialText: (String) -> Unit
    ): String {
        val prompt = content {
            text(
                "Analyze this uploaded document ($fileName). Summarize key points, extract important entities/numbers/dates, and list actionable findings:\n\n$textContent"
            )
        }
        val reply = runWithFallback(primaryChatModel, fallbackChatModel) { model ->
            val accumulated = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onPartialText(accumulated.toString())
                }
            }
            accumulated.toString()
        }
        if (reply.isBlank()) throw IllegalStateException("Document analysis returned an empty response.")
        return reply
    }

    companion object {
        fun parseLiveSceneJson(
            jsonString: String,
            confidenceThreshold: Float
        ): LiveSceneDetectionPayload {
            val obj = JSONObject(jsonString)
            val scene = SceneUnderstandingSnapshot(
                sceneType = obj.optString("sceneType").ifBlank { "Observed Scene" },
                description = obj.optString("sceneDescription").ifBlank { "Scene analyzed." },
                relationships = obj.optJSONArray("relationships").toStaticStringList(),
                warnings = obj.optJSONArray("warnings").toStaticStringList(),
                visibleText = obj.optString("visibleText").trim(),
                updatedAtMillis = System.currentTimeMillis()
            )

            val rawObjects = obj.optJSONArray("objects")
            val detections = mutableListOf<RawDetection>()
            if (rawObjects != null) {
                for (i in 0 until rawObjects.length()) {
                    val item = rawObjects.optJSONObject(i) ?: continue
                    val conf = item.optDouble("confidence", 0.5).toFloat().coerceIn(0f, 1f)
                    if (conf < confidenceThreshold * 0.65f) continue

                    val rawLabel = item.optString("label").trim()
                    val rawCat = item.optString("category").trim()
                    val category = ObjectCategory.fromLabel(rawCat, rawLabel)

                    val ymin = (item.optInt("ymin", 100).coerceIn(0, 980)) / 1000f
                    val xmin = (item.optInt("xmin", 100).coerceIn(0, 980)) / 1000f
                    val ymax = (item.optInt("ymax", 900).coerceIn((ymin * 1000).toInt() + 20, 1000)) / 1000f
                    val xmax = (item.optInt("xmax", 900).coerceIn((xmin * 1000).toInt() + 20, 1000)) / 1000f

                    val label = when {
                        conf < confidenceThreshold && rawLabel.isBlank() -> "Unknown Object"
                        rawLabel.isBlank() -> category.label
                        else -> rawLabel
                    }

                    detections.add(
                        RawDetection(
                            label = label,
                            category = category,
                            confidence = conf,
                            box = BoundingBox(top = ymin, left = xmin, bottom = ymax, right = xmax),
                            visualPresentation = item.optString("visualPresentation").trim().ifBlank { null },
                            speciesHint = item.optString("speciesHint").trim().ifBlank { null },
                            notes = item.optString("notes").trim()
                        )
                    )
                }
            }
            return LiveSceneDetectionPayload(scene = scene, detections = detections)
        }

        fun parseRoadDamageJson(
            jsonString: String,
            confidenceThreshold: Float,
            majorOnly: Boolean
        ): RoadDamageDetectionPayload {
            val obj = JSONObject(jsonString)
            val surface = obj.optString("roadSurfaceCondition").ifBlank { "Road Surface Inspected" }
            val excluded = obj.optJSONArray("excludedHarmlessNotes").toStaticStringList()
            val arr = obj.optJSONArray("hazards")
            val hazards = mutableListOf<RawRoadDamageDetection>()

            if (arr != null) {
                val floor = (confidenceThreshold * 0.85f).coerceIn(0.35f, 0.85f)
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val conf = item.optDouble("confidence", 0.5).toFloat().coerceIn(0f, 1f)
                    if (conf < floor) continue

                    val typeStr = item.optString("damageType").trim()
                    val damageType = RoadDamageType.fromRawLabel(typeStr)
                    val sevStr = item.optString("severity").trim().uppercase()
                    val severity = runCatching { RoadDamageSeverity.valueOf(sevStr) }
                        .getOrDefault(if (damageType.defaultMajorEligible) RoadDamageSeverity.MEDIUM else RoadDamageSeverity.LOW)

                    val isMajor = item.optBoolean("isMajorHazard", damageType.defaultMajorEligible) &&
                        severity != RoadDamageSeverity.LOW &&
                        damageType != RoadDamageType.MINOR_SURFACE_WEAR

                    if (majorOnly && !isMajor) continue

                    val ymin = (item.optInt("ymin", 450).coerceIn(0, 960)) / 1000f
                    val xmin = (item.optInt("xmin", 150).coerceIn(0, 960)) / 1000f
                    val ymax = (item.optInt("ymax", 920).coerceIn((ymin * 1000).toInt() + 25, 1000)) / 1000f
                    val xmax = (item.optInt("xmax", 850).coerceIn((xmin * 1000).toInt() + 25, 1000)) / 1000f

                    hazards.add(
                        RawRoadDamageDetection(
                            damageType = damageType,
                            severity = severity,
                            confidence = conf,
                            box = BoundingBox(top = ymin, left = xmin, bottom = ymax, right = xmax),
                            description = item.optString("description").ifBlank { damageType.label },
                            estimatedDimensionsNote = item.optString("estimatedDimensionsNote")
                                .ifBlank { "Visual extent estimated from frame; category-assumed depth used for cost estimate." },
                            safetyRiskNote = item.optString("safetyRiskNote")
                                .ifBlank { if (isMajor) "Substantial road surface hazard" else "Minor surface observation" },
                            isMajorHazard = isMajor,
                            isUncertain = item.optBoolean("isUncertain", conf < confidenceThreshold)
                        )
                    )
                }
            }
            return RoadDamageDetectionPayload(
                roadSurfaceCondition = surface,
                hazards = hazards,
                excludedHarmlessNotes = excluded
            )
        }

        private fun JSONArray?.toStaticStringList(): List<String> {
            if (this == null) return emptyList()
            return (0 until length()).mapNotNull { idx ->
                optString(idx).trim().takeIf { it.isNotEmpty() }
            }
        }
    }

    private fun JSONArray?.toStringList(): List<String> = this.toStaticStringList()
}
