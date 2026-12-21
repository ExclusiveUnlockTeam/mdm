package com.mdm.agent.vpn

import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.mdm.agent.admin.AdminReceiver
import com.mdm.agent.admin.AntiResetPackagePolicy
import com.mdm.agent.admin.AppListCache
import com.mdm.agent.admin.BlacklistAction
import com.mdm.agent.admin.LocalPolicyController
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

object MdmPackageDnsMonitor {
    private val scanExecutor = Executors.newSingleThreadExecutor()
    private val SAFE_PACKAGE_REGEX = Regex("^[a-zA-Z0-9_.]+$")

    fun scanAllPackagesAndSessionsAsync(context: Context) {
        val appContext = context.applicationContext
        scanExecutor.execute {
            runCatching { scanAllPackagesAndSessions(appContext) }
                .onFailure { Log.w("MDM-EU", "async MDM package/DNS scan failed: ${it.message}") }
        }
    }

    fun onPackageAddedOrUpdated(context: Context, packageName: String?): MdmDnsLogEntry? {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isEmpty() || pkg == context.packageName) return null
        val entry = inspectAndBlockPackage(
            context = context.applicationContext,
            packageName = pkg,
            source = MdmDnsEventSource.INSTALL_ATTEMPT,
        )
        return entry
    }

    fun handleInstallSession(context: Context, sessionInfo: PackageInstaller.SessionInfo?): MdmDnsLogEntry? {
        if (sessionInfo == null) return null
        val appContext = context.applicationContext
        val pkg = sessionInfo.appPackageName?.trim().orEmpty()
        val label = sessionInfo.appLabel?.toString()?.trim().orEmpty()
        if (pkg == appContext.packageName) return null
        if (pkg.isEmpty() && label.isEmpty()) return null

        val prefs = Prefs(appContext)
        if (pkg.isNotEmpty() && pkg in prefs.antiResetExcludedPackages()) return null

        val isMdmOrIt = if (pkg.isNotEmpty()) {
            MdmDnsThreatPolicy.isMdmOrItAdminPackage(
                packageName = pkg,
                appLabel = label,
                hasDeviceAdminReceiver = false,
                requestedPermissions = emptySet(),
                isSystemApp = false,
                ownPackageName = appContext.packageName,
            )
        } else {
            val lower = label.lowercase()
            "mdm" in lower || "it admin" in lower || "it-admin" in lower || "device admin" in lower
        }
        if (!isMdmOrIt) return null

        val repo = BlocklistRepository(appContext)
        val protectedHosts = repo.protectedServerHostsSet()
        val domains = LinkedHashSet<String>()
        if (pkg.isNotEmpty()) {
            domains.addAll(MdmDnsThreatPolicy.knownDomainsForPackage(pkg, label, protectedHosts))
            runCatching {
                val info = appContext.packageManager.getApplicationInfo(pkg, 0)
                domains.addAll(MdmDnsThreatPolicy.scanApkDomains(info.sourceDir, protectedHosts))
            }
        }

        val addedDns = if (domains.isNotEmpty()) repo.blockMdmDomains(domains) else 0
        if (addedDns > 0) {
            MdmVpnService.rebuildIfActive(appContext)
        }

        runCatching {
            appContext.packageManager.packageInstaller.abandonSession(sessionInfo.sessionId)
        }

        val pkgBlocked = if (pkg.isNotEmpty()) blockPackageAcrossLayers(appContext, pkg) else false
        return MdmDnsLogStore.record(
            context = appContext,
            packageName = pkg.ifBlank { null },
            appLabel = label.ifBlank { pkg.ifBlank { "Instalador MDM / IT Admin" } },
            source = MdmDnsEventSource.INSTALL_ATTEMPT,
            domains = domains,
            packageBlocked = pkgBlocked,
            dnsBlocked = domains.isNotEmpty(),
        )
    }

    fun scanAllPackagesAndSessions(context: Context): List<MdmDnsLogEntry> {
        val appContext = context.applicationContext
        MdmDnsLogStore.loadIfNeeded(appContext)
        val repo = BlocklistRepository(appContext)
        val protectedHosts = repo.protectedServerHostsSet()
        val prefs = Prefs(appContext)
        val excluded = prefs.antiResetExcludedPackages()
        val pm = appContext.packageManager
        val dpm = appContext.getSystemService(DevicePolicyManager::class.java)
        val activeAdmins = dpm?.activeAdmins?.map { it.packageName }.orEmpty().toSet()
        val adminReceivers = queryDeviceAdminPackages(pm)

        val discovered = ArrayList<MdmDnsLogEntry>()

        runCatching {
            pm.packageInstaller.allSessions.forEach { session ->
                handleInstallSession(appContext, session)?.let(discovered::add)
            }
        }

        val packages = loadInstalledPackages(pm)
        val allNewDomains = LinkedHashSet<String>()
        packages.forEach { pkgInfo ->
            val appInfo = pkgInfo.applicationInfo ?: return@forEach
            val pkg = pkgInfo.packageName ?: return@forEach
            if (pkg == appContext.packageName || pkg in excluded) return@forEach
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val label = runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrDefault(pkg)
            val perms = pkgInfo.requestedPermissions?.toSet().orEmpty()
            val hasAdminReceiver = pkg in adminReceivers || pkg in activeAdmins

            val isMdmOrIt = MdmDnsThreatPolicy.isMdmOrItAdminPackage(
                packageName = pkg,
                appLabel = label,
                hasDeviceAdminReceiver = hasAdminReceiver,
                requestedPermissions = perms,
                isSystemApp = isSystem,
                ownPackageName = appContext.packageName,
            ) || AntiResetPackagePolicy.inspect(
                input = com.mdm.agent.admin.PackageInspectionInput(
                    packageName = pkg,
                    label = label,
                    isSystemApp = isSystem,
                    requestedPermissions = perms,
                    isActiveDeviceAdmin = pkg in activeAdmins,
                    hasDeviceAdminReceiver = pkg in adminReceivers,
                ),
                ownPackageName = appContext.packageName,
                manualBlockedPackages = prefs.antiResetManualPackages(),
                manualExcludedPackages = excluded,
            ) != null

            if (!isMdmOrIt) return@forEach

            val domains = LinkedHashSet<String>()
            domains.addAll(MdmDnsThreatPolicy.knownDomainsForPackage(pkg, label, protectedHosts))
            domains.addAll(MdmDnsThreatPolicy.scanApkDomains(appInfo.sourceDir, protectedHosts))
            allNewDomains.addAll(domains)

            val pkgBlocked = blockPackageAcrossLayers(appContext, pkg)
            val entry = MdmDnsLogStore.record(
                context = appContext,
                packageName = pkg,
                appLabel = label,
                source = MdmDnsEventSource.PACKAGE_SCAN,
                domains = domains,
                packageBlocked = pkgBlocked,
                dnsBlocked = domains.isNotEmpty(),
            )
            discovered.add(entry)
        }

        if (allNewDomains.isNotEmpty() && repo.blockMdmDomains(allNewDomains) > 0) {
            MdmVpnService.rebuildIfActive(appContext)
        } else if (discovered.any { it.packageBlocked }) {
            MdmVpnService.rebuildIfActive(appContext)
        }
        return discovered
    }

    fun inspectAndBlockPackage(
        context: Context,
        packageName: String,
        source: MdmDnsEventSource = MdmDnsEventSource.PACKAGE_SCAN,
    ): MdmDnsLogEntry? {
        val appContext = context.applicationContext
        val prefs = Prefs(appContext)
        val excluded = prefs.antiResetExcludedPackages()
        if (packageName == appContext.packageName || packageName in excluded) return null

        val pm = appContext.packageManager
        val pkgInfo = loadPackageInfo(pm, packageName) ?: return null
        val appInfo = pkgInfo.applicationInfo ?: return null
        val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        val label = runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrDefault(packageName)
        val perms = pkgInfo.requestedPermissions?.toSet().orEmpty()
        val dpm = appContext.getSystemService(DevicePolicyManager::class.java)
        val activeAdmins = dpm?.activeAdmins?.map { it.packageName }.orEmpty().toSet()
        val adminReceivers = queryDeviceAdminPackages(pm)

        val isMdmOrIt = MdmDnsThreatPolicy.isMdmOrItAdminPackage(
            packageName = packageName,
            appLabel = label,
            hasDeviceAdminReceiver = packageName in adminReceivers || packageName in activeAdmins,
            requestedPermissions = perms,
            isSystemApp = isSystem,
            ownPackageName = appContext.packageName,
        ) || AntiResetPackagePolicy.inspect(
            input = com.mdm.agent.admin.PackageInspectionInput(
                packageName = packageName,
                label = label,
                isSystemApp = isSystem,
                requestedPermissions = perms,
                isActiveDeviceAdmin = packageName in activeAdmins,
                hasDeviceAdminReceiver = packageName in adminReceivers,
            ),
            ownPackageName = appContext.packageName,
            manualBlockedPackages = prefs.antiResetManualPackages(),
            manualExcludedPackages = excluded,
        ) != null

        if (!isMdmOrIt) return null

        val repo = BlocklistRepository(appContext)
        val protectedHosts = repo.protectedServerHostsSet()
        val domains = LinkedHashSet<String>()
        domains.addAll(MdmDnsThreatPolicy.knownDomainsForPackage(packageName, label, protectedHosts))
        domains.addAll(MdmDnsThreatPolicy.scanApkDomains(appInfo.sourceDir, protectedHosts))

        if (domains.isNotEmpty() && repo.blockMdmDomains(domains) > 0) {
            MdmVpnService.rebuildIfActive(appContext)
        }

        val pkgBlocked = blockPackageAcrossLayers(appContext, packageName)
        MdmVpnService.rebuildIfActive(appContext)
        return MdmDnsLogStore.record(
            context = appContext,
            packageName = packageName,
            appLabel = label,
            source = source,
            domains = domains,
            packageBlocked = pkgBlocked,
            dnsBlocked = domains.isNotEmpty(),
        )
    }

    internal fun stopPackageProcesses(appContext: Context, packageName: String) {
        if (!SAFE_PACKAGE_REGEX.matches(packageName) || packageName == appContext.packageName) return
        runCatching {
            appContext.getSystemService(ActivityManager::class.java)?.killBackgroundProcesses(packageName)
        }
        runCatching {
            val process = ProcessBuilder("am", "force-stop", packageName)
                .redirectErrorStream(true)
                .start()
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                process.destroyForcibly()
            }
        }
    }

    private fun blockPackageAcrossLayers(
        appContext: Context,
        packageName: String,
    ): Boolean {
        if (AntiResetPackagePolicy.isProtectedCorePackage(packageName, appContext.packageName)) {
            return false
        }
        val defaultLauncher = LocalPolicyController.resolveDefaultLauncherPackage(appContext)
        if (defaultLauncher != null && packageName == defaultLauncher) {
            return false
        }
        val prefs = Prefs(appContext)
        prefs.setWifiBlocked(packageName, true)
        prefs.setMobileBlocked(packageName, true)
        AppListCache.updatePackageRule(appContext, packageName) {
            it.copy(blockWifi = true, blockMobile = true)
        }
        stopPackageProcesses(appContext, packageName)

        val dpm = appContext.getSystemService(DevicePolicyManager::class.java) ?: return false
        val admin = ComponentName(appContext, AdminReceiver::class.java)
        if (!dpm.isDeviceOwnerApp(appContext.packageName)) return false

        runCatching { dpm.setUninstallBlocked(admin, packageName, false) }

        val suspendedOk = runCatching {
            dpm.setPackagesSuspended(admin, arrayOf(packageName), true).isEmpty()
        }.getOrDefault(false)

        // Hide user and non-core OEM MDM/Knox/IT-Admin packages so Android force-stops & disables all components.
        val hiddenOk = runCatching {
            dpm.setApplicationHidden(admin, packageName, true)
        }.getOrDefault(false)

        stopPackageProcesses(appContext, packageName)

        if (hiddenOk) {
            prefs.setPackageBlacklistState(packageName, "HIDE")
            AppListCache.updatePackageRule(appContext, packageName) {
                it.copy(
                    blockWifi = true,
                    blockMobile = true,
                    blacklistAction = BlacklistAction.HIDE,
                    isHiddenInOs = true,
                    isSuspendedInOs = false
                )
            }
        } else if (suspendedOk) {
            prefs.setPackageBlacklistState(packageName, "SUSPEND")
            AppListCache.updatePackageRule(appContext, packageName) {
                it.copy(
                    blockWifi = true,
                    blockMobile = true,
                    blacklistAction = BlacklistAction.SUSPEND,
                    isHiddenInOs = false,
                    isSuspendedInOs = true
                )
            }
        }

        if (suspendedOk || hiddenOk) {
            val detected = prefs.antiResetDetectedBlockedPackages().toMutableSet()
            detected.add(packageName)
            prefs.setAntiResetDetectedBlockedPackages(detected)
            Log.i("MDM-EU", "Auto-blocked & stopped MDM/IT-Admin/Knox package: $packageName (suspended=$suspendedOk hidden=$hiddenOk)")
            return true
        }
        return false
    }

    internal fun queryDeviceAdminPackages(pm: PackageManager): Set<String> {
        val intent = Intent("android.app.action.DEVICE_ADMIN_ENABLED")
        val receivers = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryBroadcastReceivers(
                    intent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryBroadcastReceivers(intent, PackageManager.MATCH_ALL)
            }
        }.getOrDefault(emptyList())
        return receivers.mapNotNull { it.activityInfo?.packageName }.toSet()
    }

    private fun loadPackageInfo(pm: PackageManager, packageName: String): PackageInfo? {
        val flags = PackageManager.GET_PERMISSIONS or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            PackageManager.MATCH_UNINSTALLED_PACKAGES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_UNINSTALLED_PACKAGES
        }
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, flags)
            }
        }.getOrNull()
    }

    private fun loadInstalledPackages(pm: PackageManager): List<PackageInfo> {
        val flags = PackageManager.GET_PERMISSIONS or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            PackageManager.MATCH_UNINSTALLED_PACKAGES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_UNINSTALLED_PACKAGES
        }
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(flags)
            }
        }.getOrDefault(emptyList())
    }
}
