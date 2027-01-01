package org.litvin.app

import org.litvin.AppInfo
import org.litvin.ApplicationLayout
import org.litvin.SwingMainApp
import org.litvin.media.MediaScreen
import org.litvin.ui.UiStyles
import org.litvin.ui.commons.AppIcon
import org.litvin.ui.commons.SharedPlayhead
import org.litvin.ui.commons.AppTheme
import org.litvin.ui.commons.AppShortcuts
import org.litvin.ui.commons.HintBalloon
import org.litvin.ui.commons.HintController
import org.litvin.ui.commons.HintId
import org.litvin.ui.commons.MessageDialog
import org.litvin.ui.commons.MessageKind
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.VideoErrorPanel
import org.litvin.ui.expiry.ExpiryUi
import org.litvin.ui.expiry.UpdateRunner
import org.litvin.ui.expiry.WhatsNewSupport
import org.litvin.license.update.UpdateAndRestart
import org.litvin.license.update.PreferencesWhatsNewSeen
import org.litvin.license.update.WhatsNewLoader
import org.litvin.export.ExportSleepBlock
import org.litvin.export.SleepBlocker
import org.litvin.feedback.FeedbackLog
import org.litvin.feedback.FeedbackPreferences
import org.litvin.feedback.FeedbackSystemInfo
import org.litvin.feedback.FeedbackTopic
import org.litvin.ui.feedback.FeedbackLauncher
import org.litvin.ui.feedback.presenter.DefaultFeedbackPresenter
import org.litvin.ui.feedback.presenter.FeedbackRequest
import org.litvin.ui.help.HelpDialog
import org.litvin.ui.help.HelpPage
import org.litvin.ui.help.HelpPreferences
import org.litvin.ui.tabs.adjustments.SwingAdjustVideoPanel
import org.litvin.ui.tabs.adjustments.presenter.AdjustSection
import org.litvin.ui.tabs.adjustments.presenter.DefaultAdjustVideoPresenter
import org.litvin.ui.tabs.export.ExportSettingsPreferences
import org.litvin.ui.tabs.export.SwingExportPanel
import org.litvin.ui.tabs.points.PreferencesAppCreditRequest
import org.litvin.ui.tabs.points.PreferencesExperimentalSportNotice
import org.litvin.ui.tabs.points.PreferencesScoreboardStyleDefaults
import org.litvin.ui.tabs.points.PreferencesScoringModeDefaults
import org.litvin.ui.tabs.points.ScoringModeDefaults
import org.litvin.scoring.ScoringMode
import org.litvin.ui.more.ChoiceSetting
import org.litvin.ui.more.FlagSetting
import org.litvin.ui.tabs.points.SwingPointsPanel
import org.litvin.ui.tabs.projects.SwingProjectsPanel
import org.litvin.ui.tabs.projects.presenter.DefaultProjectsPresenter
import org.litvin.ui.commons.PreferencesHintRegistry
import org.litvin.ui.commons.ThemeController
import org.litvin.ui.commons.ThemePreferences
import org.litvin.ui.commons.PreferencesCommentStyleDefaults
import org.litvin.ui.tabs.stats.SwingStatsPanel
import org.litvin.ui.tabs.share.SwingSharePanel
import org.litvin.share.PreferencesShareDefaults
import org.litvin.ui.tabs.test.SwingTestPanel
import org.litvin.RenderQueueManager
import org.litvin.analytics.Analytics
import org.litvin.analytics.AnalyticsBuildConfig
import org.litvin.analytics.AnalyticsEvent
import org.litvin.analytics.DisabledAnalytics
import org.litvin.ui.privacy.AnalyticsConsentDialog
import org.litvin.ui.more.AboutDocument
import org.litvin.ui.more.AboutInfo
import org.litvin.ui.more.AboutPage
import org.litvin.ui.more.ContactPage
import org.litvin.ui.more.MoreDialog
import org.litvin.ui.more.MoreSection
import org.litvin.ui.more.SettingsPage
import org.litvin.ui.more.LanguageSetting
import org.litvin.ui.more.MorePanel
import org.litvin.ui.commons.MessageButton
import org.litvin.ui.commons.UiButton
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.LanguageSettings
import org.litvin.shared.util.AttendedClock
import io.github.oshai.kotlinlogging.KotlinLogging
import java.util.Locale
import org.litvin.ui.privacy.KeepStatisticsRequest
import org.litvin.ui.privacy.PrivacyLinkOpener
import org.litvin.ui.privacy.PrivacyPage
import java.awt.BorderLayout
import java.awt.CardLayout
import java.awt.Component
import java.awt.Desktop
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.KeyboardFocusManager
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.beans.PropertyChangeListener
import java.io.File
import java.net.URI
import java.util.concurrent.Executor
import javax.swing.AbstractAction
import javax.swing.Box
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.JPanel
import javax.swing.KeyStroke
import org.litvin.i18n.tr
import org.litvin.i18n.I18n

object SwingApplicationFactory {
    private val logger = KotlinLogging.logger {}
    private const val CARD_PROJECTS = "projects"
    private const val CARD_POINTS = "points"
    private const val CARD_DETECT = "detect"
    private const val CARD_EXPORT = "export"
    private const val CARD_STATS = "stats"
    private const val CARD_SHARE = "share"
    private const val CARD_ADJUST_VIDEO = "adjust-video"
    private const val CARD_TEST = "test"
    private const val SIDEBAR_BUTTON_GAP = 6
    private const val SIDEBAR_GROUP_GAP = 28

    /**
     * A199 (S2): a gap of the sidebar. It has [gap] px, but a low window (1280x700 or 1366x728: the Detect button
     * made the sidebar about 744 px high) can make it as small as 2 px, so that Help and More stay in the window.
     * BoxLayout makes the gaps and the buttons ([UiStyles.SidebarButton] minimum height) smaller together.
     */
    private fun sidebarGap(gap: Int): Box.Filler =
        Box.Filler(Dimension(0, minOf(gap, 2)), Dimension(0, gap), Dimension(0, gap))
    private val HELP_BUTTON_HINT get() = tr("nav.help.hint", "key" to AppShortcuts.helpKey)

    /**
     * The reply address of the feedback (decision 7 of B-8). When the app domain exists (B-10), change it here to an
     * address on that domain. The Contact page, the Privacy page, and the feedback form show it.
     */
    private const val CONTACT_EMAIL = "contact@banana-shot-editor.app"

    /** The facts of the system that a report has (the feedback form and the rating request). */
    private fun feedbackSystem() = FeedbackSystemInfo.current(
        AppInfo.version,
        appLanguage = appLanguage().key,
        osLanguage = osLanguage().key,
    )

    /** The feedback form. The send and the read of the log run on their own executor. */
    private fun feedbackPresenter(services: AppServices) = DefaultFeedbackPresenter(
        sender = services.feedbackSender,
        readLog = FeedbackLog(services.paths.logs)::read,
        preferences = FeedbackPreferences(services.preferences.node(PreferencesProvider.APPLICATION)),
        system = feedbackSystem(),
        contactEmail = CONTACT_EMAIL,
        copyToClipboard = { text -> Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) },
        openMail = { uri -> runCatching { Desktop.getDesktop().mail(uri) }.isSuccess },
        background = services.executors.createExecutor("feedback-send"),
        ui = EventQueue::invokeLater,
    )

    private fun openWithDesktop(file: File): Boolean = runCatching { Desktop.getDesktop().open(file) }.isSuccess

    private fun aboutInfo(): AboutInfo {
        val layout = ApplicationLayout.current()
        fun document(title: String, vararg candidates: String) =
            AboutDocument(title, candidates.map { File(layout.appHome, it) }.firstOrNull { it.isFile } ?: File(layout.appHome, candidates.first()))
        return AboutInfo(
            appName = AppInfo.NAME,
            version = AppInfo.version,
            author = AppInfo.AUTHOR,
            website = URI(AppInfo.WEBSITE),
            documents = listOf(
                document(tr("about.document.license"), "legal/LICENSE.txt", "LICENSE"),
                document(tr("about.document.licenseNotice"), "legal/LICENSE-NOTICE.txt", "LICENSE-NOTICE"),
                document(tr("about.document.thirdParty"), "legal/THIRD-PARTY-NOTICES.txt", "distribution/THIRD-PARTY-NOTICES.txt"),
            ),
            components = listOf(
                "Java" to "${System.getProperty("java.version")} (${System.getProperty("java.vendor")})",
                "libmpv" to (layout.mpvDirectory?.path ?: tr("about.notFound")),
                "FFmpeg" to layout.ffmpegExecutable,
            ),
        )
    }

    /** The language row of More > Settings. [restart] restarts the app with the launcher (B-11, E3-T21). */
    private fun languageSetting(settings: LanguageSettings, restartLauncher: File?, restart: (File) -> Unit): LanguageSetting {
        val resolution = SwingMainApp.languageResolution ?: LanguageSettings.Resolution(I18n.language, LanguageSettings.Source.SYSTEM)
        return object : LanguageSetting {
            override val choice: AppLanguage? get() = settings.choice
            override val running: AppLanguage = resolution.language
            override val systemLanguage: AppLanguage = LanguageSettings.systemLanguage(Locale.getDefault(Locale.Category.DISPLAY))
            override fun save(choice: AppLanguage?): Boolean = runCatching { settings.save(choice) }
                .onFailure { logger.warn(it) { "Cannot save the language setting." } }
                .isSuccess
            override val restart: (() -> Unit)? = restartLauncher?.let { launcher -> { restart(launcher) } }
        }
    }

    @Volatile
    private var restarting = false

    /**
     * Restarts the app after a language change. It uses the close sequence of "Update and restart": the user confirms
     * the stop of a running export, the app saves the project and the export queue, then the new process starts and
     * this process exits. If the close fails, the app does not start again: the user sees the error, and the new
     * language applies at the next normal start.
     */
    private fun restartApp(frame: JFrame, launcher: File, exportRuns: () -> Boolean, exit: () -> Unit, closeSequence: () -> Unit) {
        if (restarting) return
        if (exportRuns() && !MessageDialog.confirm(frame, tr("restart.exportRuns.title"), tr("restart.exportRuns.text"), tr("settings.language.restart"))) {
            return
        }
        restarting = true
        frame.isVisible = false
        val closed = try {
            closeSequence()
            true
        } catch (failure: Exception) {
            logger.error(failure) { "The close sequence before the restart failed. The app does not start again." }
            MessageDialog.show(null, MessageKind.ERROR, tr("restart.failed.title"), tr("restart.failed.text"))
            false
        }
        if (closed) {
            try {
                AppRestart.start(launcher)
                logger.info { "Started $launcher for the restart. The app exits." }
            } catch (failure: Exception) {
                logger.error(failure) { "The restart with $launcher failed." }
            }
        }
        exit()
    }

    /** The dialogs of [SystemLanguageNotice]. OK is the default. Escape and the close button also give OK. */
    private fun languageNoticeDialogs(frame: JFrame) = object : SystemLanguageNotice.Dialogs {
        override fun ask(title: String, text: String, useEnglish: String, ok: String): Boolean = MessageDialog.show(
            frame,
            MessageKind.INFO,
            title,
            text,
            listOf(MessageButton(useEnglish), MessageButton(ok, UiButton.Kind.LIME)),
            defaultIndex = 1,
            cancelIndex = 1,
        ) == 0

        override fun tell(title: String, text: String) = MessageDialog.show(frame, MessageKind.INFO, title, text)
    }

    fun create(
        services: AppServices,
        show: Boolean = true,
        onWindowClosed: () -> Unit = {},
        updateAndRestart: UpdateAndRestart = UpdateAndRestart(),
    ): SwingApplicationHandle {
        check(EventQueue.isDispatchThread()) { "Swing application must be created on the EDT" }

        val frame = JFrame(AppInfo.displayName).apply {
            name = "app-frame"
            iconImages = AppIcon.windowImages()
            defaultCloseOperation = JFrame.DISPOSE_ON_CLOSE
            layout = BorderLayout()
        }
        val closeActions = mutableListOf<() -> Unit>({ services.close() })
        val handle = SwingApplicationHandle(frame, closeActions)
        val analyticsController = services.analyticsController
        val analytics: Analytics = analyticsController ?: DisabledAnalytics

        try {
            val feedback = FeedbackLauncher(frame, feedbackPresenter(services))
            closeActions += feedback::close
            // "Report this problem" of an error dialog: the topic Problem, the error text, and the log files (T3 of B-8).
            fun reportProblem(title: String, message: String) =
                feedback.open(FeedbackRequest(FeedbackTopic.PROBLEM, "$title\n\n$message", attachLog = true))
            // The video error views are made by the media players of AppServices, before this window exists.
            val reportVideoProblem: (String, String) -> Unit = ::reportProblem
            VideoErrorPanel.onReportProblem = reportVideoProblem
            closeActions += { if (VideoErrorPanel.onReportProblem === reportVideoProblem) VideoErrorPanel.onReportProblem = null }
            // The intro video of the Detect tab (the author, 2026-12-19): the first open of the tab and Help > Detect.
            // The video and its subtitles go to the temporary folder, because mpv plays files.
            fun openDetectIntro(onClosed: () -> Unit = {}) {
                val dir = services.paths.temporary.resolve("detect-intro")
                val video = org.litvin.ui.intro.DetectIntroMedia.video(dir)
                org.litvin.ui.intro.DetectIntroDialog(
                    frame,
                    video?.let { services.mediaPlayers.create(MediaScreen.INTRO) },
                    video,
                    org.litvin.ui.intro.DetectIntroMedia.subtitles(dir, appLanguage().key),
                    org.litvin.ui.intro.DetectIntroMedia.still(),
                ).apply {
                    addWindowListener(object : java.awt.event.WindowAdapter() {
                        override fun windowClosed(e: java.awt.event.WindowEvent?) = onClosed()
                    })
                }.isVisible = true
            }
            val helpDialog = lazy {
                HelpDialog(frame, onTellUs = { feedback.open(FeedbackRequest(FeedbackTopic.QUESTION)) }, onDetectIntro = { openDetectIntro() })
            }
            fun showHelp(page: HelpPage, tab: HelpPage? = page) = helpDialog.value.open(page, tab)

            // Only a PC with the lab has the detection: the file autodetect.json in the app data folder.
            // A197: the lab detection on a PC with the lab (autodetect.json in the app data folder), else the in-app
            // Rough runner when its model files are there, else no detection.
            val detectSetup = org.litvin.ui.tabs.points.detect.DetectSetups.load(services.paths.root)
                ?.also { setup -> closeActions += setup.engine::stop }
            // A196: the detection runs report their facts to the analytics. The exit counts an active run as interrupted.
            // Step 4 (auto-detect): an Advanced run reports only its Basic part (DetectSetup.analyticsEngine)
            val detectAnalytics = detectSetup?.let { DetectAnalytics.attach(it.analyticsEngine, analytics) }

            // Exports report their facts to the analytics (B-9). The exit stops this before the exports stop.
            val renderAnalytics = RenderAnalytics(analytics)
            RenderQueueManager.runListener = renderAnalytics
            closeActions += { if (RenderQueueManager.runListener === renderAnalytics) RenderQueueManager.runListener = null }

            val sidebar = JPanel().apply {
                UiStyles.styleSidebarContainer(this)
                val labels = listOf("nav.projects", "nav.detect", "nav.points", "nav.stats", "nav.adjust", "nav.thumbnail", "nav.export", "nav.help", "nav.feedback", "nav.more")
                preferredSize = Dimension(UiStyles.sidebarWidth(labels.map { tr(it) }), 0)
                foreground = Palette.FG
            }

            lateinit var btnProjects: UiStyles.SidebarButton
            lateinit var btnPoints: UiStyles.SidebarButton
            // S6 (the user, 2026-12-15): the Detect tab, above Points, when the app has the release detection
            var btnDetect: UiStyles.SidebarButton? = null
            // The gap between Detect and Points. It goes with the Detect button.
            var detectGap: Component? = null
            lateinit var btnAdjustVideo: UiStyles.SidebarButton
            lateinit var btnStats: UiStyles.SidebarButton
            lateinit var btnExport: UiStyles.SidebarButton
            lateinit var btnShare: UiStyles.SidebarButton
            var btnTest: UiStyles.SidebarButton? = null
            lateinit var btnMore: UiStyles.SidebarButton

            // The run lock (the user, 2026-12-17): only Detect, Help and Feedback work while a detection runs
            val runLock = RunLock(CARD_DETECT) {
                listOfNotNull(btnProjects, btnPoints, btnStats, btnAdjustVideo, btnShare, btnExport, btnMore, btnTest)
            }

            // True while the app clicks a sidebar button. The analytics count only the clicks of the user (B-9).
            var navigatingInCode = false
            fun clickInCode(button: UiStyles.SidebarButton) {
                navigatingInCode = true
                try {
                    button.doClick()
                } finally {
                    navigatingInCode = false
                }
            }

            // Match tabs go in order. The Video tab has settings for the image that the user can change at any time.
            val groupMatch = UiStyles.SidebarGroup(tr("nav.group.match")).apply { name = "nav-group-match" }
            val groupVideo = UiStyles.SidebarGroup(tr("nav.group.video")).apply { name = "nav-group-video" }
            val projectGroups = listOf(groupMatch, groupVideo)

            /** Adds [button] to [container], and gives the gap above it (null for the first item). */
            fun addItem(button: UiStyles.SidebarButton, container: JPanel = sidebar): Component? {
                button.alignmentX = 0f
                button.maximumSize = Dimension(Int.MAX_VALUE, maxOf(64, button.preferredSize.height))
                val gap = if (container.componentCount > 0) sidebarGap(SIDEBAR_BUTTON_GAP) else null
                gap?.let(container::add)
                container.add(button)
                return gap
            }

            fun addGroup(group: JPanel) {
                sidebar.add(sidebarGap(SIDEBAR_GROUP_GAP))
                sidebar.add(group)
            }

            val cards = JPanel(CardLayout())
            val cardLayout = cards.layout as CardLayout
            val applicationPreferences = services.preferences.node(PreferencesProvider.APPLICATION)
            // Read before the first-launch overview claims it: a new user gets no notice of a language change (B-11).
            val firstStart = !HelpPreferences.wasOverviewShown(applicationPreferences)
            val languageSettings = LanguageSettings(applicationPreferences)
            lateinit var languageSetting: LanguageSetting
            // One controller for the theme controls of the Projects tab and More > Settings.
            val themeSettings = ThemeController(ThemePreferences(applicationPreferences))
            // The theme, the accent, and the language are session attributes of the analytics (B-44).
            fun recordSettings() = analytics.record(
                AnalyticsEvent.Settings(
                    theme = when (themeSettings.theme) {
                        AppTheme.DARK -> AnalyticsEvent.Theme.DARK
                        AppTheme.MID -> AnalyticsEvent.Theme.MID
                        AppTheme.LIGHT -> AnalyticsEvent.Theme.LIGHT
                    },
                    accent = if (themeSettings.customAccent == null) AnalyticsEvent.Accent.DEFAULT else AnalyticsEvent.Accent.CUSTOM,
                    language = appLanguage(),
                ),
            )
            recordSettings()
            themeSettings.onChange(::recordSettings)
            val hints = HintController(PreferencesHintRegistry(applicationPreferences))
            closeActions += hints::close
            // The intro video at the first start of 2.0 (the author, 2026-12-19): after the statistics question, before
            // the "What's new" popup. Its own preference: "Show all hints again" does not reset it.
            val startupIntro = org.litvin.ui.intro.StartupIntro(org.litvin.ui.intro.PreferencesIntroMemory(applicationPreferences), hints) { onClosed ->
                openDetectIntro(onClosed)
            }
            // Release 2.0.0 (the author, 2026-12-19): the rating request after the first detection review, once. It
            // does not open during a detection run, and it sends through the feedback form.
            val feedbackPreferences = FeedbackPreferences(applicationPreferences)
            val ratingPrompt = org.litvin.ui.feedback.RatingPrompt(
                org.litvin.ui.feedback.PreferencesRatingMemory(applicationPreferences),
                hints,
                canShow = { frame.isShowing && detectSetup?.engine?.state !is org.litvin.autodetect.DetectState.Running },
            ) {
                org.litvin.ui.feedback.RatingDialog(frame, CONTACT_EMAIL, feedbackSystem().summary, feedbackPreferences.email) { message, email ->
                    feedback.sendNow(FeedbackRequest(FeedbackTopic.OTHER, message = message), email)
                }.isVisible = true
            }
            // B-87 (the author, 2026-12-23): the window after a poor detection. It waits as the rating request does, and
            // it sends through the feedback form, with no log. The rating request does not open for a run that showed it.
            // The author, 2026-12-27: also after the second failed detection in a row, and from "Send a report" of the
            // failed page. There the error and the end of the detection log go with the report.
            val poorPrompt = org.litvin.ui.feedback.PoorDetectionPrompt(
                org.litvin.ui.feedback.PreferencesPoorDetectionMemory(applicationPreferences),
                hints,
                owner = { frame.rootPane },
                canShow = { frame.isShowing && detectSetup?.engine?.state !is org.litvin.autodetect.DetectState.Running },
                open = { facts, showStop, done ->
                    org.litvin.ui.feedback.PoorDetectionDialog(frame, facts, feedbackPreferences.email, showStop, { feedback.dataText(it.request(), it.email) }, done).isVisible = true
                },
                send = { report ->
                    // The card of the failed page says thank you only when the server has the report
                    feedback.sendNow(report.request(), report.email) { org.litvin.ui.tabs.points.detect.PoorDetectionAsk.sent(report.source) }
                },
            )
            org.litvin.ui.tabs.points.detect.PoorDetectionAsk.open = poorPrompt::ask
            org.litvin.ui.tabs.points.detect.PoorDetectionAsk.report = poorPrompt::report
            detectSetup?.engine?.listen(org.litvin.ui.feedback.DetectFailureWatch(poorPrompt)::onState)
            val commentStyles = PreferencesCommentStyleDefaults(applicationPreferences)
            val scoreboardPreferences = services.preferences.node(PreferencesProvider.SCOREBOARD)
            // The default scoring mode of new projects (B-68). The Points tab and More > Settings share it.
            val scoringModeDefaults = PreferencesScoringModeDefaults(scoreboardPreferences)

            // The user, 2026-12-16: the Points tab and the Colors & Transform tab show the same video position
            val sharedPlayhead = SharedPlayhead()
            val pointsPanel = SwingPointsPanel(
                services.mediaPlayers.create(MediaScreen.POINTS),
                services.adjustments,
                services.executors.createExecutor("points-autosave"),
                services.dialogs,
                hints,
                analytics,
                commentStyles,
                PreferencesScoreboardStyleDefaults(scoreboardPreferences),
                PreferencesAppCreditRequest(scoreboardPreferences),
                experimentalSportNotice = PreferencesExperimentalSportNotice(scoreboardPreferences, services.dialogs) { message ->
                    feedback.open(FeedbackRequest(FeedbackTopic.IDEA, message = message))
                },
                replayPlayers = { services.mediaPlayers.create(MediaScreen.REPLAY_EDITOR) },
                modeDefaults = scoringModeDefaults,
                detect = detectSetup,
                openFeedback = { message -> feedback.open(FeedbackRequest(FeedbackTopic.IDEA, message = message)) },
                onDetectReviewEnded = { looked -> ratingPrompt.reviewEnded(looked, frame.rootPane) },
                sharedPlayhead = sharedPlayhead,
            )
            closeActions += pointsPanel::close

            val adjustVideoPanel = SwingAdjustVideoPanel(
                services.mediaPlayers.create(MediaScreen.ADJUST_VIDEO),
                DefaultAdjustVideoPresenter(services.adjustments, analytics),
                sharedPlayhead,
            )
            closeActions += adjustVideoPanel::close

            // The Points tab selects the point and shows its start, paused.
            val openPoint: (String) -> Unit = { pointId ->
                clickInCode(btnPoints)
                pointsPanel.selectPoint(pointId)
            }
            val statsPanel = SwingStatsPanel(
                services.dialogs,
                // The Points tab scores the points.
                onOpenPoints = { clickInCode(btnPoints) },
                onOpenPoint = openPoint,
                // The facts of an older Advanced result come from the lab script (only with the lab tools)
                factsMaker = org.litvin.autodetect.DetectLab.load(services.paths.root)?.let { org.litvin.stats.StatsFactsMaker(it) },
            )

            val exportSettings = ExportSettingsPreferences(services.preferences.node(PreferencesProvider.EXPORT))
            // The computer stays awake while an export runs, when the setting is on.
            val exportSleepBlock = ExportSleepBlock(SleepBlocker.forPlatform(), exportSettings.loadPreventSleep())
            RenderQueueManager.useSleepBlock(exportSleepBlock)
            closeActions += {
                RenderQueueManager.useSleepBlock(null)
                exportSleepBlock.close()
            }
            val exportPanel = SwingExportPanel(
                exportSettings,
                services.renderService,
                services.adjustments,
                services.completedRenders,
                services.filePicker,
                services.dialogs,
                services.encoderCapabilities,
                hints,
                previewPlayers = { services.mediaPlayers.create(MediaScreen.EXPORT_PREVIEW) },
                onOpenPoint = openPoint,
            )
            closeActions += exportPanel::close

            // The thumbnail goes to the folder of the last export (B-46).
            val sharePanel = SwingSharePanel(
                services.dialogs,
                PreferencesShareDefaults(services.preferences.node(PreferencesProvider.SHARE)),
                exportFolder = exportSettings::loadOutputDirectory,
                onOpenPoints = { clickInCode(btnPoints) },
                createPlayer = { services.mediaPlayers.create(MediaScreen.SHARE) },
            )
            closeActions += sharePanel::close

            val testEnabled = System.getProperty("test") == "true"
            val testPanel = if (testEnabled) SwingTestPanel() else null
            if (testPanel != null) closeActions += testPanel::onDeactivated
            lateinit var projectsPanel: SwingProjectsPanel

            var tabTitle = tr("tab.projects")
            var projectName: String? = null
            var projectOpen = false
            fun updateTitle() {
                frame.title = listOfNotNull(AppInfo.NAME, tabTitle, projectName?.takeIf { it.isNotBlank() })
                    .joinToString(" — ")
            }
            fun showTitle(tab: String) {
                tabTitle = tab
                updateTitle()
            }

            var currentCard: String? = null
            fun currentHelpPage(): HelpPage = when (currentCard) {
                CARD_PROJECTS -> HelpPage.PROJECTS
                CARD_POINTS -> HelpPage.POINTS
                CARD_DETECT -> HelpPage.DETECT
                // The help has a page for each sub-tab of Colors & Transform.
                CARD_ADJUST_VIDEO -> if (adjustVideoPanel.section == AdjustSection.TRANSFORM) HelpPage.CROP else HelpPage.COLORS
                CARD_STATS -> HelpPage.STATISTICS
                CARD_EXPORT -> HelpPage.EXPORT
                CARD_SHARE -> HelpPage.SHARE
                else -> HelpPage.OVERVIEW
            }

            fun analyticsTab(card: String): AnalyticsEvent.Tab? = when (card) {
                CARD_PROJECTS -> AnalyticsEvent.Tab.PROJECTS
                CARD_POINTS -> AnalyticsEvent.Tab.POINTS
                // The Detect tab is an experiment (S6): the analytics do not count it yet
                // Colors & Transform reports its open sub-tab with the keys of the older Colors and Transform tabs.
                CARD_ADJUST_VIDEO -> DefaultAdjustVideoPresenter.analyticsTab(adjustVideoPanel.section)
                CARD_STATS -> AnalyticsEvent.Tab.STATS
                CARD_EXPORT -> AnalyticsEvent.Tab.EXPORT
                CARD_SHARE -> AnalyticsEvent.Tab.THUMBNAIL
                else -> null
            }

            /**
             * The manager (2026-12-18): "New: Detect can find the points" at Detect in the sidebar, at the first project
             * open after the update, on the tab that opens (most often Points). It can cover the left edge of the video
             * until the user closes it. It goes before the other hints. A click on Detect closes it: the user found
             * the tab.
             */
            fun detectNewHint(card: String, byUser: Boolean) {
                val button = btnDetect ?: return
                if (byUser && card == CARD_DETECT) {
                    hints.dismiss(HintId.DETECT_NEW)
                    return
                }
                if (!projectOpen || card == CARD_PROJECTS) return
                // The detection is only for tennis (the author, 2026-12-27): no hint in a project of another sport
                if (!pointsPanel.canDetect) {
                    hints.hide(HintId.DETECT_NEW)
                    return
                }
                EventQueue.invokeLater {
                    if (currentCard == card && button.isShowing) {
                        hints.show(HintId.DETECT_NEW, button, tr("detect.hint.new"), HintBalloon.Placement.RIGHT, first = true)
                    }
                }
            }

            /**
             * Shows the Detect button when [tabs] (the tabs of the project show) and the open project has the Detect tab:
             * a tennis project, or a project of another sport with an added detection.
             */
            fun showDetectButton(tabs: Boolean) {
                val shows = tabs && pointsPanel.showsDetectTab
                btnDetect?.isVisible = shows
                detectGap?.isVisible = shows
            }

            /** Shows [card]. [byUser] is true only for a click of the user on a sidebar button. */
            fun goTo(card: String, byUser: Boolean = false) {
                if (!runLock.allows(card, currentCard)) return
                if (card == currentCard) {
                    // A click on the open Projects tab reloads the list, for example to show a project
                    // that was added after the list loaded. Other tabs stay as they are, because a
                    // reactivation pauses the video and reloads the points.
                    if (card == CARD_PROJECTS) projectsPanel.onActivated()
                    return
                }
                when (currentCard) {
                    CARD_PROJECTS -> projectsPanel.onDeactivated()
                    CARD_POINTS -> pointsPanel.onDeactivated()
                    CARD_DETECT -> pointsPanel.detectTab?.deactivated()
                    CARD_ADJUST_VIDEO -> adjustVideoPanel.onDeactivated()
                    CARD_SHARE -> sharePanel.onDeactivated()
                    CARD_TEST -> testPanel?.onDeactivated()
                }
                cardLayout.show(cards, card)
                when (card) {
                    CARD_PROJECTS -> projectsPanel.onActivated()
                    CARD_POINTS -> pointsPanel.onActivated()
                    CARD_DETECT -> pointsPanel.detectTab?.activated()
                    CARD_ADJUST_VIDEO -> adjustVideoPanel.onActivated()
                    CARD_STATS -> statsPanel.onActivated()
                    CARD_EXPORT -> exportPanel.onActivated()
                    CARD_SHARE -> sharePanel.onActivated()
                    CARD_TEST -> testPanel?.onActivated()
                }
                btnProjects.active = card == CARD_PROJECTS
                btnPoints.active = card == CARD_POINTS
                btnDetect?.active = card == CARD_DETECT
                btnAdjustVideo.active = card == CARD_ADJUST_VIDEO
                btnStats.active = card == CARD_STATS
                btnExport.active = card == CARD_EXPORT
                btnShare.active = card == CARD_SHARE
                btnTest?.active = card == CARD_TEST
                currentCard = card
                // B-88: the focus goes from the sidebar button to the page, so that the keys of the page work
                org.litvin.ui.commons.PageFocus.afterOpen { cards.components.firstOrNull { it.isVisible } as? JComponent }
                analytics.record(AnalyticsEvent.TabShown(analyticsTab(card), byUser))
                detectNewHint(card, byUser)
            }

            val projectsPresenter = DefaultProjectsPresenter(
                services.projectsRepository,
                services.preferences.node(PreferencesProvider.PROJECTS),
                services.executors.createExecutor("projects-io"),
                analytics,
            )
            projectsPanel = SwingProjectsPanel(
                projectsPresenter,
                services.filePicker,
                services.dialogs,
                themeSettings = themeSettings,
                offerDetection = { pointsPanel.hasDetection },
                hints = hints,
            ).apply {
                // B-49: the warning about different video formats opens the feedback form with the formats.
                onRequestFormatSupport = { text -> feedback.open(FeedbackRequest(FeedbackTopic.IDEA, message = text)) }
                onProjectOpened = { path ->
                    projectOpen = true
                    sharedPlayhead.reset()
                    pointsPanel.setProjectManifest(path)
                    adjustVideoPanel.setProjectManifest(path)
                    statsPanel.setProjectManifest(path)
                    exportPanel.setProjectManifest(path)
                    sharePanel.setProjectManifest(path)
                    testPanel?.setProjectManifest(path)
                    btnPoints.isVisible = true
                    showDetectButton(true)
                    btnAdjustVideo.isVisible = true
                    btnStats.isVisible = true
                    btnShare.isVisible = true
                    btnTest?.isVisible = true
                    projectGroups.forEach { it.isVisible = true }
                    sidebar.revalidate()
                    sidebar.repaint()
                    // The author, 2026-12-18: a detection review that is not complete opens the Detect tab (step 0,
                    // "Continue review"); the dialog of the Points tab shows when the user goes to that tab
                    if (btnDetect != null && pointsPanel.opensOnDetect) {
                        showTitle(tr("tab.detect"))
                        goTo(CARD_DETECT)
                    } else {
                        showTitle(tr("tab.points"))
                        goTo(CARD_POINTS)
                    }
                }
                // A150: "Create and detect points" in the New project window: the wizard opens on the Points tab.
                onStartDetection = { pointsPanel.startDetection() }
                // The run lock: no New project window and no other project while a detection runs
                openLocked = { runLock.on }
                onCurrentProjectNameChanged = { name ->
                    projectName = name
                    updateTitle()
                }
            }

            cards.add(projectsPanel, CARD_PROJECTS)
            cards.add(pointsPanel, CARD_POINTS)
            pointsPanel.detectTab?.let { tab -> cards.add(tab, CARD_DETECT) }
            cards.add(adjustVideoPanel, CARD_ADJUST_VIDEO)
            cards.add(statsPanel, CARD_STATS)
            cards.add(exportPanel, CARD_EXPORT)
            cards.add(sharePanel, CARD_SHARE)
            if (testPanel != null) cards.add(testPanel, CARD_TEST)

            btnProjects = UiStyles.sidebarButton(tr("nav.projects"), UiStyles.folderIcon()) {
                showTitle(tr("tab.projects"))
                goTo(CARD_PROJECTS, byUser = !navigatingInCode)
            }.apply { name = "nav-projects" }
            addItem(btnProjects)
            addGroup(groupMatch)
            pointsPanel.detectTab?.let { tab ->
                val button = UiStyles.sidebarButton(tr("nav.detect"), UiStyles.detectIcon()) {
                    showTitle(tr("tab.detect"))
                    goTo(CARD_DETECT, byUser = !navigatingInCode)
                }.apply { name = "nav-detect" }
                btnDetect = button
                addItem(button, groupMatch)
                // "Detect points" of the Points tab and "Create and detect points" show this tab
                pointsPanel.onShowDetect = { clickInCode(button) }
                tab.onReviewDone = { clickInCode(btnPoints) }
                // The window title names the step of the tab ("Detect points — Players"), only while the tab shows
                tab.onCaption = { caption -> if (tab.active) showTitle(caption) }
                // The sidebar button shows the progress of a run on all tabs
                tab.onRun = { part, text ->
                    button.progress = part
                    button.toolTipText = text
                    runLock.set(part != null)
                }
                // "Open Export" next to a start button that waits for the exports
                tab.onOpenExport = { clickInCode(btnExport) }
            }
            btnPoints = UiStyles.sidebarButton(tr("nav.points"), UiStyles.pointsIcon()) {
                showTitle(tr("tab.points"))
                goTo(CARD_POINTS, byUser = !navigatingInCode)
            }.apply { name = "nav-points" }
            val pointsGap = addItem(btnPoints, groupMatch)
            if (btnDetect != null) detectGap = pointsGap
            btnStats = UiStyles.sidebarButton(tr("nav.stats"), UiStyles.statsIcon()) {
                showTitle(tr("tab.statistics"))
                goTo(CARD_STATS, byUser = !navigatingInCode)
            }.apply { name = "nav-stats" }
            addItem(btnStats, groupMatch)
            addGroup(groupVideo)
            btnAdjustVideo = UiStyles.sidebarButton(tr("nav.adjust"), UiStyles.cropRotateIcon()) {
                showTitle(tr("tab.adjust"))
                goTo(CARD_ADJUST_VIDEO, byUser = !navigatingInCode)
            }.apply { name = "nav-adjust-video" }
            addItem(btnAdjustVideo, groupVideo)
            // The Thumbnail tab makes a YouTube thumbnail for the open project, so it shows only with a project (B-46).
            btnShare = UiStyles.sidebarButton(tr("nav.thumbnail"), UiStyles.thumbnailIcon()) {
                showTitle(tr("tab.thumbnail"))
                goTo(CARD_SHARE, byUser = !navigatingInCode)
            }.apply { name = "nav-share" }
            addItem(btnShare, groupVideo)
            // addItem adds the usual button gap before Export. Together they make the same gap as between the groups.
            sidebar.add(sidebarGap(SIDEBAR_GROUP_GAP - SIDEBAR_BUTTON_GAP))
            btnExport = UiStyles.sidebarButton(tr("nav.export"), UiStyles.exportIcon()) {
                showTitle(tr("tab.export"))
                goTo(CARD_EXPORT, byUser = !navigatingInCode)
            }.apply { name = "nav-export" }
            addItem(btnExport)
            // The export queue does not depend on the project, so the Export button always shows (B-32).
            // The badge shows the number of running and queued exports.
            fun showExportCount(count: Int) {
                btnExport.badgeCount = count
                // The user (2026-12-17): no detection starts while an export runs or waits in the queue
                pointsPanel.detectTab?.exportsBusy = count > 0
                btnExport.accessibleContext.accessibleDescription =
                    if (count > 0) tr("nav.export.count", "count" to count) else null
            }
            exportPanel.onActiveExportCountChanged = ::showExportCount
            showExportCount(exportPanel.activeExportCount)
            val analyticsConfig = services.analyticsConfig as? AnalyticsBuildConfig.Enabled
            if (testEnabled) {
                btnTest = UiStyles.sidebarButton("Test", UiStyles.targetIcon()) {
                    showTitle("Test")
                    goTo(CARD_TEST, byUser = !navigatingInCode)
                }
                addItem(btnTest!!)
            }
            sidebar.add(Box.createVerticalGlue())
            fun openContextHelp() {
                analytics.record(AnalyticsEvent.HelpOpened)
                hints.dismiss(HintId.HELP_BUTTON)
                showHelp(currentHelpPage())
            }
            val btnHelp = UiStyles.sidebarButton(tr("nav.help"), UiStyles.helpIcon()) {
                openContextHelp()
            }.apply {
                name = "nav-help"
                toolTipText = tr("nav.help.tooltip", "key" to AppShortcuts.helpKey)
                alignmentX = 0f
                maximumSize = Dimension(Int.MAX_VALUE, 64)
            }
            // The Feedback button is always visible, also with no open project (T3 of B-8).
            sidebar.add(UiStyles.sidebarButton(tr("nav.feedback"), UiStyles.feedbackIcon()) {
                feedback.open()
            }.apply {
                name = "nav-feedback"
                toolTipText = tr("nav.feedback.tooltip")
                alignmentX = 0f
                maximumSize = Dimension(Int.MAX_VALUE, 64)
            })
            sidebar.add(sidebarGap(SIDEBAR_BUTTON_GAP))
            sidebar.add(btnHelp)
            sidebar.add(sidebarGap(SIDEBAR_BUTTON_GAP))
            val moreDialog = lazy {
                val privacyPage = if (analyticsController != null && analyticsConfig != null && services.analyticsPreferences != null) {
                    // Each time the user turns the statistics off, the app author asks to keep them on.
                    PrivacyPage.withAnalytics(
                        analyticsController, services.analyticsPreferences, analyticsConfig.privacyUrl, CONTACT_EMAIL,
                        askToKeep = KeepStatisticsRequest::ask,
                    )
                } else {
                    PrivacyPage.withoutAnalytics(CONTACT_EMAIL)
                }
                MoreDialog(
                    frame,
                    listOf(
                        MoreSection(
                            SettingsPage.TITLE,
                            SettingsPage(
                                services.paths.root,
                                themeSettings,
                                onShowHintsAgain = {
                                    hints.resetAll()
                                    HelpPreferences.resetFirstLaunchOverview(applicationPreferences)
                                },
                                onOpenFolder = ::openWithDesktop,
                                language = languageSetting,
                                // Advanced mode is a paid feature. The free version has no Scoring card.
                                scoringMode = ChoiceSetting(
                                    options = ScoringMode.entries.map {
                                        ChoiceSetting.Option(it.name, ScoringModeDefaults.label(it), ScoringModeDefaults.tooltip(it))
                                    },
                                    load = { scoringModeDefaults.load().name },
                                    save = { id -> ScoringMode.entries.firstOrNull { it.name == id }?.let(scoringModeDefaults::save) },
                                ).takeIf { ScoringMode.ADVANCED.available },
                                serveClips = FlagSetting(exportSettings::loadServeClipsDefault, exportSettings::saveServeClipsDefault),
                                preventSleep = FlagSetting(exportSettings::loadPreventSleep) { prevent ->
                                    exportSettings.savePreventSleep(prevent)
                                    exportSleepBlock.setEnabled(prevent)
                                },
                                alwaysSoftware = FlagSetting(exportSettings::loadAlwaysSoftware) { always ->
                                    exportSettings.saveAlwaysSoftware(always)
                                    exportPanel.onEncoderSettingChanged()
                                },
                                askErrorKind = FlagSetting(scoringModeDefaults::loadAskErrorKind, scoringModeDefaults::saveAskErrorKind),
                            ),
                            SettingsPage.ID,
                        ),
                        MoreSection(
                            AboutPage.TITLE,
                            AboutPage(aboutInfo(), onOpenFile = ::openWithDesktop, onOpenLink = PrivacyLinkOpener.DesktopBrowser::open),
                            AboutPage.ID,
                        ),
                        MoreSection(PrivacyPage.TITLE, privacyPage, MorePanel.PRIVACY_ID),
                        MoreSection(
                            ContactPage.TITLE,
                            ContactPage(
                                CONTACT_EMAIL,
                                AppInfo.version,
                                services.paths.logs,
                                onSendFeedback = { feedback.open() },
                                onOpenLink = PrivacyLinkOpener.DesktopBrowser::open,
                                onOpenFolder = ::openWithDesktop,
                            ),
                            ContactPage.ID,
                        ),
                    ),
                )
            }
            btnMore = UiStyles.sidebarButton(tr("nav.more"), UiStyles.moreIcon()) {
                moreDialog.value.open()
            }.apply {
                name = "nav-more"
                toolTipText = tr("nav.more.tooltip")
                alignmentX = 0f
                maximumSize = Dimension(Int.MAX_VALUE, 64)
            }
            sidebar.add(btnMore)

            btnPoints.isVisible = false
            showDetectButton(false)
            btnAdjustVideo.isVisible = false
            btnStats.isVisible = false
            btnShare.isVisible = false
            projectGroups.forEach { it.isVisible = false }

            // Expired mode (E8-S1): only the Export tab shows. It uses the same mechanism that hides the tabs when no
            // project is open. A hidden card is not showing, so the keyboard shortcuts of its panel have no effect.
            fun setExpiredMode(expired: Boolean) {
                val projectTabs = !expired && projectOpen
                btnProjects.isVisible = !expired
                btnPoints.isVisible = projectTabs
                showDetectButton(projectTabs)
                btnAdjustVideo.isVisible = projectTabs
                btnStats.isVisible = projectTabs
                btnShare.isVisible = projectTabs
                btnTest?.isVisible = projectTabs
                projectGroups.forEach { it.isVisible = projectTabs }
                sidebar.revalidate()
                sidebar.repaint()
                exportPanel.newExportRefused = expired
                if (expired) {
                    showTitle(tr("tab.export"))
                    goTo(CARD_EXPORT)
                } else {
                    showTitle(tr("tab.projects"))
                    goTo(CARD_PROJECTS)
                }
            }

            // The exit sequence of the analytics ("Exit sequence" in docs/analytics/design.md): count the running
            // exports as interrupted, then start the last summary. The 500 ms limit starts here.
            fun beginAnalyticsExit() {
                if (RenderQueueManager.runListener === renderAnalytics) RenderQueueManager.runListener = null
                RenderQueueManager.runningExports().forEach(renderAnalytics::interrupted)
                detectAnalytics?.interrupted()
                analyticsController?.beginFinalSend()
            }

            languageSetting = languageSetting(languageSettings, restartLauncher = AppRestart.launcher()) { launcher ->
                restartApp(frame, launcher, exportRuns = { exportPanel.activeExportCount > 0 }, exit = onWindowClosed) {
                    beginAnalyticsExit()
                    handle.close()
                }
            }

            // macOS: the installer puts the new version into the Applications folder. A copy in another folder stays
            // old, so the next start offers to move it to the Trash (B-13, step 11).
            val oldAppCopy = OldAppCopy(applicationPreferences)
            val updateRunner = UpdateRunner(
                update = updateAndRestart,
                // Not an executor of services.executors: the close sequence stops those executors, but this thread
                // must live until it starts the setup and exits the app.
                background = Executor { task ->
                    Thread(task, "bananashot-update-download").apply { isDaemon = true }.start()
                },
                exportRuns = { exportPanel.activeExportCount > 0 },
                closeSequence = {
                    oldAppCopy.rememberBeforeUpdate()
                    beginAnalyticsExit()
                    handle.close()
                },
                exit = onWindowClosed,
                openUrl = { url -> runCatching { Desktop.getDesktop().browse(URI(url)) } },
                parent = { frame },
            )
            val expiryUi = ExpiryUi(
                services.expiry,
                updateRunner,
                frame,
                // Leaving the open tab saves the project and stops the player.
                beforeExpiredMode = { goTo(CARD_EXPORT) },
                setExpiredMode = ::setExpiredMode,
                windowShows = { frame.isShowing },
                whatsNew = WhatsNewSupport(
                    seen = PreferencesWhatsNewSeen(services.preferences.node(PreferencesProvider.LICENSE)),
                    load = WhatsNewLoader.production()::load,
                    // A daemon thread: a slow page must not stop the close of the app.
                    background = Executor { task -> Thread(task, "bananashot-whats-new").apply { isDaemon = true }.start() },
                ),
                outsideApplications = MacIntegration.isMac() && oldAppCopy.isOutsideApplications,
                // Without a shown window the intro never starts, so the popup must not wait for it
                beforeWhatsNew = if (show) startupIntro::afterIntro else { action -> action() },
            )
            closeActions += expiryUi::close
            exportPanel.onNewExportRefused = services.expiry::showExpiredDialog
            // "Go to review" of the check before an export: the Detect tab with the detection review (the Points tab
            // shows the Detect tab). With no Detect tab, the Points tab opens the review window.
            exportPanel.onGoToReview = {
                if (!pointsPanel.showsDetectTab) clickInCode(btnPoints)
                pointsPanel.openReviewFromOutside()
            }
            exportPanel.onReportProblem = ::reportProblem
            // The button "Send a report" of a failed export: the form opens with the report, ready to send (the author, 2027-01-01).
            exportPanel.onReportFailure = { job -> feedback.open(ExportErrorReport.request(job)) }
            handle.reportProblem = ::reportProblem

            frame.add(sidebar, BorderLayout.WEST)
            frame.add(JPanel(BorderLayout()).apply {
                isOpaque = false
                add(expiryUi.bar, BorderLayout.NORTH)
                add(cards, BorderLayout.CENTER)
            }, BorderLayout.CENTER)
            frame.rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(AppShortcuts.HELP.keyStroke), "openContextHelp")
            frame.rootPane.actionMap.put("openContextHelp", object : AbstractAction() {
                override fun actionPerformed(event: java.awt.event.ActionEvent?) {
                    openContextHelp()
                }
            })

            val savedX = applicationPreferences.getInt("win.x", Int.MIN_VALUE)
            val savedY = applicationPreferences.getInt("win.y", Int.MIN_VALUE)
            val savedW = applicationPreferences.getInt("win.w", Int.MIN_VALUE)
            val savedH = applicationPreferences.getInt("win.h", Int.MIN_VALUE)
            val savedState = applicationPreferences.getInt("win.state", JFrame.NORMAL)
            // A size from the window-size option wins over a saved size (B-11 E4-T8).
            val requestedSize = WindowSize.requested()
            if (requestedSize != null) {
                frame.extendedState = JFrame.NORMAL
                frame.setSize(requestedSize.width, requestedSize.height)
                frame.setLocationRelativeTo(null)
            } else if (savedX != Int.MIN_VALUE && savedY != Int.MIN_VALUE && savedW > 0 && savedH > 0) {
                // The screen of the saved place can be disconnected now (B-13).
                frame.bounds = WindowPlacement.onScreen(java.awt.Rectangle(savedX, savedY, savedW, savedH))
                frame.extendedState = savedState
            } else {
                frame.setSize(WindowSize.DEFAULT.width, WindowSize.DEFAULT.height)
                frame.setLocationRelativeTo(null)
            }

            // The app saves the window at close, so the next start opens it at the same place and size. A maximized
            // window keeps its last normal bounds, for the "restore" button. A size from the window-size option is
            // only for this start, so the app does not save it.
            var normalBounds = frame.bounds
            frame.addComponentListener(object : java.awt.event.ComponentAdapter() {
                override fun componentResized(event: java.awt.event.ComponentEvent?) = rememberNormalBounds()
                override fun componentMoved(event: java.awt.event.ComponentEvent?) = rememberNormalBounds()
                private fun rememberNormalBounds() {
                    if (frame.extendedState == JFrame.NORMAL) normalBounds = frame.bounds
                }
            })
            fun saveWindow() {
                if (requestedSize != null) return
                runCatching {
                    applicationPreferences.putInt("win.x", normalBounds.x)
                    applicationPreferences.putInt("win.y", normalBounds.y)
                    applicationPreferences.putInt("win.w", normalBounds.width)
                    applicationPreferences.putInt("win.h", normalBounds.height)
                    // A minimized window opens normal or maximized, not minimized.
                    applicationPreferences.putInt("win.state", frame.extendedState and JFrame.ICONIFIED.inv())
                }.onFailure { failure -> logger.warn(failure) { "Cannot save the place and the size of the main window." } }
            }
            // A close action, so that a close, a restart after a language change, and an update all save the window.
            closeActions += ::saveWindow

            frame.addWindowListener(object : WindowAdapter() {
                override fun windowClosing(event: WindowEvent?) {
                    beginAnalyticsExit()
                    // The user does not see the wait for the last summary.
                    frame.isVisible = false
                    try {
                        handle.close()
                    } finally {
                        onWindowClosed()
                    }
                }
            })
            // Cmd+Q, the About item of the app menu, and the Dock icon on macOS (B-13).
            MacIntegration.install(
                mainWindow = frame,
                openAbout = { if (!runLock.on) moreDialog.value.open(AboutPage.ID) },
                dockIcon = { AppIcon.windowImages().maxByOrNull { it.getWidth(null) } },
                openHelp = ::openContextHelp,
            )

            // Active time (B-9): the main window or one of its dialogs is the active window, and somebody uses the app.
            val attendedClockFeed = AttendedClockFeed()
            closeActions += attendedClockFeed::close
            val focusManager = KeyboardFocusManager.getCurrentKeyboardFocusManager()
            var appActive = false
            val activeWindowListener = PropertyChangeListener {
                val window = focusManager.activeWindow
                val active = window != null && generateSequence(window) { it.owner }.any { it === frame }
                if (active != appActive) {
                    appActive = active
                    // A return to the app is an activity, also with the keyboard of the system (Alt+Tab).
                    if (active) AttendedClock.app.input()
                    analytics.record(AnalyticsEvent.WindowActive(active))
                }
            }
            focusManager.addPropertyChangeListener("activeWindow", activeWindowListener)
            closeActions += { focusManager.removePropertyChangeListener("activeWindow", activeWindowListener) }

            clickInCode(btnProjects)
            // After the Projects tab: in expired mode, the state hides it again and opens the Export tab.
            expiryUi.install()
            frame.isVisible = show

            // The first start shows the consent question, then the Overview help, then the hint at the Help button.
            fun showFirstLaunchOverview() {
                if (!HelpPreferences.claimFirstLaunchOverview(applicationPreferences)) return
                showHelp(HelpPage.OVERVIEW, currentHelpPage())
                helpDialog.value.addComponentListener(object : ComponentAdapter() {
                    override fun componentHidden(e: ComponentEvent) {
                        helpDialog.value.removeComponentListener(this)
                        hints.show(HintId.HELP_BUTTON, btnHelp, HELP_BUTTON_HINT)
                    }
                })
            }
            var askConsent = false
            if (show && analyticsController != null && analyticsConfig != null && services.analyticsPreferences?.resolve()?.needsChoice == true) {
                askConsent = true
                EventQueue.invokeLater {
                    AnalyticsConsentDialog.show(frame, analyticsController, analyticsConfig.privacyUrl, onClosed = {
                        startupIntro.start(frame.rootPane) { showFirstLaunchOverview() }
                    })
                }
            }

            if (show && MacIntegration.isMac()) {
                EventQueue.invokeLater { OldAppCopyNotice.offer(frame, oldAppCopy, OldAppCopy.bundleOf(System.getProperty("jpackage.app-path"))?.parentFile) }
            }
            if (show) {
                SystemLanguageNotice(languageSettings, languageSetting, languageNoticeDialogs(frame))
                    .start(SwingMainApp.languageResolution, firstStart) { task -> EventQueue.invokeLater(task) }
            }
            // The intro at the first start of 2.0, then the Overview help of a first start. It goes after the other
            // dialogs of the start that the event queue already has, and whenFree waits until they close.
            if (show && !askConsent) EventQueue.invokeLater { startupIntro.start(frame.rootPane) { showFirstLaunchOverview() } }

            return handle
        } catch (failure: Throwable) {
            try {
                handle.close()
            } catch (cleanupFailure: Throwable) {
                failure.addSuppressed(cleanupFailure)
            }
            throw failure
        }
    }
}
