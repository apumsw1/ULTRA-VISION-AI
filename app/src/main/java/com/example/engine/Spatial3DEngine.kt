package com.example.engine

import com.example.model.DetectedObject
import com.example.model.ObjectCategory
import kotlin.math.cos
import kotlin.math.sin

data class Spatial3DObject(
    val trackingId: String,
    val label: String,
    val category: ObjectCategory,
    val xMeters: Float,
    val yMeters: Float,
    val zMeters: Float,
    val widthMeters: Float,
    val heightMeters: Float,
    val depthMeters: Float,
    val confidence: Float,
    val motionStatus: String,
    val isEstimatedFrom2D: Boolean = true
)

data class ProjectedPoint2D(
    val x: Float,
    val y: Float,
    val depth: Float
)

object Spatial3DEngine {

    /**
     * Generates estimated 3D bounding cuboids from monocular 2D image detections.
     * Clearly flagged as estimated relative geometry (not LiDAR/stereo metric depth).
     */
    fun buildSpatialScene(objects: List<DetectedObject>): List<Spatial3DObject> {
        return objects.map { obj ->
            val normHeight = obj.box.height.coerceIn(0.06f, 0.98f)
            val estHeightM = obj.category.defaultRealHeightMeters
            val zDist = obj.estimatedDistanceMeters ?: ((estHeightM * 1.35f) / normHeight).coerceIn(1.4f, 18.0f)
            val xOffset = (obj.box.centerX - 0.5f) * zDist * 1.15f
            val widthM = (obj.box.width * zDist * 0.9f).coerceIn(0.25f, 5.5f)
            val depthM = when (obj.category) {
                ObjectCategory.CAR, ObjectCategory.BUS, ObjectCategory.TRUCK -> (widthM * 1.6f).coerceIn(1.8f, 6.0f)
                ObjectCategory.ANIMAL -> (widthM * 1.35f).coerceIn(0.5f, 3.8f)
                else -> (widthM * 0.7f).coerceIn(0.25f, 2.2f)
            }
            val groundY = ((0.85f - obj.box.bottom).coerceIn(-0.1f, 0.5f)) * 2.0f

            Spatial3DObject(
                trackingId = obj.trackingId,
                label = obj.label,
                category = obj.category,
                xMeters = xOffset,
                yMeters = groundY,
                zMeters = zDist,
                widthMeters = widthM,
                heightMeters = estHeightM.coerceIn(0.3f, 4.2f),
                depthMeters = depthM,
                confidence = obj.confidence,
                motionStatus = obj.motionStatus,
                isEstimatedFrom2D = true
            )
        }.sortedByDescending { it.zMeters }
    }

    fun projectPoint(
        x: Float,
        y: Float,
        z: Float,
        pivotZ: Float,
        yawRad: Float,
        pitchRad: Float,
        canvasW: Float,
        canvasH: Float,
        zoom: Float
    ): ProjectedPoint2D? {
        val rz = z - pivotZ
        // Rotate around Y (yaw)
        val cosY = cos(yawRad)
        val sinY = sin(yawRad)
        val x1 = x * cosY - rz * sinY
        val z1 = x * sinY + rz * cosY

        // Rotate around X (pitch)
        val cosP = cos(pitchRad)
        val sinP = sin(pitchRad)
        val y2 = y * cosP - z1 * sinP
        val z2 = y * sinP + z1 * cosP

        val camDist = 9.0f / zoom.coerceIn(0.4f, 2.5f)
        val viewZ = z2 + camDist
        if (viewZ <= 0.35f) return null

        val focal = minOf(canvasW, canvasH) * 0.78f * zoom.coerceIn(0.4f, 2.5f)
        val screenX = canvasW / 2f + (x1 / viewZ) * focal
        val screenY = canvasH * 0.58f - (y2 / viewZ) * focal
        return ProjectedPoint2D(screenX, screenY, viewZ)
    }
}
