package com.mdm.agent.core

import android.app.ActivityManager
import android.content.Context
import java.util.concurrent.TimeUnit

/**
 * Centralizes safe package process termination and strict package/property validation
 * to avoid duplicating raw shell execution across controllers.
 */
object ProcessControlHelper {
    private val packageRegex = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$")
    private val systemPropertyKeyRegex = Regex("^[a-zA-Z0-9._-]+$")

    data class StopResult(
        val backgroundKilled: Boolean,
        val forceStopped: Boolean,
    )

    fun isValidPackageName(packageName: String?): Boolean {
        val clean = packageName?.trim().orEmpty()
        return clean.length in 3..255 && packageRegex.matches(clean)
    }

    fun isValidSystemPropertyKey(key: String?): Boolean {
        val clean = key?.trim().orEmpty()
        return clean.length in 1..128 && systemPropertyKeyRegex.matches(clean)
    }

    fun stopPackageProcesses(
        context: Context,
        packageName: String,
        timeoutSeconds: Long = 2L,
        allowShellFallback: Boolean = false,
    ): StopResult {
        val cleanPkg = packageName.trim()
        if (!isValidPackageName(cleanPkg) || cleanPkg == context.packageName) {
            return StopResult(backgroundKilled = false, forceStopped = false)
        }

        val backgroundKilled = runCatching {
            val am = context.getSystemService(ActivityManager::class.java)
            am?.killBackgroundProcesses(cleanPkg)
            am != null
        }.getOrDefault(false)

        var forceStopped = false
        if (allowShellFallback) {
            runCatching {
                val process = ProcessBuilder("am", "force-stop", cleanPkg)
                    .redirectErrorStream(true)
                    .start()
                if (process.waitFor(timeoutSeconds.coerceIn(1L, 5L), TimeUnit.SECONDS)) {
                    forceStopped = process.exitValue() == 0
                } else {
                    process.destroyForcibly()
                }
            }.onFailure { err ->
                MdmLogger.w("force-stop fallback unavailable for $cleanPkg: ${err.message}")
            }
        }
        return StopResult(backgroundKilled = backgroundKilled, forceStopped = forceStopped)
    }
}
