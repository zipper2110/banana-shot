package org.litvin.media.mpv

import org.litvin.ApplicationLayout
import org.litvin.media.FfprobeSourceFileProbe
import org.litvin.media.ReplaySound
import org.litvin.media.SourceVideo
import java.awt.BorderLayout
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.system.exitProcess

/**
 * Manual check for B-100 (not a unit test): the real player with files that have a different frame rate or sound.
 *
 * It plays 1.5 s before to 2.5 s after each file boundary, with no sound for the user, and compares the time of the
 * picture and of the sound with the clock. Then it makes steps of one frame across each boundary, and shows the time
 * of the picture after each step.
 *
 * Use clips with a video time base of 1/90000 (ffmpeg: -video_track_timescale 90000), as many phones write. With 1/12800,
 * mpv can round the start of a file down and then not show its first frame. This also occurs with equal files.
 *
 * Give a work folder with -Dbananashot.appDataDir, so that the check writes no file in the data of the user.
 * Arguments: a work folder for the EDL file, then the video files in play order.
 */
fun main(args: Array<String>) {
    check(System.getProperty("bananashot.appDataDir") != null) { "set -Dbananashot.appDataDir to a work folder" }
    val probe = FfprobeSourceFileProbe { ApplicationLayout.current().ffprobeExecutable }
    val edl = File(File(args[0]).apply { mkdirs() }, SourceVideo.EDL_FILE_NAME)
    SourceVideo.write(edl, args.drop(1).map { checkNotNull(probe.probe(it)) { "no probe: $it" }.file })
    val source = SourceVideo.of(edl.absolutePath)

    val player = MpvSwingMediaPlayerAdapter()
    val ready = CountDownLatch(1)
    player.onReady = { ready.countDown() }
    val frame = JFrame("joined preview check")
    SwingUtilities.invokeAndWait {
        frame.contentPane.add(player.component, BorderLayout.CENTER)
        frame.setSize(660, 440)
        // Native windows with no picture on the screen: the frame never gets visible.
        frame.addNotify()
        frame.validate()
        player.setReplaySound(ReplaySound(speed = 1.0, muted = true))
        player.load(edl)
    }
    check(ready.await(20, TimeUnit.SECONDS)) { "mpv did not load the files" }
    println("path ${player.debugProperty("path")?.take(120)}\naf ${player.debugProperty("af")}, duration ${player.totalDurationMs()} of ${source.durationMs}")
    fun time(name: String) = player.debugProperty(name)?.toDoubleOrNull()?.times(1000)
    var ok = true
    for (part in source.parts.drop(1)) {
        SwingUtilities.invokeAndWait { player.seek(part.offsetMs - 1_500) }
        Thread.sleep(700)
        SwingUtilities.invokeAndWait { player.play() }
        Thread.sleep(400)
        val clock = System.nanoTime()
        val start = time("time-pos") ?: 0.0
        var worst = 0.0
        var worstSound = 0.0
        while (System.nanoTime() - clock < 3_600_000_000L) {
            Thread.sleep(50)
            val picture = time("time-pos") ?: continue
            val lag = start + (System.nanoTime() - clock) / 1e6 - picture
            if (abs(lag) > abs(worst)) worst = lag
            val sound = time("audio-pts")
            val apart = if (sound == null) Double.POSITIVE_INFINITY else sound - picture
            if (abs(apart) > abs(worstSound)) worstSound = apart
        }
        SwingUtilities.invokeAndWait { player.pause() }
        // Equal files also show up to 250 ms here, so only a larger delay is a fault.
        if (abs(worst) > 350 || abs(worstSound) > 250) ok = false
        println("boundary ${part.offsetMs}: picture to clock at most ${ms(worst)}, sound to picture at most ${ms(worstSound)}, output ${player.debugProperty("current-ao")}")

        SwingUtilities.invokeAndWait { player.seek(part.offsetMs - 70) }
        Thread.sleep(500)
        val forward = steps(player, 6) { player.stepFrameForward() }
        val back = steps(player, 6) { player.stepFrameBackward() }
        println("  steps forward ${forward.map(::ms)}\n  steps back    ${back.map(::ms)}")
        val times = forward + back.drop(1)
        // Each step shows a different frame, and back shows the same frames as forward.
        if (times.zipWithNext().any { (a, b) -> abs(a - b) < 5 } || forward.reversed().zip(back).any { (a, b) -> abs(a - b) > 5 }) ok = false
    }
    println(if (ok) "GOOD" else "WRONG")
    SwingUtilities.invokeAndWait {
        player.close()
        frame.dispose()
    }
    exitProcess(if (ok) 0 else 1)
}

/** The time of the picture before the first step and after each of [count] steps. */
private fun steps(player: MpvSwingMediaPlayerAdapter, count: Int, step: () -> Unit): List<Double> {
    fun now() = (player.debugProperty("time-pos")?.toDoubleOrNull() ?: 0.0) * 1000
    return listOf(now()) + (1..count).map {
        SwingUtilities.invokeAndWait(step)
        Thread.sleep(500)
        now()
    }
}

private fun ms(value: Double): String = String.format(Locale.US, "%.1f", value)
