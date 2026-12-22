package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.engine.ProjectedPoint2D
import com.example.engine.Spatial3DEngine
import com.example.engine.Spatial3DObject
import com.example.ui.components.DedicatedTopBar
import com.example.ui.components.categoryColor
import com.example.ui.viewmodel.LiveVisionUiState

@Composable
fun Spatial3DViewerScreen(
    liveState: LiveVisionUiState,
    onBack: () -> Unit,
    onOpenLiveVision: () -> Unit,
    modifier: Modifier = Modifier
) {
    val spatialObjects = liveState.spatial3DObjects
    var yawDeg by remember { mutableFloatStateOf(24f) }
    var pitchDeg by remember { mutableFloatStateOf(18f) }
    var zoom by remember { mutableFloatStateOf(1.05f) }
    var selectedTrackId by remember(spatialObjects) {
        mutableStateOf(spatialObjects.firstOrNull()?.trackingId)
    }

    val selectedObject = spatialObjects.find { it.trackingId == selectedTrackId } ?: spatialObjects.firstOrNull()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(
            title = "3D Spatial Visualization",
            status = liveState.serviceStatus,
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Info, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                    Text(
                        text = "Estimated 3D projection from monocular 2D detections (not LiDAR/stereo metric depth). Drag the canvas to orbit and pinch/slide to zoom.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }

            // Interactive 3D Viewport Canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(310.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF070C17))
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            yawDeg = (yawDeg + dragAmount.x * 0.35f).coerceIn(-165f, 165f)
                            pitchDeg = (pitchDeg + dragAmount.y * 0.25f).coerceIn(-25f, 75f)
                        }
                    }
                    .testTag("spatial_3d_canvas")
            ) {
                val yawRad = Math.toRadians(yawDeg.toDouble()).toFloat()
                val pitchRad = Math.toRadians(pitchDeg.toDouble()).toFloat()
                val pivotZ = spatialObjects.map { it.zMeters }.average().takeIf { !it.isNaN() }?.toFloat() ?: 6.0f

                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height

                    // Ground spatial grid
                    val gridColor = Color(0xFF1E3A5F).copy(alpha = 0.7f)
                    for (gx in -6..6 step 2) {
                        val pStart = Spatial3DEngine.projectPoint(gx.toFloat(), 0f, 1f, pivotZ, yawRad, pitchRad, w, h, zoom)
                        val pEnd = Spatial3DEngine.projectPoint(gx.toFloat(), 0f, 16f, pivotZ, yawRad, pitchRad, w, h, zoom)
                        if (pStart != null && pEnd != null) {
                            drawLine(gridColor, Offset(pStart.x, pStart.y), Offset(pEnd.x, pEnd.y), strokeWidth = 1.5f)
                        }
                    }
                    for (gz in 2..16 step 2) {
                        val pStart = Spatial3DEngine.projectPoint(-6f, 0f, gz.toFloat(), pivotZ, yawRad, pitchRad, w, h, zoom)
                        val pEnd = Spatial3DEngine.projectPoint(6f, 0f, gz.toFloat(), pivotZ, yawRad, pitchRad, w, h, zoom)
                        if (pStart != null && pEnd != null) {
                            drawLine(gridColor, Offset(pStart.x, pStart.y), Offset(pEnd.x, pEnd.y), strokeWidth = 1.5f)
                        }
                    }

                    // Camera origin & FOV frustum pyramid
                    val camOrigin = Spatial3DEngine.projectPoint(0f, 0.9f, 0.5f, pivotZ, yawRad, pitchRad, w, h, zoom)
                    val fovCorners = listOf(
                        Spatial3DEngine.projectPoint(-2.4f, 0f, 4.5f, pivotZ, yawRad, pitchRad, w, h, zoom),
                        Spatial3DEngine.projectPoint(2.4f, 0f, 4.5f, pivotZ, yawRad, pitchRad, w, h, zoom),
                        Spatial3DEngine.projectPoint(2.4f, 2.2f, 4.5f, pivotZ, yawRad, pitchRad, w, h, zoom),
                        Spatial3DEngine.projectPoint(-2.4f, 2.2f, 4.5f, pivotZ, yawRad, pitchRad, w, h, zoom)
                    )
                    if (camOrigin != null && fovCorners.all { it != null }) {
                        val frustumColor = Color(0xFF38BDF8).copy(alpha = 0.45f)
                        fovCorners.filterNotNull().forEach { corner ->
                            drawLine(frustumColor, Offset(camOrigin.x, camOrigin.y), Offset(corner.x, corner.y), strokeWidth = 1.6f)
                        }
                    }

                    // Projected 3D Cuboids back-to-front
                    spatialObjects.forEach { obj ->
                        val baseColor = categoryColor(obj.category)
                        val isHighlighted = selectedObject?.trackingId == obj.trackingId
                        drawSpatialCuboid(
                            obj = obj,
                            color = baseColor,
                            isHighlighted = isHighlighted,
                            pivotZ = pivotZ,
                            yawRad = yawRad,
                            pitchRad = pitchRad,
                            canvasW = w,
                            canvasH = h,
                            zoom = zoom
                        )
                    }
                }

                // HUD top-left telemetry overlay
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                ) {
                    Text(
                        text = "Yaw ${yawDeg.toInt()}° · Pitch ${pitchDeg.toInt()}° · ${spatialObjects.size} Cuboids",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF38BDF8),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                if (spatialObjects.isEmpty()) {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Outlined.ViewInAr,
                            contentDescription = null,
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "No 3D objects projected yet",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White
                        )
                        Button(onClick = onOpenLiveVision) {
                            Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open Live Vision")
                        }
                    }
                }
            }

            // Orbit Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Camera Zoom: ${"%.2f".format(zoom)}x", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = zoom,
                        onValueChange = { zoom = it },
                        valueRange = 0.55f..2.2f
                    )
                }
                OutlinedButton(
                    onClick = {
                        yawDeg = 24f
                        pitchDeg = 18f
                        zoom = 1.05f
                    },
                    modifier = Modifier.testTag("spatial_reset_btn")
                ) {
                    Icon(Icons.Outlined.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Reset")
                }
            }

            // Selectable 3D Objects Strip
            if (spatialObjects.isNotEmpty()) {
                Text("Estimated Scene Cuboids (${spatialObjects.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    spatialObjects.forEach { obj ->
                        FilterChip(
                            selected = selectedObject?.trackingId == obj.trackingId,
                            onClick = { selectedTrackId = obj.trackingId },
                            label = { Text("${obj.label} [${obj.trackingId}]") }
                        )
                    }
                }
            }

            selectedObject?.let { obj ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.CenterFocusStrong, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Text("${obj.label} (${obj.trackingId})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            text = "Est. Coordinates: X=${"%.1f".format(obj.xMeters)}m · Y=${"%.1f".format(obj.yMeters)}m · Depth Z=${"%.1f".format(obj.zMeters)}m",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "Est. Box Size: ${"%.1f".format(obj.widthMeters)}m (W) × ${"%.1f".format(obj.heightMeters)}m (H) × ${"%.1f".format(obj.depthMeters)}m (D) · ${obj.motionStatus}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSpatialCuboid(
    obj: Spatial3DObject,
    color: Color,
    isHighlighted: Boolean,
    pivotZ: Float,
    yawRad: Float,
    pitchRad: Float,
    canvasW: Float,
    canvasH: Float,
    zoom: Float
) {
    val hw = obj.widthMeters / 2f
    val hd = obj.depthMeters / 2f
    val y0 = obj.yMeters
    val y1 = obj.yMeters + obj.heightMeters

    val corners3D = listOf(
        Triple(obj.xMeters - hw, y0, obj.zMeters - hd),
        Triple(obj.xMeters + hw, y0, obj.zMeters - hd),
        Triple(obj.xMeters + hw, y1, obj.zMeters - hd),
        Triple(obj.xMeters - hw, y1, obj.zMeters - hd),
        Triple(obj.xMeters - hw, y0, obj.zMeters + hd),
        Triple(obj.xMeters + hw, y0, obj.zMeters + hd),
        Triple(obj.xMeters + hw, y1, obj.zMeters + hd),
        Triple(obj.xMeters - hw, y1, obj.zMeters + hd)
    )

    val pts: List<ProjectedPoint2D?> = corners3D.map { (cx, cy, cz) ->
        Spatial3DEngine.projectPoint(cx, cy, cz, pivotZ, yawRad, pitchRad, canvasW, canvasH, zoom)
    }
    if (pts.any { it == null }) return
    val p = pts.filterNotNull()

    val frontFace = Path().apply {
        moveTo(p[0].x, p[0].y)
        lineTo(p[1].x, p[1].y)
        lineTo(p[2].x, p[2].y)
        lineTo(p[3].x, p[3].y)
        close()
    }
    drawPath(frontFace, color = color.copy(alpha = if (isHighlighted) 0.28f else 0.14f))

    val strokeW = if (isHighlighted) 4f else 2.2f
    val edges = listOf(
        0 to 1, 1 to 2, 2 to 3, 3 to 0,
        4 to 5, 5 to 6, 6 to 7, 7 to 4,
        0 to 4, 1 to 5, 2 to 6, 3 to 7
    )
    edges.forEach { (a, b) ->
        drawLine(
            color = if (isHighlighted) Color.White else color,
            start = Offset(p[a].x, p[a].y),
            end = Offset(p[b].x, p[b].y),
            strokeWidth = strokeW,
            cap = Stroke.DefaultCap
        )
    }
}
