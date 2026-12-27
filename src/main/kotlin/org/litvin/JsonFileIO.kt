package org.litvin

import com.fasterxml.jackson.databind.ObjectMapper
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AccessDeniedException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantReadWriteLock

/**
 * Crash- and reader-safe persistence for the small JSON documents of a project.
 *
 * Writing straight to the destination truncates it before the new content is streamed, so a reader
 * on another thread can observe an empty file, and a crash mid-write loses the document. Two things
 * prevent that: a per-file lock, which keeps the readers and the writer inside this process off the
 * file at the same time, and a sibling temporary file moved into place, which leaves the previous
 * content intact if serializing fails or the process dies partway.
 *
 * The lock is also what makes the move reliable on Windows, where replacing a file that any reader
 * still holds open fails - Java opens files without granting deletion to others, so no timeout can
 * be relied on to outlast a reader.
 *
 * The lock does not cover all access. A check such as [File.exists] outside the lock, an antivirus
 * scan or a sync tool can also have the file open for a short time. Thus the move tries again a few
 * times with a short delay when Windows refuses it.
 */
object JsonFileIO {
    /**
     * Reads through an NIO stream. Windows refuses to replace a file that a reader holds open via
     * [java.io.FileInputStream], which is what Jackson's `readValue(File)` uses; an NIO channel
     * permits the replacement and keeps serving the content the reader started with.
     */
    fun <T : Any> read(mapper: ObjectMapper, sourcePath: String, type: Class<T>): T {
        val lock = lockFor(sourcePath).readLock()
        lock.lock()
        try {
            return Files.newInputStream(File(sourcePath).toPath()).use { mapper.readValue(it, type) }
        } finally {
            lock.unlock()
        }
    }

    /** With [sync], the new content is on the disk before the move, so a stop of the computer cannot lose it later. */
    fun writeAtomically(mapper: ObjectMapper, targetPath: String, value: Any, sync: Boolean = false) {
        val target = File(targetPath)
        target.parentFile?.mkdirs()
        val temporary = File.createTempFile(".${target.name}", ".tmp", target.parentFile)
        val lock = lockFor(targetPath).writeLock()
        lock.lock()
        try {
            if (sync) {
                val bytes = mapper.writeValueAsBytes(value)
                FileOutputStream(temporary).use { it.write(bytes); it.fd.sync() }
            } else {
                mapper.writeValue(temporary, value)
            }
            moveIntoPlace(temporary, target)
        } finally {
            lock.unlock()
            temporary.delete()
        }
    }

    private fun lockFor(path: String): ReentrantReadWriteLock =
        locks.getOrPut(fileLockKey(File(path))) { ReentrantReadWriteLock() }

    private val locks = ConcurrentHashMap<String, ReentrantReadWriteLock>()

    private const val MOVE_ATTEMPTS = 10
    private const val MOVE_RETRY_STEP_MS = 20L

    private fun moveIntoPlace(temporary: File, target: File) {
        var attempt = 1
        while (true) {
            try {
                replace(temporary, target)
                return
            } catch (e: AccessDeniedException) {
                if (attempt >= MOVE_ATTEMPTS) throw e
                // The delays grow from 20 ms to 180 ms. All the delays together are less than 1 s.
                Thread.sleep(MOVE_RETRY_STEP_MS * attempt)
                attempt++
            }
        }
    }

    private fun replace(temporary: File, target: File) {
        try {
            Files.move(
                temporary.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            // Filesystems without atomic replace still benefit from the fully written temporary file.
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

/**
 * The key of the in-process lock of [file]. Two spellings of the same path give the same key.
 *
 * Do not use [File.getCanonicalPath] here. In JDK 25 (not in JDK 22), it opens the file on Windows. The key is made
 * before the lock is taken, so a reader that makes its key can block the move of a writer that has
 * the lock ("Access is denied").
 */
internal fun fileLockKey(file: File): String {
    val path = try {
        file.toPath().toAbsolutePath().normalize().toString()
    } catch (_: java.nio.file.InvalidPathException) {
        file.absolutePath
    }
    // Windows paths and the paths of the default macOS file system (APFS) do not depend on the case of the letters
    // (B-13). On a case-sensitive Mac volume, two files that differ only in case then share a lock. That only
    // makes one write wait.
    val ignoresCase = File.separatorChar == '\\' ||
        System.getProperty("os.name").orEmpty().startsWith("Mac", ignoreCase = true)
    return if (ignoresCase) path.lowercase(java.util.Locale.ROOT) else path
}
