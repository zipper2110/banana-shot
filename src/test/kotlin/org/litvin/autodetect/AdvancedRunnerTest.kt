package org.litvin.autodetect

import java.io.File
import java.nio.file.Files
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Step 4 of the advanced detection plan (auto-detect): the parts of [AdvancedRunner] with no run. Made-up results only. */
class AdvancedRunnerTest {
    private val id = "abc123"
    private val model = "0123456789ab"

    private fun basicJson(
        range: List<Double>? = listOf(10.0, 3610.0),
        level: String = DetectLevel.BASIC.code,
        format: String = "singles",
        deep: Boolean = false,
        extra: Map<String, Any?> = emptyMap(),
    ): Map<String, Any?> = linkedMapOf<String, Any?>(
        "version" to DetectResult.CONTRACT_VERSION,
        "videoId" to id,
        "machine" to "app",
        "engine" to org.litvin.autodetect.rough.OnnxRoughRunner.ENGINE,
        "rallyModel" to org.litvin.autodetect.rough.OnnxRoughRunner.RALLY_MODEL,
        "model" to model,
        "settings" to mapOf("ballPass" to false, "level" to level, "format" to format),
        "range" to range,
    ) + (if (deep) mapOf("deepSearch" to mapOf("gaps" to 0)) else emptyMap()) + extra

    private val settings = DetectSettings(level = DetectLevel.ADVANCED, deepSearch = false)
    private val rangeMs = 10_000L..3_610_000L

    @Test
    fun `a Basic result of the same video, range, format and deep search is ready`() {
        assertTrue(AdvancedRunner.isReadyBasic(basicJson(), id, settings, rangeMs, model))
        // the runner writes whole seconds
        assertTrue(AdvancedRunner.isReadyBasic(basicJson(), id, settings, 10_400L..3_609_600L, model))
        assertTrue(AdvancedRunner.isReadyBasic(basicJson(range = null), id, settings, null, model))
        assertTrue(AdvancedRunner.isReadyBasic(basicJson(deep = true), id, settings.copy(deepSearch = true), rangeMs, model))
    }

    @Test
    fun `another video, range, format, deep search, level or a lab result is not ready`() {
        assertFalse(AdvancedRunner.isReadyBasic(basicJson(), "other", settings, rangeMs, model))
        assertFalse(AdvancedRunner.isReadyBasic(basicJson(), id, settings, 20_000L..3_610_000L, model))
        assertFalse(AdvancedRunner.isReadyBasic(basicJson(range = null), id, settings, rangeMs, model))
        assertFalse(AdvancedRunner.isReadyBasic(basicJson(format = "doubles"), id, settings, rangeMs, model))
        assertFalse(AdvancedRunner.isReadyBasic(basicJson(), id, settings.copy(deepSearch = true), rangeMs, model))
        assertFalse(AdvancedRunner.isReadyBasic(basicJson(level = DetectLevel.ADVANCED.code), id, settings, rangeMs, model))
        assertFalse(AdvancedRunner.isReadyBasic(basicJson(extra = mapOf("rowsFrom" to "x")), id, settings, rangeMs, model))
        assertFalse(AdvancedRunner.isReadyBasic(basicJson(extra = mapOf("machine" to "lab")), id, settings, rangeMs, model))
        assertFalse(AdvancedRunner.isReadyBasic(
            basicJson(extra = mapOf("warnings" to listOf("${AdvancedRunner.ADVANCED_FAILED_WARNING} no court"))), id, settings, rangeMs, model,
        ))
    }

    @Test
    fun `a result of an older detection is not ready - another model, engine, rally model or version, or a missing field`() {
        assertFalse(AdvancedRunner.isReadyBasic(basicJson(), id, settings, rangeMs, "another-model"))
        listOf("model", "engine", "rallyModel", "version").forEach { key ->
            assertFalse(AdvancedRunner.isReadyBasic(basicJson() - key, id, settings, rangeMs, model), "no $key")
        }
        assertFalse(AdvancedRunner.isReadyBasic(basicJson(extra = mapOf("engine" to "onnx-rough-0")), id, settings, rangeMs, model))
        assertFalse(AdvancedRunner.isReadyBasic(basicJson(extra = mapOf("rallyModel" to "old")), id, settings, rangeMs, model))
        assertFalse(AdvancedRunner.isReadyBasic(basicJson(extra = mapOf("version" to 1)), id, settings, rangeMs, model))
    }

    @Test
    fun `a failed advanced part keeps the Basic result as the newest result, with the warning`() {
        val root = Files.createTempDirectory("advanced-runner").toFile()
        try {
            val folder = File(root, DetectImport.FOLDER).apply { mkdirs() }
            val basic = File(folder, "result-20261229-100000.json")
            DetectJson.mapper.writeValue(basic, basicJson(extra = mapOf("warnings" to listOf("w1"), "rallies" to listOf(mapOf("start" to 1.0)))))
            val kept = AdvancedRunner.keepBasic(root, basic, "the script stopped")
            assertEquals(kept, DetectImport.latestResult(root))
            @Suppress("UNCHECKED_CAST")
            val json = DetectJson.mapper.readValue(kept, Map::class.java) as Map<String, Any?>
            assertEquals(listOf("w1", "${AdvancedRunner.ADVANCED_FAILED_WARNING} the script stopped"), json["warnings"])
            assertEquals(listOf(mapOf("start" to 1.0)), json["rallies"])
            // the Basic result does not change
            @Suppress("UNCHECKED_CAST")
            assertEquals(listOf("w1"), (DetectJson.mapper.readValue(basic, Map::class.java) as Map<String, Any?>)["warnings"])
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `the Basic settings of an Advanced choice are Basic Rough with no ball stages`() {
        val basic = with(AdvancedRunner) { DetectSettings(level = DetectLevel.ADVANCED).normalized().basic() }
        assertEquals(DetectLevel.BASIC, basic.level)
        assertEquals(DetectMode.ROUGH, basic.mode)
        assertFalse(basic.ballPass)
        val plain = DetectSettings(level = DetectLevel.BASIC).normalized()
        assertEquals(plain, with(AdvancedRunner) { plain.basic() })
    }

    @Test
    fun `no result file, no ready Basic result`() {
        val root = Files.createTempDirectory("advanced-runner").toFile()
        try {
            assertNull(AdvancedRunner.readyBasic(root, File(root, "v.mp4"), settings, rangeMs, model))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `a run of two parts shows one progress for both`() {
        val basicStages = DetectProgress.stages(DetectState.Running(File("p"), videoSeconds = 3600.0, ballPass = false, startedAtMs = 0L))
        val running = DetectState.Running(
            File("p"), stage = DetectStage.COURT, videoSeconds = 3600.0, ballPass = true, startedAtMs = 0L, stageStartedAtMs = 0L,
            outer = DetectState.Outer(before = basicStages, beforeSeconds = 1500.0, ownSeconds = 6180.0),
        )
        val p = DetectProgress.of(running, nowMs = 0L)
        assertEquals(basicStages.size + DetectProgress.stages(ballPass = true).size, p.steps)
        assertTrue(p.step > basicStages.size)
        assertTrue(p.totalPart >= 1500.0 / (1500.0 + 6180.0) - 0.01, "the Basic part counts as done: ${p.totalPart}")
        assertEquals(basicStages + DetectProgress.stages(ballPass = true), DetectProgress.stages(running))
    }

    @Test
    fun `the time of the Advanced part has a part for the full video and a part for the range (S5, 2026-12-30)`() {
        // Yana: a video of 6204 s. A range of 505 s: about 63 min; the match range of 5548 s: about 214 min
        assertEquals(63, (AdvancedRunner.scriptSeconds(6204.0, 505.0) / 60).roundToInt())
        assertEquals(214, (AdvancedRunner.scriptSeconds(6204.0, 5548.0) / 60).roundToInt())
        // A short range of a long video still reads the full video
        assertTrue(AdvancedRunner.scriptSeconds(6204.0, 60.0) > 6204 * 0.45)
    }
}
