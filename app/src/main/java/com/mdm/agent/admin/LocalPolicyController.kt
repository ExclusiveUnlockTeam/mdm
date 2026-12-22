package com.mdm.agent.admin

import android.app.admin.DevicePolicyManager
import android.app.admin.SystemUpdatePolicy
import android.content.ComponentName
import android.content.Context
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.UserManager
import com.mdm.agent.vpn.BlocklistRepository
import com.mdm.agent.vpn.DnsConfigMode
import com.mdm.agent.vpn.GuardState
import com.mdm.agent.vpn.MdmVpnService
import com.mdm.agent.vpn.Prefs
import com.mdm.agent.vpn.VpnMode
import java.net.InetAddress

/**
 * User restrictions a kiosk or managed profile typically wants.
 * Persisted locally even without Device Owner, and enforced at the OS level
 * automatically whenever Device Owner is active.
 */
enum class Restriction(val key: String, val label: String, val detail: String) {
    FACTORY_RESET(
        UserManager.DISALLOW_FACTORY_RESET,
        "Block factory reset",
        "DISALLOW_FACTORY_RESET"
    ),
    INSTALL_APPS(
        UserManager.DISALLOW_INSTALL_APPS,
        "Block app installs",
        "DISALLOW_INSTALL_APPS"
    ),
    UNINSTALL_APPS(
        UserManager.DISALLOW_UNINSTALL_APPS,
        "Block app uninstalls",
        "DISALLOW_UNINSTALL_APPS"
    ),
    SAFE_BOOT(
        UserManager.DISALLOW_SAFE_BOOT,
        "Block safe boot",
        "DISALLOW_SAFE_BOOT"
    ),
    DEBUGGING(
        UserManager.DISALLOW_DEBUGGING_FEATURES,
        "Block USB debugging",
        "DISALLOW_DEBUGGING_FEATURES"
    ),
    MODIFY_ACCOUNTS(
        UserManager.DISALLOW_MODIFY_ACCOUNTS,
        "Block account changes",
        "DISALLOW_MODIFY_ACCOUNTS"
    ),
    CONFIG_WIFI(
        UserManager.DISALLOW_CONFIG_WIFI,
        "Block Wi-Fi changes",
        "DISALLOW_CONFIG_WIFI"
    ),
    CONFIG_BLUETOOTH(
        UserManager.DISALLOW_CONFIG_BLUETOOTH,
        "Block Bluetooth changes",
        "DISALLOW_CONFIG_BLUETOOTH"
    ),
    CONFIG_PRIVATE_DNS(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) UserManager.DISALLOW_CONFIG_PRIVATE_DNS else "no_config_private_dns",
        "Block Private DNS edits",
        "DISALLOW_CONFIG_PRIVATE_DNS"
    ),
    CONFIG_VPN(
        UserManager.DISALLOW_CONFIG_VPN,
        "Block VPN edits",
        "DISALLOW_CONFIG_VPN"
    )
}

enum class BlacklistAction { NONE, SUSPEND, HIDE }

enum class PrivateDnsMode { OFF, OPPORTUNISTIC, SPECIFIED_HOST }

data class RestrictionState(
    val restriction: Restriction,
    val enabled: Boolean,
    val enforcedBySystem: Boolean
)

data class ManagedAppRule(
    val packageName: String,
    val label: String,
    val isSystemApp: Boolean,
    val blockWifi: Boolean,
    val blockMobile: Boolean,
    val blacklistAction: BlacklistAction,
    val versionName: String = "",
    val sourceApkPath: String = "",
    val hasLauncherIcon: Boolean = true,
    val isThreatDetected: Boolean = false,
    val hasDeviceAdmin: Boolean = false,
    val isManualBlacklist: Boolean = false,
    val isProtectedCore: Boolean = false,
    val isHiddenInOs: Boolean = false,
    val isSuspendedInOs: Boolean = false
) {
    val hasNetworkBlock: Boolean get() = blockWifi || blockMobile
    val isBlocked: Boolean get() = blacklistAction != BlacklistAction.NONE
    val isFullyBlocked: Boolean get() = blockWifi && blockMobile && isBlocked
    val apkFileName: String get() = PackageSearchPolicy.apkFileName(sourceApkPath)
}

data class ApkInspectionResult(
    val packageName: String,
    val label: String,
    val versionName: String,
    val hasDeviceAdmin: Boolean,
    val isThreatDetected: Boolean,
    val isProtectedCore: Boolean,
    val isInstalled: Boolean,
    val extractedDomains: List<String>
)

class LocalPolicyController(private val context: Context) {
    private val appContext = context.applicationContext
    private val dpm = appContext.getSystemService(DevicePolicyManager::class.java)
    private val admin = ComponentName(appContext, AdminReceiver::class.java)
    val prefs = Prefs(appContext)
    val blocklistRepository = BlocklistRepository(appContext)

    fun isDeviceOwner(): Boolean = dpm.isDeviceOwnerApp(appContext.packageName)

    fun loadRestrictions(): List<RestrictionState> {
        val deviceOwner = isDeviceOwner()
        val systemRestrictions = if (deviceOwner) {
            runCatching { dpm.getUserRestrictions(admin) }.getOrNull()
        } else {
            null
        }
        return Restriction.entries.map { r ->
            val saved = prefs.isRestrictionEnabled(r.key)
            val actualEnforced = deviceOwner && (systemRestrictions?.getBoolean(r.key, false) == true)
            RestrictionState(
                restriction = r,
                enabled = saved || actualEnforced,
                enforcedBySystem = actualEnforced
            )
        }
    }

    fun setRestriction(restriction: Restriction, enabled: Boolean): Pair<Boolean, String> {
        if (!isDeviceOwner()) {
            prefs.setRestrictionEnabled(restriction.key, enabled)
            prefs.setRestrictionOverride(restriction.key, enabled)
            AntiResetGuard.syncDirectBootRestrictionOverride(appContext, restriction.key, enabled)
            if (restriction == Restriction.DEBUGGING && enabled) {
                prefs.adbKeepEnabledByAdmin = false
                AntiResetGuard.syncDirectBootFlags(appContext, adbEnabledByAdmin = false)
            }
            if (restriction == Restriction.CONFIG_VPN) {
                prefs.allowExternalVpn = !enabled
            }
            if (restriction == Restriction.INSTALL_APPS) {
                prefs.allowAppUpdates = !enabled
            }
            return true to "${restriction.label} guardado en perfil local (sin Admin/Device Owner)."
        }
        if (restriction == Restriction.CONFIG_PRIVATE_DNS && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false to "${restriction.label} requiere Android 10 o superior."
        }
        return runCatching {
            if (enabled) dpm.addUserRestriction(admin, restriction.key)
            else dpm.clearUserRestriction(admin, restriction.key)

            val enforcedAfter = runCatching {
                dpm.getUserRestrictions(admin).getBoolean(restriction.key, enabled)
            }.getOrDefault(enabled)

            if (enforcedAfter != enabled) {
                return false to "Android no permitió ${if (enabled) "activar" else "desactivar"} ${restriction.label}."
            }

            prefs.setRestrictionEnabled(restriction.key, enabled)
            prefs.setRestrictionOverride(restriction.key, enabled)
            AntiResetGuard.syncDirectBootRestrictionOverride(appContext, restriction.key, enabled)
            if (restriction == Restriction.DEBUGGING && enabled) {
                prefs.adbKeepEnabledByAdmin = false
                AntiResetGuard.syncDirectBootFlags(appContext, adbEnabledByAdmin = false)
            }
            if (restriction == Restriction.CONFIG_VPN) {
                prefs.allowExternalVpn = !enabled
                if (!enabled) {
                    prefs.alwaysOnVpnPackage = ""
                    prefs.alwaysOnVpnLockdown = false
                    runCatching { dpm.setAlwaysOnVpnPackage(admin, null, false) }
                }
            }
            if (restriction == Restriction.INSTALL_APPS) {
                prefs.allowAppUpdates = !enabled
            }
            true to "${restriction.label} ${if (enabled) "aplicado" else "desactivado"} por sistema."
        }.getOrElse { error ->
            false to (error.message ?: "No se pudo aplicar ${restriction.detail}")
        }
    }

    fun applyAllSavedRestrictions(): Pair<Boolean, String> {
        if (!isDeviceOwner()) {
            return true to "Restricciones guardadas en perfil local (modo sin Admin)."
        }
        val updateInProgress = com.mdm.agent.update.AgentUpdateManager.isUpdateInProgress(appContext)
        val antiResetActive = AntiResetGuard.isAntiResetLockActive(appContext)
        var applied = 0
        Restriction.entries.forEach { r ->
            if (r == Restriction.CONFIG_PRIVATE_DNS && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                return@forEach
            }
            val shouldAdd = resolveRestrictionEnabled(
                key = r.key,
                savedEnabled = prefs.isRestrictionEnabled(r.key),
                override = prefs.restrictionOverride(r.key),
                antiResetActive = antiResetActive,
                updateInProgress = updateInProgress,
                allowExternalVpn = prefs.allowExternalVpn,
                allowAppUpdates = prefs.allowAppUpdates,
            )
            runCatching {
                if (shouldAdd) dpm.addUserRestriction(admin, r.key) else dpm.clearUserRestriction(admin, r.key)
                applied++
            }
        }
        if (prefs.allowExternalVpn) {
            runCatching { dpm.setAlwaysOnVpnPackage(admin, null, false) }
        }
        reapplySystemUpdatePolicy()
        AntiResetGuard.enforceIfActive(appContext)
        return true to "$applied restricciones sincronizadas con el sistema."
    }

    fun loadCachedApps(): List<ManagedAppRule> = AppListCache.load(appContext)

    fun resolveDefaultLauncherPackage(): String? = resolveDefaultLauncherPackage(appContext)

    fun isPackageCritical(packageName: String): Boolean {
        if (AntiResetPackagePolicy.isProtectedCorePackage(packageName, appContext.packageName)) return true
        val defaultLauncher = resolveDefaultLauncherPackage()
        return defaultLauncher != null && defaultLauncher == packageName && packageName != appContext.packageName
    }

    fun loadInstalledApps(): List<ManagedAppRule> {
        val pm = appContext.packageManager
        val isDo = isDeviceOwner()
        val wifiBlocked = prefs.wifiBlockedPackages()
        val mobileBlocked = prefs.mobileBlockedPackages()
        val suspended = prefs.suspendedPackages()
        val hidden = prefs.hiddenPackages()
        val manual = prefs.manualBlacklistPackages()
        val activeAdmins = runCatching { dpm.activeAdmins?.map { it.packageName }.orEmpty().toSet() }.getOrDefault(emptySet())
        val adminReceivers = com.mdm.agent.vpn.MdmPackageDnsMonitor.queryDeviceAdminPackages(pm)
        val launcherPackages = queryLauncherPackages(pm)
        val defaultLauncher = resolveDefaultLauncherPackage()

        val flags = PackageManager.GET_PERMISSIONS or
            PackageManager.GET_META_DATA or
            PackageManager.MATCH_DISABLED_COMPONENTS or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                PackageManager.MATCH_UNINSTALLED_PACKAGES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_UNINSTALLED_PACKAGES
            }

        val packages = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(flags)
            }
        }.getOrDefault(emptyList()).toMutableList()

        // Include any hidden/suspended/manual packages omitted by the bulk scan.
        val seenPkgs = packages.map { it.packageName }.toHashSet()
        val trackedPkgs = hidden + suspended + manual
        trackedPkgs.forEach { pkg ->
            if (pkg != appContext.packageName && pkg !in seenPkgs) {
                val info = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(flags.toLong()))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getPackageInfo(pkg, flags)
                    }
                }.getOrNull()
                if (info != null) {
                    packages.add(info)
                    seenPkgs.add(pkg)
                }
            }
        }

        val result = packages
            .mapNotNull { info ->
                val app = info.applicationInfo ?: return@mapNotNull null
                val pkg = info.packageName
                if (pkg == appContext.packageName) return@mapNotNull null
                val isSystem = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                val label = runCatching { pm.getApplicationLabel(app).toString() }.getOrDefault(pkg)
                val hasAdmin = pkg in activeAdmins || pkg in adminReceivers
                val reqPerms = info.requestedPermissions?.toSet().orEmpty()
                val isThreat = com.mdm.agent.vpn.MdmDnsThreatPolicy.isMdmOrItAdminPackage(
                    packageName = pkg,
                    appLabel = label,
                    hasDeviceAdminReceiver = hasAdmin,
                    requestedPermissions = reqPerms,
                    isSystemApp = isSystem,
                    ownPackageName = appContext.packageName,
                )
                val isHiddenInOs = isDo && runCatching { dpm.isApplicationHidden(admin, pkg) }.getOrDefault(false)
                val isSuspendedInOs = isDo && runCatching { dpm.isPackageSuspended(admin, pkg) }.getOrDefault(false)
                val action = when {
                    pkg in hidden || isHiddenInOs -> BlacklistAction.HIDE
                    pkg in suspended || isSuspendedInOs -> BlacklistAction.SUSPEND
                    else -> BlacklistAction.NONE
                }
                val isProtected = AntiResetPackagePolicy.isProtectedCorePackage(pkg, appContext.packageName) ||
                    (defaultLauncher != null && pkg == defaultLauncher)
                ManagedAppRule(
                    packageName = pkg,
                    label = label,
                    isSystemApp = isSystem,
                    blockWifi = pkg in wifiBlocked,
                    blockMobile = pkg in mobileBlocked,
                    blacklistAction = action,
                    versionName = info.versionName.orEmpty(),
                    sourceApkPath = app.sourceDir.orEmpty(),
                    hasLauncherIcon = pkg in launcherPackages,
                    isThreatDetected = isThreat,
                    hasDeviceAdmin = hasAdmin,
                    isManualBlacklist = pkg in manual,
                    isProtectedCore = isProtected,
                    isHiddenInOs = isHiddenInOs,
                    isSuspendedInOs = isSuspendedInOs,
                )
            }
            .sortedWith(
                compareByDescending<ManagedAppRule> { it.isThreatDetected && !(it.isBlocked && it.blockWifi && it.blockMobile) }
                    .thenByDescending { it.hasNetworkBlock || it.isBlocked || it.isManualBlacklist }
                    .thenBy { it.label.lowercase() }
            )
        AppListCache.save(appContext, result)
        return result
    }

    private fun queryLauncherPackages(pm: PackageManager): Set<String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return runCatching {
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            }
            resolved.mapNotNull { it.activityInfo?.packageName }.toSet()
        }.getOrDefault(emptySet())
    }

    fun inspectApkUri(uri: android.net.Uri): Result<ApkInspectionResult> = runCatching {
        val tempFile = java.io.File.createTempFile("inspect_", ".apk", appContext.cacheDir)
        try {
            val copied = appContext.contentResolver.openInputStream(uri)?.use { input ->
                java.io.FileOutputStream(tempFile).use { output ->
                    val maxBytes = 180L * 1024L * 1024L
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        require(total <= maxBytes) { "El archivo APK supera el límite de análisis (180 MB)." }
                        output.write(buffer, 0, read)
                    }
                    total
                }
            } ?: error("No se pudo abrir el archivo APK seleccionado.")
            require(copied > 0L) { "El archivo APK está vacío." }

            val pm = appContext.packageManager
            val flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_RECEIVERS
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(tempFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(tempFile.absolutePath, flags)
            } ?: error("El archivo seleccionado no es un APK válido.")

            val pkg = info.packageName?.trim().orEmpty()
            require(pkg.isNotEmpty()) { "No se encontró un Package ID válido en el APK." }

            info.applicationInfo?.let { ai ->
                ai.sourceDir = tempFile.absolutePath
                ai.publicSourceDir = tempFile.absolutePath
            }
            val label = info.applicationInfo?.let {
                runCatching { pm.getApplicationLabel(it).toString() }.getOrNull()
            }?.takeIf { it.isNotBlank() } ?: pkg

            val reqPerms = info.requestedPermissions?.toSet().orEmpty()
            val hasAdminReceiver = info.receivers?.any { r ->
                r.permission == "android.permission.BIND_DEVICE_ADMIN"
            } == true
            val isThreat = com.mdm.agent.vpn.MdmDnsThreatPolicy.isMdmOrItAdminPackage(
                packageName = pkg,
                appLabel = label,
                hasDeviceAdminReceiver = hasAdminReceiver,
                requestedPermissions = reqPerms,
                isSystemApp = false,
                ownPackageName = appContext.packageName,
            )
            val protectedHosts = blocklistRepository.protectedServerHostsSet()
            val domains = LinkedHashSet<String>()
            domains.addAll(com.mdm.agent.vpn.MdmDnsThreatPolicy.knownDomainsForPackage(pkg, label, protectedHosts))
            domains.addAll(com.mdm.agent.vpn.MdmDnsThreatPolicy.scanApkDomains(tempFile.absolutePath, protectedHosts))

            val installed = runCatching {
                pm.getPackageInfo(pkg, 0)
                true
            }.getOrDefault(false)

            ApkInspectionResult(
                packageName = pkg,
                label = label,
                versionName = info.versionName.orEmpty(),
                hasDeviceAdmin = hasAdminReceiver,
                isThreatDetected = isThreat,
                isProtectedCore = AntiResetPackagePolicy.isProtectedCorePackage(pkg, appContext.packageName),
                isInstalled = installed,
                extractedDomains = domains.toList().sorted(),
            )
        } finally {
            tempFile.delete()
        }
    }

    fun setAppNetworkRule(packageName: String, blockWifi: Boolean, blockMobile: Boolean) {
        prefs.setWifiBlocked(packageName, blockWifi)
        prefs.setMobileBlocked(packageName, blockMobile)
        AppListCache.updatePackageRule(appContext, packageName) {
            it.copy(blockWifi = blockWifi, blockMobile = blockMobile)
        }
        if ((blockWifi || blockMobile) && prefs.vpnMode != VpnMode.APP_FIREWALL) {
            prefs.vpnMode = VpnMode.APP_FIREWALL
        }
        MdmVpnService.rebuildIfActive(appContext)
    }

    fun setAppBlacklistAction(packageName: String, action: BlacklistAction): Pair<Boolean, String> {
        if (packageName == appContext.packageName) {
            return false to "No puedes bloquear el propio agente."
        }
        if (!isDeviceOwner()) {
            prefs.setPackageBlacklistState(packageName, action.name)
            if (action == BlacklistAction.NONE) {
                prefs.removeManualBlacklistPackage(packageName)
            }
            AppListCache.updatePackageRule(appContext, packageName) {
                it.copy(
                    blacklistAction = action,
                    isManualBlacklist = if (action == BlacklistAction.NONE) false else it.isManualBlacklist
                )
            }
            return true to "Regla guardada localmente (Suspender/Ocultar requiere Device Owner; usa Wi-Fi/Datos sin Admin)."
        }
        return runCatching {
            val outcome = when (action) {
                BlacklistAction.NONE -> {
                    val wasHidden = runCatching { dpm.isApplicationHidden(admin, packageName) }.getOrDefault(false)
                    val unhideOk = if (wasHidden) {
                        runCatching { dpm.setApplicationHidden(admin, packageName, false) }.getOrDefault(false)
                    } else {
                        true
                    }
                    val wasSuspended = runCatching { dpm.isPackageSuspended(admin, packageName) }.getOrDefault(false)
                    val unsuspendOk = if (wasSuspended) {
                        runCatching { dpm.setPackagesSuspended(admin, arrayOf(packageName), false).isEmpty() }.getOrDefault(false)
                    } else {
                        true
                    }
                    evaluateRestoreOutcome(packageName, unhideOk, unsuspendOk)
                }
                BlacklistAction.SUSPEND -> {
                    dpm.setApplicationHidden(admin, packageName, false)
                    val failed = dpm.setPackagesSuspended(admin, arrayOf(packageName), true)
                    com.mdm.agent.vpn.MdmPackageDnsMonitor.stopPackageProcesses(appContext, packageName)
                    if (failed.isEmpty()) {
                        true to "$packageName suspendida y detenida."
                    } else {
                        false to "Android no permitió suspender $packageName."
                    }
                }
                BlacklistAction.HIDE -> {
                    dpm.setPackagesSuspended(admin, arrayOf(packageName), false)
                    runCatching { dpm.setUninstallBlocked(admin, packageName, false) }
                    val ok = dpm.setApplicationHidden(admin, packageName, true)
                    com.mdm.agent.vpn.MdmPackageDnsMonitor.stopPackageProcesses(appContext, packageName)
                    if (ok) {
                        true to "$packageName ocultada y detenida."
                    } else {
                        false to "Android no permitió ocultar $packageName."
                    }
                }
            }
            if (outcome.first) {
                prefs.setPackageBlacklistState(packageName, action.name)
                if (action == BlacklistAction.NONE) {
                    prefs.removeManualBlacklistPackage(packageName)
                }
                AppListCache.updatePackageRule(appContext, packageName) {
                    it.copy(
                        blacklistAction = action,
                        isHiddenInOs = action == BlacklistAction.HIDE,
                        isSuspendedInOs = action == BlacklistAction.SUSPEND,
                        isManualBlacklist = if (action == BlacklistAction.NONE) false else it.isManualBlacklist
                    )
                }
            }
            outcome
        }.getOrElse { error ->
            false to (error.message ?: "Error al actualizar $packageName")
        }
    }

    fun forceStopApp(packageName: String): Pair<Boolean, String> {
        val cleanPkg = PackageSearchPolicy.normalizePackageInput(packageName)
            ?: return false to "Package ID inválido."
        if (cleanPkg == appContext.packageName) {
            return false to "No puedes detener el propio agente."
        }
        return runCatching {
            val am = appContext.getSystemService(android.app.ActivityManager::class.java)
            am?.killBackgroundProcesses(cleanPkg)
            var shellOk = false
            runCatching {
                val process = ProcessBuilder("am", "force-stop", cleanPkg)
                    .redirectErrorStream(true)
                    .start()
                if (process.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) {
                    shellOk = process.exitValue() == 0
                } else {
                    process.destroyForcibly()
                }
            }
            if (shellOk) {
                true to "Detención forzada aplicada a $cleanPkg."
            } else if (isDeviceOwner()) {
                true to "Procesos en segundo plano detenidos para $cleanPkg."
            } else {
                true to "Solicitud de detención enviada para $cleanPkg."
            }
        }.getOrElse { error ->
            false to (error.message ?: "No se pudo detener $cleanPkg.")
        }
    }

    fun clearAppCacheAndData(packageName: String): Pair<Boolean, String> {
        val cleanPkg = PackageSearchPolicy.normalizePackageInput(packageName)
            ?: return false to "Package ID inválido."
        if (cleanPkg == appContext.packageName) {
            return false to "No puedes borrar los datos del propio agente."
        }
        if (!isDeviceOwner()) {
            return false to "Se requiere Device Owner para borrar caché y datos de otras apps."
        }
        val latch = java.util.concurrent.CountDownLatch(1)
        val resultRef = java.util.concurrent.atomic.AtomicBoolean(false)
        val callbackExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
        return try {
            dpm.clearApplicationUserData(
                admin,
                cleanPkg,
                callbackExecutor,
                DevicePolicyManager.OnClearApplicationUserDataListener { _, succeeded ->
                    resultRef.set(succeeded)
                    latch.countDown()
                }
            )
            val completed = latch.await(8, java.util.concurrent.TimeUnit.SECONDS)
            when {
                !completed -> false to "Tiempo agotado al borrar caché/datos de $cleanPkg."
                resultRef.get() -> true to "Caché y datos borrados para $cleanPkg."
                else -> false to "Android no permitió borrar caché/datos de $cleanPkg."
            }
        } catch (error: Exception) {
            false to (error.message ?: "Error al borrar caché/datos de $cleanPkg.")
        } finally {
            callbackExecutor.shutdown()
        }
    }

    fun uninstallApp(packageName: String): Pair<Boolean, String> {
        val cleanPkg = PackageSearchPolicy.normalizePackageInput(packageName)
            ?: return false to "Package ID inválido."
        if (cleanPkg == appContext.packageName) {
            return false to "No puedes desinstalar el propio agente."
        }
        val appInfo = runCatching {
            appContext.packageManager.getApplicationInfo(cleanPkg, 0)
        }.getOrNull() ?: return false to "El paquete $cleanPkg no está instalado."

        val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        val isUpdatedSystem = (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        if (isSystem && !isUpdatedSystem) {
            return false to "Es una app de sistema; usa Ocultar o Suspender en su lugar."
        }

        return runCatching {
            if (isDeviceOwner()) {
                runCatching { dpm.setUninstallBlocked(admin, cleanPkg, false) }
                val callbackIntent = Intent(appContext, UninstallResultReceiver::class.java).apply {
                    putExtra(UninstallResultReceiver.EXTRA_PACKAGE_NAME, cleanPkg)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val pending = PendingIntent.getBroadcast(
                    appContext,
                    cleanPkg.hashCode(),
                    callbackIntent,
                    flags
                )
                appContext.packageManager.packageInstaller.uninstall(cleanPkg, pending.intentSender)
                true to "Desinstalando $cleanPkg…"
            } else {
                val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$cleanPkg")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                appContext.startActivity(intent)
                true to "Abriendo desinstalador para $cleanPkg."
            }
        }.getOrElse { error ->
            false to (error.message ?: "No se pudo desinstalar $cleanPkg.")
        }
    }

    fun unfreezeAllApps(): Pair<Boolean, String> {
        val osTracked = AppListCache.load(appContext)
            .filter { it.isHiddenInOs || it.isSuspendedInOs || it.isBlocked }
            .map { it.packageName }
        val targets = (prefs.hiddenPackages() + prefs.suspendedPackages() + prefs.manualBlacklistPackages() + osTracked)
            .filter { it != appContext.packageName }
            .distinct()
        if (targets.isEmpty()) {
            return true to "No hay apps congeladas ni bloqueadas."
        }
        return restorePackagesBulk(targets)
    }

    fun blockPackageCompletely(
        packageName: String,
        action: BlacklistAction = BlacklistAction.HIDE,
        extraDomains: Collection<String> = emptyList(),
        addToManualBlacklist: Boolean = true,
        rebuildVpn: Boolean = true
    ): Pair<Boolean, String> {
        val normalized = PackageSearchPolicy.normalizePackageInput(packageName) ?: return false to "Package ID inválido."
        if (normalized == appContext.packageName) return false to "No puedes bloquear el propio agente."

        if (addToManualBlacklist) {
            prefs.addManualBlacklistPackage(normalized)
        }
        prefs.setWifiBlocked(normalized, true)
        prefs.setMobileBlocked(normalized, true)
        AppListCache.updatePackageRule(appContext, normalized) {
            it.copy(
                blockWifi = true,
                blockMobile = true,
                isManualBlacklist = addToManualBlacklist || it.isManualBlacklist
            )
        }

        val domainsToBlock = LinkedHashSet<String>()
        domainsToBlock.addAll(extraDomains)
        val protectedHosts = blocklistRepository.protectedServerHostsSet()
        runCatching {
            val ai = appContext.packageManager.getApplicationInfo(normalized, 0)
            val label = runCatching { appContext.packageManager.getApplicationLabel(ai).toString() }.getOrDefault(normalized)
            domainsToBlock.addAll(com.mdm.agent.vpn.MdmDnsThreatPolicy.knownDomainsForPackage(normalized, label, protectedHosts))
            domainsToBlock.addAll(com.mdm.agent.vpn.MdmDnsThreatPolicy.scanApkDomains(ai.sourceDir, protectedHosts))
        }.onFailure {
            domainsToBlock.addAll(com.mdm.agent.vpn.MdmDnsThreatPolicy.knownDomainsForPackage(normalized, normalized, protectedHosts))
        }

        val addedDns = if (domainsToBlock.isNotEmpty()) {
            blocklistRepository.blockMdmDomains(domainsToBlock)
        } else {
            0
        }

        val (_, osMsg) = if (action == BlacklistAction.NONE) {
            true to "Red bloqueada para $normalized."
        } else {
            setAppBlacklistAction(normalized, action)
        }
        if (action == BlacklistAction.HIDE && isDeviceOwner()) {
            val hidden = runCatching { dpm.isApplicationHidden(admin, normalized) }.getOrDefault(false)
            if (!hidden) {
                setAppBlacklistAction(normalized, BlacklistAction.SUSPEND)
            }
        }
        if (rebuildVpn) {
            MdmVpnService.rebuildIfActive(appContext)
        }
        val dnsNote = if (addedDns > 0) " + $addedDns DNS bloqueados." else ""
        return true to "$osMsg$dnsNote"
    }

    fun unblockManualPackage(packageName: String, rebuildVpn: Boolean = true): Pair<Boolean, String> {
        prefs.removeManualBlacklistPackage(packageName)
        prefs.setWifiBlocked(packageName, false)
        prefs.setMobileBlocked(packageName, false)
        val (ok, msg) = setAppBlacklistAction(packageName, BlacklistAction.NONE)
        AppListCache.updatePackageRule(appContext, packageName) {
            it.copy(
                blockWifi = false,
                blockMobile = false,
                isManualBlacklist = false,
                blacklistAction = if (ok) BlacklistAction.NONE else it.blacklistAction
            )
        }
        if (rebuildVpn) {
            MdmVpnService.rebuildIfActive(appContext)
        }
        return ok to if (ok) "$packageName quitado de blacklist y restaurado." else msg
    }

    fun blockPackagesBulk(
        packageNames: Collection<String>,
        action: BlacklistAction = BlacklistAction.HIDE
    ): Pair<Boolean, String> {
        val defaultLauncher = resolveDefaultLauncherPackage()
        val targets = packageNames
            .filter {
                it != appContext.packageName &&
                    !AntiResetPackagePolicy.isProtectedCorePackage(it, appContext.packageName) &&
                    it != defaultLauncher
            }
            .distinct()
        if (targets.isEmpty()) return false to "No hay paquetes bloqueables en la selección."
        var okCount = 0
        targets.forEach { pkg ->
            val (ok, _) = blockPackageCompletely(
                pkg,
                action = action,
                addToManualBlacklist = false,
                rebuildVpn = false
            )
            if (ok) okCount++
        }
        MdmVpnService.rebuildIfActive(appContext)
        return true to "$okCount paquete(s) bloqueados (red + sistema)."
    }

    fun restorePackagesBulk(packageNames: Collection<String>): Pair<Boolean, String> {
        val targets = packageNames.filter { it != appContext.packageName }.distinct()
        if (targets.isEmpty()) return false to "No hay paquetes para restaurar."
        var okCount = 0
        targets.forEach { pkg ->
            val (ok, _) = unblockManualPackage(pkg, rebuildVpn = false)
            if (ok) okCount++
        }
        MdmVpnService.rebuildIfActive(appContext)
        val failed = targets.size - okCount
        return if (failed == 0) {
            true to "$okCount paquete(s) restaurados."
        } else {
            false to "$okCount restaurado(s), $failed no pudieron restaurarse."
        }
    }

    fun syncManualBlacklist(): Pair<Boolean, String> {
        val manual = prefs.manualBlacklistPackages()
        if (!isDeviceOwner()) {
            return true to "${manual.size} paquetes en lista negra local (sin Admin)."
        }
        var okCount = 0
        manual.forEach { pkg ->
            if (pkg != appContext.packageName) {
                com.mdm.agent.vpn.MdmPackageDnsMonitor.stopPackageProcesses(appContext, pkg)
                val targetState = when {
                    pkg in prefs.hiddenPackages() -> BlacklistAction.HIDE
                    else -> BlacklistAction.SUSPEND
                }
                val ok = runCatching {
                    if (targetState == BlacklistAction.HIDE) {
                        dpm.setApplicationHidden(admin, pkg, true)
                    } else {
                        dpm.setPackagesSuspended(admin, arrayOf(pkg), true).isEmpty()
                    }
                }.getOrDefault(false)
                if (ok) okCount++
            }
        }
        return true to "$okCount/${manual.size} paquetes manuales bloqueados vía Device Owner."
    }

    fun syncAllSavedAppBlocks() {
        if (!isDeviceOwner()) return
        syncManualBlacklist()
        prefs.suspendedPackages().forEach { pkg ->
            if (pkg != appContext.packageName) {
                runCatching { dpm.setPackagesSuspended(admin, arrayOf(pkg), true) }
            }
        }
        prefs.hiddenPackages().forEach { pkg ->
            if (pkg != appContext.packageName) {
                runCatching { dpm.setApplicationHidden(admin, pkg, true) }
            }
        }
    }

    fun reapplySavedDnsAndVpn() {
        if (!isDeviceOwner()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            when (currentPrivateDnsMode()) {
                PrivateDnsMode.OPPORTUNISTIC -> runCatching {
                    dpm.setGlobalPrivateDnsModeOpportunistic(admin)
                }
                PrivateDnsMode.SPECIFIED_HOST -> {
                    val host = prefs.privateDnsHost.trim()
                    if (host.isNotBlank()) {
                        runCatching { dpm.setGlobalPrivateDnsModeSpecifiedHost(admin, host) }
                    }
                }
                PrivateDnsMode.OFF -> Unit
            }
        }
        if (prefs.allowExternalVpn) {
            runCatching { dpm.setAlwaysOnVpnPackage(admin, null, false) }
        } else {
            val vpnPkg = prefs.alwaysOnVpnPackage.trim()
            if (vpnPkg.isNotBlank()) {
                runCatching { dpm.setAlwaysOnVpnPackage(admin, vpnPkg, prefs.alwaysOnVpnLockdown) }
            }
        }
    }

    fun setAllowExternalVpn(allow: Boolean): Pair<Boolean, String> {
        prefs.allowExternalVpn = allow
        if (allow) {
            prefs.alwaysOnVpnPackage = ""
            prefs.alwaysOnVpnLockdown = false
            val (ok, _) = setRestriction(Restriction.CONFIG_VPN, false)
            if (isDeviceOwner()) {
                runCatching { dpm.setAlwaysOnVpnPackage(admin, null, false) }
            }
            return ok to if (isDeviceOwner()) {
                "Apps de VPN externas permitidas (sin bloqueo Always-On)."
            } else {
                "Apps de VPN externas permitidas en perfil local."
            }
        }
        return setRestriction(Restriction.CONFIG_VPN, true)
    }

    fun setBlockSystemUpdates(block: Boolean): Pair<Boolean, String> {
        prefs.blockSystemUpdates = block
        if (!isDeviceOwner()) {
            return true to if (block) {
                "Bloqueo de actualizaciones del sistema guardado en perfil local."
            } else {
                "Actualizaciones del sistema permitidas en perfil local."
            }
        }
        return runCatching {
            val affectedUpdaters = applySystemUpdatePolicyInternal(block)
            if (block) {
                val extra = if (affectedUpdaters > 0) " y $affectedUpdaters actualizador(es) OTA pausado(s)" else ""
                true to "Actualizaciones del sistema pospuestas (OTA)$extra."
            } else {
                val extra = if (affectedUpdaters > 0) " y $affectedUpdaters actualizador(es) OTA restaurado(s)" else ""
                true to "Actualizaciones del sistema permitidas$extra."
            }
        }.getOrElse { error ->
            false to (error.message ?: "No se pudo actualizar la política OTA.")
        }
    }

    fun reapplySystemUpdatePolicy() {
        if (!isDeviceOwner()) return
        runCatching { applySystemUpdatePolicyInternal(prefs.blockSystemUpdates) }
    }

    private fun applySystemUpdatePolicyInternal(block: Boolean): Int {
        dpm.setSystemUpdatePolicy(
            admin,
            if (block) SystemUpdatePolicy.createPostponeInstallPolicy() else null
        )
        var affected = 0
        OTA_UPDATER_PACKAGES.forEach { pkg ->
            val installed = runCatching {
                appContext.packageManager.getPackageInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
                true
            }.getOrDefault(false)
            if (!installed) return@forEach
            if (block) {
                com.mdm.agent.vpn.MdmPackageDnsMonitor.stopPackageProcesses(appContext, pkg)
                val hiddenOk = runCatching { dpm.setApplicationHidden(admin, pkg, true) }.getOrDefault(false)
                val suspendedOk = if (!hiddenOk) {
                    runCatching { dpm.setPackagesSuspended(admin, arrayOf(pkg), true).isEmpty() }.getOrDefault(false)
                } else {
                    false
                }
                if (hiddenOk) {
                    prefs.setPackageBlacklistState(pkg, BlacklistAction.HIDE.name)
                    AppListCache.updatePackageRule(appContext, pkg) {
                        it.copy(blacklistAction = BlacklistAction.HIDE, isHiddenInOs = true, isSuspendedInOs = false)
                    }
                    affected++
                } else if (suspendedOk) {
                    prefs.setPackageBlacklistState(pkg, BlacklistAction.SUSPEND.name)
                    AppListCache.updatePackageRule(appContext, pkg) {
                        it.copy(blacklistAction = BlacklistAction.SUSPEND, isHiddenInOs = false, isSuspendedInOs = true)
                    }
                    affected++
                }
            } else {
                val wasManaged = pkg in prefs.hiddenPackages() || pkg in prefs.suspendedPackages()
                if (wasManaged) {
                    runCatching { dpm.setApplicationHidden(admin, pkg, false) }
                    runCatching { dpm.setPackagesSuspended(admin, arrayOf(pkg), false) }
                    prefs.setPackageBlacklistState(pkg, BlacklistAction.NONE.name)
                    AppListCache.updatePackageRule(appContext, pkg) {
                        it.copy(blacklistAction = BlacklistAction.NONE, isHiddenInOs = false, isSuspendedInOs = false)
                    }
                    affected++
                }
            }
        }
        return affected
    }

    fun setBlockAppUpdates(block: Boolean): Pair<Boolean, String> {
        prefs.allowAppUpdates = !block
        val (ok, _) = setRestriction(Restriction.INSTALL_APPS, block)
        return ok to if (block) {
            if (isDeviceOwner()) "Actualizaciones e instalaciones de apps bloqueadas." else "Bloqueo de actualizaciones de apps guardado en perfil local."
        } else {
            if (isDeviceOwner()) "Actualizaciones e instalaciones de apps permitidas." else "Actualizaciones de apps permitidas en perfil local."
        }
    }

    fun applyAutoDns(): Pair<Boolean, String> {
        prefs.dnsConfigMode = DnsConfigMode.AUTO
        prefs.upstreamDnsPrimary = "1.1.1.1"
        prefs.upstreamDnsSecondary = "9.9.9.9"
        prefs.privateDnsModeName = PrivateDnsMode.OPPORTUNISTIC.name
        blocklistRepository.reload()

        if (isDeviceOwner() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { dpm.setGlobalPrivateDnsModeOpportunistic(admin) }
        }
        if (GuardState.active.get() && prefs.vpnMode == VpnMode.DNS_GUARD) {
            MdmVpnService.rebuildIfActive(appContext)
        }
        val blockedMdm = blocklistRepository.autoMdmDomains().size
        return true to if (blockedMdm > 0) {
            "DNS Automático aplicado ($blockedMdm DNS MDM / IT Admin bloqueados)."
        } else {
            "DNS Automático aplicado con auto-bloqueo MDM / IT Admin."
        }
    }

    fun applyManualDns(rawServer: String): Pair<Boolean, String> {
        val clean = rawServer.trim()
        if (clean.isBlank() || clean.any { it.isWhitespace() }) {
            return false to "Ingresa una IP (ej. 1.1.1.1) o servidor DNS válido (ej. dns.quad9.net)."
        }

        val isIpv4 = isValidIpv4(clean)
        if (!isIpv4 && !clean.contains('.')) {
            return false to "Formato DNS inválido. Usa una IPv4 (ej. 94.140.14.14) o un hostname (ej. dns.quad9.net)."
        }

        val resolvedIp = if (isIpv4) {
            clean
        } else {
            runCatching {
                InetAddress.getAllByName(clean)
                    .firstOrNull { it is java.net.Inet4Address }
                    ?.hostAddress
            }.getOrNull()
        }

        if (!isIpv4 && resolvedIp == null && !isDeviceOwner()) {
            return false to "No se pudo resolver $clean. Verifica la red o ingresa la IP del DNS."
        }

        prefs.dnsConfigMode = DnsConfigMode.MANUAL
        prefs.manualDnsServer = clean
        prefs.manualDnsResolvedIp = resolvedIp.orEmpty()
        if (!resolvedIp.isNullOrBlank()) {
            prefs.upstreamDnsPrimary = resolvedIp
        }
        if (!isIpv4) {
            prefs.privateDnsModeName = PrivateDnsMode.SPECIFIED_HOST.name
            prefs.privateDnsHost = clean
        } else {
            prefs.privateDnsModeName = PrivateDnsMode.OPPORTUNISTIC.name
        }

        blocklistRepository.reload()
        if (GuardState.active.get() && prefs.vpnMode == VpnMode.DNS_GUARD) {
            MdmVpnService.rebuildIfActive(appContext)
        }

        if (isDeviceOwner() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val code = runCatching {
                if (isIpv4) {
                    dpm.setGlobalPrivateDnsModeOpportunistic(admin)
                } else {
                    dpm.setGlobalPrivateDnsModeSpecifiedHost(admin, clean)
                }
            }.getOrDefault(-1)
            if (code == DevicePolicyManager.PRIVATE_DNS_SET_NO_ERROR) {
                return true to "DNS Manual aplicado: $clean"
            }
        }

        val targetDetail = if (!isIpv4 && !resolvedIp.isNullOrBlank()) "$clean ($resolvedIp)" else clean
        return true to "DNS Manual guardado ($targetDetail). Activa la VPN para aplicarlo sin Admin."
    }

    private fun isValidIpv4(value: String): Boolean {
        val parts = value.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            val n = part.toIntOrNull() ?: return false
            n in 0..255 && part == n.toString()
        }
    }

    fun currentPrivateDnsMode(): PrivateDnsMode =
        runCatching { PrivateDnsMode.valueOf(prefs.privateDnsModeName) }.getOrDefault(PrivateDnsMode.OFF)

    fun prepareVpnIntent(): Intent? = VpnService.prepare(appContext)

    companion object {
        val OTA_UPDATER_PACKAGES: Set<String> = setOf(
            "com.wssyncmldm",
            "com.sec.android.soagent",
            "com.sec.android.fotaclient",
            "com.android.updater",
            "com.xiaomi.updater",
            "com.motorola.ccc.ota",
            "com.oplus.ota",
            "com.coloros.ota",
            "com.oppo.ota",
            "com.huawei.android.hwouc",
            "com.oneplus.opbackup",
            "com.lge.updatecenter"
        )

        fun resolveDefaultLauncherPackage(context: Context): String? {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val info = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.applicationContext.packageManager.resolveActivity(
                        intent,
                        PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                    )
                } else {
                    @Suppress("DEPRECATION")
                    context.applicationContext.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                }
            }.getOrNull()
            return info?.activityInfo?.packageName?.takeIf { it.isNotBlank() && it != "android" }
        }

        internal fun evaluateRestoreOutcome(
            packageName: String,
            unhideOk: Boolean,
            unsuspendOk: Boolean
        ): Pair<Boolean, String> = when {
            unhideOk && unsuspendOk -> true to "$packageName restaurada."
            !unhideOk && !unsuspendOk -> false to "Android no permitió mostrar ni reactivar $packageName."
            !unhideOk -> false to "Android no permitió volver a mostrar $packageName."
            else -> false to "Android no permitió quitar la suspensión de $packageName."
        }

        fun resolveRestrictionEnabled(
            key: String,
            savedEnabled: Boolean,
            override: Boolean?,
            antiResetActive: Boolean,
            updateInProgress: Boolean,
            protectedKeys: Collection<String> = AntiResetGuard.PROTECTED_RESTRICTIONS,
            allowExternalVpn: Boolean? = null,
            allowAppUpdates: Boolean? = null,
        ): Boolean {
            if (key == UserManager.DISALLOW_INSTALL_APPS && updateInProgress) return false
            if (key == UserManager.DISALLOW_CONFIG_VPN && allowExternalVpn == true && override != true) return false
            if (key == UserManager.DISALLOW_INSTALL_APPS && allowAppUpdates != null && override == null) return !allowAppUpdates
            if (override != null) return override
            if (savedEnabled) return true
            return antiResetActive && key in protectedKeys
        }
    }
}
