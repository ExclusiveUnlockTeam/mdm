package com.mdm.agent.admin

import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.mdm.agent.core.Outcome
import com.mdm.agent.vpn.BlocklistRepository
import com.mdm.agent.vpn.MdmDnsThreatPolicy
import com.mdm.agent.vpn.MdmPackageDnsMonitor
import com.mdm.agent.vpn.MdmVpnService
import com.mdm.agent.vpn.Prefs
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Manages installed app inventory, APK inspection, blacklist (suspend/hide), stop, clear, and uninstall.
 */
class AppManagementController(
    context: Context,
    private val dpm: DevicePolicyManager,
    private val admin: ComponentName,
    private val prefs: Prefs,
    private val blocklistRepository: BlocklistRepository,
    private val isDeviceOwnerProvider: () -> Boolean = { dpm.isDeviceOwnerApp(context.applicationContext.packageName) },
) {
    private val appContext = context.applicationContext

    fun loadCachedApps(): List<ManagedAppRule> = AppListCache.load(appContext)

    fun resolveDefaultLauncherPackage(): String? = resolveDefaultLauncherPackage(appContext)

    fun isPackageCritical(packageName: String): Boolean {
        if (AntiResetPackagePolicy.isProtectedCorePackage(packageName, appContext.packageName)) return true
        val defaultLauncher = resolveDefaultLauncherPackage()
        return defaultLauncher != null && defaultLauncher == packageName && packageName != appContext.packageName
    }

    fun loadInstalledApps(): List<ManagedAppRule> {
        val pm = appContext.packageManager
        val isDo = isDeviceOwnerProvider()
        val wifiBlocked = prefs.wifiBlockedPackages()
        val mobileBlocked = prefs.mobileBlockedPackages()
        val suspended = prefs.suspendedPackages()
        val hidden = prefs.hiddenPackages()
        val manual = prefs.manualBlacklistPackages()
        val activeAdmins = runCatching { dpm.activeAdmins?.map { it.packageName }.orEmpty().toSet() }.getOrDefault(emptySet())
        val adminReceivers = MdmPackageDnsMonitor.queryDeviceAdminPackages(pm)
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

        val seenPkgs = packages.map { it.packageName }.toHashSet()
        (hidden + suspended + manual).forEach { pkg ->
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
                val isThreat = MdmDnsThreatPolicy.isMdmOrItAdminPackage(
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

    fun inspectApkUri(uri: Uri): Result<ApkInspectionResult> = runCatching {
        val tempFile = File.createTempFile("inspect_", ".apk", appContext.cacheDir)
        try {
            val copied = appContext.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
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
            val isThreat = MdmDnsThreatPolicy.isMdmOrItAdminPackage(
                packageName = pkg,
                appLabel = label,
                hasDeviceAdminReceiver = hasAdminReceiver,
                requestedPermissions = reqPerms,
                isSystemApp = false,
                ownPackageName = appContext.packageName,
            )
            val protectedHosts = blocklistRepository.protectedServerHostsSet()
            val domains = LinkedHashSet<String>()
            domains.addAll(MdmDnsThreatPolicy.knownDomainsForPackage(pkg, label, protectedHosts))
            domains.addAll(MdmDnsThreatPolicy.scanApkDomains(tempFile.absolutePath, protectedHosts))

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

    fun setAppBlacklistAction(packageName: String, action: BlacklistAction): Outcome<String> {
        if (packageName == appContext.packageName) {
            return Outcome.Failure("No puedes bloquear el propio agente.")
        }
        if (!isDeviceOwnerProvider()) {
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
            return Outcome.Success(
                packageName,
                "Regla guardada localmente (Suspender/Ocultar requiere Device Owner; usa Wi-Fi/Datos sin Admin)."
            )
        }
        return try {
            val outcome = when (action) {
                BlacklistAction.NONE -> {
                    val wasHidden = runCatching { dpm.isApplicationHidden(admin, packageName) }.getOrDefault(false)
                    val unhideOk = if (wasHidden) {
                        runCatching { dpm.setApplicationHidden(admin, packageName, false) }.getOrDefault(false)
                    } else true
                    val wasSuspended = runCatching { dpm.isPackageSuspended(admin, packageName) }.getOrDefault(false)
                    val unsuspendOk = if (wasSuspended) {
                        runCatching { dpm.setPackagesSuspended(admin, arrayOf(packageName), false).isEmpty() }.getOrDefault(false)
                    } else true
                    Outcome.fromPair(evaluateRestoreOutcome(packageName, unhideOk, unsuspendOk))
                }
                BlacklistAction.SUSPEND -> {
                    dpm.setApplicationHidden(admin, packageName, false)
                    val failed = dpm.setPackagesSuspended(admin, arrayOf(packageName), true)
                    MdmPackageDnsMonitor.stopPackageProcesses(appContext, packageName)
                    if (failed.isEmpty()) Outcome.ok("$packageName suspendida y detenida.")
                    else Outcome.Failure("Android no permitió suspender $packageName.")
                }
                BlacklistAction.HIDE -> {
                    dpm.setPackagesSuspended(admin, arrayOf(packageName), false)
                    runCatching { dpm.setUninstallBlocked(admin, packageName, false) }
                    val ok = dpm.setApplicationHidden(admin, packageName, true)
                    MdmPackageDnsMonitor.stopPackageProcesses(appContext, packageName)
                    if (ok) Outcome.ok("$packageName ocultada y detenida.")
                    else Outcome.Failure("Android no permitió ocultar $packageName.")
                }
            }
            if (outcome.isSuccess) {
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
                Outcome.Success(packageName, outcome.messageOrReason())
            } else {
                Outcome.Failure(outcome.messageOrReason())
            }
        } catch (error: Exception) {
            Outcome.Failure(error.message ?: "Error al actualizar $packageName", error)
        }
    }

    fun forceStopApp(packageName: String): Outcome<String> {
        val cleanPkg = PackageSearchPolicy.normalizePackageInput(packageName)
            ?: return Outcome.Failure("Package ID inválido.")
        if (cleanPkg == appContext.packageName) {
            return Outcome.Failure("No puedes detener el propio agente.")
        }
        return try {
            val stopResult = com.mdm.agent.core.ProcessControlHelper.stopPackageProcesses(
                context = appContext,
                packageName = cleanPkg,
                timeoutSeconds = 3L,
                allowShellFallback = true,
            )
            val msg = when {
                stopResult.forceStopped -> "Detención forzada aplicada a $cleanPkg."
                stopResult.backgroundKilled && isDeviceOwnerProvider() -> "Procesos en segundo plano detenidos para $cleanPkg."
                else -> "Solicitud de detención enviada para $cleanPkg."
            }
            Outcome.Success(cleanPkg, msg)
        } catch (error: Exception) {
            Outcome.Failure(error.message ?: "No se pudo detener $cleanPkg.", error)
        }
    }

    fun clearAppCacheAndData(packageName: String): Outcome<String> {
        val cleanPkg = PackageSearchPolicy.normalizePackageInput(packageName)
            ?: return Outcome.Failure("Package ID inválido.")
        if (cleanPkg == appContext.packageName) {
            return Outcome.Failure("No puedes borrar los datos del propio agente.")
        }
        if (!isDeviceOwnerProvider()) {
            return Outcome.Failure("Se requiere Device Owner para borrar caché y datos de otras apps.")
        }
        val latch = CountDownLatch(1)
        val resultRef = AtomicBoolean(false)
        val callbackExecutor = Executors.newSingleThreadExecutor()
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
            val completed = latch.await(8, TimeUnit.SECONDS)
            when {
                !completed -> Outcome.Failure("Tiempo agotado al borrar caché/datos de $cleanPkg.")
                resultRef.get() -> Outcome.Success(cleanPkg, "Caché y datos borrados para $cleanPkg.")
                else -> Outcome.Failure("Android no permitió borrar caché/datos de $cleanPkg.")
            }
        } catch (error: Exception) {
            Outcome.Failure(error.message ?: "Error al borrar caché/datos de $cleanPkg.", error)
        } finally {
            callbackExecutor.shutdown()
        }
    }

    fun uninstallApp(packageName: String, commandId: String? = null): Outcome<String> {
        val cleanPkg = PackageSearchPolicy.normalizePackageInput(packageName)
            ?: return Outcome.Failure("Package ID inválido.")
        if (cleanPkg == appContext.packageName) {
            return Outcome.Failure("No puedes desinstalar el propio agente.")
        }
        val appInfo = runCatching {
            appContext.packageManager.getApplicationInfo(cleanPkg, 0)
        }.getOrNull() ?: return Outcome.Failure("El paquete $cleanPkg no está instalado.")

        val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        val isUpdatedSystem = (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        if (isSystem && !isUpdatedSystem) {
            return Outcome.Failure("Es una app de sistema; usa Ocultar o Suspender en su lugar.")
        }

        return try {
            if (isDeviceOwnerProvider()) {
                runCatching { dpm.setUninstallBlocked(admin, cleanPkg, false) }
                val callbackIntent = Intent(appContext, UninstallResultReceiver::class.java).apply {
                    putExtra(UninstallResultReceiver.EXTRA_PACKAGE_NAME, cleanPkg)
                    if (!commandId.isNullOrBlank()) {
                        putExtra(UninstallResultReceiver.EXTRA_COMMAND_ID, commandId)
                    }
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val pending = PendingIntent.getBroadcast(
                    appContext,
                    (commandId ?: cleanPkg).hashCode(),
                    callbackIntent,
                    flags
                )
                appContext.packageManager.packageInstaller.uninstall(cleanPkg, pending.intentSender)
                Outcome.Success(cleanPkg, "Desinstalando $cleanPkg…")
            } else {
                val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$cleanPkg")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                appContext.startActivity(intent)
                Outcome.Success(cleanPkg, "Abriendo desinstalador para $cleanPkg.")
            }
        } catch (error: Exception) {
            Outcome.Failure(error.message ?: "No se pudo desinstalar $cleanPkg.", error)
        }
    }

    fun unfreezeAllApps(): Outcome<Int> {
        val osTracked = AppListCache.load(appContext)
            .filter { it.isHiddenInOs || it.isSuspendedInOs || it.isBlocked }
            .map { it.packageName }
        val targets = (prefs.hiddenPackages() + prefs.suspendedPackages() + prefs.manualBlacklistPackages() + osTracked)
            .filter { it != appContext.packageName }
            .distinct()
        if (targets.isEmpty()) {
            return Outcome.Success(0, "No hay apps congeladas ni bloqueadas.")
        }
        return restorePackagesBulk(targets)
    }

    fun blockPackageCompletely(
        packageName: String,
        action: BlacklistAction = BlacklistAction.HIDE,
        extraDomains: Collection<String> = emptyList(),
        addToManualBlacklist: Boolean = true,
        rebuildVpn: Boolean = true,
        blockWifi: Boolean = true,
        blockMobile: Boolean = true,
        respectProtectedCore: Boolean = false,
    ): Outcome<String> {
        val normalized = PackageSearchPolicy.normalizePackageInput(packageName)
            ?: return Outcome.Failure("Package ID inválido.")
        if (normalized == appContext.packageName) {
            return Outcome.Failure("No puedes bloquear el propio agente.")
        }
        if (respectProtectedCore && isPackageCritical(normalized)) {
            return Outcome.Failure("$normalized es un paquete crítico del sistema y no puede bloquearse.")
        }

        if (addToManualBlacklist) {
            prefs.addManualBlacklistPackage(normalized)
        }
        prefs.setWifiBlocked(normalized, blockWifi)
        prefs.setMobileBlocked(normalized, blockMobile)
        AppListCache.updatePackageRule(appContext, normalized) {
            it.copy(
                blockWifi = blockWifi,
                blockMobile = blockMobile,
                isManualBlacklist = addToManualBlacklist || it.isManualBlacklist
            )
        }

        val domainsToBlock = LinkedHashSet<String>()
        domainsToBlock.addAll(extraDomains)
        val protectedHosts = blocklistRepository.protectedServerHostsSet()
        runCatching {
            val ai = appContext.packageManager.getApplicationInfo(normalized, 0)
            val label = runCatching { appContext.packageManager.getApplicationLabel(ai).toString() }.getOrDefault(normalized)
            domainsToBlock.addAll(MdmDnsThreatPolicy.knownDomainsForPackage(normalized, label, protectedHosts))
            domainsToBlock.addAll(MdmDnsThreatPolicy.scanApkDomains(ai.sourceDir, protectedHosts))
        }.onFailure {
            domainsToBlock.addAll(MdmDnsThreatPolicy.knownDomainsForPackage(normalized, normalized, protectedHosts))
        }

        val addedDns = if (domainsToBlock.isNotEmpty()) {
            blocklistRepository.blockMdmDomains(domainsToBlock)
        } else 0

        val osOutcome = if (action == BlacklistAction.NONE) {
            Outcome.Success(normalized, "Red bloqueada para $normalized.")
        } else {
            val firstAttempt = setAppBlacklistAction(normalized, action)
            if (action == BlacklistAction.HIDE && isDeviceOwnerProvider()) {
                val hidden = runCatching { dpm.isApplicationHidden(admin, normalized) }.getOrDefault(false)
                if (!hidden) {
                    setAppBlacklistAction(normalized, BlacklistAction.SUSPEND)
                } else {
                    firstAttempt
                }
            } else {
                firstAttempt
            }
        }
        if (rebuildVpn) {
            MdmVpnService.rebuildIfActive(appContext)
        }
        val dnsNote = if (addedDns > 0) " + $addedDns DNS bloqueados." else ""
        return Outcome.Success(normalized, "${osOutcome.messageOrReason()}$dnsNote")
    }

    fun unblockManualPackage(packageName: String, rebuildVpn: Boolean = true): Outcome<String> {
        prefs.removeManualBlacklistPackage(packageName)
        prefs.setWifiBlocked(packageName, false)
        prefs.setMobileBlocked(packageName, false)
        val res = setAppBlacklistAction(packageName, BlacklistAction.NONE)
        AppListCache.updatePackageRule(appContext, packageName) {
            it.copy(
                blockWifi = false,
                blockMobile = false,
                isManualBlacklist = false,
                blacklistAction = if (res.isSuccess) BlacklistAction.NONE else it.blacklistAction
            )
        }
        if (rebuildVpn) {
            MdmVpnService.rebuildIfActive(appContext)
        }
        return if (res.isSuccess) {
            Outcome.Success(packageName, "$packageName quitado de blacklist y restaurado.")
        } else {
            Outcome.Failure(res.messageOrReason())
        }
    }

    fun blockPackagesBulk(
        packageNames: Collection<String>,
        action: BlacklistAction = BlacklistAction.HIDE
    ): Outcome<Int> {
        val defaultLauncher = resolveDefaultLauncherPackage()
        val targets = packageNames
            .filter {
                it != appContext.packageName &&
                    !AntiResetPackagePolicy.isProtectedCorePackage(it, appContext.packageName) &&
                    it != defaultLauncher
            }
            .distinct()
        if (targets.isEmpty()) return Outcome.Failure("No hay paquetes bloqueables en la selección.")
        var okCount = 0
        targets.forEach { pkg ->
            if (blockPackageCompletely(pkg, action = action, addToManualBlacklist = false, rebuildVpn = false).isSuccess) {
                okCount++
            }
        }
        MdmVpnService.rebuildIfActive(appContext)
        return Outcome.Success(okCount, "$okCount paquete(s) bloqueados (red + sistema).")
    }

    fun restorePackagesBulk(packageNames: Collection<String>): Outcome<Int> {
        val targets = packageNames.filter { it != appContext.packageName }.distinct()
        if (targets.isEmpty()) return Outcome.Failure("No hay paquetes para restaurar.")
        var okCount = 0
        targets.forEach { pkg ->
            if (unblockManualPackage(pkg, rebuildVpn = false).isSuccess) okCount++
        }
        MdmVpnService.rebuildIfActive(appContext)
        val failed = targets.size - okCount
        return if (failed == 0) {
            Outcome.Success(okCount, "$okCount paquete(s) restaurados.")
        } else {
            Outcome.Failure("$okCount restaurado(s), $failed no pudieron restaurarse.")
        }
    }

    fun syncManualBlacklist(): Outcome<Int> {
        val manual = prefs.manualBlacklistPackages()
        if (!isDeviceOwnerProvider()) {
            return Outcome.Success(manual.size, "${manual.size} paquetes en lista negra local (sin Admin).")
        }
        val defaultLauncher = resolveDefaultLauncherPackage()
        var okCount = 0
        manual.forEach { pkg ->
            if (pkg != appContext.packageName &&
                !AntiResetPackagePolicy.isProtectedCorePackage(pkg, appContext.packageName) &&
                pkg != defaultLauncher
            ) {
                MdmPackageDnsMonitor.stopPackageProcesses(appContext, pkg)
                val targetState = if (pkg in prefs.hiddenPackages()) BlacklistAction.HIDE else BlacklistAction.SUSPEND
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
        return Outcome.Success(okCount, "$okCount/${manual.size} paquetes manuales bloqueados vía Device Owner.")
    }

    fun syncAllSavedAppBlocks() {
        if (!isDeviceOwnerProvider()) return
        val defaultLauncher = resolveDefaultLauncherPackage()
        syncManualBlacklist()
        prefs.suspendedPackages().forEach { pkg ->
            if (pkg != appContext.packageName &&
                !AntiResetPackagePolicy.isProtectedCorePackage(pkg, appContext.packageName) &&
                pkg != defaultLauncher
            ) {
                runCatching { dpm.setPackagesSuspended(admin, arrayOf(pkg), true) }
            }
        }
        prefs.hiddenPackages().forEach { pkg ->
            if (pkg != appContext.packageName &&
                !AntiResetPackagePolicy.isProtectedCorePackage(pkg, appContext.packageName) &&
                pkg != defaultLauncher
            ) {
                runCatching { dpm.setApplicationHidden(admin, pkg, true) }
            }
        }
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

    companion object {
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
    }
}
