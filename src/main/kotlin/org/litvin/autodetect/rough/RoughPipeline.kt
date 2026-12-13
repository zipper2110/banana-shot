package org.litvin.autodetect.rough

import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.ceil
import kotlin.math.floor

/**
 * The Rough level with no Python (A191): the stages media, audio, image and rallies of detect.py with no ball pass.
 * The lab Python stays the reference. [modelDir] has [DINO_FILE] and [RALLY_FILE].
 *
 * The audio and the image stage each read the video with their own ffmpeg process. The features stay in memory (for
 * 2 h of video: about 30 MB); the standardization of the rally model needs all seconds first.
 *
 * Item 29: a match can have several video files ([Part]). Each file gets its features exactly as in a run on that file
 * alone. Then the rows of all files are joined, and the rally model runs one time over the whole match (one
 * standardization, one GRU pass). The rally rows come from the probability of each file alone, so a row never spans
 * two files. Each stage runs one time over all files (media of all files, then audio, then image), so the stage weights
 * of the progress bars stay.
 *
 * S5 range-only read (E455 Next): with a match range, the run reads only the range plus [MARGIN_S] s at each edge
 * ([PartInfo.from] to [PartInfo.to] of each file), for the sound and for the pictures. The margin gives the GRU and the
 * row rules their context at the range edges. The rows stay in timeline seconds.
 */
class RoughPipeline(
    private val ffmpeg: String,
    private val ffprobe: String,
    private val modelDir: File,
    private val threads: Int = Runtime.getRuntime().availableProcessors(),
) {
    /**
     * One video file of the match: [video], its start [startS] on the timeline (null: the end of the file before), and
     * its length [lengthS] (null: ffprobe format duration).
     */
    class Part(val video: File, val startS: Double? = null, val lengthS: Double? = null)

    /**
     * A file of the run: [index] in the list of parts, the start [startS] and the length [lengthS] on the timeline, the
     * count of rows [seconds] (int(last packet time) + 1), and [used] (false: outside the match range, not read).
     * [from] and [to]: the seconds of the file that the run read (the match range and the margins; all: 0 to [seconds]).
     */
    class PartInfo(
        val index: Int,
        val video: File,
        val startS: Double,
        val lengthS: Double,
        val seconds: Int,
        val hasAudio: Boolean,
        val used: Boolean,
        val probe: RoughMedia.Probe,
        val from: Int = 0,
        val to: Int = seconds,
    ) {
        /** The count of seconds that the run read. */
        val read: Int get() = to - from
    }

    /**
     * The output: the rows (timeline seconds), the probability of each second that was read (the [PartInfo.from] to
     * [PartInfo.to] seconds of the files that were read, joined), the features (joined, for the tests), the stage times
     * and the [parts]. [seconds] is the count of rows of the files that were read (with no range: the size of [prob]);
     * [timelineSeconds] is the end of the last file on the timeline (for one file: [seconds]).
     */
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
        val parts: List<PartInfo> = emptyList(),
        val timelineSeconds: Double = seconds.toDouble(),
    ) {
        /** The files with no sound that the run read (their sound rows are NaN). */
        val silentParts: List<PartInfo> get() = parts.filter { it.used && !it.hasAudio }
    }

    /**
     * Runs the stages on [video]. [rangeOf]: for the length of the video in s, the rows inside t0 to t1 s (null: all). [progress]: (stage, part 0..1) at
     * each stage start, during a stage, and at its end (part 1). [cancel]: true stops the run (InterruptedException).
     */
    fun run(
        video: File,
        rangeOf: (Int) -> ClosedFloatingPointRange<Double>? = { null },
        progress: (String, Double) -> Unit = { _, _ -> },
        cancel: () -> Boolean = { false },
    ): Result = run(listOf(Part(video, 0.0)), rangeOf, progress, { _, _ -> }, cancel)

    /**
     * Item 29: runs the stages on the files [parts] of one match, in timeline order. [rangeOf]: for the length of the
     * timeline in whole seconds, the range t0 to t1 s of the rows (null: all); only the files that the range touches are
     * read. [part]: (index, count) when a stage starts on a file. The other arguments are as in the run of one video.
     */
    fun run(
        parts: List<Part>,
        rangeOf: (Int) -> ClosedFloatingPointRange<Double>? = { null },
        progress: (String, Double) -> Unit = { _, _ -> },
        part: (Int, Int) -> Unit = { _, _ -> },
        cancel: () -> Boolean = { false },
    ): Result {
        require(parts.isNotEmpty()) { "no video file" }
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

        val probed = stage(MEDIA) {
            var next = 0.0
            parts.mapIndexed { i, p ->
                part(i, parts.size)
                if (i > 0) progress(MEDIA, i.toDouble() / parts.size)
                val probe = media.probe(p.video, cancel)
                val sound = media.hasAudio(p.video)
                // the true length of the file sets the start of the next file (not the count of rows, which is rounded up)
                val length = if (parts.size == 1) probe.seconds.toDouble()
                else p.lengthS?.takeIf { it > 0 } ?: media.duration(p.video) ?: probe.seconds.toDouble()
                val start = p.startS ?: next
                next = start + length
                Probed(probe, sound, start, length)
            }
        }
        val n = timelineEnd(probed.map { it.start to maxOf(it.length, it.probe.seconds.toDouble()) })
        val range = rangeOf(n)
        val infos = probed.mapIndexed { i, p ->
            val used = range == null || (p.start < range.endInclusive && p.start + p.length > range.start)
            val (from, to) = window(range, p.start, p.probe.seconds)
            PartInfo(i, parts[i].video, p.start, p.length, p.probe.seconds, p.sound, used, p.probe, from, to)
        }
        val read = infos.filter { it.used }
        check(read.isNotEmpty()) { "The match range is outside the video files." }
        if (read.none { it.hasAudio }) {
            throw IllegalStateException(
                if (parts.size == 1) "The video ${parts[0].video.name} has no sound. The detection needs the sound."
                else "The video files of the match have no sound. The detection needs the sound.",
            )
        }

        val sound = stage(AUDIO) {
            val total = read.sumOf { it.read } * RoughAudio.SAMPLE_RATE.toDouble()
            var done = 0L
            read.map { info ->
                part(info.index, parts.size)
                if (!info.hasAudio) {
                    done += info.read.toLong() * RoughAudio.SAMPLE_RATE
                    progress(AUDIO, minOf(0.99, done / total))
                    // no sound: NaN rows; the rally model skips NaN in the standardization and puts the match mean there
                    Array(info.read) { FloatArray(RoughAudio.COLUMNS) { Float.NaN } } to
                        Array(info.read) { FloatArray(3 * RoughMel.NMEL) { Float.NaN } }
                } else {
                    val a = RoughAudio()
                    val m = RoughMel(info.read, info.from)
                    var frames = 0L
                    val to = if (info.to < info.seconds) info.to else null
                    media.audio(info.video, cancel, info.from, to) { buf, count ->
                        a.add(buf, count)
                        m.add(buf, count)
                        frames += count
                        progress(AUDIO, minOf(0.99, (done + frames) / total))
                    }
                    done += info.read.toLong() * RoughAudio.SAMPLE_RATE
                    a.features(info.read) to m.features()
                }
            }
        }

        val pictures = stage(IMAGE) {
            RoughImage(File(modelDir, DINO_FILE), threads).use { img ->
                val spans = read.map { pictureSpan(it) }
                val total = spans.sumOf { it.second }.coerceAtLeast(1)
                var k = 0
                read.mapIndexed { j, info ->
                    part(info.index, parts.size)
                    val (first, count) = spans[j]
                    val all = first == 0 && count == info.probe.pictureTimes.size
                    val start = if (first > 0 && !info.probe.fps1) media.startTime(info.video) else 0.0
                    // The decode and the resize run on their own thread while ONNX Runtime works on the pictures before
                    // (E454: one thread for both made the image stage 31 % slower).
                    val queue = ArrayBlockingQueue<Any>(QUEUE)
                    val stop = AtomicBoolean(false)
                    val reader = thread(name = "rough-pictures", isDaemon = true) {
                        val end: Any = try {
                            media.pictures(info.video, info.probe, { stop.get() || cancel() }, first,
                                if (all) null else count, start) { _, rgb -> queue.put(rgb) }
                            END
                        } catch (e: Throwable) {
                            e
                        }
                        if (!stop.get()) queue.put(end)
                    }
                    try {
                        while (true) {
                            val item = queue.take()
                            if (item === END) break
                            if (item is Throwable) throw item
                            img.add(item as ByteArray)
                            if (++k % 8 == 0) progress(IMAGE, minOf(0.99, k.toDouble() / total))
                        }
                    } finally {
                        stop.set(true)
                        queue.clear()
                        reader.join(10_000)
                    }
                    first to img.endPart()
                }
            }
        }

        val (prob, rows) = stage(RALLIES) {
            if (cancel()) throw InterruptedException("stopped")
            val net = RallyNet.load(File(modelDir, RALLY_FILE))
            val joined = net.feats.map { name ->
                read.indices.flatMap { j ->
                    val info = read[j]
                    val k = info.probe.pictureOfSecond()
                    val (first, feats) = pictures[j]
                    // the picture rows start at the picture [first]; second s of the read is the second from + s of the file
                    fun bySecond(rows: Array<FloatArray>, width: Int) = List(info.read) { s ->
                        if (rows.isEmpty()) FloatArray(width) else rows[(k[info.from + s] - first).coerceIn(0, rows.size - 1)]
                    }
                    when (name) {
                        "audio" -> sound[j].first.asList()
                        "mel" -> sound[j].second.asList()
                        "dino" -> bySecond(feats.first, 2 * RoughImage.DIM)
                        "dinodelta" -> bySecond(feats.second, 7)
                        else -> error("the Rough port has no feature part \"$name\"")
                    }
                }.toTypedArray()
            }
            val p = net.prob(joined)
            p to rowsOf(p, read, infos, range)
        }
        return Result(
            rows, prob, read.sumOf { it.seconds }, read.first().probe,
            sound.flatMap { it.first.asList() }.toTypedArray(),
            sound.flatMap { it.second.asList() }.toTypedArray(),
            pictures.flatMap { it.second.first.asList() }.toTypedArray(),
            pictures.flatMap { it.second.second.asList() }.toTypedArray(),
            times, infos, if (parts.size == 1) infos[0].seconds.toDouble() else infos.maxOf { it.startS + it.lengthS },
        )
    }

    private class Probed(val probe: RoughMedia.Probe, val sound: Boolean, val start: Double, val length: Double)

    companion object {
        const val MEDIA = "media"
        const val AUDIO = "audio"
        const val IMAGE = "image"
        const val RALLIES = "rallies"
        const val DINO_FILE = "dinov2_s14_252x448.onnx"
        const val RALLY_FILE = "rally_basedelta.json"
        private const val QUEUE = 16

        /** The seconds that a range-only read adds at each edge of the match range (the context of the GRU and the rows). */
        const val MARGIN_S = 60

        /**
         * The seconds [from] to [to] of a file at [start] on the timeline with [seconds] rows that the run reads for
         * [range]: the range and [MARGIN_S] s at each edge, inside the file. No range: all seconds.
         */
        internal fun window(range: ClosedFloatingPointRange<Double>?, start: Double, seconds: Int): Pair<Int, Int> {
            range ?: return 0 to seconds
            val from = (floor(range.start - start).toInt() - MARGIN_S).coerceIn(0, seconds)
            val to = (ceil(range.endInclusive - start - 1e-9).toInt() + MARGIN_S).coerceIn(from, seconds)
            return from to to
        }

        /**
         * The pictures that the run reads for the seconds [PartInfo.from] to [PartInfo.to] of [info]: the first index and
         * the count. The picture before the first needed picture is read too, so that its dinodelta row (the change to the
         * picture before) is as in a full read.
         */
        internal fun pictureSpan(info: PartInfo): Pair<Int, Int> {
            val n = info.probe.pictureTimes.size
            if (info.from == 0 && info.to == info.seconds || info.read <= 0 || n == 0) return 0 to n
            val k = info.probe.pictureOfSecond()
            val first = maxOf(0, k[info.from] - 1)
            val last = k[info.to - 1]
            return first to (last - first + 1)
        }
        private val END = Any()

        /** The end of the timeline in whole seconds (up) for files of (start, length); one file: its count of rows. */
        internal fun timelineEnd(files: List<Pair<Double, Double>>): Int =
            ceil(files.maxOf { it.first + it.second } - 1e-9).toInt()

        /**
         * Item 29: the rows of [prob] (the joined seconds of the files [read]) on the timeline. Each file gets its rows from
         * its own seconds ([RoughRows.rows]), so no row joins or spans over a file boundary. A row starts at the start of
         * its file plus its second, and ends at the latest at the start of the next file in [all]; a row that is then
         * shorter than [RoughRows.MIN_LEN] goes. Then the rows outside [range] go (for one file: the same rows as
         * [RoughRows.rows] with the range).
         */
        internal fun rowsOf(
            prob: FloatArray,
            read: List<PartInfo>,
            all: List<PartInfo>,
            range: ClosedFloatingPointRange<Double>?,
        ): List<RoughRows.Row> {
            val out = ArrayList<RoughRows.Row>()
            var offset = 0
            for (info in read) {
                val slice = prob.copyOfRange(offset, offset + info.read)
                offset += info.read
                val next = all.getOrNull(info.index + 1)?.startS ?: Double.POSITIVE_INFINITY
                for (r in RoughRows.rows(slice)) {
                    val a = info.startS + info.from + r.start
                    val b = minOf(info.startS + info.from + r.end, next)
                    if (b - a >= RoughRows.MIN_LEN) out.add(RoughRows.Row(a, b, r.prob))
                }
            }
            val t0 = range?.start ?: 0.0
            val t1 = range?.endInclusive ?: Double.POSITIVE_INFINITY
            return out.filter { it.start >= t0 && it.end <= t1 }
        }
    }
}
