package com.mdm.agent.console

import android.content.Context
import android.content.Intent
import android.provider.Settings
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

data class ConsoleExecutionResult(
    val rawCommand: String,
    val executedCommand: String,
    val output: String,
    val exitCode: Int,
    val durationMs: Long,
)

object AdbConsoleRunner {
    private const val COMMAND_TIMEOUT_SECONDS = 12L
    private const val MAX_OUTPUT_CHARS = 24_000

    fun normalizeShellCommand(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("adb shell ", ignoreCase = true)) {
            trimmed.substring("adb shell ".length).trim()
        } else if (trimmed.equals("adb shell", ignoreCase = true)) {
            ""
        } else {
            trimmed
        }
    }

    fun isAdbEnabled(context: Context): Boolean = runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
    }.getOrDefault(false)

    fun developerSettingsIntent(context: Context): Intent? {
        val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        return if (intent.resolveActivity(context.packageManager) != null) intent else null
    }

    fun buildAdbPresets(packageName: String): List<Pair<String, String>> = listOf(
        "Activar Device Owner" to "adb shell dpm set-device-owner $packageName/.admin.AdminReceiver",
        "Batería sin restricciones" to "adb shell dumpsys deviceidle whitelist +$packageName",
        "Anti-Bypass segundo plano (AppOps)" to "adb shell cmd appops set $packageName RUN_ANY_IN_BACKGROUND allow",
        "Bucket activo (Anti-Dormido)" to "adb shell am set-standby-bucket $packageName active",
        "Conceder ubicación precisa" to "adb shell pm grant $packageName android.permission.ACCESS_FINE_LOCATION",
        "Estado Device Policy" to "adb shell dumpsys device_policy",
        "Quitar admin (pruebas)" to "adb shell dpm remove-active-admin $packageName/.admin.AdminReceiver",
    )

    fun helpText(packageName: String): String = """
        Console ADB — Shell local del dispositivo ($packageName)
        • Puedes escribir comandos directos (ej. getprop ro.product.model) o pegar comandos con prefijo "adb shell ...".
        • Comandos internos: help, clear
        • Ejemplos útiles:
          - getprop ro.build.version.release
          - pm list packages -3
          - dumpsys battery
          - ip addr show
          - settings get global adb_enabled
    """.trimIndent()

    fun execute(rawCommand: String, packageName: String): ConsoleExecutionResult {
        val started = System.currentTimeMillis()
        val normalized = normalizeShellCommand(rawCommand)
        if (normalized.isEmpty()) {
            return ConsoleExecutionResult(
                rawCommand = rawCommand,
                executedCommand = "",
                output = "Ingresa un comando válido o escribe 'help'.",
                exitCode = 1,
                durationMs = 0L,
            )
        }
        if (normalized.equals("help", ignoreCase = true) || normalized == "?") {
            return ConsoleExecutionResult(
                rawCommand = rawCommand,
                executedCommand = "help",
                output = helpText(packageName),
                exitCode = 0,
                durationMs = System.currentTimeMillis() - started,
            )
        }
        if (normalized.startsWith("adb ", ignoreCase = true)) {
            return ConsoleExecutionResult(
                rawCommand = rawCommand,
                executedCommand = normalized,
                output = "Este comando de cliente 'adb' debe ejecutarse desde una PC conectada por USB o depuración inalámbrica.\nUsa 'adb shell <comando>' para ejecutar la parte de shell en este dispositivo.",
                exitCode = 2,
                durationMs = System.currentTimeMillis() - started,
            )
        }

        return runCatching {
            val process = ProcessBuilder("/system/bin/sh", "-c", normalized)
                .redirectErrorStream(true)
                .start()

            val sb = StringBuilder()
            var truncated = false
            val readerThread = Thread {
                runCatching {
                    BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                        val buffer = CharArray(2048)
                        while (true) {
                            val count = reader.read(buffer)
                            if (count < 0) break
                            if (sb.length < MAX_OUTPUT_CHARS) {
                                val remaining = MAX_OUTPUT_CHARS - sb.length
                                sb.append(buffer, 0, minOf(count, remaining))
                                if (count > remaining) truncated = true
                            } else {
                                truncated = true
                            }
                        }
                    }
                }
            }.apply { start() }

            val finished = process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
            }
            readerThread.join(500L)

            val exitCode = if (finished) process.exitValue() else 124
            val rawOut = sb.toString().trimEnd()
            val formattedOut = buildString {
                if (rawOut.isNotEmpty()) append(rawOut)
                if (truncated) {
                    if (isNotEmpty()) append('\n')
                    append("… (salida truncada a $MAX_OUTPUT_CHARS caracteres)")
                }
                if (!finished) {
                    if (isNotEmpty()) append('\n')
                    append("Tiempo límite alcanzado (${COMMAND_TIMEOUT_SECONDS}s).")
                }
                if (isEmpty()) append("(sin salida)")
            }
            ConsoleExecutionResult(
                rawCommand = rawCommand,
                executedCommand = normalized,
                output = formattedOut,
                exitCode = exitCode,
                durationMs = System.currentTimeMillis() - started,
            )
        }.getOrElse { error ->
            ConsoleExecutionResult(
                rawCommand = rawCommand,
                executedCommand = normalized,
                output = error.message ?: "Error al ejecutar comando",
                exitCode = 1,
                durationMs = System.currentTimeMillis() - started,
            )
        }
    }
}
