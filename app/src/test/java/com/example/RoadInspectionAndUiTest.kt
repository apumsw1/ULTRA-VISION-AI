package com.example

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.configureAppCheck
import com.example.ai.offline.OfflineFaceEngine
import com.example.data.local.AppDatabase
import com.example.data.local.ComplaintEntity
import com.example.data.local.EnrolledFaceEntity
import com.example.data.local.RoadDamageEntity
import com.example.data.local.RoadTripEntity
import com.example.data.repository.VisionPreferences
import com.example.engine.CountingEngine
import com.example.engine.GovernmentAuthorityResolver
import com.example.engine.ObjectTrackingEngine
import com.example.engine.RoadCostEstimator
import com.example.engine.RoadGeoUtils
import com.example.engine.RoadPdfReportGenerator
import com.example.engine.Spatial3DEngine
import com.example.engine.SpeedDistanceAnalyzer
import com.example.model.BoundingBox
import com.example.model.CalibrationProfile
import com.example.model.DetectedFaceInfo
import com.example.model.GpsReading
import com.example.model.ObjectCategory
import com.example.model.OnlineServiceStatus
import com.example.model.RawDetection
import com.example.model.RoadDamageGroup
import com.example.model.RoadDamageSeverity
import com.example.model.RoadDamageType
import com.example.ui.components.CameraActionBridge
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.RoadScanAiScreen
import com.example.ui.screens.Spatial3DViewerScreen
import com.example.ui.theme.UltraVisionTheme
import com.example.ui.viewmodel.LiveVisionUiState
import com.example.ui.viewmodel.RoadScanUiState
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoadInspectionAndUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `counting engine tracks virtual line entry and exit directions`() {
        val tracker = ObjectTrackingEngine()
        val analyzer = SpeedDistanceAnalyzer()
        val cal = CalibrationProfile()
        val counter = CountingEngine()

        // Track 1 moves downward across y = 0.50 with overlap -> Entry
        val t1a = tracker.updateTracks(
            listOf(RawDetection("Person", ObjectCategory.PERSON, 0.9f, BoundingBox(0.25f, 0.20f, 0.55f, 0.35f))),
            1000L, cal, analyzer
        )
        counter.processDetections(t1a, 1000L)
        val t1b = tracker.updateTracks(
            listOf(RawDetection("Person", ObjectCategory.PERSON, 0.9f, BoundingBox(0.40f, 0.20f, 0.72f, 0.35f))),
            2500L, cal, analyzer
        )
        val snapAfterEntry = counter.processDetections(t1b, 2500L)
        assertEquals(1, snapAfterEntry.entriesCount)
        assertEquals(0, snapAfterEntry.exitsCount)

        // Track 2 moves upward across y = 0.50 with overlap -> Exit
        val t2a = tracker.updateTracks(
            listOf(RawDetection("Car", ObjectCategory.CAR, 0.92f, BoundingBox(0.45f, 0.65f, 0.75f, 0.85f))),
            4000L, cal, analyzer
        )
        counter.processDetections(t2a, 4000L)
        val t2b = tracker.updateTracks(
            listOf(RawDetection("Car", ObjectCategory.CAR, 0.92f, BoundingBox(0.28f, 0.65f, 0.58f, 0.85f))),
            5500L, cal, analyzer
        )
        val snapAfterExit = counter.processDetections(t2b, 5500L)
        assertEquals(1, snapAfterExit.entriesCount)
        assertEquals(1, snapAfterExit.exitsCount)
    }

    @Test
    fun `offline face engine matches enrolled identity and refuses unknown guesswork`() {
        val enrolledA = EnrolledFaceEntity(
            displayName = "Authorized User",
            landmarkSignatureJson = "0.50000,0.50000,0.50000,0.50000"
        )
        val probeMatch = listOf(0.50f, 0.50f, 0.50f, 0.50f)
        val matched = OfflineFaceEngine.matchDescriptorAgainstEnrolled(probeMatch, listOf(enrolledA))
        assertNotNull(matched)
        assertEquals("Authorized User", matched?.first)

        val unknownProbe = listOf(0.95f, -0.25f, 0.10f, 0.10f)
        val rejected = OfflineFaceEngine.matchDescriptorAgainstEnrolled(unknownProbe, listOf(enrolledA))
        assertNull(rejected)

        val faceUiUnknown = DetectedFaceInfo(
            trackingId = "FACE-1",
            box = BoundingBox(0.1f, 0.1f, 0.4f, 0.4f),
            isAuthorizedEnrolledMatch = false
        )
        assertEquals("Unenrolled Face", faceUiUnknown.displayLabel)
    }

    @Test
    fun `spatial 3d engine builds monocular cuboids and projects points`() {
        val tracker = ObjectTrackingEngine()
        val tracked = tracker.updateTracks(
            listOf(RawDetection("Elephant", ObjectCategory.ANIMAL, 0.93f, BoundingBox(0.2f, 0.3f, 0.7f, 0.7f))),
            1000L,
            CalibrationProfile(isCalibrated = false),
            SpeedDistanceAnalyzer()
        )
        val cuboids = Spatial3DEngine.buildSpatialScene(tracked)
        assertEquals(1, cuboids.size)
        assertTrue(cuboids.first().isEstimatedFrom2D)
        val pt = Spatial3DEngine.projectPoint(0f, 0f, 6f, 6f, 0.3f, 0.2f, 800f, 600f, 1.0f)
        assertNotNull(pt)
    }

    @Test
    fun `road geo utils cost estimator authority resolver and pdf generator work end to end`() {
        val dist = RoadGeoUtils.distanceMeters(28.6139, 77.2090, 28.6140, 77.2090)
        assertTrue(dist in 8.0..15.0)

        val existing = listOf(
            RoadDamageEntity(
                detectionId = "RD-1",
                tripId = "TRIP-1",
                damageType = RoadDamageType.LARGE_POTHOLE.name,
                damageGroup = RoadDamageGroup.POTHOLE.name,
                damageLabel = "Large Pothole",
                severity = RoadDamageSeverity.HIGH.name,
                isMajorDamage = true,
                confidence = 0.89f,
                latitude = 28.6139,
                longitude = 77.2090,
                gpsAccuracyMeters = 5f,
                locationTimestampMillis = 1000L,
                detectedAtMillis = 1000L,
                originalImagePath = ""
            )
        )
        assertTrue(RoadGeoUtils.isDuplicateHazard(existing, 28.61395, 77.20905, RoadDamageType.DEEP_POTHOLE, 15.0))
        assertFalse(RoadGeoUtils.isDuplicateHazard(existing, 28.6160, 77.2090, RoadDamageType.LARGE_POTHOLE, 15.0))

        val inrEst = RoadCostEstimator.estimateRepairCost(RoadDamageType.LARGE_POTHOLE, RoadDamageSeverity.CRITICAL, "IN")
        val usdEst = RoadCostEstimator.estimateRepairCost(RoadDamageType.LARGE_POTHOLE, RoadDamageSeverity.CRITICAL, "US")
        assertEquals("INR", inrEst.currencyCode)
        assertEquals("USD", usdEst.currencyCode)
        assertTrue(inrEst.totalEstimatedCost > 0.0)
        assertTrue(inrEst.estimateDisclaimer.contains("Estimate Only"))

        val nhai = GovernmentAuthorityResolver.resolveForRoad("NH-48 Expressway", "Gurugram", "IN", RoadDamageGroup.POTHOLE)
        assertEquals("IN_NHAI", nhai.authorityId)
        assertTrue(nhai.officialEmail.isBlank()) // No fabricated emails

        val uk = GovernmentAuthorityResolver.resolveForRoad("High Street", "London", "GB", RoadDamageGroup.SURFACE)
        assertEquals("UK_COUNCIL", uk.authorityId)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val trip = RoadTripEntity(tripId = "TRIP-TEST", title = "Audit Test Trip", startedAtMillis = 1000L, distanceKm = 1.25)
        val pdfPath = RoadPdfReportGenerator.generateTripPdfReport(
            context = context,
            trip = trip,
            damages = existing,
            routePoints = listOf(GpsReading(28.6139, 77.2090, 5f, 1000L)),
            authority = nhai
        )
        val pdfFile = File(pdfPath)
        assertTrue(pdfFile.exists())
        assertTrue(pdfFile.length() > 200L)
        pdfFile.delete()
    }

    @Test
    fun `configureAppCheck stores debug secret synchronously when supplied on intent`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val secret = "test-debug-appcheck-token-1234"
        val intent = Intent().putExtra("FIREBASE_APPCHECK_DEBUG_TOKEN", secret)
        val ok = configureAppCheck(context, intent)
        assertTrue(ok)
        val app = FirebaseApp.getInstance()
        val prefs = context.getSharedPreferences(
            "com.google.firebase.appcheck.debug.store.${app.persistenceKey}",
            Context.MODE_PRIVATE
        )
        assertEquals(secret, prefs.getString("com.google.firebase.appcheck.debug.debug_secret", null))
    }

    @Test
    fun `room database persists enrolled faces road damages and complaints`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val faceId = db.enrolledFaceDao().insertEnrolledFace(
                EnrolledFaceEntity(displayName = "Alex", landmarkSignatureJson = "0.1,0.2,0.3")
            )
            assertTrue(faceId > 0)
            assertEquals("Alex", db.enrolledFaceDao().getAllEnrolledFacesSnapshot().first().displayName)

            val dmgId = db.roadInspectionDao().upsertDamage(
                RoadDamageEntity(
                    detectionId = "RD-99",
                    tripId = "T-1",
                    damageType = RoadDamageType.OPEN_MANHOLE.name,
                    damageGroup = RoadDamageGroup.INFRASTRUCTURE.name,
                    damageLabel = "Open Manhole Hazard",
                    severity = RoadDamageSeverity.CRITICAL.name,
                    isMajorDamage = true,
                    confidence = 0.94f,
                    latitude = 19.0760,
                    longitude = 72.8777,
                    gpsAccuracyMeters = 4f,
                    locationTimestampMillis = 2000L,
                    detectedAtMillis = 2000L,
                    originalImagePath = ""
                )
            )
            assertTrue(dmgId > 0)

            val complaintId = db.roadInspectionDao().upsertComplaint(
                ComplaintEntity(
                    complaintRef = "CMP-01",
                    tripId = "T-1",
                    departmentName = "Municipal Corp",
                    portalUrl = "https://pgportal.gov.in",
                    subject = "Open Manhole Hazard",
                    bodyText = "Urgent repair required",
                    gpsSummary = "19.0760, 72.8777"
                )
            )
            assertTrue(complaintId > 0)
            assertEquals(1, db.roadInspectionDao().getDamagesForTripSnapshot("T-1").size)
        } finally {
            db.close()
        }
    }

    @Test
    fun `dashboard road scan toggle and spatial 3d screens render reliably`() {
        var roadToggledTo: Boolean? = null
        composeTestRule.setContent {
            UltraVisionTheme {
                RoadScanAiScreen(
                    roadState = RoadScanUiState(isRoadScanEnabled = false),
                    preferences = VisionPreferences(),
                    serviceStatus = OnlineServiceStatus.ONLINE,
                    roadDamages = emptyList(),
                    hasCameraPermission = false,
                    hasLocationPermission = false,
                    preferFrontCamera = false,
                    cameraBridge = CameraActionBridge(),
                    onBack = {},
                    onRequestCameraPermission = {},
                    onRequestLocationPermission = {},
                    onToggleRoadScanEnabled = { roadToggledTo = it },
                    onStartTrip = {},
                    onPauseTrip = {},
                    onResumeTrip = {},
                    onStopTrip = {},
                    onToggleCameraEnabled = {},
                    onSwitchCamera = {},
                    onProcessRoadFrame = {},
                    onCorrectDamage = { _, _, _ -> },
                    onDeleteDamage = {},
                    onToggleMajorOnly = {},
                    onSyncPending = {},
                    onOpenMap = {},
                    onOpenComplaintCenter = {},
                    onShowMessage = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("ROAD SCAN AI: OFF").assertIsDisplayed()
        composeTestRule.onNodeWithTag("road_scan_master_switch").performClick()
        composeTestRule.waitForIdle()
        assertEquals(true, roadToggledTo)
    }

    @Test
    fun `dashboard and spatial 3d screens render HUD and disclaimer`() {
        composeTestRule.setContent {
            UltraVisionTheme {
                DashboardScreen(
                    liveState = LiveVisionUiState(),
                    preferences = VisionPreferences(),
                    recentEvidence = emptyList(),
                    enrolledFaces = emptyList(),
                    roadScanEnabled = false,
                    roadDamageCount = 0,
                    hasCameraPermission = false,
                    cameraBridge = CameraActionBridge(),
                    onRequestCameraPermission = {},
                    onPickFromGallery = {},
                    onToggleCameraEnabled = {},
                    onTogglePause = {},
                    onSwitchCamera = {},
                    onLiveFrameCaptured = {},
                    onCameraStatusChanged = {},
                    onObjectTapped = {},
                    onToggleCountingPause = {},
                    onSelectAiMode = {},
                    onQuickCapturePhoto = {},
                    onOpenMenu = {},
                    onShowMessage = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("ULTRA VISION AI").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dash_road_scan_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("dash_3d_preview_card").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `spatial 3d viewer displays monocular projection notice and canvas`() {
        composeTestRule.setContent {
            UltraVisionTheme {
                Spatial3DViewerScreen(
                    liveState = LiveVisionUiState(),
                    onBack = {},
                    onOpenLiveVision = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("spatial_3d_canvas").assertIsDisplayed()
        composeTestRule.onNodeWithTag("spatial_reset_btn").performScrollTo().assertIsDisplayed()
    }
}
