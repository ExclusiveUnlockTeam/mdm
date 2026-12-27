package com.mdm.agent.vpn

import android.Manifest
import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.mdm.agent.admin.AdminReceiver
import com.mdm.agent.admin.AntiResetPackagePolicy
import com.mdm.agent.admin.LocalPolicyController
import java.util.concurrent.Executors

object MdmOverlayNotificationGuard {
    private val guardExecutor = Executors.newSingleThreadExecutor()
    private const val ENABLED_NOTIFICATION_LISTENERS = "enabled_notification_listeners"

    /**
     * Evaluates whether a package should have its overlay windows and notifications suppressed.
     * Unlike auto-suspension, this intentionally includes MDM / IT-Admin / Finance-lock apps
     * even if they declare a Device Admin receiver, while never touching self, core OS packages,
     * the default HOME launcher, or manually excluded packages.
     */
    fun isSuppressedMdmPackage(
        packageName: String,
        appLabel: String = "",
        requestedPermissions: Set<String> = emptySet(),
        isSystemApp: Boolean = false,
        ownPackageName: String = "com.mdm.agent",
        defaultLauncherPackage: String? = null,
        manualBlockedPackages: Set<String> = emptySet(),
        defaultBlocklistPackages: Set<String> = emptySet(),
        excludedPackages: Set<String> = emptySet(),
    ): Boolean {
        val pkg = packageName.trim()
        val pkgLower = pkg.lowercase()
        if (pkgLower.isEmpty() || pkgLower == ownPackageName.trim().lowercase()) return false
        if (AntiResetPackagePolicy.isProtectedCorePackage(pkgLower, ownPackageName)) return false
        if (!defaultLauncherPackage.isNullOrBlank() && pkgLower == defaultLauncherPackage.trim().lowercase()) {
            return false
        }
        if (pkg in excludedPackages || pkgLower in excludedPackages) return false
        if (pkg in manualBlockedPackages || pkgLower in manualBlockedPackages) return true
        if (pkg in defaultBlocklistPackages || pkgLower in defaultBlocklistPackages) return true

        return MdmDnsThreatPolicy.isMdmOrItAdminPackage(
            packageName = pkg,
            appLabel = appLabel,
            hasDeviceAdminReceiver = false,
            requestedPermissions = requestedPermissions,
            isSystemApp = isSystemApp,
            ownPackageName = ownPackageName,
        )
    }

    fun shouldSuppressNotification(context: Context, packageName: String?): Boolean {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isEmpty()) return false
        val appContext = context.applicationContext
        val prefs = runCatching { Prefs(appContext) }.getOrNull() ?: return false
        if (!prefs.blockMdmOverlaysAndNotifications) return false

        val defaultLauncher = runCatching {
            LocalPolicyController.resolveDefaultLauncherPackage(appContext)
        }.getOrNull()
        val defaultMap = runCatching {
            DefaultBlocklistPolicy.toMap(DefaultBlocklistPolicy.load(appContext)).keys
        }.getOrDefault(emptySet())
        val pm = appContext.packageManager
        val appInfo = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
        val label = appInfo?.let {
            runCatching { pm.getApplicationLabel(it).toString() }.getOrDefault("")
        }.orEmpty()
        val isSystem = appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0

        return isSuppressedMdmPackage(
            packageName = pkg,
            appLabel = label,
            isSystemApp = isSystem,
            ownPackageName = appContext.packageName,
            defaultLauncherPackage = defaultLauncher,
            manualBlockedPackages = prefs.manualBlacklistPackages() + prefs.antiResetManualPackages(),
            defaultBlocklistPackages = defaultMap,
            excludedPackages = prefs.antiResetExcludedPackages(),
        )
    }

    fun enforceAsync(context: Context) {
        val appContext = context.applicationContext
        guardExecutor.execute {
            runCatching { enforce(appContext) }
                .onFailure { Log.w("MDM-EU", "overlay/notification guard failed: ${it.message}") }
        }
    }

    /**
     * Suppresses overlays and notifications for target MDM packages without suspending,
     * hiding, disabling, or uninstalling any Device Admin app.
     */
    fun enforce(context: Context): Int {
        val appContext = context.applicationContext
        val prefs = Prefs(appContext)
        if (!prefs.blockMdmOverlaysAndNotifications) return 0

        val dpm = appContext.getSystemService(DevicePolicyManager::class.java) ?: return 0
        if (!dpm.isDeviceOwnerApp(appContext.packageName)) return 0
        val admin = AdminReceiver.getComponentName(appContext)

        tryEnableNotificationListenerAsDeviceOwner(appContext, dpm, admin)

        val defaultLauncher = LocalPolicyController.resolveDefaultLauncherPackage(appContext)
        val excluded = prefs.antiResetExcludedPackages()
        val manualBlocked = prefs.manualBlacklistPackages() + prefs.antiResetManualPackages()
        val defaultPkgs = runCatching {
            DefaultBlocklistPolicy.toMap(DefaultBlocklistPolicy.load(appContext)).keys
        }.getOrDefault(emptySet())

        val pm = appContext.packageManager
        val flags = PackageManager.GET_PERMISSIONS or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            PackageManager.MATCH_UNINSTALLED_PACKAGES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_UNINSTALLED_PACKAGES
        }
        val installed = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(flags)
            }
        }.getOrDefault(emptyList())

        var count = 0
        installed.forEach { pkgInfo ->
            val appInfo = pkgInfo.applicationInfo ?: return@forEach
            val pkg = pkgInfo.packageName ?: return@forEach
            val label = runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrDefault(pkg)
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val perms = pkgInfo.requestedPermissions?.toSet().orEmpty()
            val shouldSuppress = isSuppressedMdmPackage(
                packageName = pkg,
                appLabel = label,
                requestedPermissions = perms,
                isSystemApp = isSystem,
                ownPackageName = appContext.packageName,
                defaultLauncherPackage = defaultLauncher,
                manualBlockedPackages = manualBlocked,
                defaultBlocklistPackages = defaultPkgs,
                excludedPackages = excluded,
            )
            if (!shouldSuppress) return@forEach

            var applied = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runCatching {
                    if (dpm.setPermissionGrantState(
                            admin,
                            pkg,
                            Manifest.permission.POST_NOTIFICATIONS,
                            DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED,
                        )
                    ) {
                        applied = true
                    }
                }
            }
            runCatching {
                if (dpm.setPermissionGrantState(
                        admin,
                        pkg,
                        Manifest.permission.SYSTEM_ALERT_WINDOW,
                        DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED,
                    )
                ) {
                    applied = true
                }
            }
            if (applied) {
                count++
                Log.i("MDM-EU", "Suppressed notifications/overlays for MDM package: $pkg")
            }
        }
        return count
    }

    fun applyWindowOverlayProtection(activity: Activity, enabled: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                activity.window.setHideOverlayWindows(enabled)
            }.onFailure { err ->
                Log.w("MDM-EU", "setHideOverlayWindows($enabled) failed: ${err.message}")
            }
        }
    }

    fun listenerComponentName(context: Context): ComponentName =
        ComponentName(context.applicationContext, MdmNotificationBlockerService::class.java)

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val flat = runCatching {
            Settings.Secure.getString(context.contentResolver, ENABLED_NOTIFICATION_LISTENERS)
        }.getOrNull().orEmpty()
        if (flat.isBlank()) return false
        val target = listenerComponentName(context)
        val fullName = target.flattenToString()
        val shortName = target.flattenToShortString()
        return flat.split(':').any { entry ->
            entry.equals(fullName, ignoreCase = false) || entry.equals(shortName, ignoreCase = false)
        }
    }

    fun notificationListenerSettingsIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    private fun tryEnableNotificationListenerAsDeviceOwner(
        context: Context,
        dpm: DevicePolicyManager,
        admin: ComponentName,
    ) {
        if (isNotificationListenerEnabled(context)) return
        val target = listenerComponentName(context).flattenToString()
        runCatching {
            val current = Settings.Secure.getString(context.contentResolver, ENABLED_NOTIFICATION_LISTENERS).orEmpty()
            val entries = current.split(':').map { it.trim() }.filter { it.isNotEmpty() }.toMutableSet()
            if (entries.add(target)) {
                dpm.setSecureSetting(admin, ENABLED_NOTIFICATION_LISTENERS, entries.joinToString(":"))
            }
        }.onFailure { err ->
            Log.w("MDM-EU", "Unable to auto-enable notification listener via Device Owner: ${err.message}")
        }
    }
}
