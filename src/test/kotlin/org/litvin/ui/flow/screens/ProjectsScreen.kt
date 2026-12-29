package org.litvin.ui.flow.screens

import org.litvin.i18n.tr
import org.litvin.scoring.DeuceRule
import org.litvin.scoring.Sport
import org.litvin.ui.flow.fakes.FilePickerOutcome
import kotlin.test.assertEquals

internal class ProjectsScreen(application: ApplicationScreen) : UserFlowScreen(application) {
    fun open(): ProjectsScreen = apply { open("nav-projects", "projects-import-match") }

    /** Imports the fixture video. A [projectName] replaces the suggested name in the New project dialog. */
    fun importMatch(projectName: String? = null): ProjectsScreen = apply {
        startImport()
        projectName?.let { context.driver.setText("new-project-name", it) }
        context.driver.click("new-project-create")
        closeFirstScoreSettings()
    }

    /** Imports the fixture video as a padel project with the [deuce] rule. */
    fun importPadelMatch(projectName: String, deuce: DeuceRule): ProjectsScreen = apply {
        startImport()
        context.driver.setText("new-project-name", projectName)
        context.driver.click("new-project-sport-${Sport.entries.indexOf(Sport.PADEL)}")
        assertVisible("new-project-padel-deuce")
        val rules = Sport.PADEL.deuceRules(Sport.PADEL.defaultRules().deuce)
        context.driver.click("new-project-padel-deuce-${rules.indexOf(deuce)}")
        context.driver.click("new-project-create")
        closeFirstScoreSettings()
    }

    /**
     * Imports the fixture video as a table tennis project. The New project dialog shows no rules for table tennis.
     * The first table tennis project shows the popup "Table tennis is experimental", and Close closes it. Then the
     * Scoring rules open the first time. [checkScoringRules] examines them before Cancel closes them.
     */
    fun importTableTennisMatch(projectName: String, checkScoringRules: () -> Unit = {}): ProjectsScreen = apply {
        startImport()
        context.driver.setText("new-project-name", projectName)
        context.driver.click("new-project-sport-${Sport.entries.indexOf(Sport.TABLE_TENNIS)}")
        context.driver.requireShowing("new-project-padel-deuce", false)
        // The first table tennis project shows the popup "Table tennis is experimental". Close it (no feedback).
        context.dialogs.answerNextConfirmation(false)
        context.driver.click("new-project-create")
        assertVisible("score-settings-cancel")
        val notice = context.dialogs.calls.single { it.kind == "confirm" }
        assertEquals(tr("tableTennis.notice.title"), notice.title)
        checkScoringRules()
        context.driver.click("score-settings-cancel")
    }

    fun cancelNewProjectDialog(): ProjectsScreen = apply {
        startImport()
        context.driver.click("new-project-cancel")
    }

    /** Opens the New project window for the sample video. The test closes it. */
    fun openNewProjectDialog(): ProjectsScreen = apply { startImport() }

    /** A new project opens the Points tab, and the Scoring settings open the first time. Cancel keeps the values. */
    private fun closeFirstScoreSettings() {
        assertVisible("score-settings-cancel")
        context.driver.click("score-settings-cancel")
    }

    private fun startImport() {
        context.filePicker.scriptSource(FilePickerOutcome.Selected(context.fixtures.sourceVideo.toFile()))
        context.driver.click("projects-import-match")
        assertVisible("new-project-create")
    }

    fun cancelImport(): ProjectsScreen = apply {
        context.filePicker.scriptSource(FilePickerOutcome.Cancelled)
        context.driver.click("projects-import-match")
    }

    fun relinkMissingSource(id: String, replacement: java.nio.file.Path): ProjectsScreen = apply {
        require(id.isNotBlank()) { "project id must not be blank" }
        assertRecent(id)
        context.filePicker.scriptSource(FilePickerOutcome.Selected(replacement.toFile()))
        context.driver.click("projects-open-$id")
        application.eventually("source-video relink picker to be requested") {
            if (context.filePicker.calls.none { it.kind == "source" }) {
                throw AssertionError("Source-video picker calls were ${context.filePicker.calls}")
            }
        }
    }

    fun renameCurrent(name: String): ProjectsScreen = apply {
        context.driver.click("projects-current-rename")
        assertVisible("rename-project-save")
        context.driver.setText("rename-project-name", name)
        context.driver.click("rename-project-save")
    }

    fun openRecent(id: String): ProjectsScreen = apply {
        require(id.isNotBlank()) { "project id must not be blank" }
        assertRecent(id)
        context.driver.click("projects-open-$id")
        // The project tabs show when the project is open. Then the sidebar has its final layout, and the next click
        // on a sidebar button cannot hit the button that was at its place before.
        application.eventually("the project tabs to show") { context.driver.requireShowing("nav-points") }
    }

    fun assertRecent(id: String): ProjectsScreen = apply {
        require(id.isNotBlank()) { "project id must not be blank" }
        assertVisible("projects-open-$id")
    }

    fun assertCurrentProject(name: String) {
        application.eventually("current project name to be '$name'") {
            context.driver.requireText("projects-current-name", name)
        }
    }

    fun assertReady() = assertVisible("projects-import-match")

    fun assertUsable(): ProjectsScreen = apply {
        assertVisible("projects-import-match")
        context.driver.requireEnabled("projects-import-match", true)
    }
}
