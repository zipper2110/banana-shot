package org.litvin.autodetect

import java.io.File
import kotlin.math.roundToLong

/**
 * A197: the lab parts of the import ([DetectImport]): the player questions of the players and score step, the near
 * players and the warnings of the imports, and the overlay of the review. The release has none of them.
 */
object DetectImportLab {
    /**
     * The rally for the player question: the first rally inside [rangeMs] for which the detection knows the end of
     * its player 1 and has a picture with the two players. With no such picture in the result, it is the first rally
     * for which the detection knows the end. Null when the result has no winners, so the import needs no question.
     */
    fun questionRally(result: DetectResult, rangeMs: LongRange?): DetectedRally? {
        val known = DetectImport.importRallies(result).sortedBy { it.start }.filter { rally ->
            rally.p1Near != null && rally.kind == "rally" && (
                rangeMs == null ||
                    ((rally.start * 1000).roundToLong() >= rangeMs.first && (rally.end * 1000).roundToLong() <= rangeMs.last)
                )
        }
        return known.firstOrNull { it.view?.near?.size == 4 } ?: known.firstOrNull()
    }

    /**
     * A115: the player questions of [result]: one for each look of the players ([DetectResult.looks]), as pairs of the
     * look index and its question rally ([questionRally] among the rallies of that look). A result with fewer than two
     * looks gives one question with the look index null, as before A115. A look with no rally for a question is left
     * out: its rallies use the answer of the first question ([swappedOf]).
     */
    fun questionRallies(result: DetectResult, rangeMs: LongRange?): List<Pair<Int?, DetectedRally>> {
        if (result.looks.size < 2) return listOfNotNull(questionRally(result, rangeMs)?.let { null to it })
        return result.looks.indices.mapNotNull { look ->
            questionRally(result.copy(rallies = result.rallies.filter { it.look == look }), rangeMs)?.let { look to it }
        }
    }

    /**
     * The user (2026-12-11, place 2 of "Player 1 = near end"): true when the result has winners or servers but no
     * rally for a question with a picture ([questionRallies] is empty). The wizard then asks a plain question with no
     * picture: who is at the near end at the start of the match. Nothing is assumed without an answer.
     */
    fun needsPlainQuestion(result: DetectResult, rangeMs: LongRange?): Boolean =
        questionRallies(result, rangeMs).isEmpty() && DetectImport.importRallies(result).any { it.winner != null || it.server != null }

    /**
     * The answer of the plain question: [nearPlayer] (1 or 2) is the player of the project at the near end at the
     * start of the match. Player 1 of the detection is the player at the near end in the first rally, so the swap is
     * true when the project player at the near end is player 2.
     */
    fun plainSwapped(nearPlayer: Int): Boolean = nearPlayer == 2

    /**
     * The swaps of the looks from the answers of the player questions: [answers] has the look index (or null) and
     * [isSwapped] for each question. Null when no answer is for a look (one look). A look with no answer takes the swap
     * of the first answer.
     */
    fun lookSwaps(lookCount: Int, answers: List<Pair<Int?, Boolean>>): List<Boolean>? {
        val byLook = answers.mapNotNull { (look, swap) -> look?.let { it to swap } }.toMap()
        if (byLook.isEmpty()) return null
        val first = answers.first().second
        return List(lookCount) { byLook[it] ?: first }
    }

    /**
     * True when player 1 of the detection is player 2 of the project. [nearPlayer] (1 or 2) is the player of the
     * project at the near end in [rally].
     */
    fun isSwapped(rally: DetectedRally, nearPlayer: Int): Boolean = (rally.p1Near == true) != (nearPlayer == 1)

    /**
     * The player at the near end for each clip of the imports of the project, from the import records and their
     * result files. It is for the clips of an import before the mark had this value. It does not know a later
     * "Swap players".
     */
    fun nearPlayersOfRecords(projectDir: File): Map<String, Int> {
        val folder = File(projectDir, DetectImport.FOLDER)
        val records = folder.listFiles { f -> f.isFile && f.name.startsWith("import-") && f.name.endsWith(".json") } ?: return emptyMap()
        val near = HashMap<String, Int>()
        records.sortedBy { it.name }.forEach { file ->
            runCatching {
                val record = DetectJson.mapper.readValue(file, ImportRecord::class.java)
                val rallies = DetectImport.importRallies(DetectResult.read(File(folder, record.resultFile)))
                record.rows.forEach { row ->
                    val id = row.pointId ?: return@forEach
                    rallies.getOrNull(row.rally)?.let { DetectImport.nearPlayer(it, record.swappedOf(it)) }?.let { player ->
                        near[id] = player
                        row.faultPointId?.let { near[it] = player }    // the fault clip has the ends of its rally
                    }
                }
            }
        }
        return near
    }

    /**
     * The warnings of the result of the newest import of the project, for example "no court found". Empty when the
     * project has no import or the files do not open.
     */
    fun latestImportWarnings(projectDir: File): List<String> {
        val folder = File(projectDir, DetectImport.FOLDER)
        val newest = folder.listFiles { f -> f.isFile && f.name.startsWith("import-") && f.name.endsWith(".json") }
            ?.maxByOrNull { it.name } ?: return emptyList()
        return runCatching {
            val record = DetectJson.mapper.readValue(newest, ImportRecord::class.java)
            DetectResult.read(File(folder, record.resultFile)).warnings
        }.getOrDefault(emptyList())
    }

    /**
     * The overlay data of the result of the newest import of the project (G12: the overlay belongs to its result), or
     * of the newest result when the project has no import. Null when that run wrote no overlay: an overlay of another
     * run does not match the clips.
     */
    fun overlayOfResult(projectDir: File): File? = resultOfProject(projectDir)?.let(::overlayOf)

    /**
     * The overlay of the review (A61): [file] is the overlay data of [overlayOfResult]. When it is null, [missing] says
     * why, for the user: the run of the result wrote no overlay data, for example because it found no tennis court
     * (detect.py writes the overlay only after the ball stage). Null when the project has no detection result.
     */
    data class OverlayInfo(val file: File?, val missing: String?)

    fun overlayInfo(projectDir: File): OverlayInfo? {
        val result = resultOfProject(projectDir) ?: return null
        overlayOf(result)?.let { return OverlayInfo(it, null) }
        val read = runCatching { DetectResult.read(result) }.getOrNull()
        val run = read?.created?.take(10)?.let { "The detection run of $it" } ?: "The detection run"
        val why = if (read?.warnings.orEmpty().any { it.startsWith("No tennis court found") }) {
            "found no tennis court, so it wrote no overlay data"
        } else {
            "wrote no overlay data (a run with no ball stage, or a run of an older version)"
        }
        return OverlayInfo(null, "No overlay: $run $why. A new run can have it.")
    }

    /** The result of the newest import of the project, or the newest result when the project has no import. */
    private fun resultOfProject(projectDir: File): File? {
        val folder = File(projectDir, DetectImport.FOLDER)
        val record = folder.listFiles { f -> f.isFile && f.name.startsWith("import-") && f.name.endsWith(".json") }
            ?.maxByOrNull { it.name }
            ?.let { runCatching { DetectJson.mapper.readValue(it, ImportRecord::class.java) }.getOrNull() }
        val name = record?.resultFile ?: DetectImport.latestResult(projectDir)?.name ?: return null
        return File(folder, name)
    }

    /** The overlay file that the run of [resultFile] wrote (the same time stamp), or null. */
    fun overlayOf(resultFile: File): File? =
        File(resultFile.parentFile, resultFile.name.replaceFirst("result-", "overlay-")).takeIf { it.isFile && it != resultFile }
}
