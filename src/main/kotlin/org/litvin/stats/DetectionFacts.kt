package org.litvin.stats

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.core.json.JsonReadFeature
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.KotlinModule
import org.litvin.autodetect.DetectImport
import java.io.File

/**
 * The facts of an Advanced result for the Stats tab (tools/auto-analysis/stats_facts.py, format "stats-facts" 1): the
 * shots, the bounces and the player positions, keyed by the video time. A fact gives the END of a player ("near" or
 * "far"), never the player: the sums map the end to the player with the near player of the point of the user. A value
 * that the detection did not measure is null; the file has no guess in place of a value.
 *
 * Court places are in metres: x across (+ = right in the picture), y along (0 = the net, y < 0 = the near half).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class DetectionFacts(
    val format: String = "",
    val version: Int = 0,
    val shots: List<FactShot> = emptyList(),
    val bounces: List<FactBounce> = emptyList(),
    /** The places of each end ("near", "far") in play: [time, x, y]. */
    val positions: Map<String, List<List<Double>>> = emptyMap(),
) {
    companion object {
        const val FORMAT = "stats-facts"
        const val VERSION = 1

        private val mapper: ObjectMapper = ObjectMapper()
            .registerModule(KotlinModule.Builder().build())
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            // Python can write NaN for a value that it does not have.
            .configure(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS.mappedFeature(), true)

        /** Reads [file], or gives null for a file of another format or of a newer version. */
        fun read(file: File): DetectionFacts? =
            mapper.readValue(file, DetectionFacts::class.java).takeIf { it.format == FORMAT && it.version <= VERSION }

        /**
         * The facts file of the newest import of the project: autodetect/facts-<stamp>.json, with the stamp of the
         * result-<stamp>.json of the import. Null when the project has no import or no facts file.
         */
        fun fileOf(projectDir: File): File? {
            val (record, _) = DetectImport.newestRun(projectDir) ?: return null
            val stamp = record.resultFile.removePrefix("result-").removeSuffix(".json")
            return File(File(projectDir, DetectImport.FOLDER), "facts-$stamp.json").takeIf { it.isFile }
        }

        /** The facts of the newest import of the project, or null ([fileOf]). */
        fun forProject(projectDir: File): DetectionFacts? = fileOf(projectDir)?.let(::read)
    }
}

/** One hit of the ball. [end]: the end of the hitter at [t]. [kind]: "serve" or "shot". */
@JsonIgnoreProperties(ignoreUnknown = true)
data class FactShot(
    val t: Double = 0.0,
    val end: String = "",
    val kind: String = "",
    /** True for a serve fault (a first serve that did not go in). */
    val fault: Boolean = false,
    /** The index of the first bounce after the hit in [DetectionFacts.bounces], or null. */
    val bounce: Int? = null,
    val speed: FactSpeed? = null,
    /** What the ball did after the hit: "in", "net", "long", "wide" or "unknown". */
    val result: String? = null,
    /** The distance of the first bounce from the end line in metres, for a rally shot that bounced in, or null. */
    val depth: Double? = null,
    val serve: FactServe? = null,
) {
    val isServe: Boolean get() = kind == KIND_SERVE
    val near: Boolean get() = end == END_NEAR

    companion object {
        const val KIND_SERVE = "serve"
        const val END_NEAR = "near"
    }
}

/** The speed from the hit to the first bounce. [good] is false for a value that cannot be the speed of this shot. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class FactSpeed(val kmh: Double? = null, val good: Boolean = false)

/** The serve side ("deuce", "ad") and the direction of a serve in ("wide", "body", "T"; null: not in or not known). */
@JsonIgnoreProperties(ignoreUnknown = true)
data class FactServe(val side: String? = null, val dir: String? = null)

/** A bounce at [x], [y]. [inCourt]: inside the singles court. [shot]: the index of its shot, or null. */
@JsonIgnoreProperties(ignoreUnknown = true)
data class FactBounce(
    val t: Double = 0.0,
    val x: Double = 0.0,
    val y: Double = 0.0,
    @param:JsonProperty("in") @get:JsonProperty("in") val inCourt: Boolean = false,
    val shot: Int? = null,
)
