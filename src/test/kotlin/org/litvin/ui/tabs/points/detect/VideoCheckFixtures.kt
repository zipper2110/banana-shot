package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.DetectJson
import org.litvin.autodetect.DetectSettings
import org.litvin.autodetect.VideoCheckOutcome
import org.litvin.autodetect.VideoCheckResult
import org.litvin.autodetect.VideoCheckSource
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** A169: a video check result in the JSON of the A168 contract, and a check that runs until it is stopped. */
internal object VideoCheckFixtures {
    /** A side view (bad for each level, the S5 view rule of 2026-12-11) and a low camera (Medium and Advanced). */
    const val POOR_MEDIUM = """{"kind": "bananashot-video-check", "version": 1, "video": "D:/x.mp4", "duration": 3612.4,
        "level": "medium", "mode": "precise", "score": "poor",
        "scores": {"basic-rough": "poor", "basic-precise": "poor", "medium": "poor", "advanced": "poor"},
        "checks": [
          {"id": "fps", "status": "ok", "value": 59.94, "unit": "fps", "tipId": null, "levels": ["basic-precise", "medium", "advanced"]},
          {"id": "resolution", "status": "ok", "value": 1080, "unit": "px", "tipId": null, "levels": ["basic-precise", "medium", "advanced"]},
          {"id": "view", "status": "bad", "value": "side", "unit": "", "tipId": "view-side", "angle": 52.0, "cameraX": 4.1,
           "levels": ["basic-rough", "basic-precise", "medium", "advanced"]},
          {"id": "camera-height", "status": "warn", "value": 1.6, "unit": "m", "tipId": "camera-low", "levels": ["medium", "advanced"]},
          {"id": "ball", "status": "unsure", "value": null, "unit": "%", "tipId": null, "levels": ["basic-precise", "medium", "advanced"]},
          {"id": "players", "status": "ok", "value": 97, "unit": "%", "tipId": null, "levels": ["medium", "advanced"]}
        ],
        "seconds": 48.2, "error": null}"""

    /** 30 fps (warn for Medium and Advanced, unsure for Basic Precise) and a low camera: Medium is so-so, Basic is good. */
    const val SO_SO_MEDIUM = """{"kind": "bananashot-video-check", "version": 1, "level": "medium", "mode": "precise", "score": "so-so",
        "scores": {"basic-rough": "good", "basic-precise": "good", "medium": "so-so", "advanced": "so-so"},
        "checks": [
          {"id": "fps", "status": "warn", "value": 29.97, "unit": "fps", "tipId": "fps-low", "levels": ["basic-precise", "medium", "advanced"],
           "statusByLevel": {"basic-precise": "unsure", "medium": "warn", "advanced": "warn"}},
          {"id": "view", "status": "ok", "value": "behind", "unit": "", "tipId": null, "levels": ["basic-rough", "basic-precise", "medium", "advanced"]},
          {"id": "camera-height", "status": "warn", "value": 1.6, "unit": "m", "tipId": "camera-low", "levels": ["medium", "advanced"]}
        ],
        "seconds": 51.0, "error": null}"""

    fun poorMedium(): VideoCheckResult = VideoCheckResult.parse(DetectJson.mapper.readTree(POOR_MEDIUM))!!

    fun soSoMedium(): VideoCheckResult = VideoCheckResult.parse(DetectJson.mapper.readTree(SO_SO_MEDIUM))!!

    /** A check that gives 3 of 12 and then waits until [cancel]. It remembers the settings of the run. */
    class Waiting : VideoCheckSource {
        private val stop = CountDownLatch(1)

        @Volatile
        var settings: DetectSettings? = null

        override fun run(video: File, settings: DetectSettings, progress: (Int, Int) -> Unit): VideoCheckOutcome {
            this.settings = settings
            progress(3, 12)
            stop.await(30, TimeUnit.SECONDS)
            return VideoCheckOutcome.Cancelled
        }

        override fun cancel() = stop.countDown()
    }
}
