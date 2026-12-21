package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import java.io.File
import java.util.Locale

/**
 * The row check of the sound start lead ([RoughMedia.soundLead], gap program 2026-12-22): two Rough runs of one video,
 * without the lead (as the released 2.0.0) and with it. One [RoughResume] folder keeps the media and image results, so
 * the second run reads only the sound again. Usage: TimeAxisLabMain <video> <out folder> <natives folder> <cache folder>.
 * Writes rows.json (both row lists and the compare) and prints the compare.
 *
 * Mode "cuts": TimeAxisLabMain cuts <folder> <out folder> <natives folder>. For each test file of S4 (syn_*, s*, real_*;
 * ws/s4/a_off/cuts and cases2: in a synthetic file each picture has its frame number as 12 black or white blocks) it
 * writes <name>.json (the path, the picture times, the frame number of each picture, the sound lead) and <name>.f32
 * (the sound of [RoughMedia.audio], mono float), for the compare with S4's reference (compare_cuts.py,
 * compare_table.py in ws/s2/axis). -Dbananashot.hwaccel=none keeps the pictures on the CPU.
 */
object TimeAxisLabMain {
    @JvmStatic
    fun main(args: Array<String>) {
        if (args[0] == "cuts") return cuts(File(args[1]), File(args[2]).apply { mkdirs() }, File(args[3]))
        val video = File(args[0])
        val out = File(args[1]).apply { mkdirs() }
        val natives = File(args[2])
        val cache = File(args[3]).apply { mkdirs() }
        val exe = if (System.getProperty("os.name").lowercase(Locale.ROOT).startsWith("windows")) ".exe" else ""
        val ffmpeg = File(natives, "ffmpeg/bin/ffmpeg$exe").absolutePath
        val ffprobe = File(natives, "ffmpeg/bin/ffprobe$exe").absolutePath
        File(natives, "onnxruntime").takeIf { it.isDirectory && System.getProperty("onnxruntime.native.path") == null }
            ?.let { System.setProperty("onnxruntime.native.path", it.absolutePath) }
        val models = File(natives, "models")
        val media = RoughMedia(ffmpeg, ffprobe)
        fun run(pad: Boolean): Pair<RoughPipeline.Result, Double> {
            RoughMedia.padSoundForTest = pad
            val t = System.nanoTime()
            val r = RoughPipeline(ffmpeg, ffprobe, models).run(listOf(RoughPipeline.Part(video, 0.0)), resume = RoughResume(cache),
                skipped = { println("  $it: from the cache") })
            return r to (System.nanoTime() - t) / 1e9
        }
        // the probe of the released 2.0.0 (file times, no discard flag, times from absolute 0) against the new probe
        val all = ArrayList<Double>()
        val key = ArrayList<Double>()
        val pp = ProcessBuilder(ffprobe, "-v", "error", "-select_streams", "v:0", "-show_entries", "packet=pts_time,flags", "-of", "csv=p=0",
            video.absolutePath).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        pp.inputStream.bufferedReader().useLines { lines ->
            for (ln in lines) {
                if (ln.isEmpty() || !ln[0].isDigit()) continue
                val comma = ln.indexOf(',')
                val t = (if (comma < 0) ln else ln.substring(0, comma)).toDoubleOrNull() ?: continue
                all.add(t)
                if (",K" in ln) key.add(t)
            }
        }
        pp.waitFor()
        val frames = all.toDoubleArray().apply { sort() }
        val keys = key.toDoubleArray().apply { sort() }
        val now = media.probe(video)
        val oldTimes = if (now.fps1) DoubleArray(frames.last().toInt()) { RoughMedia.fps1Time(frames, it) } else keys
        println("Probe against 2.0.0: path ${if (now.fps1) "fps1" else "keyframe"}, picture times equal ${oldTimes.contentEquals(now.pictureTimes)} " +
            "(${now.pictureTimes.size} / ${oldTimes.size}), frame times equal ${frames.contentEquals(now.frameTimes)}, seconds ${now.seconds} / ${frames.last().toInt() + 1}")
        RoughMedia.padSoundForTest = true
        val lead = media.soundLead(video)
        println("Video ${video.name}: file start ${media.startTime(video)} s, sound lead $lead samples " +
            "(${"%.1f".format(Locale.ROOT, 1000.0 * lead / RoughAudio.SAMPLE_RATE)} ms)")
        val (a, ta) = run(false)
        println("Without the lead: ${a.rows.size} rows, ${"%.0f".format(Locale.ROOT, ta)} s, stages ${a.stageSeconds}")
        val (b, tb) = run(true)
        println("With the lead: ${b.rows.size} rows, ${"%.0f".format(Locale.ROOT, tb)} s, stages ${b.stageSeconds}")
        fun overlap(x: RoughRows.Row, y: RoughRows.Row) = minOf(x.end, y.end) - maxOf(x.start, y.start)
        val lost = a.rows.filter { r -> b.rows.none { overlap(r, it) > 0 } }
        val added = b.rows.filter { r -> a.rows.none { overlap(r, it) > 0 } }
        val moved = a.rows.mapNotNull { r ->
            val m = b.rows.filter { overlap(r, it) > 0 }.maxByOrNull { overlap(r, it) } ?: return@mapNotNull null
            if (m.start != r.start || m.end != r.end) mapOf("before" to listOf(r.start, r.end, r.prob), "after" to listOf(m.start, m.end, m.prob)) else null
        }
        val dp = a.prob.indices.maxOfOrNull { kotlin.math.abs(a.prob[it] - b.prob[it]) } ?: 0f
        println("Rows: same ${a.rows == b.rows}; lost ${lost.size}, new ${added.size}, moved ${moved.size}; rally curve max difference " +
            "%.5f".format(Locale.ROOT, dp))
        for (r in lost) println("  lost: ${r.start} - ${r.end} (prob ${"%.3f".format(Locale.ROOT, r.prob)})")
        for (r in added) println("  new: ${r.start} - ${r.end} (prob ${"%.3f".format(Locale.ROOT, r.prob)})")
        for (m in moved) println("  moved: ${m["before"]} -> ${m["after"]}")
        ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(File(out, "rows.json"), mapOf(
            "video" to video.name, "leadSamples" to lead,
            "before" to a.rows.map { listOf(it.start, it.end, it.prob) }, "after" to b.rows.map { listOf(it.start, it.end, it.prob) },
            "lost" to lost.map { listOf(it.start, it.end) }, "new" to added.map { listOf(it.start, it.end) }, "moved" to moved,
            "curveMaxDiff" to dp))
    }

    private fun cuts(folder: File, out: File, natives: File) {
        val exe = if (System.getProperty("os.name").lowercase(Locale.ROOT).startsWith("windows")) ".exe" else ""
        val media = RoughMedia(File(natives, "ffmpeg/bin/ffmpeg$exe").absolutePath, File(natives, "ffmpeg/bin/ffprobe$exe").absolutePath)
        val w = RoughMedia.WIDTH
        val names = Regex("^(syn_|s\\d|real_).*\\.(mp4|mov|mkv|m4v)$", RegexOption.IGNORE_CASE)
        for (f in folder.listFiles { x -> names.matches(x.name) }!!.sortedBy { it.name }) {
            val probe = runCatching { media.probe(f) }.getOrElse { println("${f.name}: no probe (${it.message})"); continue }
            val marks = ArrayList<Int>()
            runCatching {
                media.pictures(f, probe) { _, rgb ->
                    // the bits of S4's marks: block b of 12 across, in the middle third of the height
                    var n = 0
                    for (b in 0 until 12) {
                        var sum = 0L
                        var cnt = 0
                        val x0 = (b * w / 12.0 + w / 48.0).toInt()
                        val x1 = ((b + 1) * w / 12.0 - w / 48.0).toInt()
                        for (y in RoughMedia.HEIGHT / 3 until 2 * RoughMedia.HEIGHT / 3) for (x in x0 until x1) {
                            val i = 3 * (y * w + x)
                            sum += (rgb[i].toInt() and 255) + (rgb[i + 1].toInt() and 255) + (rgb[i + 2].toInt() and 255)
                            cnt += 3
                        }
                        if (sum / cnt > 125) n = n or (1 shl b)
                    }
                    marks += n
                }
            }.onFailure { println("${f.name}: pictures failed (${it.message})") }
            val sound = java.io.ByteArrayOutputStream()
            val bb = java.nio.ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            runCatching {
                media.audio(f) { buf, count ->
                    for (k in 0 until count) {
                        bb.clear(); bb.putFloat((buf[2 * k].toFloat() + buf[2 * k + 1].toFloat()) / 2f); sound.write(bb.array())
                    }
                }
            }.onFailure { println("${f.name}: sound failed (${it.message})") }
            File(out, f.name + ".f32").writeBytes(sound.toByteArray())
            ObjectMapper().writeValue(File(out, f.name + ".json"), mapOf("path" to if (probe.fps1) "fps1" else "keyframe",
                "times" to probe.pictureTimes.toList(), "marks" to marks, "lead" to media.soundLead(f), "start" to media.startTime(f)))
            println("${f.name}: ${if (probe.fps1) "fps1" else "keyframe"}, ${marks.size} pictures, ${probe.pictureTimes.size} times, " +
                "lead ${media.soundLead(f)}, start ${media.startTime(f)}")
        }
    }
}
