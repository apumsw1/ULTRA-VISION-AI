package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.VisionAiRepository
import com.example.model.ObjectCategory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Ultra Vision", appName)
  }

  @Test
  fun `parseLiveSceneJson handles multiple trees flowers and low confidence unknowns`() {
    val json = """
        {
          "sceneType": "Garden",
          "sceneDescription": "A sunny garden with two trees, a flower bed, and grass.",
          "relationships": ["Rose flower in front of oak tree"],
          "warnings": [],
          "visibleText": "",
          "objects": [
            {"label": "Oak Tree", "category": "Tree", "confidence": 0.92, "ymin": 50, "xmin": 50, "ymax": 700, "xmax": 400},
            {"label": "Maple Tree", "category": "Tree", "confidence": 0.88, "ymin": 60, "xmin": 550, "ymax": 720, "xmax": 900},
            {"label": "Rose Flower", "category": "Flower", "confidence": 0.85, "ymin": 600, "xmin": 350, "ymax": 820, "xmax": 520},
            {"label": "", "category": "Unknown", "confidence": 0.40, "ymin": 800, "xmin": 100, "ymax": 950, "xmax": 250}
          ]
        }
    """.trimIndent()

    val payload = VisionAiRepository.parseLiveSceneJson(json, confidenceThreshold = 0.55f)
    assertEquals("Garden", payload.scene.sceneType)
    assertEquals(4, payload.detections.size)
    assertEquals(ObjectCategory.TREE, payload.detections[0].category)
    assertEquals(ObjectCategory.TREE, payload.detections[1].category)
    assertEquals(ObjectCategory.FLOWER, payload.detections[2].category)
    assertEquals("Unknown Object", payload.detections[3].label)
  }
}
