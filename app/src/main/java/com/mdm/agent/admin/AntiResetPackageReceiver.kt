package com.mdm.agent.admin

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AntiResetPackageReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_PACKAGE_ADDED ||
            action == Intent.ACTION_PACKAGE_REPLACED ||
            action == Intent.ACTION_PACKAGE_CHANGED
        ) {
            val pkg = intent.data?.schemeSpecificPart
            AntiResetGuard.onPackageChanged(context, pkg)
        }
    }
}
