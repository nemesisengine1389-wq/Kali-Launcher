package com.kalilauncher.app.shizuku

import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader

enum class ShizukuStatus {
    NOT_RUNNING,
    PERMISSION_REQUIRED,
    READY
}

object ShizukuHelper {

    const val REQUEST_CODE_SHIZUKU = 1001

    fun getStatus(): ShizukuStatus {
        return try {
            if (!Shizuku.pingBinder()) {
                ShizukuStatus.NOT_RUNNING
            } else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                ShizukuStatus.READY
            } else {
                ShizukuStatus.PERMISSION_REQUIRED
            }
        } catch (_: Throwable) {
            ShizukuStatus.NOT_RUNNING
        }
    }

    fun requestPermission() {
        try {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
                Shizuku.requestPermission(REQUEST_CODE_SHIZUKU)
            }
        } catch (_: Throwable) {
            // Ignored when binder unavailable
        }
    }

    /**
     * Disables Android 12+ Phantom Process Killer via Shizuku (shell UID 2000).
     * Requires Shizuku permission to be granted first.
     */
    suspend fun disablePhantomProcessKiller(): Result<String> = withContext(Dispatchers.IO) {
        if (getStatus() != ShizukuStatus.READY) {
            return@withContext Result.failure(IllegalStateException("Shizuku is not ready or permission not granted."))
        }

        val commands = listOf(
            "device_config set_sync_disabled_for_tests persistent",
            "device_config put activity_manager max_phantom_processes 2147483647",
            "settings put global settings_enable_monitor_phantom_procs false"
        )

        val output = StringBuilder()
        return@withContext try {
            for (cmd in commands) {
                val res = execShell(cmd)
                output.appendLine("$ $cmd")
                if (res.isNotBlank()) output.appendLine(res.trim())
            }
            Result.success(output.toString().ifBlank { "Phantom Process Killer disabled." })
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun execShell(command: String): String {
        // Uses Shizuku.newProcess via reflection (standard approach for Shizuku shell commands)
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        method.isAccessible = true
        val process = method.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
        val stdout = BufferedReader(InputStreamReader(process.inputStream)).readText()
        val stderr = BufferedReader(InputStreamReader(process.errorStream)).readText()
        process.waitFor()
        return (stdout + if (stderr.isNotBlank()) "\n$stderr" else "").trim()
    }
}
