package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import org.litvin.ApplicationLayout
import java.io.File

/**
 * S5 lab check (clip start from the serve step, 2026-12-23): the second pass of the serve step ([RoughServeDense]) on
 * the given rows, with its toss time. It reads the same pictures as [RoughServeStage] (the times of
 * [RoughServeDense.times], parts of [RoughServeStage.DENSE_CHUNK]) and finds the people as its second pass (the
 * detector on the anchor pictures, the pose on the player boxes). Singles only.
 * Arguments: the video, the rows JSON ({"rows": [{"start": s}, ...]}, timeline s = file s), the output JSON, the model
 * folder.
 * Output: for each row the start, the toss (end, time in file s, or null), the serve of [RoughServeDense.singles] and
 * the count of pictures; the seconds of the step.
 */
fun main(args: Array<String>) {
    val video = File(args[0])
    val mapper = ObjectMapper()
    val starts = mapper.readTree(File(args[1]))["rows"].map { it["start"].asDouble() }
    val out = File(args[2])
    val models = File(args[3])
    val layout = ApplicationLayout.current()
    val media = RoughMedia(layout.ffmpegExecutable, layout.ffprobeExecutable)
    val probe = media.probe(video)
    val start = media.startTime(video)
    val (w, h) = RoughMedia.frameSize(probe)
    val threads = OnnxRoughRunner.poseThreads(Runtime.getRuntime().availableProcessors())
    val t = System.nanoTime()
    val rows = RoughPose(File(models, RoughPose.DETECTOR_FILE), File(models, RoughPose.POSE_FILE), threads).use { pose ->
        starts.map { a ->
            val times = RoughServeDense.times(probe.frameTimes, a)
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
            val toss = RoughServeDense.toss(pics)
            val s = RoughServeDense.singles(pics)
            println("row %.1f: toss %s".format(java.util.Locale.ROOT, a, toss?.let { "%s %+.2f s".format(java.util.Locale.ROOT, if (it.near) "near" else "far", it.t) } ?: "-"))
            mapOf("start" to a, "tossNear" to toss?.near, "tossT" to toss?.let { a + it.t }, "near" to s.near, "side" to s.side,
                "pictures" to decoded.count { it != null })
        }
    }
    mapper.writerWithDefaultPrettyPrinter().writeValue(out, mapOf("video" to video.absolutePath, "rows" to rows, "seconds" to (System.nanoTime() - t) / 1e9))
}
