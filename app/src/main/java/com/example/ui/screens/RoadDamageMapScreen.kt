package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Directions
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.RoadDamageEntity
import com.example.engine.RoadGeoUtils
import com.example.model.OnlineServiceStatus
import com.example.model.RoadDamageGroup
import com.example.model.RoadDamageSeverity
import com.example.model.RoadDamageType
import com.example.ui.components.DedicatedTopBar
import com.example.ui.viewmodel.RoadScanUiState
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class MapFilterMode(val label: String) {
    ALL("All"),
    MAJOR("Major Only"),
    CRITICAL("Critical"),
    POTHOLES("Potholes"),
    SURFACE("Surface"),
    INFRASTRUCTURE("Infrastructure")
}

@Composable
fun RoadDamageMapScreen(
    roadState: RoadScanUiState,
    serviceStatus: OnlineServiceStatus,
    damages: List<RoadDamageEntity>,
    onBack: () -> Unit,
    onCorrectDamage: (RoadDamageEntity, RoadDamageType, Boolean) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var filterMode by remember { mutableStateOf(MapFilterMode.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var selectedDamage by remember { mutableStateOf<RoadDamageEntity?>(null) }

    val latestGps = roadState.latestGps
    val filtered = remember(damages, filterMode, searchQuery, latestGps) {
        val q = searchQuery.trim().lowercase()
        val base = damages.filter { d ->
            val matchFilter = when (filterMode) {
                MapFilterMode.ALL -> true
                MapFilterMode.MAJOR -> d.isMajorDamage
                MapFilterMode.CRITICAL -> d.severity == RoadDamageSeverity.CRITICAL.name
                MapFilterMode.POTHOLES -> d.damageGroup == RoadDamageGroup.POTHOLE.name
                MapFilterMode.SURFACE -> d.damageGroup == RoadDamageGroup.SURFACE.name
                MapFilterMode.INFRASTRUCTURE -> d.damageGroup == RoadDamageGroup.INFRASTRUCTURE.name
            }
            val matchQuery = q.isEmpty() ||
                d.roadName.lowercase().contains(q) ||
                d.cityRegion.lowercase().contains(q) ||
                d.damageLabel.lowercase().contains(q)
            matchFilter && matchQuery
        }
        if (latestGps != null) {
            base.sortedBy { RoadGeoUtils.distanceMeters(latestGps.latitude, latestGps.longitude, it.latitude, it.longitude) }
        } else {
            base
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(title = "GPS Road Damage Map", status = serviceStatus, onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Filter by road name, city or hazard…") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("road_map_search_input")
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MapFilterMode.entries.forEach { mode ->
                    FilterChip(
                        selected = filterMode == mode,
                        onClick = { filterMode = mode },
                        label = { Text(mode.label) }
                    )
                }
            }

            // Interactive Geo Plot Canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(235.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF0A1220))
                    .pointerInput(Unit) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            panX += drag.x
                            panY += drag.y
                        }
                    }
                    .testTag("road_map_canvas")
            ) {
                val allLats = roadState.routePoints.map { it.latitude } +
                    filtered.map { it.latitude } +
                    listOfNotNull(latestGps?.latitude)
                val allLons = roadState.routePoints.map { it.longitude } +
                    filtered.map { it.longitude } +
                    listOfNotNull(latestGps?.longitude)

                if (allLats.isEmpty() || allLons.isEmpty()) {
                    Column(
                        modifier = Modifier.align(Alignment.Center).padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Outlined.LocationOff, contentDescription = null, tint = Color(0xFF94A3B8), modifier = Modifier.size(30.dp))
                        Text(
                            text = "No verified GPS route points or pins recorded yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFCBD5E1)
                        )
                    }
                } else {
                    val minLat = allLats.min()
                    val maxLat = allLats.max()
                    val minLon = allLons.min()
                    val maxLon = allLons.max()
                    val spanLat = (maxLat - minLat).coerceAtLeast(0.0025)
                    val spanLon = (maxLon - minLon).coerceAtLeast(0.0025)

                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val pad = 32f
                        val cw = (size.width - pad * 2f) * zoom
                        val ch = (size.height - pad * 2f) * zoom
                        val cx = size.width / 2f + panX
                        val cy = size.height / 2f + panY

                        fun mapPt(lat: Double, lon: Double): Offset {
                            val nx = ((lon - minLon) / spanLon).toFloat() - 0.5f
                            val ny = 0.5f - ((lat - minLat) / spanLat).toFloat()
                            return Offset(cx + nx * cw, cy + ny * ch)
                        }

                        // Subtle coordinate grid
                        val gridPaint = Color(0xFF1E293B)
                        for (i in 0..4) {
                            val gx = size.width * i / 4f
                            val gy = size.height * i / 4f
                            drawLine(gridPaint, Offset(gx, 0f), Offset(gx, size.height), 1f)
                            drawLine(gridPaint, Offset(0f, gy), Offset(size.width, gy), 1f)
                        }

                        // Route polyline
                        if (roadState.routePoints.size >= 2) {
                            for (i in 1 until roadState.routePoints.size) {
                                val p1 = mapPt(roadState.routePoints[i - 1].latitude, roadState.routePoints[i - 1].longitude)
                                val p2 = mapPt(roadState.routePoints[i].latitude, roadState.routePoints[i].longitude)
                                drawLine(Color(0xFF38BDF8), p1, p2, strokeWidth = 5f)
                            }
                        }

                        // Damage pins
                        filtered.forEach { d ->
                            val pt = mapPt(d.latitude, d.longitude)
                            val pinColor = when (d.severity) {
                                RoadDamageSeverity.CRITICAL.name -> Color(0xFFEF4444)
                                RoadDamageSeverity.HIGH.name -> Color(0xFFF97316)
                                RoadDamageSeverity.MEDIUM.name -> Color(0xFFFBBF24)
                                else -> Color(0xFF60A5FA)
                            }
                            if (selectedDamage?.id == d.id) {
                                drawCircle(Color.White.copy(alpha = 0.35f), radius = 20f, center = pt)
                            }
                            drawCircle(pinColor, radius = 11f, center = pt)
                            drawCircle(Color.White, radius = 4f, center = pt)
                        }

                        // Current live GPS position
                        latestGps?.let { g ->
                            val gp = mapPt(g.latitude, g.longitude)
                            drawCircle(Color(0xFF38BDF8).copy(alpha = 0.3f), radius = 18f, center = gp)
                            drawCircle(Color(0xFF0EA5E9), radius = 9f, center = gp)
                        }
                    }
                }

                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                ) {
                    Text(
                        text = "${filtered.size} pins · ${roadState.routePoints.size} GPS route pts",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Zoom ${"%.1f".format(zoom)}x", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = zoom,
                    onValueChange = { zoom = it },
                    valueRange = 0.7f..4.0f,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = { zoom = 1f; panX = 0f; panY = 0f }) {
                    Icon(Icons.Outlined.RestartAlt, contentDescription = "Reset map view", modifier = Modifier.size(16.dp))
                }
            }

            Text("Logged Hazard Pins (${filtered.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.id }) { item ->
                    val distLabel = latestGps?.let {
                        val m = RoadGeoUtils.distanceMeters(it.latitude, it.longitude, item.latitude, item.longitude)
                        if (m >= 1000) "${"%.2f".format(m / 1000.0)} km away" else "${m.toInt()} m away"
                    } ?: "GPS Recorded"
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedDamage = item }
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${item.damageLabel} [${item.severity}]", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(distLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                            Text("${item.roadName.ifBlank { "Unnamed Road" }} · ${"%.5f".format(item.latitude)}, ${"%.5f".format(item.longitude)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Est. ${item.currencySymbol}${"%,.0f".format(item.estimatedCost)} · ${item.verificationStatus}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }

    selectedDamage?.let { d ->
        AlertDialog(
            onDismissRequest = { selectedDamage = null },
            title = { Text("${d.damageLabel} [${d.detectionId}]") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val f = File(d.originalImagePath)
                    if (f.exists()) {
                        AsyncImage(
                            model = f,
                            contentDescription = d.damageLabel,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(12.dp))
                        )
                    }
                    Text("GPS: ${"%.6f".format(d.latitude)}, ${"%.6f".format(d.longitude)} (±${d.gpsAccuracyMeters.toInt()}m)", style = MaterialTheme.typography.bodySmall)
                    Text("Location: ${listOf(d.roadName, d.cityRegion, d.country).filter { it.isNotBlank() }.joinToString(", ").ifBlank { "Unresolved" }}", style = MaterialTheme.typography.bodySmall)
                    Text("Time: ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(d.detectedAtMillis))}", style = MaterialTheme.typography.bodySmall)
                    Text("Est. Repair: ${d.currencySymbol}${"%,.2f".format(d.estimatedCost)} (${d.costBenchmarkSource})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    Text(d.description, style = MaterialTheme.typography.bodySmall)

                    Button(
                        onClick = {
                            val uri = Uri.parse("geo:${d.latitude},${d.longitude}?q=${d.latitude},${d.longitude}(${Uri.encode(d.damageLabel)})")
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                            }.onFailure {
                                onShowMessage("No Maps application available to handle geo intent.")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.Directions, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Navigate to Damage Pin")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val dtype = RoadDamageType.entries.find { it.name == d.damageType } ?: RoadDamageType.MEDIUM_POTHOLE
                        OutlinedButton(onClick = { onCorrectDamage(d, dtype, false); selectedDamage = null }, modifier = Modifier.weight(1f)) {
                            Text("Confirm")
                        }
                        OutlinedButton(onClick = { onCorrectDamage(d, dtype, true); selectedDamage = null }, modifier = Modifier.weight(1f)) {
                            Text("Dismiss")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedDamage = null }) { Text("Close") }
            }
        )
    }
}
