package com.mdm.agent.admin

import android.app.admin.DeviceAdminReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build

class AdminReceiver : DeviceAdminReceiver() {
    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        ProvisioningExtrasStore.fromIntent(intent)?.let { ProvisioningExtrasStore.save(context, it) }
        AntiResetGuard.activateBasicRestrictionsOnly(context)
        // Android 12+ delegates completion to ADMIN_POLICY_COMPLIANCE.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            context.startActivity(Intent(context, ProvisioningActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtras(intent)
            })
        }
    }

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        val dpm = context.getSystemService(android.app.admin.DevicePolicyManager::class.java)
        if (dpm != null && dpm.isDeviceOwnerApp(context.packageName)) {
            AntiResetGuard.activateBasicRestrictionsOnly(context)
        }
    }

    companion object {
        fun getComponentName(context: Context): ComponentName =
            ComponentName(context, AdminReceiver::class.java)
    }
}
