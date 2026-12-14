package org.litvin.autodetect.rough

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.litvin.ApplicationLayout
import java.io.DataOutputStream
import java.io.File
import java.lang.management.ManagementFactory
import java.nio.FloatBuffer
import java.security.MessageDigest
import java.util.Locale

/**
 * The time and memory profile of the serve step (S5, the M1 run: the serve step was 41 % of the run, peak RSS 2 GB).
 * Arguments: video, prob.npy (the lab rally probability of each second), output prefix, "singles" or "doubles", t0, t1
 * (the rows that end after t0 and start before t1), the model folder, the pose threads, "split" or "-".
 *
 * Part A runs the serve step of the app ([RoughServeStage]) and writes for each row: the time, the heap used and
 * committed, and the committed memory of the process (Windows: the private bytes). All people go to <prefix>.people
 * (the float bits in the call order) with a SHA-256, for a byte-equal check of a later code.
 *
 * Part B ("split") reads the pictures of each row again and times: the picture decode (ffmpeg), the person detection
 * of the row start picture ([RoughPose.detect]), the body poses (persons minus detect), and the YOLOX parts of the same
 * picture with a separate session: the Kotlin input (crop, resize, fill), the ONNX Runtime run, the output read
 * (the Java arrays) and the decode.
 */
fun main(args: Array<String>) {
    val video = File(args[0])
    val prob = Npy.read1(File(args[1]))
    val prefix = args[2]
    val doubles = args[3] == "doubles"
    val t0 = args[4].toDouble()
    val t1 = args[5].toDouble()
    val models = File(args[6])
    val threads = args[7].toInt()
    val split = args.getOrNull(8) == "split"
    val layout = ApplicationLayout.current()
    val media = RoughMedia(layout.ffmpegExecutable, layout.ffprobeExecutable)
    val probe = media.probe(video)
    val rows = RoughRows.rows(prob).filter { it.end > t0 && it.start < t1 }
    val file = RoughServeStage.FileRef(video, 0.0, probe.seconds, probe)
    val os = ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean
    val rt = Runtime.getRuntime()
    val log = File("$prefix.rows.tsv").printWriter()
    log.println("row\tseconds\theapUsedMb\theapCommittedMb\tprocessCommittedMb")
    val sha = MessageDigest.getInstance("SHA-256")
    val dump = DataOutputStream(File("$prefix.people").outputStream().buffered())
    var last = System.nanoTime()
    var row = 0
    var peakCommitted = 0L
    fun mb(b: Long) = "%.0f".format(Locale.ROOT, b / 1048576.0)
    val tA = System.nanoTime()
    val r = RoughServeStage(layout.ffmpegExecutable, layout.ffprobeExecutable, models, threads).run(
        rows, listOf(file), doubles, null,
        progress = { _ ->
            val now = System.nanoTime()
            val pc = os.committedVirtualMemorySize
            peakCommitted = maxOf(peakCommitted, pc)
            if (row > 0) log.println("${row - 1}\t%.3f\t${mb(rt.totalMemory() - rt.freeMemory())}\t${mb(rt.totalMemory())}\t${mb(pc)}"
                .format(Locale.ROOT, (now - last) / 1e9))
            last = now
            row++
        },
        people = { _, pic, ppl ->
            val b = java.io.ByteArrayOutputStream()
            DataOutputStream(b).use { d ->
                d.writeInt(pic); d.writeInt(ppl.size)
                for (p in ppl) {
                    for (v in floatArrayOf(p.x1, p.y1, p.x2, p.y2, p.score)) d.writeInt(v.toRawBits())
                    for (v in p.kp) d.writeInt(v.toRawBits())
                }
            }
            sha.update(b.toByteArray()); dump.write(b.toByteArray())
        },
    )
    val stepA = (System.nanoTime() - tA) / 1e9
    log.close(); dump.close()
    val heapPeak = ManagementFactory.getMemoryPoolMXBeans().filter { it.type == java.lang.management.MemoryType.HEAP }
        .sumOf { it.peakUsage?.used ?: 0L }
    val shaHex = sha.digest().joinToString("") { "%02x".format(it) }
    val summary = StringBuilder()
    summary.appendLine("A rows ${rows.size} pictures ${r.pictures} threads $threads step %.1f s (%.2f s/row) court %.1f s"
        .format(Locale.ROOT, stepA, stepA / rows.size.coerceAtLeast(1), r.courtSeconds))
    summary.appendLine("A heap peak ${mb(heapPeak)} MB, max ${mb(rt.maxMemory())} MB, process committed peak ${mb(peakCommitted)} MB")
    summary.appendLine("A people sha256 $shaHex")
    if (split) summary.append(split(media, file, rows, models, threads))
    File("$prefix.summary.txt").writeText(summary.toString())
    print(summary)
}

private fun split(media: RoughMedia, f: RoughServeStage.FileRef, rows: List<RoughRows.Row>, models: File, threads: Int): String {
    val (w, h) = RoughMedia.frameSize(f.probe)
    val k = f.probe.pictureOfSecond()
    val start = media.startTime(f.video)
    val env = OrtEnvironment.getEnvironment()
    val opts = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads); setInterOpNumThreads(1); setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
    }
    val det = env.createSession(File(models, RoughPose.DETECTOR_FILE).absolutePath, opts)
    val t = DoubleArray(7) // decode, detect, persons, pre, ort, read, decodeYolox
    var pics = 0
    var rowsDone = 0
    var people = 0
    RoughPose(File(models, RoughPose.DETECTOR_FILE), File(models, RoughPose.POSE_FILE), threads).use { pose ->
        for (row in rows) {
            val a = Math.round(row.start - f.startS).toInt()
            val idx = RoughServe.WINDOW.map { a + it }.filter { it in 0 until minOf(f.seconds, k.size) }.map { k[it] }.distinct().sorted()
            if (idx.isEmpty()) continue
            var c = System.nanoTime()
            val decoded = media.framesAt(f.video, f.probe, idx.map { f.probe.pictureTimes[it] }.toDoubleArray(), !f.probe.fps1, start)
            t[0] += (System.nanoTime() - c) / 1e9
            pics += decoded.size
            val img = decoded.firstOrNull { it != null } ?: continue
            rowsDone++
            c = System.nanoTime(); pose.detect(img, w, h); t[1] += (System.nanoTime() - c) / 1e9
            c = System.nanoTime(); people += pose.persons(img, w, h).size; t[2] += (System.nanoTime() - c) / 1e9
            for ((x0, y0, x1, y1) in RoughPose.tiles(w, h)) {
                c = System.nanoTime()
                val tw = x1 - x0; val th = y1 - y0
                val tile = RoughPose.crop(img, w, x0, y0, x1, y1)
                val ratio = minOf(640.0 / th, 640.0 / tw)
                val rw = (tw * ratio).toInt(); val rh = (th * ratio).toInt()
                val small = RoughPose.resizeBilinear(tile, tw, th, rw, rh)
                val input = FloatArray(3 * 640 * 640) { 114f }
                for (y in 0 until rh) for (x in 0 until rw) {
                    val s = (y * rw + x) * 3; val d = y * 640 + x
                    for (ch in 0 until 3) input[ch * 640 * 640 + d] = (small[s + ch].toInt() and 0xFF).toFloat()
                }
                t[3] += (System.nanoTime() - c) / 1e9
                OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, 3, 640, 640)).use { tensor ->
                    c = System.nanoTime()
                    det.run(mapOf(det.inputNames.first() to tensor)).use { out ->
                        t[4] += (System.nanoTime() - c) / 1e9
                        c = System.nanoTime()
                        @Suppress("UNCHECKED_CAST")
                        val raw = (out.get(0).value as Array<Array<FloatArray>>)[0]
                        t[5] += (System.nanoTime() - c) / 1e9
                        c = System.nanoTime()
                        RoughPose.decodeYolox(raw, ratio)
                        t[6] += (System.nanoTime() - c) / 1e9
                    }
                }
            }
        }
    }
    det.close()
    val n = rowsDone.coerceAtLeast(1).toDouble()
    return ("B rows $rowsDone, pictures $pics, people of the row start pictures $people\n" +
        "B per row: decode of %.1f pictures %.3f s\n" +
        "B per picture: detect %.3f s, poses (persons - detect) %.3f s; YOLOX x3: input %.3f s, ORT %.3f s, read %.3f s, decode %.3f s\n")
        .format(Locale.ROOT, pics / n, t[0] / n, t[1] / n, (t[2] - t[1]) / n, t[3] / n, t[4] / n, t[5] / n, t[6] / n)
}
