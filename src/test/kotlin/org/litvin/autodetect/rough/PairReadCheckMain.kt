package org.litvin.autodetect.rough

import java.io.File
import java.security.MessageDigest

/**
 * Lab check of the picture pairs outside a match range ([RoughMedia.picturesAt]): the time of the read and one SHA-256
 * for each picture. It uses only the public functions, so it also runs with the classes of an older commit.
 *
 * Arguments: ffmpeg, ffprobe, the video, the file of the picture times (made with ffprobe when it is not there), the
 * range in seconds "from-to", the count of pairs, the output file of the hashes.
 */
fun main(args: Array<String>) {
    val media = RoughMedia(args[0], args[1])
    val video = File(args[2])
    val saved = File(args[3])
    if (!saved.isFile) {
        val t0 = System.nanoTime()
        val p = media.probe(video)
        saved.writeText((listOf("${p.fps1} ${p.seconds} ${p.width} ${p.height} ${media.startTime(video)}") + p.pictureTimes.map { it.toString() }).joinToString("\n"))
        println("probe %.1f s".format((System.nanoTime() - t0) / 1e9))
    }
    val lines = saved.readLines()
    val head = lines[0].split(' ')
    val times = lines.drop(1).map { it.toDouble() }.toDoubleArray()
    val probe = RoughMedia.Probe(times, head[0].toBoolean(), head[1].toInt(), times, head[2].toIntOrNull(), head[3].toIntOrNull())
    val (from, to) = args[4].split('-').map { it.toInt() }
    val k = probe.pictureOfSecond()
    // as RoughPipeline.samplePairs: one pair each 10 s outside the range; then an even choice of them
    val all = (0 until probe.seconds step 10).filter { it !in from until to }.map { k[it] }.distinct()
        .map { if (it == 0) intArrayOf(0) else intArrayOf(it - 1, it) }
    val n = args[5].toInt()
    val pairs = List(n) { all[it * all.size / n] }
    val out = ArrayList<String>()
    val t0 = System.nanoTime()
    media.picturesAt(video, probe, pairs, head[4].toDouble()) { i, rgb ->
        out += "$i ${java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(rgb))}"
    }
    println("read %.2f s, %d pairs, %d pictures, fps1 %s, frame %s".format((System.nanoTime() - t0) / 1e9, n, out.size, probe.fps1, RoughMedia.frameSize(probe)))
    File(args[6]).writeText(out.joinToString("\n"))
}
