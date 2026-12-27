package com.mdm.agent.boot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.UserManager
import com.mdm.agent.admin.LocalPolicyController
import com.mdm.agent.admin.PolicyManager
import com.mdm.agent.core.MdmLogger
import com.mdm.agent.kiosk.KioskActivity
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.sync.DeviceSyncService
import com.mdm.agent.vpn.MdmVpnService
import com.mdm.agent.vpn.Prefs
import java.util.concurrent.Executors

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val appContext = context.applicationContext
        if (action == Intent.ACTION_LOCKED_BOOT_COMPLETED) {
            runCatching {
                com.mdm.agent.admin.AntiResetGuard.enforceCoreOnLockedBoot(appContext)
            }.onFailure { err ->
                MdmLogger.w("enforceCoreOnLockedBoot failed: ${err.message}")
            }
            return
        }
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val pending = goAsync()
            bootExecutor.execute {
                try {
                    handleBootUnlocked(appContext)
                } catch (err: Throwable) {
                    MdmLogger.e("BootReceiver failed safely: ${err.message}", err)
                } finally {
                    pending.finish()
                }
            }
        }
    }

    private fun handleBootUnlocked(context: Context) {
        val prefs = Prefs(context)
        runCatching { prefs.resetStaleCuratedLauncherOnce() }

        val manager = PolicyManager(context)
        runCatching { manager.resumeKiosk() }
            .onFailure { MdmLogger.w("resumeKiosk on boot failed: ${it.message}") }

        val storage = SecureStorage(context)
        val policy = runCatching { storage.policy() }.getOrNull()
        val hasEnrollment = runCatching { storage.hasEnrollment() }.getOrDefault(false)

        if (policy != null) {
            runCatching { manager.apply(policy, launchKiosk = false) }
                .onFailure { MdmLogger.w("policy apply on boot failed: ${it.message}") }
        } else if (!prefs.curatedLauncherEnabled) {
            runCatching { manager.clearPersistentHome() }
                .onFailure { MdmLogger.w("clearPersistentHome on boot failed: ${it.message}") }
        }

        val activeKiosk = hasEnrollment && policy != null && policy.kioskEnabled && policy.hasTarget && !manager.isPaused()
        val shouldBeHome = com.mdm.agent.kiosk.MultiBrandLauncherHelper.shouldActAsHomeLauncher(
            kioskActive = activeKiosk,
            curatedLauncherEnabled = prefs.curatedLauncherEnabled
        )
        runCatching {
            com.mdm.agent.kiosk.MultiBrandLauncherHelper.syncHomeComponentEnabled(context, shouldBeHome)
        }

        val localController = LocalPolicyController(context)
        if (runCatching { localController.isDeviceOwner() }.getOrDefault(false)) {
            runCatching { localController.applyAllSavedRestrictions() }
            runCatching { localController.reapplySavedDnsAndVpn() }
            runCatching { localController.reapplySystemUpdatePolicy() }
            runCatching { localController.syncAllSavedAppBlocks() }
            runCatching { com.mdm.agent.admin.AntiResetGuard.enforceIfActive(context) }
        }

        if (hasEnrollment || com.mdm.agent.admin.AntiResetGuard.isAntiResetLockActive(context)) {
            com.mdm.agent.vpn.MdmPackageDnsMonitor.scanAllPackagesAndSessionsAsync(context)
        } else {
            com.mdm.agent.vpn.MdmPackageDnsMonitor.applyDefaultBlocklistAsync(context)
        }
        runCatching { com.mdm.agent.vpn.MdmOverlayNotificationGuard.enforceAsync(context) }

        if (prefs.vpnEnabled && runCatching { VpnService.prepare(context) == null }.getOrDefault(false)) {
            runCatching { MdmVpnService.startOrRebuild(context) }
                .onFailure { MdmLogger.w("VPN start on boot failed: ${it.message}") }
        }

        val um = context.getSystemService(UserManager::class.java)
        val userUnlocked = um == null || um.isUserUnlocked
        if (hasEnrollment && userUnlocked && activeKiosk) {
            runCatching {
                context.startActivity(
                    Intent(context, KioskActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                )
            }.onFailure { MdmLogger.w("KioskActivity boot launch failed: ${it.message}") }
        }

        runCatching { com.mdm.agent.admin.AntiBypassManager.enforce(context, policy) }
        runCatching { DeviceSyncService.start(context) }
    }

    companion object {
        private val bootExecutor = Executors.newSingleThreadExecutor()
    }
}
