package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.UltraVisionApplication
import com.example.model.AiResponseDetail
import com.example.model.BoundingBox
import com.example.model.ChatTurn
import com.example.model.ObjectCategory
import com.example.model.PlantDetailInfo
import com.example.model.RawDetection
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
import kotlinx.coroutines.ensureActive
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

class FirebaseConfigUnavailableException(message: String) : IllegalStateException(message)

class VisionAiRepository(private val appContext: Context) {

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

    private val sharedSystemInstruction = content {
        text(
            "You are Ultra Vision AI, an online multimodal computer vision intelligence engine. " +
                "Detect multiple visible objects separately with accurate normalized bounding boxes (0..1000). " +
                "In nature/garden scenes, detect each visible tree, flower, bush, grass patch, and plant separately. " +
                "Never fabricate certainty or identity when visual evidence is insufficient; label unclear objects as Unknown Object or Possible Match. " +
                "Never identify private individuals by name."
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
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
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

        private fun JSONArray?.toStaticStringList(): List<String> {
            if (this == null) return emptyList()
            return (0 until length()).mapNotNull { idx ->
                optString(idx).trim().takeIf { it.isNotEmpty() }
            }
        }
    }

    private fun JSONArray?.toStringList(): List<String> = this.toStaticStringList()
}
