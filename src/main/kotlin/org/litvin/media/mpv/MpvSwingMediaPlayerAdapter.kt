package org.litvin.media.mpv

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.ApplicationLayout
import org.litvin.adjustments.AdjustmentsV1
import org.litvin.adjustments.ColorTimeline
import org.litvin.adjustments.GeometryTimeline
import org.litvin.media.ImageOverlay
import org.litvin.media.OverlayShape
import org.litvin.media.PlayerStatus
import org.litvin.media.ReplaySound
import org.litvin.media.ReplayView
import org.litvin.media.SeekLead
import org.litvin.media.SourceVideo
import org.litvin.media.SwingMediaPlayer
import org.litvin.media.VideoErrorViewFactory
import org.litvin.media.VideoOverlay
import org.litvin.media.VideoProblem
import org.litvin.shared.util.AppActivities
import org.litvin.shared.util.AppActivity
import java.awt.BorderLayout
import java.awt.Canvas
import java.awt.CardLayout
import java.awt.Color
import java.awt.Component
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Window
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.HierarchyBoundsAdapter
import java.awt.event.HierarchyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.JPanel
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToLong

/**
 * Swing media player backed by libmpv.
 *
 * On Windows, mpv renders into a child window of a heavyweight [Canvas] (the `wid` option). mpv decodes on the GPU
 * (d3d11va) and renders with libplacebo (vo=gpu-next). The `tr-adjust.hook` shader applies the color and
 * geometry adjustments with the same math as the FFmpeg export. Parameter changes do not reload the video.
 *
 * On macOS, mpv has no `wid`. mpv renders with vo=gpu-next on Vulkan (MoltenVK) in its own borderless window and
 * decodes with VideoToolbox. [MacVideoWindow] keeps that window over the canvas as a child window (B-13).
 *
 * Deactivation unloads the file (this releases the decoder) but keeps the mpv instance.
 * Activation loads the file again at the last position.
 *
 * When the file does not open, the player shows the view from [errorViews] in place of the video.
 * The Retry button of the view, a tab change, and play load the file again. Without [errorViews] the area stays black.
 */
class MpvSwingMediaPlayerAdapter(errorViews: VideoErrorViewFactory? = null) : SwingMediaPlayer {
    private companion object {
        private val logger = KotlinLogging.logger {}
        private val playerIds = AtomicInteger(0)

        /** Only one player keeps a file loaded, so only one hardware decoder runs. */
        private val activeLock = Any()
        private var activePlayer: MpvSwingMediaPlayerAdapter? = null
        private const val EDITOR_OVERLAY_ID = "1"
        private const val SCOREBOARD_OVERLAY_ID = "2"

        /**
         * The z order of the editor overlay. The scoreboard and the comments have z 0, so the outline and the handles
         * draw above them. Without it, the shadow of a comment can hide the lower edge of the outline.
         */
        private const val EDITOR_OVERLAY_Z = "1"

        /** The id of the image overlay. The `overlay-add` ids are separate from the `osd-overlay` ids. */
        private const val IMAGE_OVERLAY_ID = "0"
        private const val EDITOR_MARGIN_VERTICAL = 0.07
        private const val EDITOR_MARGIN_HORIZONTAL = 0.04
        private const val VIDEO_CARD = "video"
        private const val ERROR_CARD = "error"
    }

    private val playerId = playerIds.incrementAndGet()
    private val isMac = Platform.isMac()
    private val canvas = VideoCanvas()

    /** macOS only: the mpv window over the canvas. Use it on the event dispatch thread. */
    private var macWindow: MacVideoWindow? = null

    /** macOS only: the last `window-id` of mpv. */
    @Volatile private var macWindowId = 0L
    private val errorView = errorViews?.create(onRetry = { activatePreview("retry") })

    // The canvas is a native window, so a Swing view cannot show over it. The card layout hides the canvas
    // (and the mpv window in it) while the error view shows. The canvas stays displayable, so mpv keeps running.
    private val cards = CardLayout()

    /** False while the error view shows in place of the video. */
    private var videoCardOn = true

    /**
     * The card of the video. The canvas is not a card itself: a card layout with no visible card shows its first card
     * again at the next layout, and only [syncCanvasVisible] must set the visibility of the canvas.
     */
    private val videoCard = JPanel(BorderLayout()).apply {
        isOpaque = false
        add(canvas, BorderLayout.CENTER)
    }
    private val host = JPanel(cards).apply {
        isOpaque = true
        background = Color.BLACK
        isFocusable = true
        add(videoCard, VIDEO_CARD)
        errorView?.let { add(it.component, ERROR_CARD) }
        // The canvas follows the showing state of this panel (see syncCanvasVisible).
        addHierarchyListener { e ->
            val flags = HierarchyEvent.SHOWING_CHANGED.toLong() or HierarchyEvent.DISPLAYABILITY_CHANGED.toLong()
            if (e.changeFlags and flags != 0L) syncCanvasVisible()
        }
    }
    override val component: Component get() = host

    override var onReady: (() -> Unit)? = null
    override var onStatusChanged: ((PlayerStatus) -> Unit)? = null
    override var onTimeChanged: ((Long) -> Unit)? = null

    @Volatile private var core: MpvCore? = null

    /** Why the last [ensureCore] made no mpv instance, or null when it did not fail. */
    @Volatile private var coreProblem: VideoProblem? = null
    @Volatile private var mediaFile: File? = null
    @Volatile private var fileLoaded = false
    @Volatile private var active = true
    @Volatile private var paused = true
    @Volatile private var durationMs = 0L
    @Volatile private var lastKnownTimeMs = 0L

    /** The start position of the last `loadfile` command. */
    @Volatile private var loadStartMs = 0L

    /**
     * The target of a seek that came while the file was loading, and that the adapter sent when the file loaded.
     * While it is set, time updates far from the target come from the old start position, and the adapter ignores them.
     */
    @Volatile private var pendingSeekMs: Long? = null
    @Volatile private var frameDurationMs = 40L
    @Volatile private var framesPerSecond = 0.0

    /** The frame rates and the sound of a source of several files (B-100). Null for one video file. */
    @Volatile private var joined: JoinedPreview? = null
    /** The time of the frame that the last frame step shows. It has the exact frame time, so many steps do not drift. */
    @Volatile private var frameStepCursorMs: Double? = null
    @Volatile private var playbackRate = 1.0f
    @Volatile private var lastStatus = PlayerStatus.STOPPED

    @Volatile private var videoWidth = 0
    @Volatile private var videoHeight = 0
    /** The rotation tag of the video, in clockwise degrees. [videoWidth] and [videoHeight] are before this rotation. */
    @Volatile private var videoRotate = 0
    @Volatile private var colorMatrix: String? = null
    @Volatile private var colorLevels: String? = null

    /**
     * The last values of the playback counts, from the property events of mpv. The log reads them here and does not
     * ask mpv: a call into mpv on the event dispatch thread can wait for the main thread of macOS while VoiceOver
     * makes the main thread wait for the event dispatch thread (B-13, step 6).
     */
    @Volatile private var playback = PlaybackCounts()
    @Volatile private var adjustments = AdjustmentsV1()
    @Volatile private var appliedShaderOpts: String? = null

    @Volatile private var previewOverlay: VideoOverlay? = null
    @Volatile private var imageOverlay: ImageOverlay? = null

    /** The size of the image overlay that mpv shows, or null when it shows none. */
    private var imageOverlaySize: Dimension? = null
    @Volatile private var osdWidth = 0
    @Volatile private var osdHeight = 0
    @Volatile private var osdMarginTop = 0
    @Volatile private var osdMarginBottom = 0
    @Volatile private var osdMarginLeft = 0
    @Volatile private var osdMarginRight = 0

    @Volatile private var cropEditing = false
    @Volatile private var replayView: ReplayView? = null
    @Volatile private var replaySound: ReplaySound? = null
    @Volatile override var onPlaybackRestart: (() -> Unit)? = null
    @Volatile private var editorShapes: List<OverlayShape>? = null
    @Volatile private var boundsChangePending = false
    override var onVideoBoundsChanged: (() -> Unit)? = null

    /** macOS only: mpv closed for a sleep, and the wake must load the file again. Use it on the event dispatch thread. */
    private var closedForSleep = false

    // The guard keeps only a weak reference, so the player keeps this object.
    private val sleepHook = object : SleepAwarePreview {
        override fun suspendForSleep() = closeForSleep()
        override fun resumeAfterSleep() = reopenAfterSleep()
    }

    init {
        if (isMac) MacPreviewSleep.register(sleepHook)
    }

    private inner class VideoCanvas : Canvas() {
        init {
            background = Color.BLACK
            isFocusable = false
            // The mpv window is disabled (see disableNativeInput), so Windows sends mouse input to this canvas.
            // Forward it to the host panel, where the application attaches its listeners.
            val forward = object : MouseAdapter() {
                override fun mousePressed(e: MouseEvent) {
                    host.requestFocusInWindow()
                    redispatch(e)
                }
                override fun mouseReleased(e: MouseEvent) = redispatch(e)
                override fun mouseClicked(e: MouseEvent) = redispatch(e)
                override fun mouseDragged(e: MouseEvent) = redispatch(e)
                override fun mouseMoved(e: MouseEvent) = redispatch(e)
                override fun mouseWheelMoved(e: MouseWheelEvent) = redispatch(e)
            }
            addMouseListener(forward)
            addMouseMotionListener(forward)
            addMouseWheelListener(forward)
            if (isMac) followCanvasOnMac()
        }

        /** The mpv window of macOS is not a part of the canvas, so it must follow the bounds and the visibility of the canvas. */
        private fun followCanvasOnMac() {
            addComponentListener(object : ComponentAdapter() {
                override fun componentResized(e: ComponentEvent) = updateMacWindow()
                override fun componentMoved(e: ComponentEvent) = updateMacWindow()
                override fun componentShown(e: ComponentEvent) = updateMacWindow()
                override fun componentHidden(e: ComponentEvent) = updateMacWindow()
            })
            addHierarchyListener { e ->
                val flags = HierarchyEvent.SHOWING_CHANGED.toLong() or HierarchyEvent.PARENT_CHANGED.toLong()
                if (e.changeFlags and flags != 0L) updateMacWindow()
            }
            addHierarchyBoundsListener(object : HierarchyBoundsAdapter() {
                // A child window moves with its parent window, so only a move inside the window needs an update.
                override fun ancestorMoved(e: HierarchyEvent) {
                    if (e.changed !is Window) updateMacWindow()
                }
                override fun ancestorResized(e: HierarchyEvent) = updateMacWindow()
            })
        }

        private fun redispatch(e: MouseEvent) {
            host.dispatchEvent(SwingUtilities.convertMouseEvent(this, e, host))
        }

        override fun update(g: Graphics) = Unit

        override fun paint(g: Graphics) {
            if (core == null) {
                g.color = Color.BLACK
                g.fillRect(0, 0, width, height)
            }
        }

        override fun addNotify() {
            super.addNotify()
            SwingUtilities.invokeLater { onCanvasDisplayable() }
        }

        override fun removeNotify() {
            destroyCore("canvas removed")
            super.removeNotify()
        }
    }

    // ---- Lifecycle -----------------------------------------------------------------------------------

    private fun onCanvasDisplayable() {
        if (active && mediaFile != null && !fileLoaded) loadCurrentFile("canvas displayable")
    }

    /** Returns the mpv instance, or null. [coreProblem] is set when the reason is an error and not a wait for the canvas. */
    private fun ensureCore(): MpvCore? {
        core?.let { return it }
        coreProblem = null
        if (!canvas.isDisplayable) return null
        val lib = LibMpv.instanceOrNull()
        if (lib == null) {
            coreProblem = VideoProblem.previewFailure(LibMpv.loadFailure(), LibMpv.loadErrorCode)
            return null
        }
        val wid = if (isMac) 0L else Native.getComponentID(canvas)
        if (!isMac && wid == 0L) return null
        val shader = MpvShaderFile.path()
        val options = buildList {
            add("config" to "no")
            add("load-scripts" to "no")
            add("ytdl" to "no")
            add("osc" to "no")
            add("terminal" to "no")
            add("input-default-bindings" to "no")
            add("input-vo-keyboard" to "no")
            add("input-cursor" to "no")
            add("cursor-autohide" to "no")
            add("osd-level" to "0")
            add("idle" to "yes")
            add("keep-open" to "always")
            add("pause" to "yes")
            add("vo" to "gpu-next")
            if (isMac) addAll(macWindowOptions()) else {
                add("gpu-api" to "d3d11")
                add("hwdec" to "d3d11va,auto-safe")
            }
            // HDR sources: no per-frame peak detection. With it, the tone mapping brightens the whole frame
            // when the Highlights control darkens the brightest areas, so the preview shows the opposite change.
            add("hdr-compute-peak" to "no")
            add("hr-seek" to "yes")
            add("hr-seek-framedrop" to "no")
            // Interlaced video of a camcorder: make full pictures, as the export does. Other videos do not change.
            add("deinterlace" to "auto")
            add("background-color" to "#000000")
            if (!isMac) add("wid" to wid.toString())
            if (shader != null) add("glsl-shaders" to shader.absolutePath)
            // The scoreboard and the comments of the preview (osd-overlay and sub-add) use the bundled fonts, as
            // the export does (B-13, step 10).
            org.litvin.shared.util.BundledFonts.directoryOrNull()?.let { fonts ->
                add("osd-fonts-dir" to fonts.absolutePath)
                add("sub-fonts-dir" to fonts.absolutePath)
            }
        }
        // Before mpv makes its window: in full screen, the window must not go to a new Space.
        if (isMac) MacMpvWindowClass.ensureInstalled()
        return try {
            MpvCore(lib, options, "player-$playerId", ::handleEvent).also { created ->
                created.observe("time-pos", LibMpv.FORMAT_DOUBLE)
                created.observe("duration", LibMpv.FORMAT_DOUBLE)
                created.observe("pause", LibMpv.FORMAT_FLAG)
                created.observe("container-fps", LibMpv.FORMAT_DOUBLE)
                created.observe("video-params/w", LibMpv.FORMAT_INT64)
                created.observe("video-params/h", LibMpv.FORMAT_INT64)
                created.observe("video-params/rotate", LibMpv.FORMAT_INT64)
                created.observe("video-params/colormatrix", LibMpv.FORMAT_STRING)
                created.observe("video-params/colorlevels", LibMpv.FORMAT_STRING)
                created.observe("osd-dimensions/w", LibMpv.FORMAT_INT64)
                created.observe("osd-dimensions/h", LibMpv.FORMAT_INT64)
                created.observe("osd-dimensions/mt", LibMpv.FORMAT_INT64)
                created.observe("osd-dimensions/mb", LibMpv.FORMAT_INT64)
                created.observe("hwdec-current", LibMpv.FORMAT_STRING)
                created.observe("current-vo", LibMpv.FORMAT_STRING)
                created.observe("decoder-frame-drop-count", LibMpv.FORMAT_INT64)
                created.observe("frame-drop-count", LibMpv.FORMAT_INT64)
                created.observe("vo-delayed-frame-count", LibMpv.FORMAT_INT64)
                created.observe("osd-dimensions/ml", LibMpv.FORMAT_INT64)
                created.observe("osd-dimensions/mr", LibMpv.FORMAT_INT64)
                core = created
                logger.info { "Created mpv preview #$playerId (wid=$wid, shader=${shader?.absolutePath})" }
                if (isMac) startMacWindow(created)
            }
        } catch (t: Throwable) {
            logger.warn(t) { "Failed to create mpv preview #$playerId" }
            coreProblem = VideoProblem.previewFailure(t, null)
            null
        }
    }

    private fun destroyCore(reason: String) {
        releaseActive()
        AppActivities.set(AppActivity.PLAYBACK, this, false)
        val old = core ?: return
        core = null
        // The counts belong to a loaded file.
        val stats = if (fileLoaded) ". $playback" else ""
        fileLoaded = false
        appliedShaderOpts = null
        imageOverlaySize = null
        logger.info { "Destroying mpv preview #$playerId: $reason$stats" }
        if (isMac) {
            macWindow?.close()
            macWindow = null
            macWindowId = 0L
            // On macOS, mpv closes its window on the main thread and waits for it. The main thread can wait for the
            // event dispatch thread, so the event dispatch thread must not wait for mpv.
            Thread({ old.close() }, "mpv-close-$playerId").apply { isDaemon = true }.start()
        } else {
            old.close()
        }
    }

    // ---- macOS window -----------------------------------------------------------------------------------

    /** The options of the mpv window on macOS: no border, no input, no focus, and no own size. */
    private fun macWindowOptions(): List<Pair<String, String>> = buildList {
        add("gpu-api" to "vulkan")
        add("gpu-context" to "macvk")
        add("hwdec" to "videotoolbox,auto-safe")
        // Do not use the coreaudio audio output. In mpv 0.41.0 its init can fail ("unable to set the input
        // channel layout", -50). Then mpv frees the audio output but keeps its CoreAudio device listener. At the
        // next device change (for example, sleep), CoreAudio calls the listener with freed memory and the app
        // crashes. The avfoundation output adds its listener only after a successful init.
        add("ao" to "avfoundation")
        // The window exists also without a file. Then the window-id stays the same for the life of the mpv instance.
        add("force-window" to "yes")
        add("border" to "no")
        add("input-cursor-passthrough" to "yes")
        add("window-dragging" to "no")
        add("focus-on" to "never")
        add("auto-window-resize" to "no")
        add("keepaspect-window" to "no")
        // The first frame of the window, in device pixels, until MacVideoWindow attaches it.
        macInitialGeometry()?.let { add("geometry" to it) }
    }

    private fun macInitialGeometry(): String? {
        if (!canvas.isShowing || canvas.width <= 0 || canvas.height <= 0) return null
        val configuration = canvas.graphicsConfiguration ?: return null
        val scale = configuration.defaultTransform.scaleX
        val screen = configuration.bounds
        val location = canvas.locationOnScreen
        fun px(points: Int) = (points * scale).toInt()
        return "${px(canvas.width)}x${px(canvas.height)}+${px(location.x - screen.x)}+${px(location.y - screen.y)}"
    }

    /** Makes the [MacVideoWindow] and gives it the mpv window when mpv has made it. */
    private fun startMacWindow(created: MpvCore) {
        macWindow = MacVideoWindow(canvas, "#$playerId")
        // mpv makes its window on its own thread. Do not wait for it on the event dispatch thread.
        Thread({
            repeat(200) {
                if (core !== created || created.isClosed) return@Thread
                if (refreshMacWindowId(created)) return@Thread
                Thread.sleep(25)
            }
            logger.warn { "mpv preview #$playerId: mpv made no macOS window" }
        }, "mpv-window-$playerId").apply { isDaemon = true }.start()
    }

    /** Reads `window-id`. Do not call it on the event dispatch thread. Returns true when mpv has a window. */
    private fun refreshMacWindowId(created: MpvCore): Boolean {
        val id = created.getProperty("window-id")?.toLongOrNull() ?: 0L
        if (id != 0L && id != macWindowId) {
            macWindowId = id
            SwingUtilities.invokeLater { if (core === created) macWindow?.setMpvWindow(id) }
        }
        return id != 0L
    }

    private fun updateMacWindow() {
        macWindow?.update()
    }

    override fun activatePreview(reason: String) {
        active = true
        if (mediaFile != null && !fileLoaded) loadCurrentFile("activate: $reason")
    }

    override fun deactivatePreview(reason: String) {
        active = false
        releaseActive()
        val current = core ?: return
        if (!fileLoaded) return
        lastKnownTimeMs = currentTimeMs()
        fileLoaded = false
        logger.info { "Unloading mpv preview #$playerId at ${lastKnownTimeMs}ms: $reason. $playback" }
        current.commandSync("stop")
    }

    override fun close() {
        active = false
        MacPreviewSleep.unregister(sleepHook)
        destroyCore("close")
    }

    /** Closes mpv before a sleep. The player keeps the file and the position, and shows the video as paused. */
    private fun closeForSleep() {
        if (core == null) return
        val wasPlaying = fileLoaded && !paused
        closedForSleep = true
        destroyCore("sleep")
        paused = true
        if (wasPlaying) setStatus(PlayerStatus.PAUSED)
    }

    /** Loads the file again after a sleep, paused at the last position, when this player showed it. */
    private fun reopenAfterSleep() {
        if (!closedForSleep) return
        closedForSleep = false
        if (active && mediaFile != null && !fileLoaded && canvas.isDisplayable) loadCurrentFile("wake")
    }

    // ---- Media -----------------------------------------------------------------------------------------

    override fun load(file: File) {
        mediaFile = file
        durationMs = 0L
        lastKnownTimeMs = 0L
        frameStepCursorMs = null
        videoWidth = 0
        videoHeight = 0
        fileLoaded = false
        active = true
        // An error of the previous video does not apply to the new video.
        onEdt { showVideoCard() }
        loadCurrentFile("load")
    }

    private fun claimActive() {
        val previous = synchronized(activeLock) {
            activePlayer.also { activePlayer = this }
        }
        if (previous != null && previous !== this) previous.deactivatePreview("superseded by mpv preview #$playerId")
    }

    private fun releaseActive() {
        synchronized(activeLock) {
            if (activePlayer === this) activePlayer = null
        }
    }

    private fun loadCurrentFile(reason: String) {
        val file = mediaFile ?: return
        val mpv = ensureCore()
        if (mpv == null) {
            // Without this card, the video area stays black when the video player cannot start (B-22).
            coreProblem?.let { problem ->
                logger.warn { "mpv preview #$playerId cannot load ${file.name}: ${problem.title}" }
                onEdt { showErrorCard(problem) }
                setStatus(PlayerStatus.ERROR)
            }
            return
        }
        claimActive()
        loadStartMs = lastKnownTimeMs
        pendingSeekMs = null
        val startSeconds = String.format(Locale.US, "%.3f", loadStartMs / 1000.0)
        logger.info { "Loading into mpv preview #$playerId: ${file.absolutePath} at ${startSeconds}s ($reason)" }
        mpv.setProperty("pause", "yes")
        // A new mpv instance (after a sleep or a removed canvas) does not know the sound of the replay.
        applyReplaySound(mpv)
        val source = JoinedPreview.of(file.absolutePath)
        joined = source
        // The longest frame, so that the time after a seek is always near its target.
        source?.longestFrameMs?.let { frameDurationMs = ceil(it).toLong().coerceAtLeast(1L) }
        mpv.setProperty("af", source?.audioFilter.orEmpty())
        val path = source?.mpvPath { SilenceFile.path() } ?: file.absolutePath
        mpv.command("loadfile", path, "replace", "-1", "start=$startSeconds" + SeekLead.mpvOption(SourceVideo.of(file.absolutePath)))
    }

    override fun setSubtitleFile(file: File): Boolean {
        val mpv = core ?: return false
        mpv.command("sub-add", file.absolutePath, "select")
        return true
    }

    // ---- Transport -------------------------------------------------------------------------------------

    override fun play() {
        frameStepCursorMs = null
        if (!fileLoaded) {
            if (isAtEnd(lastKnownTimeMs)) lastKnownTimeMs = 0L
            activatePreview("play")
        } else if (core?.getProperty("eof-reached") == "yes" || isAtEnd(lastKnownTimeMs)) {
            // With keep-open, mpv pauses at the end of the file and pauses again on each unpause.
            // Go back to the start, so that play restarts the video.
            seekExact(0L)
        }
        core?.setProperty("pause", "no")
    }

    private fun isAtEnd(timeMs: Long): Boolean = durationMs > 0L && timeMs >= durationMs - frameDurationMs

    override fun pause() {
        core?.setProperty("pause", "yes")
    }

    override fun seek(ms: Long) {
        val target = ms.coerceAtLeast(0L)
        frameStepCursorMs = null
        seekExact(target)
    }

    /** Keyframe seeks decode few frames, so a drag stays responsive. mpv keeps only the newest queued seek. */
    override fun scrub(ms: Long) {
        val target = ms.coerceAtLeast(0L)
        frameStepCursorMs = null
        lastKnownTimeMs = target
        if (!fileLoaded) return
        pendingSeekMs = null
        core?.command("seek", String.format(Locale.US, "%.3f", target / 1000.0), "absolute+keyframes")
    }

    private fun seekExact(targetMs: Long) {
        lastKnownTimeMs = targetMs
        if (!fileLoaded) return
        pendingSeekMs = null
        core?.command("seek", String.format(Locale.US, "%.3f", targetMs / 1000.0), "absolute+exact")
    }

    override fun setRate(rate: Float) {
        val next = rate.takeIf { it.isFinite() && it > 0.0f } ?: return
        playbackRate = next
        core?.setProperty("speed", String.format(Locale.US, "%.3f", effectiveSpeed()))
    }

    /** The speed of [setRate], multiplied by the speed of a replay. */
    private fun effectiveSpeed(): Double = playbackRate * (replaySound?.speed?.takeIf { it > 0.0 } ?: 1.0)

    override fun setReplayView(view: ReplayView?) {
        replayView = view?.takeIf { !it.isNormal }
        applyShaderOptions()
    }

    override fun setReplaySound(sound: ReplaySound?) {
        replaySound = sound
        applyReplaySound(core ?: return)
    }

    /** Sends the speed and the sound of [replaySound] to [mpv]. */
    private fun applyReplaySound(mpv: MpvCore) {
        val sound = replaySound
        mpv.setProperty("speed", String.format(Locale.US, "%.3f", effectiveSpeed()))
        // Without the pitch correction, the slow sound has a lower pitch (B-50 decision 4).
        mpv.setProperty("audio-pitch-correction", if (sound != null && sound.speed < 1.0) "no" else "yes")
        mpv.setProperty("mute", if (sound?.muted == true) "yes" else "no")
        mpv.setProperty("volume", (sound?.volume ?: 100).coerceIn(0, 100).toString())
    }

    override fun stepFrameForward(maximumTimeMs: Long): Long {
        val base = frameStepCursorMs ?: currentTimeMs().toDouble()
        val frame = frameMsAt(base)
        val limit = maximumTimeMs.coerceAtLeast(0L).toDouble()
        val target = (base + frame).coerceAtMost(limit)
        if (target >= limit) {
            // The last frame that starts before the limit.
            seekFrameFrom((limit - frame).coerceAtLeast(0.0))
        } else {
            core?.command("frame-step")
        }
        frameStepCursorMs = target
        return target.roundToLong()
    }

    override fun stepFrameBackward(minimumTimeMs: Long): Long {
        val minimum = minimumTimeMs.coerceAtLeast(0L).toDouble()
        val base = frameStepCursorMs ?: currentTimeMs().toDouble()
        val target = (joined?.previousFrameMs(base) ?: (base - frameMsAt(base))).coerceAtLeast(minimum)
        val frame = frameMsAt(target)
        // The frame nearest to the target. A seek to the target itself can show the next frame when the target is
        // some ms after the frame start.
        seekFrameFrom((target - frame / 2).coerceAtLeast(minimum))
        frameStepCursorMs = target
        return target.roundToLong()
    }

    /** The time of one frame at [timeMs], without rounding. The files of one source can have different frame rates (B-100). */
    private fun frameMsAt(timeMs: Double): Double = joined?.frameMsAt(timeMs)
        ?: if (framesPerSecond > 0.0) 1000.0 / framesPerSecond else frameDurationMs.toDouble()

    /** Shows the first frame at or after [fromMs]. mpv also shows a frame up to 5 ms before the target, so the seek goes 5 ms later. */
    private fun seekFrameFrom(fromMs: Double) {
        seekExact(fromMs.roundToLong() + MpvFrameReader.HR_SEEK_TOLERANCE_MS)
    }

    override fun frameRate(): Double? =
        joined?.frameMsAt(lastKnownTimeMs.toDouble())?.let { 1000.0 / it } ?: framesPerSecond.takeIf { it > 0.0 }

    override fun nextFrame() {
        core?.command("frame-step")
    }

    /** Reads an mpv property as a string, for diagnostics. */
    internal fun debugProperty(name: String): String? = core?.getProperty(name)

    internal val isFileLoaded: Boolean get() = fileLoaded

    override fun status(): PlayerStatus = lastStatus

    override fun currentTimeMs(): Long = lastKnownTimeMs

    override fun totalDurationMs(): Long = durationMs

    // ---- Adjustments ------------------------------------------------------------------------------------

    override fun isAdjustSupported(): Boolean = true

    override fun applyColorAdjustments(adj: AdjustmentsV1) {
        adjustments = adjustments.copy(
            brightness = adj.brightness,
            contrast = adj.contrast,
            saturation = adj.saturation,
            whiteBalance = adj.whiteBalance,
        )
        applyShaderOptions()
    }

    override fun applyGeometryAdjustments(adj: AdjustmentsV1): Boolean {
        adjustments = adjustments.copy(
            zoom = adj.zoom,
            panX = adj.panX,
            panY = adj.panY,
            rotationDeg = adj.rotationDeg,
            backgroundColor = adj.backgroundColor,
        )
        applyShaderOptions()
        return true
    }

    override fun applyPreviewAdjustments(adj: AdjustmentsV1) {
        adjustments = adj
        applyShaderOptions()
    }

    override fun applyPreviewRotation(rotationDeg: Float, reason: String) {
        adjustments = adjustments.copy(rotationDeg = rotationDeg)
        applyShaderOptions()
    }

    private fun videoInfo(): MpvVideoInfo? {
        val width = videoWidth
        val height = videoHeight
        if (width <= 0 || height <= 0) return null
        return MpvVideoInfo.of(width, height, videoRotate, colorMatrix, colorLevels)
    }

    private fun applyShaderOptions() {
        val mpv = core ?: return
        val opts = MpvShaderParams.build(adjustments, videoInfo(), cropEditing, lastKnownTimeMs, replayView)
        if (opts == appliedShaderOpts) return
        appliedShaderOpts = opts
        mpv.setProperty("glsl-shader-opts", opts)
    }

    // ---- Crop editor --------------------------------------------------------------------------------------

    override fun setCropEditing(enabled: Boolean) {
        cropEditing = enabled
        applyEditorMargins()
        applyShaderOptions()
    }

    /** Keeps a band around the video, so the crop handles stay visible at the frame edges. */
    private fun applyEditorMargins() {
        val mpv = core ?: return
        val vertical = if (cropEditing) EDITOR_MARGIN_VERTICAL else 0.0
        val horizontal = if (cropEditing) EDITOR_MARGIN_HORIZONTAL else 0.0
        mpv.setProperty("video-margin-ratio-top", vertical.toString())
        mpv.setProperty("video-margin-ratio-bottom", vertical.toString())
        mpv.setProperty("video-margin-ratio-left", horizontal.toString())
        mpv.setProperty("video-margin-ratio-right", horizontal.toString())
    }

    override fun videoSize(): Dimension? = videoInfo()?.takeIf { fileLoaded }?.let { Dimension(it.width, it.height) }

    override fun videoBounds(): Rectangle2D.Double? {
        val width = osdWidth
        val height = osdHeight
        if (!fileLoaded || width <= 0 || height <= 0 || canvas.width <= 0) return null
        val scale = canvas.width.toDouble() / width
        val videoWidth = width - osdMarginLeft - osdMarginRight
        val videoHeight = height - osdMarginTop - osdMarginBottom
        if (videoWidth <= 0 || videoHeight <= 0) return null
        return Rectangle2D.Double(
            canvas.x + osdMarginLeft * scale,
            canvas.y + osdMarginTop * scale,
            videoWidth * scale,
            videoHeight * scale,
        )
    }

    override fun overlayScale(): Double {
        val width = osdWidth
        return if (width > 0 && canvas.width > 0) width.toDouble() / canvas.width else 1.0
    }

    override fun setEditorOverlay(shapes: List<OverlayShape>?) {
        editorShapes = shapes
        renderEditorOverlay()
    }

    private fun renderEditorOverlay() {
        val mpv = core ?: return
        val shapes = editorShapes
        if (shapes.isNullOrEmpty() || osdWidth <= 0 || osdHeight <= 0 || canvas.width <= 0) {
            mpv.command("osd-overlay", EDITOR_OVERLAY_ID, "none", "")
            return
        }
        val scale = osdWidth.toDouble() / canvas.width
        mpv.command(
            "osd-overlay", EDITOR_OVERLAY_ID, "ass-events", MpvAssOverlay.events(shapes, scale),
            osdWidth.toString(), osdHeight.toString(), EDITOR_OVERLAY_Z,
        )
    }

    private fun scheduleBoundsChanged() {
        scheduleOverlay()
        if (boundsChangePending) return
        boundsChangePending = true
        SwingUtilities.invokeLater {
            boundsChangePending = false
            onVideoBoundsChanged?.invoke()
            renderEditorOverlay()
        }
    }

    // ---- Overlay -------------------------------------------------------------------------------------------

    override fun setPreviewOverlay(overlay: VideoOverlay?) {
        previewOverlay = overlay
        applyOverlay()
    }

    /**
     * Draws the preview overlay with libass. The OSD resolution is the window size in device pixels,
     * and the overlay gets the video area in the same pixels.
     */
    private fun applyOverlay() {
        val mpv = core ?: return
        val overlay = previewOverlay
        val videoWidth = osdWidth - osdMarginLeft - osdMarginRight
        val videoHeight = osdHeight - osdMarginTop - osdMarginBottom
        if (overlay == null || videoWidth <= 0 || videoHeight <= 0) {
            mpv.command("osd-overlay", SCOREBOARD_OVERLAY_ID, "none", "")
            return
        }
        val videoArea = Rectangle2D.Double(
            osdMarginLeft.toDouble(),
            osdMarginTop.toDouble(),
            videoWidth.toDouble(),
            videoHeight.toDouble(),
        )
        mpv.command(
            "osd-overlay", SCOREBOARD_OVERLAY_ID, "ass-events", overlay.assEvents(videoArea).joinToString("\n"),
            osdWidth.toString(), osdHeight.toString(), "0",
        )
    }

    override fun setImageOverlay(overlay: ImageOverlay?) {
        imageOverlay = overlay
        applyImageOverlay(force = true)
    }

    /**
     * Sends the image overlay to mpv with `overlay-add`. mpv copies the pixels before the command returns,
     * so the memory is free after the call. [force] false sends the image only when the OSD size changed.
     * The format "bgra" of mpv is the premultiplied ARGB int of Java in little-endian order.
     */
    private fun applyImageOverlay(force: Boolean) {
        val mpv = core ?: return
        val overlay = imageOverlay
        val width = osdWidth
        val height = osdHeight
        if (overlay == null || width <= 0 || height <= 0) {
            if (imageOverlaySize != null) mpv.command("overlay-remove", IMAGE_OVERLAY_ID)
            imageOverlaySize = null
            return
        }
        val size = Dimension(width, height)
        if (!force && size == imageOverlaySize) return
        val image = overlay.render(width, height)
        if (image.type != BufferedImage.TYPE_INT_ARGB_PRE || image.width != width || image.height != height) {
            logger.warn { "mpv preview #$playerId: wrong overlay image ${image.width}x${image.height} type ${image.type}" }
            return
        }
        val pixels = (image.raster.dataBuffer as DataBufferInt).data
        val memory = Memory(pixels.size * 4L)
        memory.write(0, pixels, 0, pixels.size)
        val result = mpv.commandSync(
            "overlay-add", IMAGE_OVERLAY_ID, "0", "0", "&${Pointer.nativeValue(memory)}", "0", "bgra",
            width.toString(), height.toString(), (width * 4).toString(),
        )
        memory.close()
        imageOverlaySize = if (result >= 0) size else null
        if (result < 0) logger.warn { "mpv preview #$playerId: overlay-add failed ($result)" }
    }

    // ---- Events (mpv event thread) -----------------------------------------------------------------------

    private fun handleEvent(event: MpvEvent) {
        when (event.id) {
            LibMpv.EVENT_PROPERTY_CHANGE -> handlePropertyChange(event)
            LibMpv.EVENT_FILE_LOADED -> {
                fileLoaded = true
                // The duration property change can arrive after this event. Read it now for onReady.
                core?.getProperty("duration")?.toDoubleOrNull()?.let { durationMs = (it * 1000.0).roundToLong() }
                // A seek while the file loaded only set lastKnownTimeMs, because mpv had no file. Send it now.
                // Example: "Open point" in the Stats tab opens the Points tab and seeks while the video loads.
                val target = lastKnownTimeMs
                if (target != loadStartMs) {
                    pendingSeekMs = target
                    core?.command("seek", String.format(Locale.US, "%.3f", target / 1000.0), "absolute+exact")
                }
                logger.info { "mpv preview #$playerId file loaded: durationMs=$durationMs" }
                SwingUtilities.invokeLater {
                    showVideoCard()
                    applyEditorMargins()
                    applyShaderOptions()
                    applyOverlay()
                    applyImageOverlay(force = true)
                    onVideoBoundsChanged?.invoke()
                    renderEditorOverlay()
                }
                onReady?.invoke()
                setStatus(PlayerStatus.READY)
                setStatus(if (paused) PlayerStatus.PAUSED else PlayerStatus.PLAYING)
            }
            LibMpv.EVENT_PLAYBACK_RESTART -> {
                pendingSeekMs = null
                onPlaybackRestart?.invoke()
            }
            LibMpv.EVENT_END_FILE -> {
                pendingSeekMs = null
                if (event.endFileReason() == LibMpv.END_FILE_REASON_ERROR) {
                    logger.warn { "mpv preview #$playerId end-file error ${event.endFileError()}" }
                    mediaFile?.let { file ->
                        // The checks read only some bytes of the file, so they are fast also for a large file.
                        val problem = VideoProblem.find(file) ?: VideoProblem.UNREADABLE
                        SwingUtilities.invokeLater { showErrorCard(problem) }
                    }
                    setStatus(PlayerStatus.ERROR)
                } else {
                    setStatus(PlayerStatus.STOPPED)
                }
            }
            LibMpv.EVENT_VIDEO_RECONFIG -> {
                logger.debug {
                    "mpv preview #$playerId video: hwdec=${core?.getProperty("hwdec-current")}, " +
                        "vo=${core?.getProperty("current-vo")}"
                }
                disableNativeInput()
                if (isMac) core?.let(::refreshMacWindowId)
                SwingUtilities.invokeLater { applyShaderOptions() }
            }
        }
    }

    private fun handlePropertyChange(event: MpvEvent) {
        val name = event.propertyName() ?: return
        val format = event.propertyFormat()
        when (name) {
            "time-pos" -> if (format == LibMpv.FORMAT_DOUBLE && fileLoaded) {
                val ms = ((event.propertyDouble() ?: return) * 1000.0).roundToLong().coerceAtLeast(0L)
                pendingSeekMs?.let { target ->
                    if (abs(ms - target) > frameDurationMs) return
                    pendingSeekMs = null
                }
                lastKnownTimeMs = ms
                // With change points (B-47), the geometry and the colors follow the time. The same options are not set again.
                val timed = GeometryTimeline.hasKeys(adjustments) || ColorTimeline.hasKeys(adjustments)
                if (timed) SwingUtilities.invokeLater { applyShaderOptions() }
                onTimeChanged?.invoke(ms)
            }
            "duration" -> if (format == LibMpv.FORMAT_DOUBLE) {
                durationMs = ((event.propertyDouble() ?: 0.0) * 1000.0).roundToLong()
            }
            "pause" -> if (format == LibMpv.FORMAT_FLAG) {
                paused = event.propertyFlag() ?: true
                if (fileLoaded) setStatus(if (paused) PlayerStatus.PAUSED else PlayerStatus.PLAYING)
            }
            "container-fps" -> if (format == LibMpv.FORMAT_DOUBLE) {
                val fps = event.propertyDouble() ?: 0.0
                if (fps > 0.0) {
                    framesPerSecond = fps
                    // For several files, mpv gives the frame rate of the first file.
                    if (joined?.longestFrameMs == null) frameDurationMs = ceil(1000.0 / fps).toLong().coerceAtLeast(1L)
                }
            }
            "video-params/w" -> videoWidth = event.int64OrZero(format)
            "video-params/h" -> videoHeight = event.int64OrZero(format)
            "video-params/rotate" -> {
                videoRotate = event.int64OrZero(format)
                SwingUtilities.invokeLater { applyShaderOptions() }
            }
            "video-params/colormatrix" -> colorMatrix = event.stringOrNull(format)
            "video-params/colorlevels" -> colorLevels = event.stringOrNull(format)
            "osd-dimensions/w" -> osdWidth = event.int64OrZero(format).also { scheduleBoundsChanged() }
            "osd-dimensions/h" -> osdHeight = event.int64OrZero(format).also { scheduleBoundsChanged() }
            "osd-dimensions/mt" -> osdMarginTop = event.int64OrZero(format).also { scheduleBoundsChanged() }
            "osd-dimensions/mb" -> osdMarginBottom = event.int64OrZero(format).also { scheduleBoundsChanged() }
            "osd-dimensions/ml" -> osdMarginLeft = event.int64OrZero(format).also { scheduleBoundsChanged() }
            "osd-dimensions/mr" -> osdMarginRight = event.int64OrZero(format).also { scheduleBoundsChanged() }
            "hwdec-current" -> playback = playback.copy(hwdec = event.stringOrNull(format))
            "current-vo" -> playback = playback.copy(vo = event.stringOrNull(format))
            "decoder-frame-drop-count" -> playback = playback.copy(decoderDrops = event.longOrNull(format))
            "frame-drop-count" -> playback = playback.copy(voDrops = event.longOrNull(format))
            "vo-delayed-frame-count" -> playback = playback.copy(lateFrames = event.longOrNull(format))
        }
    }

    /**
     * Disables the child windows that mpv creates in the canvas. A disabled child window gets no mouse
     * or keyboard input, so Windows sends the mouse input to the canvas and the keyboard focus stays in Java.
     */
    private fun disableNativeInput() {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return
        runCatching {
            val parent = WinDef.HWND(Native.getComponentPointer(canvas) ?: return)
            User32.INSTANCE.EnumChildWindows(parent, WinUser.WNDENUMPROC { child, _ ->
                WindowInput.INSTANCE.EnableWindow(child, false)
                true
            }, null)
        }.onFailure { logger.warn(it) { "Cannot disable input of the mpv video window." } }
    }

    // ---- Error view -------------------------------------------------------------------------------------------

    private fun showErrorCard(problem: VideoProblem) {
        val view = errorView ?: return
        // A load can start before this runs, for example after Retry. Its result decides the card.
        if (fileLoaded) return
        view.showProblem(problem)
        videoCardOn = false
        cards.show(host, ERROR_CARD)
        syncCanvasVisible()
    }

    private fun showVideoCard() {
        if (errorView == null) return
        videoCardOn = true
        cards.show(host, VIDEO_CARD)
        syncCanvasVisible()
    }

    /**
     * Shows the canvas only while the player panel shows. A Swing panel that hides (for example a tab card) does not
     * always hide the native peer of a canvas in it: the AWT code that mixes native and Swing components can skip the
     * hide (for example while the layout is not valid). On macOS, a peer that stayed visible painted the black canvas of
     * the Points tab over the Detect tab after "Create and detect points". A hidden canvas also hides the mpv window of
     * macOS ([MacVideoWindow]).
     */
    private fun syncCanvasVisible() {
        val show = videoCardOn && host.isShowing
        if (canvas.isVisible != show) canvas.isVisible = show
    }

    private fun onEdt(block: () -> Unit) {
        if (SwingUtilities.isEventDispatchThread()) block() else SwingUtilities.invokeLater(block)
    }

    private fun scheduleOverlay() {
        if (previewOverlay != null) SwingUtilities.invokeLater { applyOverlay() }
        if (imageOverlay != null) SwingUtilities.invokeLater { applyImageOverlay(force = false) }
    }

    private fun setStatus(status: PlayerStatus) {
        lastStatus = status
        // The crash marker keeps the playback as an activity (B-67).
        AppActivities.set(AppActivity.PLAYBACK, this, status == PlayerStatus.PLAYING)
        onStatusChanged?.invoke(status)
    }

    private fun MpvEvent.int64OrZero(format: Int): Int =
        if (format == LibMpv.FORMAT_INT64) (propertyLong() ?: 0L).toInt() else 0

    private fun MpvEvent.stringOrNull(format: Int): String? =
        if (format == LibMpv.FORMAT_STRING) propertyString() else null

    private fun MpvEvent.longOrNull(format: Int): Long? =
        if (format == LibMpv.FORMAT_INT64) propertyLong() else null
}

/**
 * The decoder, the video output, and the dropped frames of the current file, for the log (B-13, step 6). mpv starts
 * the counts again at each file. [decoderDrops] counts the frames that the decoder skipped, [voDrops] the frames
 * that the video output did not show, and [lateFrames] the frames that came too late to the screen.
 */
internal data class PlaybackCounts(
    val hwdec: String? = null,
    val vo: String? = null,
    val decoderDrops: Long? = null,
    val voDrops: Long? = null,
    val lateFrames: Long? = null,
) {
    override fun toString(): String =
        "hwdec=$hwdec, vo=$vo, dropped frames: decoder=$decoderDrops, vo=$voDrops, late=$lateFrames"
}

/** user32 functions that JNA's User32 mapping does not include. */
@Suppress("FunctionName")
private interface WindowInput : StdCallLibrary {
    fun EnableWindow(hWnd: WinDef.HWND, enable: Boolean): Boolean

    companion object {
        val INSTANCE: WindowInput = Native.load("user32", WindowInput::class.java, W32APIOptions.DEFAULT_OPTIONS)
    }
}

/** Copies the preview shader from the classpath to a file, because mpv loads shaders by path. */
internal object MpvShaderFile {
    private const val RESOURCE = "/shaders/tr-adjust.hook"
    private val logger = KotlinLogging.logger {}
    @Volatile private var cached: File? = null

    fun path(): File? {
        cached?.let { return it }
        return synchronized(this) {
            cached ?: runCatching {
                val bytes = MpvShaderFile::class.java.getResourceAsStream(RESOURCE)?.use { it.readBytes() }
                    ?: error("Missing resource $RESOURCE")
                val target = File(ApplicationLayout.current().appDataDirectory, "shaders/tr-adjust.hook")
                if (!target.isFile || !target.readBytes().contentEquals(bytes)) {
                    target.parentFile.mkdirs()
                    target.writeBytes(bytes)
                }
                target
            }.onFailure { logger.warn(it) { "Cannot prepare the mpv preview shader." } }
                .getOrNull()
                ?.also { cached = it }
        }
    }
}
