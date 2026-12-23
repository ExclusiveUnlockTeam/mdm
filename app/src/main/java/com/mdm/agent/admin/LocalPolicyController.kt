package com.mdm.agent.admin

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.UserManager
import com.mdm.agent.core.Outcome
import com.mdm.agent.vpn.BlocklistRepository
import com.mdm.agent.vpn.Prefs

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

/**
 * Facade delegating policy domains to focused, testable controllers:
 * - [RestrictionController]
 * - [AppManagementController]
 * - [NetworkPolicyController]
 * - [SystemUpdatePolicyController]
 *
 * Existing Pair<Boolean, String> methods are preserved for UI compatibility;
 * new callers should prefer the type-safe *Outcome methods or the specialized controllers.
 */
class LocalPolicyController(private val context: Context) {
    private val appContext = context.applicationContext
    private val dpm = appContext.getSystemService(DevicePolicyManager::class.java)
    private val admin = ComponentName(appContext, AdminReceiver::class.java)
    val prefs = Prefs(appContext)
    val blocklistRepository = BlocklistRepository(appContext)

    val restrictions: RestrictionController = RestrictionController(
        context = appContext,
        dpm = dpm,
        admin = admin,
        prefs = prefs,
        isDeviceOwnerProvider = ::isDeviceOwner,
        onReapplySystemUpdates = { updates.reapplySystemUpdatePolicy() }
    )

    val updates: SystemUpdatePolicyController = SystemUpdatePolicyController(
        context = appContext,
        dpm = dpm,
        admin = admin,
        prefs = prefs,
        restrictionController = restrictions,
        isDeviceOwnerProvider = ::isDeviceOwner
    )

    val network: NetworkPolicyController = NetworkPolicyController(
        context = appContext,
        dpm = dpm,
        admin = admin,
        prefs = prefs,
        blocklistRepository = blocklistRepository,
        restrictionController = restrictions,
        isDeviceOwnerProvider = ::isDeviceOwner
    )

    val apps: AppManagementController = AppManagementController(
        context = appContext,
        dpm = dpm,
        admin = admin,
        prefs = prefs,
        blocklistRepository = blocklistRepository,
        isDeviceOwnerProvider = ::isDeviceOwner
    )

    fun isDeviceOwner(): Boolean = dpm.isDeviceOwnerApp(appContext.packageName)

    // --- Restrictions ---
    fun loadRestrictions(): List<RestrictionState> = restrictions.loadRestrictions()
    fun setRestrictionOutcome(restriction: Restriction, enabled: Boolean): Outcome<String> =
        restrictions.setRestriction(restriction, enabled)
    fun setRestriction(restriction: Restriction, enabled: Boolean): Pair<Boolean, String> =
        restrictions.setRestriction(restriction, enabled).toStatusPair()
    fun applyAllSavedRestrictions(): Pair<Boolean, String> =
        restrictions.applyAllSavedRestrictions().toStatusPair()

    // --- Apps & Blacklist ---
    fun loadCachedApps(): List<ManagedAppRule> = apps.loadCachedApps()
    fun resolveDefaultLauncherPackage(): String? = apps.resolveDefaultLauncherPackage()
    fun isPackageCritical(packageName: String): Boolean = apps.isPackageCritical(packageName)
    fun loadInstalledApps(): List<ManagedAppRule> = apps.loadInstalledApps()
    fun inspectApkUri(uri: Uri): Result<ApkInspectionResult> = apps.inspectApkUri(uri)
    fun setAppBlacklistActionOutcome(packageName: String, action: BlacklistAction): Outcome<String> =
        apps.setAppBlacklistAction(packageName, action)
    fun setAppBlacklistAction(packageName: String, action: BlacklistAction): Pair<Boolean, String> =
        apps.setAppBlacklistAction(packageName, action).toStatusPair()
    fun forceStopApp(packageName: String): Pair<Boolean, String> =
        apps.forceStopApp(packageName).toStatusPair()
    fun clearAppCacheAndData(packageName: String): Pair<Boolean, String> =
        apps.clearAppCacheAndData(packageName).toStatusPair()
    fun uninstallApp(packageName: String): Pair<Boolean, String> =
        apps.uninstallApp(packageName).toStatusPair()
    fun unfreezeAllApps(): Pair<Boolean, String> =
        apps.unfreezeAllApps().toStatusPair()
    fun blockPackageCompletely(
        packageName: String,
        action: BlacklistAction = BlacklistAction.HIDE,
        extraDomains: Collection<String> = emptyList(),
        addToManualBlacklist: Boolean = true,
        rebuildVpn: Boolean = true
    ): Pair<Boolean, String> = apps.blockPackageCompletely(
        packageName, action, extraDomains, addToManualBlacklist, rebuildVpn
    ).toStatusPair()
    fun unblockManualPackage(packageName: String, rebuildVpn: Boolean = true): Pair<Boolean, String> =
        apps.unblockManualPackage(packageName, rebuildVpn).toStatusPair()
    fun blockPackagesBulk(
        packageNames: Collection<String>,
        action: BlacklistAction = BlacklistAction.HIDE
    ): Pair<Boolean, String> = apps.blockPackagesBulk(packageNames, action).toStatusPair()
    fun restorePackagesBulk(packageNames: Collection<String>): Pair<Boolean, String> =
        apps.restorePackagesBulk(packageNames).toStatusPair()
    fun syncManualBlacklist(): Pair<Boolean, String> =
        apps.syncManualBlacklist().toStatusPair()
    fun syncAllSavedAppBlocks() = apps.syncAllSavedAppBlocks()

    // --- Network / DNS / VPN ---
    fun setAppNetworkRule(packageName: String, blockWifi: Boolean, blockMobile: Boolean) =
        network.setAppNetworkRule(packageName, blockWifi, blockMobile)
    fun reapplySavedDnsAndVpn() = network.reapplySavedDnsAndVpn()
    fun setAllowExternalVpn(allow: Boolean): Pair<Boolean, String> =
        network.setAllowExternalVpn(allow).toStatusPair()
    fun applyAutoDns(): Pair<Boolean, String> = network.applyAutoDns().toStatusPair()
    fun applyManualDns(rawServer: String): Pair<Boolean, String> =
        network.applyManualDns(rawServer).toStatusPair()
    fun currentPrivateDnsMode(): PrivateDnsMode = network.currentPrivateDnsMode()
    fun prepareVpnIntent(): Intent? = network.prepareVpnIntent()

    // --- System & App Updates ---
    fun setBlockSystemUpdates(block: Boolean): Pair<Boolean, String> =
        updates.setBlockSystemUpdates(block).toStatusPair()
    fun reapplySystemUpdatePolicy() = updates.reapplySystemUpdatePolicy()
    fun setBlockAppUpdates(block: Boolean): Pair<Boolean, String> =
        updates.setBlockAppUpdates(block).toStatusPair()

    companion object {
        val OTA_UPDATER_PACKAGES: Set<String> = SystemUpdatePolicyController.OTA_UPDATER_PACKAGES

        fun resolveDefaultLauncherPackage(context: Context): String? =
            AppManagementController.resolveDefaultLauncherPackage(context)

        internal fun evaluateRestoreOutcome(
            packageName: String,
            unhideOk: Boolean,
            unsuspendOk: Boolean
        ): Pair<Boolean, String> =
            AppManagementController.evaluateRestoreOutcome(packageName, unhideOk, unsuspendOk)

        fun resolveRestrictionEnabled(
            key: String,
            savedEnabled: Boolean,
            override: Boolean?,
            antiResetActive: Boolean,
            updateInProgress: Boolean,
            protectedKeys: Collection<String> = AntiResetGuard.PROTECTED_RESTRICTIONS,
            allowExternalVpn: Boolean? = null,
            allowAppUpdates: Boolean? = null,
        ): Boolean = RestrictionController.resolveRestrictionEnabled(
            key, savedEnabled, override, antiResetActive, updateInProgress,
            protectedKeys, allowExternalVpn, allowAppUpdates
        )
    }
}
