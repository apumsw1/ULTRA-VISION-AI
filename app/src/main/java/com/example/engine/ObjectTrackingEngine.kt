package com.example.engine

import com.example.model.BoundingBox
import com.example.model.CalibrationProfile
import com.example.model.DetectedObject
import com.example.model.ObjectCategory
import com.example.model.RawDetection
import com.example.model.TrackPoint
import kotlin.math.hypot

data class InternalTrack(
    val trackingId: String,
    var category: ObjectCategory,
    var label: String,
    var box: BoundingBox,
    var confidence: Float,
    var missedFrames: Int = 0,
    var visualPresentation: String? = null,
    var speciesHint: String? = null,
    var notes: String = "",
    val trajectory: MutableList<TrackPoint> = mutableListOf()
)

class ObjectTrackingEngine(
    private val maxMissedFrames: Int = 4,
    private val minIouThreshold: Float = 0.22f,
    private val maxCentroidDistance: Float = 0.22f
) {
    private var nextIdCounter = 1
    private val activeTracks = mutableListOf<InternalTrack>()

    @Synchronized
    fun updateTracks(
        detections: List<RawDetection>,
        timestampMs: Long,
        calibration: CalibrationProfile,
        speedDistanceAnalyzer: SpeedDistanceAnalyzer
    ): List<DetectedObject> {
        val matchedTrackIndices = mutableSetOf<Int>()
        val result = mutableListOf<DetectedObject>()

        for (det in detections) {
            var bestIdx = -1
            var bestScore = -1f

            for (idx in activeTracks.indices) {
                if (idx in matchedTrackIndices) continue
                val track = activeTracks[idx]
                if (!isCompatibleCategory(track.category, det.category)) continue

                val iou = track.box.iou(det.box)
                val dist = hypot(
                    track.box.centerX - det.box.centerX,
                    track.box.centerY - det.box.centerY
                )

                val score = if (iou >= minIouThreshold) {
                    1.0f + iou
                } else if (dist <= maxCentroidDistance) {
                    1.0f - dist
                } else {
                    -1f
                }

                if (score > bestScore) {
                    bestScore = score
                    bestIdx = idx
                }
            }

            val track = if (bestIdx >= 0) {
                matchedTrackIndices.add(bestIdx)
                activeTracks[bestIdx].apply {
                    // Smooth bounding box slightly to prevent jitter
                    box = BoundingBox(
                        top = box.top * 0.25f + det.box.top * 0.75f,
                        left = box.left * 0.25f + det.box.left * 0.75f,
                        bottom = box.bottom * 0.25f + det.box.bottom * 0.75f,
                        right = box.right * 0.25f + det.box.right * 0.75f
                    )
                    label = det.label
                    category = det.category
                    confidence = det.confidence
                    missedFrames = 0
                    visualPresentation = det.visualPresentation ?: visualPresentation
                    speciesHint = det.speciesHint ?: speciesHint
                    notes = det.notes.ifBlank { notes }
                    trajectory.add(TrackPoint(box.centerX, box.centerY, timestampMs))
                    if (trajectory.size > 12) trajectory.removeAt(0)
                }
            } else {
                val id = "TRK-${nextIdCounter.toString().padStart(3, '0')}"
                nextIdCounter++
                InternalTrack(
                    trackingId = id,
                    category = det.category,
                    label = det.label,
                    box = det.box,
                    confidence = det.confidence,
                    visualPresentation = det.visualPresentation,
                    speciesHint = det.speciesHint,
                    notes = det.notes,
                    trajectory = mutableListOf(TrackPoint(det.box.centerX, det.box.centerY, timestampMs))
                ).also { activeTracks.add(it) }
            }

            val estimate = speedDistanceAnalyzer.analyzeTrack(
                box = track.box,
                category = track.category,
                trajectory = track.trajectory,
                calibration = calibration
            )

            val isUncertain = det.confidence < 0.55f || det.category == ObjectCategory.UNKNOWN
            val displayLabel = if (det.category == ObjectCategory.UNKNOWN && det.label.isBlank()) {
                "Unknown Object"
            } else if (det.confidence < 0.55f && !det.label.startsWith("Possible")) {
                "Possible ${det.label}"
            } else {
                det.label
            }

            result.add(
                DetectedObject(
                    trackingId = track.trackingId,
                    label = displayLabel,
                    category = track.category,
                    confidence = track.confidence,
                    box = track.box,
                    positionLabel = track.box.positionLabel(),
                    motionStatus = estimate.motionStatus,
                    distanceBand = estimate.distanceBand,
                    estimatedDistanceMeters = estimate.distanceMeters,
                    estimatedSpeedMps = estimate.speedMps,
                    isCalibratedEstimate = estimate.isCalibrated,
                    isUncertain = isUncertain,
                    visualPresentation = track.visualPresentation,
                    speciesHint = track.speciesHint,
                    notes = track.notes,
                    trajectory = track.trajectory.toList()
                )
            )
        }

        // Age unmatched tracks and prune stale ones
        val iterator = activeTracks.listIterator()
        while (iterator.hasNext()) {
            val idx = iterator.nextIndex()
            val track = iterator.next()
            if (idx !in matchedTrackIndices) {
                track.missedFrames++
                if (track.missedFrames > maxMissedFrames) {
                    iterator.remove()
                }
            }
        }

        return result
    }

    @Synchronized
    fun reset() {
        activeTracks.clear()
        nextIdCounter = 1
    }

    private fun isCompatibleCategory(a: ObjectCategory, b: ObjectCategory): Boolean {
        if (a == b) return true
        return a.group == b.group && (a == ObjectCategory.OBJECT || b == ObjectCategory.OBJECT)
    }
}
