package org.litvin.ui.tabs.projects.presenter

import org.litvin.media.SourceFormats
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.Sport
import org.litvin.i18n.tr

interface ProjectsView {
    fun render(state: ProjectsViewState)
    fun renderEffect(effect: ProjectsViewEffect) {}
}

interface ProjectsPresenter {
    fun attach(view: ProjectsView)
    fun detach()
    fun onActivated()
    fun onDeactivated()
    fun onIntent(intent: ProjectsIntent)
}

data class ProjectsViewState(
    val currentProject: ProjectCardState? = null,
    val visibleProjects: List<ProjectCardState> = emptyList(),
    val currentPage: Int = 1,
    val totalPages: Int = 1,
    val canGoPrevious: Boolean = false,
    val canGoNext: Boolean = false,
    val isPaginationVisible: Boolean = false,
    val emptyListMessage: String = tr("projects.empty.text"),
)

data class ProjectCardState(
    val path: String,
    val name: String,
    val secondary: String,
    val id: String = path,
    /** Null until the presenter loads the figures of the project. */
    val stats: ProjectStatsState? = null,
    /** All video files of the project in play order (B-49). A project of one file can have an empty list. */
    val videoPaths: List<String> = emptyList(),
) {
    /** False when the project has no video yet. Then [secondary] is the path of the project file. */
    val hasVideo: Boolean get() = secondary != path

    /** True when the project has several video files (B-49). */
    val hasSeveralVideos: Boolean get() = videoPaths.size > 1

    /** The video files to show. A project of one file without [videoPaths] shows [secondary]. */
    val shownVideoPaths: List<String> get() = videoPaths.ifEmpty { listOfNotNull(secondary.takeIf { hasVideo }) }
}

/** Display text for the columns of the projects table. */
data class ProjectStatsState(
    val duration: String,
    val fileSize: String,
    /** The number of points. */
    val points: String,
    val favoritePoints: String,
    /** A message for the user when the video file is not on the disk. Null when the video is available. */
    val videoMissingMessage: String? = null,
    /** The number of [favoritePoints], for the color of the star. */
    val favoriteCount: Int = 0,
    /** The name of the sport, for example "Padel". */
    val sport: String = Sport.TENNIS.title,
)

sealed class ProjectsIntent {
    object ImportNewMatch : ProjectsIntent()
    /** The user selected the video files of a new match. Several files are the parts of one match (B-49). */
    data class SourceVideoSelected(val paths: List<String>) : ProjectsIntent() {
        constructor(path: String) : this(listOf(path))
        val path: String get() = paths.first()
    }
    data class CreateProject(
        val name: String,
        val sourceVideoPath: String,
        val sport: Sport = Sport.TENNIS,
        val rules: MatchRulesV1 = sport.defaultRules(),
        /** All video files of the match in play order (B-49). The first is [sourceVideoPath]. */
        val sourceVideoPaths: List<String> = listOf(sourceVideoPath),
        /** A150: the user clicked "Create and detect points": the detection starts after the project opens. */
        val startDetection: Boolean = false,
    ) : ProjectsIntent()
    data class OpenProject(val manifestPath: String) : ProjectsIntent()
    data class RenameProject(val manifestPath: String, val name: String) : ProjectsIntent()

    /** The user confirmed the deletion. */
    data class DeleteProject(val manifestPath: String) : ProjectsIntent()
    data class MissingSourceVideoSelected(val manifestPath: String, val sourceVideoPath: String) : ProjectsIntent()
    data class GoToPage(val page: Int) : ProjectsIntent()
}

sealed class ProjectsViewEffect {
    data class ChooseSourceVideo(val initialDirectory: String?) : ProjectsViewEffect()

    /**
     * Asks the user to confirm or change the name, the video, and the sport of the new project.
     * [sport] is the sport of the last new project. [lastRules] has the rules of the last new project of each sport
     * that has a rules group (padel). A sport that is not in the map uses its default rules.
     */
    data class ConfirmNewProject(
        val name: String,
        val sourceVideoPath: String,
        val sport: Sport = Sport.TENNIS,
        val lastRules: Map<Sport, MatchRulesV1> = emptyMap(),
        /** All video files of the match, sorted by name (B-49). The first is [sourceVideoPath]. */
        val sourceVideoPaths: List<String> = listOf(sourceVideoPath),
    ) : ProjectsViewEffect()
    data class ChooseMissingSourceVideo(
        val manifestPath: String,
        val projectName: String,
        val initialDirectory: String?,
    ) : ProjectsViewEffect()

    /**
     * The video of the project is not at [oldPath]. Asks the user to locate the video. The chooser opens in
     * [initialDirectory].
     */
    data class LocateMovedSourceVideo(
        val manifestPath: String,
        val projectName: String,
        val oldPath: String,
        val initialDirectory: String?,
    ) : ProjectsViewEffect()

    /** The project opened. [startDetection] (A150): the detection of the new project starts on the Points tab. */
    data class ProjectOpened(val manifestPath: String, val startDetection: Boolean = false) : ProjectsViewEffect()

    /**
     * The video files of the new project have different formats (B-49). The app does not support the [differences] yet.
     * [report] has the format of each file, for a feedback report.
     */
    data class ShowFormatWarning(
        val projectName: String,
        val report: String,
        val differences: List<SourceFormats.Difference> = emptyList(),
    ) : ProjectsViewEffect()

    /** A message box. [warning] is true for an action that the app cannot do now, when nothing failed. */
    data class ShowError(val title: String, val message: String, val warning: Boolean = false) : ProjectsViewEffect()
}
