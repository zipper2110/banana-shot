package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import org.litvin.ApplicationLayout
import java.io.File

/**
 * E490 (S5, a measure of the hardware decode in the Rough picture path): the parts of the image stage, apart.
 * Usage: HwDecodeMain <video> <out folder> <model folder> <threads> [dino].
 * - The decode and scale alone: [RoughMedia.pictures] (ffmpeg, then PilResize) into memory. The hardware variant comes
 *   from the system properties of [RoughMedia.hwArgs] and [RoughMedia.hwScale].
 * - With "dino": DINOv2 alone ([RoughImage]) on the same pictures.
 * Writes pictures.bin (the 448 x 252 RGB pictures, one after the other) and split.json (the times in seconds).
 */
object HwDecodeMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val video = File(args[0])
        val out = File(args[1]).apply { mkdirs() }
        val models = File(args[2])
        val threads = args[3].toInt()
        val layout = ApplicationLayout.current()
        val media = RoughMedia(layout.ffmpegExecutable, layout.ffprobeExecutable)
        val probe = media.probe(video)
        val pics = ArrayList<ByteArray>()
        var t = System.nanoTime()
        val n = media.pictures(video, probe) { _, rgb -> pics.add(rgb) }
        val decode = (System.nanoTime() - t) / 1e9
        val result = linkedMapOf<String, Any?>(
            "video" to video.absolutePath, "fps1" to probe.fps1, "pictures" to n, "decodeScaleSeconds" to decode,
            "hwArgs" to RoughMedia.hwArgs(), "hwScale" to System.getProperty("bananashot.roughHwScale"),
        )
        println("decode + scale: $n pictures in %.1f s".format(decode))
        if (args.getOrNull(4) == "dino") {
            t = System.nanoTime()
            RoughImage(File(models, RoughPipeline.DINO_FILE), threads).use { img ->
                for (p in pics) img.add(p)
                img.features()
            }
            val dino = (System.nanoTime() - t) / 1e9
            result["dinoSeconds"] = dino
            println("DINOv2 alone: %.1f s".format(dino))
        }
        File(out, "pictures.bin").outputStream().buffered().use { o -> for (p in pics) o.write(p) }
        ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(File(out, "split.json"), result)
    }
}
