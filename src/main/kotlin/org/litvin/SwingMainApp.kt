package org.litvin

import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.analytics.AnalyticsEvent
import org.litvin.app.AppDataPaths
import org.litvin.app.AppRestart
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.LanguageSettings
import org.litvin.i18n.Messages
import org.litvin.app.AppServices
import org.litvin.app.CrashReporting
import org.litvin.app.WindowSize
import org.litvin.app.InstanceLock
import org.litvin.app.MacIntegration
import org.litvin.app.PreferencesProvider
import org.litvin.app.SwingApplicationFactory
import org.litvin.app.SwingApplicationHandle
import org.litvin.license.check.ExpiryController
import org.litvin.ui.commons.AppLook
import org.litvin.ui.commons.AppTheme
import org.litvin.ui.commons.SwingUserDialogService
import org.litvin.ui.commons.ThemePreferences
import org.litvin.ui.expiry.CheckingDateWindow
import java.awt.EventQueue
import java.awt.Toolkit
import org.litvin.i18n.tr
import org.litvin.i18n.I18n

object SwingMainApp {
    private val logger = KotlinLogging.logger {}

    // macOS has the Dock, not a taskbar (B-13).
    private val ALREADY_RUNNING_MESSAGE
        get() = tr(if (MacIntegration.isMac()) "app.alreadyRunning.mac" else "app.alreadyRunning", "app" to AppInfo.NAME)

    private val UNEXPECTED_ERROR get() = tr("app.unexpectedError")

    private val STARTUP_ERROR get() = tr("app.startupError")

    @Volatile
    private var instanceLock: InstanceLock? = null

    /** The language of this start (B-11). The main window reads it for the Language row and the notice. */
    @Volatile
    var languageResolution: LanguageSettings.Resolution? = null
        private set

    @JvmStatic
    fun main(args: Array<String>) {
        // The order of the first steps is in build-expiry-spec.md, "Velopack hook processes".
        // 1. Use the proxy settings of the system (Windows or macOS). Java reads this property only one time,
        //    at the first network request of the process, so it must come before all other code ("Proxy").
        System.setProperty("java.net.useSystemProxies", "true")
        // The name in the app menu of macOS ("About BananaShot", "Quit BananaShot"). Without it, macOS shows the
        // name of the main class there. AWT reads it one time, before the first window (B-13).
        System.setProperty("apple.awt.application.name", AppInfo.NAME)
        // The menu bar of the main window (the Help menu) goes into the menu bar of macOS (B-13).
        System.setProperty(MacIntegration.SCREEN_MENU_BAR, "true")
        // 2. The Velopack setup starts the app with a hook argument when it installs, updates, or
        //    removes the app. The app has no task for a hook: exit at once, with no UI, no lock,
        //    and no read or write of the saved time.
        if (VelopackHooks.isHookProcess(args)) {
            kotlin.system.exitProcess(0)
        }
        // 3. The lock of B-19 and the time steps come after these steps (takeInstanceLock below).
        if (args.contains("--diagnostics")) {
            kotlin.system.exitProcess(DistributionDiagnostics.run())
        }
        org.litvin.shared.util.Edition.readArguments(args)
        logger.info {
            "${AppInfo.NAME} ${AppInfo.version}${if (org.litvin.shared.util.Edition.isPaid) " (paid)" else ""} started on ${System.getProperty("os.name")} ${System.getProperty("os.version")}, " +
                "Java ${System.getProperty("java.version")}, pid ${ProcessHandle.current().pid()}."
        }
        // The bundled scoreboard fonts (B-13, step 10): Java measures with them, and libass and mpv read the folder.
        org.litvin.shared.util.BundledFonts.registerInJava()
        org.litvin.shared.util.BundledFonts.directoryOrNull()
        // A fixed size of the main window, for a check of the layout (B-11 E4-T8). The argument sets the property, so
        // the window and a restart after a language change read the same value.
        (WindowSize.argumentValue(args) ?: System.getProperty(WindowSize.PROPERTY))?.let { value ->
            val size = WindowSize.parse(value)
            if (size != null) {
                System.setProperty(WindowSize.PROPERTY, size.toString())
                logger.info { "The main window opens at $size from the window-size option." }
            } else {
                System.clearProperty(WindowSize.PROPERTY)
                logger.warn {
                    "The window size \"$value\" is wrong, so the app ignores it. Give the width and the height from " +
                        "${WindowSize.MIN} to ${WindowSize.MAX}, for example ${WindowSize.ARGUMENT}${WindowSize.DEFAULT}."
                }
            }
        }
        // The language comes before all texts. It does not change the default locale of the JVM (B-11 plan, section 1).
        installLanguage()
        try {
            // The saved theme sets the seed colors of the Palette before the app makes a component.
            val (theme, accent) = runCatching {
                val themePreferences = ThemePreferences(PreferencesProvider.production().node(PreferencesProvider.APPLICATION))
                val theme = themePreferences.load()
                theme to themePreferences.accentFor(theme)
            }.getOrDefault(AppTheme.DEFAULT to AppTheme.DEFAULT.accent)
            AppLook.start(theme, accent)
        } catch (failure: Exception) {
            logger.warn(failure) { "Failed to initialize FlatLaf look and feel." }
        }

        configureDisplayScaling()
        configureTextRendering()

        if (!takeInstanceLock(AppRestart.isRestart(args))) {
            kotlin.system.exitProcess(0)
        }
        // The crash marker comes after the lock: two instances must not write the same marker (B-67).
        val previousCrash = CrashReporting.start()

        val services = try {
            AppServices.production(CrashReporting.analyticsCrash(previousCrash))
        } catch (failure: Throwable) {
            logger.error(failure) { "Application startup failed." }
            SwingUserDialogService().showError(null, failure.message ?: failure.toString(), STARTUP_ERROR)
            return
        }

        // 4. The time steps and the expiry check, after the lock and before the main window and a project
        //    ("Time and the clock", "Expiry check").
        try {
            if (services.expiry.start() == ExpiryController.StartPath.DATE_CHECK) {
                // Path A of "Start of a build that looks expired": a maximum of 15 seconds before the main window.
                CheckingDateWindow.during { services.expiry.runDateCheck() }
            }
        } catch (failure: Throwable) {
            logger.error(failure) { "The expiry check at start failed." }
            SwingUserDialogService().showError(null, failure.message ?: failure.toString(), STARTUP_ERROR)
            runCatching { services.close() }
            return
        }

        EventQueue.invokeLater {
            var handle: SwingApplicationHandle? = null
            Thread.setDefaultUncaughtExceptionHandler { _, failure ->
                logger.error(failure) { "Unexpected uncaught Swing error." }
                // The analytics send only the count, not the exception (B-9).
                services.analyticsController?.record(AnalyticsEvent.UncaughtError)
                val message = failure.message ?: failure.toString()
                // "Report this problem" opens the feedback form after the main window exists (T3 of B-8).
                val onReport = handle?.reportProblem?.let { report -> { EventQueue.invokeLater { report(UNEXPECTED_ERROR, message) } } }
                services.dialogs.showReportableError(null, message, UNEXPECTED_ERROR, onReport)
            }

            try {
                WindowsGpuPreference.ensureHighPerformancePreference()
                AppLook.installBaseFont()
                // The user (2026-12-28): each window paints itself fully again after a change of its screen
                org.litvin.ui.commons.ScreenChangeRepaint.installForAllWindows()
                handle = SwingApplicationFactory.create(
                    services = services,
                    onWindowClosed = { kotlin.system.exitProcess(0) },
                )
                CrashReporting.startWatchdog()
                // After the other start dialogs of this event: the popup of a crash of the previous session (B-67).
                val created = handle
                EventQueue.invokeLater {
                    CrashReporting.showPopup(previousCrash, created?.frame, services.dialogs, created?.reportProblem)
                }
            } catch (failure: Throwable) {
                logger.error(failure) { "Application startup failed." }
                services.dialogs.showError(null, failure.message ?: failure.toString(), STARTUP_ERROR)
                try {
                    services.close()
                } catch (cleanupFailure: Throwable) {
                    failure.addSuppressed(cleanupFailure)
                }
            }
        }
    }

    /**
     * Reads the language setting and installs the texts of the language (B-11). A failure gives English.
     */
    private fun installLanguage() {
        val resolution = try {
            LanguageSettings(PreferencesProvider.production().node(PreferencesProvider.APPLICATION)).resolve()
        } catch (failure: Exception) {
            logger.warn(failure) { "Cannot read the language setting. The app uses English." }
            LanguageSettings.Resolution(AppLanguage.SOURCE, LanguageSettings.Source.SYSTEM)
        }
        languageResolution = resolution
        I18n.install(Messages.of(resolution.language, pseudo = resolution.pseudo))
        logger.info { "The app language is ${resolution.language.code} (${resolution.source}${if (resolution.pseudo) ", qps" else ""})." }
    }

    /**
     * Takes the lock of B-19 before the app reads or writes its state. Returns false when another
     * instance runs: then the user sees a message, and the process must quit. After a restart ([restart]), the
     * old process can still hold the lock for some seconds, so the new process waits for it.
     */
    private fun takeInstanceLock(restart: Boolean): Boolean {
        val lockFile = AppDataPaths.production().instanceLock
        var result = InstanceLock.acquire(lockFile)
        if (restart) {
            val end = System.currentTimeMillis() + AppRestart.LOCK_WAIT_MILLIS
            while (result == InstanceLock.Result.HeldByOtherInstance && System.currentTimeMillis() < end) {
                Thread.sleep(250)
                result = InstanceLock.acquire(lockFile)
            }
        }
        return when (result) {
            is InstanceLock.Result.Acquired -> {
                // Keep the lock reachable. If the channel is collected, Windows releases the lock.
                instanceLock = result.lock
                true
            }
            InstanceLock.Result.HeldByOtherInstance -> {
                logger.info { "Another instance has the lock $lockFile. This start quits." }
                SwingUserDialogService().showInfo(null, ALREADY_RUNNING_MESSAGE, AppInfo.NAME)
                false
            }
            is InstanceLock.Result.Failed -> {
                logger.warn(result.cause) { "Cannot lock $lockFile. The app starts without the instance lock." }
                true
            }
        }
    }

    private fun configureDisplayScaling() {
        val javaSpec = (System.getProperty("java.specification.version") ?: "11").trim()
        val major = javaSpec.toDoubleOrNull() ?: 11.0

        if (System.getProperty("sun.java2d.uiScale.enabled") == null) {
            System.setProperty("sun.java2d.uiScale.enabled", "true")
        }

        if (major < 9) {
            if (System.getProperty("sun.java2d.dpiaware") == null) {
                System.setProperty("sun.java2d.dpiaware", "true")
            }
            if (System.getProperty("sun.java2d.uiScale") == null) {
                val scale = Toolkit.getDefaultToolkit().screenResolution.toDouble() / 96.0
                if (scale >= 1.25) {
                    val value = String.format(java.util.Locale.US, "%.2f", scale)
                    System.setProperty("sun.java2d.uiScale", value)
                }
            }
        }
    }

    private fun configureTextRendering() {
        try {
            val override = System.getProperty("bananashot.textAA")
                ?: System.getenv("BANANASHOT_TEXT_AA")
            val isWindows = (System.getProperty("os.name") ?: "").lowercase().contains("win")
            val value = when (override?.lowercase()?.trim()) {
                null, "", "auto" -> if (isWindows) "lcd_hrgb" else "on"
                "off" -> "off"
                "on" -> "on"
                "lcd" -> "lcd"
                "lcd-hrgb", "lcd_hrgb" -> "lcd_hrgb"
                "lcd-hbgr", "lcd_hbgr" -> "lcd_hbgr"
                "lcd-vrgb", "lcd_vrgb" -> "lcd_vrgb"
                "lcd-vbgr", "lcd_vbgr" -> "lcd_vbgr"
                else -> if (isWindows) "lcd_hrgb" else "on"
            }
            System.setProperty("swing.aatext", if (value == "off") "false" else "true")
            System.setProperty("awt.useSystemAAFontSettings", value)
            System.setProperty("sun.java2d.fractionalmetrics", "on")
        } catch (_: Throwable) {
            System.setProperty("swing.aatext", "true")
            System.setProperty("awt.useSystemAAFontSettings", "on")
        }
    }
}
