package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * The lab check of the court detection with no OpenCV (CourtDetect, CourtTrack) against the lab court_auto.py and
 * court_track.py. Modes:
 * - hough <mask.png> <out.json>: the Hough segments of a mask (white = on);
 * - parts <picture.png> <out.json> <mask.png>: the line mask (written as a PNG), the Hough segments and the lines;
 * - detect <picture> <out.json>: the detection of one picture;
 * - track <pictures.json> <out.json>: the track of a video; pictures.json = {"n": seconds, "files": [file of each second]};
 * - rows <pictures.json> <out.json> <rows.json>: plan (b), the court only at the row starts (rows.json: [second, ...]).
 */
fun main(args: Array<String>) {
    val mapper = ObjectMapper()
    val det = CourtDetect()
    val out = File(args[2])
    when (args[0]) {
        "hough" -> {
            val m = readGray(File(args[1]))
            val segs = CourtImage.houghP(BooleanArray(m.size) { m[it] > 0 }, det.w, det.h, (Math.PI / 720).toFloat(), 60, 60, 10)
            mapper.writeValue(out, segs)
        }
        "parts" -> {
            val bgr = readBgr(File(args[1]))
            val mask = CourtImage.lineMask(bgr, det.w, det.h)
            writeMask(mask, det.w, det.h, File(args[3]))
            val segs = CourtImage.houghP(mask, det.w, det.h, (Math.PI / 720).toFloat(), 60, 60, 10)
            val lines = det.findLines(mask)
            mapper.writeValue(out, mapOf("segments" to segs, "lines" to lines.map { mapOf("c" to it.c, "d" to it.d, "len" to it.len, "ends" to it.ends) },
                "texThr" to det.texThr(bgr)))
        }
        "detect" -> {
            val bgr = readBgr(File(args[1]))
            val t = System.nanoTime()
            val r = det.detect(bgr)
            mapper.writeValue(out, mapOf("H" to r.model, "corners" to r.model?.let { det.toImg(it, CourtDetect.COURT4) }, "cost" to r.cost,
                "ok" to r.ok, "margin" to r.margin, "clutter" to r.clutter, "low" to r.low, "why" to r.why, "texThr" to r.texThr,
                "seconds" to (System.nanoTime() - t) / 1e9))
        }
        "track", "rows" -> {
            val spec = mapper.readTree(File(args[1]))
            val files = spec["files"].map { it.asText() }
            val n = spec["n"].asInt()
            var reads = 0
            var readS = 0.0
            val t = System.nanoTime()
            val track = CourtTrack(det, n) { s ->
                val t1 = System.nanoTime()
                val f = File(files[s.coerceIn(0, files.size - 1)])
                (if (f.isFile) readBgr(f) else null).also { reads++; readS += (System.nanoTime() - t1) / 1e9 }
            }
            if (System.getenv("COURT_LOG") == "1") track.log = { System.err.println(it) }
            val ws = if (args[0] == "rows") track.runAt(mapper.readTree(File(args[3])).map { it.asInt() }) else track.run()
            val secs = (System.nanoTime() - t) / 1e9
            val peak = java.lang.management.ManagementFactory.getMemoryPoolMXBeans().sumOf { it.peakUsage?.used ?: 0L }
            mapper.writerWithDefaultPrettyPrinter().writeValue(out, mapOf(
                "windows" to ws?.map { mapOf("t0" to it.t0, "t1" to it.t1, "H" to it.model, "corners" to it.corners, "cost" to it.cost, "ok" to it.ok, "how" to it.how) },
                "jumps" to ws?.let { CourtTrack.jumps(det, it).map { j -> listOf(j.first, j.second) } },
                "seconds" to secs, "readSeconds" to readS, "pictures" to reads, "steps" to track.stepSeconds, "peakJvmBytes" to peak))
            println("track ${ws?.size} windows, ${"%.0f".format(java.util.Locale.ROOT, secs)} s, pictures $reads")
        }
        "fit" -> {
            // fit <picture> <8 corner values, comma separated> <ref cost>: one court_track.fit_window step, with its log
            val bgr = readBgr(File(args[1]))
            val start = args[2].split(",").map { it.toDouble() }.toDoubleArray()
            val track = CourtTrack(CourtDetect(), 1) { bgr }
            track.log = { println(it) }
            val f = track.fitPicture(bgr, start, args[3].toDouble())
            println("result ${f.how} ok ${f.ok} v ${f.v} chk ${f.chk} corners ${f.corners.joinToString { "%.1f".format(it) }}")
        }
        else -> error("mode")
    }
}

private fun readBgr(f: File): ByteArray {
    val im = ImageIO.read(f) ?: error("no picture: $f")
    val w = im.width; val h = im.height
    if (im.type == BufferedImage.TYPE_3BYTE_BGR) return (im.raster.dataBuffer as java.awt.image.DataBufferByte).data.copyOf()
    val out = ByteArray(w * h * 3)
    val rgb = im.getRGB(0, 0, w, h, null, 0, w)
    for (i in rgb.indices) {
        out[3 * i] = (rgb[i] and 255).toByte(); out[3 * i + 1] = ((rgb[i] shr 8) and 255).toByte(); out[3 * i + 2] = ((rgb[i] shr 16) and 255).toByte()
    }
    return out
}

private fun readGray(f: File): IntArray {
    val im = ImageIO.read(f)
    val r = im.raster
    return IntArray(im.width * im.height) { r.getSample(it % im.width, it / im.width, 0) }
}

private fun writeMask(m: BooleanArray, w: Int, h: Int, f: File) {
    val im = BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY)
    val r = im.raster
    for (i in m.indices) if (m[i]) r.setSample(i % w, i / w, 0, 255)
    ImageIO.write(im, "png", f)
}
