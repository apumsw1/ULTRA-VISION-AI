package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.model.VisionAnalysisResult
import org.json.JSONArray

@Entity(tableName = "scan_records")
data class ScanRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val category: String,
    val confidenceNote: String,
    val modeId: String,
    val promptUsed: String,
    val summary: String,
    val keyFindingsJson: String,
    val extractedText: String,
    val colorHexesJson: String,
    val suggestedFollowUpsJson: String,
    val imagePath: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val isStarred: Boolean = false
) {
    fun toAnalysisResult(): VisionAnalysisResult = VisionAnalysisResult(
        title = title,
        category = category,
        confidenceNote = confidenceNote,
        summary = summary,
        keyFindings = jsonArrayToList(keyFindingsJson),
        extractedText = extractedText,
        colorHexes = jsonArrayToList(colorHexesJson),
        suggestedFollowUps = jsonArrayToList(suggestedFollowUpsJson)
    )

    companion object {
        fun fromAnalysisResult(
            result: VisionAnalysisResult,
            modeId: String,
            promptUsed: String,
            imagePath: String
        ): ScanRecord = ScanRecord(
            title = result.title,
            category = result.category,
            confidenceNote = result.confidenceNote,
            modeId = modeId,
            promptUsed = promptUsed,
            summary = result.summary,
            keyFindingsJson = listToJsonArray(result.keyFindings),
            extractedText = result.extractedText,
            colorHexesJson = listToJsonArray(result.colorHexes),
            suggestedFollowUpsJson = listToJsonArray(result.suggestedFollowUps),
            imagePath = imagePath
        )

        private fun listToJsonArray(items: List<String>): String =
            JSONArray().apply { items.forEach { put(it) } }.toString()

        private fun jsonArrayToList(raw: String): List<String> = runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx ->
                arr.optString(idx).takeIf { it.isNotBlank() }
            }
        }.getOrDefault(emptyList())
    }
}
