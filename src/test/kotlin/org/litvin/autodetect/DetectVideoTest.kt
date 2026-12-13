package org.litvin.autodetect

import org.litvin.points.PointV1
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A197 item 29: the video of a run of several files, the offsets, the identity, and the split at a file boundary. */
class DetectVideoTest {
    @Test
    fun `the no-sound warning of a file shows in the app language, other warnings as they are`() {
        assertEquals(
            "There is no sound in b.mp4. The detection in this file can be less exact.\n• The court is not plausible.",
            org.litvin.ui.tabs.points.detect.DetectTexts.warnings(listOf("no sound in b.mp4", "The court is not plausible.")).let { it!!.removePrefix("• ") },
        )
    }

    @Test
    fun `the offsets are the sums of the durations before each file`() {
        val video = DetectVideo.ofFiles(listOf(File("a.mp4") to 300_500L, File("b.mp4") to 200_000L, File("c.mp4") to 99_000L))
        assertEquals(listOf(0L, 300_500L, 500_500L), video.parts.map { it.offsetMs })
        assertEquals(599.5, video.seconds)
        assertTrue(video.isJoined)
        assertNull(video.single)
        assertEquals(File("x.mp4"), DetectVideo.of(File("x.mp4")).single)
    }

    @Test
    fun `the identity of several files depends on the files and their order, and one file keeps its old work name`() {
        val dir = Files.createTempDirectory("detect-video").toFile()
        try {
            val a = File(dir, "a.mp4").apply { writeBytes(ByteArray(3000) { 1 }) }
            val b = File(dir, "b.mp4").apply { writeBytes(ByteArray(3000) { 2 }) }
            val ab = DetectVideo.ofFiles(listOf(a to 1000L, b to 1000L))
            val ba = DetectVideo.ofFiles(listOf(b to 1000L, a to 1000L))
            assertNotEquals(ab.identity(), ba.identity())
            assertEquals(ab.identity(), DetectVideo.ofFiles(listOf(a to 5L, b to 7L)).identity())
            assertEquals(VideoIdentity.workName(dir, a), VideoIdentity.workName(dir, DetectVideo.of(a)))
            // The import check: a result of the same files imports; of other files it does not
            assertNull(DetectImport.checkVideo(DetectResult(videoId = ab.identity(), video = a.path), ab))
            assertNotNull(DetectImport.checkVideo(DetectResult(videoId = ba.identity(), video = b.path), ab))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `a rally across a file boundary becomes two points, a short piece goes, and the padding stays in its file`() {
        val parts = listOf(ResultPart("a.mp4", 0L, 100_000L), ResultPart("b.mp4", 100_000L, 100_000L))
        val split = DetectImport.splitAtParts(
            listOf(DetectedRally(90.0, 110.0), DetectedRally(99.5, 105.0), DetectedRally(120.0, 130.0)), parts,
        )
        assertEquals(listOf(90.0 to 100.0, 100.0 to 110.0, 100.0 to 105.0, 120.0 to 130.0), split.map { it.start to it.end })
        val result = DetectResult(
            videoSeconds = 200,
            settings = mapOf("level" to "basic", "mode" to "rough"),
            rallies = listOf(DetectedRally(95.0, 98.0), DetectedRally(101.0, 104.0)),
            parts = parts,
        )
        val plan = DetectImport.plan(result, emptyList<PointV1>(), advanced = false, settings = DetectSettings(padBeforeMs = 2_000, padAfterMs = 2_000))
        assertEquals(listOf(93_000 to 99_500, 100_000 to 106_000), plan.points.map { it.startMs to it.endMs })
        // With no parts (one file) the padding meets in the middle of the gap, as before
        val one = DetectImport.plan(result.copy(parts = emptyList()), emptyList<PointV1>(), advanced = false, settings = DetectSettings(padBeforeMs = 2_000, padAfterMs = 2_000))
        assertEquals(listOf(93_000 to 99_500, 99_500 to 106_000), one.points.map { it.startMs to it.endMs })
    }

    @Test
    fun `the 10 ms grid does not move a point out of its file`() {
        // The m1015 check: the second file starts at 200981 ms, and a row starts there. 200981 rounds to 200980.
        val result = DetectResult(
            videoSeconds = 600,
            settings = mapOf("level" to "basic", "mode" to "rough"),
            rallies = listOf(DetectedRally(190.0, 200.976), DetectedRally(200.981, 212.981)),
            parts = listOf(ResultPart("a.mp4", 0L, 200_981L), ResultPart("b.mp4", 200_981L, 399_019L)),
        )
        val plan = DetectImport.plan(result, emptyList<PointV1>(), advanced = false, settings = DetectSettings())
        assertEquals(listOf(190_000 to 200_980, 200_990 to 212_980), plan.points.map { it.startMs to it.endMs })
    }
}
