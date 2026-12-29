package org.litvin.autodetect

import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Locale

/**
 * The identity of a video file for the work folder of the detection (chain-inventory G12). It is SHA-1 of the size
 * (decimal text), the first MiB and the last MiB of the file. The lab script `detect.py` (`video_id`) uses the same
 * method: it keeps the full value in `video.json` of the work folder and stops when the video is another one.
 */
object VideoIdentity {
    private const val MIB = 1 shl 20

    /** The full identity: 40 hex digits. */
    fun of(video: File): String {
        val size = video.length()
        val sha = MessageDigest.getInstance("SHA-1")
        sha.update(size.toString().toByteArray(Charsets.US_ASCII))
        RandomAccessFile(video, "r").use { file ->
            sha.update(read(file, 0L, minOf(size, MIB.toLong()).toInt()))
            if (size > MIB) {
                val from = maxOf(MIB.toLong(), size - MIB)
                sha.update(read(file, from, (size - from).toInt()))
            }
        }
        return sha.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    /** The short identity in the name of a work folder: 8 hex digits. */
    fun short(video: File): String = of(video).take(8)

    /**
     * A197 item 29: the identity of the ordered list [videos] of a match of several files: the SHA-1 of the identities
     * of the files in play order. Another order or another file gives another identity.
     */
    fun ofList(videos: List<File>): String {
        if (videos.size == 1) return of(videos.single())
        val sha = MessageDigest.getInstance("SHA-1")
        videos.forEach { sha.update((of(it) + "\n").toByteArray(Charsets.US_ASCII)) }
        return sha.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    /** A197 item 29: the work folder name of [video] (one file or the ordered list of files) of the project in [projectDir]. */
    fun workName(projectDir: File, video: DetectVideo): String = "${projectDir.name}-${video.identity().take(8)}"

    /**
     * The name of the work folder for [video] of the project in [projectDir]: the project folder name and the
     * short identity of the video (G12). Another video, or another project with the same folder name, gets
     * another work folder, so no run reads the work files of another video. A197: both runners use it.
     */
    fun workName(projectDir: File, video: File): String = "${projectDir.name}-${short(video)}"

    private fun read(file: RandomAccessFile, from: Long, count: Int): ByteArray {
        val bytes = ByteArray(count)
        file.seek(from)
        file.readFully(bytes)
        return bytes
    }
}
