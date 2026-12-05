package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.model.ChatTurn
import com.example.model.VisionAnalysisResult
import com.example.model.VisionMode
import com.google.firebase.Firebase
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

class VisionAiRepository {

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

    private val sharedSystemInstruction = content {
        text(
            "You are Ultra Vision, a precise multimodal visual intelligence assistant. " +
                "Inspect images carefully and ground every statement strictly in what is visible. " +
                "If text is unreadable or details are obscured, say so honestly."
        )
    }

    private fun structuredConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = visionSchema
        maxOutputTokens = 4096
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
            generationConfig = structuredConfig(ThinkingLevel.LOW),
            systemInstruction = sharedSystemInstruction
        )
    }

    private val fallbackStructuredModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = structuredConfig(ThinkingLevel.MINIMAL),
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

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { idx ->
            optString(idx).trim().takeIf { it.isNotEmpty() }
        }
    }
}
