package org.litvin.projects

import org.litvin.media.VideoProblem
import org.litvin.media.SourceFormats
import org.litvin.media.SourceFileProbe
import org.litvin.media.SourceFile
import org.litvin.media.FfprobeSourceFileProbe
import org.litvin.license.ExpiredVersionException
import org.litvin.license.NewWorkGate
import org.litvin.points.EdlIO
import org.litvin.scoring.MatchRulesV1
import org.litvin.scoring.ScoreIO
import org.litvin.scoring.ScoreV1
import org.litvin.scoring.Sport
import java.awt.Desktop
import java.io.File
import java.util.UUID

data class ProjectSummary(
    val path: String,
    val name: String,
    val secondary: String,
    val id: String = path,
    /** All video files of the project in play order (B-49). Empty when the project has no video. */
    val videoPaths: List<String> = emptyList(),
)

/**
 * A new project of several files (B-49). When the app cannot join the files correctly, [formatDifferences] has the
 * differences (B-100), and [formatReport] lists the formats of all files.
 */
data class CreatedProject(
    val summary: ProjectSummary,
    val formatReport: String? = null,
    val formatDifferences: List<SourceFormats.Difference> = emptyList(),
)

interface ProjectsRepository {
    fun projectsRootPath(): String
    fun getRecents(): List<ProjectSummary>
    fun readManifest(path: String): ProjectManifestV1
    fun summarize(path: String): ProjectSummary
    /**
     * Creates a project with the [name] for the video. A suffix such as " (2)" makes the name unique. The project
     * folder gets a correct Windows file name from the name ([NewProjectRules.folderName]).
     */
    fun createProject(sourceVideoPath: String, name: String): ProjectSummary

    /** Creates a project like [createProject]. The score file of the project gets [sport] and [rules]. */
    fun createProject(sourceVideoPath: String, name: String, sport: Sport, rules: MatchRulesV1): ProjectSummary =
        createProject(sourceVideoPath, name)

    /**
     * Creates a project like [createProject] for several video files of one match, in play order (B-49).
     * The files play one after the other as one video.
     */
    fun createProject(sourceVideoPaths: List<String>, name: String, sport: Sport, rules: MatchRulesV1): CreatedProject =
        CreatedProject(createProject(sourceVideoPaths.first(), name, sport, rules))
    fun openProject(path: String, sourceVideoPath: String? = null): ProjectSummary

    /** Changes the name in the manifest. The project folder and the manifest file keep their names. */
    fun renameProject(path: String, name: String): ProjectSummary

    /** Returns the video and point figures of the project. This call can start a slow video probe. */
    fun stats(path: String): ProjectStats = ProjectStats()

    /** Removes the project folder with the points, the scores, and the settings. The source video stays on the disk. */
    fun deleteProject(path: String)
}

class FileProjectsRepository(
    private val projectsRoot: File,
    // The expiry check of the function that opens a project (E7-S2). A new project opens at once, so its creation
    // has the check too.
    private val newWork: NewWorkGate,
    private val durationProbe: VideoDurationProbe = CachingVideoDurationProbe(FfprobeVideoDurationProbe()),
    private val removeFolder: (File) -> Unit = ::moveToTrashOrDelete,
    private val sourceFileProbe: SourceFileProbe = FfprobeSourceFileProbe(),
) : ProjectsRepository {
    private val recentsProvider = RecentsProvider(projectsRoot)

    override fun projectsRootPath(): String = projectsRoot.absolutePath

    override fun getRecents(): List<ProjectSummary> = recentsProvider.current().map(::summarize)

    override fun readManifest(path: String): ProjectManifestV1 = ManifestIO.read(path)

    override fun summarize(path: String): ProjectSummary {
        return try {
            val manifest = ManifestIO.read(path)
            summaryFor(path, manifest)
        } catch (_: Throwable) {
            ProjectSummary(path = path, name = File(path).nameWithoutExtension, secondary = path)
        }
    }

    override fun createProject(sourceVideoPath: String, name: String): ProjectSummary =
        create(listOf(SourceFile(File(sourceVideoPath).absolutePath)), name, score = null)

    override fun createProject(sourceVideoPath: String, name: String, sport: Sport, rules: MatchRulesV1): ProjectSummary =
        create(listOf(SourceFile(File(sourceVideoPath).absolutePath)), name, ScoreV1.newProject(sport, rules))

    override fun createProject(sourceVideoPaths: List<String>, name: String, sport: Sport, rules: MatchRulesV1): CreatedProject {
        if (sourceVideoPaths.size < 2) return CreatedProject(createProject(sourceVideoPaths.single(), name, sport, rules))
        if (!newWork.allowsNewWork()) throw ExpiredVersionException()
        NewProjectRules.nameError(name)?.let { throw IllegalArgumentException(it) }
        // The times of each file make the timeline. A file that ffprobe cannot read cannot join.
        val infos = sourceVideoPaths.map { path ->
            sourceFileProbe.probe(File(path).absolutePath)
                ?: throw IllegalArgumentException("${VideoProblem.UNREADABLE.title}\n${File(path).name}")
        }
        val summary = create(infos.map { it.file }, name, ScoreV1.newProject(sport, rules))
        val differences = SourceFormats.differences(infos)
        return CreatedProject(summary, SourceFormats.report(infos).takeIf { differences.isNotEmpty() }, differences)
    }

    /** Creates the project folder and the manifest. Writes [score] as score.json when it is not null. */
    private fun create(sourceFiles: List<SourceFile>, name: String, score: ScoreV1?): ProjectSummary {
        if (!newWork.allowsNewWork()) throw ExpiredVersionException()
        NewProjectRules.nameError(name)?.let { throw IllegalArgumentException(it) }
        val targetRoot = projectsRoot.apply {
            if (!exists()) mkdirs()
        }

        // The project name and the folder name are different (B-36). The name is unique among the project names.
        // The folder is unique on the disk, because two names can give the same folder name ("Who won?", "Who won_").
        val takenNames = recentsProvider.refresh().map { NewProjectRules.cleanName(it.name).lowercase() }.toSet()
        val projectName = withSuffix(NewProjectRules.cleanName(name)) { it.lowercase() !in takenNames }
        val folderName = withSuffix(NewProjectRules.folderName(projectName)) { !File(targetRoot, it).exists() }
        val projectDir = File(targetRoot, folderName)
        if (!projectDir.mkdirs() && !projectDir.exists()) {
            error("Could not create project directory: ${projectDir.absolutePath}")
        }

        val now = ManifestIO.nowIsoUtc()
        val manifest = ProjectSource.withFiles(
            ProjectManifestV1(
                id = UUID.randomUUID().toString(),
                name = projectName,
                createdAt = now,
                lastOpenedAt = now,
                version = 1,
            ),
            sourceFiles,
        )
        val manifestPath = File(projectDir, "$folderName.trproj").absolutePath
        score?.let { ScoreIO.writeForProjectDir(projectDir.absolutePath, it) }
        ManifestIO.write(manifestPath, manifest)
        // A match of several files gets its EDL file now (B-49).
        ProjectSource.mediaPath(manifestPath, manifest)
        recentsProvider.refresh()
        return summaryFor(manifestPath, manifest)
    }

    override fun openProject(path: String, sourceVideoPath: String?): ProjectSummary {
        if (!newWork.allowsNewWork()) throw ExpiredVersionException()
        val manifest = ManifestIO.read(path)
        val selected = sourceVideoPath?.takeIf { it.isNotBlank() }
        val joined = manifest.sourceVideos?.takeIf { it.size > 1 }
        val updated = if (joined != null && selected != null) {
            // The user located a missing file of a match of several files (B-49). The other files can be in its folder.
            ProjectSource.withFiles(manifest, ProjectSource.relink(joined, selected)).copy(lastOpenedAt = ManifestIO.nowIsoUtc())
        } else {
            manifest.copy(lastOpenedAt = ManifestIO.nowIsoUtc(), sourceVideo = selected ?: manifest.sourceVideo)
        }
        ManifestIO.write(path, updated)
        ProjectSource.mediaPath(path, updated)
        recentsProvider.refresh()
        return summaryFor(path, updated)
    }

    override fun renameProject(path: String, name: String): ProjectSummary {
        NewProjectRules.nameError(name)?.let { throw IllegalArgumentException(it) }
        val updated = ManifestIO.read(path).copy(name = NewProjectRules.cleanName(name))
        ManifestIO.write(path, updated)
        recentsProvider.refresh()
        return summaryFor(path, updated)
    }

    override fun stats(path: String): ProjectStats {
        val manifest = ManifestIO.read(path)
        val videoPath = manifest.sourceVideo?.takeIf { it.isNotBlank() }
        val video = videoPath?.let(::File)?.takeIf { it.isFile }
        val projectDir = EdlIO.projectDirFromManifest(path)
        val points = EdlIO.readForProjectDir(projectDir).points
        val score = ScoreIO.readForProjectDir(projectDir)
        // A match of several files (B-49) keeps the length of each file. The size is the size of all files.
        val joined = manifest.sourceVideos?.takeIf { it.size > 1 }
        if (joined != null) {
            val missing = ProjectSource.missingFiles(manifest).isNotEmpty()
            return ProjectStats(
                videoMissing = missing,
                durationMs = joined.sumOf { it.durationMs }.takeUnless { missing },
                fileSizeBytes = joined.sumOf { File(it.path).length() }.takeUnless { missing },
                pointCount = points.size,
                favoriteCount = points.count { it.favorite },
                sport = score.sport,
            )
        }
        return ProjectStats(
            videoMissing = videoPath != null && video == null,
            durationMs = video?.let { durationProbe.durationMs(it.absolutePath) },
            fileSizeBytes = video?.length(),
            pointCount = points.size,
            favoriteCount = points.count { it.favorite },
            sport = score.sport,
        )
    }

    override fun deleteProject(path: String) {
        val projectDir = File(path).absoluteFile.parentFile
            ?: throw IllegalArgumentException("The project has no folder: $path")
        // Remove only a direct subfolder of the projects root. A bad path must not remove other folders.
        require(projectDir.parentFile?.canonicalFile == projectsRoot.canonicalFile) {
            "The project is not in the projects folder: $path"
        }
        removeFolder(projectDir)
        check(!projectDir.exists()) { "Could not delete the project folder: ${projectDir.absolutePath}" }
        recentsProvider.refresh()
    }

    private fun summarize(entry: RecentsProvider.RecentEntry): ProjectSummary = summarize(entry.path)

    /** Returns [base], or the first of "[base] (2)", "[base] (3)", ... that [isFree] accepts. */
    private fun withSuffix(base: String, isFree: (String) -> Boolean): String {
        var candidate = base
        var suffix = 2
        while (!isFree(candidate)) candidate = "$base (${suffix++})"
        return candidate
    }

    private fun summaryFor(path: String, manifest: ProjectManifestV1): ProjectSummary {
        return ProjectSummary(
            path = path,
            name = manifest.name.ifBlank { File(path).nameWithoutExtension },
            secondary = manifest.sourceVideo?.takeIf { it.isNotBlank() } ?: path,
            id = manifest.id,
            videoPaths = ProjectSource.files(manifest),
        )
    }
}

/** Moves the folder to the Recycle Bin. When the system has no Recycle Bin, deletes the folder. */
private fun moveToTrashOrDelete(folder: File) {
    val desktop = if (Desktop.isDesktopSupported()) Desktop.getDesktop() else null
    if (desktop?.isSupported(Desktop.Action.MOVE_TO_TRASH) == true && desktop.moveToTrash(folder)) return
    folder.deleteRecursively()
}
