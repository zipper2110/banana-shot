package org.litvin.autodetect

import org.litvin.ApplicationLayout
import org.litvin.JsonFileIO
import org.litvin.points.PointV1
import java.io.File
import java.time.LocalDateTime

/**
 * A197 item 31: the hidden label mode of the release review. The user checks a detection fully, so that the project
 * can become labels of the lab (S3: review_to_gt.py). Normal users never see it.
 *
 * The switch: the system property `bananashot.labelMode=true`, or the file `label-mode.on` in the app data folder.
 */
object LabelMode {
    const val PROPERTY = "bananashot.labelMode"
    const val MARKER_FILE = "label-mode.on"

    fun isOn(): Boolean = isOn(System.getProperty(PROPERTY), runCatching { ApplicationLayout.current().appDataDirectory }.getOrNull())

    internal fun isOn(property: String?, appDataDir: File?): Boolean =
        property?.trim().equals("true", ignoreCase = true) || appDataDir?.let { File(it, MARKER_FILE).isFile } == true
}

/**
 * A place of the video that the user must check in label mode: a long gap between the automatic points, the start or
 * the end of the video, or a weak place of the rally curve ("maybe"). [key] stays the same while the place stays.
 */
data class LabelItem(
    val key: String = "",
    val kind: String = "",
    val startMs: Long = 0L,
    val endMs: Long = 0L,
    val state: String = STATE_OPEN,
    /** The points that the user added from this row. */
    val pointIds: List<String> = emptyList(),
    /** The local time of the last change of [state], or null for a row that is still as found. */
    val changed: String? = null,
) {
    companion object {
        const val KIND_LONG = "long"
        const val KIND_START = "start"
        const val KIND_END = "end"
        const val KIND_WEAK = "weak"
        const val STATE_OPEN = "open"
        const val STATE_CLOSED = "closed"
        const val STATE_ADDED = "added"
    }
}

/** `autodetect/gaps.json`: the rows of label mode with their states, and the review time. */
data class LabelFile(
    val version: Int = 1,
    val rule: String = LabelRecord.RULE,
    val items: List<LabelItem> = emptyList(),
    /** True when no automatic point is unchecked and no current row is open. */
    val complete: Boolean = false,
    /** The local time when the review became complete, or null. */
    val completed: String? = null,
    /** The active review time: the pauses between two user actions count up to [LabelRecord.IDLE_CAP_MS] each. */
    val activeMs: Long = 0L,
    /** The local time of the first open in label mode. */
    val firstOpened: String? = null,
)

/** The rules and the file of label mode (S3 design, D:\bananashot-lab\ws\s3\a_bias\design.md). */
object LabelRecord {
    /** A gap is long when it is more than [FACTOR] x the median gap of the whole match and more than [MIN_LONG_MS]. */
    const val FACTOR = 1.5
    const val MIN_LONG_MS = 20_000L

    /** A start or end row needs this much time before the first or after the last automatic point. */
    const val MIN_END_MS = 1_000L

    /** A weak place starts at a second with this probability or more, and goes on while it is [WEAK_LOW] or more. */
    const val WEAK_HIGH = 0.15
    const val WEAK_LOW = 0.10
    const val WEAK_MIN_MS = 1_000L

    const val RULE = "median1.5x>20s+ends;weak0.15/0.10>=1s"

    /** A pause between two user actions counts up to this much review time. */
    const val IDLE_CAP_MS = 120_000L

    private const val FILE = "gaps.json"

    fun file(projectDir: File) = File(File(projectDir, DetectImport.FOLDER), FILE)

    fun read(projectDir: File): LabelFile? {
        val file = file(projectDir)
        if (!file.isFile) return null
        return runCatching { DetectJson.mapper.readValue(file, LabelFile::class.java) }.getOrNull()
    }

    fun write(projectDir: File, data: LabelFile) {
        val file = file(projectDir).apply { parentFile.mkdirs() }
        JsonFileIO.writeAtomically(DetectJson.mapper, file.absolutePath, data)
    }

    fun now(): String = LocalDateTime.now().withNano(0).toString()

    /**
     * The rows of [points] (all points of the project, in any order): the long gaps between the automatic points (the
     * points that the user added do not split a gap), the start and the end of the video ([videoMs], 0 when not known
     * yet), and the weak places of [curve] that touch no point. All rows are open; [merge] gives them the saved states.
     * A197 F5: with the match range [rangeMs], the video outside it is not part of the match: the start row starts at
     * the range start, the end row ends at the range end, and the weak places are cut to the range (none outside it).
     */
    fun rows(points: List<PointV1>, videoMs: Long, curve: ResultCurve?, rangeMs: LongRange? = null): List<LabelItem> {
        val from = rangeMs?.first?.coerceAtLeast(0L) ?: 0L
        val to = rangeMs?.last?.let { if (videoMs > 0) minOf(it, videoMs) else it } ?: videoMs
        val auto = points.filter { it.auto != null && (rangeMs == null || (it.endMs > from && it.startMs < to)) }.sortedBy { it.startMs }
        val result = ArrayList<LabelItem>()
        if (auto.isEmpty()) {
            if (to > from) result += LabelItem("${LabelItem.KIND_START}:|", LabelItem.KIND_START, from, to)
        } else {
            val first = auto.first()
            if (first.startMs - from >= MIN_END_MS) result += LabelItem("${LabelItem.KIND_START}:|${first.id}", LabelItem.KIND_START, from, first.startMs.toLong())
            val gaps = auto.zipWithNext { a, b -> (b.startMs - a.endMs).toLong().coerceAtLeast(0) }
            val median = median(gaps)
            auto.zipWithNext().forEachIndexed { index, (a, b) ->
                val gap = gaps[index]
                if (median != null && gap > FACTOR * median && gap > MIN_LONG_MS) {
                    result += LabelItem("${LabelItem.KIND_LONG}:${a.id}|${b.id}", LabelItem.KIND_LONG, a.endMs.toLong(), b.startMs.toLong())
                }
            }
            val last = auto.last()
            if (to - last.endMs >= MIN_END_MS) result += LabelItem("${LabelItem.KIND_END}:${last.id}|", LabelItem.KIND_END, last.endMs.toLong(), to)
        }
        result += if (rangeMs == null) weak(points, curve) else weak(points, curve).mapNotNull { item ->
            val start = maxOf(item.startMs, from)
            val end = minOf(item.endMs, to)
            item.takeIf { end - start >= WEAK_MIN_MS }?.copy(startMs = start, endMs = end)
        }
        return result.sortedWith(compareBy({ it.startMs }, { it.endMs }))
    }

    /** The weak places of [curve] that touch no point of [points]. */
    fun weak(points: List<PointV1>, curve: ResultCurve?): List<LabelItem> {
        curve ?: return emptyList()
        val stepMs = (curve.stepS * 1000).toLong().coerceAtLeast(1)
        val result = ArrayList<LabelItem>()
        curve.parts.forEach { part ->
            var i = 0
            val prob = part.prob
            while (i < prob.size) {
                if ((prob[i] ?: 0.0) < WEAK_HIGH) {
                    i++
                    continue
                }
                var start = i
                while (start > 0 && (prob[start - 1] ?: 0.0) >= WEAK_LOW) start--
                var end = i + 1
                while (end < prob.size && (prob[end] ?: 0.0) >= WEAK_LOW) end++
                val startMs = part.offsetMs + start * stepMs
                val endMs = part.offsetMs + end * stepMs
                val touched = points.any { it.startMs < endMs && startMs < it.endMs }
                if (endMs - startMs >= WEAK_MIN_MS && !touched) {
                    result += LabelItem("${LabelItem.KIND_WEAK}:${startMs / 1000}", LabelItem.KIND_WEAK, startMs, endMs)
                }
                i = end
            }
        }
        return result
    }

    /**
     * The saved file [saved] with the current [rows]: a row keeps its saved state; a new row is open; a saved item that
     * is no longer a row stays in the file. [complete]: no automatic point is unchecked. Returns the file to write and
     * the current rows with their states.
     */
    fun merge(saved: LabelFile, rows: List<LabelItem>, allChecked: Boolean): Pair<LabelFile, List<LabelItem>> {
        val old = saved.items.associateBy { it.key }
        val current = rows.map { row -> old[row.key]?.let { row.copy(state = it.state, pointIds = it.pointIds, changed = it.changed) } ?: row }
        val keys = current.map { it.key }.toSet()
        val items = (current + saved.items.filter { it.key !in keys }).sortedWith(compareBy({ it.startMs }, { it.endMs }, { it.key }))
        val complete = allChecked && current.none { it.state == LabelItem.STATE_OPEN }
        val completed = if (complete) saved.completed ?: now() else null
        return saved.copy(rule = RULE, items = items, complete = complete, completed = completed) to current
    }

    /** Sets the state of the item [key] of [saved]. */
    fun setState(saved: LabelFile, key: String, state: String, pointIds: List<String>): LabelFile =
        saved.copy(items = saved.items.map { if (it.key == key) it.copy(state = state, pointIds = pointIds, changed = now()) else it })

    /** The curve of the newest import of the project in [projectDir], or null. */
    fun curve(projectDir: File): ResultCurve? = runCatching {
        val folder = File(projectDir, DetectImport.FOLDER)
        val record = folder.listFiles { f -> f.isFile && f.name.startsWith("import-") && f.name.endsWith(".json") }
            ?.maxByOrNull { it.name } ?: return null
        val import = DetectJson.mapper.readValue(record, ImportRecord::class.java)
        DetectResult.read(File(folder, import.resultFile)).curve
    }.getOrNull()

    private fun median(values: List<Long>): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle].toDouble() else (sorted[middle - 1] + sorted[middle]) / 2.0
    }
}
