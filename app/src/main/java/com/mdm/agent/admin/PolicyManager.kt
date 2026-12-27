package com.mdm.agent.admin

import android.app.Activity
import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.os.Build
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import com.mdm.agent.api.models.Policy
import com.mdm.agent.core.MdmLogger
import com.mdm.agent.kiosk.KioskActivity
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.sync.DeviceControlValues

class PolicyManager(private val context: Context) {
    private val dpm = context.getSystemService(DevicePolicyManager::class.java)
    private val admin = ComponentName(context, AdminReceiver::class.java)
    private val sessionPrefs get() = SecureStorage.getEncryptedPrefs(
        context = context,
        storeName = SecureStorage.STORE_KIOSK_SESSION,
        legacyPlainName = "kiosk_session",
    )

    fun isDeviceOwner(): Boolean = dpm.isDeviceOwnerApp(context.packageName)

    fun isPaused(): Boolean = sessionPrefs.getBoolean("paused", false)
    fun isAppClosed(packageName: String): Boolean =
        sessionPrefs
            .getStringSet("closed_apps", emptySet())
            ?.contains(packageName) == true

    fun resumeKiosk() = synchronized(sessionLock) {
        check(sessionPrefs.edit().putBoolean("paused", false).commit())
    }

    fun pauseKiosk(activity: Activity) = synchronized(sessionLock) {
        check(sessionPrefs.edit().putBoolean("paused", true).commit())
        activity.stopLockTask()
        dpm.setLockTaskPackages(admin, emptyArray())
        clearRestrictions(respectSavedPrefs = false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val prefs = com.mdm.agent.vpn.Prefs(context)
            val protectedPkgs = AntiBypassPolicy.userControlDisabledPackagesFor(
                ownPackageName = context.packageName,
                isDeviceOwner = true,
                antiBypassEnabled = prefs.antiBypassEnabled,
                blockForceStopEnabled = prefs.antiBypassBlockForceStop,
                antiResetLockActive = AntiResetGuard.isAntiResetLockActive(context),
                kioskActive = false,
            )
            runCatching { dpm.setUserControlDisabledPackages(admin, protectedPkgs) }
        }
        clearPersistentHome()
        reopenClosedApps(emptyList())
        AntiResetGuard.enforceIfActive(context)
        AntiBypassManager.scheduleWatchdogIfEnabled(context)
    }

    fun setAppClosed(packageName: String, closed: Boolean) = synchronized(sessionLock) {
        check(packageName != context.packageName)
        if (!closed && !isAppClosed(packageName)) return@synchronized
        check(dpm.setPackagesSuspended(admin, arrayOf(packageName), closed).isEmpty()) { "Android no permite cerrar esta aplicación" }
        val prefs = sessionPrefs
        val packages = prefs.getStringSet("closed_apps", emptySet())?.toMutableSet() ?: mutableSetOf()
        if (closed) packages.add(packageName) else packages.remove(packageName)
        prefs.edit().putStringSet("closed_apps", packages).commit()
    }

    private fun reopenClosedApps(keepClosed: List<String>) {
        val packages = sessionPrefs
            .getStringSet("closed_apps", emptySet())
            ?.toSet()
            .orEmpty()
        packages.filter { it !in keepClosed }.forEach { setAppClosed(it, false) }
    }

    fun apply(policy: Policy, launchKiosk: Boolean = true) = synchronized(sessionLock) {
        if (!isDeviceOwner()) {
            MdmLogger.w("policy not applied because app is not Device Owner")
            val prefs = com.mdm.agent.vpn.Prefs(context)
            com.mdm.agent.kiosk.MultiBrandLauncherHelper.syncHomeComponentEnabled(context, prefs.curatedLauncherEnabled)
            DeviceAdminHelper.ensure(context, policy)
            return@synchronized
        }
        runCatching {
            dpm.setOrganizationName(admin, policy.organizationName.takeIf { it.isNotBlank() })
        }.onFailure { MdmLogger.w("organization name could not be applied: ${it.message}") }
        if (isPaused()) return@synchronized
        prepareAgentPermissions()
        runCatching { applyDefaultControls(policy) }
            .onFailure { MdmLogger.w("default controls failed: ${it.message}") }
        val activeKiosk = policy.kioskEnabled && policy.hasTarget
        val appMode = policy.isAppMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        reopenClosedApps(if (activeKiosk && appMode) policy.allowedApps else emptyList())
        MdmLogger.i("applying policy revision=${policy.revision} kiosk=${policy.kioskEnabled} activeKiosk=$activeKiosk urlSet=${policy.url.isNotBlank()}")
        val packages = listOf(context.packageName) + if (appMode) policy.allowedApps else emptyList()
        dpm.setLockTaskPackages(admin, if (activeKiosk) packages.distinct().toTypedArray() else emptyArray())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            var features = DevicePolicyManager.LOCK_TASK_FEATURE_HOME or DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS
            if (appMode && policy.kioskType == "launcher") features = features or DevicePolicyManager.LOCK_TASK_FEATURE_OVERVIEW
            runCatching { dpm.setLockTaskFeatures(admin, features) }
                .onFailure { Log.w("MDM-EU", "setLockTaskFeatures failed: ${it.message}") }
        }
        runCatching {
            dpm.setPermissionPolicy(
                admin,
                if (policy.launcherAutoGrantPermissions) {
                    DevicePolicyManager.PERMISSION_POLICY_AUTO_GRANT
                } else {
                    DevicePolicyManager.PERMISSION_POLICY_PROMPT
                },
            )
        }.onFailure { Log.w("MDM-EU", "setPermissionPolicy failed: ${it.message}") }
        if (activeKiosk) {
            addRestrictions()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching { dpm.setUserControlDisabledPackages(admin, listOf(context.packageName)) }
            }
            setPersistentHome()
            if (launchKiosk) {
                context.startActivity(Intent(context, KioskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
            }
        } else {
            clearRestrictions(respectSavedPrefs = true)
            val prefs = com.mdm.agent.vpn.Prefs(context)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val protectedPkgs = AntiBypassPolicy.userControlDisabledPackagesFor(
                    ownPackageName = context.packageName,
                    isDeviceOwner = true,
                    antiBypassEnabled = prefs.antiBypassEnabled,
                    blockForceStopEnabled = prefs.antiBypassBlockForceStop,
                    antiResetLockActive = AntiResetGuard.isAntiResetLockActive(context),
                    kioskActive = false,
                )
                runCatching { dpm.setUserControlDisabledPackages(admin, protectedPkgs) }
            }
            if (prefs.curatedLauncherEnabled) {
                setPersistentHome()
            } else {
                clearPersistentHome()
            }
        }
        if (policy.blockedPackages.isNotEmpty() || policy.dnsConfig != null) {
            val controller = LocalPolicyController(context)
            if (policy.blockedPackages.isNotEmpty()) {
                runCatching { controller.apps.blockPackagesBulk(policy.blockedPackages) }
                    .onFailure { Log.w("MDM-EU", "policy blocked_packages apply failed: ${it.message}") }
            }
            policy.dnsConfig?.let { dns ->
                runCatching {
                    controller.network.applyRemoteDnsConfig(
                        mode = dns.mode,
                        server = dns.server,
                        secondary = dns.secondary,
                        remoteDnsUrl = dns.remoteDnsUrl,
                        blockedDomains = dns.blockedDomains,
                        allowedDomains = dns.allowedDomains,
                        syncRemoteUrl = false,
                    )
                }.onFailure { Log.w("MDM-EU", "policy dns_config apply failed: ${it.message}") }
            }
        }
        AntiResetGuard.enforceIfActive(context)
        AntiBypassManager.enforce(context, policy)
    }

    fun syncCuratedLauncherHome(enabled: Boolean): Boolean = synchronized(sessionLock) {
        val shouldEnable = enabled && !isPaused()
        if (shouldEnable) {
            if (isDeviceOwner()) {
                setPersistentHome()
            } else {
                com.mdm.agent.kiosk.MultiBrandLauncherHelper.syncHomeComponentEnabled(context, true)
            }
        } else {
            clearPersistentHome()
        }
        true
    }

    fun prepareAgentPermissions() {
        val permissions = mutableListOf(
            Manifest.permission.READ_PHONE_STATE,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && PermissionHelper.isNetworkOrVpnActivated(context)) {
            permissions.add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        permissions.forEach { permission ->
            runCatching {
                dpm.setPermissionGrantState(
                    admin,
                    context.packageName,
                    permission,
                    DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED,
                )
            }.onFailure { Log.w("MDM-EU", "permission grant failed for $permission: ${it.message}") }
        }
    }

    fun enterLockTask(activity: Activity) {
        if (isDeviceOwner() && !isPaused() && dpm.isLockTaskPermitted(context.packageName)) {
            if (context.getSystemService(ActivityManager::class.java).lockTaskModeState == ActivityManager.LOCK_TASK_MODE_LOCKED) return
            Log.i("MDM-EU", "entering lock task")
            activity.startLockTask()
        } else {
            Log.w("MDM-EU", "cannot enter lock task because app is not Device Owner")
        }
    }

    fun exitLockTask(activity: Activity) {
        try { activity.stopLockTask() } catch (_: IllegalArgumentException) {}
    }

    fun beginWifiConfiguration(settingsPackage: String): Boolean = synchronized(sessionLock) {
        if (!isDeviceOwner() || isPaused()) return@synchronized false
        dpm.clearUserRestriction(admin, UserManager.DISALLOW_CONFIG_WIFI)
        val packages = dpm.getLockTaskPackages(admin).toMutableSet()
        packages.add(settingsPackage)
        dpm.setLockTaskPackages(admin, packages.toTypedArray())
        return@synchronized true
    }

    fun restoreKioskPolicy(policy: Policy?) {
        if (policy != null) apply(policy, launchKiosk = false)
    }

    fun beginAgentUpdate(installerPackage: String? = null): Boolean = synchronized(sessionLock) {
        if (!isDeviceOwner()) return@synchronized false
        dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_APPS)
        dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
        dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY)
        if (!installerPackage.isNullOrBlank()) {
            val packages = dpm.getLockTaskPackages(admin).toMutableSet()
            packages.add(installerPackage)
            dpm.setLockTaskPackages(admin, packages.toTypedArray())
        }
        true
    }

    fun beginInstallSourceConfiguration(settingsPackage: String): Boolean = synchronized(sessionLock) {
        if (!isDeviceOwner() || isPaused()) return@synchronized false
        dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_APPS)
        dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
        dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY)
        val packages = dpm.getLockTaskPackages(admin).toMutableSet()
        packages.add(settingsPackage)
        dpm.setLockTaskPackages(admin, packages.toTypedArray())
        true
    }

    fun allowTemporaryPackage(packageName: String): Boolean = synchronized(sessionLock) {
        if (!isDeviceOwner() || isPaused()) return@synchronized false
        val packages = dpm.getLockTaskPackages(admin).toMutableSet()
        packages.add(packageName)
        dpm.setLockTaskPackages(admin, packages.toTypedArray())
        true
    }

    fun enableAdbDuringEnrollment(): Pair<Boolean, String> = synchronized(sessionLock) {
        com.mdm.agent.console.AdbConsoleRunner.enableAdbViaDeviceOwner(context)
    }

    fun clearConfigurationOnCancelledEnrollment() = synchronized(sessionLock) {
        runCatching {
            sessionPrefs
                .edit()
                .clear()
                .commit()
        }
        if (isDeviceOwner()) {
            runCatching { dpm.setLockTaskPackages(admin, emptyArray()) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching { dpm.setUserControlDisabledPackages(admin, emptyList()) }
            }
            runCatching { dpm.setUninstallBlocked(admin, context.packageName, false) }
            runCatching { dpm.setOrganizationName(admin, null) }
        }
        clearPersistentHome()
    }

    fun reboot() {
        check(isDeviceOwner()) { "MDM-EU debe ser Device Owner" }
        dpm.reboot(admin)
    }

    fun applyActivityPolicy(activity: Activity, policy: Policy) {
        if (policy.keepScreenOn) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        activity.requestedOrientation = when (policy.orientation) {
            "portrait" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            "landscape" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun applyDefaultControls(policy: Policy) {
        policy.defaultVolume?.let { percent ->
            val audio = context.getSystemService(AudioManager::class.java)
            if (!audio.isVolumeFixed) {
                audio.setStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    DeviceControlValues.volumeIndex(percent, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)),
                    0,
                )
            }
        }
        policy.defaultBrightness?.let { percent ->
            dpm.setSystemSetting(admin, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL.toString())
            dpm.setSystemSetting(admin, Settings.System.SCREEN_BRIGHTNESS, DeviceControlValues.brightness(percent).toString())
        }
    }

    private fun setPersistentHome() {
        val enabled = com.mdm.agent.kiosk.MultiBrandLauncherHelper.syncHomeComponentEnabled(context, true)
        if (!isDeviceOwner()) return
        if (!enabled && !com.mdm.agent.kiosk.MultiBrandLauncherHelper.isHomeComponentEnabled(context)) {
            MdmLogger.w("Skipping addPersistentPreferredActivity because KioskHomeAlias is disabled")
            return
        }
        val filter = IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addCategory(Intent.CATEGORY_DEFAULT)
        }
        runCatching {
            dpm.addPersistentPreferredActivity(
                admin,
                filter,
                com.mdm.agent.kiosk.MultiBrandLauncherHelper.homeComponentName(context)
            )
        }.onFailure { err ->
            MdmLogger.w("addPersistentPreferredActivity failed: ${err.message}")
        }
    }

    fun clearPersistentHome() {
        val cleared = if (isDeviceOwner()) {
            runCatching {
                dpm.clearPackagePersistentPreferredActivities(admin, context.packageName)
                true
            }.onFailure { err ->
                MdmLogger.w("clearPackagePersistentPreferredActivities failed: ${err.message}")
            }.getOrDefault(false)
        } else {
            true
        }
        if (cleared) {
            com.mdm.agent.kiosk.MultiBrandLauncherHelper.syncHomeComponentEnabled(context, false)
        }
    }

    private fun addRestrictions() {
        val prefs = com.mdm.agent.vpn.Prefs(context)
        val updateInProgress = com.mdm.agent.update.AgentUpdateManager.isUpdateInProgress(context)
        val restrictions = listOf(
            UserManager.DISALLOW_FACTORY_RESET,
            UserManager.DISALLOW_SAFE_BOOT,
            UserManager.DISALLOW_ADD_USER,
            UserManager.DISALLOW_INSTALL_APPS,
            UserManager.DISALLOW_UNINSTALL_APPS,
            UserManager.DISALLOW_MODIFY_ACCOUNTS,
            UserManager.DISALLOW_CONFIG_WIFI,
            UserManager.DISALLOW_CONFIG_BLUETOOTH
        )
        restrictions.forEach { restriction ->
            val shouldAdd = shouldEnforceKioskRestriction(
                key = restriction,
                override = prefs.restrictionOverride(restriction),
                savedEnabled = prefs.isRestrictionEnabled(restriction),
                allowAppUpdates = prefs.allowAppUpdates,
                updateInProgress = updateInProgress,
            )
            if (shouldAdd) {
                dpm.addUserRestriction(admin, restriction)
            } else {
                dpm.clearUserRestriction(admin, restriction)
            }
        }
    }

    private fun clearRestrictions(respectSavedPrefs: Boolean = true) {
        val keepAntiReset = AntiResetGuard.isAntiResetLockActive(context)
        val prefs = com.mdm.agent.vpn.Prefs(context)
        val updateInProgress = com.mdm.agent.update.AgentUpdateManager.isUpdateInProgress(context)
        listOf(
            UserManager.DISALLOW_FACTORY_RESET,
            UserManager.DISALLOW_SAFE_BOOT,
            UserManager.DISALLOW_ADD_USER,
            UserManager.DISALLOW_INSTALL_APPS,
            UserManager.DISALLOW_UNINSTALL_APPS,
            UserManager.DISALLOW_MODIFY_ACCOUNTS,
            UserManager.DISALLOW_CONFIG_WIFI,
            UserManager.DISALLOW_CONFIG_BLUETOOTH
        ).forEach { restriction ->
            val explicitOverride = prefs.restrictionOverride(restriction)
            val protected = keepAntiReset &&
                restriction in AntiResetGuard.PROTECTED_RESTRICTIONS &&
                explicitOverride != false
            val savedByUser = respectSavedPrefs && prefs.isRestrictionEnabled(restriction)
            val blockedByUpdate = restriction == UserManager.DISALLOW_INSTALL_APPS && updateInProgress
            if ((protected || savedByUser) && !blockedByUpdate) {
                dpm.addUserRestriction(admin, restriction)
            } else {
                dpm.clearUserRestriction(admin, restriction)
            }
        }
    }

    companion object {
        private val sessionLock = Any()

        fun shouldEnforceKioskRestriction(
            key: String,
            override: Boolean?,
            savedEnabled: Boolean,
            allowAppUpdates: Boolean,
            updateInProgress: Boolean,
        ): Boolean {
            if (key == UserManager.DISALLOW_INSTALL_APPS) {
                if (updateInProgress) return false
                if (override != null) return override
                return shouldBlockAppInstalls(
                    allowAppUpdates = allowAppUpdates,
                    explicitInstallRestriction = savedEnabled,
                    updateInProgress = false,
                )
            }
            if (override != null) return override
            return true
        }

        fun shouldBlockAppInstalls(
            allowAppUpdates: Boolean,
            explicitInstallRestriction: Boolean,
            updateInProgress: Boolean,
        ): Boolean {
            if (updateInProgress) return false
            if (explicitInstallRestriction) return true
            return !allowAppUpdates
        }
    }
}
