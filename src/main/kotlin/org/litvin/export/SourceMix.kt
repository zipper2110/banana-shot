package org.litvin.export

import org.litvin.media.SourceFileInfo

/**
 * The differences between the files of a source of several files that the export makes equal (B-100). The export joins
 * its parts with no new encode, so all parts must have the same frame rate and the same sound format.
 *
 * For one file, and for files with the same format, this is [NONE]. Then the ffmpeg commands do not change.
 */
data class SourceMix(
    /** The highest frame rate of the files, when the files have different frame rates. */
    val frameRate: ExportFrameRate? = null,
    /** The sound rate of all parts, when the files are different and have sound. */
    val sampleRate: Int? = null,
    /** The paths of the files with no sound, when other files have sound. */
    val silentFiles: Set<String> = emptySet(),
) {
    companion object {
        val NONE = SourceMix()

        /** The mix of [files]. A null file is a file that the probe cannot read. It does not count. */
        fun of(files: List<SourceFileInfo?>): SourceMix {
            val known = files.filterNotNull()
            val rates = known.mapNotNull { info -> info.picture?.rate?.let(ExportFrameRates::parse) }
            val sounds = known.mapNotNull { it.sound }
            val silent = if (sounds.isEmpty()) emptySet() else known.filter { it.sound == null }.map { it.file.path }.toSet()
            val sameSound = silent.isEmpty() && sounds.distinctBy { it.sampleRate to it.channels }.size < 2
            val frameRate = rates.takeIf { list -> list.distinctBy { it.framesPerSecond }.size > 1 }?.maxBy { it.framesPerSecond }
            return SourceMix(
                frameRate = frameRate,
                sampleRate = if (sounds.isEmpty() || sameSound && frameRate == null) null else sounds.mapNotNull { it.sampleRate }.maxOrNull() ?: SourceSampleRateProbe.DEFAULT_RATE,
                silentFiles = silent,
            )
        }
    }
}
