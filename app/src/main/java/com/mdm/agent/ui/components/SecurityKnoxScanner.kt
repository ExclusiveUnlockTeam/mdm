package com.mdm.agent.ui.components

import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.UserManager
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

enum class SecurityBannerTone { OK, INFO, WARN, ERROR }

enum class ValueSeverity { NORMAL, OK, WARN, ERROR }

data class SecurityDetailRow(
    val key: String,
    val value: String,
    val severity: ValueSeverity = ValueSeverity.NORMAL
)

data class SecurityKnoxReport(
    val status: KnoxOverallStatus,
    val bannerTone: SecurityBannerTone,
    val statusTitle: String,
    val statusSubtitle: String,
    val mdmChipValue: String,
    val mdmChipSeverity: ValueSeverity,
    val verifiedBootChipValue: String?,
    val warrantyChipValue: String?,
    val kgChipValue: String?,
    val mdmDetails: List<SecurityDetailRow>,
    val integrityDetails: List<SecurityDetailRow>,
    val securityChecks: List<SecurityDetailRow>,
    val oemKnoxDetails: List<SecurityDetailRow>,
    val csc: String,
    val bootloaderVersion: String,
    val timestamp: String
) {
    val worstSecuritySeverity: ValueSeverity
        get() = (mdmDetails + integrityDetails + securityChecks + oemKnoxDetails)
            .maxOfOrNull { it.severity } ?: ValueSeverity.NORMAL

    fun toReportText(): String = buildString {
        appendLine("=== ESCANEO MDM / IT ADMIN Y SEGURIDAD ($timestamp) ===")
        appendLine("Estado: $statusTitle — $statusSubtitle")
        appendLine("MDM: $mdmChipValue | Verified Boot: ${verifiedBootChipValue ?: "N/A"} | CSC: $csc | BL: $bootloaderVersion")
        appendLine("-- MDM / IT Admin / Políticas --")
        mdmDetails.forEach { appendLine("${it.key}: ${it.value}") }
        appendLine("-- Integridad, Bootloader y Hardware --")
        integrityDetails.forEach { appendLine("${it.key}: ${it.value}") }
        appendLine("-- Seguridad y Permisos --")
        securityChecks.forEach { appendLine("${it.key}: ${it.value}") }
        if (oemKnoxDetails.isNotEmpty()) {
            appendLine("-- Detalles OEM · Knox / KG --")
            oemKnoxDetails.forEach { appendLine("${it.key}: ${it.value}") }
        }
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
 * Universal non-root scanner inspecting Android Enterprise / MDM / IT Admin status,
 * active device admins, restrictions, encryption, verified boot, SELinux, root traces,
 * TEE/StrongBox, hijacking vectors, and OEM Knox / KG details when present.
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

    private val knownMdmAgents = linkedMapOf(
        "com.google.android.apps.work.clouddpc" to "Android Device Policy",
        "com.google.android.apps.enterprise.dmagent" to "Google DM Agent",
        "com.microsoft.windowsintune.companyportal" to "Microsoft Intune",
        "com.airwatch.androidagent" to "Workspace ONE",
        "com.mobileiron" to "MobileIron / Ivanti",
        "com.mobileiron.anyware.android" to "Ivanti Go",
        "net.soti.mobicontrol.androidwork" to "SOTI MobiControl",
        "net.soti.mobicontrol.elm" to "SOTI ELM",
        "com.meraki.sm" to "Cisco Meraki SM",
        "com.jamf.trust" to "Jamf Trust",
        "com.promobitech.mobilock" to "Scalefusion",
        "com.nix" to "SureMDM",
        "com.miradore.client" to "Miradore",
        "com.manageengine.mdm.android" to "ManageEngine MDM",
        "com.hexnode.mdm" to "Hexnode MDM",
        "io.shoonya.shoonyadpc" to "Esper DPC",
        "com.samsung.android.kgclient" to "Knox Guard Client",
        "com.samsung.android.knox.kpecore" to "Knox PE Core",
        "com.samsung.android.mdm" to "Samsung MDM",
        "com.samsung.klmsagent" to "Knox License Agent",
        "com.sec.enterprise.knox.cloudmdm.smdms" to "Knox Manage",
        "com.payjoy.status" to "PayJoy Status",
        "com.payjoy.access" to "PayJoy Access",
        "com.trustonic.telecoms.client" to "Trustonic Lock",
        "com.trustonic.telecoms.standard.dlc" to "Trustonic DLC",
        "com.google.android.gms.supervision" to "Family Link / Supervision",
        "com.oplus.customize.coreapp" to "OPPO/OnePlus MDM",
        "com.huawei.mdm" to "Huawei MDM"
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

    private data class MdmSummary(
        val chipValue: String,
        val chipSeverity: ValueSeverity,
        val deviceOwnerPkg: String?,
        val profileOwnerPkg: String?,
        val activeAdminPkgs: List<String>,
        val detectedAgents: List<String>,
        val encryptionLabel: String,
        val details: List<SecurityDetailRow>
    )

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
        val flashLocked = SystemPropertiesReader.getOrNull("ro.boot.flash.locked")
        val roDebuggable = SystemPropertiesReader.getOrNull("ro.debuggable")

        val mdmSummary = collectMdmDetails(context)
        val selinux = readSeLinuxStatus()
        val integrityDetails = collectIntegrityAndHardware(
            context = context,
            verifiedBoot = verifiedBoot,
            flashLocked = flashLocked,
            roDebuggable = roDebuggable,
            selinux = selinux
        )
        val securityChecks = collectHijackingAndPermissionChecks(context)
        val oemKnoxDetails = collectOemKnoxDetails(isSamsung, warrantyRaw, kgState)

        val knoxStatus = when {
            normalizedWarranty == "0" -> KnoxOverallStatus.INTACT
            normalizedWarranty == "1" -> KnoxOverallStatus.TRIPPED
            else -> KnoxOverallStatus.UNKNOWN
        }

        val hasIntegrityAlert = normalizedWarranty == "1" ||
            verifiedBoot.equals("orange", true) ||
            verifiedBoot.equals("red", true) ||
            flashLocked == "0" ||
            roDebuggable == "1" ||
            selinux.startsWith("Permissive", true) ||
            integrityDetails.any { it.key == "Root / Hooks" && it.severity == ValueSeverity.ERROR }

        val externalAdmins = mdmSummary.activeAdminPkgs.filterNot { it == context.packageName }
        val (tone, title, subtitle) = when {
            mdmSummary.deviceOwnerPkg != null -> {
                val isSelf = mdmSummary.deviceOwnerPkg == context.packageName
                Triple(
                    if (isSelf) SecurityBannerTone.INFO else SecurityBannerTone.WARN,
                    if (isSelf) "MDM ACTIVO · ESTE AGENTE (DO)" else "MDM ACTIVO · DEVICE OWNER",
                    "Administrado por ${mdmSummary.deviceOwnerPkg} · ${mdmSummary.encryptionLabel}"
                )
            }
            mdmSummary.profileOwnerPkg != null -> Triple(
                SecurityBannerTone.INFO,
                "PERFIL DE TRABAJO (IT ADMIN)",
                "Profile Owner: ${mdmSummary.profileOwnerPkg} · ${mdmSummary.encryptionLabel}"
            )
            externalAdmins.isNotEmpty() -> Triple(
                SecurityBannerTone.WARN,
                "ADMIN DE DISPOSITIVO ACTIVO (${externalAdmins.size})",
                "Activos: ${externalAdmins.take(3).joinToString()}"
            )
            mdmSummary.detectedAgents.isNotEmpty() -> Triple(
                SecurityBannerTone.WARN,
                "AGENTE MDM / LOCK DETECTADO (${mdmSummary.detectedAgents.size})",
                mdmSummary.detectedAgents.take(3).joinToString()
            )
            hasIntegrityAlert -> Triple(
                SecurityBannerTone.ERROR,
                "SIN MDM · INTEGRIDAD ALTERADA",
                buildIntegritySubtitle(verifiedBoot, selinux, normalizedWarranty)
            )
            else -> Triple(
                SecurityBannerTone.OK,
                "SIN GESTIÓN MDM · EQUIPO ÍNTEGRO",
                buildIntegritySubtitle(verifiedBoot, selinux, normalizedWarranty)
            )
        }

        val warrantyChip = when {
            normalizedWarranty == "0" -> "0x0"
            normalizedWarranty == "1" -> "0x1"
            isSamsung -> "?"
            else -> null
        }

        val csc = SystemPropertiesReader.firstNonEmpty(
            "ro.csc.sales_code", "ril.sales_code", "ro.boot.sales_code"
        ) ?: "N/A"
        val blVer = Build.BOOTLOADER.orEmpty().ifBlank {
            SystemPropertiesReader.getOrNull("ro.boot.bootloader") ?: "N/A"
        }

        SecurityKnoxReport(
            status = knoxStatus,
            bannerTone = tone,
            statusTitle = title,
            statusSubtitle = subtitle,
            mdmChipValue = mdmSummary.chipValue,
            mdmChipSeverity = mdmSummary.chipSeverity,
            verifiedBootChipValue = verifiedBoot?.lowercase(Locale.US),
            warrantyChipValue = warrantyChip,
            kgChipValue = kgState?.take(12),
            mdmDetails = mdmSummary.details,
            integrityDetails = integrityDetails,
            securityChecks = securityChecks,
            oemKnoxDetails = oemKnoxDetails,
            csc = csc,
            bootloaderVersion = blVer,
            timestamp = timestamp
        )
    }

    private fun buildIntegritySubtitle(
        verifiedBoot: String?,
        selinux: String,
        normalizedWarranty: String?
    ): String = buildList {
        verifiedBoot?.let { add("VBoot: $it") }
        add("SELinux: ${selinux.substringBefore(" (")}")
        when (normalizedWarranty) {
            "0" -> add("Knox: 0x0")
            "1" -> add("Knox: 0x1")
        }
    }.joinToString(" · ").ifBlank { "Sin alertas detectadas" }

    private fun isSamsungDevice(): Boolean =
        Build.MANUFACTURER.equals("samsung", ignoreCase = true) ||
            Build.BRAND.equals("samsung", ignoreCase = true) ||
            SystemPropertiesReader.getOrNull("ro.config.knox") != null ||
            SystemPropertiesReader.getOrNull("ro.build.version.sem") != null

    private fun collectMdmDetails(context: Context): MdmSummary {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        val um = context.getSystemService(UserManager::class.java)
        val km = context.getSystemService(KeyguardManager::class.java)
        val pm = context.packageManager
        val cr = context.contentResolver

        val activeAdmins = runCatching {
            dpm?.activeAdmins?.map { it.packageName }?.distinct().orEmpty()
        }.getOrDefault(emptyList())

        val installedApps = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }.map { it.packageName }.toSet()
        }.getOrDefault(emptySet())

        val candidatePkgs = (activeAdmins + context.packageName + knownMdmAgents.keys).distinct()
        val deviceOwnerPkg = candidatePkgs.firstOrNull { pkg ->
            runCatching { dpm?.isDeviceOwnerApp(pkg) == true }.getOrDefault(false)
        }
        val profileOwnerPkg = candidatePkgs.firstOrNull { pkg ->
            runCatching { dpm?.isProfileOwnerApp(pkg) == true }.getOrDefault(false)
        }
        val profileCount = runCatching { um?.userProfiles?.size ?: 1 }.getOrDefault(1)
        val hasManagedProfile = profileOwnerPkg != null || profileCount > 1

        val detectedAgents = knownMdmAgents.entries.mapNotNull { (pkg, label) ->
            if (pkg in installedApps || isPackageInstalled(pm, pkg)) "$label ($pkg)" else null
        }

        val (chipVal, chipSev, mgmtMode) = when {
            deviceOwnerPkg != null -> Triple(
                "DO",
                if (deviceOwnerPkg == context.packageName) ValueSeverity.OK else ValueSeverity.WARN,
                "Device Owner ($deviceOwnerPkg)"
            )
            profileOwnerPkg != null -> Triple(
                "PO",
                ValueSeverity.WARN,
                "Profile Owner ($profileOwnerPkg)"
            )
            hasManagedProfile -> Triple(
                "Work",
                ValueSeverity.WARN,
                "Perfil secundario / trabajo ($profileCount perfiles)"
            )
            activeAdmins.any { it != context.packageName } -> Triple(
                "Admin",
                ValueSeverity.WARN,
                "Device Admin externo activo"
            )
            context.packageName in activeAdmins -> Triple(
                "Self",
                ValueSeverity.OK,
                "Device Admin local (este agente)"
            )
            detectedAgents.isNotEmpty() -> Triple(
                "Agente",
                ValueSeverity.WARN,
                "Sin owner · Agente MDM/Lock instalado"
            )
            else -> Triple(
                "Libre",
                ValueSeverity.OK,
                "Sin administración MDM / Enterprise"
            )
        }

        val encStatus = runCatching { dpm?.storageEncryptionStatus }.getOrNull()
        val (encLabel, encSev) = when (encStatus) {
            DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_PER_USER -> "Cifrado por usuario (FBE)" to ValueSeverity.OK
            DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE -> "Cifrado activo" to ValueSeverity.OK
            DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_DEFAULT_KEY -> "Cifrado clave por defecto" to ValueSeverity.WARN
            DevicePolicyManager.ENCRYPTION_STATUS_INACTIVE -> "Sin cifrar" to ValueSeverity.ERROR
            DevicePolicyManager.ENCRYPTION_STATUS_UNSUPPORTED -> "No soportado" to ValueSeverity.WARN
            else -> "No legible" to ValueSeverity.NORMAL
        }
        val secureLock = runCatching { km?.isDeviceSecure == true }.getOrDefault(false)
        val encFull = "$encLabel · Bloqueo seguro: ${if (secureLock) "Sí" else "No"}"

        val restrictedKeys = runCatching {
            val bundle = um?.userRestrictions
            if (bundle != null && !bundle.isEmpty) {
                bundle.keySet().filter { bundle.getBoolean(it, false) }.sorted()
            } else {
                emptyList()
            }
        }.getOrDefault(emptyList())

        val restrictionVal = if (restrictedKeys.isEmpty()) {
            "Ninguna restricción de usuario activa"
        } else {
            "${restrictedKeys.size}: ${restrictedKeys.take(6).joinToString()}"
        }
        val restrictionSev = if (restrictedKeys.isEmpty()) ValueSeverity.OK else ValueSeverity.WARN

        val privateDnsMode = runCatching {
            Settings.Global.getString(cr, "private_dns_mode")
        }.getOrNull()?.ifBlank { null } ?: "default"
        val privateDnsHost = runCatching {
            Settings.Global.getString(cr, "private_dns_specifier")
        }.getOrNull()?.ifBlank { null }
        val alwaysOnVpn = runCatching {
            Settings.Secure.getString(cr, "always_on_vpn_app")
        }.getOrNull()?.takeIf { it.isNotBlank() && it != "null" }
        val netPolicyVal = buildList {
            val dnsPart = if (privateDnsHost != null) "$privateDnsMode ($privateDnsHost)" else privateDnsMode
            add("DNS: $dnsPart")
            if (alwaysOnVpn != null) add("VPN fija: $alwaysOnVpn")
        }.joinToString(" · ")

        val cameraDisabled = runCatching { dpm?.getCameraDisabled(null) == true }.getOrDefault(false)
        val keyguardDisabled = runCatching { dpm?.getKeyguardDisabledFeatures(null) ?: 0 }.getOrDefault(0)
        val policyFlags = buildList {
            if (cameraDisabled) add("cámara bloqueada")
            if (keyguardDisabled != 0) add("keyguard=0x${keyguardDisabled.toString(16)}")
            val provisioned = runCatching {
                Settings.Global.getInt(cr, Settings.Global.DEVICE_PROVISIONED, 1)
            }.getOrDefault(1)
            add("provisionado=${provisioned == 1}")
        }.joinToString(" · ")

        val adminsVal = if (activeAdmins.isEmpty()) {
            "Ninguno"
        } else {
            activeAdmins.joinToString { pkg ->
                if (pkg == context.packageName) "$pkg (este)" else pkg
            }
        }
        val adminsSev = when {
            activeAdmins.any { it != context.packageName } -> ValueSeverity.WARN
            activeAdmins.isNotEmpty() -> ValueSeverity.OK
            else -> ValueSeverity.NORMAL
        }

        val agentsVal = if (detectedAgents.isEmpty()) {
            "Ninguno de ${knownMdmAgents.size} agentes conocidos"
        } else {
            detectedAgents.take(5).joinToString(", ")
        }
        val agentsSev = if (detectedAgents.isEmpty()) ValueSeverity.OK else ValueSeverity.WARN

        val details = listOf(
            SecurityDetailRow("Modo de gestión", mgmtMode, chipSev),
            SecurityDetailRow("Device Admins", adminsVal, adminsSev),
            SecurityDetailRow("Agentes MDM / Lock", agentsVal, agentsSev),
            SecurityDetailRow("Restricciones IT", restrictionVal, restrictionSev),
            SecurityDetailRow("Cifrado / Bloqueo", encFull, if (secureLock) encSev else ValueSeverity.WARN),
            SecurityDetailRow("Políticas / Provision", policyFlags, if (cameraDisabled) ValueSeverity.WARN else ValueSeverity.NORMAL),
            SecurityDetailRow("DNS / VPN fija", netPolicyVal, if (alwaysOnVpn != null) ValueSeverity.WARN else ValueSeverity.NORMAL)
        )

        return MdmSummary(
            chipValue = chipVal,
            chipSeverity = chipSev,
            deviceOwnerPkg = deviceOwnerPkg,
            profileOwnerPkg = profileOwnerPkg,
            activeAdminPkgs = activeAdmins,
            detectedAgents = detectedAgents,
            encryptionLabel = encLabel,
            details = details
        )
    }

    private fun collectOemKnoxDetails(
        isSamsung: Boolean,
        warrantyRaw: String?,
        kgState: String?
    ): List<SecurityDetailRow> {
        val knoxProp = SystemPropertiesReader.getOrNull("ro.config.knox")
        val semProp = SystemPropertiesReader.getOrNull("ro.build.version.sem")
        val sepProp = SystemPropertiesReader.getOrNull("ro.build.version.sep")
        val matrixProp = SystemPropertiesReader.getOrNull("ro.security.knoxmatrix")
        val vaultProp = SystemPropertiesReader.getOrNull("ro.security.vaultkeeper.feature")
        val timaProp = SystemPropertiesReader.firstNonEmpty("ro.config.tima", "sys.tima.status", "ro.boot.tima")
        val rkpProp = SystemPropertiesReader.firstNonEmpty("ro.boot.rkp", "ro.security.rkp", "sys.knox.rkp")

        val hasAnySamsungOrKnoxSignal = isSamsung ||
            warrantyRaw != null ||
            kgState != null ||
            knoxProp != null ||
            semProp != null ||
            sepProp != null ||
            timaProp != null ||
            rkpProp != null

        if (!hasAnySamsungOrKnoxSignal) return emptyList()

        val bootW = SystemPropertiesReader.getOrNull("ro.boot.warranty_bit")
        val roW = SystemPropertiesReader.getOrNull("ro.warranty_bit")
        val warrantyDisplay = when {
            warrantyRaw != null -> {
                val hex = if (warrantyRaw.startsWith("0x", true)) warrantyRaw else "0x$warrantyRaw"
                val src = listOfNotNull(bootW?.let { "boot=$it" }, roW?.let { "ro=$it" }).joinToString(", ")
                "$hex ($src)"
            }
            else -> "No expuesto"
        }
        val warrantySev = when (normalizeBit(warrantyRaw)) {
            "0" -> ValueSeverity.OK
            "1" -> ValueSeverity.ERROR
            else -> ValueSeverity.NORMAL
        }

        val kgDisplay = kgState?.let { "KG=$it" } ?: "Sin estado expuesto"
        val kgSev = when {
            kgState == null -> ValueSeverity.NORMAL
            kgState.equals("1", true) || kgState.contains("lock", true) || kgState.contains("prenormal", true) -> ValueSeverity.WARN
            kgState.equals("0", true) || kgState.contains("check", true) || kgState.contains("complete", true) -> ValueSeverity.OK
            else -> ValueSeverity.NORMAL
        }

        val knoxVer = buildList {
            knoxProp?.let { add("Knox=$it") }
            semProp?.let { add("SEM=$it") }
            sepProp?.let { add("SEP=${formatSepVersion(it)}") }
            matrixProp?.let { add("Matrix=$it") }
            vaultProp?.let { add("Vault=$it") }
        }.ifEmpty { listOf("Estándar") }.joinToString(" | ")

        val extraFlags = buildList {
            timaProp?.let { add("TIMA=$it") }
            rkpProp?.let { add("RKP=$it") }
            SystemPropertiesReader.getOrNull("ro.boot.em.status")?.let { add("EM=$it") }
        }.ifEmpty { listOf("N/A") }.joinToString(" | ")

        return listOf(
            SecurityDetailRow("Warranty Bit", warrantyDisplay, warrantySev),
            SecurityDetailRow("Knox Guard (KG)", kgDisplay, kgSev),
            SecurityDetailRow("Knox / One UI / Vault", knoxVer, ValueSeverity.NORMAL),
            SecurityDetailRow("TIMA / RKP / EM", extraFlags, ValueSeverity.NORMAL)
        )
    }

    private fun collectIntegrityAndHardware(
        context: Context,
        verifiedBoot: String?,
        flashLocked: String?,
        roDebuggable: String?,
        selinux: String
    ): List<SecurityDetailRow> {
        val roSecure = SystemPropertiesReader.getOrNull("ro.secure")
        val vbmeta = SystemPropertiesReader.getOrNull("ro.boot.vbmeta.device_state")
        val avb = SystemPropertiesReader.getOrNull("ro.boot.vbmeta.avb_version")
        val blSev = when {
            verifiedBoot.equals("orange", true) || verifiedBoot.equals("red", true) ||
                flashLocked == "0" || roDebuggable == "1" -> ValueSeverity.WARN
            verifiedBoot.equals("green", true) && flashLocked == "1" -> ValueSeverity.OK
            else -> ValueSeverity.NORMAL
        }
        val blVal = buildList {
            add("vb=${verifiedBoot ?: "N/A"}")
            add("locked=${flashLocked ?: "N/A"}")
            vbmeta?.let { add("vbmeta=$it") }
            avb?.let { add("AVB=$it") }
            add("sec=${roSecure ?: "N/A"}")
            add("dbg=${roDebuggable ?: "N/A"}")
        }.joinToString(" · ")

        val selinuxSev = when {
            selinux.startsWith("Enforcing", true) -> ValueSeverity.OK
            selinux.startsWith("Permissive", true) -> ValueSeverity.ERROR
            else -> ValueSeverity.WARN
        }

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
            SecurityDetailRow("Bootloader / VBoot", blVal, blSev),
            SecurityDetailRow("SELinux", selinux, selinuxSev),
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
