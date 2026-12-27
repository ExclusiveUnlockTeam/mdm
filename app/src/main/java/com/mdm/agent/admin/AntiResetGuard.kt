package com.mdm.agent.admin

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.UserManager
import android.util.Log
import com.mdm.agent.vpn.Prefs

enum class ResetThreatReason(val label: String) {
    RESET_PERMISSION("Permiso MASTER_CLEAR / FACTORY_RESET"),
    RETAIL_DEMO("Modo Demo / Auto-restablecimiento"),
    RIVAL_DEVICE_ADMIN("Administrador de dispositivo externo"),
    RESET_UTILITY_SIGNATURE("Paquete de restablecimiento / borrado"),
    MANUAL_BLOCK("Bloqueado manualmente")
}

data class PackageInspectionInput(
    val packageName: String,
    val label: String,
    val isSystemApp: Boolean,
    val requestedPermissions: Set<String>,
    val isActiveDeviceAdmin: Boolean,
    val hasDeviceAdminReceiver: Boolean
)

data class ResetPackageThreat(
    val packageName: String,
    val label: String,
    val reason: ResetThreatReason,
    val isSystemApp: Boolean
)

object AntiResetPackagePolicy {
    const val PERM_MASTER_CLEAR = "android.permission.MASTER_CLEAR"
    const val PERM_FACTORY_RESET = "android.permission.FACTORY_RESET"

    val KNOWN_RETAIL_DEMO_PACKAGES = setOf(
        "com.android.retaildemo",
        "com.samsung.android.retaildemo",
        "com.sec.android.retaildemo",
        "com.motorola.demo",
        "com.motorola.retaildemo",
        "com.miui.demo",
        "com.xiaomi.retaildemo",
        "com.huawei.retaildemo",
        "com.honor.retaildemo",
        "com.oppo.retaildemo",
        "com.realme.retaildemo",
        "com.vivo.retaildemo"
    )

    private val SAFE_CORE_EXACT_PACKAGES = setOf(
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.managedprovisioning",
        "com.google.android.setupwizard",
        "com.android.setupwizard",
        "com.sec.android.app.SecSetupWizard",
        "com.miui.provision",
        "com.android.vending",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.google.android.webview",
        "com.android.webview",
        "com.android.keychain",
        "com.android.shell",
        "com.android.nfc",
        "com.android.bluetooth",
        "com.android.networkstack",
        "com.google.android.networkstack",
        "com.android.captiveportallogin",
        "com.google.android.captiveportallogin",
        "com.android.inputmethod.latin",
        "com.google.android.inputmethod.latin"
    )

    private val SAFE_CORE_PREFIXES = listOf(
        "com.android.providers.",
        "com.android.internal.",
        "com.whatsapp",
        "com.facebook."
    )

    private val SAFE_OEM_SYSTEM_PREFIXES = listOf(
        "com.android.",
        "com.google.android.",
        "com.samsung.",
        "com.sec.android.",
        "com.wssyncmldm",
        "com.miui.",
        "com.xiaomi.",
        "com.motorola.",
        "com.huawei.",
        "com.hihonor.",
        "com.honor.",
        "com.oppo.",
        "com.coloros.",
        "com.oplus.",
        "com.heytap.",
        "com.realme.",
        "com.vivo.",
        "com.iqoo."
    )

    private val RESET_PACKAGE_KEYWORDS = listOf(
        "factoryreset",
        "factory_reset",
        "masterclear",
        "master_clear",
        "wipedata",
        "wipe_data",
        "autowipe",
        "auto_wipe",
        "hardreset",
        "hard_reset",
        "resetphone",
        "devicewipe",
        "retaildemo",
        "demomode"
    )

    private val RESET_LABEL_KEYWORDS = listOf(
        "factory reset",
        "master clear",
        "wipe device",
        "wipe data",
        "hard reset",
        "auto wipe",
        "retail demo"
    )

    fun isProtectedCorePackage(packageName: String, ownPackageName: String): Boolean {
        val pkg = packageName.trim().lowercase()
        if (pkg.isEmpty() || pkg == ownPackageName.trim().lowercase()) return true
        if (pkg in KNOWN_RETAIL_DEMO_PACKAGES) return false
        if (pkg in SAFE_CORE_EXACT_PACKAGES) return true
        return SAFE_CORE_PREFIXES.any { pkg.startsWith(it) }
    }

    private fun isProtectedOemSystemPackage(input: PackageInspectionInput, pkgLower: String): Boolean {
        if (!input.isSystemApp) return false
        if (pkgLower in KNOWN_RETAIL_DEMO_PACKAGES) return false
        if (RESET_PACKAGE_KEYWORDS.any { it in pkgLower }) return false
        return SAFE_OEM_SYSTEM_PREFIXES.any { pkgLower.startsWith(it) }
    }

    fun inspect(
        input: PackageInspectionInput,
        ownPackageName: String,
        manualBlockedPackages: Set<String> = emptySet(),
        manualExcludedPackages: Set<String> = emptySet()
    ): ResetPackageThreat? {
        val pkg = input.packageName.trim()
        val pkgLower = pkg.lowercase()
        if (pkg.isEmpty() || pkgLower == ownPackageName.trim().lowercase()) return null
        if (pkg in manualExcludedPackages || pkgLower in manualExcludedPackages) return null

        if (pkgLower in KNOWN_RETAIL_DEMO_PACKAGES) {
            return ResetPackageThreat(
                packageName = pkg,
                label = input.label.ifBlank { pkg },
                reason = ResetThreatReason.RETAIL_DEMO,
                isSystemApp = input.isSystemApp
            )
        }

        if (isProtectedCorePackage(pkg, ownPackageName)) return null

        if (pkg in manualBlockedPackages || pkgLower in manualBlockedPackages) {
            return ResetPackageThreat(
                packageName = pkg,
                label = input.label.ifBlank { pkg },
                reason = ResetThreatReason.MANUAL_BLOCK,
                isSystemApp = input.isSystemApp
            )
        }

        // Never auto-block, suspend, or hide any Device Admin app automatically.
        if (input.isActiveDeviceAdmin || input.hasDeviceAdminReceiver) return null

        if (isProtectedOemSystemPackage(input, pkgLower)) return null

        val hasResetPermission = input.requestedPermissions.any {
            it == PERM_MASTER_CLEAR || it == PERM_FACTORY_RESET
        }
        if (hasResetPermission && !input.isSystemApp) {
            return ResetPackageThreat(
                packageName = pkg,
                label = input.label.ifBlank { pkg },
                reason = ResetThreatReason.RESET_PERMISSION,
                isSystemApp = input.isSystemApp
            )
        }

        val labelLower = input.label.lowercase()
        val matchesSignature = RESET_PACKAGE_KEYWORDS.any { it in pkgLower } ||
            (!input.isSystemApp && RESET_LABEL_KEYWORDS.any { it in labelLower })
        if (matchesSignature) {
            return ResetPackageThreat(
                packageName = pkg,
                label = input.label.ifBlank { pkg },
                reason = ResetThreatReason.RESET_UTILITY_SIGNATURE,
                isSystemApp = input.isSystemApp
            )
        }

        return null
    }
}

data class AntiResetVerificationStatus(
    val isDeviceOwner: Boolean,
    val lockPersisted: Boolean,
    val disallowFactoryReset: Boolean,
    val disallowSafeBoot: Boolean,
    val disallowAddUser: Boolean,
    val uninstallBlocked: Boolean,
    val forceStopBlocked: Boolean,
    val blockedPackagesCount: Int,
    val protectedLayers: Int,
    val totalLayers: Int,
    val isFullyProtected: Boolean,
)

object AntiResetVerificationPolicy {
    fun build(
        isDeviceOwner: Boolean,
        lockPersisted: Boolean,
        disallowFactoryReset: Boolean,
        disallowSafeBoot: Boolean,
        disallowAddUser: Boolean,
        uninstallBlocked: Boolean,
        forceStopBlocked: Boolean,
        blockedPackagesCount: Int,
    ): AntiResetVerificationStatus {
        val checks = listOf(
            disallowFactoryReset,
            disallowSafeBoot,
            disallowAddUser,
            uninstallBlocked,
            forceStopBlocked,
        )
        val passed = checks.count { it }
        val total = checks.size
        return AntiResetVerificationStatus(
            isDeviceOwner = isDeviceOwner,
            lockPersisted = lockPersisted,
            disallowFactoryReset = disallowFactoryReset,
            disallowSafeBoot = disallowSafeBoot,
            disallowAddUser = disallowAddUser,
            uninstallBlocked = uninstallBlocked,
            forceStopBlocked = forceStopBlocked,
            blockedPackagesCount = blockedPackagesCount,
            protectedLayers = passed,
            totalLayers = total,
            isFullyProtected = isDeviceOwner && lockPersisted && passed == total,
        )
    }
}

object AntiResetGuard {
    private const val DP_PREFS = "mdmeu_anti_reset_dp"
    private const val KEY_LOCK_ACTIVE = "anti_reset_lock_active"
    private const val KEY_DP_ANTI_BYPASS_PROTECTED = "anti_bypass_protected_dp"
    private const val KEY_DP_ADB_ENABLED_BY_ADMIN = "adb_enabled_by_admin_dp"
    private const val KEY_DP_RESTRICTION_OVERRIDE_PREFIX = "dp_override_"

    val PROTECTED_RESTRICTIONS = listOf(
        UserManager.DISALLOW_FACTORY_RESET,
        UserManager.DISALLOW_SAFE_BOOT,
        UserManager.DISALLOW_ADD_USER
    )

    private fun dpPrefs(context: Context) =
        context.applicationContext.createDeviceProtectedStorageContext()
            .getSharedPreferences(DP_PREFS, Context.MODE_PRIVATE)

    fun syncDirectBootFlags(
        context: Context,
        antiBypassProtected: Boolean? = null,
        adbEnabledByAdmin: Boolean? = null,
    ) {
        runCatching {
            val edit = dpPrefs(context).edit()
            if (antiBypassProtected != null) {
                edit.putBoolean(KEY_DP_ANTI_BYPASS_PROTECTED, antiBypassProtected)
            }
            if (adbEnabledByAdmin != null) {
                edit.putBoolean(KEY_DP_ADB_ENABLED_BY_ADMIN, adbEnabledByAdmin)
            }
            edit.commit()
        }
    }

    fun syncDirectBootRestrictionOverride(context: Context, key: String, enabled: Boolean?) {
        runCatching {
            val edit = dpPrefs(context).edit()
            val dpKey = "$KEY_DP_RESTRICTION_OVERRIDE_PREFIX$key"
            if (enabled == null) {
                edit.remove(dpKey)
            } else {
                edit.putString(dpKey, enabled.toString())
            }
            edit.commit()
        }
    }

    fun isAntiResetLockActive(context: Context): Boolean {
        val dpActive = runCatching {
            dpPrefs(context).getBoolean(KEY_LOCK_ACTIVE, false)
        }.getOrDefault(false)
        if (dpActive) return true
        val um = context.applicationContext.getSystemService(UserManager::class.java)
        if (um != null && !um.isUserUnlocked) return false
        return runCatching { Prefs(context).antiResetLockEnabled }.getOrDefault(false)
    }

    fun setAntiResetLockActive(context: Context, active: Boolean, resetOverrides: Boolean = false) {
        val appContext = context.applicationContext
        runCatching {
            val dpEdit = dpPrefs(appContext).edit().putBoolean(KEY_LOCK_ACTIVE, active)
            if (active && resetOverrides) {
                PROTECTED_RESTRICTIONS.forEach { key ->
                    dpEdit.putString("$KEY_DP_RESTRICTION_OVERRIDE_PREFIX$key", "true")
                }
            }
            dpEdit.commit()
        }
        val um = appContext.getSystemService(UserManager::class.java)
        if (um == null || um.isUserUnlocked) {
            runCatching {
                val prefs = Prefs(appContext)
                prefs.antiResetLockEnabled = active
                if (active) {
                    PROTECTED_RESTRICTIONS.forEach { key ->
                        if (resetOverrides || prefs.restrictionOverride(key) != false) {
                            prefs.setRestrictionEnabled(key, true)
                            if (resetOverrides) {
                                prefs.setRestrictionOverride(key, true)
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Safe to invoke during LOCKED_BOOT_COMPLETED before user unlock: reads only Device Protected
     * Storage and re-asserts DPM hardware/reset/ADB/anti-force-stop locks immediately.
     */
    fun enforceCoreOnLockedBoot(context: Context) {
        runCatching {
            val appContext = context.applicationContext
            val dpm = appContext.getSystemService(DevicePolicyManager::class.java) ?: return
            if (!dpm.isDeviceOwnerApp(appContext.packageName)) return
            val admin = ComponentName(appContext, AdminReceiver::class.java)
            val dp = runCatching { dpPrefs(appContext) }.getOrNull()
            val dpLockActive = dp?.getBoolean(KEY_LOCK_ACTIVE, false) == true
            val dpAntiBypassProtected = dp?.getBoolean(KEY_DP_ANTI_BYPASS_PROTECTED, false) == true
            val dpAdbEnabled = dp?.getBoolean(KEY_DP_ADB_ENABLED_BY_ADMIN, false) == true

            if (dpLockActive) {
                applyCoreRestrictions(appContext)
            } else if (dpAntiBypassProtected) {
                runCatching { dpm.setUninstallBlocked(admin, appContext.packageName, true) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    runCatching { dpm.setUserControlDisabledPackages(admin, listOf(appContext.packageName)) }
                }
            }
            if (dpAdbEnabled) {
                runCatching {
                    dpm.clearUserRestriction(admin, UserManager.DISALLOW_DEBUGGING_FEATURES)
                    dpm.setGlobalSetting(admin, android.provider.Settings.Global.ADB_ENABLED, "1")
                }
            }
        }.onFailure { err ->
            Log.w("MDM-EU", "enforceCoreOnLockedBoot failed: ${err.message}")
        }
    }

    /**
     * Applies core anti-reset DPM restrictions without scanning or suspending installed packages.
     * Safe to invoke synchronously inside BroadcastReceivers and Setup Wizard compliance screens.
     */
    fun activateBasicRestrictionsOnly(context: Context) {
        val appContext = context.applicationContext
        setAntiResetLockActive(appContext, true, resetOverrides = false)
        applyCoreRestrictions(appContext)
    }

    /**
     * Activates hard anti-factory-reset restrictions immediately after QR provisioning
     * and blocks any package capable of initiating an unauthorized reset.
     */
    fun activateQrAntiResetLock(context: Context, resetOverrides: Boolean = false): List<ResetPackageThreat> {
        val appContext = context.applicationContext
        setAntiResetLockActive(appContext, true, resetOverrides = resetOverrides)
        return enforceRestrictionsAndBlockers(appContext)
    }

    fun enforceIfActive(context: Context): List<ResetPackageThreat> {
        val appContext = context.applicationContext
        if (!isAntiResetLockActive(appContext)) return emptyList()
        return enforceRestrictionsAndBlockers(appContext)
    }

    /**
     * Rolls back all anti-reset locks, DirectBoot flags, and managed user restrictions
     * when enrollment fails or is cancelled so nothing stays configured on the device.
     */
    fun deactivateForCancelledEnrollment(context: Context) {
        val appContext = context.applicationContext
        runCatching {
            val dpEdit = dpPrefs(appContext).edit()
                .putBoolean(KEY_LOCK_ACTIVE, false)
                .putBoolean(KEY_DP_ANTI_BYPASS_PROTECTED, false)
            dpPrefs(appContext).all.keys
                .filter { it.startsWith(KEY_DP_RESTRICTION_OVERRIDE_PREFIX) }
                .forEach { dpEdit.remove(it) }
            dpEdit.commit()
        }
        val um = appContext.getSystemService(UserManager::class.java)
        if (um == null || um.isUserUnlocked) {
            runCatching {
                val prefs = Prefs(appContext)
                prefs.antiResetLockEnabled = false
                Restriction.entries.forEach { r ->
                    prefs.setRestrictionEnabled(r.key, false)
                    prefs.setRestrictionOverride(r.key, null)
                }
                PROTECTED_RESTRICTIONS.forEach { key ->
                    prefs.setRestrictionEnabled(key, false)
                    prefs.setRestrictionOverride(key, null)
                }
            }
        }
        val dpm = appContext.getSystemService(DevicePolicyManager::class.java) ?: return
        if (!dpm.isDeviceOwnerApp(appContext.packageName)) return
        val admin = ComponentName(appContext, AdminReceiver::class.java)
        (PROTECTED_RESTRICTIONS + listOf(
            UserManager.DISALLOW_INSTALL_APPS,
            UserManager.DISALLOW_UNINSTALL_APPS,
            UserManager.DISALLOW_MODIFY_ACCOUNTS,
            UserManager.DISALLOW_CONFIG_WIFI,
            UserManager.DISALLOW_CONFIG_BLUETOOTH,
            UserManager.DISALLOW_CONFIG_VPN,
        )).distinct().forEach { restriction ->
            runCatching { dpm.clearUserRestriction(admin, restriction) }
        }
        runCatching { dpm.setAlwaysOnVpnPackage(admin, null, false) }
        runCatching { dpm.setSystemUpdatePolicy(admin, null) }
        runCatching { dpm.setUninstallBlocked(admin, appContext.packageName, false) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { dpm.setUserControlDisabledPackages(admin, emptyList()) }
        }
    }

    private fun applyCoreRestrictions(appContext: Context): Boolean {
        val dpm = appContext.getSystemService(DevicePolicyManager::class.java) ?: return false
        val admin = ComponentName(appContext, AdminReceiver::class.java)
        if (!dpm.isDeviceOwnerApp(appContext.packageName)) return false

        val um = appContext.getSystemService(UserManager::class.java)
        val unlocked = um == null || um.isUserUnlocked
        val prefs = if (unlocked) runCatching { Prefs(appContext) }.getOrNull() else null

        val dp = runCatching { dpPrefs(appContext) }.getOrNull()

        PROTECTED_RESTRICTIONS.forEach { restriction ->
            val explicitOverride = prefs?.restrictionOverride(restriction)
                ?: when (dp?.getString("$KEY_DP_RESTRICTION_OVERRIDE_PREFIX$restriction", null)) {
                    "true" -> true
                    "false" -> false
                    else -> null
                }
            if (explicitOverride == false) {
                runCatching { dpm.clearUserRestriction(admin, restriction) }
            } else {
                runCatching { dpm.addUserRestriction(admin, restriction) }
                    .onFailure { Log.w("MDM-EU", "Failed to add $restriction: ${it.message}") }
            }
        }
        runCatching {
            dpm.setUninstallBlocked(admin, appContext.packageName, true)
        }.onFailure { Log.w("MDM-EU", "Failed to block uninstall: ${it.message}") }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                dpm.setUserControlDisabledPackages(admin, listOf(appContext.packageName))
            }.onFailure { Log.w("MDM-EU", "Failed to disable user control on agent: ${it.message}") }
        }
        return true
    }

    fun enforceRestrictionsAndBlockers(context: Context): List<ResetPackageThreat> {
        val appContext = context.applicationContext
        if (!applyCoreRestrictions(appContext)) return emptyList()
        com.mdm.agent.vpn.MdmPackageDnsMonitor.scanAllPackagesAndSessionsAsync(appContext)
        return scanAndBlockResetPackages(appContext)
    }

    fun onPackageChanged(context: Context, packageName: String?) {
        val appContext = context.applicationContext
        if (!isAntiResetLockActive(appContext)) return
        if (packageName.isNullOrBlank() || packageName == appContext.packageName) return
        enforceRestrictionsAndBlockers(appContext)
    }

    fun scanAndBlockResetPackages(context: Context): List<ResetPackageThreat> {
        val appContext = context.applicationContext
        val dpm = appContext.getSystemService(DevicePolicyManager::class.java) ?: return emptyList()
        val admin = ComponentName(appContext, AdminReceiver::class.java)
        if (!dpm.isDeviceOwnerApp(appContext.packageName)) return emptyList()

        val prefs = Prefs(appContext)
        val manualBlocked = prefs.antiResetManualPackages()
        val manualExcluded = prefs.antiResetExcludedPackages()
        val activeAdmins = dpm.activeAdmins?.map { it.packageName }.orEmpty().toSet()

        val pm = appContext.packageManager
        val adminReceiverPkgs = queryDeviceAdminPackages(pm)
        val packages = loadInstalledPackagesWithPermissions(pm)

        val threats = packages.mapNotNull { pkgInfo ->
            val appInfo = pkgInfo.applicationInfo ?: return@mapNotNull null
            val pkgName = pkgInfo.packageName
            val label = runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrDefault(pkgName)
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val perms = pkgInfo.requestedPermissions?.toSet().orEmpty()
            AntiResetPackagePolicy.inspect(
                input = PackageInspectionInput(
                    packageName = pkgName,
                    label = label,
                    isSystemApp = isSystem,
                    requestedPermissions = perms,
                    isActiveDeviceAdmin = pkgName in activeAdmins,
                    hasDeviceAdminReceiver = pkgName in adminReceiverPkgs
                ),
                ownPackageName = appContext.packageName,
                manualBlockedPackages = manualBlocked,
                manualExcludedPackages = manualExcluded
            )
        }

        val defaultLauncher = LocalPolicyController.resolveDefaultLauncherPackage(appContext)
        val blockedSuccessfully = mutableSetOf<String>()
        threats.forEach { threat ->
            val isDeviceAdmin = threat.packageName in activeAdmins || threat.packageName in adminReceiverPkgs
            if (AntiResetPackagePolicy.isProtectedCorePackage(threat.packageName, appContext.packageName) ||
                (defaultLauncher != null && threat.packageName == defaultLauncher) ||
                (isDeviceAdmin && threat.reason != ResetThreatReason.MANUAL_BLOCK)
            ) {
                return@forEach
            }
            val suspendedOk = runCatching {
                dpm.setPackagesSuspended(admin, arrayOf(threat.packageName), true).isEmpty()
            }.getOrDefault(false)
            val shouldHide = !threat.isSystemApp ||
                threat.reason == ResetThreatReason.RETAIL_DEMO
            val hiddenOk = if (shouldHide) {
                runCatching {
                    dpm.setApplicationHidden(admin, threat.packageName, true)
                }.getOrDefault(false)
            } else {
                false
            }
            if (suspendedOk || hiddenOk) {
                com.mdm.agent.vpn.MdmPackageDnsMonitor.stopPackageProcesses(appContext, threat.packageName)
                blockedSuccessfully.add(threat.packageName)
                Log.i("MDM-EU", "AntiResetGuard blocked & stopped ${threat.packageName} (${threat.reason.name})")
            }
        }

        prefs.setAntiResetDetectedBlockedPackages(blockedSuccessfully)
        return threats
    }

    fun unblockPackage(context: Context, packageName: String) {
        val appContext = context.applicationContext
        val prefs = Prefs(appContext)
        prefs.setAntiResetManualPackage(packageName, false)
        prefs.setAntiResetExcludedPackage(packageName, true)
        val dpm = appContext.getSystemService(DevicePolicyManager::class.java) ?: return
        val admin = ComponentName(appContext, AdminReceiver::class.java)
        if (dpm.isDeviceOwnerApp(appContext.packageName)) {
            runCatching { dpm.setApplicationHidden(admin, packageName, false) }
            runCatching { dpm.setPackagesSuspended(admin, arrayOf(packageName), false) }
        }
        scanAndBlockResetPackages(appContext)
    }

    fun prepareAuthorizedServerWipe(context: Context) {
        val appContext = context.applicationContext
        val dpm = appContext.getSystemService(DevicePolicyManager::class.java) ?: return
        val admin = ComponentName(appContext, AdminReceiver::class.java)
        if (!dpm.isDeviceOwnerApp(appContext.packageName)) return
        runCatching { dpm.clearUserRestriction(admin, UserManager.DISALLOW_FACTORY_RESET) }
    }

    fun verifyStatus(context: Context): AntiResetVerificationStatus {
        val appContext = context.applicationContext
        val dpm = appContext.getSystemService(DevicePolicyManager::class.java)
        val admin = ComponentName(appContext, AdminReceiver::class.java)
        val isDo = dpm?.isDeviceOwnerApp(appContext.packageName) == true
        val lockPersisted = isAntiResetLockActive(appContext)
        val prefs = Prefs(appContext)
        val blockedCount = prefs.antiResetDetectedBlockedPackages().size

        if (!isDo) {
            return AntiResetVerificationPolicy.build(
                isDeviceOwner = false,
                lockPersisted = lockPersisted,
                disallowFactoryReset = false,
                disallowSafeBoot = false,
                disallowAddUser = false,
                uninstallBlocked = false,
                forceStopBlocked = false,
                blockedPackagesCount = blockedCount,
            )
        }

        val restrictions = runCatching { dpm.getUserRestrictions(admin) }.getOrNull()
        val um = appContext.getSystemService(UserManager::class.java)
        fun hasRestriction(key: String): Boolean =
            restrictions?.getBoolean(key, false) == true ||
                runCatching { um?.hasUserRestriction(key) == true }.getOrDefault(false)

        val uninstallBlocked = runCatching {
            dpm.isUninstallBlocked(admin, appContext.packageName)
        }.getOrDefault(false)

        val forceStopBlocked = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                appContext.packageName in dpm.getUserControlDisabledPackages(admin)
            }.getOrDefault(false)
        } else {
            true
        }

        return AntiResetVerificationPolicy.build(
            isDeviceOwner = true,
            lockPersisted = lockPersisted,
            disallowFactoryReset = hasRestriction(UserManager.DISALLOW_FACTORY_RESET),
            disallowSafeBoot = hasRestriction(UserManager.DISALLOW_SAFE_BOOT),
            disallowAddUser = hasRestriction(UserManager.DISALLOW_ADD_USER),
            uninstallBlocked = uninstallBlocked,
            forceStopBlocked = forceStopBlocked,
            blockedPackagesCount = blockedCount,
        )
    }

    private fun queryDeviceAdminPackages(pm: PackageManager): Set<String> {
        val intent = Intent("android.app.action.DEVICE_ADMIN_ENABLED")
        val receivers = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryBroadcastReceivers(
                    intent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryBroadcastReceivers(intent, PackageManager.MATCH_ALL)
            }
        }.getOrDefault(emptyList())
        return receivers.mapNotNull { it.activityInfo?.packageName }.toSet()
    }

    private fun loadInstalledPackagesWithPermissions(pm: PackageManager): List<PackageInfo> {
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
