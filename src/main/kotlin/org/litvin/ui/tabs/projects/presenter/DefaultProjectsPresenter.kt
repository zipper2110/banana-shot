package org.litvin.ui.tabs.projects.presenter

import org.litvin.projects.CreatedProject
import org.litvin.projects.ProjectSource
import org.litvin.ui.commons.ErrorTexts
import org.litvin.i18n.DisplayFormats
import org.litvin.analytics.Analytics
import org.litvin.analytics.AnalyticsEvent
import org.litvin.analytics.DisabledAnalytics
import org.litvin.export.RenderFormatting
import org.litvin.projects.NewProjectRules
import org.litvin.projects.ProjectStats
import org.litvin.projects.ProjectSummary
import org.litvin.projects.ProjectsRepository
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.Sport
import org.litvin.app.PreferencesProvider
import java.awt.EventQueue
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.prefs.Preferences
import org.litvin.i18n.tr

class DefaultProjectsPresenter(
    private val repository: ProjectsRepository,
    private val preferences: Preferences = PreferencesProvider.production().node(PreferencesProvider.PROJECTS),
    private val ioExecutor: Executor = Executors.newSingleThreadExecutor(),
    private val analytics: Analytics = DisabledAnalytics,
) : ProjectsPresenter {
    private val pageSize = 10
    private val stateLock = Any()

    private var view: ProjectsView? = null
    private var currentProject: ProjectCardState? = null
    private var recents: List<ProjectCardState> = emptyList()
    private var currentPage: Int = 1

    // The presenter keeps old figures during a reload. Thus the table does not flash empty cells.
    private val stats = mutableMapOf<String, ProjectStatsState>()

    override fun attach(view: ProjectsView) {
        this.view = view
        renderState()
    }

    override fun detach() {
        view = null
    }

    override fun onActivated() {
        refreshRecents()
    }

    override fun onDeactivated() {
        // No media or timers to pause for the Projects tab.
    }

    override fun onIntent(intent: ProjectsIntent) {
        when (intent) {
            ProjectsIntent.ImportNewMatch -> emitEffect(ProjectsViewEffect.ChooseSourceVideo(lastVideoDir()))
            is ProjectsIntent.SourceVideoSelected -> confirmNewProject(intent.paths)
            is ProjectsIntent.CreateProject -> createProject(intent)
            is ProjectsIntent.OpenProject -> openProject(intent.manifestPath)
            is ProjectsIntent.RenameProject -> renameProject(intent.manifestPath, intent.name)
            is ProjectsIntent.DeleteProject -> deleteProject(intent.manifestPath)
            is ProjectsIntent.MissingSourceVideoSelected -> openProject(intent.manifestPath, intent.sourceVideoPath)
            is ProjectsIntent.GoToPage -> goToPage(intent.page)
        }
    }

    private fun refreshRecents() {
        runIo(tr("projects.error.load")) {
            val refreshed = repository.getRecents().map { it.toCardState() }
            synchronized(stateLock) {
                recents = refreshed
                currentPage = 1
            }
            renderState()
            loadVisibleStats()
        }
    }

    private fun confirmNewProject(selectedPaths: List<String>) {
        // Several files are the parts of one match. They play in the order of their names (B-49).
        val paths = NewProjectRules.sortedVideoPaths(selectedPaths.filter { it.isNotBlank() })
        val sourceVideoPath = paths.firstOrNull() ?: return
        rememberVideoDir(sourceVideoPath)
        emitEffect(
            ProjectsViewEffect.ConfirmNewProject(
                name = NewProjectRules.suggestedName(sourceVideoPath),
                sourceVideoPath = sourceVideoPath,
                sport = lastSport(),
                lastRules = lastRules(),
                sourceVideoPaths = paths,
            )
        )
    }

    private fun createProject(intent: ProjectsIntent.CreateProject) {
        val name = intent.name
        val sourceVideoPath = intent.sourceVideoPath
        val sourceVideoPaths = intent.sourceVideoPaths.map { it.trim() }.ifEmpty { listOf(sourceVideoPath.trim()) }
        runIo(tr("projects.error.create")) {
            // The dialog also validates. This check stops a request that skips the dialog.
            val error = NewProjectRules.nameError(name) ?: sourceVideoPaths.firstNotNullOfOrNull(NewProjectRules::sourceVideoError)
            if (error != null) {
                emitEffect(ProjectsViewEffect.ShowError(tr("projects.error.create"), error))
                return@runIo
            }
            rememberVideoDir(sourceVideoPath)
            rememberMatchSetup(intent.sport, intent.rules)
            var newProject: CreatedProject? = null
            val created = if (sourceVideoPaths.size > 1) {
                repository.createProject(sourceVideoPaths, name.trim(), intent.sport, intent.rules)
                    .also { newProject = it }.summary.toCardState()
            } else {
                repository.createProject(sourceVideoPath.trim(), name.trim(), intent.sport, intent.rules).toCardState()
            }
            analytics.record(AnalyticsEvent.ProjectCreated)
            analytics.record(AnalyticsEvent.SportUsed(intent.sport.analyticsSport()))
            val refreshed = repository.getRecents().map { it.toCardState() }
            synchronized(stateLock) {
                currentProject = created
                recents = refreshed
                currentPage = 1
            }
            renderState()
            emitEffect(ProjectsViewEffect.ProjectOpened(created.path, intent.startDetection && intent.sport.hasDetection))
            newProject?.let { project ->
                project.formatReport?.let { emitEffect(ProjectsViewEffect.ShowFormatWarning(created.name, it, project.formatDifferences)) }
            }
            loadVisibleStats()
        }
    }

    private fun openProject(manifestPath: String, sourceVideoPath: String? = null) {
        if (manifestPath.isBlank()) return
        sourceVideoPath?.let(::rememberVideoDir)
        runIo(tr("projects.error.openFailed")) {
            val manifest = repository.readManifest(manifestPath)
            if (sourceVideoPath.isNullOrBlank() && manifest.sourceVideo.isNullOrBlank()) {
                emitEffect(
                    ProjectsViewEffect.ChooseMissingSourceVideo(
                        manifestPath = manifestPath,
                        projectName = manifest.name,
                        initialDirectory = lastVideoDir(),
                    )
                )
                return@runIo
            }
            if (!sourceVideoPath.isNullOrBlank()) {
                NewProjectRules.sourceVideoError(sourceVideoPath)?.let { error ->
                    emitEffect(ProjectsViewEffect.ShowError(tr("projects.error.open"), error))
                    return@runIo
                }
            }
            // A match of several files (B-49) needs all its files. The user locates one missing file at a time,
            // and the app looks for the other files in its folder.
            val joined = manifest.sourceVideos?.takeIf { it.size > 1 }
            val video = when {
                joined != null -> {
                    val files = if (sourceVideoPath.isNullOrBlank()) joined else ProjectSource.relink(joined, sourceVideoPath)
                    files.firstOrNull { !File(it.path).isFile }?.path ?: files.first().path
                }
                else -> sourceVideoPath?.takeIf { it.isNotBlank() } ?: manifest.sourceVideo.orEmpty()
            }
            if (joined != null && !sourceVideoPath.isNullOrBlank() && !File(video).isFile) {
                // Keep the files that the user located. The next request asks for the other files.
                repository.openProject(manifestPath, sourceVideoPath)
            }
            if (!File(video).isFile) {
                // The other tabs cannot load the project without the video. Thus the project stays closed.
                analytics.record(AnalyticsEvent.VideoOpenFailed)
                emitEffect(
                    ProjectsViewEffect.LocateMovedSourceVideo(
                        manifestPath = manifestPath,
                        projectName = manifest.name,
                        oldPath = video,
                        // The video is often moved together with its folder. Then the old folder is gone.
                        initialDirectory = File(video).parentFile?.takeIf { it.isDirectory }?.absolutePath ?: lastVideoDir(),
                    )
                )
                loadVisibleStats()
                return@runIo
            }

            val opened = repository.openProject(manifestPath, sourceVideoPath).toCardState()
            analytics.record(AnalyticsEvent.ProjectOpened)
            recordSportOf(manifestPath)
            val refreshed = repository.getRecents().map { it.toCardState() }
            synchronized(stateLock) {
                currentProject = opened
                recents = refreshed
                currentPage = 1
            }
            renderState()
            emitEffect(ProjectsViewEffect.ProjectOpened(opened.path))
            loadVisibleStats()
        }
    }

    private fun renameProject(manifestPath: String, name: String) {
        if (manifestPath.isBlank()) return
        runIo(tr("projects.error.rename")) {
            NewProjectRules.nameError(name)?.let { error ->
                emitEffect(ProjectsViewEffect.ShowError(tr("projects.error.rename"), error))
                return@runIo
            }
            val renamed = repository.renameProject(manifestPath, name.trim()).toCardState()
            val refreshed = repository.getRecents().map { it.toCardState() }
            synchronized(stateLock) {
                if (currentProject?.path == manifestPath) currentProject = renamed
                recents = refreshed
            }
            renderState()
            loadVisibleStats()
        }
    }

    private fun deleteProject(manifestPath: String) {
        if (manifestPath.isBlank()) return
        runIo(tr("projects.error.delete")) {
            if (synchronized(stateLock) { currentProject?.path == manifestPath }) {
                emitEffect(ProjectsViewEffect.ShowError(tr("projects.error.deleteOpen"), tr("projects.delete.open"), warning = true))
                return@runIo
            }
            repository.deleteProject(manifestPath)
            val refreshed = repository.getRecents().map { it.toCardState() }
            synchronized(stateLock) {
                recents = refreshed
                stats.remove(manifestPath)
            }
            renderState()
            loadVisibleStats()
        }
    }

    private fun goToPage(page: Int) {
        synchronized(stateLock) {
            currentPage = page.coerceIn(1, totalPages(recents.size))
        }
        renderState()
        runIo(tr("projects.error.load")) { loadVisibleStats() }
    }

    /** Reads the figures of the projects on the current page. Each project that changes causes one render. */
    private fun loadVisibleStats() {
        val paths = synchronized(stateLock) { visibleRange().map { recents[it].path } }
        paths.forEach { path ->
            val loaded = try {
                repository.stats(path)
            } catch (_: Throwable) {
                ProjectStats()
            }.toState()
            val changed = synchronized(stateLock) { stats.put(path, loaded) != loaded }
            if (changed) renderState()
        }
    }

    private fun renderState() {
        val snapshot = synchronized(stateLock) {
            val totalPages = totalPages(recents.size)
            currentPage = currentPage.coerceIn(1, totalPages)
            ProjectsViewState(
                currentProject = currentProject,
                visibleProjects = visibleRange().map { recents[it].let { card -> card.copy(stats = stats[card.path]) } },
                currentPage = currentPage,
                totalPages = totalPages,
                canGoPrevious = currentPage > 1,
                canGoNext = currentPage < totalPages,
                isPaginationVisible = totalPages > 1,
            )
        }
        onEventDispatchThread { view?.render(snapshot) }
    }

    /** Returns the indexes in [recents] of the current page. Call it only with [stateLock]. */
    private fun visibleRange(): IntRange {
        val start = (currentPage.coerceIn(1, totalPages(recents.size)) - 1) * pageSize
        return start until (start + pageSize).coerceAtMost(recents.size)
    }

    private fun emitEffect(effect: ProjectsViewEffect) {
        onEventDispatchThread { view?.renderEffect(effect) }
    }

    private fun runIo(errorTitle: String, block: () -> Unit) {
        ioExecutor.execute {
            try {
                block()
            } catch (t: Throwable) {
                emitEffect(ProjectsViewEffect.ShowError(errorTitle, ErrorTexts.of(t)))
            }
        }
    }

    private fun rememberVideoDir(path: String) {
        val parent = File(path).parentFile?.absolutePath ?: return
        preferences.put(LAST_VIDEO_DIR_KEY, parent)
    }

    private fun lastVideoDir(): String? = preferences.get(LAST_VIDEO_DIR_KEY, null)

    /** Records the sport of the opened project for the analytics. A project without score.json is tennis. */
    private fun recordSportOf(manifestPath: String) {
        val dir = File(manifestPath).absoluteFile.parentFile ?: return
        val sport = runCatching { ScoreIO.readForProjectDir(dir.absolutePath).sport }.getOrDefault(Sport.TENNIS)
        analytics.record(AnalyticsEvent.SportUsed(sport.analyticsSport()))
    }

    /**
     * The next new project starts with the same sport. A project of a sport with a rules group (padel) also keeps its
     * rules for the next project of that sport.
     */
    private fun rememberMatchSetup(sport: Sport, rules: MatchRulesV1) {
        preferences.put(LAST_SPORT_KEY, sport.name)
        LAST_RULES_KEYS[sport]?.let { key -> preferences.put(key, ScoreIO.rulesToJson(rules.normalized())) }
    }

    private fun lastSport(): Sport =
        Sport.entries.firstOrNull { it.name == preferences.get(LAST_SPORT_KEY, null) } ?: Sport.TENNIS

    /**
     * The stored rules of each sport with a rules group. A sport without stored rules is not in the map. Rules that do
     * not fit the sport are not used, for example table tennis rules for padel.
     */
    private fun lastRules(): Map<Sport, MatchRulesV1> = LAST_RULES_KEYS.mapNotNull { (sport, key) ->
        val rules = preferences.get(key, null)?.let(ScoreIO::rulesFromJson)?.takeIf { it.isRallyGames == sport.usesRallyScoring }
        rules?.let { sport to it }
    }.toMap()

    private fun totalPages(itemCount: Int): Int {
        return if (itemCount == 0) 1 else (itemCount + pageSize - 1) / pageSize
    }

    private fun ProjectSummary.toCardState(): ProjectCardState {
        return ProjectCardState(path = path, name = name, secondary = secondary, id = id, videoPaths = videoPaths)
    }

    private fun ProjectStats.toState(): ProjectStatsState {
        return ProjectStatsState(
            duration = durationMs?.let(RenderFormatting::formatDuration) ?: UNKNOWN,
            fileSize = fileSizeBytes?.let(RenderFormatting::formatSize) ?: UNKNOWN,
            points = DisplayFormats.integer(pointCount),
            favoritePoints = DisplayFormats.integer(favoriteCount),
            videoMissingMessage = if (videoMissing) tr("projects.row.videoMissing.tooltip") else null,
            favoriteCount = favoriteCount,
            sport = sport.title,
        )
    }

    private fun onEventDispatchThread(action: () -> Unit) {
        if (EventQueue.isDispatchThread()) {
            action()
        } else {
            EventQueue.invokeLater(action)
        }
    }

    private companion object {
        private const val LAST_VIDEO_DIR_KEY = "lastVideoDir"
        private const val LAST_SPORT_KEY = "lastSport"
        /**
         * The preference keys of the last rules of each sport with a rules group. Table tennis has no rules group
         * since 2026-12-08: a new table tennis project always gets the default rules.
         */
        private val LAST_RULES_KEYS = mapOf(
            Sport.PADEL to "lastPadelRules",
        )
        private const val UNKNOWN = "—"
    }
}

/** The sport for the analytics. The `when` has no else branch, so that a new sport needs a new analytics value. */
private fun Sport.analyticsSport(): AnalyticsEvent.Sport = when (this) {
    Sport.TENNIS -> AnalyticsEvent.Sport.TENNIS
    Sport.PADEL -> AnalyticsEvent.Sport.PADEL
    Sport.BEACH_TENNIS -> AnalyticsEvent.Sport.BEACH_TENNIS
    Sport.TABLE_TENNIS -> AnalyticsEvent.Sport.TABLE_TENNIS
}
