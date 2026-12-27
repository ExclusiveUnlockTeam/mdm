package com.mdm.agent.boot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.mdm.agent.admin.LocalPolicyController
import com.mdm.agent.admin.PolicyManager
import com.mdm.agent.kiosk.KioskActivity
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.sync.DeviceSyncService
import com.mdm.agent.vpn.MdmVpnService
import com.mdm.agent.vpn.Prefs

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action == Intent.ACTION_LOCKED_BOOT_COMPLETED) {
            com.mdm.agent.admin.AntiResetGuard.enforceCoreOnLockedBoot(context)
            return
        }
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val prefs = Prefs(context)
            prefs.resetStaleCuratedLauncherOnce()
            val manager = PolicyManager(context)
            manager.resumeKiosk()
            val storage = SecureStorage(context)
            val policy = storage.policy()
            if (policy != null) {
                manager.apply(policy, launchKiosk = false)
            } else {
                manager.clearPersistentHome()
            }
            val activeKiosk = storage.hasEnrollment() && policy != null && policy.kioskEnabled && policy.hasTarget && !manager.isPaused()
            com.mdm.agent.kiosk.MultiBrandLauncherHelper.syncHomeComponentEnabled(
                context,
                com.mdm.agent.kiosk.MultiBrandLauncherHelper.shouldActAsHomeLauncher(activeKiosk, prefs.curatedLauncherEnabled)
            )
            val localController = LocalPolicyController(context)
            if (localController.isDeviceOwner()) {
                localController.applyAllSavedRestrictions()
                localController.reapplySavedDnsAndVpn()
                localController.reapplySystemUpdatePolicy()
                localController.syncManualBlacklist()
                localController.syncAllSavedAppBlocks()
                com.mdm.agent.admin.AntiResetGuard.enforceIfActive(context)
            }
            if (storage.hasEnrollment() || com.mdm.agent.admin.AntiResetGuard.isAntiResetLockActive(context)) {
                com.mdm.agent.vpn.MdmPackageDnsMonitor.scanAllPackagesAndSessionsAsync(context)
            } else {
                com.mdm.agent.vpn.MdmPackageDnsMonitor.applyDefaultBlocklistAsync(context)
            }
            if (prefs.vpnEnabled && VpnService.prepare(context) == null) {
                MdmVpnService.startOrRebuild(context)
            }
            if (storage.hasEnrollment()) {
                context.startActivity(Intent(context, KioskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            com.mdm.agent.admin.AntiBypassManager.enforce(context, policy)
            DeviceSyncService.start(context)
        }
    }
}
