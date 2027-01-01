package org.litvin.export

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import org.litvin.ActiveQueueSnapshot
import org.litvin.ApplicationLayout
import org.litvin.CompletedRender
import org.litvin.ExportPresetsIO
import org.litvin.RenderJob
import org.litvin.RenderQueueManager
import org.litvin.RenderStatus
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A failed export in the real export queue with the real ffmpeg. It skips when ffmpeg is not on this computer. */
class FailedExportTest {
    @TempDir
    lateinit var dir: File

    private val layout = ApplicationLayout.current()
    private val seen = CopyOnWriteArrayList<String>()
    private val observer: (ActiveQueueSnapshot) -> Unit = { snapshot ->
        snapshot.current?.takeIf { it.status == RenderStatus.FAILED }?.let { seen += it.id }
    }

    @Test
    fun `after an error of a hardware encoder the waiting export uses the software encoder`() {
        assumeFfmpeg()
        // No hardware encoder makes a picture of this width, and most computers do not have this encoder.
        val tooWide = job("wide.mp4", width = 5_000)
        val waiting = job("waiting.mp4", width = 320)

        run(tooWide, waiting)

        assertEquals(RenderStatus.FAILED, tooWide.status)
        assertTrue(tooWide.encoderFailure, "${tooWide.failureKind} ${tooWide.stderrTail}")
        assertTrue(!tooWide.failureReason.isNullOrBlank() && !tooWide.failureSteps.isNullOrBlank() && !tooWide.failureDetail.isNullOrBlank())
        assertTrue(tooWide.id in seen, "the Export tab sees the failed export")
        assertEquals(ExportEncoder.SOFTWARE.jobLabel, waiting.encoderLabel)
        assertEquals(RenderStatus.COMPLETED, waiting.status, "${waiting.failureReason}\n${waiting.stderrTail}")
    }

    @Test
    fun `an odd width of an older job gives a playable video`() {
        assumeFfmpeg()
        val job = job("odd.mp4", width = 321, encoder = ExportEncoder.SOFTWARE)

        run(job)

        assertEquals(RenderStatus.COMPLETED, job.status, "${job.failureReason}\n${job.stderrTail}")
        assertEquals(320, ExportSourceProbe.probe(job.outputPath, layout.ffprobeExecutable).resolution?.width)
    }

    private fun job(name: String, width: Int, encoder: ExportEncoder = ExportEncoder.AMF): RenderJob {
        val presets = ExportPresetsIO.load()
        return RenderJob(
            sourcePath = File(javaClass.getResource("/media/ui-smoke.mp4")!!.toURI()).absolutePath,
            presetId = presets[ExportPresetsIO.defaultBalancedIndex(presets)].id,
            outWidth = width, outHeight = width * 486 / 720, encoderLabel = encoder.jobLabel, idleTrim = false,
            outputPath = dir.resolve(name).path,
        )
    }

    private fun run(vararg jobs: RenderJob, completed: CompletedRendersRepository = EmptyCompleted) {
        val ended = CountDownLatch(jobs.size)
        RenderQueueManager.addObserver(OWNER, observer)
        try {
            jobs.forEach { RenderQueueManager.enqueue(RenderQueueRequest(OWNER, it, completed) { ended.countDown() }) }
            assertTrue(ended.await(60, TimeUnit.SECONDS), "the jobs end")
        } finally {
            RenderQueueManager.removeObserver(OWNER, observer)
        }
    }

    private object EmptyCompleted : CompletedRendersRepository {
        override fun loadAll(): List<CompletedRender> = emptyList()
        override fun append(job: RenderJob) = Unit
        override fun clear() = Unit
    }

    private fun assumeFfmpeg() = assumeTrue(
        listOf(layout.ffmpegExecutable, layout.ffprobeExecutable).all { command ->
            runCatching { ProcessBuilder(command, "-version").redirectErrorStream(true).start().apply { inputStream.readBytes() }.waitFor() == 0 }
                .getOrDefault(false)
        },
        "ffmpeg is not available",
    )

    private companion object {
        const val OWNER = "failed-export-test"
    }
}
