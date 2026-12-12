package org.litvin.autodetect

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.core.json.JsonReadFeature
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.module.kotlin.KotlinModule
import org.litvin.JsonFileIO
import java.io.File

/**
 * The automatic point detection (docs/auto-analysis/app-integration.md, iteration 1). The detection is the lab
 * script `tools/auto-analysis/detect.py`. The app starts it as an external process and reads its result file.
 */

/**
 * Where the lab is on this PC. The file `autodetect.json` in the app data folder gives it. The app shows the detection
 * only when this file is there and is correct.
 * - [python]: the Python of the lab venv.
 * - [script]: the path of `detect.py`.
 * - [workRoot]: the folder for the work files of the runs. They are large (the keyframes of a match are some GB).
 * - [environment]: more environment variables for the process, for example `HF_HOME`.
 * - [labTools] (A194, the user, 2026-12-12): the lab switch. True (the default): the wizard and the review show the
 *   levels, Precise, the players and score step, the identify step, the Expert tab and the other lab tools. False: the
 *   view of the first release ([DetectLab.roughOnly]): Basic Rough only (the rally boundaries, no winners). A lab PC
 *   sets `"labTools": false` in the file to see the release view.
 */
data class DetectLab(
    val python: String = "",
    val script: String = "",
    val workRoot: String = "",
    val environment: Map<String, String> = emptyMap(),
    val labTools: Boolean = true,
) {
    /** A194: true for the view of the first release (Basic Rough only); see [labTools]. */
    @get:com.fasterxml.jackson.annotation.JsonIgnore
    val roughOnly: Boolean get() = !labTools

    companion object {
        const val FILE_NAME = "autodetect.json"

        /** The lab of [appDataRoot], or null when the file is not there, does not parse, or names a missing file. */
        fun load(appDataRoot: File): DetectLab? {
            val file = File(appDataRoot, FILE_NAME)
            if (!file.isFile) return null
            val lab = runCatching { DetectJson.mapper.readValue(file, DetectLab::class.java) }.getOrNull() ?: return null
            return lab.takeIf { File(it.python).isFile && File(it.script).isFile && it.workRoot.isNotBlank() }
        }
    }
}

/**
 * The settings of a detection run and of the import of its result.
 *
 * A149 (the user, 2026-12-09, gap-program.md "M2 UX, the user's wizard feedback" (5)): the wizard sets only
 * [ballPass], [padBeforeMs] and [padAfterMs]. The run uses the fixed values [RUN_THRESHOLD] and [RUN_SHORT_POINTS],
 * the import the fixed winner limit [MIN_WINNER_PERCENT], and the basic (simple) scoring mode has no serve fault clips.
 * A settings file of before can have the keys "threshold", "shortPoints", "minWinnerPercent", "basicFaults",
 * "trimOnly" and "addFaults": the load ignores them.
 *
 * - [level] (A159, the user, 2026-12-10): what the run detects ([DetectLevel]). Null in a settings file of before:
 *   then [ballPass] gives the level ([effectiveLevel]).
 * - [mode] (the user, 2026-12-10, gap-program.md "Basic has 2 modes", "Mode names"): how the rallies are found
 *   ([DetectMode]). Only Basic has a choice; Medium and Advanced are always [DetectMode.PRECISE] ([effectiveMode]).
 * - [ballPass]: false skips the ball stage, the slow one. Then the result has only the boundaries of the rallies.
 *   [normalized] sets it from the mode: only [DetectMode.ROUGH] has no ball stage.
 * - [padBeforeMs], [padAfterMs]: the time that the import adds before the start and after the end of a detected
 *   rally. The rally model learned the boundaries from marked projects, so 0 gives clips like those marks.
 * - [addWinners]: the import gives a point the detected winner.
 * - [advancedFaults]: the import adds a serve fault clip for a first-serve fault candidate in the advanced scoring
 *   mode (A84, the user, 2026-12-08). On by default; the wizard has no switch (A149).
 */
data class DetectSettings(
    val ballPass: Boolean = true,
    val padBeforeMs: Int = 0,
    val padAfterMs: Int = 0,
    val addWinners: Boolean = true,
    val advancedFaults: Boolean = true,
    val level: DetectLevel? = null,
    val mode: DetectMode? = null,
) {
    /** The level of the run: [level], or for a settings file of before the level of [ballPass]. */
    @get:com.fasterxml.jackson.annotation.JsonIgnore
    val effectiveLevel: DetectLevel get() = level ?: if (ballPass) DetectLevel.MEDIUM else DetectLevel.BASIC

    /** The mode of the run: [DetectMode.PRECISE] above Basic; for Basic [mode], with [DetectMode.ROUGH] as the default. */
    @get:com.fasterxml.jackson.annotation.JsonIgnore
    val effectiveMode: DetectMode get() = if (effectiveLevel != DetectLevel.BASIC) DetectMode.PRECISE else mode ?: DetectMode.ROUGH

    /** The run has the ball stages: all modes but [DetectMode.ROUGH]. */
    @get:com.fasterxml.jackson.annotation.JsonIgnore
    val effectiveBallPass: Boolean get() = effectiveMode == DetectMode.PRECISE

    /** The values inside their limits, with the level, the mode and the ball pass of that mode. */
    fun normalized(): DetectSettings = copy(
        padBeforeMs = padBeforeMs.coerceIn(-MAX_PAD_MS, MAX_PAD_MS),
        padAfterMs = padAfterMs.coerceIn(-MAX_PAD_MS, MAX_PAD_MS),
        level = effectiveLevel,
        mode = effectiveMode,
        ballPass = effectiveBallPass,
    )

    companion object {
        const val FILE_NAME = "autodetect-settings.json"

        /**
         * A149: the rally probability that starts a rally, for each run. The lab default (pipeline.py, detect.py);
         * there is no "fewer rallies" choice.
         */
        const val RUN_THRESHOLD = 0.5

        /**
         * The separate short-point step of detect.py (short points from the serve events of the ball): off for each
         * run (the user, 2026-12-09, gap-program.md "Short points step"). The rally detector finds the same marked
         * points without it (lab LOMO set: recall 98.2 % with and without the step), and the step adds only false
         * clips (22 more short rows on 4 matches, no more marked points; journal E299, E330).
         */
        const val RUN_SHORT_POINTS = false

        /**
         * A149: the import sets each decided winner. On the lab matches (bench a418b87b) a higher limit removes more
         * right winners than wrong ones (60 %: 2.8 % fewer winners for 0.7 fewer wrong winners in 100 points), and the
         * review window marks a winner under 70 % with "check first".
         */
        const val MIN_WINNER_PERCENT = 50

        /** The longest clip time before and after a rally: the drop-downs of the wizard go to 6 s (A147, A149). */
        const val MAX_PAD_MS = 6_000

        /** The settings that the user used last, or the defaults. */
        fun load(appDataRoot: File): DetectSettings {
            val file = File(appDataRoot, FILE_NAME)
            if (!file.isFile) return DetectSettings()
            return runCatching { DetectJson.mapper.readValue(file, DetectSettings::class.java).normalized() }
                .getOrDefault(DetectSettings())
        }

        fun save(appDataRoot: File, settings: DetectSettings) {
            JsonFileIO.writeAtomically(DetectJson.mapper, File(appDataRoot, FILE_NAME).absolutePath, settings.normalized())
        }
    }
}

/**
 * What a detection run detects (A159; the user, 2026-12-10, gap-program.md "Detection levels" and "Levels detail").
 * [code] is the value of the setting "level" of detect.py, so result.json keeps it.
 * - [BASIC]: the rallies only. No ball stage (the rally model "base"): about 2 to 4 % of the time of [MEDIUM], with
 *   more false clips (journal E326).
 * - [MEDIUM]: the rallies and the winners (the full run).
 * - [ADVANCED]: [MEDIUM] and the shots of each rally with their speeds (the shot panel of the review window). The same
 *   run as [MEDIUM] for now; the shot kinds and the winner kind come later.
 */
/**
 * How a run finds the rallies (the user, 2026-12-10, gap-program.md "Basic has 2 modes", "Mode names"). The names say
 * the outcome, not the speed.
 * - [ROUGH]: the base rally model on sound and pictures, with no ball stages. Fast, but some extra clips to delete
 *   and a few missed points. Only for Basic, and its default.
 * - [PRECISE]: the rally model with the ball track. Fewer extra clips and missed points; about as long as Medium.
 *   Medium and Advanced need it for the winners and the shots.
 */
enum class DetectMode(val code: String) {
    ROUGH("rough"),
    PRECISE("precise"),
}

enum class DetectLevel(val code: String) {
    BASIC("basic"),
    MEDIUM("medium"),
    ADVANCED("advanced"),
    ;

    companion object {
        fun of(code: String?): DetectLevel? = entries.firstOrNull { it.code == code }

        /**
         * The level of a result from its settings. A result of before has no level: "ballPass" = false gives [BASIC];
         * "chain" = true (the shot chain ran: the full run, whose shots the review showed before A159) gives [ADVANCED];
         * else [MEDIUM].
         */
        fun ofResult(settings: Map<String, Any?>): DetectLevel =
            of(settings["level"] as? String)
                ?: if (settings["ballPass"] == false) BASIC else if (settings["chain"] == true) ADVANCED else MEDIUM
    }
}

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
    val kind: String = "rally",
    val prob: Double? = null,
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
     */
    val pBall: Double? = null,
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
 * and the fit of the flight lands near a line (A104, case "pred_line"). Null: no such reason.
 */
data class ShotChain(
    val case: String? = null,
    val nearWins: Boolean? = null,
    val p: Double? = null,
    val shots: List<ChainShot> = emptyList(),
    val doubt: String? = null,
)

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
    /** The time of the last ball sample of the shot, in s. */
    val tLast: Double? = null,
    /** The time of the end of the shot (the bounce or the net touch), in s. Null: the end was not seen. */
    val tEnd: Double? = null,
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
 * picture of the rally for the question of the look (as [DetectImport.questionRally]), or null.
 */
data class LookSegment(
    val start: Double = 0.0,
    val end: Double = 0.0,
    val view: RallyView? = null,
)

/** The result file of a run. [stageSeconds] has the run time of each stage. */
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
     * A115: the looks of the players, in time order (the index is [DetectedRally.look]). Empty in old result files
     * and in a run with one look of the players: then the import asks the player question once.
     */
    val looks: List<LookSegment> = emptyList(),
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

/** The court lines of a part of the video. Each line is x1, y1, x2, y2 in px of the overlay frame. */
data class OverlayCourt(val t0: Double = 0.0, val t1: Double = 0.0, val lines: List<List<Double>> = emptyList(), val net: List<Double> = emptyList())

/** A fitted ball flight: its time range, its landing point in the image, and the speed at its start. */
data class OverlayFlight(
    val t0: Double = 0.0,
    val t1: Double = 0.0,
    val landT: Double? = null,
    val land: List<Double>? = null,
    val speedKmh: Double = 0.0,
    val good: Boolean = false,
    /** True when the ball goes to the far end. */
    val toFar: Boolean? = null,
    /** The start point of the flight on the court: x across, y along (0 at the net), z up, in m. */
    val start: List<Double>? = null,
    /** The landing point on the court: x, y in m. */
    val landM: List<Double>? = null,
    /** The height of the ball over the net line, in m. */
    val netZ: Double? = null,
    /**
     * The path of the fit in the image: rows of time (s), x, y (px). It goes from the start of the flight to its
     * bounce or its landing. The part after [curveObsEnd] (the time of the last detection) is a prediction.
     */
    val curve: List<List<Double>>? = null,
    val curveObsEnd: Double? = null,
)

/**
 * An event of the ball: "bounce" (the ball touches the court), "hit" (a player hits it), "net" (the ball stops at the
 * net), "cord" (the ball touches the net and goes over), "end" (the track ends). [px] is the place in the image,
 * [court] the place on the court in m (x across, y along, 0 at the net). [conf] is 0 to 1. [src] names the evidence.
 */
data class OverlayEvent(
    val t: Double = 0.0,
    val kind: String = "",
    val px: List<Double>? = null,
    val court: List<Double>? = null,
    val conf: Double? = null,
    val src: String? = null,
    val toFar: Boolean? = null,
)

data class OverlayServe(val t: Double = 0.0, val near: Boolean = false, val kind: String? = null, val speedKmh: Double = 0.0)

/**
 * The data that the app draws on the preview (`overlay.json` of the lab script). The image points are px of a
 * [width] x [height] frame, the source frame of the video with no rotation and no crop. [ball] has one row for each
 * frame with a detection: time in seconds, x, y. The rows are in time order. [poses] has one row for each person on
 * each picture of the pose stage (one picture each second): time in seconds, then x, y of the 17 COCO body points.
 * A point that the pose model did not see is -1, -1. The rows are in time order.
 */
data class DetectOverlayData(
    val version: Int = 1,
    val width: Int = 1920,
    val height: Int = 1080,
    val court: List<OverlayCourt> = emptyList(),
    val ball: List<List<Double>> = emptyList(),
    /** The candidates of the ball detector that are not the ball of a flight: rows of time (s), x, y (px), peak. */
    val ballOther: List<List<Double>> = emptyList(),
    val flights: List<OverlayFlight> = emptyList(),
    val serves: List<OverlayServe> = emptyList(),
    val poses: List<List<Double>> = emptyList(),
    val events: List<OverlayEvent> = emptyList(),
) {
    companion object {
        fun read(file: File): DetectOverlayData = DetectJson.mapper.readValue(file, DetectOverlayData::class.java)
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
