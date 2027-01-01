package org.litvin.ui.tabs.export
import org.litvin.points.reviewed
import org.litvin.projects.ProjectSource
import org.litvin.media.SourceVideo
import org.litvin.ui.commons.ErrorTexts
import org.litvin.ActiveQueueSnapshot
import org.litvin.ApplicationLayout
import org.litvin.ExportPresetsIO
import org.litvin.adjustments.AdjustmentsSession
import org.litvin.export.CompletedRendersRepository
import org.litvin.export.EncoderCapabilities
import org.litvin.export.RenderService
import org.litvin.RenderJob
import org.litvin.RenderStatus
import org.litvin.export.ExportChunkPlanner
import org.litvin.export.ExportClips
import org.litvin.export.ExportDiskSpace
import org.litvin.export.ExportFailureAdvice
import org.litvin.export.ExportOutputGuard
import org.litvin.export.ExportPlanner
import org.litvin.export.ExportPointSummary
import org.litvin.export.PointFilter
import org.litvin.export.SeparateVideos
import org.litvin.export.ExportReadiness
import org.litvin.export.ExportSourceInfo
import org.litvin.export.ExportSourceProbe
import org.litvin.export.ExportRenderPlanRequest
import org.litvin.export.RenderFormatting
import org.litvin.points.EdlIO
import org.litvin.points.EdlV1
import org.litvin.points.PointV1
import org.litvin.projects.ManifestIO
import org.litvin.projects.ProjectVideoLanguage
import org.litvin.i18n.AppLanguage
import org.litvin.scoring.Outcome
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.stats.SetSummaryCard
import org.litvin.stats.StatsCardVideo
import org.litvin.stats.StatsIO
import org.litvin.stats.StatsSettingsV1
import org.litvin.ui.commons.FilePicker
import org.litvin.ui.commons.HintBalloon
import org.litvin.ui.commons.HintController
import org.litvin.ui.commons.HintId
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UserDialogService
import org.litvin.media.SwingMediaPlayer
import org.kordamp.ikonli.feather.Feather
import org.litvin.ui.commons.applyDarkScrollbar

import io.github.oshai.kotlinlogging.KotlinLogging
import java.awt.*
import java.io.File
import java.util.concurrent.CompletableFuture
import javax.swing.*
import javax.swing.border.EmptyBorder
import java.util.concurrent.atomic.AtomicBoolean
import org.litvin.i18n.tr

/**
 * Phase 4 — Export pipeline (Swing)
 *
 * The left column has three numbered steps: the content of the video, the parts to include, and the quality.
 * Its footer shows the estimated file size and the start button.
 * The right side is one table with the active export, the export queue and the completed exports.
 */
class SwingExportPanel(
    private val settingsPreferences: ExportSettingsPreferences,
    private val renderService: RenderService,
    // The adjustments of the open project. The export takes a copy when the user queues it.
    private val adjustments: AdjustmentsSession,
    private val completedRepository: CompletedRendersRepository,
    private val filePicker: FilePicker,
    private val dialogs: UserDialogService,
    encoderCapabilities: CompletableFuture<EncoderCapabilities>,
    private val hints: HintController = HintController.NONE,
    /** Makes the player of the export preview (B-75). Null shows no Preview button. */
    private val previewPlayers: (() -> SwingMediaPlayer)? = null,
    /** Opens the point with this ID in the Points tab: "Go to point" of the export preview. */
    private val onOpenPoint: (pointId: String) -> Unit = {},
) : JPanel(BorderLayout()), AutoCloseable {
    private val logger = KotlinLogging.logger {}
    private val closed = AtomicBoolean(false)
    private var queueSubscription: AutoCloseable? = null

    /** Called on the EDT with the number of running and queued exports, after each change of the queue. */
    var onActiveExportCountChanged: ((Int) -> Unit)? = null

    /** The number of running and queued exports in the last snapshot of the queue. */
    val activeExportCount: Int get() = activeCount(lastSnapshot)

    /**
     * Expired mode (build-expiry-spec.md, "Expired mode"): the start button is gray, and a click calls
     * [onNewExportRefused] in place of the start of an export. The queue and the completed exports work as usual.
     */
    var newExportRefused = false
        set(value) {
            field = value
            initButton.blocked = value
            menuButton.blocked = value
        }

    /** Called on the EDT when the user clicks the start button in expired mode. */
    var onNewExportRefused: (() -> Unit)? = null

    /** "Go to review" of the check before an export: the Points tab opens the detection review. */
    var onGoToReview: (() -> Unit)? = null

    /** The check before an export when the detection review is not complete (the author, 2026-12-18). Tests replace it. */
    internal var exportReviewAsk: org.litvin.ui.commons.ExportReviewAsk = org.litvin.ui.commons.ReviewIncompleteDialogs.export

    /** Opens the feedback form for an export error (T3 of B-8) with the title and the text of the error dialog. */
    var onReportProblem: ((title: String, message: String) -> Unit)? = null

    /** Opens the feedback form with the filled report of a failed export. */
    var onReportFailure: ((RenderJob) -> Unit)? = null

    /** The free space check before an export. Tests replace it. */
    internal var diskShortage: (RenderJob) -> ExportDiskSpace.Shortage? = { ExportDiskSpace.shortage(it) }

    private fun showReportableError(message: String, title: String) {
        val report = onReportProblem
        dialogs.showReportableError(this, message, title, report?.let { { it(title, message) } })
    }

    fun onActivated() {
        // Ensure Completed list reflects latest persisted items (global across projects)
        refreshCompletedFromStore()
        // Refresh points summary and button gating on activation to reflect current project context
        updatePointsSummary()
        updateInitButtonState()
        updateScoreboardDefault()
        updateCommentsDefault()
        updateStatsCardDefault()
        updateSetSummariesDefault()
        updateServeClipsDefault()
        updatePointFilter(projectChanged = false)
        updateVideoLanguage()
    }
    // Project context (manifest path) — optional; user can still pick output file.
    private var manifestPath: String? = null
    // Keep last observed snapshot to expose Details dialog
    private var lastSnapshot: ActiveQueueSnapshot? = null
    // The source video that was probed last, so that a tab switch does not run ffprobe again.
    private var probedSourcePath: String? = null
    private var sourceInfo = ExportSourceInfo.UNKNOWN

    // Left controls: content of the video
    private val contentCards = ExportContentCards()
    private val fullVideoCard = contentCards.fullVideo.apply {
        toolTipText = tr("export.content.full.tooltip")
    }
    private val pointsCard = contentCards.points.apply {
        toolTipText = tr("export.content.points.tooltip")
    }
    private val favoritesCard = contentCards.favorites
    private var lastContentCard: ChoiceCard = pointsCard
    private val scoreboardCheck = IncludeTile("export-scoreboard", tr("export.include.scoreboard")).apply {
        toolTipText = tr("export.include.scoreboard.tooltip")
    }
    private val commentsCheck = IncludeTile("export-comments", tr("export.include.comments")).apply {
        toolTipText = tr("export.include.comments.tooltip")
    }
    private val statsCardCheck = IncludeTile("export-stats-card", tr("export.include.statsCard")).apply {
        toolTipText = tr("export.include.statsCard.tooltip")
    }
    private val setSummariesCheck = IncludeTile("export-set-summaries", tr("export.include.setSummaries")).apply {
        toolTipText = tr("export.include.setSummaries.tooltip")
    }
    // Only a project in advanced mode has this option (B-68). A full video export does not show it.
    private val serveClipsCheck = IncludeTile("export-serve-clips", tr("export.include.serveClips")).apply {
        toolTipText = tr("export.include.serveClips.tooltip")
        isVisible = false
    }
    /** True when the project is in advanced mode, so that it has the option "Include serve faults and lets" (B-68). */
    private var serveClipsAvailable = false
    // The point filter of a paid export (B-69): a filter button on "Only points" and "Only favorites" opens it in a
    // dropdown. Only a project in advanced mode shows the buttons, and advanced mode is paid.
    private val pointFilter = PointFilterDropdown { onPointFilterChanged() }.also { dropdown ->
        pointsCard.accessory = dropdown.newButton("export-filter-points")
        favoritesCard.accessory = dropdown.newButton("export-filter-favorites")
    }
    private val videoLanguageRow = VideoLanguageRow(::onVideoLanguageSelected)
    private val qualityPanel = ExportQualityPanel(settingsPreferences)
    private val initButton = StartExportButton(START_EXPORT).apply {
        name = "export-initialize"
        addActionListener { onInitializeRender() }
    }
    /** The arrow at the right side of the start button: the export of the points as separate videos (B-91). */
    private val menuButton = ExportMenuButton { onInitializeRender(separateVideos = true) }.apply { isVisible = false }
    private val previewButton = previewPlayers?.let {
        UiButton(tr("export.preview.button"), Feather.EYE, buttonHeight = 46, fontSize = 14f).apply {
            name = "export-preview-open"
            toolTipText = tr("export.preview.button.tooltip")
            addActionListener { onPreview() }
        }
    }
    private val footer = ExportFooter(initButton, menuButton, previewButton)
    // The left column: the export settings, or a notice when no project is open
    private val leftCards = JPanel(CardLayout())

    // Right side: one table with the active export, the queue and the completed exports
    private val exportsTable = ExportsTable(
        renderService, completedRepository, dialogs, onCancelActive = { cancelActiveExport() }, onRetry = ::retryFailed,
        onReport = { onReportFailure?.invoke(it) },
    )
    private var lastFailureNotifiedJobId: String? = null

    init {
        background = Palette.BG

        // Left configuration column: the steps scroll, the footer stays at the bottom.
        val checks = GridRows(2, 6, 6).apply {
            add(scoreboardCheck)
            add(commentsCheck)
            add(statsCardCheck)
            add(setSummariesCheck)
            add(serveClipsCheck)
        }
        val steps = ScrollableStack(0).apply {
            border = EmptyBorder(18, 20, 20, 20)
            add(StepHeader(1, tr("export.step.content")))
            add(VGap(10))
            add(contentCards)
            add(VGap(22))
            add(StepHeader(2, tr("export.step.include")))
            add(VGap(10))
            add(checks)
            if (videoLanguageRow.isVisible) {
                add(VGap(12))
                add(videoLanguageRow)
            }
            add(VGap(22))
            add(StepHeader(3, tr("export.step.quality"), qualityPanel.modeControl))
            add(VGap(10))
            add(qualityPanel)
        }
        val scroll = JScrollPane(steps).apply {
            border = BorderFactory.createEmptyBorder()
            horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
            applyDarkScrollbar(this, Palette.CARD)
        }
        val settings = JPanel(BorderLayout()).apply {
            isOpaque = false
            add(scroll, BorderLayout.CENTER)
            add(footer, BorderLayout.SOUTH)
        }
        val left = leftCards.apply {
            background = Palette.CARD
            border = BorderFactory.createMatteBorder(0, 0, 0, 1, Palette.LINE)
            preferredSize = Dimension(LEFT_WIDTH, 10)
            minimumSize = Dimension(LEFT_WIDTH, 10)
            add(settings, LEFT_SETTINGS)
            add(NoProjectNotice(), LEFT_NO_PROJECT)
        }
        showLeftCard()

        add(left, BorderLayout.WEST)
        add(exportsTable, BorderLayout.CENTER)

        // Load the saved completed exports.
        refreshCompletedFromStore()
        qualityPanel.onChange = { updateFooter() }

        updatePointsSummary()
        updateFavoriteOnlyAvailability()

        listOf(fullVideoCard, pointsCard).forEach { card ->
            card.addActionListener {
                lastContentCard = card
                onContentChanged()
            }
        }
        favoritesCard.addActionListener {
            if (validFavoriteCount() <= 0) {
                lastContentCard.isSelected = true
                dialogs.showWarning(
                    this,
                    tr("export.favorites.needed"),
                    tr("export.favorites.unavailable"),
                )
            } else {
                lastContentCard = favoritesCard
            }
            onContentChanged()
        }
        scoreboardCheck.addActionListener {
            // If user tries to enable scoreboard with no scored points, prevent and explain
            if (scoreboardCheck.isSelected && !hasAnyScoredPoints()) {
                scoreboardCheck.isSelected = false
                dialogs.showWarning(this, tr("export.scoreboard.unavailable.text"), tr("export.scoreboard.unavailable"))
            }
        }
        commentsCheck.addActionListener {
            // Keep the choice of the user for this project. It replaces the default.
            currentProjectDir()?.let { settingsPreferences.saveIncludeComments(it, commentsCheck.isSelected) }
        }
        statsCardCheck.addActionListener {
            if (statsCardCheck.isSelected && currentStatsCard() == null) {
                statsCardCheck.isSelected = false
                dialogs.showWarning(
                    this,
                    tr("export.statsCard.unavailable.text"),
                    tr("export.statsCard.unavailable"),
                )
            }
            currentProjectDir()?.let { settingsPreferences.saveIncludeStatsCard(it, statsCardCheck.isSelected) }
            updateOutputDuration()
        }
        setSummariesCheck.addActionListener {
            currentProjectDir()?.let { settingsPreferences.saveIncludeSetSummaries(it, setSummariesCheck.isSelected) }
            updateOutputDuration()
        }
        serveClipsCheck.addActionListener {
            currentProjectDir()?.let { settingsPreferences.saveIncludeServeClips(it, serveClipsCheck.isSelected) }
            updatePointsSummary()
            onContentChanged()
        }

        // The encoder detection runs test encodes in the background. Show its result when it is ready.
        val detection = encoderCapabilities.exceptionally { EncoderCapabilities.NONE }
        val detected = detection.getNow(null)
        if (detected != null) {
            qualityPanel.setEncoders(detected)
        } else {
            detection.thenAccept { capabilities ->
                SwingUtilities.invokeLater { if (!closed.get()) qualityPanel.setEncoders(capabilities) }
            }
        }

        // Observe queue updates to refresh UI
        queueSubscription = renderService.observe { snap ->
            SwingUtilities.invokeLater {
                lastSnapshot = snap
                onActiveExportCountChanged?.invoke(activeCount(snap))
                updateStartButtonText(snap)
                exportsTable.showSnapshot(snap)
                val cur = snap.current
                if (cur?.status == RenderStatus.RUNNING) showExportQueueHint()
                if (cur?.status == RenderStatus.COMPLETED) refreshCompletedFromStore()
                if (cur?.status == RenderStatus.FAILED && lastFailureNotifiedJobId != cur.id) {
                    lastFailureNotifiedJobId = cur.id
                    onExportFailed(cur)
                }
            }
        }
        updateFooter()
    }

    /**
     * The failed [job] stays in the list of exports, and a message tells the cause and what to do. When the software
     * encoder can help, the app selects it for the next exports and tells the user (the author, 2027-01-01).
     */
    private fun onExportFailed(job: RenderJob) {
        exportsTable.addFailed(job)
        if (job.encoderFailure) selectSoftwareEncoder()
        val cause = job.failureReason ?: tr("export.failure.unknown")
        val parts = if (job.encoderFailure) {
            listOf(
                tr("export.switch.text", "name" to File(job.outputPath).name, "encoder" to ExportFailureAdvice.encoderName(job)),
                tr("export.switch.again"),
                tr("export.switch.back", "encoder" to ExportFailureAdvice.encoderName(job)),
            )
        } else {
            listOfNotNull(cause, job.failureSteps?.let { "**" + tr("export.help.title") + "**\n" + it })
        }
        val detail = job.failureDetail?.let { "**" + tr("export.help.technical") + "**\n" + it }
        val message = (parts + listOfNotNull(detail)).joinToString("\n\n")

        val retry = ExportFailureAdvice.canRetry(job)
        val report = onReportFailure
        val buttons = buildList {
            if (report != null) add(tr("export.failure.report") to { report(job) })
            add(tr("common.close") to {})
            if (retry) add(tr("export.failure.again") to { retryFailed(job) })
        }
        // With no known cause, the report is the best next step. In all other cases it is a new try.
        val reportFirst = report != null && ExportFailureAdvice.isUnexpected(job) && !job.encoderFailure
        val clicked = dialogs.showErrorChoice(
            this,
            message,
            tr(if (job.encoderFailure) "export.switch.title" else "export.error.failed"),
            buttons.map { it.first },
            primary = if (reportFirst) 0 else buttons.lastIndex,
            cancel = if (report != null) 1 else 0,
        )
        buttons.getOrNull(clicked)?.second?.invoke()
    }

    /** The next exports use the software encoder. The render queue changes the waiting exports itself. */
    private fun selectSoftwareEncoder() {
        settingsPreferences.saveAlwaysSoftware(true)
        qualityPanel.reloadEncoderSetting()
    }

    /** The user changed the encoder option in Settings. */
    fun onEncoderSettingChanged() = qualityPanel.reloadEncoderSetting()

    /** Adds the failed [job] to the queue again. */
    private fun retryFailed(job: RenderJob) {
        if (newExportRefused) {
            onNewExportRefused?.invoke()
            return
        }
        val again = ExportFailureAdvice.retryCopy(job)
        if (!confirmDiskSpace(again)) return
        exportsTable.removeFailed(job.id)
        renderService.enqueue(again)
    }

    /** While an export runs: the user can continue to edit, and more exports go into a queue. */
    private fun showExportQueueHint() {
        if (!isShowing) return
        hints.show(HintId.EXPORT_QUEUE, exportsTable.activeExportRow, EXPORT_QUEUE_HINT, HintBalloon.Placement.ABOVE)
    }

    private fun cancelActiveExport() {
        if (dialogs.confirm(
                this,
                if (lastSnapshot?.current?.separateVideos != null) tr("export.cancelCurrent.separate") else tr("export.cancelCurrent.question"),
                tr("export.cancel"),
                confirmLabel = tr("export.cancel"),
                cancelLabel = tr("export.cancelCurrent.keep"),
                destructive = true,
            )
        ) {
            renderService.cancelCurrent()
        }
    }

    fun setProjectManifest(path: String?) {
        manifestPath = path
        showLeftCard()
        refreshSourceInfo()
        updatePointsSummary()
        updateFavoriteOnlyAvailability()
        updateInitButtonState()
        updateScoreboardDefault()
        updateCommentsDefault()
        updateServeClipsDefault()
        updatePointFilter(projectChanged = true)
        updateVideoLanguage()
    }

    /** Shows the video language of the project: the saved language, or the app language (B-11 E5-T1). */
    private fun updateVideoLanguage() {
        videoLanguageRow.language = ProjectVideoLanguage.read(manifestPath)
    }

    /** The project keeps the language that the user selects, so that a new export makes the same video. */
    private fun onVideoLanguageSelected(language: AppLanguage) {
        val path = manifestPath ?: return
        try {
            ProjectVideoLanguage.save(path, language)
        } catch (t: Throwable) {
            logger.warn(t) { "Cannot save the video language of $path" }
            showReportableError(ErrorTexts.of(t), tr("export.videoLanguage.saveFailed"))
        }
    }

    /** The export settings need an open project. Without a project, the left column shows a notice. */
    private fun showLeftCard() {
        val card = if (manifestPath.isNullOrBlank()) LEFT_NO_PROJECT else LEFT_SETTINGS
        (leftCards.layout as CardLayout).show(leftCards, card)
    }

    private fun idleTrimSelected(): Boolean = !fullVideoCard.isSelected

    /** The length of a full video export: the trimmed part of the source (B-62). */
    private fun fullVideoDurationMs(): Long? {
        val source = sourceInfo.durationMs
        val trim = org.litvin.export.ExportTrim.of(adjustments.get(), source) ?: return source
        return trim.durationMs(source)
    }

    private fun favoriteOnlySelected(): Boolean = favoritesCard.isSelected

    private fun onContentChanged() {
        updateServeClipsVisibility()
        updatePointFilterAvailability()
        updateSetSummariesState()
        updateOutputDuration()
        updateInitButtonState()
        updateFooter()
    }

    /** The footer shows the estimated file size, the content and the video settings of the next export. */
    private fun updateFooter() {
        val content = RenderFormatting.formatCutMode(idleTrim = idleTrimSelected(), favoriteOnly = favoriteOnlySelected())
        val filtered = if (idleTrimSelected() && pointFilterSelected().isActive) tr("export.filter.active") else ""
        footer.show(
            qualityPanel.selectedSize(),
            listOf(content, filtered, qualityPanel.selectedVideoSummary()).filter { it.isNotEmpty() }.joinToString(" · "),
        )
    }

    /** Starts an export. [separateVideos] writes each point to its own file in a new folder (B-91). */
    private fun onInitializeRender(separateVideos: Boolean = false) {
        if (newExportRefused) {
            onNewExportRefused?.invoke()
            return
        }
        val readiness = initializationReadiness()
        if (!readiness.enabled) {
            dialogs.showWarning(
                this,
                readiness.disabledReason ?: tr("export.readiness.notNow"),
                INIT_BLOCKED_TITLE,
            )
            updateFavoriteOnlyAvailability()
            updateInitButtonState()
            return
        }

        // Resolve manifest and source video
        val manifestPath = this.manifestPath
        val manifest = try {
            if (manifestPath.isNullOrBlank()) null else ManifestIO.read(manifestPath)
        } catch (t: Throwable) {
            showReportableError(ErrorTexts.of(t), tr("export.error.manifest"))
            return
        }
        // A match of several files (B-49) exports its EDL file, and needs all its files.
        val source = manifestPath?.let { path -> manifest?.let { ProjectSource.mediaPath(path, it) } }
        if (source.isNullOrBlank() || !SourceVideo.of(source).filesExist()) {
            dialogs.showError(this, tr("export.error.selectSource"), tr("points.error.videoMissing.title"))
            return
        }

        val projectDir = if (manifestPath != null) EdlIO.projectDirFromManifest(manifestPath) else null
        val edl = try { if (projectDir != null) EdlIO.readForProjectDir(projectDir) else null } catch (_: Throwable) { null }
        // The points of a detection that are not reviewed: the user chooses before the export starts
        val notReviewed = edl?.points.orEmpty().count { it.auto?.reviewed == false }
        if (notReviewed > 0) {
            when (exportReviewAsk.ask(this, notReviewed, edl?.points.orEmpty().size)) {
                org.litvin.ui.commons.ExportReviewChoice.EXPORT -> Unit
                org.litvin.ui.commons.ExportReviewChoice.REVIEW -> {
                    onGoToReview?.invoke()
                    return
                }
                org.litvin.ui.commons.ExportReviewChoice.CANCEL -> return
            }
        }
        val allValidPoints = ExportPlanner.validateEdl(edl)
        val idleTrim = idleTrimSelected()
        val favoriteOnly = favoriteOnlySelected()
        val clips = currentClips()
        val keeps: List<PointV1> = ExportPlanner.selectedKeepPoints(
            validPoints = allValidPoints,
            idleTrim = idleTrim,
            favoriteOnly = favoriteOnly,
            clips = clips,
        )
        if (favoriteOnly && keeps.isEmpty()) {
            dialogs.showWarning(this, tr("export.favorites.none"), tr("export.favorites.unavailable"))
            updateFavoriteOnlyAvailability()
            updateInitButtonState()
            return
        }
        if (idleTrim && keeps.isEmpty()) {
            if (!dialogs.confirm(this, tr("export.noPoints.question"), tr("export.noPoints"), confirmLabel = tr("export.noPoints.confirm"))) return
        }
        val quality = qualityPanel.selection()
        val target = quality.target
        val presets = ExportPresetsIO.load()
        val selPreset = presets.firstOrNull { it.id == target.presetId } ?: presets[ExportPresetsIO.defaultBalancedIndex(presets)]

        // Choose output path
        val projectName = manifest?.name ?: File(source).nameWithoutExtension
        val contentLabel = ExportPlanner.contentLabel(keeps, favoriteOnly, filtered = clips.filtered)
        val initialDir = settingsPreferences.loadOutputDirectory()
            ?: projectDir?.let { File(it) }
            ?: File(source).parentFile
        if (separateVideos) {
            val parent = filePicker.chooseExportFolder(this, tr("export.separate.folder"), initialDir) ?: return
            // The export always makes a new folder, so it cannot replace a file.
            val folder = SeparateVideos.folder(parent, projectName, contentLabel)
            settingsPreferences.saveOutputDirectory(folder)
            enqueue(planRequest(manifest, source, edl, projectDir, selPreset, quality, folder.absolutePath, null, separateVideos = true), folder)
            return
        }
        val suggestedFile = File(
            initialDir,
            ExportPlanner.suggestFilename(
                projectName = projectName,
                contentLabel = contentLabel,
                presetId = selPreset.id,
                resolutionLabel = target.resolution.label,
            )
        )
        // Ensure extension if user omitted
        val defaultExt = ExportPlanner.outputExtension(selPreset)
        val (chosen, out) = chooseOutputFile(initialDir, suggestedFile, File(source), defaultExt) ?: return
        settingsPreferences.saveOutputDirectory(chosen)

        // The file dialog asked to replace the file that the user selected. Ask here only for a name that the app changed.
        if (out != chosen && out.exists()) {
            if (!dialogs.confirm(
                    this,
                    tr("export.overwrite.question") + "\n\n" + out.path,
                    tr("export.overwrite.title"),
                    confirmLabel = tr("common.overwrite"),
                    destructive = true,
                )
            ) return
        }

        enqueue(
            planRequest(
                manifest = manifest,
                source = source,
                edl = edl,
                projectDir = projectDir,
                preset = selPreset,
                quality = quality,
                outputPath = out.absolutePath,
                // The file dialog or the prompt above asked the user to replace an existing file.
                replaceableOutputModifiedMs = out.takeIf { it.exists() }?.lastModified(),
            ),
            out,
        )
    }

    /** Adds the export of [request] to the queue, and tells the user the name of [out]. */
    private fun enqueue(request: ExportRenderPlanRequest, out: File) {
        val plan = ExportPlanner.buildRenderPlan(request)
        if (!confirmDiskSpace(plan.job)) return
        val queued = hasActiveExports(lastSnapshot)
        renderService.enqueue(plan.job)
        dialogs.showInfo(
            this,
            if (queued) tr("export.queued.text", "name" to out.name) else tr("export.started.text", "name" to out.name),
            if (queued) tr("export.queued") else tr("export.started"),
        )
    }

    /** Asks the user when the disk does not have the space for [job]. The size is an estimate, so the user can continue. */
    private fun confirmDiskSpace(job: RenderJob): Boolean {
        val shortage = diskShortage(job) ?: return true
        return dialogs.confirm(
            this,
            tr(
                "export.disk.text",
                "need" to RenderFormatting.formatSize(shortage.needBytes),
                "free" to RenderFormatting.formatSize(shortage.freeBytes),
                "video" to RenderFormatting.formatSize(shortage.videoBytes),
            ),
            tr("export.disk.title"),
            confirmLabel = tr("export.disk.anyway"),
        )
    }

    /**
     * The plan request of the current settings. The Export button and the Preview button (B-75) use it, so the preview
     * shows the export that the same settings make.
     */
    private fun planRequest(
        manifest: org.litvin.projects.ProjectManifestV1?,
        source: String,
        edl: EdlV1?,
        projectDir: String?,
        preset: org.litvin.ExportPreset,
        quality: ExportQualitySelection,
        outputPath: String,
        replaceableOutputModifiedMs: Long?,
        separateVideos: Boolean = false,
    ): ExportRenderPlanRequest {
        val score = try {
            if (projectDir != null) ScoreIO.readForProjectDir(projectDir) else ScoreV1()
        } catch (_: Throwable) {
            ScoreV1()
        }
        val target = quality.target
        return ExportRenderPlanRequest(
            manifest = manifest,
            sourcePath = source,
            edl = edl,
            score = score,
            preset = preset,
            resolution = target.resolution,
            outputFrameRate = target.frameRate?.ffmpegArgument,
            videoBitrateK = target.bitrateK,
            encoderLabel = quality.encoder.jobLabel,
            idleTrim = idleTrimSelected(),
            favoriteOnly = favoriteOnlySelected(),
            includeScoreboard = scoreboardCheck.isSelected,
            includeComments = commentsCheck.isSelected,
            outputPath = outputPath,
            replaceableOutputModifiedMs = replaceableOutputModifiedMs,
            sourceDurationMs = sourceInfo.durationMs,
            includeStatsCard = statsCardCheck.isSelected,
            includeSetSummaries = setSummariesCheck.isEnabled && setSummariesCheck.isSelected,
            statsSettings = readCurrentStatsSettings(),
            statsFacts = currentStatsFacts(),
            adjustments = adjustments.get(),
            videoLanguage = videoLanguageRow.language,
            includeServeClips = serveClipsSelected(),
            pointFilter = pointFilterSelected(),
            separateVideos = separateVideos,
        )
    }

    /**
     * Opens the export preview (B-75) with the current settings. The preview window is modal (decision 6), so this
     * function returns after the window closes.
     */
    private fun onPreview() {
        val players = previewPlayers ?: return
        val readiness = initializationReadiness()
        if (!readiness.enabled) {
            dialogs.showWarning(this, readiness.disabledReason ?: tr("export.readiness.notNow"), tr("export.preview.blocked"))
            updateFavoriteOnlyAvailability()
            updateInitButtonState()
            return
        }
        val manifestPath = this.manifestPath
        val manifest = try {
            if (manifestPath.isNullOrBlank()) null else ManifestIO.read(manifestPath)
        } catch (t: Throwable) {
            showReportableError(ErrorTexts.of(t), tr("export.error.manifest"))
            return
        }
        // A match of several files (B-49) exports its EDL file, and needs all its files.
        val source = manifestPath?.let { path -> manifest?.let { ProjectSource.mediaPath(path, it) } }
        if (source.isNullOrBlank() || !SourceVideo.of(source).filesExist()) {
            dialogs.showError(this, tr("export.error.selectSource"), tr("points.error.videoMissing.title"))
            return
        }
        val projectDir = if (manifestPath != null) EdlIO.projectDirFromManifest(manifestPath) else null
        val edl = try { if (projectDir != null) EdlIO.readForProjectDir(projectDir) else null } catch (_: Throwable) { null }
        val quality = qualityPanel.selection()
        val presets = ExportPresetsIO.load()
        val preset = presets.firstOrNull { it.id == quality.target.presetId } ?: presets[ExportPresetsIO.defaultBalancedIndex(presets)]
        val plan = try {
            ExportPlanner.buildRenderPlan(planRequest(manifest, source, edl, projectDir, preset, quality, "", null))
        } catch (t: Throwable) {
            logger.warn(t) { "Export preview: cannot make the plan" }
            showReportableError(ErrorTexts.of(t), tr("export.preview.blocked"))
            return
        }
        val content = RenderFormatting.formatCutMode(idleTrim = idleTrimSelected(), favoriteOnly = favoriteOnlySelected())
        val title = tr("export.preview.title", "content" to content, "resolution" to quality.target.resolution.label)
        val pointToOpen = ExportPreviewWindow(
            owner = SwingUtilities.getWindowAncestor(this),
            player = players(),
            job = plan.job,
            sourceFile = File(source),
            sourceDurationMs = sourceInfo.durationMs,
            points = plan.allValidPoints,
            title = title,
        ).showModal()
        pointToOpen?.let(onOpenPoint)
    }

    /**
     * Asks for the output file. Returns the file that the user selected and the output file with its extension, or
     * null when the user cancels. The export must not replace the source video (B-38 T5): for the source path, the
     * panel shows a message and opens the save dialog again.
     */
    private fun chooseOutputFile(initialDir: File?, suggestedFile: File, source: File, defaultExt: String): Pair<File, File>? {
        var directory = initialDir
        var suggested = suggestedFile
        while (true) {
            val chosen = filePicker.chooseExportDestination(
                parent = this,
                title = tr("export.saveAs"),
                initialDirectory = directory,
                suggestedFile = suggested,
            ) ?: return null
            val out = ExportPlanner.ensureExtension(chosen, defaultExt)
            if (!ExportOutputGuard.isSourceVideo(out, source.path)) return chosen to out
            dialogs.showWarning(this, tr("export.sameAsSource.text", "path" to out.path), tr("export.sameAsSource.title"))
            directory = chosen.parentFile ?: directory
            suggested = File(directory, suggestedFile.name)
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        queueSubscription?.close()
        queueSubscription = null
    }

    /** Reads the size, frame rate, bitrate and duration of the source video with ffprobe. */
    private fun refreshSourceInfo() {
        val sourcePath = try {
            manifestPath?.let { ProjectSource.mediaPath(it) }
        } catch (_: Throwable) {
            null
        }?.takeIf { SourceVideo.of(it).filesExist() }
        if (sourcePath != null && sourcePath == probedSourcePath) return
        probedSourcePath = sourcePath
        sourceInfo = sourcePath
            ?.let { ExportSourceProbe.probe(it, ApplicationLayout.current().ffprobeExecutable) }
            ?: ExportSourceInfo.UNKNOWN
        qualityPanel.setSource(sourceInfo)
    }

    /** The duration of the exported video, for the file size estimates. */
    private fun updateOutputDuration() {
        val validPoints = ExportPlanner.validateEdl(readCurrentProjectEdl())
        val kept = if (idleTrimSelected()) {
            ExportPlanner.selectedKeepPoints(validPoints, idleTrim = true, favoriteOnly = favoriteOnlySelected(), clips = currentClips())
        } else {
            emptyList()
        }
        // Without valid points the export falls back to the full video.
        val durationMs = if (kept.isEmpty()) fullVideoDurationMs() else ExportChunkPlanner.keptDurationMs(kept)
        // The replays add their plays to the video (B-50).
        // A full video export plays only the replays inside the trim (B-62).
        val fullTrim = org.litvin.export.ExportTrim.of(adjustments.get(), sourceInfo.durationMs)
        val fullPoints = validPoints.filter { fullTrim?.keepsReplayAt(it.endMs.toLong()) ?: true }
        val replayMs = (kept.ifEmpty { fullPoints }).sumOf { point ->
            org.litvin.points.Replays.fitTo(point).sumOf { org.litvin.points.Replays.addedMs(it) }
        }
        val cardMs = if (statsCardCheck.isSelected) currentStatsCard()?.durationMs ?: 0L else 0L
        val setCardsMs = if (setSummariesCheck.isEnabled && setSummariesCheck.isSelected) {
            currentSetSummaries().sumOf { it.card.durationMs }
        } else {
            0L
        }
        qualityPanel.setOutputDurationMs(durationMs?.plus(cardMs + setCardsMs + replayMs))
    }

    private fun refreshCompletedFromStore() {
        exportsTable.refreshCompletedFromStore()
    }

    private fun validFavoriteCount(): Int {
        return try {
            loadExportSummary().favoriteCount
        } catch (_: Throwable) {
            0
        }
    }

    private fun updateFavoriteOnlyAvailability() {
        val available = manifestPath != null
        favoritesCard.isEnabled = available
        if (!available && favoritesCard.isSelected) {
            pointsCard.isSelected = true
            lastContentCard = pointsCard
        }
        favoritesCard.toolTipText = when {
            !available -> tr("export.favorites.tooltip.noProject")
            validFavoriteCount() > 0 -> tr("export.favorites.tooltip")
            else -> tr("export.favorites.tooltip.none")
        }
    }

    private fun hasAnyScoredPoints(): Boolean {
        return try {
            readCurrentProjectScore().outcomes.values.any { it == Outcome.P1 || it == Outcome.P2 }
        } catch (_: Throwable) {
            false
        }
    }

    private fun updateScoreboardDefault() {
        scoreboardCheck.isSelected = hasAnyScoredPoints()
    }

    /** Selects the checkbox if the project has comments. A saved choice of the user has priority. */
    private fun updateCommentsDefault() {
        val saved = currentProjectDir()?.let(settingsPreferences::loadIncludeComments)
        commentsCheck.isSelected = saved ?: hasAnyComments()
    }

    /**
     * Selects the checkbox if the project has a statistics card. A saved choice of the user has priority.
     * The note shows how long the card is, or why the export has no card.
     */
    private fun updateStatsCardDefault() {
        val card = currentStatsCard()
        statsCardCheck.setNote(
            when {
                card != null -> tr("export.statsCard.note", "seconds" to card.durationMs / 1000, "count" to card.pages.size)
                hasAnyScoredPoints() -> tr("export.note.noStatistics")
                else -> tr("stats.empty.noScoredPoints")
            },
        )
        val saved = currentProjectDir()?.let(settingsPreferences::loadIncludeStatsCard)
        statsCardCheck.isSelected = card != null && (saved ?: true)
        updateOutputDuration()
    }

    /** The facts of the Advanced detection of the current project (paid app only), or null. A bad file gives null. */
    private fun currentStatsFacts(): org.litvin.stats.DetectionFacts? {
        if (!org.litvin.shared.util.Edition.isPaid) return null
        val dir = currentProjectDir() ?: return null
        return runCatching { org.litvin.stats.DetectionFacts.forProject(java.io.File(dir)) }
            .onFailure { logger.warn(it) { "Export: cannot read the detection facts" } }
            .getOrNull()
    }

    /** The statistics card of the current project at 1080p, or null when the export cannot have a card. */
    private fun currentStatsCard(): StatsCardVideo? = try {
        StatsCardVideo.of(readCurrentProjectEdl(), readCurrentProjectScore(), readCurrentStatsSettings(), 1920, 1080, currentStatsFacts())
    } catch (t: Throwable) {
        logger.warn(t) { "Export: cannot make the statistics card" }
        null
    }

    /** Selects the checkbox from the saved choice of the user. Set summaries are off by default. */
    private fun updateSetSummariesDefault() {
        val saved = currentProjectDir()?.let(settingsPreferences::loadIncludeSetSummaries)
        setSummariesCheck.isSelected = saved ?: false
        updateSetSummariesState()
        updateOutputDuration()
    }

    /**
     * Enables the checkbox when the selected content has at least one set card.
     * The note shows how long the set cards are, or why the export has no set cards.
     * A table tennis project has a card for each game, so the texts say "game" (TT-8).
     */
    private fun updateSetSummariesState() {
        val summaries = currentSetSummaries()
        val games = readCurrentProjectScore().sport.usesRallyScoring
        setSummariesCheck.changeLabel(if (games) tr("export.include.gameSummaries") else tr("export.include.setSummaries"))
        setSummariesCheck.toolTipText = if (games) tr("export.include.gameSummaries.tooltip") else tr("export.include.setSummaries.tooltip")
        setSummariesCheck.isEnabled = summaries.isNotEmpty()
        setSummariesCheck.setNote(
            when {
                !idleTrimSelected() -> tr("export.setSummaries.onlyPoints")
                summaries.isNotEmpty() -> {
                    val seconds = summaries.sumOf { it.card.durationMs } / 1000
                    if (games) {
                        tr("export.gameSummaries.note", "count" to summaries.size, "seconds" to seconds)
                    } else {
                        tr("export.setSummaries.note", "count" to summaries.size, "seconds" to seconds)
                    }
                }
                !hasAnyScoredPoints() -> tr("stats.empty.noScoredPoints")
                currentStatsCard() == null -> tr("export.note.noStatistics")
                games -> tr("export.gameSummaries.noGame")
                else -> tr("export.setSummaries.noSet")
            },
        )
    }

    /** The set cards of the selected content at 1080p. A full video export has no set cards. */
    private fun currentSetSummaries(): List<SetSummaryCard> = try {
        if (!idleTrimSelected()) {
            emptyList()
        } else {
            val edl = readCurrentProjectEdl()
            val kept = ExportPlanner.selectedKeepPoints(
                ExportPlanner.validateEdl(edl),
                idleTrim = true,
                favoriteOnly = favoriteOnlySelected(),
                clips = currentClips(),
            )
            ExportPlanner.setSummaryCards(edl, readCurrentProjectScore(), readCurrentStatsSettings(), kept, 1920, 1080)
        }
    } catch (t: Throwable) {
        logger.warn(t) { "Export: cannot make the set cards" }
        emptyList()
    }

    private fun readCurrentStatsSettings(): StatsSettingsV1 = try {
        currentProjectDir()?.let(StatsIO::readForProjectDir) ?: StatsSettingsV1()
    } catch (t: Throwable) {
        logger.warn(t) { "Export: cannot read stats.json" }
        StatsSettingsV1()
    }

    private fun hasAnyComments(): Boolean =
        readCurrentProjectEdl()?.comments.orEmpty().any { it.text.isNotBlank() }

    private fun currentProjectDir(): String? {
        val mp = manifestPath
        if (mp.isNullOrBlank()) return null
        return try {
            EdlIO.projectDirFromManifest(mp)
        } catch (_: Throwable) {
            null
        }
    }

    private fun loadExportSummary() = ExportPlanner.summarize(readCurrentProjectEdl(), currentClips())

    /**
     * True when the option "Include serve faults and lets" is on. The tile visibility does not change this value, so
     * that the counts of "Only points" and "Only favorites" stay the same when the user selects "Full video".
     */
    private fun serveClipsSelected(): Boolean = serveClipsAvailable && serveClipsCheck.isSelected

    /** Shows the option only for a project in advanced mode, and not for a full video export. */
    private fun updateServeClipsVisibility() {
        val visible = serveClipsAvailable && idleTrimSelected()
        if (serveClipsCheck.isVisible == visible) return
        serveClipsCheck.isVisible = visible
        serveClipsCheck.parent?.revalidate()
        serveClipsCheck.parent?.repaint()
    }

    /** The clips that "Only points" and "Only favorites" keep: the serve clips (B-68) and the point filter (B-69). */
    private fun currentClips(): ExportClips =
        ExportClips.of(readCurrentProjectEdl(), readCurrentProjectScore(), serveClipsSelected(), pointFilterSelected())

    /**
     * The point filter (B-69). Only a project in advanced mode has it. A full video export keeps the filter, so that the
     * counts of "Only points" and "Only favorites" stay the same.
     */
    private fun pointFilterSelected(): PointFilter = if (serveClipsAvailable) pointFilter.filter else PointFilter.NONE

    /** Shows the filter buttons on the content cards only for a project in advanced mode. */
    private fun updatePointFilterAvailability() {
        if (pointFilter.available == serveClipsAvailable) return
        pointFilter.available = serveClipsAvailable
        listOf(pointsCard, favoritesCard).forEach {
            it.revalidate()
            it.repaint()
        }
        contentCards.revalidate()
    }

    /**
     * Shows the side names on the player chips. The filter is not saved: a new project starts with an empty filter.
     * Call it after [updateServeClipsDefault], which finds out if the project is in advanced mode.
     */
    private fun updatePointFilter(projectChanged: Boolean) {
        if (projectChanged) pointFilter.clear()
        val score = readCurrentProjectScore()
        pointFilter.setPlayers(score.player1Name, score.player2Name)
        updatePointFilterAvailability()
        updatePointsSummary()
        onContentChanged()
    }

    private fun onPointFilterChanged() {
        // The badge of a filter button changes the width of the button.
        listOf(pointsCard, favoritesCard).forEach {
            it.revalidate()
            it.repaint()
        }
        updatePointsSummary()
        onContentChanged()
    }

    /**
     * Shows the option "Include serve faults and lets" for a project in advanced mode (B-68). A project with no choice
     * gets the default of More → Settings, and keeps it. Thus a later change of the default changes only new projects.
     */
    private fun updateServeClipsDefault() {
        val dir = currentProjectDir()
        serveClipsAvailable = dir != null && readCurrentProjectScore().isAdvanced
        updateServeClipsVisibility()
        if (dir == null) return
        val saved = settingsPreferences.loadIncludeServeClips(dir)
        val include = saved ?: settingsPreferences.loadServeClipsDefault().also { settingsPreferences.saveIncludeServeClips(dir, it) }
        serveClipsCheck.isSelected = include
        updatePointsSummary()
        onContentChanged()
    }

    private fun readCurrentProjectEdl(): EdlV1? {
        val projectDir = currentProjectDir()
        if (projectDir == null) {
            logger.info { "Export summary: no project directory (manifestPath=$manifestPath)" }
            return null
        }
        return try {
            EdlIO.readForProjectDir(projectDir).also {
                logger.info { "Export summary: read ${it.points.size} points from ${EdlIO.edlFilePath(projectDir)}" }
            }
        } catch (t: Throwable) {
            logger.warn(t) { "Export summary: failed to read EDL from ${EdlIO.edlFilePath(projectDir)}" }
            null
        }
    }

    private fun readCurrentProjectScore(): ScoreV1 {
        val projectDir = currentProjectDir()
        return try {
            if (projectDir != null) ScoreIO.readForProjectDir(projectDir) else ScoreV1()
        } catch (t: Throwable) {
            logger.warn(t) { "Export summary: failed to read score for $projectDir" }
            ScoreV1()
        }
    }

    /** The note of the Scoreboard tile tells why the video cannot have a scoreboard: no points, or no point with a winner. */
    private fun showScoreboardNote(summary: ExportPointSummary?) {
        scoreboardCheck.setNote(
            when {
                summary == null -> ""
                summary.pointCount == 0 -> tr("export.noPoints")
                !hasAnyScoredPoints() -> tr("stats.empty.noScoredPoints")
                else -> ""
            },
        )
    }

    private fun updatePointsSummary() {
        val summary = try {
            if (manifestPath == null) null else loadExportSummary()
        } catch (_: Throwable) {
            null
        }
        contentCards.show(summary, fullVideoDurationMs().takeIf { manifestPath != null })
        showScoreboardNote(summary)
        updateFavoriteOnlyAvailability()
        updateOutputDuration()
        updateFooter()
    }

    // Task 3.15 — Read project context and prerequisites for the start button
    private fun initializationReadiness(): ExportReadiness = try {
        val mp = manifestPath
        val manifest = try { mp?.let(ManifestIO::read) } catch (_: Throwable) { null }
        val validPoints = if (mp.isNullOrBlank()) {
            emptyList()
        } else {
            val projectDir = EdlIO.projectDirFromManifest(mp)
            ExportPlanner.validateEdl(try { EdlIO.readForProjectDir(projectDir) } catch (_: Throwable) { null })
        }
        ExportPlanner.initializationReadiness(
            hasProject = !mp.isNullOrBlank(),
            sourceVideoExists = manifest?.let(ProjectSource::files)?.let { it.isNotEmpty() && it.all { f -> File(f).isFile } } == true,
            idleTrim = idleTrimSelected(),
            favoriteOnly = favoriteOnlySelected(),
            validPoints = validPoints,
            clips = currentClips(),
        )
    } catch (_: Throwable) {
        ExportReadiness(false, tr("export.readiness.error"))
    }

    // The button stays clickable even when an export cannot start; clicking it explains why.
    private fun updateInitButtonState() {
        val readiness = initializationReadiness()
        initButton.isEnabled = true
        initButton.toolTipText = readiness.disabledReason ?: INIT_BUTTON_TOOLTIP
        initButton.accessibleContext.accessibleDescription = readiness.disabledReason
        updateMenuButton(readiness)
    }

    /**
     * Shows the arrow of the start button only when separate videos make sense (B-91): the export has only points, and it
     * has more than one of them.
     */
    private fun updateMenuButton(readiness: ExportReadiness) {
        val visible = readiness.enabled && idleTrimSelected() && ExportPlanner.selectedKeepPoints(
            ExportPlanner.validateEdl(readCurrentProjectEdl()),
            idleTrim = true,
            favoriteOnly = favoriteOnlySelected(),
            clips = currentClips(),
        ).size >= SeparateVideos.MIN_POINTS
        if (menuButton.isVisible == visible) return
        menuButton.isVisible = visible
        initButton.joined = visible
        footer.revalidate()
        footer.repaint()
    }

    /** "Start export" when nothing runs, "Enqueue export" when an export runs or waits in the queue. */
    private fun updateStartButtonText(snapshot: ActiveQueueSnapshot?) {
        val text = if (hasActiveExports(snapshot)) ENQUEUE_EXPORT else START_EXPORT
        if (initButton.text != text) {
            initButton.text = text
            footer.revalidate()
            footer.repaint()
        }
    }

    private fun hasActiveExports(snapshot: ActiveQueueSnapshot?): Boolean = activeCount(snapshot) > 0

    private fun activeCount(snapshot: ActiveQueueSnapshot?): Int = snapshot?.activeCount ?: 0

    private companion object {
        const val LEFT_WIDTH = 440
        const val LEFT_SETTINGS = "settings"
        const val LEFT_NO_PROJECT = "no-project"
        val START_EXPORT: String get() = tr("export.start")
        val ENQUEUE_EXPORT: String get() = tr("export.enqueue")
        val INIT_BUTTON_TOOLTIP: String get() = tr("export.start.tooltip")
        val EXPORT_QUEUE_HINT: String get() = tr("export.hint.queue")
        val INIT_BLOCKED_TITLE: String get() = tr("export.start.blocked")
    }
}

/** The bottom of the left column: the estimated file size and the settings on the left, the start button on the right. */
/** The left column when no project is open. The export table on the right still shows all exports. */
private class NoProjectNotice : JPanel(GridBagLayout()) {
    init {
        name = "export-no-project"
        isOpaque = false
        val text = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            add(line(tr("export.noProject"), ExportUi.font(16f, ExportUi.Weight.BOLD), Palette.FG))
            add(Box.createVerticalStrut(8))
            add(line(tr("export.noProject.text"), ExportUi.font(13f), Palette.FG_2))
        }
        add(text, GridBagConstraints().apply {
            fill = GridBagConstraints.HORIZONTAL
            weightx = 1.0
            insets = Insets(0, 20, 0, 20)
        })
    }

    // The label fills the width of the column, so that the text has room and does not clip.
    private fun line(text: String, font: Font, color: Color) = JLabel(text, SwingConstants.CENTER).apply {
        this.font = font
        foreground = color
        alignmentX = CENTER_ALIGNMENT
        maximumSize = Dimension(Int.MAX_VALUE, preferredSize.height)
    }
}

/**
 * The footer of the settings: the size and the settings of the next export, and the start button. With [preview], the
 * size and the settings are on top, and the Preview button (B-75) is left of the start button in a row under them.
 * [menu] is the arrow at the right side of the start button (B-91). It is not always visible.
 */
private class ExportFooter(
    private val button: StartExportButton,
    private val menu: ExportMenuButton,
    private val preview: JComponent? = null,
) : JPanel(null) {
    private val sizeText = WrapText("", ExportUi.font(16f, ExportUi.Weight.BOLD), Palette.FG, lineHeight = 1.45f).apply {
        name = "export-footer-size"
    }
    private val detailText = WrapText("", ExportUi.font(12f), Palette.FG_2, lineHeight = 1.45f).apply {
        name = "export-footer-summary"
    }
    private val summary = Stack(0).apply {
        add(sizeText)
        add(detailText)
    }

    init {
        isOpaque = true
        background = BACKGROUND
        add(summary)
        add(button)
        add(menu)
        preview?.let { add(it) }
    }

    /** Shows the size, for example "~9.72 GB", and the settings, for example "Only points · 4K · 60 fps". */
    fun show(size: String, details: String) {
        sizeText.setText(if (size == tr("export.unknown")) tr("export.sizeUnknown") else size, ExportUi.font(16f, ExportUi.Weight.BOLD), Palette.FG)
        detailText.setText(details, ExportUi.font(12f), Palette.FG_2)
        revalidate()
        repaint()
    }

    private fun menuWidth() = if (menu.isVisible) ExportMenuButton.WIDTH_PX else 0

    /** The width of the start button and its arrow. A long text makes the start button wider, so that it is not cut. */
    private fun buttonsWidth() = maxOf(BUTTON_WIDTH, if (menu.isVisible) button.naturalWidth() + menuWidth() else 0)

    private fun placeButtons(y: Int, h: Int) {
        val x = width - PAD_X - buttonsWidth()
        button.setBounds(x, y, buttonsWidth() - menuWidth(), h)
        menu.setBounds(width - PAD_X - menuWidth(), y, menuWidth(), h)
    }

    private fun summaryWidth() = if (preview != null) {
        (width - PAD_X * 2).coerceAtLeast(0)
    } else {
        (width - PAD_X * 2 - GAP - buttonsWidth()).coerceAtLeast(0)
    }

    override fun getPreferredSize(): Dimension {
        val summaryHeight = summary.heightForWidth(if (width > 0) summaryWidth() else if (preview != null) 400 else 176)
        if (preview != null) {
            return Dimension(440, PAD_TOP + summaryHeight + ROW_GAP + button.preferredSize.height + PAD_BOTTOM)
        }
        return Dimension(440, PAD_TOP + maxOf(summaryHeight, button.preferredSize.height) + PAD_BOTTOM)
    }

    override fun doLayout() {
        val w = summaryWidth()
        val summaryHeight = summary.heightForWidth(w)
        val buttonHeight = button.preferredSize.height
        if (preview != null) {
            summary.setBounds(PAD_X, PAD_TOP, w, summaryHeight)
            val rowTop = PAD_TOP + summaryHeight + ROW_GAP
            placeButtons(rowTop, buttonHeight)
            preview.setBounds(PAD_X, rowTop, (button.x - GAP - PAD_X).coerceAtLeast(0), buttonHeight)
            return
        }
        val inner = height - PAD_TOP - PAD_BOTTOM
        summary.setBounds(PAD_X, PAD_TOP + (inner - summaryHeight) / 2, w, summaryHeight)
        placeButtons(PAD_TOP + (inner - buttonHeight) / 2, buttonHeight)
    }

    override fun paintComponent(g: Graphics) {
        super.paintComponent(g)
        val g2 = ExportUi.smooth(g)
        try {
            g2.color = Palette.LINE
            g2.fillRect(0, 0, width, 1)
            if (!button.blocked) {
                StartExportButton.paintGlow(g2, button.x, button.y, button.width + menuWidth(), button.height)
            }
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val PAD_X = 20
        const val PAD_TOP = 12
        const val PAD_BOTTOM = 14
        const val GAP = 14
        const val BUTTON_WIDTH = 210
        const val ROW_GAP = 10
        val BACKGROUND get() = Palette.PANEL
    }
}
