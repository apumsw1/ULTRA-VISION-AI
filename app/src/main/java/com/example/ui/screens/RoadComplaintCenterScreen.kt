package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CarCrash
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.ComplaintEntity
import com.example.data.local.ImageStorageHelper
import com.example.data.local.RoadAuditLogEntity
import com.example.data.local.RoadDamageEntity
import com.example.data.local.RoadTripEntity
import com.example.data.local.VehicleDamageEntity
import com.example.data.local.WalletTransactionEntity
import com.example.engine.GovernmentAuthorityResolver
import com.example.engine.RoadCostEstimator
import com.example.model.ComplaintStatus
import com.example.model.FinancialSummarySnapshot
import com.example.model.OnlineServiceStatus
import com.example.model.RoadDamageSeverity
import com.example.model.RoadDamageType
import com.example.ui.components.DedicatedTopBar
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RoadInspectionComplaintCenterScreen(
    serviceStatus: OnlineServiceStatus,
    trips: List<RoadTripEntity>,
    damages: List<RoadDamageEntity>,
    complaints: List<ComplaintEntity>,
    vehicleDamages: List<VehicleDamageEntity>,
    walletTransactions: List<WalletTransactionEntity>,
    auditLogs: List<RoadAuditLogEntity>,
    financialSummary: FinancialSummarySnapshot,
    verifiedApiUrl: String,
    onBack: () -> Unit,
    onPrepareComplaintForTrip: (String) -> Unit,
    onSubmitComplaintViaApi: (ComplaintEntity) -> Unit,
    onConfirmPortalSubmission: (ComplaintEntity, String, ComplaintStatus) -> Unit,
    onSyncPending: () -> Unit,
    onLogVehicleDamage: (String, String, String, String, String, Double, Uri?, Uri?) -> Unit,
    onRecordVerifiedPayout: (Double, String, String) -> Unit,
    onExportBackupJson: ((Uri) -> Unit) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Trips & PDF", "Cost Calc", "Gov Complaints", "Vehicle & Wallet", "Sync & Logs")

    var statusDialogTarget by remember { mutableStateOf<ComplaintEntity?>(null) }
    var showVehicleDialog by remember { mutableStateOf(false) }
    var showPayoutDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        DedicatedTopBar(title = "Road Inspection & Complaint Center", status = serviceStatus, onBack = onBack)

        ScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 12.dp) {
            tabs.forEachIndexed { idx, label ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(label) },
                    modifier = Modifier.testTag("complaint_tab_$idx")
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (selectedTab) {
                0 -> TripsAndPdfTab(
                    trips = trips,
                    onPrepareComplaint = onPrepareComplaintForTrip,
                    onSharePdf = { path ->
                        val uri = ImageStorageHelper.createShareableUri(context, path)
                        if (uri != null) {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/pdf"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "Share Road Inspection PDF"))
                        } else {
                            onShowMessage("PDF report file not found on disk.")
                        }
                    }
                )
                1 -> RepairCostCalculatorTab(damages = damages)
                2 -> GovernmentComplaintsTab(
                    complaints = complaints,
                    verifiedApiUrl = verifiedApiUrl,
                    onSubmitApi = onSubmitComplaintViaApi,
                    onUpdateStatus = { statusDialogTarget = it },
                    onOpenPortal = { url ->
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }.onFailure { onShowMessage("Unable to open portal URL.") }
                    },
                    onSharePackage = { c ->
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = if (c.pdfReportPath.isNotBlank() && File(c.pdfReportPath).exists()) "application/pdf" else "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, c.subject)
                            putExtra(Intent.EXTRA_TEXT, c.bodyText)
                            if (c.pdfReportPath.isNotBlank()) {
                                ImageStorageHelper.createShareableUri(context, c.pdfReportPath)?.let { uri ->
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                            }
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Send Official Road Complaint"))
                    }
                )
                3 -> VehicleAndWalletTab(
                    summary = financialSummary,
                    vehicleDamages = vehicleDamages,
                    walletTransactions = walletTransactions,
                    onOpenAddVehicle = { showVehicleDialog = true },
                    onOpenAddPayout = { showPayoutDialog = true }
                )
                4 -> SyncAndAuditTab(
                    damages = damages,
                    auditLogs = auditLogs,
                    onSyncPending = onSyncPending,
                    onExportBackup = {
                        onExportBackupJson { uri ->
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "application/json"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(share, "Export Local Database Backup JSON"))
                        }
                    }
                )
            }
        }
    }

    statusDialogTarget?.let { target ->
        var refInput by remember(target.id) { mutableStateOf(target.officialResponse) }
        var selectedStatus by remember(target.id) {
            mutableStateOf(ComplaintStatus.entries.find { it.name == target.status } ?: ComplaintStatus.SUBMITTED)
        }
        AlertDialog(
            onDismissRequest = { statusDialogTarget = null },
            title = { Text("Update Complaint Status") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = refInput,
                        onValueChange = { refInput = it },
                        label = { Text("Official Portal Reference / Docket #") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ComplaintStatus.entries.forEach { st ->
                            FilterChip(
                                selected = selectedStatus == st,
                                onClick = { selectedStatus = st },
                                label = { Text(st.label) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onConfirmPortalSubmission(target, refInput.trim(), selectedStatus)
                    statusDialogTarget = null
                }) { Text("Save Status") }
            },
            dismissButton = {
                TextButton(onClick = { statusDialogTarget = null }) { Text("Cancel") }
            }
        )
    }

    if (showVehicleDialog) {
        VehicleDamageLogDialog(
            onDismiss = { showVehicleDialog = false },
            onSave = { reg, tyre, rim, susp, notes, amt, photo, invoice ->
                onLogVehicleDamage(reg, tyre, rim, susp, notes, amt, photo, invoice)
                showVehicleDialog = false
            }
        )
    }

    if (showPayoutDialog) {
        RecordPayoutDialog(
            currency = financialSummary.currencySymbol,
            onDismiss = { showPayoutDialog = false },
            onSave = { amt, ref, note ->
                onRecordVerifiedPayout(amt, ref, note)
                showPayoutDialog = false
            }
        )
    }
}

@Composable
private fun TripsAndPdfTab(
    trips: List<RoadTripEntity>,
    onPrepareComplaint: (String) -> Unit,
    onSharePdf: (String) -> Unit
) {
    if (trips.isEmpty()) {
        Text("No Road Inspection Trips recorded yet. Enable ROAD SCAN AI and tap Start Road Trip.", style = MaterialTheme.typography.bodySmall)
    }
    trips.forEach { trip ->
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${trip.title} [${trip.status}]", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("Distance: ${"%.2f".format(trip.distanceKm)} km · Major: ${trip.majorDamageCount} · Minor: ${trip.minorDamageCount}", style = MaterialTheme.typography.bodySmall)
                Text("Est. Repair Value: ${trip.currencySymbol}${"%,.2f".format(trip.totalEstimatedCost)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (trip.pdfReportPath.isNotBlank()) {
                        OutlinedButton(onClick = { onSharePdf(trip.pdfReportPath) }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Open / Share PDF")
                        }
                    }
                    Button(onClick = { onPrepareComplaint(trip.tripId) }, modifier = Modifier.weight(1f)) {
                        Text("Prepare Complaint")
                    }
                }
            }
        }
    }
}

@Composable
private fun RepairCostCalculatorTab(damages: List<RoadDamageEntity>) {
    var selectedType by remember { mutableStateOf(RoadDamageType.LARGE_POTHOLE) }
    var selectedSeverity by remember { mutableStateOf(RoadDamageSeverity.HIGH) }
    var countryCode by remember { mutableStateOf("IN") }
    var typeMenuOpen by remember { mutableStateOf(false) }

    val est = remember(selectedType, selectedSeverity, countryCode) {
        RoadCostEstimator.estimateRepairCost(selectedType, selectedSeverity, countryCode)
    }
    val majorBacklogTotal = damages.filter { it.isMajorDamage }.sumOf { it.estimatedCost }
    val currency = damages.firstOrNull()?.currencySymbol ?: est.currencySymbol

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Repair Cost Estimator (CPWD / FHWA Benchmarks)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text("Logged Major Damage Backlog: $currency${"%,.2f".format(majorBacklogTotal)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)

            OutlinedButton(onClick = { typeMenuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Damage Type: ${selectedType.label}")
            }
            DropdownMenu(expanded = typeMenuOpen, onDismissRequest = { typeMenuOpen = false }) {
                RoadDamageType.entries.forEach { t ->
                    DropdownMenuItem(text = { Text(t.label) }, onClick = { selectedType = t; typeMenuOpen = false })
                }
            }

            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RoadDamageSeverity.entries.forEach { sev ->
                    FilterChip(selected = selectedSeverity == sev, onClick = { selectedSeverity = sev }, label = { Text(sev.name) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("IN" to "India (INR / CPWD)", "US" to "Global / US (USD / FHWA)").forEach { (code, lbl) ->
                    FilterChip(selected = countryCode == code, onClick = { countryCode = code }, label = { Text(lbl) })
                }
            }

            Text("Area: ${est.areaSqM} m² · Depth: ${est.assumedDepthM} m · Volume: ${est.volumeCuM} m³", style = MaterialTheme.typography.bodySmall)
            Text("Materials: Asphalt ${est.asphaltKg.toInt()} kg · Bitumen ${est.bitumenKg} kg · Aggregate ${est.aggregateCuM} m³", style = MaterialTheme.typography.bodySmall)
            Text("Material: ${est.currencySymbol}${"%,.2f".format(est.materialCost)} · Labour: ${est.currencySymbol}${"%,.2f".format(est.labourCost)} · Machinery: ${est.currencySymbol}${"%,.2f".format(est.machineryCost)} · Transport: ${est.currencySymbol}${"%,.2f".format(est.transportCost)}", style = MaterialTheme.typography.bodySmall)
            Text("Total Estimate: ${est.currencySymbol}${"%,.2f".format(est.totalEstimatedCost)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text(est.estimateDisclaimer, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun GovernmentComplaintsTab(
    complaints: List<ComplaintEntity>,
    verifiedApiUrl: String,
    onSubmitApi: (ComplaintEntity) -> Unit,
    onUpdateStatus: (ComplaintEntity) -> Unit,
    onOpenPortal: (String) -> Unit,
    onSharePackage: (ComplaintEntity) -> Unit
) {
    Text("Verified Authority Portals", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    GovernmentAuthorityResolver.directory().take(4).forEach { auth ->
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("${auth.departmentName} (${auth.jurisdictionLevel})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Text(auth.verificationNote, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    Text("Complaint Packages (${complaints.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    if (complaints.isEmpty()) {
        Text("No formal complaints compiled yet. Stop a Road Trip or tap Prepare Complaint on a Trip.", style = MaterialTheme.typography.bodySmall)
    }
    complaints.forEach { c ->
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(c.complaintRef, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(50)) {
                        Text(c.status, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                    }
                }
                Text(c.departmentName, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                Text(c.gpsSummary, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Est. Repair: ${c.currencySymbol}${"%,.2f".format(c.estimatedRepairCost)} · Ownership: ${if (c.isOwnershipVerified) "Verified" else "Manual Confirmation Required"}", style = MaterialTheme.typography.labelSmall)
                if (c.lastError.isNotBlank()) {
                    Text(c.lastError, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (c.portalUrl.isNotBlank()) {
                        OutlinedButton(onClick = { onOpenPortal(c.portalUrl) }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Portal")
                        }
                    }
                    OutlinedButton(onClick = { onSharePackage(c) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Share Pkg")
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (verifiedApiUrl.isNotBlank() && c.isOwnershipVerified) {
                        Button(onClick = { onSubmitApi(c) }, modifier = Modifier.weight(1f)) {
                            Text("Submit HTTPS API")
                        }
                    }
                    OutlinedButton(onClick = { onUpdateStatus(c) }, modifier = Modifier.weight(1f)) {
                        Text("Track / Confirm Ref")
                    }
                }
            }
        }
    }
}

@Composable
private fun VehicleAndWalletTab(
    summary: FinancialSummarySnapshot,
    vehicleDamages: List<VehicleDamageEntity>,
    walletTransactions: List<WalletTransactionEntity>,
    onOpenAddVehicle: () -> Unit,
    onOpenAddPayout: () -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.AccountBalanceWallet, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Separated Financial & Compensation Ledger", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            Text("1. Est. Road Repair Value (Govt Engineering): ${summary.currencySymbol}${"%,.2f".format(summary.estimatedRoadRepairValue)}", style = MaterialTheme.typography.bodySmall)
            Text("2. Vehicle Damage Claims Logged: ${summary.currencySymbol}${"%,.2f".format(summary.vehicleDamageClaimsTotal)}", style = MaterialTheme.typography.bodySmall)
            Text("3. Pending Compensation: ${summary.currencySymbol}${"%,.2f".format(summary.pendingCompensation)} · Approved: ${summary.currencySymbol}${"%,.2f".format(summary.approvedCompensation)}", style = MaterialTheme.typography.bodySmall)
            Text("4. Verified Received Payouts (Withdrawable Balance): ${summary.currencySymbol}${"%,.2f".format(summary.withdrawableBalance)}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.Bold)
            Text(summary.payoutGatewayNotice, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpenAddVehicle, modifier = Modifier.weight(1f).testTag("log_vehicle_damage_btn")) {
                    Icon(Icons.Outlined.CarCrash, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Log Vehicle Damage")
                }
                OutlinedButton(onClick = onOpenAddPayout, modifier = Modifier.weight(1f)) {
                    Text("Record Payout")
                }
            }
        }
    }

    Text("Vehicle Damage Claims (${vehicleDamages.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    vehicleDamages.forEach { v ->
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("${v.registrationNumber} [${v.claimStatus}]", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text("Claim: ${v.currencySymbol}${"%,.2f".format(v.estimatedClaimAmount)} · Tyre: ${v.tyreDamage.ifBlank { "-" }} · Rim: ${v.rimDamage.ifBlank { "-" }}", style = MaterialTheme.typography.bodySmall)
                if (v.suspensionDamage.isNotBlank()) Text("Suspension: ${v.suspensionDamage}", style = MaterialTheme.typography.labelSmall)
            }
        }
    }

    Text("Wallet Ledger (${walletTransactions.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    walletTransactions.forEach { tx ->
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(tx.description, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                    Text("Ref: ${tx.paymentReference} · ${if (tx.isVerifiedReceived) "Verified Payout" else "Pending"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("${tx.currencySymbol}${"%,.2f".format(tx.amount)}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SyncAndAuditTab(
    damages: List<RoadDamageEntity>,
    auditLogs: List<RoadAuditLogEntity>,
    onSyncPending: () -> Unit,
    onExportBackup: () -> Unit
) {
    val pendingCount = damages.count { it.syncStatus != "SYNCED" }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Offline Sync Queue & Local Backup", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text("Pending Offline Road Hazards: $pendingCount", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onSyncPending, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Sync Queue")
                }
                OutlinedButton(onClick = onExportBackup, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Export JSON")
                }
            }
        }
    }

    Text("Recent Road Inspection Audit Logs (${auditLogs.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    auditLogs.forEach { log ->
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(10.dp)) {
                Text("${log.action} · ${log.outcome}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Text(log.details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault()).format(Date(log.timestampMillis)), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun VehicleDamageLogDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String, Double, Uri?, Uri?) -> Unit
) {
    var reg by remember { mutableStateOf("") }
    var tyre by remember { mutableStateOf("") }
    var rim by remember { mutableStateOf("") }
    var susp by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var amountStr by remember { mutableStateOf("") }
    var photoUri by remember { mutableStateOf<Uri?>(null) }
    var invoiceUri by remember { mutableStateOf<Uri?>(null) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { photoUri = it }
    val invoicePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { invoiceUri = it }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log Pothole Vehicle Damage") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = reg, onValueChange = { reg = it }, label = { Text("Vehicle Registration #") }, singleLine = true)
                OutlinedTextField(value = tyre, onValueChange = { tyre = it }, label = { Text("Tyre Damage") }, singleLine = true)
                OutlinedTextField(value = rim, onValueChange = { rim = it }, label = { Text("Rim / Wheel Damage") }, singleLine = true)
                OutlinedTextField(value = susp, onValueChange = { susp = it }, label = { Text("Suspension / Alignment") }, singleLine = true)
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Garage / Incident Notes") })
                OutlinedTextField(
                    value = amountStr,
                    onValueChange = { amountStr = it },
                    label = { Text("Estimated Claim / Repair Bill") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = Modifier.weight(1f)) {
                        Text(if (photoUri != null) "Photo Attached" else "Attach Photo")
                    }
                    OutlinedButton(onClick = { invoicePicker.launch(arrayOf("application/pdf", "image/*")) }, modifier = Modifier.weight(1f)) {
                        Text(if (invoiceUri != null) "Bill Attached" else "Attach Invoice")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val amt = amountStr.toDoubleOrNull() ?: 0.0
                if (reg.isNotBlank()) onSave(reg.trim(), tyre.trim(), rim.trim(), susp.trim(), notes.trim(), amt, photoUri, invoiceUri)
            }) { Text("Save Claim") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun RecordPayoutDialog(
    currency: String,
    onDismiss: () -> Unit,
    onSave: (Double, String, String) -> Unit
) {
    var amt by remember { mutableStateOf("") }
    var ref by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record Verified Payout Receipt") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = amt, onValueChange = { amt = it }, label = { Text("Verified Received Amount ($currency)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                OutlinedTextField(value = ref, onValueChange = { ref = it }, label = { Text("Bank / Treasury Settlement Reference") }, singleLine = true)
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Claim / Settlement Note") })
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val v = amt.toDoubleOrNull() ?: 0.0
                if (v > 0.0 && ref.isNotBlank()) onSave(v, ref.trim(), note.trim())
            }) { Text("Record Verified Receipt") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
