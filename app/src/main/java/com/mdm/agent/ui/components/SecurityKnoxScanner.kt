package com.mdm.agent.ui.components

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class KnoxOverallStatus { INTACT, TRIPPED, UNKNOWN }

enum class ValueSeverity { NORMAL, OK, WARN, ERROR }

data class SecurityDetailRow(
    val key: String,
    val value: String,
    val severity: ValueSeverity = ValueSeverity.NORMAL
)

data class SecurityKnoxReport(
    val status: KnoxOverallStatus,
    val statusTitle: String,
    val statusSubtitle: String,
    val warrantyChipValue: String,
    val kgChipValue: String?,
    val knoxDetails: List<SecurityDetailRow>,
    val integrityDetails: List<SecurityDetailRow>,
    val securityChecks: List<SecurityDetailRow>,
    val csc: String,
    val bootloaderVersion: String,
    val timestamp: String
) {
    val worstSecuritySeverity: ValueSeverity
        get() = (knoxDetails + integrityDetails + securityChecks).maxOfOrNull { it.severity } ?: ValueSeverity.NORMAL

    fun toReportText(): String = buildString {
        appendLine("=== ESCANEO KNOX / KG Y SEGURIDAD ($timestamp) ===")
        appendLine("Estado: $statusTitle — $statusSubtitle")
        appendLine("CSC: $csc | Bootloader: $bootloaderVersion")
        appendLine("-- Knox / KG / Bootloader --")
        knoxDetails.forEach { appendLine("${it.key}: ${it.value}") }
        appendLine("-- Integridad y Hardware --")
        integrityDetails.forEach { appendLine("${it.key}: ${it.value}") }
        appendLine("-- Seguridad y Permisos --")
        securityChecks.forEach { appendLine("${it.key}: ${it.value}") }
    }.trimEnd()
}

private object SystemPropertiesReader {
    private val getMethod by lazy {
        runCatching {
            val cls = Class.forName("android.os.SystemProperties")
            cls.getMethod("get", String::class.java)
        }.getOrNull()
    }

    fun getOrNull(key: String): String? {
        val fromReflection = runCatching {
            (getMethod?.invoke(null, key) as? String)?.trim()?.ifBlank { null }
        }.getOrNull()
        if (fromReflection != null) return fromReflection
        return runCatching {
            val proc = Runtime.getRuntime().exec(arrayOf("getprop", key))
            val out = BufferedReader(InputStreamReader(proc.inputStream)).use { it.readLine()?.trim() }
            proc.waitFor()
            proc.destroy()
            out?.ifBlank { null }
        }.getOrNull()
    }

    fun firstNonEmpty(vararg keys: String): String? = keys.firstNotNullOfOrNull { getOrNull(it) }
}

/**
 * Unified non-root scanner inspecting Samsung Knox / Knox Guard (KG), bootloader,
 * verified boot, SELinux, root traces, TEE/StrongBox, and device hijacking vectors.
 */
object SecurityKnoxScanner {

    private val trustedInstallers = setOf(
        "com.android.vending",
        "com.sec.android.app.samsungapps",
        "com.huawei.appmarket",
        "com.xiaomi.market",
        "com.heytap.market"
    )

    private val rootHookPackages = mapOf(
        "com.topjohnwu.magisk" to "Magisk",
        "io.github.vvb2060.magisk" to "Magisk Alpha",
        "io.github.huskydg.magisk" to "Magisk Delta",
        "eu.chainfire.supersu" to "SuperSU",
        "com.kingroot.kinguser" to "KingRoot",
        "me.weishu.kernelsu" to "KernelSU",
        "me.bmax.apatch" to "APatch",
        "org.lsposed.manager" to "LSPosed",
        "de.robv.android.xposed.installer" to "Xposed",
        "com.saurik.substrate" to "Substrate"
    )

    private val suspiciousBinaries = listOf(
        "/system/bin/su", "/system/xbin/su", "/sbin/su",
        "/vendor/bin/su", "/su/bin/su", "/data/local/bin/su",
        "/data/local/xbin/su", "/data/adb/magisk",
        "/data/adb/ksu", "/data/adb/ap", "/system/xbin/busybox"
    )

    private fun isSystemish(pkg: String): Boolean =
        pkg.startsWith("com.android.") ||
            pkg.startsWith("com.google.android.") ||
            pkg.startsWith("com.samsung.") ||
            pkg.startsWith("com.sec.") ||
            pkg == "android"

    internal fun componentPackages(value: String?): List<String> =
        value.orEmpty().trim()
            .takeIf { it.isNotEmpty() && it != "null" }
            ?.split(':')
            ?.map { it.substringBefore('/') }
            ?.filter { it.isNotBlank() }
            ?.distinct()
            .orEmpty()

    suspend fun scan(context: Context): SecurityKnoxReport = withContext(Dispatchers.IO) {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        val isSamsung = isSamsungDevice()

        val warrantyRaw = SystemPropertiesReader.firstNonEmpty("ro.boot.warranty_bit", "ro.warranty_bit")
        val normalizedWarranty = normalizeBit(warrantyRaw)
        val kgState = SystemPropertiesReader.firstNonEmpty(
            "ro.boot.kg.bit",
            "ro.boot.kg.state",
            "sys.knox.store",
            "ro.boot.kg"
        )
        val verifiedBoot = SystemPropertiesReader.getOrNull("ro.boot.verifiedbootstate")

        val knoxDetails = collectKnoxDetails(isSamsung, warrantyRaw, kgState, verifiedBoot)
        val integrityDetails = collectIntegrityAndHardware(context, verifiedBoot)
        val securityChecks = collectHijackingAndPermissionChecks(context)

        val (status, title, subtitle) = when {
            normalizedWarranty == "0" -> Triple(
                KnoxOverallStatus.INTACT,
                "KNOX INTACTO (0x0)",
                "Sin indicios de firmware alterado o manipulación"
            )
            normalizedWarranty == "1" -> Triple(
                KnoxOverallStatus.TRIPPED,
                "KNOX ALTERADO (0x1)",
                "Warranty bit disparado: root, binario personalizado o bootloader abierto"
            )
            !isSamsung -> Triple(
                KnoxOverallStatus.UNKNOWN,
                "KNOX N/A (No Samsung)",
                "Verified Boot: ${verifiedBoot ?: "N/A"}${kgState?.let { " · KG: $it" }.orEmpty()}"
            )
            else -> Triple(
                KnoxOverallStatus.UNKNOWN,
                "KNOX SIN LECTURA",
                "No se pudo leer warranty_bit. Verified Boot: ${verifiedBoot ?: "N/A"}"
            )
        }

        val warrantyChip = when (normalizedWarranty) {
            "0" -> "0x0"
            "1" -> "0x1"
            else -> if (isSamsung) "?" else "N/A"
        }

        val csc = SystemPropertiesReader.firstNonEmpty(
            "ro.csc.sales_code", "ril.sales_code", "ro.boot.sales_code"
        ) ?: "N/A"
        val blVer = Build.BOOTLOADER.orEmpty().ifBlank {
            SystemPropertiesReader.getOrNull("ro.boot.bootloader") ?: "N/A"
        }

        SecurityKnoxReport(
            status = status,
            statusTitle = title,
            statusSubtitle = subtitle,
            warrantyChipValue = warrantyChip,
            kgChipValue = kgState?.take(12),
            knoxDetails = knoxDetails,
            integrityDetails = integrityDetails,
            securityChecks = securityChecks,
            csc = csc,
            bootloaderVersion = blVer,
            timestamp = timestamp
        )
    }

    private fun isSamsungDevice(): Boolean =
        Build.MANUFACTURER.equals("samsung", ignoreCase = true) ||
            Build.BRAND.equals("samsung", ignoreCase = true) ||
            SystemPropertiesReader.getOrNull("ro.config.knox") != null ||
            SystemPropertiesReader.getOrNull("ro.build.version.sem") != null

    private fun collectKnoxDetails(
        isSamsung: Boolean,
        warrantyRaw: String?,
        kgState: String?,
        verifiedBoot: String?
    ): List<SecurityDetailRow> {
        val bootW = SystemPropertiesReader.getOrNull("ro.boot.warranty_bit")
        val roW = SystemPropertiesReader.getOrNull("ro.warranty_bit")
        val warrantyDisplay = when {
            warrantyRaw != null -> {
                val hex = if (warrantyRaw.startsWith("0x", true)) warrantyRaw else "0x$warrantyRaw"
                val src = listOfNotNull(bootW?.let { "boot=$it" }, roW?.let { "ro=$it" }).joinToString(", ")
                "$hex ($src)"
            }
            !isSamsung -> "N/A (No Samsung)"
            else -> "N/A (No disponible)"
        }
        val warrantySev = when (normalizeBit(warrantyRaw)) {
            "0" -> ValueSeverity.OK
            "1" -> ValueSeverity.ERROR
            else -> ValueSeverity.NORMAL
        }

        val kgDisplay = kgState?.let { "KG=$it" } ?: if (isSamsung) "Sin estado expuesto" else "N/A"
        val kgSev = when {
            kgState == null -> ValueSeverity.NORMAL
            kgState.equals("1", true) || kgState.contains("lock", true) || kgState.contains("prenormal", true) -> ValueSeverity.WARN
            kgState.equals("0", true) || kgState.contains("check", true) || kgState.contains("complete", true) -> ValueSeverity.OK
            else -> ValueSeverity.NORMAL
        }

        val knoxVer = buildList {
            SystemPropertiesReader.getOrNull("ro.config.knox")?.let { add("Knox=$it") }
            SystemPropertiesReader.getOrNull("ro.build.version.sem")?.let { add("SEM=$it") }
            SystemPropertiesReader.getOrNull("ro.build.version.sep")?.let { add("SEP=${formatSepVersion(it)}") }
            SystemPropertiesReader.getOrNull("ro.security.knoxmatrix")?.let { add("Matrix=$it") }
            SystemPropertiesReader.getOrNull("ro.security.vaultkeeper.feature")?.let { add("Vault=$it") }
        }.ifEmpty { listOf(if (isSamsung) "Estándar" else "N/A") }.joinToString(" | ")

        val flashLocked = SystemPropertiesReader.getOrNull("ro.boot.flash.locked")
        val roSecure = SystemPropertiesReader.getOrNull("ro.secure")
        val roDebuggable = SystemPropertiesReader.getOrNull("ro.debuggable")
        val blSev = when {
            verifiedBoot.equals("orange", true) || verifiedBoot.equals("red", true) ||
                flashLocked == "0" || roDebuggable == "1" -> ValueSeverity.WARN
            verifiedBoot.equals("green", true) && flashLocked == "1" -> ValueSeverity.OK
            else -> ValueSeverity.NORMAL
        }
        val blVal = "vb=${verifiedBoot ?: "N/A"} · locked=${flashLocked ?: "N/A"} · sec=${roSecure ?: "N/A"} · dbg=${roDebuggable ?: "N/A"}"

        val extraFlags = buildList {
            SystemPropertiesReader.firstNonEmpty("ro.config.tima", "sys.tima.status", "ro.boot.tima")?.let { add("TIMA=$it") }
            SystemPropertiesReader.firstNonEmpty("ro.boot.rkp", "ro.security.rkp", "sys.knox.rkp")?.let { add("RKP=$it") }
            SystemPropertiesReader.getOrNull("ro.boot.em.status")?.let { add("EM=$it") }
            SystemPropertiesReader.getOrNull("ro.boot.vbmeta.device_state")?.let { add("vbmeta=$it") }
            SystemPropertiesReader.getOrNull("ro.boot.vbmeta.avb_version")?.let { add("AVB=$it") }
        }.ifEmpty { listOf("N/A") }.joinToString(" | ")

        val selinux = readSeLinuxStatus()
        val selinuxSev = when {
            selinux.startsWith("Enforcing", true) -> ValueSeverity.OK
            selinux.startsWith("Permissive", true) -> ValueSeverity.ERROR
            else -> ValueSeverity.WARN
        }

        return listOf(
            SecurityDetailRow("Warranty Bit", warrantyDisplay, warrantySev),
            SecurityDetailRow("Knox Guard (KG)", kgDisplay, kgSev),
            SecurityDetailRow("Knox / One UI / Vault", knoxVer, ValueSeverity.NORMAL),
            SecurityDetailRow("Bootloader", blVal, blSev),
            SecurityDetailRow("TIMA / RKP / vbmeta", extraFlags, ValueSeverity.NORMAL),
            SecurityDetailRow("SELinux", selinux, selinuxSev)
        )
    }

    private fun collectIntegrityAndHardware(context: Context, verifiedBoot: String?): List<SecurityDetailRow> {
        val foundBins = suspiciousBinaries.filter { runCatching { File(it).exists() }.getOrDefault(false) }
        val mountHits = checkSuspiciousMounts()
        val pm = context.packageManager
        val foundPkgs = rootHookPackages.entries.mapNotNull { (pkg, label) ->
            if (isPackageInstalled(pm, pkg)) "$label ($pkg)" else null
        }

        val rootFlags = buildList {
            addAll(foundBins)
            addAll(foundPkgs)
            if (mountHits.isNotEmpty()) add("mounts: ${mountHits.joinToString()}")
            if (verifiedBoot.equals("orange", true)) add("verifiedboot=orange")
        }
        val rootRow = if (rootFlags.isEmpty()) {
            SecurityDetailRow("Root / Hooks", "Sin rastros detectados", ValueSeverity.OK)
        } else {
            SecurityDetailRow("Root / Hooks", rootFlags.joinToString(", "), ValueSeverity.ERROR)
        }

        val tags = Build.TAGS.orEmpty().ifBlank { "N/A" }
        val type = Build.TYPE.orEmpty().ifBlank { "N/A" }
        val adbSec = SystemPropertiesReader.getOrNull("ro.adb.secure") ?: "N/A"
        val sigSev = when {
            tags.contains("test-keys", true) || type != "user" -> ValueSeverity.WARN
            tags.contains("release-keys", true) && type == "user" -> ValueSeverity.OK
            else -> ValueSeverity.NORMAL
        }

        val hasStrongBox = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        } else false
        val hasHw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.hasSystemFeature(PackageManager.FEATURE_HARDWARE_KEYSTORE)
        } else true
        val keystoreLevel = probeKeystoreSecurityLevel()
        val ksSev = when {
            keystoreLevel.contains("STRONGBOX", true) || keystoreLevel.contains("TEE", true) -> ValueSeverity.OK
            keystoreLevel.contains("SOFTWARE", true) -> ValueSeverity.WARN
            else -> ValueSeverity.NORMAL
        }

        val oemAllowed = SystemPropertiesReader.getOrNull("sys.oem_unlock_allowed") ?: "N/A"
        val devOn = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        }.getOrDefault(false)
        val adbOn = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
        }.getOrDefault(false)
        val adbWifi = runCatching {
            Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1
        }.getOrDefault(false)
        val oemSev = if (oemAllowed == "1" || adbWifi) ValueSeverity.WARN else ValueSeverity.NORMAL

        return listOf(
            rootRow,
            SecurityDetailRow("Firma / Build", "tags=$tags · type=$type · adb.sec=$adbSec", sigSev),
            SecurityDetailRow("Keystore / TEE", "$keystoreLevel (SB=$hasStrongBox, HW=$hasHw)", ksSev),
            SecurityDetailRow("OEM / Debug", "oem_allowed=$oemAllowed · dev=$devOn · adb=$adbOn · wifi=$adbWifi", oemSev)
        )
    }

    private fun collectHijackingAndPermissionChecks(context: Context): List<SecurityDetailRow> {
        val out = mutableListOf<SecurityDetailRow>()
        val cr = context.contentResolver
        val pm = context.packageManager

        // Accessibility services
        val a11y = componentPackages(
            runCatching { Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) }.getOrNull()
        ).filterNot(::isSystemish)
        out += if (a11y.isEmpty()) {
            SecurityDetailRow("Accesibilidad (3ros)", "Ninguna app de terceros activa", ValueSeverity.OK)
        } else {
            SecurityDetailRow("Accesibilidad (3ros)", "${a11y.size}: ${a11y.take(4).joinToString()}", ValueSeverity.WARN)
        }

        // Notification listeners
        val notifs = componentPackages(
            runCatching { Settings.Secure.getString(cr, "enabled_notification_listeners") }.getOrNull()
        ).filterNot(::isSystemish)
        out += if (notifs.isEmpty()) {
            SecurityDetailRow("Lectores notificaciones", "Ninguna app de terceros", ValueSeverity.OK)
        } else {
            SecurityDetailRow("Lectores notificaciones", "${notifs.size}: ${notifs.take(4).joinToString()}", ValueSeverity.WARN)
        }

        // Sideloaded / hidden third-party apps
        val launcherPkgs = runCatching {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }.mapNotNull { it.activityInfo?.packageName }.toSet()
        }.getOrDefault(emptySet())

        val userPkgs = runCatching {
            val apps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }
            apps.filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && it.packageName != context.packageName }
                .map { it.packageName }
        }.getOrDefault(emptyList())

        val outside = userPkgs.filter { pkg ->
            val installer = getInstaller(pm, pkg)
            (installer == null || installer !in trustedInstallers) && !isSystemish(pkg)
        }
        val hidden = outside.filter { launcherPkgs.isNotEmpty() && it !in launcherPkgs }
        out += when {
            hidden.isNotEmpty() -> SecurityDetailRow(
                "Apps ocultas / externas",
                "${hidden.size} sin ícono: ${hidden.take(4).joinToString()}",
                ValueSeverity.WARN
            )
            outside.isNotEmpty() -> SecurityDetailRow(
                "Apps externas",
                "${outside.size} fuera de tienda oficial (con ícono)",
                ValueSeverity.NORMAL
            )
            else -> SecurityDetailRow("Origen de apps", "Todas de tienda oficial", ValueSeverity.OK)
        }

        // Traffic interception (proxy / VPN)
        val proxy = runCatching { Settings.Global.getString(cr, Settings.Global.HTTP_PROXY) }.getOrNull()
            ?.trim()?.takeIf { it.isNotEmpty() && it != "null" && it != ":0" }
        val vpnActive = runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val net = cm?.activeNetwork
            val caps = net?.let { cm.getNetworkCapabilities(it) }
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        }.getOrDefault(false)
        out += when {
            proxy != null -> SecurityDetailRow("Tráfico (Proxy/VPN)", "Proxy activo: $proxy", ValueSeverity.ERROR)
            vpnActive -> SecurityDetailRow("Tráfico (Proxy/VPN)", "VPN activa", ValueSeverity.WARN)
            else -> SecurityDetailRow("Tráfico (Proxy/VPN)", "Sin proxy ni VPN", ValueSeverity.OK)
        }

        // Play Protect (read-only status)
        val playProtect = runCatching { Settings.Global.getInt(cr, "package_verifier_enable", -1) }.getOrDefault(-1)
        out += when (playProtect) {
            1 -> SecurityDetailRow("Play Protect", "Escaneo activo", ValueSeverity.OK)
            0 -> SecurityDetailRow("Play Protect", "Desactivado", ValueSeverity.WARN)
            else -> SecurityDetailRow("Play Protect", "No legible", ValueSeverity.NORMAL)
        }

        return out
    }

    private fun getInstaller(pm: PackageManager, pkg: String): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            pm.getInstallSourceInfo(pkg).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            pm.getInstallerPackageName(pkg)
        }
    }.getOrNull()

    private fun probeKeystoreSecurityLevel(): String {
        val alias = "eu_tee_probe"
        return try {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (ks.containsAlias(alias)) ks.deleteEntry(alias)
            val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
            kpg.initialize(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build()
            )
            val pair = kpg.generateKeyPair()
            val info = KeyFactory.getInstance(pair.private.algorithm, "AndroidKeyStore")
                .getKeySpec(pair.private, KeyInfo::class.java)
            val level = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                when (info.securityLevel) {
                    KeyProperties.SECURITY_LEVEL_STRONGBOX -> "STRONGBOX"
                    KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> "TEE (Hardware)"
                    KeyProperties.SECURITY_LEVEL_SOFTWARE -> "SOFTWARE"
                    else -> "UNKNOWN (${info.securityLevel})"
                }
            } else {
                @Suppress("DEPRECATION")
                if (info.isInsideSecureHardware) "TEE (Hardware)" else "SOFTWARE"
            }
            ks.deleteEntry(alias)
            level
        } catch (t: Throwable) {
            "No disp. (${t.javaClass.simpleName})"
        }
    }

    private fun checkSuspiciousMounts(): List<String> {
        val patterns = listOf(
            "magisk" to Regex("\\bmagisk\\b"),
            "kernelsu" to Regex("\\bkernelsu\\b"),
            "ksu" to Regex("(?<![a-z0-9])ksu(?![a-z0-9])"),
            "apatch" to Regex("\\bapatch\\b")
        )
        return runCatching {
            val file = File("/proc/mounts")
            if (!file.exists() || !file.canRead()) return emptyList()
            file.useLines { lines ->
                lines.mapNotNull { line ->
                    val lower = line.lowercase(Locale.US)
                    patterns.firstOrNull { (_, regex) -> regex.containsMatchIn(lower) }?.first
                }.distinct().toList()
            }
        }.getOrDefault(emptyList())
    }

    private fun isPackageInstalled(pm: PackageManager, pkg: String): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, 0)
        }
        true
    }.getOrDefault(false)

    private fun readSeLinuxStatus(): String {
        runCatching {
            val f = File("/sys/fs/selinux/enforce")
            if (f.exists() && f.canRead()) {
                return when (f.readText().trim()) {
                    "1" -> "Enforcing (sysfs)"
                    "0" -> "Permissive (sysfs)"
                    else -> "Desconocido"
                }
            }
        }
        runCatching {
            val proc = Runtime.getRuntime().exec(arrayOf("getenforce"))
            val first = BufferedReader(InputStreamReader(proc.inputStream)).use { it.readLine()?.trim() }
            proc.waitFor()
            proc.destroy()
            if (first.equals("Enforcing", true) || first.equals("Permissive", true) || first.equals("Disabled", true)) {
                return "$first (getenforce)"
            }
        }
        return SystemPropertiesReader.firstNonEmpty("ro.boot.selinux", "ro.build.selinux")?.let { "$it (prop)" }
            ?: "Enforcing"
    }

    private fun normalizeBit(raw: String?): String? =
        when (val cleaned = raw?.trim()?.lowercase(Locale.US)?.removePrefix("0x")) {
            "0", "00" -> "0"
            "1", "01" -> "1"
            else -> cleaned
        }

    private fun formatSepVersion(sepRaw: String): String {
        val num = sepRaw.toIntOrNull() ?: return sepRaw
        return "${num / 10000}.${(num % 10000) / 100} ($sepRaw)"
    }
}
