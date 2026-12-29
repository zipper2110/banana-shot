package org.litvin.ui.privacy

import org.litvin.analytics.AnalyticsBuildConfig
import org.litvin.analytics.AnalyticsController
import org.litvin.analytics.AnalyticsEvent
import org.litvin.analytics.AnalyticsPreferences
import org.litvin.analytics.AnalyticsSchema
import org.litvin.analytics.ManagedAnalytics
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.Messages
import org.litvin.ui.flow.fakes.InMemoryPreferencesProvider
import org.litvin.ui.tabs.points.detect.WizardFit
import java.awt.EventQueue
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.File
import java.net.URI
import java.util.Properties
import javax.imageio.ImageIO
import kotlin.math.ceil
import kotlin.system.exitProcess

/**
 * The fit check of the analytics consent dialog (S4, the detection steps of notice 4, 2026-12-18). For each language
 * it builds the packed dialog, writes it to `<out>/consent-<language>.png` at the scale of the display, and lists the
 * problems: a text that does not fit ([WizardFit.fitProblems], [WizardFit.htmlCuts]), and a dialog that is higher than
 * the work area. The work areas are the sizes of `WizardScaleSnapshotMain.AREAS` for the scale of this JVM.
 *
 * Usage: ConsentDialogFitMain <out folder> <language code>... Start it once with -Dsun.java2d.uiScale=1.0 and once
 * with 1.25. Use one JVM for Japanese and one for each Chinese, because a JVM keeps the fonts of its first language.
 * The exit code is 1 when a dialog has a problem.
 */
object ConsentDialogFitMain {
    /** The work areas in device pixels for each display scale: 1280x700 and 1366x728 at 100 %, 1536x824 at 125 %. */
    private val AREAS = mapOf(1.0 to listOf(1280 to 700, 1366 to 728), 1.25 to listOf(1536 to 824))

    @JvmStatic
    fun main(args: Array<String>) {
        val out = File(args[0]).apply { mkdirs() }
        var problems = 0
        for (code in args.drop(1)) {
            I18n.install(Messages.of(AppLanguage.entries.first { it.code == code }))
            val lines = onEdt {
                val dialog = AnalyticsConsentDialog.build(null, controller(), URI("https://example.test/privacy")) { true }
                try {
                    dialog.addNotify()
                    dialog.validate()
                    val content = dialog.contentPane
                    val scale = dialog.graphicsConfiguration?.defaultTransform?.scaleY ?: 1.0
                    val found = WizardFit.fitProblems(dialog) + WizardFit.htmlCuts(dialog)
                    val areas = AREAS[scale] ?: AREAS.getValue(1.0)
                    val high = areas.filter { (_, h) -> dialog.height * scale > h }.map { (w, h) ->
                        "the dialog (${dialog.height} px at scale $scale) is higher than the work area ${w}x$h"
                    }
                    snapshot(content, scale, File(out, "consent-$code.png"))
                    val room = areas.minOf { it.second } - dialog.height * scale
                    listOf("$code: dialog ${dialog.width}x${dialog.height} at scale $scale, ${room.toInt()} device px below the smallest work area") + (found + high).map { "  PROBLEM $it" }
                } finally {
                    dialog.dispose()
                }
            }
            lines.forEach(::println)
            problems += lines.count { "PROBLEM" in it }
        }
        println(if (problems == 0) "OK: no problem" else "$problems problems")
        exitProcess(if (problems == 0) 0 else 1)
    }

    private fun controller() = AnalyticsController(
        AnalyticsBuildConfig.fromProperties(Properties().apply {
            setProperty(AnalyticsBuildConfig.ENDPOINT_PROPERTY, "https://analytics.example.test/v1/session")
            setProperty(AnalyticsBuildConfig.PRIVACY_URL_PROPERTY, "https://example.test/privacy/")
            setProperty(AnalyticsBuildConfig.NOTICE_VERSION_PROPERTY, AnalyticsSchema.NOTICE_VERSION.toString())
        }) as AnalyticsBuildConfig.Enabled,
        AnalyticsPreferences(InMemoryPreferencesProvider().node("analytics")),
        sessionFactory = { _, _, _ -> NoSession },
    )

    private object NoSession : ManagedAnalytics {
        override fun record(event: AnalyticsEvent) = Unit
        override fun close() = Unit
    }

    private fun snapshot(pane: java.awt.Container, scale: Double, file: File) {
        val image = BufferedImage(ceil(pane.width * scale).toInt().coerceAtLeast(1), ceil(pane.height * scale).toInt().coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.transform(AffineTransform.getScaleInstance(scale, scale))
        pane.printAll(g)
        g.dispose()
        ImageIO.write(image, "png", file)
    }

    private fun <T> onEdt(block: () -> T): T {
        var result: Result<T>? = null
        EventQueue.invokeAndWait { result = runCatching(block) }
        return result!!.getOrThrow()
    }
}
