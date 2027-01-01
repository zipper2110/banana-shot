package org.litvin.export

import org.litvin.AppInfo
import org.litvin.MacSecurityBlock
import org.litvin.RenderJob
import org.litvin.WindowsSecurityBlock
import org.litvin.i18n.tr
import java.io.File
import java.util.UUID

/** Tells the user why an export failed and what to do. The export list and the message use the same texts. */
object ExportFailureAdvice {
    val FFMPEG_BLOCKED: String get() = tr("export.advice.blocked", "app" to AppInfo.NAME)

    val FFMPEG_BLOCKED_MAC: String get() = tr("export.advice.blocked.mac", "app" to AppInfo.NAME)

    private val systemName: String get() = System.getProperty("os.name").orEmpty()

    /** The technical text of [cause]. */
    fun technical(cause: Throwable): String = "${cause.javaClass.simpleName}: ${cause.message}"

    /** The failure text when FFmpeg does not start. It names Windows security when Windows blocked the file (B-22). */
    fun startFailure(cause: Throwable, osName: String = systemName): String {
        if (MacSecurityBlock.isMac(osName) && MacSecurityBlock.isLoadBlock(cause)) return macBlockedText()
        val windowsError = WindowsSecurityBlock.createProcessError(cause)
        if (!WindowsSecurityBlock.isBlockError(windowsError)) return tr("export.failure.start", "app" to AppInfo.NAME)
        return listOf(
            FFMPEG_BLOCKED + " " + tr("export.advice.blocked.cause", "app" to AppInfo.NAME),
            tr("export.advice.blocked.action", "app" to AppInfo.NAME),
            tr("export.advice.blocked.code", "code" to windowsError.toString()),
        ).joinToString("\n\n")
    }

    /** The steps when FFmpeg does not start, or null when [startFailure] already has them. */
    fun startSteps(cause: Throwable, osName: String = systemName): String? =
        tr("export.help.start", "app" to AppInfo.NAME).takeIf { ExportErrorKind.ofStart(cause, osName) != ExportErrorKind.BLOCKED }

    /**
     * The failure text when FFmpeg exits with [exitCode] and wrote [stderr], or null when the app has no special
     * text. On macOS, a program with a code signature that is not valid starts, but macOS stops it at once (B-13).
     */
    fun exitFailure(exitCode: Int, stderr: String, osName: String = systemName): String? =
        macBlockedText().takeIf { MacSecurityBlock.isMac(osName) && MacSecurityBlock.isKilledAtStart(exitCode, stderr) }

    /**
     * Writes the cause, the steps and the technical text to [job] after FFmpeg stopped with [exitCode] and wrote [stderr].
     * [encoding] is false for the last step of an export, which only joins the parts and uses no encoder.
     */
    fun describeExit(
        job: RenderJob,
        exitCode: Int,
        stderr: String,
        encoding: Boolean = true,
        osName: String = systemName,
        freeBytes: Long? = ExportDiskSpace.freeBytes(File(job.outputPath)),
    ) {
        val kind = ExportErrorKind.ofExit(exitCode, stderr, osName)
        describe(job, kind, encoding, osName, freeBytes)
        exitFailure(exitCode, stderr, osName)?.let { job.failureReason = it }
        val line = FfmpegOutput.errorLine(stderr)
        job.failureDetail = if (line != null) {
            tr("export.failure.ffmpeg", "code" to exitCode.toString(), "detail" to line)
        } else {
            tr("export.failure.ffmpeg.noDetail", "code" to exitCode.toString())
        }
    }

    /** Writes the cause, the steps and the technical text to [job] after a fault of the app itself. */
    fun describeWorkerFault(job: RenderJob, cause: Throwable) {
        describe(job, ExportErrorKind.ofFault(cause), encoding = false, systemName, ExportDiskSpace.freeBytes(File(job.outputPath)))
        job.failureDetail = technical(cause)
    }

    private fun describe(job: RenderJob, kind: ExportErrorKind, encoding: Boolean, osName: String, freeBytes: Long?) {
        job.failureKind = kind
        job.encoderFailure = encoding && hardwareEncoder(job) != null && (kind == ExportErrorKind.ENCODER || kind == ExportErrorKind.OTHER)
        job.failureReason = when (kind) {
            ExportErrorKind.DISK -> diskText(job, freeBytes)
            ExportErrorKind.PERMISSION -> tr("export.failure.permission")
            ExportErrorKind.MEMORY -> tr("export.failure.memory")
            ExportErrorKind.BAD_VIDEO -> tr("export.failure.badVideo")
            ExportErrorKind.ACCESS_LOST -> tr("export.failure.accessLost")
            ExportErrorKind.STOPPED -> tr("export.failure.stopped")
            ExportErrorKind.ENCODER -> tr("export.failure.encoder", "encoder" to encoderName(job))
            ExportErrorKind.BLOCKED, ExportErrorKind.OTHER -> tr("export.failure.unknown")
        }
        job.failureSteps = when (kind) {
            ExportErrorKind.DISK -> tr("export.help.disk")
            ExportErrorKind.PERMISSION -> permissionSteps(osName)
            ExportErrorKind.MEMORY -> tr("export.help.memory")
            ExportErrorKind.BAD_VIDEO -> tr("export.help.badVideo")
            ExportErrorKind.ACCESS_LOST -> tr("export.help.accessLost")
            ExportErrorKind.STOPPED -> tr("export.help.stopped")
            ExportErrorKind.BLOCKED -> null
            ExportErrorKind.ENCODER, ExportErrorKind.OTHER -> tr(if (job.encoderFailure) "export.help.encoder" else "export.help.unknown")
        }
    }

    private fun diskText(job: RenderJob, freeBytes: Long?): String {
        val need = ExportDiskSpace.needBytes(job)
        if (need == null || freeBytes == null) return tr("export.failure.disk")
        return tr("export.failure.disk") + " " + tr(
            "export.failure.disk.size",
            "need" to RenderFormatting.formatSize(need),
            "free" to RenderFormatting.formatSize(freeBytes),
        )
    }

    /** What to do when the system does not let the app use a folder. */
    fun permissionSteps(osName: String = systemName): String =
        tr(if (MacSecurityBlock.isMac(osName)) "export.help.permission.mac" else "export.help.permission.windows", "app" to AppInfo.NAME)

    /** The hardware encoder of [job], or null for the software encoder. */
    fun hardwareEncoder(job: RenderJob): ExportEncoder? = ExportEncoder.entries.firstOrNull { it.hardware && it.jobLabel == job.encoderLabel }

    /** The name of the encoder of [job] for the user. */
    fun encoderName(job: RenderJob): String = (hardwareEncoder(job) ?: ExportEncoder.SOFTWARE).title

    /** True when the app does not know the cause of the failed [job], so that it asks the user to send a report. */
    fun isUnexpected(job: RenderJob): Boolean = when (job.failureKind) {
        ExportErrorKind.OTHER, ExportErrorKind.ENCODER -> true
        else -> false
    }

    /** True when a new try of the failed [job] can work. */
    fun canRetry(job: RenderJob): Boolean =
        job.failureKind != ExportErrorKind.BLOCKED && !ExportOutputGuard.isSourceVideo(File(job.outputPath), job.sourcePath)

    /**
     * The failed [job], ready for a new try. After an error of a hardware encoder, it uses the software encoder. An
     * export of separate videos goes on in its folder and keeps the complete files.
     */
    fun retryCopy(job: RenderJob): RenderJob = SavedRenderQueue.restoredCopy(job).copy(
        id = UUID.randomUUID().toString(),
        encoderLabel = if (job.encoderFailure) ExportEncoder.SOFTWARE.jobLabel else job.encoderLabel,
        createdAtEpochMs = System.currentTimeMillis(),
        updatedAtEpochMs = System.currentTimeMillis(),
    )

    private fun macBlockedText(): String = listOf(
        FFMPEG_BLOCKED_MAC + " " + tr("export.advice.blocked.mac.cause", "app" to AppInfo.NAME),
        tr("export.advice.blocked.action", "app" to AppInfo.NAME),
    ).joinToString("\n\n")
}
