package com.kalilauncher.app.proot

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter

class ProotRunner(private val context: Context) {

    private var process: Process? = null
    private var stdinWriter: BufferedWriter? = null

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    val rootfsDir: File
        get() = File(context.filesDir, "kali-rootfs")

    val prootBinary: File
        get() = File(context.applicationInfo.nativeLibraryDir, "libproot.so")

    fun resolveRootfsDir(): File {
        if (hasLinuxLayout(rootfsDir)) return rootfsDir
        val sub = rootfsDir.listFiles()?.firstOrNull { it.isDirectory && hasLinuxLayout(it) }
        return sub ?: rootfsDir
    }

    private fun hasLinuxLayout(dir: File): Boolean {
        return File(dir, "bin/bash").exists() ||
            File(dir, "bin/sh").exists() ||
            File(dir, "bin/busybox").exists() ||
            File(dir, "etc/os-release").exists() ||
            File(dir, "usr/bin/bash").exists()
    }

    fun isRootfsInstalled(): Boolean {
        return hasLinuxLayout(resolveRootfsDir())
    }

    fun isProotBinaryPresent(): Boolean {
        return prootBinary.exists() && prootBinary.canExecute()
    }

    suspend fun startSession(bindSdcard: Boolean = true) = withContext(Dispatchers.IO) {
        if (_isRunning.value) return@withContext

        if (!isProotBinaryPresent()) {
            appendLog("[!] libproot.so not found in nativeLibraryDir.")
            appendLog("    Place an ARM64 proot binary at:")
            appendLog("    app/src/main/jniLibs/arm64-v8a/libproot.so")
            return@withContext
        }

        if (!isRootfsInstalled()) {
            appendLog("[!] Kali rootfs not installed yet. Import a .tar.xz archive first.")
            return@withContext
        }

        val tmpDir = File(context.cacheDir, "proot-tmp").apply { mkdirs() }
        val activeRootfs = resolveRootfsDir()
        try {
            val resolv = File(activeRootfs, "etc/resolv.conf")
            resolv.parentFile?.mkdirs()
            resolv.writeText("nameserver 8.8.8.8\nnameserver 1.1.1.1\n")
        } catch (_: Throwable) {}
        val shellPath = if (File(activeRootfs, "bin/bash").exists() || File(activeRootfs, "usr/bin/bash").exists()) "/bin/bash" else "/bin/sh"

        val command = mutableListOf(
            prootBinary.absolutePath,
            "--link2symlink",
            "-0",
            "-r", activeRootfs.absolutePath,
            "-b", "/dev",
            "-b", "/proc",
            "-b", "/sys",
            "-w", "/"
        )

        if (bindSdcard) {
            command += listOf("-b", "/sdcard:/mnt/sdcard")
        }

        command += listOf(
            "/usr/bin/env", "-i",
            "HOME=/root",
            "TERM=xterm-256color",
            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "LANG=C.UTF-8",
            "DEBIAN_FRONTEND=noninteractive",
            "TERM=dumb",
            shellPath, "-l"
        )

        try {
            val pb = ProcessBuilder(command)
            pb.redirectErrorStream(true)
            pb.environment()["PROOT_TMP_DIR"] = tmpDir.absolutePath
            pb.environment()["PROOT_NO_SECCOMP"] = "1"
            val loader = File(context.applicationInfo.nativeLibraryDir, "libproot-loader.so")
            if (loader.exists()) {
                pb.environment()["PROOT_LOADER"] = loader.absolutePath
            }

            val proc = pb.start()
            process = proc
            stdinWriter = BufferedWriter(OutputStreamWriter(proc.outputStream))
            _isRunning.value = true
            appendLog("[+] Kali PRoot session started ($shellPath).")

            BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    appendLog(line!!)
                }
            }
        } catch (e: Exception) {
            if (e.message?.contains("closed", ignoreCase = true) != true) appendLog("[!] Error launching PRoot: ${e.message}")
        } finally {
            _isRunning.value = false
            process = null
            stdinWriter = null
            appendLog("[*] Session closed.")
        }
    }

    suspend fun sendCommand(cmd: String) = withContext(Dispatchers.IO) {
        val writer = stdinWriter ?: return@withContext
        try {
            appendLog("$ $cmd")
            writer.write(cmd)
            writer.newLine()
            writer.flush()
        } catch (e: Exception) {
            appendLog("[!] Failed to send command: ${e.message}")
        }
    }

    suspend fun sendInterrupt() = withContext(Dispatchers.IO) {
        val writer = stdinWriter ?: return@withContext
        try {
            writer.write(3) // ASCII Ctrl+C
            writer.flush()
            appendLog("^C")
        } catch (_: Throwable) {}
    }

    fun stopSession() {
        try {
            stdinWriter?.close()
        } catch (_: Throwable) {}
        try {
            process?.destroyForcibly()
        } catch (_: Throwable) {}
        process = null
        stdinWriter = null
        _isRunning.value = false
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    private val ansiRegex = Regex("\u001B\\[[;?0-9]*[ -/]*[@-~]|\\r")

    private fun appendLog(rawLine: String) {
        val line = ansiRegex.replace(rawLine, "").trimEnd()
        if (line.isBlank()) return
        val current = _logs.value
        val updated = if (current.size > 400) current.takeLast(350) + line else current + line
        _logs.value = updated
    }
}
