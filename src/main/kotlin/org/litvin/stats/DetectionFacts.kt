package org.litvin.stats

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.core.json.JsonReadFeature
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.KotlinModule
import org.litvin.autodetect.DetectImport
import org.litvin.autodetect.DetectResult
import java.io.File

/**
 * The facts of an Advanced result for the Stats tab (tools/auto-analysis/stats_facts.py, format "stats-facts" 1, the
 * format of the app of 2026-12-30): the shots, the bounces and the player positions, keyed by the video time. A fact
 * gives the END of a player ("near" or "far"), never the player: the sums map the end to the player with the near
 * player of the point of the user. A value that the detection did not measure is null; the file has no guess in place
 * of a value.
 *
 * Court places ([CourtPlace]) are in metres: x from the left doubles side line, seen from the near end (0 to 10.97);
 * y from the near end line (0 to 23.77; below 0 = behind it).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class DetectionFacts(
    val format: String = "",
    val version: Int = 0,
    /** The "created" stamp of the result that the facts come from ([DetectResult.created]), or null. */
    val result: String? = null,
    val shots: List<FactShot> = emptyList(),
    val bounces: List<FactBounce> = emptyList(),
    /** The places of the two ends in play, one for each second; null when the run has no poses. */
    val positions: List<FactPositions>? = null,
) {
    companion object {
        const val FORMAT = "stats-facts"
        const val VERSION = 1

        private val mapper: ObjectMapper = ObjectMapper()
            .registerModule(KotlinModule.Builder().build())
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            // Python can write NaN for a value that it does not have.
            .configure(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS.mappedFeature(), true)

        /** True when [facts] come from [result], or when one of them has no stamp. */
        private fun DetectionFacts.isOf(result: DetectResult): Boolean =
            this.result == null || result.created == null || this.result == result.created

        /** True when [file] has the facts of [result] ([forProject] has the rule). */
        fun isCurrent(file: File, result: DetectResult): Boolean = runCatching { read(file)?.isOf(result) == true }.getOrDefault(false)

        /** Reads [file], or gives null for a file of another format or of a newer version. */
        fun read(file: File): DetectionFacts? =
            mapper.readValue(file, DetectionFacts::class.java).takeIf { it.format == FORMAT && it.version <= VERSION }

        /**
         * The facts file of the newest import of the project: autodetect/facts-<stamp>.json, with the stamp of the
         * result-<stamp>.json of the import. Null when the project has no import or no facts file.
         */
        fun fileOf(projectDir: File): File? = pathOf(projectDir)?.takeIf { it.isFile }

        /** The place of the facts file of the newest import ([fileOf]), also when the file is not there yet. */
        fun pathOf(projectDir: File): File? {
            val (record, _) = DetectImport.newestRun(projectDir) ?: return null
            return File(File(projectDir, DetectImport.FOLDER), nameOf(record.resultFile))
        }

        /** The name of the facts file of the result file [resultFile] (result-<stamp>.json): facts-<stamp>.json. */
        fun nameOf(resultFile: String): String = "facts-" + resultFile.removePrefix("result-").removeSuffix(".json") + ".json"

        /**
         * The facts of the newest import of the project, or null ([fileOf]). Facts of another result (an old facts.json
         * of the work folder, S2's stale check: the stamps differ) are null too: the tab makes them again.
         */
        fun forProject(projectDir: File): DetectionFacts? {
            val (_, result) = DetectImport.newestRun(projectDir) ?: return null
            return fileOf(projectDir)?.let(::read)?.takeIf { it.isOf(result) }
        }
    }
}

/** A place on the court in metres ([DetectionFacts] has the frame). */
@JsonIgnoreProperties(ignoreUnknown = true)
data class CourtPlace(val x: Double = 0.0, val y: Double = 0.0)

/** One hit of the ball. [side]: the end of the hitter at [t]. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class FactShot(
    val t: Double = 0.0,
    val side: String = "",
    /** 0 for a rally shot, 1 for a first serve, 2 for a second serve. */
    val serve: Int = 0,
    /** True for a serve fault (a first serve that did not go in). */
    val fault: Boolean = false,
    /** The speed from the hit to the first bounce, only a good value (E507), else null. */
    val kmh: Double? = null,
    /** The first bounce after the hit, or null. */
    val bounce: FactPlaceAt? = null,
    /** What the ball did after the hit: "in", "net", "long" or "wide"; null when not known. */
    val end: String? = null,
    /** The place of the hitter at [t], or null. */
    val at: CourtPlace? = null,
    /** The distance of the first bounce from the end line in metres, for a rally shot that bounced in, or null. */
    val depth: Double? = null,
    /** The third of the service box of a serve in ("wide", "body", "T"), or null: not in or not known. */
    val dir: String? = null,
    /** The side of a serve: "deuce" or "ad", or null. */
    val serveSide: String? = null,
) {
    val isServe: Boolean get() = serve > 0
    val near: Boolean get() = side == SIDE_NEAR

    companion object {
        const val SIDE_NEAR = "near"
    }
}

/** A place at a time: a bounce. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class FactPlaceAt(val t: Double = 0.0, val x: Double = 0.0, val y: Double = 0.0)

/** A bounce at [x], [y]. [inCourt]: inside the singles court. [shot]: the index of its shot, or null. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class FactBounce(
    val t: Double = 0.0,
    val x: Double = 0.0,
    val y: Double = 0.0,
    @param:JsonProperty("in") @get:JsonProperty("in") val inCourt: Boolean = false,
    val shot: Int? = null,
)

/** The places of the near and the far player at [t], each null when not seen. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class FactPositions(val t: Double = 0.0, val near: CourtPlace? = null, val far: CourtPlace? = null)
