package org.litvin.autodetect

import java.io.File

/**
 * Step 4 of the advanced detection plan (auto-detect): the Advanced level of a runner ([DetectEngine.advancedLevel]).
 * A runner with no Advanced level (the release, the free app) gives null, and the Detect tab is the same as in 2.1.0.
 */
interface AdvancedLevel {
    /** Why Advanced cannot run for [video] in a match of [format] (singles or doubles; null: not chosen), or null when it can. */
    fun off(video: DetectVideo, format: String?): AdvancedOff?

    /**
     * The seconds of the Advanced part (Basic not included) for a video of [videoSeconds] with a match range of
     * [rangeSeconds]: some stages read the full video, the ball stage reads only the range.
     */
    fun addedSeconds(videoSeconds: Double, rangeSeconds: Double): Double

    /** True when a Basic result of [projectDir] is ready for [video], [settings] and [rangeMs]: Advanced then adds only its part. */
    fun basicReady(projectDir: File, video: File, settings: DetectSettings, rangeMs: LongRange?): Boolean

    /**
     * The picture [picture] of the work folder of [result] (the player question of an Advanced result), or null when
     * the file is not there.
     */
    fun frameFile(result: DetectResult, projectDir: File, picture: Int): File? = null
}

/** The reason why Advanced is off ([AdvancedLevel.off]). [files]: the number of video files for [Kind.SEVERAL_FILES]. */
data class AdvancedOff(val kind: Kind, val files: Int = 0) {
    enum class Kind {
        /** The PC has no lab tools (no autodetect.json, or no detect.py). */
        NO_LAB,

        /** The PC has no NVIDIA GPU with CUDA. */
        NO_CUDA,

        /** The match is doubles: the first version of Advanced is for singles. */
        DOUBLES,

        /** The video has more than one file. */
        SEVERAL_FILES,
    }
}
