package com.mdm.agent.console

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.UserManager
import android.provider.Settings
import com.mdm.agent.admin.AdminReceiver
import com.mdm.agent.vpn.BlocklistRepository
import com.mdm.agent.vpn.MdmVpnService
import com.mdm.agent.vpn.Prefs
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

data class ConsoleExecutionResult(
    val rawCommand: String,
    val executedCommand: String,
    val output: String,
    val exitCode: Int,
    val durationMs: Long,
)

data class AdbVerificationStatus(
    val adbEnabled: Boolean,
    val developerOptionsEnabled: Boolean,
    val debuggingRestrictedByPolicy: Boolean,
    val isDeviceOwner: Boolean,
) {
    val isReadyForAdb: Boolean
        get() = adbEnabled && !debuggingRestrictedByPolicy
}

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

    fun isDeveloperOptionsEnabled(context: Context): Boolean = runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
    }.getOrDefault(false)

    fun isDebuggingRestrictedByPolicy(context: Context): Boolean {
        val um = context.getSystemService(UserManager::class.java)
        val userRestricted = runCatching {
            um?.hasUserRestriction(UserManager.DISALLOW_DEBUGGING_FEATURES) == true
        }.getOrDefault(false)
        if (userRestricted) return true

        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return false
        if (!dpm.isDeviceOwnerApp(context.packageName)) return false
        return runCatching {
            dpm.getUserRestrictions(AdminReceiver.getComponentName(context))
                .getBoolean(UserManager.DISALLOW_DEBUGGING_FEATURES, false)
        }.getOrDefault(false)
    }

    fun verifyAdbStatus(context: Context): AdbVerificationStatus {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        val isDo = dpm?.isDeviceOwnerApp(context.packageName) == true
        return AdbVerificationStatus(
            adbEnabled = isAdbEnabled(context),
            developerOptionsEnabled = isDeveloperOptionsEnabled(context),
            debuggingRestrictedByPolicy = isDebuggingRestrictedByPolicy(context),
            isDeviceOwner = isDo,
        )
    }

    fun enableAdbViaDeviceOwner(context: Context): Pair<Boolean, String> {
        val appContext = context.applicationContext
        val dpm = appContext.getSystemService(DevicePolicyManager::class.java)
            ?: return false to "DevicePolicyManager no disponible."
        if (!dpm.isDeviceOwnerApp(appContext.packageName)) {
            return false to "MDM-EU debe ser Device Owner para activar ADB por política."
        }
        val admin = AdminReceiver.getComponentName(appContext)
        return runCatching {
            dpm.clearUserRestriction(admin, UserManager.DISALLOW_DEBUGGING_FEATURES)
            Prefs(appContext).apply {
                setRestrictionEnabled(UserManager.DISALLOW_DEBUGGING_FEATURES, false)
                adbKeepEnabledByAdmin = true
            }
            com.mdm.agent.admin.AntiResetGuard.syncDirectBootFlags(appContext, adbEnabledByAdmin = true)
            runCatching {
                dpm.setGlobalSetting(admin, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, "1")
            }
            dpm.setGlobalSetting(admin, Settings.Global.ADB_ENABLED, "1")

            val status = verifyAdbStatus(appContext)
            when {
                status.debuggingRestrictedByPolicy ->
                    false to "DISALLOW_DEBUGGING_FEATURES sigue activo en el sistema."
                !status.adbEnabled ->
                    false to "El sistema rechazó o ignoró adb_enabled = 1."
                else ->
                    true to "ADB activado y verificado (adb_enabled = 1)."
            }
        }.getOrElse { err ->
            false to (err.message ?: "No se pudo activar ADB.")
        }
    }

    fun disableAdbViaDeviceOwner(context: Context): Pair<Boolean, String> {
        val appContext = context.applicationContext
        val dpm = appContext.getSystemService(DevicePolicyManager::class.java)
            ?: return false to "DevicePolicyManager no disponible."
        if (!dpm.isDeviceOwnerApp(appContext.packageName)) {
            return false to "MDM-EU debe ser Device Owner para desactivar ADB por política."
        }
        val admin = AdminReceiver.getComponentName(appContext)
        return runCatching {
            Prefs(appContext).adbKeepEnabledByAdmin = false
            com.mdm.agent.admin.AntiResetGuard.syncDirectBootFlags(appContext, adbEnabledByAdmin = false)
            dpm.setGlobalSetting(admin, Settings.Global.ADB_ENABLED, "0")
            val stillEnabled = isAdbEnabled(appContext)
            if (!stillEnabled) {
                true to "ADB desactivado y verificado (adb_enabled = 0)."
            } else {
                false to "adb_enabled sigue en 1 en el sistema."
            }
        }.getOrElse { err ->
            false to (err.message ?: "No se pudo desactivar ADB.")
        }
    }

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

        if (normalized.any { it == '\u0000' || (it.isISOControl() && it != '\t') }) {
            return ConsoleExecutionResult(
                rawCommand = rawCommand,
                executedCommand = normalized,
                output = "El comando contiene caracteres de control no permitidos.",
                exitCode = 1,
                durationMs = System.currentTimeMillis() - started,
            )
        }
        val blockedReason = blockedCommandReason(normalized)
        if (blockedReason != null) {
            return ConsoleExecutionResult(
                rawCommand = rawCommand,
                executedCommand = normalized,
                output = blockedReason,
                exitCode = 126,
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

    fun parseDebloatPackagesFromScript(scriptText: String): List<String> {
        val out = LinkedHashSet<String>()
        var insideList = false
        scriptText.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("AD_BLOAT_PACKAGES=")) {
                insideList = true
                return@forEach
            }
            if (insideList) {
                if (line == "\"") {
                    insideList = false
                    return@forEach
                }
                if (line.isNotEmpty() && !line.startsWith("#") && '.' in line && ' ' !in line) {
                    out.add(line)
                }
            }
        }
        return out.toList()
    }

    fun loadDebloatAdsScript(context: Context): String = runCatching {
        context.assets.open("debloatads.sh").bufferedReader(Charsets.UTF_8).use { it.readText() }
    }.getOrDefault("")

    fun executeDebloatAds(
        context: Context,
        onLogLine: (String) -> Unit = {},
    ): ConsoleExecutionResult {
        val appContext = context.applicationContext
        val started = System.currentTimeMillis()
        val lines = ArrayList<String>()
        fun emit(line: String) {
            lines.add(line)
            onLogLine(line)
        }

        val scriptText = loadDebloatAdsScript(appContext)
        if (scriptText.isBlank()) {
            val msg = "[error] No se encontró assets/debloatads.sh."
            emit(msg)
            return ConsoleExecutionResult(
                rawCommand = "sh debloatads.sh",
                executedCommand = "sh debloatads.sh",
                output = msg,
                exitCode = 1,
                durationMs = System.currentTimeMillis() - started,
            )
        }

        val scriptFile = File(appContext.filesDir, "debloatads.sh")
        runCatching {
            scriptFile.writeText(scriptText, Charsets.UTF_8)
            scriptFile.setExecutable(true, true)
        }

        val targetPackages = parseDebloatPackagesFromScript(scriptText)
        emit("[1/4] Script debloatads.sh cargado (${targetPackages.size} paquetes de adware/telemetría).")

        val pm = appContext.packageManager
        val installedMap = loadInstalledPackagesMap(pm)
        val matched = targetPackages.filter { it in installedMap && it != appContext.packageName }
        emit("[2/4] Escaneo de paquetes instalados: ${matched.size} detectados.")

        val dpm = appContext.getSystemService(DevicePolicyManager::class.java)
        val isDo = dpm?.isDeviceOwnerApp(appContext.packageName) == true
        val admin = AdminReceiver.getComponentName(appContext)
        val prefs = Prefs(appContext)

        var blockedByDo = 0
        var shellModified = 0

        if (matched.isEmpty()) {
            emit("  • Sin bloatware publicitario activo en el equipo.")
        } else {
            matched.forEach { pkg ->
                val label = installedMap[pkg]?.applicationInfo?.let {
                    runCatching { pm.getApplicationLabel(it).toString() }.getOrDefault(pkg)
                } ?: pkg

                prefs.setWifiBlocked(pkg, true)
                prefs.setMobileBlocked(pkg, true)

                if (isDo && dpm != null) {
                    val suspended = runCatching {
                        dpm.setPackagesSuspended(admin, arrayOf(pkg), true).isEmpty()
                    }.getOrDefault(false)
                    val hidden = runCatching {
                        dpm.setApplicationHidden(admin, pkg, true)
                    }.getOrDefault(false)
                    if (hidden) {
                        prefs.setPackageBlacklistState(pkg, "HIDE")
                    } else if (suspended) {
                        prefs.setPackageBlacklistState(pkg, "SUSPEND")
                    }
                    if (hidden || suspended) {
                        blockedByDo++
                        emit("  ✓ [DO] $pkg ($label) -> oculto/suspendido + sin red")
                    } else {
                        emit("  • [DO] $pkg ($label) -> bloqueado en firewall Wi-Fi/Datos")
                    }
                } else {
                    emit("  • [DETECTADO] $pkg ($label) -> marcado en firewall local")
                }
            }
        }

        emit("[3/4] Ejecutando /system/bin/sh debloatads.sh...")
        var shellExit = 0
        runCatching {
            val process = ProcessBuilder("/system/bin/sh", scriptFile.absolutePath)
                .redirectErrorStream(true)
                .start()
            val readerThread = Thread {
                runCatching {
                    BufferedReader(InputStreamReader(process.inputStream)).useLines { seq ->
                        seq.forEach { line ->
                            val clean = line.trimEnd()
                            if (clean.isNotEmpty()) {
                                if (clean.startsWith("[sh] DESHABILITADO:") || clean.startsWith("[sh] DESINSTALADO:")) {
                                    shellModified++
                                }
                                emit("  $clean")
                            }
                        }
                    }
                }
            }.apply { start() }
            val finished = process.waitFor(20L, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                shellExit = 124
                emit("  [sh] Tiempo límite alcanzado (20s).")
            } else {
                shellExit = process.exitValue()
            }
            readerThread.join(500L)
        }.onFailure { err ->
            shellExit = 1
            emit("  [sh] Aviso shell: ${err.message ?: "error"}")
        }

        emit("[4/4] Reforzando protección anti-anuncios...")
        val adDomains = loadBuiltInAdsDomains(appContext)
        val addedAds = if (adDomains.isNotEmpty()) {
            BlocklistRepository(appContext).blockAdDomains(adDomains)
        } else {
            0
        }
        if (addedAds > 0) {
            MdmVpnService.rebuildIfActive(appContext)
        }
        emit("  ✓ Reglas DNS anti-anuncios aplicadas (${adDomains.size} dominios, $addedAds nuevos).")

        val duration = System.currentTimeMillis() - started
        val modeNote = if (isDo) "Device Owner + Shell" else "Firewall/DNS + Shell (sin DO)"
        emit("[done] debloatads.sh finalizado en ${duration}ms · modo=$modeNote · detectados=${matched.size} · bloqueadosDO=$blockedByDo · shell=$shellModified")

        return ConsoleExecutionResult(
            rawCommand = "sh debloatads.sh",
            executedCommand = "sh debloatads.sh",
            output = lines.joinToString("\n"),
            exitCode = if (blockedByDo > 0 || shellModified > 0 || matched.isEmpty()) 0 else shellExit,
            durationMs = duration,
        )
    }

    private fun loadBuiltInAdsDomains(context: Context): List<String> = runCatching {
        context.assets.open("blocklists/ads.txt").bufferedReader(Charsets.UTF_8).useLines { seq ->
            seq.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
        }
    }.getOrDefault(emptyList())

    private fun loadInstalledPackagesMap(pm: PackageManager): Map<String, PackageInfo> {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            PackageManager.MATCH_UNINSTALLED_PACKAGES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_UNINSTALLED_PACKAGES
        }
        val list = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(flags)
            }
        }.getOrDefault(emptyList())
        return list.associateBy { it.packageName }
    }

    internal fun blockedCommandReason(command: String): String? {
        val lower = command.lowercase().replace(Regex("\\s+"), " ").trim()
        val destructivePatterns = listOf(
            Regex("""(^|[;&|]\s*)rm\s+-[a-z]*r[a-z]*f[a-z]*\s+/\s*($|[;&|])"""),
            Regex("""(^|[;&|]\s*)mkfs(\.[a-z0-9]+)?\b"""),
            Regex("""(^|[;&|]\s*)dd\b.*\bof=/dev/"""),
        )
        return if (destructivePatterns.any { it.containsMatchIn(lower) }) {
            "Comando bloqueado por seguridad en la consola local."
        } else {
            null
        }
    }
}
