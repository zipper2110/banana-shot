package org.litvin.autodetect.rough

import java.io.File
import java.util.Locale

/**
 * S5 lab check (speed test 1, 2026-12-24): the second serve pass of single rows at a step of 0.1 s and 0.2 s, with the
 * wrist of the near and the far player on each picture, the toss and the serve. It does what [RoughServeStage] does in
 * the second pass ([RoughServeDense.times], the anchors with the detector, the pose on the 2 player boxes).
 * Arguments: the video, the natives folder (ffmpeg/bin), the model folder, then the row starts (seconds of the file).
 * Output (stdout): for each row and step the pictures (t from the row start, near wrist, far wrist; "-" = not counted)
 * and the toss.
 */
object ServeStepReplayMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val video = File(args[0])
        val natives = File(args[1])
        val models = File(args[2])
        val starts = args.drop(3).map { it.toDouble() }
        val media = RoughMedia(File(natives, "ffmpeg/bin/ffmpeg.exe").absolutePath, File(natives, "ffmpeg/bin/ffprobe.exe").absolutePath)
        val probe = media.probe(video)
        val start = media.startTime(video)
        val (w, h) = RoughMedia.frameSize(probe)
        val threads = OnnxRoughRunner.poseThreads(Runtime.getRuntime().availableProcessors())
        RoughPose(File(models, RoughPose.DETECTOR_FILE), File(models, RoughPose.POSE_FILE), threads).use { pose ->
            for (a in starts) for (step in listOf(0.1, 0.2)) {
                val times = RoughServeDense.times(probe.frameTimes, a, step)
                val decoded = times.toList().chunked(RoughServeStage.DENSE_CHUNK).flatMap { media.framesAt(video, probe, it.toDoubleArray(), false, start) }
                val near = HashMap<Int, RoughPose.Person>()
                val far = HashMap<Int, RoughPose.Person>()
                for (k in RoughServeDense.anchors(times)) {
                    val img = decoded.getOrNull(k) ?: continue
                    val (n, f) = RoughServe.nearFar(pose.persons(img, w, h), w, h)
                    if (n != null) near[k] = n
                    if (f != null) far[k] = f
                }
                val pics = times.indices.map { k ->
                    val img = decoded.getOrNull(k)
                    if (img == null) RoughServeDense.Pic(times[k] - a, null, null)
                    else RoughServeDense.Pic(times[k] - a,
                        RoughServeDense.boxAt(k, times, near, w, h)?.let { pose.poseBox(img, w, h, it) },
                        RoughServeDense.boxAt(k, times, far, w, h)?.let { pose.poseBox(img, w, h, it) })
                }
                val farAll = pics.mapNotNull { it.far }
                val fx = if (farAll.isEmpty()) 0.0 else RoughServe.median(farAll.map { it.cx.toDouble() })
                fun f(v: Double?) = if (v == null || v.isNaN()) "-" else String.format(Locale.ROOT, "%.2f", v)
                println(String.format(Locale.ROOT, "ROW %.3f step %.1f: %d pictures, toss %s, serve %s", a, step, pics.size,
                    RoughServeDense.toss(pics)?.let { "${if (it.near) "near" else "far"} at %.2f".format(Locale.ROOT, it.t) } ?: "none",
                    RoughServeDense.singles(pics).let { "${it.near} ${it.side}" }))
                println(pics.joinToString(" ") { p ->
                    val nu = p.near?.let { RoughServe.wristUp(it) }
                    val fu = p.far?.takeIf { kotlin.math.abs(it.cx - fx) <= RoughServe.FAR_TRACK_PX && it.height >= RoughServe.FAR_MIN_PX }?.let { RoughServe.wristUp(it) }
                    String.format(Locale.ROOT, "%.1f:%s/%s", p.t, f(nu), f(fu))
                })
            }
        }
    }
}
