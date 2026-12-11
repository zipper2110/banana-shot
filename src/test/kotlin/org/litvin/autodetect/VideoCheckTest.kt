package org.litvin.autodetect

import org.junit.jupiter.api.Test
import org.litvin.ui.tabs.points.detect.VideoCheckFixtures
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VideoCheckTest {
    @Test
    fun `the result of the contract gives the score and the problems of each level`() {
        val result = VideoCheckFixtures.poorMedium()
        assertEquals("medium", result.key)
        assertEquals("poor", result.scoreFor("medium"))
        assertEquals("poor", result.scoreFor("basic-rough"))
        // Medium: the side view (bad) first, then the low camera (warn). The ball is not checked.
        assertEquals(listOf("view", "camera-height"), result.problems("medium").map { it.id })
        assertEquals(listOf("ball"), result.unsure("medium").map { it.id })
        // Basic Rough: the side view is bad for each level; the camera height and the ball do not count.
        assertEquals(listOf("view"), result.problems("basic-rough").map { it.id })
        assertEquals(emptyList(), result.unsure("basic-rough").map { it.id })
        assertEquals("side", result.checks.first { it.id == "view" }.value)
        assertEquals(1.6, result.checks.first { it.id == "camera-height" }.value)
        assertNull(result.checks.first { it.id == "ball" }.value)
    }

    @Test
    fun `a status by level changes the problems of each level`() {
        val result = VideoCheckFixtures.soSoMedium()
        assertEquals(listOf("fps", "camera-height"), result.problems("medium").map { it.id })
        assertEquals(emptyList(), result.problems("basic-precise").map { it.id })
        assertEquals(listOf("fps"), result.unsure("basic-precise").map { it.id })            // 30 fps: no evidence for Basic Precise
        assertEquals("good", result.scoreFor("basic-precise"))
    }

    @Test
    fun `a court that is not found is bad for Medium, unsure for Basic Precise, and no problem for Basic Rough (S5)`() {
        val node = DetectJson.mapper.readTree(
            """{"kind": "bananashot-video-check", "version": 1, "level": "medium", "score": "poor",
               "checks": [{"id": "court", "status": "bad", "tipId": "court-not-found",
                           "levels": ["basic-precise", "medium", "advanced"], "statusByLevel": {"basic-precise": "unsure"}}]}""",
        )
        val result = VideoCheckResult.parse(node)!!
        assertEquals(listOf("court"), result.problems("medium").map { it.id })
        assertEquals(listOf("court"), result.problems("advanced").map { it.id })
        assertEquals(emptyList(), result.problems("basic-precise").map { it.id })
        assertEquals(listOf("court"), result.unsure("basic-precise").map { it.id })
        assertEquals(emptyList(), result.problems("basic-rough").map { it.id })
        assertEquals(emptyList(), result.unsure("basic-rough").map { it.id })
    }

    @Test
    fun `a result with an error gives no result`() {
        val node = DetectJson.mapper.readTree("""{"kind": "bananashot-video-check", "version": 1, "checks": [], "error": "cannot read the video"}""")
        assertNull(VideoCheckResult.parse(node))
    }

    @Test
    fun `the level key and the progress lines follow the contract`() {
        assertEquals("basic-rough", VideoCheckResult.keyOf(DetectSettings(level = DetectLevel.BASIC, mode = DetectMode.ROUGH)))
        assertEquals("basic-precise", VideoCheckResult.keyOf(DetectSettings(level = DetectLevel.BASIC, mode = DetectMode.PRECISE)))
        assertEquals("medium", VideoCheckResult.keyOf(DetectSettings(level = DetectLevel.MEDIUM, mode = DetectMode.ROUGH)))
        assertEquals("advanced", VideoCheckResult.keyOf(DetectSettings(level = DetectLevel.ADVANCED)))
        assertEquals(3 to 12, VideoCheck.progressOf("""@check {"step": "court", "done": 3, "of": 12}"""))
        assertNull(VideoCheck.progressOf("""@check-end {"out": "x.json"}"""))
        assertNull(VideoCheck.progressOf("loading the model"))
    }
}
