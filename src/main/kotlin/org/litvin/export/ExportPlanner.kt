package org.litvin.export

import org.litvin.ExportPreset
import org.litvin.OverlaySpan
import org.litvin.RenderJob
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.export.watermark.WatermarkPlace
import org.litvin.ScoreboardTimelineBuilder
import org.litvin.ScoreboardTiming
import org.litvin.CommentOverlaySpan
import org.litvin.points.CommentV1
import org.litvin.points.EdlIO
import org.litvin.points.EdlV1
import org.litvin.points.PointOverlaps
import org.litvin.points.PointV1
import org.litvin.projects.ProjectManifestV1
import org.litvin.scoring.ScoreV1
import org.litvin.shared.util.SafeFileName
import org.litvin.stats.SetSummaryCard
import org.litvin.stats.StatsCardVideo
import org.litvin.stats.StatsSettingsV1
import java.io.File
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.tr

data class ExportResolution(
    val label: String,
    val width: Int,
    val height: Int,
    /** The pixel shape of the source. The export keeps it (B-59). */
    val sampleAspect: SampleAspect = SampleAspect.SQUARE,
) {
    /** The width that a player shows. The overlays use this width, so that they keep their shape (B-59). */
    @get:com.fasterxml.jackson.annotation.JsonIgnore
    val displayWidth: Int get() = sampleAspect.displayWidth(width)

    /** The size for H.264, which needs an even width and height. An odd side loses one pixel. */
    fun even(): ExportResolution {
        val evenWidth = (width - width % 2).coerceAtLeast(2)
        val evenHeight = (height - height % 2).coerceAtLeast(2)
        if (evenWidth == width && evenHeight == height) return this
        return copy(label = ExportVideoOptions.resolutionLabel(evenWidth, evenHeight), width = evenWidth, height = evenHeight)
    }
}

data class ExportPointSummary(
    val pointCount: Int,
    val favoriteCount: Int,
    val totalMs: Long,
    val favoriteTotalMs: Long,
    /** Points that an "Only points" export keeps: no empty points. */
    val validPointCount: Int = pointCount,
    val validTotalMs: Long = totalMs,
    /**
     * The user (2026-12-17): the pairs of point numbers (1-based, in start order of the valid points) that overlap. The
     * export keeps both points of a pair, so the video shows the shared part two times.
     */
    val overlaps: List<Pair<Int, Int>> = emptyList(),
)

data class ExportReadiness(
    val enabled: Boolean,
    val disabledReason: String? = null,
)

data class ExportRenderPlan(
    val job: RenderJob,
    val allValidPoints: List<PointV1>,
    val keptPoints: List<PointV1>,
    val effectiveIdleTrim: Boolean,
    val overlayTimeline: List<OverlaySpan>,
    val commentOverlayTimeline: List<CommentOverlaySpan>,
)

data class ExportRenderPlanRequest(
    val manifest: ProjectManifestV1?,
    val sourcePath: String,
    val edl: EdlV1?,
    val score: ScoreV1,
    val preset: ExportPreset,
    val resolution: ExportResolution,
    val outputFrameRate: String? = null,
    val videoBitrateK: Int? = null,
    val encoderLabel: String,
    val idleTrim: Boolean,
    val favoriteOnly: Boolean,
    val includeScoreboard: Boolean,
    val outputPath: String,
    /** The last-modified time of the output file that the user agreed to replace. Null when the file did not exist. */
    val replaceableOutputModifiedMs: Long? = null,
    val includeComments: Boolean = false,
    /** Duration of the source video. A full video export uses it for the expected file size. */
    val sourceDurationMs: Long? = null,
    /** Adds the statistics card after the last point. */
    val includeStatsCard: Boolean = false,
    /** Adds a statistics card after the last exported point of each completed set. Only an export of points uses it. */
    val includeSetSummaries: Boolean = false,
    /** The rows of the statistics cards. */
    val statsSettings: StatsSettingsV1 = StatsSettingsV1(),
    /** The facts of an Advanced detection (paid app), for the rows from the detection on the card; null without. */
    val statsFacts: org.litvin.stats.DetectionFacts? = null,
    /** The color, crop and rotate adjustments of the project when the user queues the export. */
    val adjustments: AdjustmentsV1 = AdjustmentsV1(),
    /** The language of the texts in the video (B-11 E5). */
    val videoLanguage: AppLanguage = I18n.language,
    /**
     * The option "Include serve faults and lets" (B-68). Only a project in advanced mode uses it: "Only points" and
     * "Only favorites" then keep the fault clips and the let clips.
     */
    val includeServeClips: Boolean = false,
    /** The point filter of a paid export (B-69). Only a project in advanced mode uses it. */
    val pointFilter: PointFilter = PointFilter.NONE,
    /** Writes each point to its own file in the folder [outputPath] (B-91). Only an export of points uses it. */
    val separateVideos: Boolean = false,
)

object ExportPlanner {
    /**
     * The points with video, in start order. The user (2026-12-17): two points that overlap both stay, and each clip is
     * complete. Before, the export skipped the later point with no word. The Export tab tells about the overlaps
     * ([ExportPointSummary.overlaps]).
     */
    fun validateEdl(raw: EdlV1?): List<PointV1> {
        if (raw == null) return emptyList()
        return raw.points.filter { it.startMs < it.endMs }.sortedWith(compareBy({ it.startMs }, { it.endMs }))
    }

    /**
     * The clips that the score of an export uses: the [validPoints] and the clips of zero length (B-68). A fault clip of
     * zero length has no video, but it can give the point (a double fault). Thus the scoreboard still shows its score.
     * A clip of zero length inside a valid clip is not used, as an overlapping clip.
     */
    fun scoringPoints(edl: EdlV1?, validPoints: List<PointV1> = validateEdl(edl)): List<PointV1> {
        val zeroLength = edl?.points.orEmpty().filter { point ->
            point.startMs == point.endMs && validPoints.none { it.startMs < point.startMs && point.startMs < it.endMs }
        }
        if (zeroLength.isEmpty()) return validPoints
        return (validPoints + zeroLength).sortedWith(compareBy({ it.startMs }, { it.endMs }))
    }

    /** [clips] gives the clips of "Only points" and "Only favorites" (B-68). */
    fun summarize(edl: EdlV1?, clips: ExportClips = ExportClips.ALL): ExportPointSummary {
        val points = edl?.points ?: emptyList()
        val validPoints = clips.keep(validateEdl(edl), favoriteOnly = false)
        val validFavorites = clips.keep(validPoints, favoriteOnly = true)
        return ExportPointSummary(
            pointCount = points.size,
            favoriteCount = validFavorites.size,
            totalMs = points.sumOf { (it.endMs - it.startMs).coerceAtLeast(0).toLong() },
            favoriteTotalMs = validFavorites.sumOf { (it.endMs - it.startMs).toLong() },
            validPointCount = validPoints.size,
            validTotalMs = validPoints.sumOf { (it.endMs - it.startMs).toLong() },
            overlaps = PointOverlaps.pairs(validPoints).map { (a, b) -> a + 1 to b + 1 },
        )
    }

    /** [clips] says which fault clips and let clips the export keeps (B-68). */
    fun selectedKeepPoints(
        validPoints: List<PointV1>,
        idleTrim: Boolean,
        favoriteOnly: Boolean,
        clips: ExportClips = ExportClips.ALL,
    ): List<PointV1> {
        if (!idleTrim) return emptyList()
        return clips.keep(validPoints, favoriteOnly)
    }

    fun effectiveIdleTrim(idleTrim: Boolean, keptPoints: List<PointV1>): Boolean {
        return idleTrim && keptPoints.isNotEmpty()
    }

    fun parseResolution(selection: String): ExportResolution {
        val normalized = selection.removeSuffix(" (source)")
        return when (normalized) {
            "4K" -> ExportResolution(normalized, 3840, 2160)
            "1080p" -> ExportResolution(normalized, 1920, 1080)
            else -> {
                val parts = normalized.lowercase().split("x")
                if (parts.size == 2) {
                    ExportResolution(
                        label = normalized,
                        width = parts[0].toIntOrNull() ?: 1920,
                        height = parts[1].toIntOrNull() ?: 1080,
                    )
                } else {
                    ExportResolution(normalized, 1920, 1080)
                }
            }
        }
    }

    /**
     * The part of the file name that tells the content of the export: "full", "points", "favs", or "filtered" when a
     * point filter is active (B-69).
     */
    fun contentLabel(keptPoints: List<PointV1>, favoriteOnly: Boolean, filtered: Boolean = false): String = when {
        keptPoints.isEmpty() -> "full"
        filtered -> "filtered"
        favoriteOnly -> "favs"
        else -> "points"
    }

    fun suggestFilename(
        projectName: String,
        contentLabel: String,
        presetId: String,
        resolutionLabel: String,
        defaultExtNoDot: String = "mp4",
    ): String {
        // The project name can have characters that Windows does not permit in a file name, for example "Who won?".
        val base = SafeFileName.of(projectName, "export")
        val dims = resolutionLabel.replace('x', 'p')
        return "$base-$contentLabel-${presetId.lowercase()}-$dims.$defaultExtNoDot"
    }

    /**
     * The file that an export writes when it starts. When [output] exists, the export writes a file with a `_N` suffix.
     * Thus, a queued export does not replace the output of an earlier export. The export replaces [output] only when
     * the user agreed to replace it at queue time and the file did not change after that ([replaceableModifiedMs]).
     */
    fun startOutputFile(output: File, replaceableModifiedMs: Long?): File {
        if (!output.exists()) return output
        if (replaceableModifiedMs != null && output.lastModified() == replaceableModifiedMs) return output
        return freeOutputFile(output)
    }

    /** The first file name `name_1.ext`, `name_2.ext`, ... next to [output] that does not exist. */
    fun freeOutputFile(output: File): File {
        val base = output.nameWithoutExtension
        val ext = output.extension
        var n = 1
        while (true) {
            val candidate = File(output.parentFile, if (ext.isEmpty()) "${base}_$n" else "${base}_$n.$ext")
            if (!candidate.exists()) return candidate
            n++
        }
    }

    /** The extension of an output file of [preset], without a period. */
    fun outputExtension(preset: ExportPreset): String =
        preset.container?.format?.lowercase()?.removePrefix(".") ?: "mp4"

    fun ensureExtension(file: File, defaultExtNoDot: String = "mp4"): File {
        val safeName = file.name.trim().trimEnd('.')
        if (safeName.isEmpty()) return File(file.parentFile, "export.$defaultExtNoDot")
        return if (safeName.contains('.')) {
            File(file.parentFile, safeName)
        } else {
            File(file.parentFile, "$safeName.$defaultExtNoDot")
        }
    }

    fun initializationReadiness(
        hasProject: Boolean,
        sourceVideoExists: Boolean,
        idleTrim: Boolean,
        favoriteOnly: Boolean,
        validPoints: List<PointV1>,
        clips: ExportClips = ExportClips.ALL,
    ): ExportReadiness {
        if (!hasProject) {
            return ExportReadiness(false, tr("export.readiness.noProject"))
        }
        if (!sourceVideoExists) {
            return ExportReadiness(false, tr("export.readiness.noSource"))
        }
        if (!idleTrim) return ExportReadiness(true)

        val keptPoints = selectedKeepPoints(validPoints, idleTrim = true, favoriteOnly = favoriteOnly, clips = clips)
        return when {
            clips.filtered && keptPoints.isEmpty() -> ExportReadiness(false, tr("export.filter.none"))
            favoriteOnly && keptPoints.isEmpty() -> ExportReadiness(
                false,
                tr("export.readiness.noFavorites"),
            )
            keptPoints.isEmpty() -> ExportReadiness(
                false,
                tr("export.readiness.noPoints"),
            )
            else -> ExportReadiness(true)
        }
    }

    /**
     * The set cards that an export of [keptPoints] shows. A set without a kept point has no card,
     * because the video does not show that set.
     */
    fun setSummaryCards(
        edl: EdlV1?,
        score: ScoreV1,
        settings: StatsSettingsV1,
        keptPoints: List<PointV1>,
        outWidth: Int,
        outHeight: Int,
        facts: org.litvin.stats.DetectionFacts? = null,
    ): List<SetSummaryCard> {
        if (keptPoints.isEmpty()) return emptyList()
        val keptIds = keptPoints.mapTo(HashSet()) { it.id }
        return StatsCardVideo.setSummaries(edl, score, settings, outWidth, outHeight, facts)
            .filter { summary -> summary.pointIds.any { it in keptIds } }
    }

    /**
     * The plan of an export. The scoreboard texts, the statistics card, and the set summaries get the texts of the
     * video language now, so a queued job keeps its texts after a change of the app language (B-11 E4-T9).
     */
    fun buildRenderPlan(request: ExportRenderPlanRequest): ExportRenderPlan = I18n.inVideo(request.videoLanguage) {
        buildPlanTexts(request)
    }

    private fun buildPlanTexts(request: ExportRenderPlanRequest): ExportRenderPlan {
        val allValidPoints = validateEdl(request.edl)
        val keptPoints = selectedKeepPoints(
            validPoints = allValidPoints,
            idleTrim = request.idleTrim,
            favoriteOnly = request.favoriteOnly,
            clips = ExportClips.of(request.edl, request.score, request.includeServeClips, request.pointFilter),
        )
        val effectiveIdleTrim = effectiveIdleTrim(request.idleTrim, keptPoints)
        val separate = request.separateVideos && effectiveIdleTrim
        // Only a full video export uses the trim of the video (B-62). Its overlays move back by the trim start.
        val trim = if (effectiveIdleTrim) null else ExportTrim.of(request.adjustments, request.sourceDurationMs)
        val overlayTimeline = if (request.includeScoreboard) {
            buildOverlayTimeline(
                edl = request.edl,
                score = request.score,
                allValidPoints = allValidPoints,
                keptPoints = keptPoints,
                effectiveIdleTrim = effectiveIdleTrim,
                videoEndMs = request.sourceDurationMs?.takeIf { it > 0 },
            ).let { spans -> trim?.overlays(spans) ?: spans }
        } else {
            emptyList()
        }
        val commentOverlayTimeline = if (request.includeComments) {
            buildCommentOverlayTimeline(
                comments = request.edl?.comments.orEmpty(),
                keptPoints = keptPoints,
                idleTrim = effectiveIdleTrim,
            ).let { spans -> trim?.comments(spans) ?: spans }
                .let { spans -> if (separate) SeparateVideos.commentsInsidePoints(spans, keptPoints) else spans }
        } else {
            emptyList()
        }
        val statsCard = if (request.includeStatsCard) {
            StatsCardVideo.of(
                request.edl, request.score, request.statsSettings, request.resolution.displayWidth, request.resolution.height, request.statsFacts,
            )
        } else {
            null
        }
        val setSummaries = if (request.includeSetSummaries && effectiveIdleTrim) {
            setSummaryCards(
                request.edl, request.score, request.statsSettings, keptPoints, request.resolution.displayWidth, request.resolution.height,
                request.statsFacts,
            )
        } else {
            emptyList()
        }
        // Full and Only points include all replays. Only favorites includes the replays of the favorite points (B-50).
        val replays = ExportReplays.of(
            points = if (effectiveIdleTrim) {
                keptPoints
            } else {
                allValidPoints.filter { trim?.keepsReplayAt(it.endMs.toLong()) ?: true }
            },
            comments = if (request.includeComments) request.edl?.comments.orEmpty() else emptyList(),
            includeComments = request.includeComments,
        )
        val cardsMs = (statsCard?.durationMs ?: 0L) + setSummaries.sumOf { it.card.durationMs } +
            ExportReplays.addedMs(replays)
        val videoDurationMs = when {
            effectiveIdleTrim -> ExportChunkPlanner.keptDurationMs(keptPoints)
            trim != null -> trim.durationMs(request.sourceDurationMs)
            else -> request.sourceDurationMs
        }
        val outputDurationMs = videoDurationMs?.let { it + cardsMs }
        val expectedBytes = request.videoBitrateK?.let { bitrateK ->
            outputDurationMs?.let { ExportVideoOptions.estimatedBytes(bitrateK, it) }
        }

        val exportedPoints = if (effectiveIdleTrim) keptPoints else allValidPoints
        val watermarkCorner = if (request.score.scoreboard.showWatermark && WatermarkPlace.hasDetectedPoint(exportedPoints, trim)) {
            WatermarkPlace.corner(
                boards = overlayTimeline,
                settings = request.score.scoreboard,
                comments = commentOverlayTimeline,
                hasReplayBadge = replays.any { !it.badgeText.isNullOrBlank() },
                videoMs = videoDurationMs,
                width = request.resolution.displayWidth,
                height = request.resolution.height,
            )
        } else {
            null
        }

        val job = RenderJob(
            projectId = request.manifest?.id,
            projectName = request.manifest?.name,
            sourcePath = request.sourcePath,
            edlSnapshot = if (request.idleTrim) keptPoints else emptyList(),
            presetId = request.preset.id,
            outWidth = request.resolution.width,
            outHeight = request.resolution.height,
            sampleAspect = request.resolution.sampleAspect,
            outputFrameRate = request.outputFrameRate,
            videoBitrateK = request.videoBitrateK,
            expectedBytes = expectedBytes,
            encoderLabel = request.encoderLabel,
            idleTrim = effectiveIdleTrim,
            favoriteOnly = request.favoriteOnly,
            includeScoreboard = request.includeScoreboard,
            overlayTimeline = overlayTimeline,
            scoreboardSettings = request.score.scoreboard,
            outputPath = request.outputPath,
            replaceableOutputModifiedMs = request.replaceableOutputModifiedMs,
            includeComments = request.includeComments,
            commentOverlayTimeline = commentOverlayTimeline,
            statsCard = statsCard,
            setSummaries = setSummaries,
            adjustments = request.adjustments,
            videoLanguage = request.videoLanguage.code,
            replays = replays,
            separateVideos = if (separate) {
                SeparateVideos.of(
                    projectName = request.manifest?.name ?: File(request.sourcePath).nameWithoutExtension,
                    extension = outputExtension(request.preset),
                    allValidPoints = allValidPoints,
                    keptPoints = keptPoints,
                )
            } else {
                null
            },
            watermarkCorner = watermarkCorner,
        )

        return ExportRenderPlan(
            job = job,
            allValidPoints = allValidPoints,
            keptPoints = keptPoints,
            effectiveIdleTrim = effectiveIdleTrim,
            overlayTimeline = overlayTimeline,
            commentOverlayTimeline = commentOverlayTimeline,
        )
    }

    fun buildCommentOverlayTimeline(
        comments: List<CommentV1>,
        keptPoints: List<PointV1>,
        idleTrim: Boolean,
    ): List<CommentOverlaySpan> {
        val validComments = comments
            .asSequence()
            .filter { comment ->
                comment.id > 0 &&
                    comment.startMs >= 0 &&
                    comment.durationMs > 0 &&
                    comment.text.isNotBlank() &&
                    EdlIO.normalizeColorHex(comment.colorHex) != null
            }
            .sortedWith(compareBy<CommentV1> { it.startMs }.thenBy { it.id })
            .toList()
        if (!idleTrim) {
            return validComments.map { comment ->
                CommentOverlaySpan(
                    id = comment.id,
                    startMs = comment.startMs.toLong(),
                    endMs = comment.startMs.toLong() + comment.durationMs.toLong(),
                    text = comment.text,
                    colorHex = EdlIO.normalizeColorHex(comment.colorHex)!!,
                    style = comment.style,
                    position = comment.position,
                    sizePercent = comment.sizePercent,
                    opacityPercent = comment.opacityPercent,
                    rotationDeg = comment.rotationDeg,
                    animation = comment.animation,
                )
            }
        }

        // A comment starts in the first kept point that it overlaps in the source video. A comment
        // that starts before that point starts at the point start and loses only the part before it.
        // From its start, the comment keeps its remaining time and can continue over the next points.
        val orderedPoints = keptPoints.sortedBy { it.startMs }
        return validComments.mapNotNull { comment ->
            val commentStart = comment.startMs.toLong()
            val commentEnd = commentStart + comment.durationMs.toLong()
            var elapsedMs = 0L
            for (point in orderedPoints) {
                val pointStart = point.startMs.toLong()
                val pointEnd = point.endMs.toLong()
                if (commentStart < pointEnd && pointStart < commentEnd) {
                    val visibleStart = maxOf(commentStart, pointStart)
                    val startMs = elapsedMs + (visibleStart - pointStart)
                    return@mapNotNull CommentOverlaySpan(
                        id = comment.id,
                        startMs = startMs,
                        endMs = startMs + (commentEnd - visibleStart),
                        text = comment.text,
                        colorHex = EdlIO.normalizeColorHex(comment.colorHex)!!,
                        style = comment.style,
                        position = comment.position,
                        sizePercent = comment.sizePercent,
                        opacityPercent = comment.opacityPercent,
                        rotationDeg = comment.rotationDeg,
                        animation = comment.animation,
                    )
                }
                elapsedMs += (pointEnd - pointStart).coerceAtLeast(0L)
            }
            null
        }.sortedWith(compareBy<CommentOverlaySpan> { it.startMs }.thenBy { it.id })
    }

    private fun buildOverlayTimeline(
        edl: EdlV1?,
        score: ScoreV1,
        allValidPoints: List<PointV1>,
        keptPoints: List<PointV1>,
        effectiveIdleTrim: Boolean,
        videoEndMs: Long?,
    ): List<OverlaySpan> {
        // The score also uses the fault clips of zero length, which have no video (B-68).
        val scoringPoints = scoringPoints(edl, allValidPoints).ifEmpty { edl?.points ?: emptyList() }
        val overlayPoints = if (effectiveIdleTrim) keptPoints else scoringPoints
        return ScoreboardTimelineBuilder.build(
            points = scoringPoints,
            outcomes = score.outcomes,
            idleTrim = effectiveIdleTrim,
            player1Name = score.player1Name,
            player2Name = score.player2Name,
            player1ColorHex = score.player1ColorHex,
            player2ColorHex = score.player2ColorHex,
            rules = score.rules,
            manualMarks = score.manualMarks(),
            serverMarks = score.serverMarks,
            sport = score.sport,
            fullVideo = !effectiveIdleTrim,
            // The "Only points" and "Only favorites" exports ignore the start and the end settings (B-63).
            timing = ScoreboardTiming.of(score.scoreboard),
            videoEndMs = videoEndMs,
            // The packs need all clips, also the fault clips of zero length that the export skips (B-68).
            secondServeIds = ScoreboardTimelineBuilder.secondServeIds(edl?.points ?: scoringPoints, score),
            exportedPointIds = if (effectiveIdleTrim && overlayPoints.isNotEmpty()) {
                overlayPoints.map { it.id }.toSet()
            } else {
                null
            },
        )
    }
}
