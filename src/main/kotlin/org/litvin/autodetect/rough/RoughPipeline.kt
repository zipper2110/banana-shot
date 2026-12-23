package org.litvin.autodetect.rough

import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.autodetect.DetectErrors
import org.litvin.autodetect.DetectProblem
import org.litvin.autodetect.VideoIdentity
import java.io.File
import java.security.MessageDigest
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
 * S5 range-only read (E455 Next, option B): with a match range, the image stage reads only the pictures of the range
 * plus [MARGIN_S] s at each edge ([PartInfo.from] to [PartInfo.to] of each file). The margin gives the GRU and the row
 * rules their context at the range edges. The model was trained with the standardization over the full video, so the
 * standardization numbers come from the full video: the sound features of all seconds (the sound stage is cheap and
 * reads the full files), and DINO on one picture pair each [SAMPLE_S] s outside the read seconds (the picture and the
 * picture before it, for dinodelta). The rows stay in timeline seconds.
 *
 * A continued run ([RoughResume]): the media stage, the audio of each file and the DINO rows of each file come from the
 * saved results of an earlier run when their key is the same; the image stage continues after the last saved chunk.
 * The rally stage always runs (about 1 s).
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
     * [resume]: the saved results of an earlier run (null: none are read or saved). [skipped]: a stage whose results all
     * came from [resume] (it does not run). [resumed]: (stage, part) the part of a stage that an earlier run did.
     * [loaded]: the model of a stage is open, and the work of the stage starts.
     */
    fun run(
        parts: List<Part>,
        rangeOf: (Int) -> ClosedFloatingPointRange<Double>? = { null },
        progress: (String, Double) -> Unit = { _, _ -> },
        part: (Int, Int) -> Unit = { _, _ -> },
        cancel: () -> Boolean = { false },
        resume: RoughResume? = null,
        skipped: (String) -> Unit = {},
        resumed: (String, Double) -> Unit = { _, _ -> },
        loaded: (String) -> Unit = {},
    ): Result {
        require(parts.isNotEmpty()) { "no video file" }
        val media = RoughMedia(ffmpeg, ffprobe)
        val ids by lazy { parts.map { VideoIdentity.of(it.video) } }
        // a fault of a save never stops the run: the run only cannot continue from that point later
        fun save(body: (RoughResume) -> Unit) {
            if (resume != null) runCatching { body(resume) }
        }
        val times = LinkedHashMap<String, Double>()
        fun <T> stage(name: String, body: () -> T): T {
            progress(name, 0.0)
            val t = System.nanoTime()
            val r = body()
            times[name] = (System.nanoTime() - t) / 1e9
            progress(name, 1.0)
            return r
        }

        // "axis": the times of the probe are on the time axis of the player (RoughMedia.Probe), not in the file time
        val mediaKey by lazy { "media|axis|" + parts.indices.joinToString(";") { i -> "${ids[i]},${parts[i].startS},${parts[i].lengthS}" } }
        val probed = resume?.media(mediaKey)?.takeIf { it.size == parts.size }?.also { skipped(MEDIA) } ?: stage(MEDIA) {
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
        }.also { p -> save { it.saveMedia(mediaKey, p) } }
        val n = timelineEnd(probed.map { it.start to maxOf(it.length, it.probe.seconds.toDouble()) })
        val range = rangeOf(n)
        val infos = probed.mapIndexed { i, p ->
            val used = range == null || (p.start < range.endInclusive && p.start + p.length > range.start)
            val (from, to) = window(range, p.start, p.probe.seconds)
            PartInfo(i, parts[i].video, p.start, p.length, p.probe.seconds, p.sound, used, p.probe, from, to)
        }
        val read = infos.filter { it.used }
        check(read.isNotEmpty()) { "The match range is outside the video files." }
        if (read.none { it.hasAudio }) throw DetectProblem(DetectErrors.noSound(parts[0].video.takeIf { parts.size == 1 }))

        // the silent lead of the sound start (RoughMedia.soundLead) changes the sound rows a little
        val audioKeys by lazy { read.map { "audio|${ids[it.index]}|${it.seconds}|${it.hasAudio}|lead${if (it.hasAudio) media.soundLead(it.video) else 0}" } }
        // no sound: NaN rows; the rally model skips NaN in the standardization and puts the match mean there
        fun silent(info: PartInfo) = Array(info.seconds) { FloatArray(RoughAudio.COLUMNS) { Float.NaN } } to
            Array(info.seconds) { FloatArray(3 * RoughMel.NMEL) { Float.NaN } }
        val savedSound = read.mapIndexed { j, info -> if (info.hasAudio) resume?.audio(info.index, audioKeys[j]) else null }
        val sound = if (resume != null && read.indices.all { savedSound[it] != null || !read[it].hasAudio }) {
            skipped(AUDIO)
            read.mapIndexed { j, info -> savedSound[j] ?: silent(info) }
        } else stage(AUDIO) {
            val total = read.sumOf { it.seconds } * RoughAudio.SAMPLE_RATE.toDouble()
            var done = 0L
            read.mapIndexed { j, info ->
                part(info.index, parts.size)
                val saved = savedSound[j]
                if (saved != null) {
                    done += info.seconds.toLong() * RoughAudio.SAMPLE_RATE
                    progress(AUDIO, minOf(0.99, done / total))
                    saved
                } else if (!info.hasAudio) {
                    done += info.seconds.toLong() * RoughAudio.SAMPLE_RATE
                    progress(AUDIO, minOf(0.99, done / total))
                    silent(info)
                } else {
                    val a = RoughAudio()
                    val m = RoughMel(info.seconds)
                    var frames = 0L
                    media.audio(info.video, cancel) { buf, count ->
                        a.add(buf, count)
                        m.add(buf, count)
                        frames += count
                        progress(AUDIO, minOf(0.99, (done + frames) / total))
                    }
                    done += info.seconds.toLong() * RoughAudio.SAMPLE_RATE
                    (a.features(info.seconds) to m.features()).also { f -> save { it.saveAudio(info.index, audioKeys[j], f.first, f.second) } }
                }
            }
        }

        val spans = read.map { pictureSpan(it) }
        val samples = read.map { samplePairs(it) }
        val imageKeys = if (resume == null) emptyList() else {
            val dino = dinoSha()
            read.mapIndexed { j, info ->
                "image|${RoughResume.PIXEL_PATH}|$dino|${ids[info.index]}|${spans[j].first}|${spans[j].second}|" +
                    "${samples[j].joinToString(";") { it.joinToString(",") }}|${resume.chunk}"
            }
        }
        val savedImage = read.mapIndexed { j, info -> resume?.image(info.index, imageKeys[j]) }
        val pictures = if (savedImage.all { it != null }) {
            skipped(IMAGE)
            savedImage.mapIndexed { j, d -> Pictures(spans[j].first, d!!.window, d.sampled, d.samples) }
        } else stage(IMAGE) {
            val total = (spans.sumOf { it.second } + samples.sumOf { g -> g.sumOf { it.size } }).coerceAtLeast(1)
            // the saved chunks of the files that are not done (read before the stage, for the part done)
            val savedChunks = read.mapIndexed { j, info ->
                if (savedImage[j] != null) null else resume?.chunks(info.index, imageKeys[j])?.takeIf { it.dino.size < spans[j].second }
            }
            var k = read.indices.sumOf { j ->
                if (savedImage[j] != null) spans[j].second + samples[j].sumOf { it.size } else savedChunks[j]?.dino?.size ?: 0
            }
            // before the load of the model, so that the bar starts at this part and does not go back to it after the load
            if (k > 0) resumed(IMAGE, k.toDouble() / total)
            RoughImage(File(modelDir, DINO_FILE), RoughImage.ortThreads(threads), cancel = cancel).use { img ->
                loaded(IMAGE)
                // The decode and the resize run on their own thread while ONNX Runtime works on the pictures before
                // (E454: one thread for both made the image stage 31 % slower). Returns the indices of the pictures.
                // [added]: after each picture that went to DINOv2.
                fun feed(added: () -> Unit = {}, produce: (stop: () -> Boolean, sink: (Int, ByteArray) -> Unit) -> Unit): IntArray {
                    val queue = ArrayBlockingQueue<Any>(QUEUE)
                    val stop = AtomicBoolean(false)
                    val reader = thread(name = "rough-pictures", isDaemon = true) {
                        val end: Any = try {
                            produce({ stop.get() || cancel() }) { i, rgb -> queue.put(i to rgb) }
                            END
                        } catch (e: Throwable) {
                            e
                        }
                        if (!stop.get()) queue.put(end)
                    }
                    val got = ArrayList<Int>()
                    try {
                        while (true) {
                            val item = queue.take()
                            if (item === END) break
                            if (item is Throwable) throw item
                            val pair = item as Pair<*, *>
                            val i = pair.first as Int
                            val rgb = pair.second as ByteArray
                            img.add(rgb)
                            added()
                            got += i
                            if (++k % 8 == 0) progress(IMAGE, minOf(0.99, k.toDouble() / total))
                        }
                    } finally {
                        stop.set(true)
                        queue.clear()
                        reader.join(10_000)
                    }
                    return got.toIntArray()
                }
                read.mapIndexed { j, info ->
                    val (first, count) = spans[j]
                    savedImage[j]?.let { d -> return@mapIndexed Pictures(first, d.window, d.sampled, d.samples) }
                    part(info.index, parts.size)
                    // a continued file: the rows of the saved chunks, then the pictures after them
                    val from = savedChunks[j]?.let { img.restore(it); it.dino.size } ?: 0
                    val all = first == 0 && from == 0 && count == info.probe.pictureTimes.size
                    val pairs = samples[j]
                    val start = if (first + from > 0 || pairs.isNotEmpty()) media.startTime(info.video) else 0.0
                    var edge = from + (resume?.chunk ?: Int.MAX_VALUE)
                    // a chunk is saved right after the batch that fills it (the chunk is a multiple of the batch)
                    val chunkDone = {
                        if (resume != null && img.rows == edge) {
                            val rows = img.snapshot(edge - resume.chunk)
                            save { it.saveChunk(info.index, edge / resume.chunk - 1, imageKeys[j], rows) }
                            edge += resume.chunk
                        }
                    }
                    if (count - from > 0) {
                        val got = feed(chunkDone) { stop, sink ->
                            media.pictures(info.video, info.probe, stop, first + from, if (all) null else count - from, start, sink)
                        }.size
                        if (!cancel()) checkPictures(info.video, count - from, got)
                    }
                    val window = img.endPart()
                    // option B: the picture pairs outside the read seconds, for the standardization numbers only
                    val sampled = if (pairs.isEmpty()) IntArray(0) else feed { stop, sink ->
                        media.picturesAt(info.video, info.probe, pairs, start, stop, sink)
                    }
                    val sampleRows = if (pairs.isEmpty()) null else img.endPart()
                    save { it.saveImage(info.index, imageKeys[j], RoughResume.ImageDone(window, sampled, sampleRows)) }
                    Pictures(first, window, sampled, sampleRows)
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
                    val pics = pictures[j]
                    // the picture rows start at the picture [first]; second s of the read is the second from + s of the file
                    fun bySecond(rows: Array<FloatArray>, width: Int) = List(info.read) { s ->
                        if (rows.isEmpty()) FloatArray(width) else rows[(k[info.from + s] - pics.first).coerceIn(0, rows.size - 1)]
                    }
                    when (name) {
                        "audio" -> sound[j].first.asList().subList(info.from, info.to)
                        "mel" -> sound[j].second.asList().subList(info.from, info.to)
                        "dino" -> bySecond(pics.window.first, 2 * RoughImage.DIM)
                        "dinodelta" -> bySecond(pics.window.second, 7)
                        else -> error("the Rough port has no feature part \"$name\"")
                    }
                }.toTypedArray()
            }
            // option B: with a range-only read, the standardization numbers of the full video
            val stats = if (read.all { it.from == 0 && it.to == it.seconds }) null else net.feats.map { name ->
                when (name) {
                    "audio" -> RallyNet.stats(sound.flatMap { it.first.asList() }.toTypedArray())
                    "mel" -> RallyNet.stats(sound.flatMap { it.second.asList() }.toTypedArray())
                    "dino" -> RallyNet.stats(sampleRows(read, pictures, dino = true))
                    "dinodelta" -> RallyNet.stats(sampleRows(read, pictures, dino = false))
                    else -> error("the Rough port has no feature part \"$name\"")
                }
            }
            val p = net.prob(joined, stats)
            // the picture change of each second for the still-row rule (also when the model has no dinodelta part)
            val change = read.indices.flatMap { j ->
                val info = read[j]
                val k = info.probe.pictureOfSecond()
                val rows = pictures[j].window.second
                List(info.read) { s ->
                    if (rows.isEmpty()) Float.NaN else rows[(k[info.from + s] - pictures[j].first).coerceIn(0, rows.size - 1)][RoughRows.CHANGE_COLUMN]
                }
            }.toFloatArray()
            p to rowsOf(p, read, infos, range, change)
        }
        return Result(
            rows, prob, read.sumOf { it.seconds }, read.first().probe,
            sound.flatMap { it.first.asList() }.toTypedArray(),
            sound.flatMap { it.second.asList() }.toTypedArray(),
            pictures.flatMap { it.window.first.asList() }.toTypedArray(),
            pictures.flatMap { it.window.second.asList() }.toTypedArray(),
            times, infos, if (parts.size == 1) infos[0].seconds.toDouble() else infos.maxOf { it.startS + it.lengthS },
        )
    }

    /**
     * The pictures of one file: the rows of the read pictures from the picture [first] ([window]: dino, dinodelta), and
     * the pictures [sampled] outside the read seconds with their rows [samples] (option B; null: none).
     */
    private class Pictures(
        val first: Int,
        val window: Pair<Array<FloatArray>, Array<FloatArray>>,
        val sampled: IntArray,
        val samples: Pair<Array<FloatArray>, Array<FloatArray>>?,
    )

    /**
     * Option B: the dino ([dino] true) or the dinodelta rows of the seconds 0, [SAMPLE_S], 2 x [SAMPLE_S], ... of each
     * file of [read] (the full-video sample of the standardization): from the sampled pairs, else from the read pictures.
     * A second with no picture (ffmpeg did not give it) has no row.
     */
    private fun sampleRows(read: List<PartInfo>, pictures: List<Pictures>, dino: Boolean): Array<FloatArray> {
        val out = ArrayList<FloatArray>()
        for ((j, info) in read.withIndex()) {
            val pics = pictures[j]
            val k = info.probe.pictureOfSecond()
            val window = if (dino) pics.window.first else pics.window.second
            val sampled = pics.samples?.let { if (dino) it.first else it.second }
            val at = HashMap<Int, Int>().apply { pics.sampled.forEachIndexed { r, i -> put(i, r) } }
            for (s in 0 until info.seconds step SAMPLE_S) {
                val p = k[s]
                val r = at[p]
                if (r != null && sampled != null) out += sampled[r]
                // a read picture; the first one only at the file start (its dinodelta row has no picture before it)
                else if (p - pics.first in window.indices && (p > pics.first || pics.first == 0)) out += window[p - pics.first]
            }
        }
        return out.toTypedArray()
    }

    internal class Probed(val probe: RoughMedia.Probe, val sound: Boolean, val start: Double, val length: Double)

    /** The SHA-256 of the DINO model (the key of the saved DINO rows); about 0.3 s for the 87 MB file. */
    private fun dinoSha(): String {
        val md = MessageDigest.getInstance("SHA-256")
        File(modelDir, DINO_FILE).inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return java.util.HexFormat.of().formatHex(md.digest())
    }

    companion object {
        /**
         * The picture count check (S4, gap program 2026-12-22) of a read of [expected] pictures that gave [got]. No
         * picture: the run stops with the bad-video error. Fewer pictures: a warning in the log, and the run goes on as
         * in 2.0.0. ffmpeg gives the pictures in their order, so a short read misses pictures at the end (a damaged
         * end of the file), and the seconds after the last picture use the last picture: the points before stay good.
         * Returns the count of missing pictures.
         */
        internal fun checkPictures(video: File, expected: Int, got: Int): Int {
            if (expected > 0 && got == 0) throw DetectProblem(DetectErrors.badVideo(video))
            val missing = maxOf(0, expected - got)
            if (missing > 0) logger.warn { "Rough pictures of ${video.name}: ffmpeg gave $got of $expected pictures; the last $missing seconds use the last picture" }
            return missing
        }

        private val logger = KotlinLogging.logger {}

        const val MEDIA = "media"
        const val AUDIO = "audio"
        const val IMAGE = "image"
        const val RALLIES = "rallies"
        const val DINO_FILE = "dinov2_s14_252x448.onnx"
        /** The rally model basedelta-r3 (the r2 recipe with the de-padded BC01 review, S3); a new name for each model, so that a build cache with an older model fails no check. */
        const val RALLY_FILE = "rally_basedelta_r3.json"
        private const val QUEUE = 16

        /** The seconds that a range-only read adds at each edge of the match range (the context of the GRU and the rows). */
        const val MARGIN_S = 60

        /** Option B: the step of the picture pairs outside the read seconds (the standardization numbers of DINO). */
        const val SAMPLE_S = 10

        /**
         * Option B: the picture pairs of [info] for the seconds 0, [SAMPLE_S], ... outside the read seconds: for each, the
         * picture before (when there is one) and the picture of the second. Sorted; none when the run reads all seconds.
         */
        internal fun samplePairs(info: PartInfo): List<IntArray> {
            if (info.from == 0 && info.to == info.seconds || info.probe.pictureTimes.isEmpty()) return emptyList()
            val k = info.probe.pictureOfSecond()
            val (first, count) = pictureSpan(info)
            val taken = HashSet<Int>()
            val out = ArrayList<IntArray>()
            for (s in 0 until info.seconds step SAMPLE_S) {
                if (s in info.from until info.to) continue
                val p = k[s]
                if (p in first until first + count || !taken.add(p)) continue
                out += if (p == 0) intArrayOf(0) else intArrayOf(p - 1, p)
            }
            return out
        }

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
         * [RoughRows.rows] with the range). With [change] (the picture change of each second of [prob]), the still rows
         * go last ([RoughRows.withoutStill]). After all these rules, each end moves by [endShift] ([RoughRows.END_SHIFT_S]).
         */
        internal fun rowsOf(
            prob: FloatArray,
            read: List<PartInfo>,
            all: List<PartInfo>,
            range: ClosedFloatingPointRange<Double>?,
            change: FloatArray? = null,
            endShift: Double = RoughRows.END_SHIFT_S,
        ): List<RoughRows.Row> {
            val out = ArrayList<Pair<RoughRows.Row, Double>>()
            var offset = 0
            for (info in read) {
                val slice = prob.copyOfRange(offset, offset + info.read)
                val next = all.getOrNull(info.index + 1)?.startS ?: Double.POSITIVE_INFINITY
                for (r in RoughRows.rows(slice)) {
                    val a = info.startS + info.from + r.start
                    val b = minOf(info.startS + info.from + r.end, next)
                    val moved = change?.let { RoughRows.meanChange(it, offset + r.start.toInt(), offset + r.end.toInt()) } ?: 0.0
                    if (b - a >= RoughRows.MIN_LEN) out.add(RoughRows.Row(a, b, r.prob) to moved)
                }
                offset += info.read
            }
            val t0 = range?.start ?: 0.0
            val t1 = range?.endInclusive ?: Double.POSITIVE_INFINITY
            val inRange = out.filter { (row, _) -> row.start >= t0 && row.end <= t1 }
            val kept = if (change == null) inRange.map { it.first } else RoughRows.withoutStill(inRange.map { it.first }, inRange.map { it.second })
            return kept.map { it.copy(end = it.end + endShift) }
        }
    }
}
