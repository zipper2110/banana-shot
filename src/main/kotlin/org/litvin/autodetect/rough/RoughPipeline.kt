package org.litvin.autodetect.rough

import java.io.File

/**
 * The Rough level with no Python (A191): the stages media, audio, image and rallies of detect.py with no ball pass.
 * The lab Python stays the reference. [modelDir] has [DINO_FILE] and [RALLY_FILE].
 *
 * The audio and the image stage each read the video with their own ffmpeg process. The features stay in memory (for
 * 2 h of video: about 30 MB); the standardization of the rally model needs all seconds first.
 */
class RoughPipeline(
    private val ffmpeg: String,
    private val ffprobe: String,
    private val modelDir: File,
    private val threads: Int = Runtime.getRuntime().availableProcessors(),
) {
    /** The output: the rows, the probability of each second, the features (for the tests) and the stage times. */
    class Result(
        val rows: List<RoughRows.Row>,
        val prob: FloatArray,
        val seconds: Int,
        val probe: RoughMedia.Probe,
        val audio: Array<FloatArray>,
        val mel: Array<FloatArray>,
        val dino: Array<FloatArray>,
        val dinodelta: Array<FloatArray>,
        val stageSeconds: Map<String, Double>,
    )

    /**
     * Runs the stages on [video]. [range]: the rows inside t0 to t1 s (null: all). [progress]: (stage, part 0..1) at
     * each stage start, during a stage, and at its end (part 1). [cancel]: true stops the run (InterruptedException).
     */
    fun run(
        video: File,
        range: ClosedFloatingPointRange<Double>? = null,
        progress: (String, Double) -> Unit = { _, _ -> },
        cancel: () -> Boolean = { false },
    ): Result {
        val media = RoughMedia(ffmpeg, ffprobe)
        val times = LinkedHashMap<String, Double>()
        fun <T> stage(name: String, body: () -> T): T {
            progress(name, 0.0)
            val t = System.nanoTime()
            val r = body()
            times[name] = (System.nanoTime() - t) / 1e9
            progress(name, 1.0)
            return r
        }

        val probe = stage(MEDIA) { media.probe(video, cancel) }
        val n = probe.seconds

        val (audio, mel) = stage(AUDIO) {
            val a = RoughAudio()
            val m = RoughMel(n)
            var frames = 0L
            media.audio(video, cancel) { buf, count ->
                a.add(buf, count)
                m.add(buf, count)
                frames += count
                progress(AUDIO, minOf(0.99, frames / (n * RoughAudio.SAMPLE_RATE.toDouble())))
            }
            a.features(n) to m.features()
        }

        val (dino, delta) = stage(IMAGE) {
            RoughImage(File(modelDir, DINO_FILE), threads).use { img ->
                val total = probe.pictureTimes.size.coerceAtLeast(1)
                media.pictures(video, probe, cancel) { k, rgb ->
                    img.add(rgb)
                    if (k % 8 == 7) progress(IMAGE, minOf(0.99, (k + 1.0) / total))
                }
                img.features()
            }
        }

        val (prob, rows) = stage(RALLIES) {
            if (cancel()) throw InterruptedException("stopped")
            val net = RallyNet.load(File(modelDir, RALLY_FILE))
            val k = probe.pictureOfSecond()
            fun bySecond(rows: Array<FloatArray>, width: Int) =
                Array(n) { s -> if (rows.isEmpty()) FloatArray(width) else rows[minOf(k[s], rows.size - 1)] }
            val parts = net.feats.map {
                when (it) {
                    "audio" -> audio
                    "mel" -> mel
                    "dino" -> bySecond(dino, 2 * RoughImage.DIM)
                    "dinodelta" -> bySecond(delta, 7)
                    else -> error("the Rough port has no feature part \"$it\"")
                }
            }
            val p = net.prob(parts)
            p to RoughRows.rows(p, range?.start ?: 0.0, range?.endInclusive)
        }
        return Result(rows, prob, n, probe, audio, mel, dino, delta, times)
    }

    companion object {
        const val MEDIA = "media"
        const val AUDIO = "audio"
        const val IMAGE = "image"
        const val RALLIES = "rallies"
        const val DINO_FILE = "dinov2_s14_252x448.onnx"
        const val RALLY_FILE = "rally_basedelta.json"
    }
}
