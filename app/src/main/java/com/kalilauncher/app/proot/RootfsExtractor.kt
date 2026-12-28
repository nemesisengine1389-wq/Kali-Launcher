package com.kalilauncher.app.proot

import android.content.Context
import android.net.Uri
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

object RootfsExtractor {

    /**
     * Extracts a Kali Linux rootfs archive (.tar.xz, .tar.gz, .tgz, or .tar)
     * into [targetDir], preserving POSIX permissions and symlinks.
     */
    suspend fun extract(
        context: Context,
        uri: Uri,
        fileName: String,
        targetDir: File,
        onProgress: (entriesExtracted: Int, currentEntry: String) -> Unit
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            if (targetDir.exists()) {
                targetDir.deleteRecursively()
            }
            targetDir.mkdirs()

            val rawStream = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IllegalStateException("Cannot open selected archive."))

            rawStream.use { input ->
                val buffered = BufferedInputStream(input, 64 * 1024)
                val decompressed: InputStream = when {
                    fileName.endsWith(".xz", ignoreCase = true) -> XZCompressorInputStream(buffered)
                    fileName.endsWith(".gz", ignoreCase = true) ||
                        fileName.endsWith(".tgz", ignoreCase = true) -> GzipCompressorInputStream(buffered)
                    else -> buffered
                }

                TarArchiveInputStream(decompressed).use { tar ->
                    var count = 0
                    val buffer = ByteArray(64 * 1024)
                    val targetCanonical = targetDir.canonicalPath

                    while (true) {
                        val entry = tar.nextEntry ?: break
                        val cleanName = entry.name.removePrefix("./").removePrefix("/")
                        if (cleanName.isBlank()) continue

                        val outFile = File(targetDir, cleanName)
                        // Prevent Zip-Slip / path traversal
                        if (!outFile.canonicalPath.startsWith(targetCanonical)) {
                            continue
                        }

                        when {
                            entry.isDirectory -> {
                                outFile.mkdirs()
                                applyModeSafe(outFile, entry.mode)
                            }
                            entry.isLink -> {
                                outFile.parentFile?.mkdirs()
                                if (outFile.exists()) outFile.delete()
                                val linkTarget = File(targetDir, entry.linkName.removePrefix("./").removePrefix("/"))
                                if (linkTarget.exists()) {
                                    try {
                                        Os.link(linkTarget.absolutePath, outFile.absolutePath)
                                    } catch (_: Throwable) {
                                        linkTarget.copyTo(outFile, overwrite = true)
                                    }
                                }
                            }
                            entry.isSymbolicLink -> {
                                outFile.parentFile?.mkdirs()
                                if (outFile.exists()) outFile.delete()
                                try {
                                    Os.symlink(entry.linkName, outFile.absolutePath)
                                } catch (_: Throwable) {
                                    // Fallback ignored for unsupported FS symlink targets
                                }
                            }
                            entry.isFile -> {
                                outFile.parentFile?.mkdirs()
                                FileOutputStream(outFile).use { fos ->
                                    while (true) {
                                        val read = tar.read(buffer)
                                        if (read == -1) break
                                        fos.write(buffer, 0, read)
                                    }
                                }
                                applyModeSafe(outFile, entry.mode)
                            }
                        }

                        count++
                        if (count % 150 == 0) {
                            onProgress(count, cleanName)
                        }
                    }

                    writeDefaultDns(targetDir)
                    onProgress(count, "Done")
                    Result.success(count)
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun applyModeSafe(file: File, mode: Int) {
        try {
            // Preserve owner rwx + group/other bits safely within app sandbox
            val safeMode = (mode and 0xFFF) or 0x180 // at least owner rw
            Os.chmod(file.absolutePath, safeMode)
        } catch (_: Throwable) {
            // Non-fatal
        }
    }

    private fun writeDefaultDns(targetDir: File) {
        try {
            val resolv = File(targetDir, "etc/resolv.conf")
            resolv.parentFile?.mkdirs()
            resolv.writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
        } catch (_: Throwable) {
            // Non-fatal
        }
    }
}
