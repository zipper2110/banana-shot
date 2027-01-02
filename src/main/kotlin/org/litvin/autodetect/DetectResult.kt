package org.litvin.autodetect

import com.fasterxml.jackson.annotation.JsonAlias
import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.core.json.JsonReadFeature
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.module.kotlin.KotlinModule
import java.io.File

/**
 * The automatic point detection (docs/auto-analysis/app-integration.md, iteration 1). The detection is the lab
 * script `tools/auto-analysis/detect.py`. The app starts it as an external process and reads its result file.
 */

// A197: the result file of a run (both runners) and the JSON mapper of the detection files.

/**
 * A first-serve fault candidate before a rally: the time of the serve in the video, in seconds. [chain] has the shots
 * of the candidate (the serve and its end). It has no decision. Null in a result of an older detection.
 */
data class DetectedFault(val t: Double = 0.0, val kind: String? = null, val speed: Double? = null, val chain: ShotChain? = null)

/**
 * One detected rally of `result.json`. The times are seconds of the video.
 * - [kind]: "rally" from the rally model, or "short" for a short point from a serve event.
 * - [winner], [server]: "P1", "P2", or null. Player 1 is the player at the near end in the first rally.
 * - [confidence]: the probability of [winner], 0.5 to 1.
 * - [p1Near]: true when player 1 of the detection is at the near end in this rally. Null when the run had no ball stage.
 * - [view]: a picture of the rally that shows the two players, for the player question. Null when the pose stage
 *   found no such picture.
 */
data class DetectedRally(
    val start: Double = 0.0,
    val end: Double = 0.0,
    /**
     * Step 4 of the advanced detection plan (auto-detect): the id of a possible point in [DetectResult.possible], the id
     * of the review ("cand:deep:<toss ms>", [DeepFinds.DEEP_ID]). Null for a clip.
     */
    val id: String? = null,
    val kind: String = "rally",
    val prob: Double? = null,
    @get:JsonProperty("pNotPoint") @param:JsonAlias("pnotPoint")
    val pNotPoint: Double? = null,
    val winner: String? = null,
    val confidence: Double? = null,
    val server: String? = null,
    val serveSpeedKmh: Double? = null,
    val fault: DetectedFault? = null,
    val shots: Int? = null,
    val p1Near: Boolean? = null,
    val view: RallyView? = null,
    /**
     * The probability that the player at the near end wins. [pBall]: the evidence of the rally (the ball rule, the
     * shot chain, the net). [pNearWins]: the winner that the result uses; it is [pBall], or the posterior of the score
     * decoder in a result of the lab setting CHAIN_DECODER=1 or of a run before E142.
     * The JSON names are "pBall" and "pNearWins" also when the app writes the row: else Jackson writes "pball" and
     * "pnearWins" (a small letter, then a capital) and reads them back as null. The other names are read too.
     */
    @get:JsonProperty("pBall") @param:JsonAlias("pball")
    val pBall: Double? = null,
    @get:JsonProperty("pNearWins") @param:JsonAlias("pnearWins")
    val pNearWins: Double? = null,
    /** True when the server is at the near end. Null when the detection does not know the server. */
    val serverNear: Boolean? = null,
    /** True when the detection saw other shirt colors at the near end than in the rally before. */
    val endChangeBefore: Boolean? = null,
    val lastShot: LastShot? = null,
    /** The ball into the net that ends the rally, when the detection saw one. The shot chain uses the net events. */
    val netHit: NetHit? = null,
    /** The shots of the rally and the winner evidence from them (shot_chain.py). [pBall] starts from this evidence. */
    val chain: ShotChain? = null,
    /**
     * The confidence level of the rally, 0 to 3 (confidence.py, A67), and [confident]: the level is the top level.
     * Null in a result of a run before A67 or with CHAIN_CONFIDENT off.
     */
    val confidentLevel: Int? = null,
    val confident: Boolean? = null,
    /** The serve side that the detection saw: "deuce", "ad", or null when it is not known (A86, chain.serve_side_name). */
    val serveSide: String? = null,
    /** A197 item 32 (the Rough runner): true when [serverNear] and [serveSide] are both known and agree. */
    val serveSure: Boolean? = null,
    /**
     * A115: the index of the look of the players in [DetectResult.looks] (a new look after a clothes change). Null in a
     * result with no looks: then all rallies have one look.
     */
    val look: Int? = null,
)

/**
 * The shot chain of a rally. [case] names the rule that decides, [nearWins] is its decision (null: no decision),
 * [p] is the measured share of right decisions of that rule. [doubt] is the reason why the detection is not sure of
 * the winner (A101, chain.doubt; the rally then has confidence level 0): "a" = the ball is not tracked after the
 * bounce of the last shot, "b" = the rally goes on after the bounce of a serve that is in, "c" = the bounce was not seen
 * and the fit of the flight lands near a line (A104, case "pred_line"). Null: no such reason. [last] is the index in
 * [shots] of the shot that decides (null: none); the shots after it are ball handling that the rules do not use.
 */
data class ShotChain(
    val case: String? = null,
    val nearWins: Boolean? = null,
    val p: Double? = null,
    val shots: List<ChainShot> = emptyList(),
    val doubt: String? = null,
    val last: Int? = null,
) {
    /**
     * The shots of the point from the serve: the length that the statistics use (DetectedStats.pointLengths, from the
     * same chain shots). Null when the chain has no serve. [DetectedRally.shots] is not this count: it counts all usable
     * flights of the clip, also the ball before the serve and after the point.
     */
    fun pointShots(): Int? = shots.indexOfLast { it.serve != null }.takeIf { it >= 0 }?.let { shots.size - it }
}

/**
 * One shot: [t] is the start in s, [near] is true when the player at the near end hit it. [how] says how the hitter
 * is known: "first", "hit" (the hit was seen), "back" (the ball came back), "gap" (the return was not seen), "net".
 * [end] is "in", "out", "own" (a bounce on the side of the hitter), "net" or "none" (not seen). [court] is the
 * place of the bounce in m, [margin] its distance to the lines in m (negative: out).
 */
data class ChainShot(
    val t: Double = 0.0,
    val near: Boolean? = null,
    val how: String? = null,
    val end: String? = null,
    val kmh: Double? = null,
    val court: List<Double>? = null,
    val margin: Double? = null,
    /**
     * The time of the last ball sample of the shot, in s. The JSON name is "tLast" when the app writes the shot too: else
     * Jackson writes "tlast" (the name of the getter getTLast). A file with the old name "tlast" stays readable.
     */
    @get:JsonProperty("tLast") @param:JsonAlias("tlast")
    val tLast: Double? = null,
    /** The time of the end of the shot (the bounce or the net touch), in s. Null: the end was not seen. JSON "tEnd", as [tLast]. */
    @get:JsonProperty("tEnd") @param:JsonAlias("tend")
    val tEnd: Double? = null,
    /** Only for the shot that the chain takes as the serve (shot_chain.py "serve"): the serve side, -1 or 1. */
    val serve: ChainServe? = null,
    /** Only when the end was not seen ([end] is "none"): the end that the fit of the last flight gives. */
    val predicted: PredictedEnd? = null,
    /**
     * A174 (the user, 2026-12-11): the end was out ([end] "out"), but the players played on (the other player hit the
     * ball back). The detection sets it (S3, A173). [margin] stays the real distance to the line.
     */
    val playedOn: Boolean? = null,
    /** The out margin of the half of the bounce in m (S3, one shared constant): this far out or more is a sure out. */
    val outMargin: Double? = null,
    /** The measuring error of a line call on the half of the bounce in m (E378): nearer the line is too close to call. */
    val callError: Double? = null,
)

/** The serve part of a [ChainShot]. The app reads only the side; the other values stay in the lab. */
data class ChainServe(val side: Int? = null)

/**
 * The end of a shot that was not seen: the landing of the fit of its flight. [t] is the landing time in s, [end] is
 * "in", "out", "line" (too near to a line for a decision) or "own", [court] the place in m, [margin] the distance to the lines in m (negative: out), and [sigma]
 * the 1-sigma error of the place in m.
 */
data class PredictedEnd(
    val t: Double = 0.0,
    val end: String? = null,
    val court: List<Double>? = null,
    val margin: Double? = null,
    val sigma: Double? = null,
)

/**
 * The last shot of a rally, the input of the ball rule for the winner.
 * - [nearWins]: what the ball rule says. Null: no decision.
 * - [case]: the case of the rule: "net", "in", "out", with "_early" (the shot is more than 4 s before the end of the
 *   rally) or "_seen" (the bounce was seen).
 * - [t]: the video time of the start of the shot, in seconds. [tRel] is that time minus the end of the rally.
 * - [toFar]: true when the ball goes to the far end, so the player at the near end hit it.
 * - [speed]: km/h. [src]: 0 no bounce, 1 the bounce comes from the flight, 2 the bounce was seen.
 * - [margin]: the distance of the bounce to the lines in m. More than 0 is inside the court.
 * - [netZ]: the height of the ball over the net line, in m.
 */
/**
 * A ball into the net that ends the rally: [t] is the time of the touch in s, [hitterNear] is true when the player
 * at the near end hit the ball, [conf] is the confidence of the touch and [dirConf] that of the hitter (0 to 1).
 * [serve] is true when the ball was a serve.
 */
data class NetHit(
    val t: Double = 0.0,
    val hitterNear: Boolean = false,
    val conf: Double? = null,
    val dirConf: Double? = null,
    val serve: Boolean = false,
)

data class LastShot(
    val nearWins: Boolean? = null,
    val case: String? = null,
    val t: Double? = null,
    @get:JsonProperty("tRel") @param:JsonAlias("trel")
    val tRel: Double? = null,
    val toFar: Boolean = false,
    val speed: Double? = null,
    val src: Int = 0,
    val margin: Double? = null,
    val netZ: Double? = null,
)

/**
 * A picture of a rally with the two players. [second] is the second of the video. [picture] is the number k of the
 * picture file `kf/<k+1>.jpg` of the work files (about one picture for each second, but k is not the second: some
 * videos drift by many seconds). Old result files have no [picture]; their [second] is the picture number.
 * [near] and [far] are the boxes of the player at the near end and at the far end: x1, y1, x2, y2 in px of that picture.
 */
data class RallyView(
    val second: Int = 0,
    val picture: Int? = null,
    val near: List<Double> = emptyList(),
    val far: List<Double> = emptyList(),
) {
    /** The number of the picture file that the boxes belong to. */
    fun pictureIndex(): Int = picture ?: second
}

/**
 * A115: one look of the players: the rallies from [start] to [end] (s of the video) where the players wear the same
 * clothes. A clothes change starts a new look (the identity breaks of CHAIN_ID_BREAK, A106), and the color of the
 * shirts does not link the players of two looks, so the import asks the user who is who in each look. [view] is the
 * picture of the rally for the question of the look (as [DetectImportLab.questionRally]), or null.
 */
data class LookSegment(
    val start: Double = 0.0,
    val end: Double = 0.0,
    val view: RallyView? = null,
)

/** The result file of a run. [stageSeconds] has the run time of each stage. */
/** A197 item 29: one file of a run of several files ([DetectResult.parts]). */
data class ResultPart(val path: String = "", val offsetMs: Long = 0L, val durationMs: Long = 0L, val videoId: String? = null)

data class DetectResult(
    val version: Int = 1,
    val video: String = "",
    /** The identity of the video ([VideoIdentity.of]), or null in old result files. */
    val videoId: String? = null,
    /** The work folder of the run (the pictures of the review), or null in old result files. */
    val work: String? = null,
    val videoSeconds: Int = 0,
    val rallyModel: String? = null,
    val settings: Map<String, Any?> = emptyMap(),
    val stageSeconds: Map<String, Double> = emptyMap(),
    /**
     * The time of the run that made this file, in seconds, or null in old result files. An Advanced result has only the
     * time of the lab script; [ResultRunTime] adds the Basic part.
     */
    val thisRunSeconds: Double? = null,
    val created: String? = null,
    /**
     * What the run could not do, for example "the court model is not plausible": each fallback of the run (G13).
     * English texts of the lab script.
     */
    val warnings: List<String> = emptyList(),
    /** True when the run failed after the rally stage: the rallies that were ready, see [warnings] (G13). */
    val partial: Boolean = false,
    /**
     * A81: the match range of the run, [start s, end s] in whole seconds of the video, or null when the run detected
     * the full video (also old result files). The run found no rally outside it.
     */
    val range: List<Double>? = null,
    val rallies: List<DetectedRally> = emptyList(),
    /**
     * Step 4 of the advanced detection plan (auto-detect, way B): the possible points of the Basic run with the values of
     * the Advanced run (winner, shots, speeds, faults, near player), with their [DetectedRally.id]. Empty in a Basic result.
     */
    @field:JsonInclude(JsonInclude.Include.NON_EMPTY)
    val possible: List<DetectedRally> = emptyList(),
    /** Step 4: what an Advanced run read from the Basic result (the setting `rows`), or null in another result. */
    val rowsFrom: Map<String, Any?>? = null,
    /**
     * A115: the looks of the players, in time order (the index is [DetectedRally.look]). Empty in old result files
     * and in a run with one look of the players: then the import asks the player question once.
     */
    val looks: List<LookSegment> = emptyList(),
    /**
     * A197 item 29: the files of a run of a match of several files, in play order, with their places on the project
     * timeline. Empty for one file. The rows of [rallies] are in timeline seconds.
     */
    val parts: List<ResultPart> = emptyList(),
    /**
     * A197 item 31: the rally probability of each second of the Rough run (the label mode of the review shows its weak
     * places as "maybe" rows). Null in a result of before, or of another engine.
     */
    val curve: ResultCurve? = null,
    /**
     * A197 item 32: the rows that a rule of the run removed from [rallies], for example the same-side fault rule (the
     * next row has the same server end and serve side, so this row was a fault serve). The import records them as
     * declined clips that the user can bring back.
     */
    val removedRows: List<RemovedRow> = emptyList(),
    /**
     * The user (2026-12-14, "Singles or doubles (user)"): the match format of the run. The runner writes it; the Result
     * step shows [ResultFormat.seen] and a warning when it is not the format that the user chose. Null in a result of
     * before.
     */
    val format: ResultFormat? = null,
    /** B-83: the record of the deep search ([DeepSearchRecord]), or null: the setting was off, or a result of before. */
    val deepSearch: DeepSearchRecord? = null,
) {
    /** The match range of the run in ms, or null for the full video. The import skips the rallies outside it. */
    fun rangeMs(): LongRange? = range?.takeIf { it.size == 2 }?.let { (it[0] * 1000).toLong()..(it[1] * 1000).toLong() }

    companion object {
        /**
         * The newest version of `result.json` that the app reads (G14). Version 2 (2026-11-26): the times are seconds of
         * the video (G2), and the file has [videoId] and [work].
         */
        const val CONTRACT_VERSION = 2

        fun read(file: File): DetectResult = DetectJson.mapper.readValue(file, DetectResult::class.java)
    }
}

internal object DetectJson {
    val mapper: ObjectMapper = ObjectMapper()
        .registerModule(KotlinModule.Builder().build())
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
        // Python writes NaN for a value that it does not have. The readers ignore such a value.
        .configure(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS.mappedFeature(), true)
        .setSerializationInclusion(JsonInclude.Include.NON_NULL)
        .enable(SerializationFeature.INDENT_OUTPUT)
}

/**
 * A197 item 31: the rally probability curve of a Rough run, one list for each video file. [stepS]: the seconds of one
 * value. The value i of a part is for the time [CurvePart.offsetMs] + i x [stepS] on the timeline; null is a second
 * with no value.
 */
data class ResultCurve(val stepS: Double = 1.0, val parts: List<CurvePart> = emptyList())

data class CurvePart(val offsetMs: Long = 0L, val prob: List<Double?> = emptyList())

/**
 * A197 item 32: a row that a rule of the run removed ([DetectResult.removedRows]). The times are seconds of the
 * timeline. [reason]: [REASON_FAULT] for the same-side fault rule. [next]: the index in [DetectResult.rallies] of the
 * row after it, or null.
 */
data class RemovedRow(
    val start: Double = 0.0,
    val end: Double = 0.0,
    val prob: Double? = null,
    val reason: String? = null,
    val next: Int? = null,
) {
    companion object {
        const val REASON_FAULT = "fault"
    }
}

/**
 * The match format of a run (result.json "format"): [chosen] is the format of the run settings (the choice of the
 * user), [seen] the format that the video looks like (null: not known, for example with too few checked rows), [share]
 * the share of the checked rows that looked like doubles, and [rows] the number of rows that the runner checked. The
 * detection never changes the choice of the user.
 */
data class ResultFormat(
    val chosen: String? = null,
    val seen: String? = null,
    val share: Double? = null,
    val rows: Int? = null,
) {
    /** True when the video looks like the other format than the one that the user chose. */
    @get:com.fasterxml.jackson.annotation.JsonIgnore
    val mismatch: Boolean get() = seen != null && chosen != null && seen != chosen
}
