package org.litvin.autodetect

import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.File

/**
 * The kept choices of the detection in the app data folder [appDataRoot] (A197: moved out of [DetectRunner], so the
 * release reads them with no lab runner): the settings of the last run, the overlay switches and the other kept
 * switches of the review window (for example Fast review), and the open tab of the lab review.
 */
class DetectPrefs(private val appDataRoot: File) {
    private val logger = KotlinLogging.logger {}

    /**
     * The settings that the user used last. With no saved settings: the defaults with the clip times of a new user
     * ([DetectSettings.NEW_USER_PAD_BEFORE_MS], [DetectSettings.NEW_USER_PAD_AFTER_MS]). A saved value stays, also 0.
     */
    fun loadSettings(): DetectSettings = DetectSettings.loadSaved(appDataRoot)
        ?: DetectSettings(padBeforeMs = DetectSettings.NEW_USER_PAD_BEFORE_MS, padAfterMs = DetectSettings.NEW_USER_PAD_AFTER_MS)

    fun saveSettings(settings: DetectSettings) {
        runCatching { DetectSettings.save(appDataRoot, settings) }.onFailure { logger.warn(it) { "Detection settings not saved" } }
    }

    /** The names of the overlay parts that the user had on in the review window, and the other kept switches. */
    fun loadOverlayLayers(): Set<String> = runCatching {
        File(appDataRoot, OVERLAY_LAYERS_FILE).takeIf { it.isFile }?.readLines()?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
    }.getOrNull() ?: emptySet()

    fun saveOverlayLayers(layers: Set<String>) {
        runCatching { File(appDataRoot, OVERLAY_LAYERS_FILE).writeText(layers.joinToString(System.lineSeparator())) }
            .onFailure { logger.warn(it) { "Overlay switches not saved" } }
    }

    /** The tab of the review window that the user had open the last time (A61), or null. */
    fun loadReviewTab(): String? = runCatching {
        File(appDataRoot, REVIEW_TAB_FILE).takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    fun saveReviewTab(tab: String) {
        runCatching { File(appDataRoot, REVIEW_TAB_FILE).writeText(tab) }.onFailure { logger.warn(it) { "Review tab not saved" } }
    }

    private companion object {
        const val OVERLAY_LAYERS_FILE = "autodetect-overlay-layers.txt"
        const val REVIEW_TAB_FILE = "autodetect-review-tab.txt"
    }
}
