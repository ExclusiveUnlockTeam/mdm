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
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val manager = PolicyManager(context)
            manager.resumeKiosk()
            val policy = SecureStorage(context).policy()
            if (policy != null) {
                manager.apply(policy, launchKiosk = false)
            }
            val localController = LocalPolicyController(context)
            if (localController.isDeviceOwner()) {
                localController.applyAllSavedRestrictions()
                localController.syncManualBlacklist()
                com.mdm.agent.admin.AntiResetGuard.enforceIfActive(context)
            }
            if (Prefs(context).vpnEnabled && VpnService.prepare(context) == null) {
                MdmVpnService.startOrRebuild(context)
            }
            if (SecureStorage(context).hasEnrollment()) {
                context.startActivity(Intent(context, KioskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            com.mdm.agent.admin.AntiBypassManager.enforce(context, policy)
            DeviceSyncService.start(context)
        }
    }
}
