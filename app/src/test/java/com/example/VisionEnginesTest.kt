package com.example

import com.example.engine.CountingEngine
import com.example.engine.ObjectTrackingEngine
import com.example.engine.SpeedDistanceAnalyzer
import com.example.model.BoundingBox
import com.example.model.CalibrationProfile
import com.example.model.CountingZoneMode
import com.example.model.ObjectCategory
import com.example.model.RawDetection
import com.example.model.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionEnginesTest {

    @Test
    fun `object category parser separates plants vehicles and unknown`() {
        assertEquals(ObjectCategory.TREE, ObjectCategory.fromLabel("Tree", "Oak Tree"))
        assertEquals(ObjectCategory.FLOWER, ObjectCategory.fromLabel("Nature", "Red Rose Flower"))
        assertEquals(ObjectCategory.GRASS, ObjectCategory.fromLabel("Vegetation", "Lawn Grass"))
        assertEquals(ObjectCategory.CAR, ObjectCategory.fromLabel("Vehicle", "Sedan Car"))
        assertEquals(ObjectCategory.PERSON, ObjectCategory.fromLabel("Human", "Pedestrian"))
        assertEquals(ObjectCategory.UNKNOWN, ObjectCategory.fromLabel("Unknown", "Unclear object"))
    }

    @Test
    fun `bounding box iou and scene position label work accurately`() {
        val centerBox = BoundingBox(0.4f, 0.4f, 0.6f, 0.6f)
        assertEquals("Center", centerBox.positionLabel())
        assertEquals(1.0f, centerBox.iou(centerBox), 0.001f)

        val upperLeft = BoundingBox(0.05f, 0.05f, 0.25f, 0.25f)
        assertEquals("Upper-Left", upperLeft.positionLabel())
        assertEquals(0.0f, centerBox.iou(upperLeft), 0.001f)
    }

    @Test
    fun `tracking engine keeps stable tracking id across consecutive frames`() {
        val tracker = ObjectTrackingEngine()
        val analyzer = SpeedDistanceAnalyzer()
        val cal = CalibrationProfile(isCalibrated = false)

        val frame1 = listOf(
            RawDetection(
                label = "Oak Tree",
                category = ObjectCategory.TREE,
                confidence = 0.88f,
                box = BoundingBox(0.10f, 0.10f, 0.60f, 0.40f)
            ),
            RawDetection(
                label = "Pine Tree",
                category = ObjectCategory.TREE,
                confidence = 0.85f,
                box = BoundingBox(0.12f, 0.55f, 0.62f, 0.85f)
            )
        )
        val tracked1 = tracker.updateTracks(frame1, timestampMs = 1000L, calibration = cal, speedDistanceAnalyzer = analyzer)
        assertEquals(2, tracked1.size)
        val firstTreeId = tracked1[0].trackingId
        val secondTreeId = tracked1[1].trackingId
        assertTrue(firstTreeId != secondTreeId)

        val frame2 = listOf(
            RawDetection(
                label = "Oak Tree",
                category = ObjectCategory.TREE,
                confidence = 0.90f,
                box = BoundingBox(0.11f, 0.11f, 0.61f, 0.41f)
            )
        )
        val tracked2 = tracker.updateTracks(frame2, timestampMs = 4000L, calibration = cal, speedDistanceAnalyzer = analyzer)
        assertEquals(1, tracked2.size)
        assertEquals(firstTreeId, tracked2[0].trackingId)
        assertEquals(2, tracked2[0].trajectory.size)
    }

    @Test
    fun `counting engine prevents duplicate counts when tracking same object across frames`() {
        val tracker = ObjectTrackingEngine()
        val analyzer = SpeedDistanceAnalyzer()
        val cal = CalibrationProfile(isCalibrated = false)
        val counter = CountingEngine()

        val rawPerson = RawDetection(
            label = "Person",
            category = ObjectCategory.PERSON,
            confidence = 0.92f,
            box = BoundingBox(0.25f, 0.30f, 0.75f, 0.50f),
            visualPresentation = "Male Presentation Estimate"
        )

        val tracked1 = tracker.updateTracks(listOf(rawPerson), 1000L, cal, analyzer)
        val snap1 = counter.processDetections(tracked1, 1000L)
        assertEquals(1, snap1.countsByCategory[ObjectCategory.PERSON])
        assertEquals(1, snap1.uniqueTracksCounted)

        val shiftedPerson = rawPerson.copy(box = BoundingBox(0.26f, 0.32f, 0.76f, 0.52f))
        val tracked2 = tracker.updateTracks(listOf(shiftedPerson), 4000L, cal, analyzer)
        val snap2 = counter.processDetections(tracked2, 4000L)
        assertEquals(1, snap2.countsByCategory[ObjectCategory.PERSON])
        assertEquals(1, snap2.uniqueTracksCounted)

        counter.setPersonPresentationEstimate(true)
        val newPerson = RawDetection(
            label = "Person",
            category = ObjectCategory.PERSON,
            confidence = 0.91f,
            box = BoundingBox(0.20f, 0.70f, 0.70f, 0.90f),
            visualPresentation = "Female Presentation Estimate"
        )
        val tracked3 = tracker.updateTracks(listOf(shiftedPerson, newPerson), 7000L, cal, analyzer)
        val snap3 = counter.processDetections(tracked3, 7000L)
        assertEquals(2, snap3.countsByCategory[ObjectCategory.PERSON])
        assertEquals(2, snap3.personStats.totalCount)

        val reset = counter.reset()
        assertEquals(0, reset.uniqueTracksCounted)
        assertTrue(reset.selectedCategories.contains(ObjectCategory.PERSON))

        val cleared = counter.clearSession()
        assertFalse(cleared.isCountingActive)
        assertEquals(0, cleared.uniqueTracksCounted)
    }

    @Test
    fun `counting engine respects center zone virtual line and pause`() {
        val tracker = ObjectTrackingEngine()
        val analyzer = SpeedDistanceAnalyzer()
        val cal = CalibrationProfile(isCalibrated = false)
        val counter = CountingEngine()
        counter.setZoneMode(CountingZoneMode.CENTER_ZONE)

        val edgeCar = RawDetection("Car", ObjectCategory.CAR, 0.9f, BoundingBox(0.02f, 0.02f, 0.18f, 0.18f))
        val trackedEdge = tracker.updateTracks(listOf(edgeCar), 1000L, cal, analyzer)
        val snapEdge = counter.processDetections(trackedEdge, 1000L)
        assertEquals(0, snapEdge.countsByCategory[ObjectCategory.CAR] ?: 0)

        val centerCar = RawDetection("Car", ObjectCategory.CAR, 0.9f, BoundingBox(0.35f, 0.35f, 0.60f, 0.60f))
        val trackedCenter = tracker.updateTracks(listOf(edgeCar, centerCar), 4000L, cal, analyzer)
        val snapCenter = counter.processDetections(trackedCenter, 4000L)
        assertEquals(1, snapCenter.countsByCategory[ObjectCategory.CAR])

        counter.pause()
        val secondCenter = RawDetection("Car", ObjectCategory.CAR, 0.9f, BoundingBox(0.40f, 0.40f, 0.65f, 0.65f))
        val trackedPaused = tracker.updateTracks(listOf(secondCenter), 7000L, cal, analyzer)
        val snapPaused = counter.processDetections(trackedPaused, 7000L)
        assertEquals(1, snapPaused.countsByCategory[ObjectCategory.CAR])

        counter.resume()
        counter.setZoneMode(CountingZoneMode.VIRTUAL_LINE)
        val crossingCar = RawDetection("Car", ObjectCategory.CAR, 0.9f, BoundingBox(0.40f, 0.10f, 0.60f, 0.30f))
        val trackedLine = tracker.updateTracks(listOf(crossingCar), 9000L, cal, analyzer)
        val snapLine = counter.processDetections(trackedLine, 9000L)
        assertEquals(2, snapLine.countsByCategory[ObjectCategory.CAR])
    }

    @Test
    fun `speed distance analyzer separates uncalibrated relative bands from calibrated estimates`() {
        val analyzer = SpeedDistanceAnalyzer()
        val box = BoundingBox(0.3f, 0.3f, 0.6f, 0.6f)
        val trajectory = listOf(
            TrackPoint(0.40f, 0.45f, 1000L),
            TrackPoint(0.50f, 0.45f, 2000L)
        )

        val uncalibrated = analyzer.analyzeTrack(box, ObjectCategory.CAR, trajectory, CalibrationProfile(isCalibrated = false))
        assertFalse(uncalibrated.isCalibrated)
        assertNull(uncalibrated.distanceMeters)
        assertNull(uncalibrated.speedMps)
        assertTrue(uncalibrated.distanceBand.isNotBlank())

        val calibrated = analyzer.analyzeTrack(
            box,
            ObjectCategory.CAR,
            trajectory,
            CalibrationProfile(isCalibrated = true, referenceHeightMeters = 1.5f, focalFactor = 1.15f)
        )
        assertTrue(calibrated.isCalibrated)
        assertNotNull(calibrated.distanceMeters)
        assertNotNull(calibrated.speedMps)
        assertTrue((calibrated.distanceMeters ?: 0f) > 0f)
    }
}
