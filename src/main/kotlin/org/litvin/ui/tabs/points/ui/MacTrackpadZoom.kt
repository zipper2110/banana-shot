package org.litvin.ui.tabs.points.ui

import io.github.oshai.kotlinlogging.KotlinLogging
import java.awt.MouseInfo
import java.lang.reflect.Proxy
import javax.swing.JComponent
import javax.swing.SwingUtilities
import kotlin.math.exp

/**
 * The trackpad pinch zoom of the Points timeline on macOS. Swing gives no pinch event. The JDK of macOS has the class
 * com.apple.eawt.event.GestureUtilities in java.desktop, but it does not export the package. The app uses the class
 * only through reflection and only on macOS, so the Windows build and the Windows run do not change. The launcher
 * must give `--add-exports java.desktop/com.apple.eawt.event=ALL-UNNAMED` (distribution/macos/build-app-image.sh).
 * Without it, [install] writes one log line and the pinch does nothing. Cmd + wheel still zooms.
 */
internal object MacTrackpadZoom {
    private val logger = KotlinLogging.logger {}

    private const val PACKAGE = "com.apple.eawt.event"

    /**
     * The zoom factor is exp(PINCH_GAIN x magnification). macOS gives the pinch as many small steps (about 0.01 to
     * 0.05 each). A full pinch of two fingers gives about 1 in all, so it zooms by about 4.5.
     */
    const val PINCH_GAIN = 1.5

    /** The largest magnification of one step. A larger value is a fault of the system. */
    const val MAX_STEP = 0.5

    private val isMac: Boolean = System.getProperty("os.name").orEmpty().startsWith("Mac", ignoreCase = true)

    /** The result is logged only once in a run, because the app makes a new timeline for each project. */
    @Volatile
    private var logged = false

    /** The zoom factor of one pinch step [magnification] (more than 0 is a pinch out, which zooms in). */
    fun factor(magnification: Double): Double =
        if (magnification.isFinite()) exp(PINCH_GAIN * magnification.coerceIn(-MAX_STEP, MAX_STEP)) else 1.0

    /**
     * Adds a pinch listener to [component] on macOS. A pinch calls [zoomAtX] with the zoom factor and the x of the
     * pointer in [component], on the event thread. Returns true when the listener is on. On other systems it does
     * nothing and returns false.
     */
    fun install(component: JComponent, zoomAtX: (factor: Double, x: Int) -> Unit): Boolean {
        if (!isMac) return false
        return try {
            val listenerType = Class.forName("$PACKAGE.MagnificationListener")
            val getMagnification = Class.forName("$PACKAGE.MagnificationEvent").getMethod("getMagnification")
            val add = Class.forName("$PACKAGE.GestureUtilities")
                .getMethod("addGestureListenerTo", JComponent::class.java, Class.forName("$PACKAGE.GestureListener"))
            val listener = Proxy.newProxyInstance(MacTrackpadZoom::class.java.classLoader, arrayOf(listenerType)) { proxy, method, args ->
                when (method.name) {
                    "magnify" -> onMagnify(component, getMagnification.invoke(args[0]) as Double, zoomAtX).let { null }
                    "equals" -> proxy === args?.getOrNull(0)
                    "hashCode" -> System.identityHashCode(proxy)
                    "toString" -> "MacTrackpadZoom"
                    else -> null
                }
            }
            add.invoke(null, component, listener)
            logOnce { logger.info { "Trackpad pinch zoom of the timeline is on." } }
            true
        } catch (e: Exception) {
            logOnce { logger.info { "Trackpad pinch zoom of the timeline is off (${e.javaClass.simpleName}: ${e.message}). Cmd + wheel zooms." } }
            false
        } catch (e: LinkageError) {
            logOnce { logger.info { "Trackpad pinch zoom of the timeline is off (${e.javaClass.simpleName}: ${e.message}). Cmd + wheel zooms." } }
            false
        }
    }

    private fun onMagnify(component: JComponent, magnification: Double, zoomAtX: (Double, Int) -> Unit) {
        val zoom = Runnable {
            // The gesture goes to the component under the pointer. Its event has no position: the pointer gives it.
            val x = MouseInfo.getPointerInfo()?.location?.let { pointer ->
                SwingUtilities.convertPointFromScreen(pointer, component)
                pointer.x
            } ?: (component.width / 2)
            zoomAtX(factor(magnification), x)
        }
        if (SwingUtilities.isEventDispatchThread()) zoom.run() else SwingUtilities.invokeLater(zoom)
    }

    private fun logOnce(log: () -> Unit) {
        if (logged) return
        logged = true
        log()
    }
}
