package com.example.engine

import com.example.model.BoundingBox
import com.example.model.CountingSnapshot
import com.example.model.CountingZoneMode
import com.example.model.DetectedObject
import com.example.model.ObjectCategory
import com.example.model.PersonCountingStats
import kotlin.math.hypot

private data class RecentCountedSignature(
    val category: ObjectCategory,
    val centerX: Float,
    val centerY: Float,
    val lastSeenMs: Long
)

class CountingEngine {

    private var snapshot = CountingSnapshot()
    private val countedTrackIds = mutableSetOf<String>()
    private val lineDirectionRecordedIds = mutableSetOf<String>()
    private val recentSignatures = mutableListOf<RecentCountedSignature>()
    private val reEntrySuppressionMs = 6_000L

    @Synchronized
    fun currentSnapshot(): CountingSnapshot = snapshot

    @Synchronized
    fun setCategorySelected(category: ObjectCategory, selected: Boolean): CountingSnapshot {
        val next = if (selected) {
            snapshot.selectedCategories + category
        } else {
            snapshot.selectedCategories - category
        }
        snapshot = snapshot.copy(selectedCategories = next)
        return snapshot
    }

    @Synchronized
    fun setSelectedCategories(categories: Set<ObjectCategory>): CountingSnapshot {
        snapshot = snapshot.copy(selectedCategories = categories)
        return snapshot
    }

    @Synchronized
    fun start(): CountingSnapshot {
        snapshot = snapshot.copy(isCountingActive = true, isPaused = false)
        return snapshot
    }

    @Synchronized
    fun pause(): CountingSnapshot {
        snapshot = snapshot.copy(isPaused = true)
        return snapshot
    }

    @Synchronized
    fun resume(): CountingSnapshot {
        snapshot = snapshot.copy(isCountingActive = true, isPaused = false)
        return snapshot
    }

    @Synchronized
    fun reset(): CountingSnapshot {
        countedTrackIds.clear()
        lineDirectionRecordedIds.clear()
        recentSignatures.clear()
        snapshot = snapshot.copy(
            countsByCategory = emptyMap(),
            personStats = PersonCountingStats(),
            uniqueTracksCounted = 0,
            entriesCount = 0,
            exitsCount = 0
        )
        return snapshot
    }

    @Synchronized
    fun clearSession(): CountingSnapshot {
        countedTrackIds.clear()
        lineDirectionRecordedIds.clear()
        recentSignatures.clear()
        snapshot = snapshot.copy(
            countsByCategory = emptyMap(),
            personStats = PersonCountingStats(),
            isCountingActive = false,
            isPaused = false,
            uniqueTracksCounted = 0,
            entriesCount = 0,
            exitsCount = 0
        )
        return snapshot
    }

    @Synchronized
    fun setZoneMode(mode: CountingZoneMode): CountingSnapshot {
        snapshot = snapshot.copy(zoneMode = mode)
        return snapshot
    }

    @Synchronized
    fun setDuplicatePrevention(enabled: Boolean): CountingSnapshot {
        snapshot = snapshot.copy(duplicatePreventionEnabled = enabled)
        return snapshot
    }

    @Synchronized
    fun setPersonPresentationEstimate(enabled: Boolean): CountingSnapshot {
        snapshot = snapshot.copy(personPresentationEstimateEnabled = enabled)
        return snapshot
    }

    @Synchronized
    fun processDetections(
        detectedObjects: List<DetectedObject>,
        timestampMs: Long = System.currentTimeMillis()
    ): CountingSnapshot {
        if (!snapshot.isCountingActive || snapshot.isPaused) {
            return snapshot
        }

        recentSignatures.removeAll { timestampMs - it.lastSeenMs > reEntrySuppressionMs }

        val counts = snapshot.countsByCategory.toMutableMap()
        var personStats = snapshot.personStats
        var uniqueTracks = snapshot.uniqueTracksCounted
        var entries = snapshot.entriesCount
        var exits = snapshot.exitsCount

        for (obj in detectedObjects) {
            if (obj.category !in snapshot.selectedCategories) continue

            // Evaluate directional entry/exit across virtual horizontal line y = 0.50
            if (obj.trajectory.size >= 2 && obj.trackingId !in lineDirectionRecordedIds) {
                val prevY = obj.trajectory[obj.trajectory.size - 2].y
                val currY = obj.trajectory.last().y
                if (prevY < 0.5f && currY >= 0.5f) {
                    entries++
                    lineDirectionRecordedIds.add(obj.trackingId)
                } else if (prevY > 0.5f && currY <= 0.5f) {
                    exits++
                    lineDirectionRecordedIds.add(obj.trackingId)
                }
            }

            if (!isInsideCountingZone(obj, snapshot.zoneMode)) continue

            if (snapshot.duplicatePreventionEnabled) {
                if (obj.trackingId in countedTrackIds) {
                    updateSignatureTimestamp(obj.category, obj.box, timestampMs)
                    continue
                }
                val isRecentNearby = recentSignatures.any { sig ->
                    sig.category == obj.category &&
                        hypot(sig.centerX - obj.box.centerX, sig.centerY - obj.box.centerY) < 0.08f
                }
                if (isRecentNearby && obj.trajectory.size <= 1) {
                    countedTrackIds.add(obj.trackingId)
                    continue
                }
            }

            countedTrackIds.add(obj.trackingId)
            recentSignatures.add(
                RecentCountedSignature(
                    category = obj.category,
                    centerX = obj.box.centerX,
                    centerY = obj.box.centerY,
                    lastSeenMs = timestampMs
                )
            )
            uniqueTracks++
            counts[obj.category] = (counts[obj.category] ?: 0) + 1

            if (obj.category == ObjectCategory.PERSON) {
                val pres = obj.visualPresentation?.lowercase().orEmpty()
                val nextMale = personStats.malePresentationEstimate +
                    if (snapshot.personPresentationEstimateEnabled && "male" in pres && "female" !in pres) 1 else 0
                val nextFemale = personStats.femalePresentationEstimate +
                    if (snapshot.personPresentationEstimateEnabled && "female" in pres) 1 else 0
                val nextUnclassified = personStats.unclassifiedCount +
                    if (snapshot.personPresentationEstimateEnabled &&
                        ("male" !in pres && "female" !in pres)
                    ) 1 else 0
                personStats = PersonCountingStats(
                    totalCount = personStats.totalCount + 1,
                    malePresentationEstimate = nextMale,
                    femalePresentationEstimate = nextFemale,
                    unclassifiedCount = nextUnclassified
                )
            }
        }

        snapshot = snapshot.copy(
            countsByCategory = counts,
            personStats = personStats,
            uniqueTracksCounted = uniqueTracks,
            entriesCount = entries,
            exitsCount = exits
        )
        return snapshot
    }

    private fun updateSignatureTimestamp(
        category: ObjectCategory,
        box: BoundingBox,
        timestampMs: Long
    ) {
        val idx = recentSignatures.indexOfFirst {
            it.category == category &&
                hypot(it.centerX - box.centerX, it.centerY - box.centerY) < 0.14f
        }
        if (idx >= 0) {
            recentSignatures[idx] = RecentCountedSignature(
                category = category,
                centerX = box.centerX,
                centerY = box.centerY,
                lastSeenMs = timestampMs
            )
        }
    }

    private fun isInsideCountingZone(obj: DetectedObject, mode: CountingZoneMode): Boolean {
        return when (mode) {
            CountingZoneMode.FULL_FRAME -> true
            CountingZoneMode.CENTER_ZONE -> {
                obj.box.centerX in 0.18f..0.82f && obj.box.centerY in 0.18f..0.82f
            }
            CountingZoneMode.VIRTUAL_LINE -> {
                val straddlesLine = obj.box.top <= 0.52f && obj.box.bottom >= 0.48f
                val crossed = if (obj.trajectory.size >= 2) {
                    val prevY = obj.trajectory[obj.trajectory.size - 2].y
                    val currY = obj.trajectory.last().y
                    (prevY < 0.5f && currY >= 0.5f) || (prevY > 0.5f && currY <= 0.5f)
                } else {
                    false
                }
                straddlesLine || crossed
            }
        }
    }
}
