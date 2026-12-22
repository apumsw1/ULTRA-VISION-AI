package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ai.configureAppCheck
import com.example.model.EvidenceCategory
import com.example.model.VisionMenu
import com.example.ui.components.CameraActionBridge
import com.example.ui.components.ObjectDetailsSheet
import com.example.ui.screens.AllMenusScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.EvidenceGalleryScreen
import com.example.ui.screens.FacePersonScreen
import com.example.ui.screens.FileUploadScreen
import com.example.ui.screens.ImageMatchingScreen
import com.example.ui.screens.LabScreen
import com.example.ui.screens.LiveVisionScreen
import com.example.ui.screens.ObjectCountingScreen
import com.example.ui.screens.ObjectDetectionScreen
import com.example.ui.screens.OcrScannerScreen
import com.example.ui.screens.PhotoEvidenceScreen
import com.example.ui.screens.PlantNatureScreen
import com.example.ui.screens.ProcessingCenterScreen
import com.example.ui.screens.ReportsHistoryScreen
import com.example.ui.screens.RoadDamageMapScreen
import com.example.ui.screens.RoadInspectionComplaintCenterScreen
import com.example.ui.screens.RoadScanAiScreen
import com.example.ui.screens.ScanDetailScreen
import com.example.ui.screens.ScannerScreen
import com.example.ui.screens.SceneUnderstandingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.Spatial3DViewerScreen
import com.example.ui.screens.SpeedDistanceScreen
import com.example.ui.screens.VaultScreen
import com.example.ui.screens.VideoRecordingScreen
import com.example.ui.theme.UltraVisionTheme
import com.example.ui.viewmodel.DetailChatState
import com.example.ui.viewmodel.UltraVisionViewModel
import kotlinx.coroutines.launch

const val ROUTE_DASHBOARD = "dashboard"
const val ROUTE_ALL_MENUS = "all_menus"
const val ROUTE_VAULT = "vault"
const val ROUTE_LAB = "lab"
const val ROUTE_SCAN_DETAIL = "scan_detail"

private data class TopLevelDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val TopLevelDestinations = listOf(
    TopLevelDestination(
        route = ROUTE_DASHBOARD,
        labelRes = R.string.nav_dashboard,
        selectedIcon = Icons.Filled.Dashboard,
        unselectedIcon = Icons.Outlined.Dashboard,
        testTag = "nav_dashboard"
    ),
    TopLevelDestination(
        route = VisionMenu.LIVE_VISION.id,
        labelRes = R.string.nav_live,
        selectedIcon = Icons.Filled.Visibility,
        unselectedIcon = Icons.Outlined.Visibility,
        testTag = "nav_live"
    ),
    TopLevelDestination(
        route = VisionMenu.OBJECT_COUNTING.id,
        labelRes = R.string.nav_counting,
        selectedIcon = Icons.Filled.Calculate,
        unselectedIcon = Icons.Outlined.Calculate,
        testTag = "nav_counting"
    ),
    TopLevelDestination(
        route = VisionMenu.EVIDENCE_GALLERY.id,
        labelRes = R.string.nav_gallery,
        selectedIcon = Icons.Filled.Collections,
        unselectedIcon = Icons.Outlined.Collections,
        testTag = "nav_gallery"
    ),
    TopLevelDestination(
        route = ROUTE_ALL_MENUS,
        labelRes = R.string.nav_menus,
        selectedIcon = Icons.Filled.Apps,
        unselectedIcon = Icons.Outlined.Apps,
        testTag = "nav_menus"
    )
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check synchronously before any UI or ViewModel triggers Gemini AI Logic.
        val appCheckReady = configureAppCheck(this, intent)
        UltraVisionApplication.updateFirebaseStatus(
            configured = appCheckReady,
            error = if (appCheckReady) null else "FirebaseApp or App Check failed to initialize."
        )

        enableEdgeToEdge()

        setContent {
            val viewModel: UltraVisionViewModel = viewModel()
            val preferences by viewModel.preferences.collectAsStateWithLifecycle()
            UltraVisionTheme(themeMode = preferences.themeMode) {
                UltraVisionApp(viewModel = viewModel)
            }
        }
    }
}

@Composable
fun UltraVisionApp(
    viewModel: UltraVisionViewModel
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    val liveState by viewModel.liveState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val allEvidence by viewModel.allEvidence.collectAsStateWithLifecycle()
    val allReports by viewModel.allReports.collectAsStateWithLifecycle()
    val enrolledFaces by viewModel.enrolledFaces.collectAsStateWithLifecycle()
    val processingState by viewModel.processingState.collectAsStateWithLifecycle()
    val imageMatchingState by viewModel.imageMatchingState.collectAsStateWithLifecycle()
    val sceneVqaState by viewModel.sceneVqaState.collectAsStateWithLifecycle()
    val photoEvidenceState by viewModel.photoEvidenceState.collectAsStateWithLifecycle()
    val videoState by viewModel.videoState.collectAsStateWithLifecycle()
    val ocrState by viewModel.ocrState.collectAsStateWithLifecycle()
    val uploadState by viewModel.uploadState.collectAsStateWithLifecycle()

    val roadState by viewModel.roadState.collectAsStateWithLifecycle()
    val roadTrips by viewModel.roadTrips.collectAsStateWithLifecycle()
    val roadDamages by viewModel.roadDamages.collectAsStateWithLifecycle()
    val roadComplaints by viewModel.roadComplaints.collectAsStateWithLifecycle()
    val vehicleDamages by viewModel.vehicleDamages.collectAsStateWithLifecycle()
    val walletTransactions by viewModel.walletTransactions.collectAsStateWithLifecycle()
    val roadAuditLogs by viewModel.roadAuditLogs.collectAsStateWithLifecycle()
    val financialSummary by viewModel.financialSummary.collectAsStateWithLifecycle()

    val scannerState by viewModel.scannerState.collectAsStateWithLifecycle()
    val allScans by viewModel.allScans.collectAsStateWithLifecycle()
    val filteredVaultScans by viewModel.filteredVaultScans.collectAsStateWithLifecycle()
    val vaultQuery by viewModel.vaultQuery.collectAsStateWithLifecycle()
    val vaultFilterMode by viewModel.vaultModeFilter.collectAsStateWithLifecycle()
    val compareState by viewModel.compareState.collectAsStateWithLifecycle()
    val detailChats by viewModel.detailChatByScanId.collectAsStateWithLifecycle()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val showMessage: (String) -> Unit = remember {
        { msg ->
            coroutineScope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(msg)
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            showMessage("Camera permission denied. You can upload photos or documents instead.")
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        hasLocationPermission = granted
        viewModel.refreshRoadGpsBinding()
        if (!granted) {
            showMessage("Location permission denied. Road damage GPS tagging requires location permission.")
        }
    }

    val requestCameraPermission: () -> Unit = {
        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }
    val requestLocationPermission: () -> Unit = {
        locationPermissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    val quickPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.analyzePickedImageUri(uri)
            navController.navigate(VisionMenu.IMAGE_ANALYSIS.id) {
                launchSingleTop = true
            }
        }
    }

    val launchGalleryToAnalyze: () -> Unit = {
        quickPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    val cameraBridge = remember { CameraActionBridge() }

    val navigateToMenu: (VisionMenu) -> Unit = { menu ->
        viewModel.setLiveFocusHint(
            when (menu) {
                VisionMenu.PLANT_NATURE -> "Focus on separating each visible tree, bush, flower, grass, and plant."
                VisionMenu.FACE_PERSON -> "Detect visible people and face regions clearly."
                else -> ""
            }
        )
        navController.navigate(menu.id) {
            launchSingleTop = true
        }
    }

    val navigateToTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val isTopLevelRoute = TopLevelDestinations.any { dest ->
        currentDestination?.hierarchy?.any { it.route == dest.route } == true
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavigationRail && isTopLevelRoute) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.navigationBarsPadding()
                    ) {
                        TopLevelDestinations.forEach { dest ->
                            val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(dest.route) },
                                icon = {
                                    DestinationIcon(
                                        dest = dest,
                                        selected = selected,
                                        badgeCount = allEvidence.size
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail && isTopLevelRoute) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        TopLevelDestinations.forEach { dest ->
                            val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(dest.route) },
                                icon = {
                                    DestinationIcon(
                                        dest = dest,
                                        selected = selected,
                                        badgeCount = allEvidence.size
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_DASHBOARD,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(ROUTE_DASHBOARD) {
                        DashboardScreen(
                            liveState = liveState,
                            preferences = preferences,
                            recentEvidence = allEvidence,
                            enrolledFaces = enrolledFaces,
                            roadScanEnabled = roadState.isRoadScanEnabled,
                            roadDamageCount = roadDamages.size,
                            hasCameraPermission = hasCameraPermission,
                            cameraBridge = cameraBridge,
                            onRequestCameraPermission = requestCameraPermission,
                            onPickFromGallery = launchGalleryToAnalyze,
                            onToggleCameraEnabled = viewModel::toggleCameraEnabled,
                            onTogglePause = viewModel::toggleLivePaused,
                            onSwitchCamera = viewModel::switchCameraLens,
                            onLiveFrameCaptured = viewModel::processLiveFrame,
                            onCameraStatusChanged = viewModel::updateCameraStatusLabel,
                            onObjectTapped = viewModel::inspectDetectedObject,
                            onToggleCountingPause = viewModel::toggleCountingPaused,
                            onSelectAiMode = viewModel::setAiProcessingMode,
                            onQuickCapturePhoto = {
                                cameraBridge.captureStill { bmp ->
                                    viewModel.processCapturedPhoto(bmp)
                                    navController.navigate(VisionMenu.PHOTO_EVIDENCE.id)
                                }
                            },
                            onOpenMenu = navigateToMenu,
                            onShowMessage = showMessage
                        )
                    }

                    composable(ROUTE_ALL_MENUS) {
                        AllMenusScreen(
                            serviceStatus = liveState.serviceStatus,
                            onOpenMenu = navigateToMenu,
                            onOpenCompareLab = { navController.navigate(ROUTE_LAB) },
                            onOpenVault = { navController.navigate(ROUTE_VAULT) }
                        )
                    }

                    // 1. Live Vision
                    composable(VisionMenu.LIVE_VISION.id) {
                        LiveVisionScreen(
                            liveState = liveState,
                            preferences = preferences,
                            hasCameraPermission = hasCameraPermission,
                            cameraBridge = cameraBridge,
                            onBack = { navController.popBackStack() },
                            onRequestPermission = requestCameraPermission,
                            onPickFromGallery = launchGalleryToAnalyze,
                            onToggleCameraEnabled = viewModel::toggleCameraEnabled,
                            onTogglePause = viewModel::toggleLivePaused,
                            onSwitchCamera = viewModel::switchCameraLens,
                            onLiveFrameCaptured = viewModel::processLiveFrame,
                            onCameraStatusChanged = viewModel::updateCameraStatusLabel,
                            onObjectTapped = viewModel::inspectDetectedObject,
                            onCaptureEvidencePhoto = {
                                cameraBridge.captureStill { bmp ->
                                    viewModel.processCapturedPhoto(bmp)
                                    navController.navigate(VisionMenu.PHOTO_EVIDENCE.id)
                                }
                            },
                            onOpen3DViewer = { navController.navigate(VisionMenu.SPATIAL_3D.id) },
                            onShowMessage = showMessage
                        )
                    }

                    // 2. Object Detection
                    composable(VisionMenu.OBJECT_DETECTION.id) {
                        ObjectDetectionScreen(
                            liveState = liveState,
                            preferences = preferences,
                            hasCameraPermission = hasCameraPermission,
                            cameraBridge = cameraBridge,
                            onBack = { navController.popBackStack() },
                            onRequestPermission = requestCameraPermission,
                            onPickFromGallery = launchGalleryToAnalyze,
                            onToggleCameraEnabled = viewModel::toggleCameraEnabled,
                            onTogglePause = viewModel::toggleLivePaused,
                            onSwitchCamera = viewModel::switchCameraLens,
                            onLiveFrameCaptured = viewModel::processLiveFrame,
                            onCameraStatusChanged = viewModel::updateCameraStatusLabel,
                            onObjectTapped = viewModel::inspectDetectedObject,
                            onConfidenceThresholdChange = viewModel::setConfidenceThreshold,
                            onShowMessage = showMessage
                        )
                    }

                    // 3. ROAD SCAN AI (Independent Module)
                    composable(VisionMenu.ROAD_SCAN_AI.id) {
                        RoadScanAiScreen(
                            roadState = roadState,
                            preferences = preferences,
                            serviceStatus = liveState.serviceStatus,
                            roadDamages = roadDamages,
                            hasCameraPermission = hasCameraPermission,
                            hasLocationPermission = hasLocationPermission,
                            preferFrontCamera = liveState.preferFrontCamera,
                            cameraBridge = cameraBridge,
                            onBack = { navController.popBackStack() },
                            onRequestCameraPermission = requestCameraPermission,
                            onRequestLocationPermission = requestLocationPermission,
                            onToggleRoadScanEnabled = { enabled ->
                                viewModel.setRoadScanEnabled(enabled)
                            },
                            onStartTrip = { viewModel.startRoadTrip() },
                            onPauseTrip = viewModel::pauseRoadTrip,
                            onResumeTrip = viewModel::resumeRoadTrip,
                            onStopTrip = { viewModel.stopRoadTripAndCompile(true) },
                            onToggleCameraEnabled = viewModel::toggleCameraEnabled,
                            onSwitchCamera = viewModel::switchCameraLens,
                            onProcessRoadFrame = viewModel::processRoadFrame,
                            onCorrectDamage = viewModel::correctRoadDamage,
                            onDeleteDamage = viewModel::deleteRoadDamage,
                            onToggleMajorOnly = viewModel::setRoadTripMajorOnly,
                            onSyncPending = {
                                viewModel.syncPendingRoadRecords { count ->
                                    showMessage("Processed offline queue ($count record(s) evaluated).")
                                }
                            },
                            onOpenMap = { navController.navigate(VisionMenu.ROAD_DAMAGE_MAP.id) },
                            onOpenComplaintCenter = { navController.navigate(VisionMenu.ROAD_COMPLAINT_CENTER.id) },
                            onShowMessage = showMessage
                        )
                    }

                    // 4. GPS Road Damage Map
                    composable(VisionMenu.ROAD_DAMAGE_MAP.id) {
                        RoadDamageMapScreen(
                            roadState = roadState,
                            serviceStatus = liveState.serviceStatus,
                            damages = roadDamages,
                            onBack = { navController.popBackStack() },
                            onCorrectDamage = viewModel::correctRoadDamage,
                            onShowMessage = showMessage
                        )
                    }

                    // 5. Road Inspection & Government Complaint Center
                    composable(VisionMenu.ROAD_COMPLAINT_CENTER.id) {
                        RoadInspectionComplaintCenterScreen(
                            serviceStatus = liveState.serviceStatus,
                            trips = roadTrips,
                            damages = roadDamages,
                            complaints = roadComplaints,
                            vehicleDamages = vehicleDamages,
                            walletTransactions = walletTransactions,
                            auditLogs = roadAuditLogs,
                            financialSummary = financialSummary,
                            verifiedApiUrl = preferences.verifiedComplaintApiUrl,
                            onBack = { navController.popBackStack() },
                            onPrepareComplaintForTrip = viewModel::prepareManualComplaintForTrip,
                            onSubmitComplaintViaApi = viewModel::submitComplaintViaApi,
                            onConfirmPortalSubmission = viewModel::confirmPortalSubmission,
                            onSyncPending = {
                                viewModel.syncPendingRoadRecords { count ->
                                    showMessage("Synced offline records ($count processed).")
                                }
                            },
                            onLogVehicleDamage = viewModel::logVehicleDamage,
                            onRecordVerifiedPayout = viewModel::recordVerifiedCompensation,
                            onExportBackupJson = { onUriReady ->
                                viewModel.exportDatabaseBackupJson(onUriReady)
                            },
                            onShowMessage = showMessage
                        )
                    }

                    // 6. Plant & Nature Recognition
                    composable(VisionMenu.PLANT_NATURE.id) {
                        PlantNatureScreen(
                            liveState = liveState,
                            preferences = preferences,
                            hasCameraPermission = hasCameraPermission,
                            cameraBridge = cameraBridge,
                            onBack = { navController.popBackStack() },
                            onRequestPermission = requestCameraPermission,
                            onPickPlantPhoto = {
                                navController.navigate(VisionMenu.IMAGE_MATCHING.id)
                            },
                            onToggleCameraEnabled = viewModel::toggleCameraEnabled,
                            onTogglePause = viewModel::toggleLivePaused,
                            onSwitchCamera = viewModel::switchCameraLens,
                            onLiveFrameCaptured = viewModel::processLiveFrame,
                            onCameraStatusChanged = viewModel::updateCameraStatusLabel,
                            onObjectTapped = viewModel::inspectDetectedObject,
                            onShowMessage = showMessage
                        )
                    }

                    // 7. Face & Person Detection
                    composable(VisionMenu.FACE_PERSON.id) {
                        FacePersonScreen(
                            liveState = liveState,
                            preferences = preferences,
                            enrolledFaces = enrolledFaces,
                            hasCameraPermission = hasCameraPermission,
                            cameraBridge = cameraBridge,
                            onBack = { navController.popBackStack() },
                            onRequestPermission = requestCameraPermission,
                            onPickFromGallery = launchGalleryToAnalyze,
                            onToggleCameraEnabled = viewModel::toggleCameraEnabled,
                            onTogglePause = viewModel::toggleLivePaused,
                            onSwitchCamera = viewModel::switchCameraLens,
                            onLiveFrameCaptured = viewModel::processLiveFrame,
                            onCameraStatusChanged = viewModel::updateCameraStatusLabel,
                            onObjectTapped = viewModel::inspectDetectedObject,
                            onToggleFaceConsent = viewModel::setFaceRecognitionConsent,
                            onEnrollFace = viewModel::enrollDetectedFace,
                            onDeleteEnrolledFace = viewModel::deleteEnrolledFace,
                            onShowMessage = showMessage
                        )
                    }

                    // 8. Object Counting
                    composable(VisionMenu.OBJECT_COUNTING.id) {
                        ObjectCountingScreen(
                            liveState = liveState,
                            onBack = { navController.popBackStack() },
                            onToggleCategory = viewModel::toggleCountCategory,
                            onSetZoneMode = viewModel::setCountingZoneMode,
                            onToggleDuplicatePrevention = viewModel::toggleDuplicatePrevention,
                            onTogglePersonPresentation = viewModel::togglePersonPresentationEstimate,
                            onTogglePause = viewModel::toggleCountingPaused,
                            onResetCounts = viewModel::resetCurrentCounts,
                            onClearAll = viewModel::clearAllCounts,
                            onExportReport = viewModel::saveCountingReportSnapshot,
                            onShowMessage = showMessage
                        )
                    }

                    // 9. Speed & Distance Analysis
                    composable(VisionMenu.SPEED_DISTANCE.id) {
                        SpeedDistanceScreen(
                            liveState = liveState,
                            onBack = { navController.popBackStack() },
                            onUpdateCalibration = viewModel::updateCalibrationProfile
                        )
                    }

                    // 10. 3D Spatial Visualization
                    composable(VisionMenu.SPATIAL_3D.id) {
                        Spatial3DViewerScreen(
                            liveState = liveState,
                            onBack = { navController.popBackStack() },
                            onOpenLiveVision = {
                                navController.navigate(VisionMenu.LIVE_VISION.id) {
                                    launchSingleTop = true
                                }
                            }
                        )
                    }

                    // 11. Image Matching & Internet Search
                    composable(VisionMenu.IMAGE_MATCHING.id) {
                        ImageMatchingScreen(
                            state = imageMatchingState,
                            liveState = liveState,
                            onBack = { navController.popBackStack() },
                            onSearchQuery = viewModel::searchImageMatches,
                            onMatchImageUri = viewModel::analyzeAndMatchImageUri
                        )
                    }

                    // 12. Scene Understanding
                    composable(VisionMenu.SCENE_UNDERSTANDING.id) {
                        SceneUnderstandingScreen(
                            liveState = liveState,
                            vqaState = sceneVqaState,
                            onBack = { navController.popBackStack() },
                            onPickSceneImage = viewModel::analyzeScenePickedUri,
                            onAskQuestion = viewModel::askSceneQuestion
                        )
                    }

                    // 13. Photo Evidence
                    composable(VisionMenu.PHOTO_EVIDENCE.id) {
                        PhotoEvidenceScreen(
                            photoState = photoEvidenceState,
                            liveState = liveState,
                            preferences = preferences,
                            hasCameraPermission = hasCameraPermission,
                            cameraBridge = cameraBridge,
                            onBack = { navController.popBackStack() },
                            onRequestPermission = requestCameraPermission,
                            onToggleCameraEnabled = viewModel::toggleCameraEnabled,
                            onTogglePause = viewModel::toggleLivePaused,
                            onSwitchCamera = viewModel::switchCameraLens,
                            onCameraStatusChanged = viewModel::updateCameraStatusLabel,
                            onSetAiOverlayMode = viewModel::setPhotoOverlayMode,
                            onPhotoCaptured = viewModel::processCapturedPhoto,
                            onUpdateNotes = viewModel::updatePhotoNotes,
                            onSavePhoto = {
                                viewModel.saveCurrentPhotoEvidence {
                                    showMessage("Photo Evidence saved to Evidence Gallery.")
                                }
                            },
                            onClearPhoto = viewModel::clearPhotoEvidence,
                            onShowMessage = showMessage
                        )
                    }

                    // 14. Video Recording & Gallery Video Import
                    composable(VisionMenu.VIDEO_RECORDING.id) {
                        VideoRecordingScreen(
                            videoState = videoState,
                            liveState = liveState,
                            preferences = preferences,
                            recordedVideos = allEvidence.filter {
                                it.categoryName == EvidenceCategory.RECORDED_VIDEO.name
                            },
                            hasCameraPermission = hasCameraPermission,
                            cameraBridge = cameraBridge,
                            onBack = { navController.popBackStack() },
                            onRequestPermission = requestCameraPermission,
                            onToggleCameraEnabled = viewModel::toggleCameraEnabled,
                            onSwitchCamera = viewModel::switchCameraLens,
                            onCameraStatusChanged = viewModel::updateCameraStatusLabel,
                            onVideoStarted = viewModel::onVideoRecordingStarted,
                            onVideoPaused = viewModel::onVideoRecordingPaused,
                            onVideoRecorded = { path ->
                                viewModel.onVideoSaved(path)
                                showMessage("Video saved to Evidence Gallery.")
                            },
                            onImportVideoUri = viewModel::importVideoFromGallery,
                            onAnalyzeVideo = viewModel::analyzeRecordedVideo,
                            onDeleteVideo = viewModel::deleteEvidence,
                            onShowMessage = showMessage
                        )
                    }

                    // 15. OCR & Text Scanner (Live Viewfinder + Offline/Online OCR)
                    composable(VisionMenu.OCR_SCANNER.id) {
                        OcrScannerScreen(
                            ocrState = ocrState,
                            liveState = liveState,
                            preferences = preferences,
                            hasCameraPermission = hasCameraPermission,
                            cameraBridge = cameraBridge,
                            onBack = { navController.popBackStack() },
                            onRequestPermission = requestCameraPermission,
                            onToggleCameraEnabled = viewModel::toggleCameraEnabled,
                            onSwitchCamera = viewModel::switchCameraLens,
                            onCameraStatusChanged = viewModel::updateCameraStatusLabel,
                            onCaptureOcrBitmap = viewModel::analyzeOcrBitmap,
                            onPickOcrUri = viewModel::analyzeOcrUri,
                            onShowMessage = showMessage
                        )
                    }

                    // 16. Deep Image Analysis
                    composable(VisionMenu.IMAGE_ANALYSIS.id) {
                        ScannerScreen(
                            state = scannerState,
                            preferences = preferences,
                            onSelectMode = viewModel::selectMode,
                            onCustomPromptChange = viewModel::updateCustomPrompt,
                            onCaptureBitmap = viewModel::analyzeCapturedBitmap,
                            onPickImageUri = viewModel::analyzePickedImageUri,
                            onRetryAnalysis = viewModel::retryCurrentAnalysis,
                            onClearSession = viewModel::clearScannerSession,
                            onSaveScanManually = viewModel::saveCurrentScanManually,
                            onSendFollowUp = viewModel::sendScannerFollowUp,
                            onToggleReticleGrid = viewModel::setShowReticleGrid,
                            onToggleAutoSave = viewModel::setAutoSaveVault,
                            onShowMessage = showMessage
                        )
                    }

                    // 17. File Upload
                    composable(VisionMenu.FILE_UPLOAD.id) {
                        FileUploadScreen(
                            uploadState = uploadState,
                            liveState = liveState,
                            preferences = preferences,
                            onBack = { navController.popBackStack() },
                            onUploadSelected = viewModel::handleUploadedFile
                        )
                    }

                    // 18. Old Files & Evidence Gallery
                    composable(VisionMenu.EVIDENCE_GALLERY.id) {
                        EvidenceGalleryScreen(
                            evidenceList = allEvidence,
                            serviceStatus = liveState.serviceStatus,
                            onBack = { navController.popBackStack() },
                            onRenameEvidence = viewModel::renameEvidence,
                            onUpdateEvidenceNotes = viewModel::updateEvidenceNotes,
                            onDeleteEvidence = viewModel::deleteEvidence,
                            onOpenVault = { navController.navigate(ROUTE_VAULT) },
                            onShowMessage = showMessage
                        )
                    }

                    // 19. Reports & History
                    composable(VisionMenu.REPORTS_HISTORY.id) {
                        ReportsHistoryScreen(
                            reports = allReports,
                            serviceStatus = liveState.serviceStatus,
                            onBack = { navController.popBackStack() },
                            onDeleteReport = viewModel::deleteReport,
                            onShowMessage = showMessage
                        )
                    }

                    // 20. Processing Center
                    composable(VisionMenu.PROCESSING_CENTER.id) {
                        ProcessingCenterScreen(
                            processingState = processingState,
                            serviceStatus = liveState.serviceStatus,
                            onBack = { navController.popBackStack() },
                            onRetryTask = viewModel::retryProcessingTask,
                            onClearCompleted = viewModel::clearCompletedTasks
                        )
                    }

                    // 21. Settings
                    composable(VisionMenu.SETTINGS.id) {
                        SettingsScreen(
                            preferences = preferences,
                            serviceStatus = liveState.serviceStatus,
                            offlineCapabilities = liveState.offlineCapabilities,
                            onBack = { navController.popBackStack() },
                            onToggleCameraPreview = viewModel::setCameraPreviewEnabled,
                            onToggleFrontCamera = viewModel::setPreferFrontCamera,
                            onSetResolution = viewModel::setCameraResolutionLabel,
                            onToggleReticleGrid = viewModel::setShowReticleGrid,
                            onToggleOverlay = viewModel::setShowDetectionOverlay,
                            onConfidenceThresholdChange = viewModel::setConfidenceThreshold,
                            onFrameIntervalChange = viewModel::setFrameIntervalMs,
                            onResponseDetailChange = viewModel::setResponseDetail,
                            onSelectAiMode = viewModel::setAiProcessingMode,
                            onToggleOnlineMatching = viewModel::setEnableOnlineImageMatching,
                            onToggleSaveOriginal = viewModel::setSaveOriginalEvidence,
                            onToggleSaveAnnotated = viewModel::setSaveAnnotatedOverlay,
                            onToggleSaveReports = viewModel::setSaveReportsAutomatically,
                            onToggleCloudConsent = viewModel::setCloudDataConsent,
                            onToggleFaceConsent = viewModel::setFaceRecognitionConsent,
                            onToggleRoadMajorOnly = viewModel::setRoadTripMajorOnly,
                            onToggleAutoGovComplaint = viewModel::setAutoGovernmentComplaint,
                            onUpdateVerifiedApiUrl = viewModel::setVerifiedComplaintApiUrl,
                            onExportBackupJson = {
                                viewModel.exportDatabaseBackupJson { uri ->
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/json"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(share, "Export Local Database Backup JSON"))
                                }
                            },
                            onSetThemeMode = viewModel::setThemeMode,
                            onToggleNotifications = viewModel::setNotificationsEnabled
                        )
                    }

                    // Legacy Vault & Lab preserved for full compatibility
                    composable(ROUTE_VAULT) {
                        VaultScreen(
                            scans = filteredVaultScans,
                            totalCount = allScans.size,
                            searchQuery = vaultQuery,
                            selectedFilterMode = vaultFilterMode,
                            onSearchQueryChange = viewModel::updateVaultQuery,
                            onSelectFilterMode = viewModel::updateVaultModeFilter,
                            onOpenScan = { scanId -> navController.navigate("$ROUTE_SCAN_DETAIL/$scanId") },
                            onToggleStar = viewModel::toggleStarred,
                            onNavigateToScanner = { navController.navigate(VisionMenu.IMAGE_ANALYSIS.id) }
                        )
                    }

                    composable(ROUTE_LAB) {
                        LabScreen(
                            compareState = compareState,
                            onPickCompareImage = viewModel::setCompareImageUri,
                            onComparePromptChange = viewModel::updateComparePrompt,
                            onRunComparison = viewModel::runImageComparison,
                            onClearComparison = viewModel::clearCompare,
                            onSelectPreset = { preset ->
                                viewModel.applyPreset(preset)
                                navController.navigate(VisionMenu.IMAGE_ANALYSIS.id)
                            },
                            onShowMessage = showMessage
                        )
                    }

                    composable(
                        route = "$ROUTE_SCAN_DETAIL/{scanId}",
                        arguments = listOf(navArgument("scanId") { type = NavType.LongType })
                    ) { entry ->
                        val scanId = entry.arguments?.getLong("scanId") ?: -1L
                        val record by viewModel.observeScan(scanId).collectAsStateWithLifecycle(initialValue = null)
                        val chatState = detailChats[scanId] ?: DetailChatState()

                        ScanDetailScreen(
                            record = record,
                            chatState = chatState,
                            onBack = { navController.popBackStack() },
                            onToggleStar = viewModel::toggleStarred,
                            onDelete = viewModel::deleteScan,
                            onSendFollowUp = viewModel::sendDetailFollowUp,
                            onShowMessage = showMessage
                        )
                    }
                }
            }
        }

        // Global Object Inspection Bottom Sheet when user taps any live box or detection row
        liveState.selectedObject?.let { selected ->
            ObjectDetailsSheet(
                detectedObject = selected,
                cropBitmap = liveState.selectedObjectCrop,
                plantDetail = liveState.selectedPlantDetail,
                onlineMatches = liveState.selectedOnlineMatches,
                isLoadingPlant = liveState.isLoadingPlantDetail,
                isLoadingMatches = liveState.isLoadingMatches,
                onSaveEvidence = {
                    viewModel.saveSelectedObjectAsEvidence()
                    showMessage("Object evidence saved to Evidence Gallery.")
                },
                onRunOnlineMatch = viewModel::runManualMatchForSelectedObject,
                onDismiss = viewModel::dismissSelectedObject
            )
        }
    }
}

@Composable
private fun DestinationIcon(
    dest: TopLevelDestination,
    selected: Boolean,
    badgeCount: Int
) {
    val icon = if (selected) dest.selectedIcon else dest.unselectedIcon
    if (dest.route == VisionMenu.EVIDENCE_GALLERY.id && badgeCount > 0) {
        BadgedBox(
            badge = {
                Badge {
                    Text(if (badgeCount > 99) "99+" else badgeCount.toString())
                }
            }
        ) {
            Icon(imageVector = icon, contentDescription = stringResource(dest.labelRes))
        }
    } else {
        Icon(imageVector = icon, contentDescription = stringResource(dest.labelRes))
    }
}
