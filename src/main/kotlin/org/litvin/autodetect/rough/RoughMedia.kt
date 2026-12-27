package org.litvin.autodetect.rough

import com.fasterxml.jackson.databind.ObjectMapper
import io.github.oshai.kotlinlogging.KotlinLogging
import org.litvin.autodetect.DetectErrors
import org.litvin.autodetect.DetectProblem
import org.litvin.autodetect.SystemFacts
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.floor

/**
 * The media stage of the Rough level (A191): a port of `prep.media` and of the frame times of `lab.py`. The lab
 * Python stays the reference. ffprobe and ffmpeg run as separate processes (architecture-rules.md: no GPL FFmpeg in
 * the app process); the app reads their output through pipes and writes no media files.
 *
 * - [probe]: the packet times of the video stream. The pictures are the keyframes when the median step between them is
 *   0.9 to 1.1 s; else one frame each second ("fps=1:round=down": picture k is the last frame before k + 1 s).
 * - [audio]: the sound at 24 kHz, two channels, as 24-bit integers (the samples of the lab file audio.flac).
 * - [pictures]: the pictures at [WIDTH] x [HEIGHT] RGB. The lab (prep.py, feat_dino.py) writes 1920 px JPEG files
 *   (ffmpeg "format=nv12,scale=1920:-2"), PIL reads them at half size (draft) and makes 448 x 252 (BILINEAR). Here
 *   ffmpeg gives the same 1920 px frames as raw RGB, and [PilResize] does reduce(2) and the PIL BILINEAR resize. Only
 *   the JPEG step is not copied (A191 risk 1, E454: DINO cosine to the lab rows, median 0.9995).
 * - The slow path of [pictures] (one frame each second) decodes on the GPU when the PC and the ffmpeg have a method
 *   ([HwDecode]), with the CPU command as the fallback (the user, 2026-12-21, "GPU decoding of the slow picture path").
 *   Since 2026-12-24 (the manager) also the keyframe path of [pictures] and the keyframe reads of [framesAt].
 */
class RoughMedia(private val ffmpeg: String, private val ffprobe: String) {

    /**
     * The frame times of a video: [pictureTimes] (the true time of each picture), [fps1], and [seconds]. All times are
     * on the time axis of the player and the points: 0 is the start time of the file ([startTime], ffprobe format
     * start_time; mpv and an ffmpeg input seek count from it). The sound of [audio] has the same zero.
     */
    data class Probe(
        val pictureTimes: DoubleArray,
        val fps1: Boolean,
        val seconds: Int,
        val frameTimes: DoubleArray,
        /** The displayed size of the frames (the rotation applied), or null when ffprobe gave none. */
        val width: Int? = null,
        val height: Int? = null,
    ) {
        /** For each second s: the picture with the time nearest to s + 0.5 (lab.kf_of_second). */
        fun pictureOfSecond(): IntArray = pictureOfSecond(pictureTimes, seconds)
    }

    /**
     * The packet times of the video stream (ffprobe). Throws a [DetectProblem] when ffprobe fails
     * ([DetectErrors.BAD_VIDEO]) and when the video has no pictures that a run can use ([DetectErrors.NO_PICTURES]: no
     * video packets, or a video shorter than 1 s with one picture each second). A video with fewer than 2 keyframes gets
     * one picture each second (before, the keyframes: one picture for all seconds, or none).
     */
    fun probe(video: File, cancel: () -> Boolean = { false }): Probe {
        val p = launch(listOf(ffprobe, "-v", "error", "-select_streams", "v:0", "-show_entries", "packet=pts_time,flags",
            "-of", "csv=p=0", video.absolutePath))
        // a process that starts just after [stopAll] ends too
        if (cancel()) { p.destroyForcibly(); throw InterruptedException("stopped") }
        val key = ArrayList<Double>()
        val all = ArrayList<Double>()
        p.inputStream.bufferedReader().useLines { lines ->
            for (ln in lines) {
                if (cancel()) { p.destroyForcibly(); throw InterruptedException("stopped") }
                val (t, k) = packet(ln) ?: continue
                all.add(t)
                if (k) key.add(t)
            }
        }
        if (p.waitFor() != 0) throw DetectProblem(DetectErrors.badVideo(video))
        val (w, h) = size(video)
        return timeline(all.toDoubleArray(), key.toDoubleArray(), startTime(video), fps1ForTest, w, h)
            ?: throw DetectProblem(DetectErrors.noPictures(video))
    }

    /** Item 29: true when [video] has a sound stream (ffprobe lists stream a:0). */
    fun hasAudio(video: File): Boolean = unlessStopped {
        val p = launch(listOf(ffprobe, "-v", "error", "-select_streams", "a:0", "-show_entries", "stream=index",
            "-of", "csv=p=0", video.absolutePath))
        val text = p.inputStream.bufferedReader().readText().trim()
        if (p.waitFor() != 0) throw DetectProblem(DetectErrors.badVideo(video))
        text.isNotEmpty()
    }

    /** Item 29: the length of [video] in seconds (ffprobe format duration), or null when ffprobe gives none. */
    fun duration(video: File): Double? = unlessStopped {
        val p = launch(listOf(ffprobe, "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0",
            video.absolutePath))
        val text = p.inputStream.bufferedReader().readText().trim()
        p.waitFor()
        text.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() }
    }

    /** The displayed width and height of the video stream (ffmpeg turns the frames by the rotation of the stream). */
    private fun size(video: File): Pair<Int?, Int?> = unlessStopped {
        val p = launch(listOf(ffprobe, "-v", "error", "-select_streams", "v:0", "-show_entries",
            "stream=width,height:stream_side_data=rotation", "-of", "json", video.absolutePath))
        // a fault of the size gives the lab frame of 16:9 ([frameSize]); the packet times found the video
        val json = runCatching { p.inputStream.use { ObjectMapper().readTree(it) } }.getOrNull()
        p.waitFor()
        val st = json?.path("streams")?.path(0) ?: return@unlessStopped null to null
        val w = st.path("width").asInt(0)
        val h = st.path("height").asInt(0)
        if (w <= 0 || h <= 0) return@unlessStopped null to null
        val rot = st.path("side_data_list").firstOrNull { it.has("rotation") }?.path("rotation")?.asInt(0) ?: 0
        if (abs(rot) % 180 == 90) h to w else w to h
    }

    /**
     * The audio of [video] as 24-bit stereo integers at 24 kHz; [sink] gets (samples, frames) blocks of up to 1 s.
     * Returns the count of stereo frames.
     */
    fun audio(video: File, cancel: () -> Boolean = { false }, sink: (IntArray, Int) -> Unit): Long {
        // the sound before its first sample (an empty edit: 3 to 20 ms on Pixel files) is silence, so that sample s
        // is at the time s / SAMPLE_RATE of the time axis of [Probe]
        var lead = soundLead(video).toLong()
        var total = 0L
        val zeros = IntArray(2 * RoughAudio.SAMPLE_RATE)
        while (lead > 0) {
            val n = minOf(lead, RoughAudio.SAMPLE_RATE.toLong()).toInt()
            sink(zeros, n)
            total += n
            lead -= n
        }
        val p = launch(listOf(ffmpeg, "-v", "error", "-i", video.absolutePath, "-map", "0:a:0", "-ac", "2", "-ar",
            RoughAudio.SAMPLE_RATE.toString(), "-c:a", "pcm_s32le", "-f", "s32le", "pipe:1"))
        val bytes = ByteArray(8 * RoughAudio.SAMPLE_RATE)
        val ints = IntArray(2 * RoughAudio.SAMPLE_RATE)
        var carry = 0
        try {
            p.inputStream.use { input ->
                while (true) {
                    if (cancel()) throw InterruptedException("stopped")
                    val n = input.read(bytes, carry, minOf(bytes.size - carry, READ_LIMIT))
                    if (n < 0) break
                    val have = carry + n
                    val frames = have / 8
                    val bb = ByteBuffer.wrap(bytes, 0, frames * 8).order(ByteOrder.LITTLE_ENDIAN)
                    for (i in 0 until 2 * frames) ints[i] = bb.getInt() shr 8
                    if (frames > 0) sink(ints, frames)
                    total += frames
                    carry = have - frames * 8
                    System.arraycopy(bytes, frames * 8, bytes, 0, carry)
                }
            }
        } finally {
            if (p.isAlive) p.destroyForcibly()
        }
        if (p.waitFor() != 0) {
            // the sound of a stopped read is not complete: the run must not save it
            if (cancel()) throw InterruptedException("stopped")
            throw DetectProblem(DetectErrors.badVideo(video))
        }
        return total
    }

    /**
     * The pictures of [probe] as RGB bytes of [WIDTH] x [HEIGHT] (rows from the top, 3 bytes for each pixel); [sink]
     * gets (index, bytes). Returns the count of pictures. A range-only read: [first] is the index of the first picture
     * and [count] the count of pictures (null: to the end). With [first] > 0, ffmpeg seeks: to the keyframe at the time
     * of the picture (the keyframe pictures, found by their time stamp as in [framesAt]), or to the second [first] (one
     * picture each second: the grid of "fps=1" stays that of the full read). [start] is [startTime] of the file.
     */
    fun pictures(
        video: File,
        probe: Probe,
        cancel: () -> Boolean = { false },
        first: Int = 0,
        count: Int? = null,
        start: Double = 0.0,
        sink: (Int, ByteArray) -> Unit,
    ): Int {
        // The lab frame: 1920 px wide, the height of "scale=1920:-2" (an even number); then the PIL draft at half size
        // when both sides stay at least twice the output size (JpegImagePlugin.draft: scale 2), else at full size.
        val (fw, fh) = frameSize(probe)
        val half = fw / (2 * WIDTH) >= 1 && fh / (2 * HEIGHT) >= 1
        val scale = "format=nv12,scale=$fw:$fh"
        if (probe.fps1) {
            val expected = count ?: (probe.pictureTimes.size - first)
            // picture k of the full read is the output second grid + k of "fps=1" (its seconds count from 0 of the axis)
            val grid = fps1First(probe.frameTimes)
            val method = gpuMethod(video)
            return HwDecode.withFallback(method, expected, gpu = { hw ->
                val chain = HwDecode.chain(hw, source(video))
                val run = stream(fps1Command(ffmpeg, video, grid + first, expected, scale, chain), fw, fh, half, cancel, first, sink, strict = false, video,
                    stopAfter = HwDecode.failAfterForTest)
                if (!run.ok && !cancel()) HwDecode.failed(ffmpeg, hw)
                run.done to run.ok
            }, cpu = { offset ->
                stream(fps1Command(ffmpeg, video, grid + first + offset, expected - offset, scale, null), fw, fh, half, cancel, first + offset, sink, strict = true, video).done
            }, log = { logger.info { "Rough pictures of ${video.name}: $it" } })
        }
        // The keyframe path (the manager, 2026-12-24: S5 measured 42.7 s CPU against 4.2 s d3d11va for the 301 keyframes of
        // m1220; E490: byte-equal): the same GPU try and CPU fallback as the slow path. The CPU reads the rest after a seek
        // to the time of the first picture that the GPU did not give, as a range read or a resume does.
        val expected = count ?: (probe.pictureTimes.size - first)
        fun keys(from: Int, n: Int?, hw: HwDecode.Chain?) =
            keysCommand(ffmpeg, video, if (from > 0) probe.pictureTimes[from] else null, start, n, scale, hw)
        return HwDecode.withFallback(gpuMethod(video), expected, gpu = { hw ->
            val run = stream(keys(first, count, HwDecode.chain(hw, source(video))), fw, fh, half, cancel, first, sink, strict = false, video,
                stopAfter = HwDecode.failAfterForTest)
            if (!run.ok && !cancel()) HwDecode.failed(ffmpeg, hw)
            run.done to run.ok
        }, cpu = { offset ->
            if (offset > 0 && first + offset >= probe.pictureTimes.size) 0
            else stream(keys(first + offset, count?.let { it - offset }, null), fw, fh, half, cancel, first + offset, sink, strict = true, video).done
        }, log = { logger.info { "Rough keyframe pictures of ${video.name}: $it" } })
    }

    /** The result of one ffmpeg process of [stream]: the pictures given to the sink, and true when ffmpeg ended well. */
    private class Run(val done: Int, val ok: Boolean)

    /**
     * Runs [cmd] and gives its frames ([fw] x [fh] RGB) as lab pictures to [sink], from the index [first]. [strict] (the
     * CPU command): a bad end of ffmpeg throws [DetectErrors.BAD_VIDEO], as before. Not strict (the GPU try): a bad end, a
     * program that does not start, or a picture that ends early gives ok = false, and the pictures before it stay given.
     * An error of the sink is never caught.
     */
    private fun stream(
        cmd: List<String>, fw: Int, fh: Int, half: Boolean, cancel: () -> Boolean, first: Int,
        sink: (Int, ByteArray) -> Unit, strict: Boolean, video: File, stopAfter: Int? = null,
    ): Run {
        val p = try {
            launch(cmd)
        } catch (e: DetectProblem) {
            if (strict) throw e
            return Run(0, false)
        }
        var done = 0
        var broken = false
        // E491: the PilResize step runs on [RESIZE_THREADS] threads; the sink gets the pictures in their order
        val pool = Executors.newFixedThreadPool(RESIZE_THREADS) { r -> Thread(r, "rough-resize").apply { isDaemon = true } }
        val window = ArrayDeque<Future<ByteArray>>()
        fun next(): ByteArray = try {
            window.removeFirst().get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
        try {
            p.inputStream.use { input ->
                while (true) {
                    if (cancel()) throw InterruptedException("stopped")
                    val buf = ByteArray(fw * fh * 3)
                    val got = try {
                        readFully(input, buf)
                    } catch (e: IOException) {
                        if (strict) throw e
                        broken = true
                        false
                    }
                    if (!got) break
                    window.addLast(pool.submit(Callable { small(buf, fw, fh, half) }))
                    // the lab check of the fallback: the GPU process stops after [stopAfter] pictures
                    if (stopAfter != null && done + window.size >= stopAfter) { p.destroyForcibly(); broken = true; break }
                    if (window.size >= 2 * RESIZE_THREADS) sink(first + done++, next())
                }
                while (window.isNotEmpty()) sink(first + done++, next())
            }
        } finally {
            pool.shutdownNow()
            if (p.isAlive) p.destroyForcibly()
        }
        val ended = p.waitFor() == 0
        // the pictures of a stopped read are not complete: the run must not save them
        if (!ended && cancel()) throw InterruptedException("stopped")
        if (strict && !ended) throw DetectProblem(DetectErrors.badVideo(video))
        return Run(done, ended && !broken)
    }

    /** The lab picture of a 1920 px frame: the PIL draft at half size ([half]), then the PIL BILINEAR resize. */
    private fun small(buf: ByteArray, fw: Int, fh: Int, half: Boolean): ByteArray = if (half) {
        PilResize.bilinear(PilResize.reduce2(buf, fw, fh), (fw + 1) / 2, (fh + 1) / 2, WIDTH, HEIGHT)
    } else {
        PilResize.bilinear(buf, fw, fh, WIDTH, HEIGHT)
    }

    /**
     * S5 range-only read, option B: the pictures [indices] of [probe] (sorted, given in [groups] that stay together) as
     * in [pictures], found by their time stamps as in [framesAt]. One ffmpeg process for each block of up to
     * [BLOCK] pictures (the select filter must stay short). When ffmpeg gives fewer pictures than asked in a block, the
     * block goes (the order of the pictures would not be sure). [sink] gets (index, bytes). [start] is [startTime].
     * [pairReaders] blocks are read at the same time (the author, 2026-12-27). The thread of the caller gives the pictures
     * to [sink] in the order of [groups], as with one reader. An error of a block comes after the pictures of the blocks
     * before it. An error, an error of the sink or a stop ends all reads, and no process of this call stays.
     */
    fun picturesAt(
        video: File,
        probe: Probe,
        groups: List<IntArray>,
        start: Double,
        cancel: () -> Boolean = { false },
        sink: (Int, ByteArray) -> Unit,
    ) {
        val (fw, fh) = frameSize(probe)
        val half = fw / (2 * WIDTH) >= 1 && fh / (2 * HEIGHT) >= 1
        val blocks = ArrayList<IntArray>()
        var cur = ArrayList<Int>()
        for (g in groups) {
            if (cur.isNotEmpty() && cur.size + g.size > BLOCK) { blocks += cur.toIntArray(); cur = ArrayList() }
            cur.addAll(g.asList())
        }
        if (cur.isNotEmpty()) blocks += cur.toIntArray()
        // true when the caller leaves this function (an error, a stop, the end): the reads that still run end too
        val over = AtomicBoolean(false)
        val running: MutableSet<Process> = ConcurrentHashMap.newKeySet()
        fun read(idx: IntArray): List<ByteArray>? {
            fun check() { if (over.get() || cancel()) throw InterruptedException("stopped") }
            check()
            val p = launch(pairCommand(ffmpeg, video, DoubleArray(idx.size) { probe.pictureTimes[idx[it]] }, !probe.fps1, start, fw, fh))
            running.add(p)
            val out = ArrayList<ByteArray>()
            try {
                p.inputStream.use { input ->
                    val buf = ByteArray(fw * fh * 3)
                    while (out.size < idx.size) {
                        // also after the start of the process: a process that starts just after [stopAll] ends too
                        check()
                        if (!readFully(input, buf)) break
                        out.add(small(buf, fw, fh, half))
                    }
                }
            } finally {
                if (p.isAlive) p.destroyForcibly()
                running.remove(p)
            }
            p.waitFor()
            if (out.size < idx.size) check()
            return out.takeIf { it.size == idx.size }
        }
        val readers = pairReadersForTest ?: pairReaders()
        logger.info { "Rough picture pairs of ${video.name}: ${blocks.size} reads, $readers at the same time" }
        val pool = Executors.newFixedThreadPool(readers) { r -> Thread(r, "rough-pairs").apply { isDaemon = true } }
        // the reads that run or wait for the sink, in the order of the blocks: at most 2 for each reader, so that few pictures wait
        val window = ArrayDeque<Future<List<ByteArray>?>>()
        try {
            var next = 0
            for (idx in blocks) {
                while (next < blocks.size && window.size < 2 * readers) {
                    val block = blocks[next++]
                    window.addLast(pool.submit(Callable { read(block) }))
                }
                val out = try {
                    window.removeFirst().get()
                } catch (e: ExecutionException) {
                    throw e.cause ?: e
                }
                if (cancel()) throw InterruptedException("stopped")
                if (out != null) for (i in idx.indices) sink(idx[i], out[i])
            }
        } finally {
            over.set(true)
            pool.shutdownNow()
            running.forEach(::end)
            // no read of this call stays: they ended, or their processes ended just now
            try {
                pool.awaitTermination(5, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    /** The start time of the file (ffprobe format start_time, the time of its first packet); 0 when ffprobe gives none. */
    fun startTime(video: File): Double = unlessStopped {
        val p = launch(listOf(ffprobe, "-v", "error", "-show_entries", "format=start_time", "-of", "csv=p=0", video.absolutePath))
        val text = p.inputStream.bufferedReader().readText().trim()
        p.waitFor()
        text.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
    }

    /**
     * The count of silent samples (at [RoughAudio.SAMPLE_RATE]) before the first sound sample of [video]: the start of
     * the sound stream after the start of the file ([leadSamples]). The decoded sound has no time stamps, so [audio]
     * adds them. One ffprobe for each file.
     */
    fun soundLead(video: File): Int = if (!padSoundForTest) 0 else leads.computeIfAbsent("${video.absolutePath}|${video.length()}|${video.lastModified()}") { unlessStopped {
        val p = launch(listOf(ffprobe, "-v", "error", "-select_streams", "a:0", "-show_entries", "stream=start_time",
            "-of", "csv=p=0", video.absolutePath))
        val text = p.inputStream.bufferedReader().readText().trim()
        p.waitFor()
        leadSamples(text.lineSequence().firstOrNull()?.trim()?.toDoubleOrNull(), startTime(video), RoughAudio.SAMPLE_RATE)
    } }

    /**
     * The serve step: the pictures at the packet times [times] (sorted, the axis times of [Probe.pictureTimes] or
     * [Probe.frameTimes]) as BGR bytes of the lab frame size [frameSize]. One ffmpeg seek to the first time (the time
     * stamps stay those of the file, axis + [start], so a picture is found by its own time); [keyOnly]: decode only the
     * keyframes (the pictures of a video with a keyframe each second are keyframes). [start] is [startTime] of the file.
     * A picture that ffmpeg does not give is null.
     * The GPU decode ([HwDecode]): one try with the method; when it gives fewer frames than [times] or ends badly, the
     * CPU command reads all [times] again, so the pictures are those of the CPU read. [keyOnly] uses the GPU only for
     * reads of [HwDecode.MIN_GPU_KEYS] times or more ([HwDecode.keysOnGpu]).
     * [cancel]: a stop sets it before it ends the processes ([stopAll]). A read that a stop ends throws
     * (InterruptedException): it gives no empty pictures, starts no CPU read and does not mark the GPU method as failed.
     */
    fun framesAt(video: File, probe: Probe, times: DoubleArray, keyOnly: Boolean, start: Double,
        cancel: () -> Boolean = { false }): List<ByteArray?> {
        if (times.isEmpty()) return emptyList()
        if (cancel()) throw InterruptedException("stopped")
        val (fw, fh) = frameSize(probe)
        val method = if (keyOnly && !HwDecode.keysOnGpu(times.size)) null else gpuMethod(video)
        if (method != null) {
            val chain = HwDecode.chain(method, source(video))
            val (got, ok) = frames(framesAtCommand(ffmpeg, video, times, keyOnly, start, fw, fh, chain), times.size, fw * fh * 3,
                strict = false, cancel, stopAfter = HwDecode.failAfterForTest)
            if (got.size == times.size) return got
            if (cancel()) throw InterruptedException("stopped")
            if (!ok) HwDecode.failed(ffmpeg, method)
            logger.info { "Serve pictures of ${video.name}: GPU decode ($method) gave ${got.size} of ${times.size} (ended well: $ok); CPU decode" }
        }
        val (got, _) = frames(framesAtCommand(ffmpeg, video, times, keyOnly, start, fw, fh, null), times.size, fw * fh * 3, strict = true, cancel)
        if (got.size < times.size && cancel()) throw InterruptedException("stopped")
        return got + List(times.size - got.size) { null }
    }

    /**
     * True when the reads of [video] use the GPU decode on this PC (a method, and a chain for its format and rotation):
     * the estimate uses the step costs of the GPU decode ([OnnxRoughRunner.GPU_DECODE]). It runs `ffmpeg -hwaccels` one
     * time and ffprobe one time for each file (both are kept); not on the UI thread. A fault gives false.
     */
    fun gpuDecode(video: File): Boolean = video.isFile && runCatching { gpuMethod(video) != null }.getOrDefault(false)

    /** The GPU method for [video]: the method of this PC, when [HwDecode.chain] has a chain for the video; else null. */
    private fun gpuMethod(video: File): String? = HwDecode.method(ffmpeg)?.takeIf { HwDecode.chain(it, source(video)) != null }

    /** The frame format and the rotation of [video] (one ffprobe for each file); unknown values give "" and 0. */
    private fun source(video: File): HwDecode.Source = sources.computeIfAbsent("${video.absolutePath}|${video.length()}|${video.lastModified()}") {
        unlessStopped { runCatching {
            val p = launch(listOf(ffprobe, "-v", "error", "-select_streams", "v:0", "-show_entries",
                "stream=pix_fmt:stream_side_data=rotation", "-of", "json", video.absolutePath))
            val json = p.inputStream.use { ObjectMapper().readTree(it) }
            p.waitFor()
            val st = json.path("streams").path(0)
            val rot = st.path("side_data_list").firstOrNull { it.has("rotation") }?.path("rotation")?.asInt(0) ?: 0
            HwDecode.Source(st.path("pix_fmt").asText(""), rot)
        }.getOrDefault(HwDecode.Source("", 0)) }
    }

    /**
     * The frames of [cmd] (each [bytes] long), at most [n]: (the frames, true when ffmpeg ended well and no frame ended
     * early). [strict]: a frame that ends early throws, as before; else it ends the read with false. [stopAfter]: the lab
     * check of the fallback stops the process after this count. [cancel] is read after the start of the process, so a
     * process that starts just after [stopAll] ends too.
     */
    private fun frames(cmd: List<String>, n: Int, bytes: Int, strict: Boolean, cancel: () -> Boolean, stopAfter: Int? = null): Pair<List<ByteArray>, Boolean> {
        val p = try {
            launch(cmd)
        } catch (e: DetectProblem) {
            if (strict) throw e
            return emptyList<ByteArray>() to false
        }
        val out = ArrayList<ByteArray>()
        var broken = false
        try {
            p.inputStream.use { input ->
                while (out.size < n) {
                    if (cancel()) throw InterruptedException("stopped")
                    val buf = ByteArray(bytes)
                    val got = try {
                        readFully(input, buf)
                    } catch (e: IOException) {
                        if (strict) throw e
                        broken = true
                        false
                    }
                    if (!got) break
                    out.add(buf)
                    if (stopAfter != null && out.size >= stopAfter) { p.destroyForcibly(); broken = true; break }
                }
            }
        } finally {
            if (p.isAlive) p.destroyForcibly()
        }
        val ended = p.waitFor() == 0
        return out to (ended && !broken)
    }

    /**
     * The GPU decode of the slow path of [pictures] (the user, 2026-12-21; gap-program.md section 5, d081ce1c). The CPU
     * path decodes every frame at about 45 to 48 frames/s on 4K60 HEVC (about 1.3 h for each hour of video); a GPU
     * decode of all frames ran at about 6 x real time in the lab (E0b). The method comes from `ffmpeg -hwaccels` and the
     * system: Windows d3d11va (all GPU makers), then dxva2; else none (the CPU command; also macOS, where VideoToolbox
     * was slower than the CPU). The property [PROPERTY] sets a method (for example videotoolbox), or "none" for the CPU
     * command (lab speed runs).
     */
    object HwDecode {
        const val PROPERTY = "bananashot.hwaccel"
        private val listed = ConcurrentHashMap<String, List<String>>()
        private val broken: MutableSet<String> = ConcurrentHashMap.newKeySet()

        /**
         * The keyframe reads of [framesAt] ([framesAt] keyOnly: -skip_frame nokey) on the GPU. On since 2026-12-24 (the
         * manager: S5 measured the keyframe read of m1220 at 42.7 s CPU against 4.2 s d3d11va; E490: byte-equal). Off: the
         * CPU reads them (a lab switch).
         */
        @Volatile
        internal var keyframesOnGpu = true

        /**
         * The fewest times of a keyOnly read of [framesAt] that the GPU reads. The start of the GPU decoder costs more
         * than it saves on a few keyframes (S2, 2026-12-24, m1220 4K60 HEVC, with the 64 KB read: 3 keyframes for each
         * read, CPU 584 ms against GPU 916 ms; about 24 for each read, CPU 2.9 s against GPU 1.2 s; from these two sizes
         * the GPU start costs about 0.6 s more and is even at about 6 to 7 keyframes).
         */
        const val MIN_GPU_KEYS = 8

        /** True when a keyOnly read of [count] times uses the GPU. */
        internal fun keysOnGpu(count: Int): Boolean = keyframesOnGpu && count >= MIN_GPU_KEYS

        /** The lab check of the fallback (GpuDecodeLabMain): the GPU process stops after this count of pictures. */
        @Volatile
        internal var failAfterForTest: Int? = null

        /** For the lab: forget the failed methods. */
        internal fun resetForTest() = broken.clear()

        /** The frame format of the decoder ([pixFmt], ffprobe pix_fmt) and the [rotation] tag of a video (ffprobe, degrees). */
        data class Source(val pixFmt: String, val rotation: Int)

        /** The GPU part of an ffmpeg command: the options before the input, and the filters before the CPU scale. */
        data class Chain(val input: List<String>, val filters: String)

        /** The ffmpeg format of the frames that stay in the GPU memory for [method], or null for an unknown method. */
        internal fun outputFormat(method: String): String? = when (method) {
            "d3d11va" -> "d3d11"
            "dxva2" -> "dxva2_vld"
            "videotoolbox" -> "videotoolbox_vld"
            "cuda", "qsv", "vaapi" -> method
            else -> null
        }

        /**
         * The GPU chain of [method] for a video of [source], or null (the CPU reads the video). The frames stay in the GPU
         * memory until the filter before it ("fps" or "select") drops the frames that are not used; then "hwdownload"
         * copies only the used frames to the CPU memory (the lab, 2026-12-21: the copy of all 60 frames
         * each second was the limit).
         * The pictures stay byte-equal to those of the CPU command (lab check, 2026-12-21):
         * - 8 bits (yuv420p): the GPU gives nv12, which is also the first CPU filter.
         * - 10 bits (yuv420p10le): the GPU gives p010le. "format=yuv420p10le" moves it to the CPU decoder format with no
         *   loss, so the CPU filters that follow convert the same values (p010le to nv12 directly is not equal).
         * - ffmpeg does not turn GPU frames by the rotation tag, so a 180 degree tag on 8-bit video gets "hflip,vflip"
         *   here (yuv420p to nv12 has no rounding, so the place of the flips does not change the pixels).
         * - A 180 degree tag on 10-bit video (the iPhone, HEVC 10 bit HLG): the CPU command itself puts the 10 to 8 bit
         *   conversion (a dither, so its place changes the pixels) between hflip and vflip (ffmpeg format negotiation;
         *   "-v verbose": auto_scale_0 between hflip and vflip, with and without a seek). The chain does the same with
         *   "hflip,format=nv12,vflip" (S2, 2026-12-24, the iPhone piece C of the grid: 686 of 686 keyframes byte-equal, and
         *   120 of 120 after a seek; "hflip,vflip" after the download: all pictures differ, max 6 in rgb24). The keyframe
         *   decode of that piece: CPU 45 s, d3d11va 12 s (the CPU decodes one keyframe at a time, 54 ms each). Also equal on
         *   a synthetic 4K HEVC 10 bit HLG file with the tag (all cases of KeyframeGpuCheckMain).
         * - 90 and 270 degrees stay on the CPU. For 10 bits the CPU command converts before "transpose", and the chain
         *   "format=nv12,transpose=2" (90) or "transpose=1" (270) after the download was byte-equal (S2, 2026-12-24, synthetic
         *   1080p and 4K files), but it is not used (not asked for). 8 bits with 90 or 270 degrees is not checked.
         * - Other formats (yuvj420p: other range; 4:2:2; 12 bits) are not checked: they stay on the CPU.
         */
        internal fun chain(method: String, source: Source): Chain? {
            val out = outputFormat(method) ?: return null
            val download = when (source.pixFmt) {
                "yuv420p" -> "hwdownload,format=nv12,"
                "yuv420p10le" -> "hwdownload,format=p010le,format=yuv420p10le,"
                else -> return null
            }
            val turn = when (Math.floorMod(source.rotation, 360)) {
                0 -> ""
                180 -> if (source.pixFmt == "yuv420p") "hflip,vflip," else "hflip,format=nv12,vflip,"
                else -> return null
            }
            return Chain(listOf("-hwaccel", method, "-hwaccel_output_format", out), download + turn)
        }

        /** The method of [ffmpeg] for this PC, or null. A method that failed once in this app session is not used again. */
        fun method(ffmpeg: String): String? {
            val chosen = choose(System.getProperty("os.name") ?: "", listed.computeIfAbsent(ffmpeg, ::hwaccels), System.getProperty(PROPERTY))
            return chosen?.takeUnless { "$ffmpeg|$it" in broken }
        }

        /** Marks [method] of [ffmpeg] as failed: the next reads of this app session use the CPU command. */
        fun failed(ffmpeg: String, method: String) {
            broken.add("$ffmpeg|$method")
        }

        /** The method for the system [os] from the [methods] of the ffmpeg; [forced]: the value of [PROPERTY]. */
        internal fun choose(os: String, methods: List<String>, forced: String?): String? {
            if (!forced.isNullOrBlank()) return forced.trim().takeIf { it != "none" && it in methods }
            val order = when {
                os.startsWith("Windows", ignoreCase = true) -> listOf("d3d11va", "dxva2")
                // macOS: the CPU by default. On the M1, VideoToolbox was slower than the CPU (S6, 2026-12-21: 4K60 HEVC
                // 31.9 min CPU against 51.2 min GPU for each hour of video), with equal pixels. The property still sets it.
                os.startsWith("Mac", ignoreCase = true) -> emptyList()
                else -> emptyList()
            }
            return order.firstOrNull { it in methods }
        }

        /** The methods of `ffmpeg -hwaccels` (the lines after the title). None when ffmpeg fails or takes too long. */
        internal fun hwaccels(ffmpeg: String): List<String> = unlessStopped { runCatching {
            val p = launch(listOf(ffmpeg, "-hide_banner", "-hwaccels"))
            val text = p.inputStream.bufferedReader().readText()
            if (!p.waitFor(20, TimeUnit.SECONDS)) { p.destroyForcibly(); return@runCatching emptyList() }
            parseHwaccels(text)
        }.getOrDefault(emptyList()) }

        internal fun parseHwaccels(text: String): List<String> =
            text.lineSequence().map { it.trim() }.dropWhile { !it.startsWith("Hardware acceleration methods") }.drop(1)
                .filter { it.isNotEmpty() }.toList()

        /**
         * One GPU try, then the CPU command for the rest: [gpu] gives (pictures given, ended well) for the [method];
         * [cpu] reads from the offset (the pictures before it are given) and gives its count. The GPU read counts when
         * it gave all [expected] pictures. Else (no start, an error, zero pictures or too few) the CPU reads from the first picture that the GPU did not give,
         * so no picture is lost and the times stay (the grid of "fps=1" of a range read is that of the full read).
         * No method: the CPU reads all. [log] gets the method that was used.
         */
        internal fun withFallback(method: String?, expected: Int, gpu: (String) -> Pair<Int, Boolean>, cpu: (Int) -> Int, log: (String) -> Unit): Int {
            if (method == null) {
                log("CPU decode, $expected pictures")
                return cpu(0)
            }
            val (done, ok) = gpu(method)
            // all pictures given: they count also when ffmpeg ended badly after the last one
            if (done >= expected) {
                log("GPU decode ($method), $done pictures" + if (ok) "" else " (ffmpeg ended with an error after the last picture)")
                return done
            }
            log("GPU decode ($method) failed after $done of $expected pictures (ended well: $ok); CPU decode for the rest")
            return done + cpu(done)
        }
    }

    companion object {
        private val logger = KotlinLogging.logger {}

        /** The lab check of a full run on the slow path (GpuDecodeLabMain pipeline): [probe] gives one picture each second. */
        @Volatile
        internal var fps1ForTest = false

        /** The lab check of the sound start (TimeAxisLabMain): false gives no silent lead ([soundLead] 0, as before). */
        @Volatile
        internal var padSoundForTest = true

        /**
         * The ffmpeg command of the slow path: one frame each second ("fps=1:round=down", picture k is the last frame
         * before k + 1 s), from the second [first] (a seek; the grid stays that of the full read), [count] pictures.
         * [hw]: the GPU chain ([HwDecode.chain]), or null for the CPU. The "fps" filter drops the frames in the GPU memory;
         * the CPU filters [scale] and the pictures are those of the CPU command.
         */
        internal fun fps1Command(ffmpeg: String, video: File, first: Int, count: Int, scale: String, hw: HwDecode.Chain?): List<String> =
            listOf(ffmpeg, "-v", "error") + (hw?.input ?: emptyList()) +
                (if (first > 0) listOf("-ss", first.toString()) else emptyList()) +
                listOf("-i", video.absolutePath, "-an", "-vf", "fps=1:round=down,${hw?.filters ?: ""}$scale", "-frames:v", count.toString(),
                    "-f", "rawvideo", "-pix_fmt", "rgb24", "pipe:1")

        /**
         * The ffmpeg command of [framesAt]: the frames at [times] found by their own time stamps (-copyts, one seek to the
         * first time, a select filter of the times), as BGR [fw] x [fh]. [hw]: the GPU chain ([HwDecode.chain]), or null
         * for the CPU; the select filter drops the frames in the GPU memory.
         */
        internal fun framesAtCommand(ffmpeg: String, video: File, times: DoubleArray, keyOnly: Boolean, start: Double, fw: Int, fh: Int,
            hw: HwDecode.Chain?): List<String> {
            val sel = select(times, start)
            val cmd = arrayListOf(ffmpeg, "-v", "error")
            if (hw != null) cmd += hw.input
            if (keyOnly) cmd += listOf("-skip_frame", "nokey")
            cmd += listOf("-copyts", "-noaccurate_seek", "-ss", "%.6f".format(Locale.ROOT, maxOf(0.0, times[0] + EPS)),
                "-i", video.absolutePath, "-an", "-vf", "select=$sel,${hw?.filters ?: ""}format=nv12,scale=$fw:$fh", "-fps_mode", "passthrough",
                "-frames:v", times.size.toString(), "-f", "rawvideo", "-pix_fmt", "bgr24", "pipe:1")
            return cmd
        }

        /**
         * The ffmpeg command of one block of [picturesAt]: the pictures at the axis [times] (sorted) as RGB [fw] x [fh], by
         * the CPU decode; [keys]: the pictures are keyframes.
         */
        internal fun pairCommand(ffmpeg: String, video: File, times: DoubleArray, keys: Boolean, start: Double, fw: Int, fh: Int): List<String> =
            listOf(ffmpeg, "-v", "error") + (if (keys) listOf("-skip_frame", "nokey") else emptyList()) +
                listOf("-copyts", "-noaccurate_seek", "-ss", "%.6f".format(Locale.ROOT, maxOf(0.0, times[0] + EPS)),
                    "-i", video.absolutePath, "-an", "-vf", "select=${select(times, start)},format=nv12,scale=$fw:$fh", "-fps_mode", "passthrough",
                    "-frames:v", times.size.toString(), "-f", "rawvideo", "-pix_fmt", "rgb24", "pipe:1")

        /**
         * The ffmpeg command of the keyframe path of [pictures] (-skip_frame nokey): from the start ([t0] null), or with a
         * seek to the picture at the axis time [t0] (-copyts; the select keeps the pictures from its own time stamp, axis +
         * [start]). [count]: at most this many pictures (null: to the end). [hw]: the GPU chain ([HwDecode.chain]), or null
         * for the CPU command; the GPU frames go to the CPU memory before the CPU filters [scale], so the pixels stay those
         * of the CPU command.
         */
        internal fun keysCommand(ffmpeg: String, video: File, t0: Double?, start: Double, count: Int?, scale: String, hw: HwDecode.Chain?): List<String> {
            val head = listOf(ffmpeg, "-v", "error") + (hw?.input ?: emptyList()) + listOf("-skip_frame", "nokey")
            val down = hw?.filters ?: ""
            val body = if (t0 != null) {
                listOf("-copyts", "-noaccurate_seek", "-ss", "%.6f".format(Locale.ROOT, maxOf(0.0, t0 + EPS)), "-i", video.absolutePath, "-an",
                    "-vf", "select=gte(t\\,%.6f),".format(Locale.ROOT, t0 + start - EPS) + down + scale)
            } else {
                listOf("-i", video.absolutePath, "-an", "-vf", down + scale)
            }
            return head + body + listOf("-fps_mode", "passthrough") + (count?.let { listOf("-frames:v", it.toString()) } ?: emptyList()) +
                listOf("-f", "rawvideo", "-pix_fmt", "rgb24", "pipe:1")
        }

        /** The [HwDecode.Source] of each video file (path, length and time of the file). */
        private val sources = ConcurrentHashMap<String, HwDecode.Source>()

        /** The [soundLead] of each video file (path, length and time of the file). */
        private val leads = ConcurrentHashMap<String, Int>()

        /** The ffprobe and ffmpeg processes that run now ([stopAll]). */
        private val live: MutableSet<Process> = ConcurrentHashMap.newKeySet()

        /**
         * Starts [cmd] (the program first) with no error output. A program that cannot start (not there, or blocked by
         * Windows: App Control error 4551) gives a [DetectProblem] ([DetectErrors.TOOL_START]) with the name of the program.
         */
        internal fun launch(cmd: List<String>): Process {
            val p = try {
                ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            } catch (e: IOException) {
                throw DetectProblem(DetectErrors.toolStart(File(cmd[0]).nameWithoutExtension, e), e)
            }
            live.add(p)
            p.onExit().thenRun { live.remove(p) }
            return p
        }

        /** The count of the [stopAll] calls ([unlessStopped]). */
        private val stops = AtomicInteger()

        /**
         * The value of the short read [body]. When [stopAll] ran during the read, the value can be wrong (the process was
         * killed), so this throws InterruptedException: no cache and no saved part of a run gets the value.
         */
        private fun <T> unlessStopped(body: () -> T): T {
            val before = stops.get()
            val value = body()
            if (stops.get() != before) throw InterruptedException("stopped")
            return value
        }

        /**
         * Stops all ffprobe and ffmpeg processes of this class. A stop of the run calls it, so that a read that waits for
         * a program ends at once (the run then sees its stop flag).
         */
        fun stopAll() {
            stops.incrementAndGet()
            live.toList().forEach(::end)
        }

        /** Ends the process [p] and the processes that it started. */
        private fun end(p: Process) {
            runCatching { p.descendants().forEach { it.destroyForcibly() } }
            p.destroyForcibly()
        }

        const val WIDTH = 448
        const val HEIGHT = 252
        /** The width of the lab keyframe files (prep.py). */
        const val LAB_WIDTH = 1920

        /** A half window around a picture time (s) that finds the picture by its time stamp. */
        private const val EPS = 0.0005

        /**
         * The most pictures of one ffmpeg process of [picturesAt]: one pair. A process decodes every keyframe from its
         * first picture to its last, so a block of many pairs 10 s apart decodes all keyframes between them (m1016:
         * 0.64 s for each sampled picture with blocks of 60, against 0.29 s for a read picture).
         */
        private const val BLOCK = 2

        /**
         * The ffmpeg processes of [picturesAt] at the same time ([pairReaders]). Measured (2026-12-27, the dev PC with 16
         * threads, 20 pairs of a 4K60 file of 57 GB, the ffmpeg command alone, the same bytes): 1 process 11.5 s, 2 6.9 s, 4
         * 4.4 s. Each process used about 1 s of CPU time and at most 235 MB. A 10-bit video needs more: 400 MB is a
         * calculated limit.
         */
        private const val MAX_PAIR_READERS = 4
        private const val SMALL_PAIR_READERS = 2
        private const val PAIR_READER_MB = 400

        /** The free memory (MB) that [pairReaders] leaves for the other programs. */
        private const val SPARE_MB = 1_000

        /** For the tests and the lab: the count of the readers of [picturesAt]; null: [pairReaders]. */
        @Volatile
        internal var pairReadersForTest: Int? = null

        /**
         * The blocks that [picturesAt] reads at the same time on a computer with [logical] processors, [totalMb] of memory
         * and [freeMb] of it free now (null: not known). A computer with 4 logical processors or 8 GB gets 2 at most: one
         * process uses little more than one processor, and the models can run on the CPU at the same time. Little free
         * memory gives fewer readers, but always one (the read before 2026-12-27).
         */
        internal fun pairReaders(
            logical: Int = Runtime.getRuntime().availableProcessors(),
            totalMb: Long? = SystemFacts.totalRamMb(),
            freeMb: Long? = SystemFacts.freeRamMb(),
        ): Int {
            val most = if (logical <= 4 || (totalMb ?: 0) < SMALL_RAM_MB) SMALL_PAIR_READERS else MAX_PAIR_READERS
            return if (freeMb == null) most else ((freeMb - SPARE_MB) / PAIR_READER_MB).coerceIn(1L, most.toLong()).toInt()
        }

        /** A computer with less memory (MB) is small for [pairReaders]: 8 GB computers show a little less than 8192. */
        private const val SMALL_RAM_MB = 12_000L

        /** E491: the threads of the PilResize step of [pictures] (the pictures are equal with 1 and 4 threads). */
        const val RESIZE_THREADS = 2

        /** The lab frame: 1920 px wide, the height of "scale=1920:-2" (an even number). */
        fun frameSize(probe: Probe): Pair<Int, Int> {
            val fh = if (probe.width != null && probe.height != null) {
                maxOf(2, Math.round(LAB_WIDTH.toDouble() * probe.height / probe.width / 2).toInt() * 2)
            } else LAB_WIDTH * 9 / 16
            return LAB_WIDTH to fh
        }

        /**
         * The [Probe] of the packet times [all] and the keyframe times [keys] of the file (the discarded packets left
         * out) and the file start [start]: the times minus [start], so that 0 is the zero of the player and of the
         * sound (fault of the released 2.0.0: the keyframe times stayed in the file time, so a start time that is not
         * 0 moved the pictures against the sound). Null when the video gives no picture.
         */
        internal fun timeline(all: DoubleArray, keys: DoubleArray, start: Double, forceFps1: Boolean = false,
            width: Int? = null, height: Int? = null): Probe? {
            if (all.isEmpty()) return null
            val frames = DoubleArray(all.size) { all[it] - start }.apply { sort() }
            val key = DoubleArray(keys.size) { keys[it] - start }.apply { sort() }
            val gaps = DoubleArray(maxOf(0, key.size - 1)) { key[it + 1] - key[it] }.apply { sort() }
            val fps1 = forceFps1 || key.size < 2 || !(gaps[gaps.size / 2] > 0.9 && gaps[gaps.size / 2] < 1.1)
            val times = if (fps1) fps1Times(frames) else key
            if (times.isEmpty()) return null
            return Probe(times, fps1, frames.last().toInt() + 1, frames, width, height)
        }

        /**
         * The first output second of "fps=1:round=down" for the frame times [frames] of the axis: the filter counts its
         * seconds from 0 of the axis (ffmpeg moves the file start to 0) and starts at the second of the first frame. A
         * video that starts after the start of the file (an empty edit) starts at a later second (fault of 2.0.0: the
         * pictures were up to 2 s off).
         */
        internal fun fps1First(frames: DoubleArray): Int = if (frames.isEmpty()) 0 else maxOf(0, floor(frames[0] + 1e-9).toInt())

        /** The times of the pictures of "fps=1:round=down" for the frame times [frames] of the axis ([fps1Time]). */
        internal fun fps1Times(frames: DoubleArray): DoubleArray {
            val grid = fps1First(frames)
            return DoubleArray(maxOf(0, frames.last().toInt() - grid)) { fps1Time(frames, grid + it) }
        }

        /**
         * The silent samples before the sound: from the start of the file [start] to the start of the sound stream
         * [soundStart] (ffprobe stream start_time), at [rate]. 0 when the start is not known or not later.
         */
        internal fun leadSamples(soundStart: Double?, start: Double, rate: Int): Int {
            if (soundStart == null || !soundStart.isFinite()) return 0
            return Math.round((soundStart - start) * rate).coerceIn(0L, 3600L * rate).toInt()
        }

        /**
         * One line "pts_time,flags" of ffprobe: (the time, true for a keyframe), or null. A packet with the discard flag D
         * (before the start of an edit list) gives no picture. A line that does not start with a digit is no packet (as before:
         * also a negative time).
         */
        internal fun packet(ln: String): Pair<Double, Boolean>? {
            if (ln.isEmpty() || !ln[0].isDigit()) return null
            val comma = ln.indexOf(',')
            val t = (if (comma < 0) ln else ln.substring(0, comma)).toDoubleOrNull() ?: return null
            val flags = if (comma < 0) "" else ln.substring(comma + 1)
            return if ('D' in flags) null else t to ('K' in flags)
        }

        /** The select filter of the pictures at the axis [times] in a command with -copyts (file time = axis + [start]). */
        private fun select(times: DoubleArray, start: Double): String =
            times.joinToString("+") { t -> "between(t\\,%.6f\\,%.6f)".format(Locale.ROOT, t + start - EPS, t + start + EPS) }

        /** prep.fps1_time: the time of the picture of output second k of "fps=1:round=down" (the last frame before k + 1 s). */
        internal fun fps1Time(frames: DoubleArray, k: Int): Double {
            var lo = 0
            var hi = frames.size
            val x = k + 1 - 1e-4
            while (lo < hi) {                       // bisect_left
                val mid = (lo + hi) ushr 1
                if (frames[mid] < x) lo = mid + 1 else hi = mid
            }
            val i = lo - 1
            return if (i >= 0) maxOf(k.toDouble(), frames[i]) else k.toDouble()
        }

        /** lab.kf_of_second: for each second s of [seconds], the picture with the time nearest to s + 0.5. */
        internal fun pictureOfSecond(times: DoubleArray, seconds: Int): IntArray {
            val last = times.size - 1
            return IntArray(seconds) { s ->
                val c = s + 0.5
                var lo = 0
                var hi = times.size
                while (lo < hi) {                   // searchsorted (left)
                    val mid = (lo + hi) ushr 1
                    if (times[mid] < c) lo = mid + 1 else hi = mid
                }
                val a = (lo - 1).coerceIn(0, maxOf(last, 0))
                val b = lo.coerceIn(0, maxOf(last, 0))
                if (abs(c - times[a]) <= abs(times[b] - c)) a else b
            }
        }

        /**
         * The most bytes that one read call of a process stream asks for. Measured (the manager, 2026-12-24, Java read of
         * the ffmpeg pipe, 1920x1080 rgb24, same bytes): m1220 with d3d11va, 141 ms for each picture with the full length
         * of a picture in one call, 19 to 23 ms with 64 KB; with no decode, 128 to 152 ms against 6 to 7 ms. The probable
         * cost: the JDK takes a native buffer of the asked length for each read call. The limit changes no byte.
         */
        internal const val READ_LIMIT = 1 shl 16

        /** Fills [buf] from [input], at most [READ_LIMIT] bytes for each read call. False at the end of the stream. */
        internal fun readFully(input: InputStream, buf: ByteArray): Boolean {
            var off = 0
            while (off < buf.size) {
                val n = input.read(buf, off, minOf(buf.size - off, READ_LIMIT))
                if (n < 0) {
                    if (off == 0) return false
                    throw IOException("a picture ends early ($off of ${buf.size} bytes)")
                }
                off += n
            }
            return true
        }
    }
}
