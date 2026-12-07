package com.example.engine

import com.example.model.BoundingBox
import com.example.model.CalibrationProfile
import com.example.model.ObjectCategory
import com.example.model.TrackPoint
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

data class SpeedDistanceEstimate(
    val distanceBand: String,
    val distanceMeters: Float?,
    val motionStatus: String,
    val speedMps: Float?,
    val isCalibrated: Boolean
)

class SpeedDistanceAnalyzer {

    fun analyzeTrack(
        box: BoundingBox,
        category: ObjectCategory,
        trajectory: List<TrackPoint>,
        calibration: CalibrationProfile
    ): SpeedDistanceEstimate {
        val normHeight = box.height.coerceIn(0.02f, 1.0f)

        val distanceBand = when {
            box.area >= 0.22f || normHeight >= 0.55f -> "Near"
            box.area >= 0.05f || normHeight >= 0.22f -> "Medium"
            else -> "Far"
        }

        // Only produce metric estimates when calibration is explicitly enabled or matched
        val estimatedDistanceMeters: Float? = if (calibration.isCalibrated) {
            val refHeight = if (category == calibration.referenceCategory) {
                calibration.referenceHeightMeters
            } else {
                category.defaultRealHeightMeters
            }
            ((refHeight * calibration.focalFactor) / normHeight)
                .coerceIn(0.4f, 150f)
                .let { (it * 10f).roundToInt() / 10f }
        } else {
            null
        }

        if (trajectory.size < 2) {
            return SpeedDistanceEstimate(
                distanceBand = distanceBand,
                distanceMeters = estimatedDistanceMeters,
                motionStatus = "Tracking Initialized",
                speedMps = null,
                isCalibrated = calibration.isCalibrated
            )
        }

        val prev = trajectory[trajectory.size - 2]
        val curr = trajectory.last()
        val dtSeconds = ((curr.timestampMs - prev.timestampMs).coerceAtLeast(100L)) / 1000f
        val dx = curr.x - prev.x
        val dy = curr.y - prev.y
        val normDisplacement = hypot(dx, dy)

        val motionStatus = when {
            normDisplacement < 0.015f -> "Stationary"
            abs(dx) > abs(dy) * 1.3f && dx > 0f -> "Moving Right"
            abs(dx) > abs(dy) * 1.3f && dx < 0f -> "Moving Left"
            dy > 0f -> "Approaching / Moving Down"
            else -> "Receding / Moving Up"
        }

        val estimatedSpeedMps: Float? = if (calibration.isCalibrated && estimatedDistanceMeters != null) {
            if (normDisplacement < 0.015f) {
                0.0f
            } else {
                // Horizontal/vertical angular displacement scaled by estimated range
                val approxWorldMeters = normDisplacement * estimatedDistanceMeters * 0.9f
                (approxWorldMeters / dtSeconds)
                    .coerceIn(0f, 60f)
                    .let { (it * 10f).roundToInt() / 10f }
            }
        } else {
            null
        }

        return SpeedDistanceEstimate(
            distanceBand = distanceBand,
            distanceMeters = estimatedDistanceMeters,
            motionStatus = motionStatus,
            speedMps = estimatedSpeedMps,
            isCalibrated = calibration.isCalibrated
        )
    }
}
